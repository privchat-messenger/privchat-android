package es.secureaudit.privchat.cerca

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import es.secureaudit.p2pmsg.transport.AnuncioBle
import es.secureaudit.p2pmsg.transport.CanalCerca
import es.secureaudit.p2pmsg.transport.CanalFlujos
import es.secureaudit.p2pmsg.transport.Cerca
import es.secureaudit.p2pmsg.transport.MedioCerca
import kotlin.concurrent.thread

/**
 * «En persona» por Bluetooth LE (docs/diseno-sin-internet.md §6.3, §7.2).
 *
 * - **Anuncio**: datos de fabricante con el identificador 0xFFFF (el que el
 *   SIG deja para uso interno) y `psm(2) ‖ sello(16)`: 18 bytes de carga en
 *   un anuncio de 31, sin nombre de aparato. Con varios contactos encendidos
 *   se rota el sello anunciado cada medio segundo. Android anuncia desde una
 *   dirección aleatoria: un escáner ve bytes que cambian cada diez minutos
 *   y un identificador de fabricante que dice «hay un PrivChat cerca», que
 *   es lo que el diseño admite que no se puede esconder (§6.2).
 * - **Escaneo**: con filtro por ese identificador, en modo de bajo consumo:
 *   con filtro Android deja escanear con la pantalla apagada. Y un segundo
 *   escaneo **sin filtro** para ver iPhones (fase 2, §6.3 del diseño): iOS no
 *   deja poner datos de fabricante, así que el iPhone anuncia el sello como
 *   un UUID de servicio de 128 bits y el `psm` como uno de 16. Android pausa
 *   ese segundo escaneo con la pantalla apagada; el iPhone solo funciona con
 *   la app abierta, así que en la práctica los dos tienen la pantalla encendida.
 * - **Canal**: L2CAP orientado a conexión (Android 10+), que da flujos como
 *   un socket; el `psm` viaja en el anuncio. Quien reconoce el sello y debe
 *   iniciar (el `peer_id` menor, lo decide el transporte) abre el canal.
 *
 * - **Largo alcance (Coded PHY)**: si el chip lo admite
 *   (`isLeCodedPhySupported` y anuncios extendidos), se anuncia ADEMÁS un
 *   conjunto extendido en Coded PHY con los mismos 18 bytes, y el escaneo
 *   pide todas las PHY. Un teléfono que no lo admite sigue viendo el
 *   anuncio normal; dos que lo admiten se ven del orden de cuatro veces más
 *   lejos a cambio de caudal (~125 kbit/s). Android no deja elegir la PHY de
 *   un canal L2CAP: la conexión se establece en la PHY en que se vio el
 *   anuncio, que es lo que da el alcance (docs/diseno-sin-internet.md §4.2).
 *
 * Los permisos (`BLUETOOTH_ADVERTISE`, `BLUETOOTH_SCAN` con
 * `neverForLocation`, `BLUETOOTH_CONNECT`) los pide la interfaz antes de
 * encender el modo; aquí se da por hecho que están y, si no, se apaga solo.
 */
@SuppressLint("MissingPermission")
class MedioBle(private val context: Context) : MedioCerca {
    override val nombre: String = "bluetooth-le"

    private val adaptador: BluetoothAdapter? = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    private val principal = Handler(Looper.getMainLooper())

    @Volatile
    private var activo = false
    private var servidor: BluetoothServerSocket? = null
    private var psm = 0
    private var anuncios: (() -> List<ByteArray>)? = null
    private var anunciando: AdvertiseCallback? = null
    private var anuncioLargo: AdvertisingSetCallback? = null
    private var escaneando: ScanCallback? = null
    private var escaneandoIphones: ScanCallback? = null
    private var indiceAnuncio = 0

    /** Lo que se está anunciando ahora: si no cambia, no se toca el anuncio. */
    private var anunciado: ByteArray? = null

    /** Solo se anuncia uno por vez; se rota entre los sellos activos. */
    private val rotador = object : Runnable {
        override fun run() {
            if (!activo) return
            reanunciar()
            principal.postDelayed(this, ROTACION_MS)
        }
    }

    val disponible: Boolean get() = adaptador?.isEnabled == true && adaptador.bluetoothLeAdvertiser != null

    /** Si este aparato puede anunciar y escuchar en Coded PHY (largo alcance). */
    val largoAlcance: Boolean
        get() = runCatching { adaptador?.isLeCodedPhySupported == true && adaptador.isLeExtendedAdvertisingSupported }
            .getOrDefault(false)

    override fun activar(
        anuncios: () -> List<ByteArray>,
        alVer: (sello: ByteArray, abrir: () -> CanalCerca?) -> Unit,
        alEntrante: (CanalCerca) -> Unit,
    ) {
        if (activo) return
        val adaptador = adaptador ?: throw IllegalStateException("este aparato no tiene Bluetooth")
        if (!adaptador.isEnabled) throw IllegalStateException("el Bluetooth está apagado")
        this.anuncios = anuncios
        activo = true
        try {
            val servidor = adaptador.listenUsingInsecureL2capChannel().also { this.servidor = it }
            psm = servidor.psm
            thread(isDaemon = true, name = "cerca-ble-servidor") {
                while (activo) {
                    val socket = runCatching { servidor.accept() }.getOrNull() ?: break
                    alEntrante(canalDe(socket, "l2cap←${socket.remoteDevice?.address ?: "?"}"))
                }
            }
        } catch (e: Exception) {
            desactivar()
            throw IllegalStateException("no se pudo abrir el canal L2CAP de escucha", e)
        }
        val escaner = adaptador.bluetoothLeScanner
        if (escaner == null) {
            desactivar()
            throw IllegalStateException("sin escáner BLE")
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = atender(result, alVer)
            override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { atender(it, alVer) }
            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "El escaneo BLE falló: $errorCode")
            }
        }
        val filtro = ScanFilter.Builder().setManufacturerData(EMPRESA, null).build()
        val ajustes = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .apply {
                // Con largo alcance: anuncios extendidos y todas las PHY (1M y Coded).
                if (largoAlcance) {
                    setLegacy(false)
                    setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
                }
            }
            .build()
        runCatching { escaner.startScan(listOf(filtro), ajustes, callback) }
            .onSuccess { escaneando = callback }
            .onFailure { Log.w(TAG, "No se pudo empezar a escanear", it) }
        // Los iPhone no llevan datos de fabricante: sin filtro, y solo se miran sus UUID.
        val deIphones = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = atenderIphone(result, alVer)
            override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { atenderIphone(it, alVer) }
            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "El escaneo de iPhones falló: $errorCode")
            }
        }
        val ajustesIphones = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .build()
        runCatching { escaner.startScan(null, ajustesIphones, deIphones) }
            .onSuccess { escaneandoIphones = deIphones }
            .onFailure { Log.w(TAG, "No se pudo empezar a escanear iPhones", it) }
        principal.post(rotador)
        Log.i(TAG, "Bluetooth LE activo: psm $psm")
    }

    private fun atender(result: ScanResult, alVer: (ByteArray, () -> CanalCerca?) -> Unit) {
        val datos = result.scanRecord?.getManufacturerSpecificData(EMPRESA) ?: return
        val (psmAjeno, sello) = AnuncioBle.deDatosFabricante(datos) ?: return
        val aparato = result.device
        alVer(sello) { abrir(aparato, psmAjeno) }
    }

    /** Un iPhone: sello en un UUID de 128 bits y `psm` en uno de 16 (§6.3). */
    private fun atenderIphone(result: ScanResult, alVer: (ByteArray, () -> CanalCerca?) -> Unit) {
        val registro = result.scanRecord ?: return
        if (registro.getManufacturerSpecificData(EMPRESA) != null) return // un Android: ya lo mira el otro escaneo
        val uuids = registro.serviceUuids?.map { it.uuid.toString() } ?: return
        if (uuids.size != 2) return
        val (psmAjeno, sello) = AnuncioBle.deUuids(uuids) ?: return
        val aparato = result.device
        alVer(sello) { abrir(aparato, psmAjeno) }
    }

    private fun abrir(aparato: BluetoothDevice, psmAjeno: Int): CanalCerca? = runCatching {
        val socket = aparato.createInsecureL2capChannel(psmAjeno)
        socket.connect()
        canalDe(socket, "l2cap→${aparato.address}")
    }.onFailure { Log.w(TAG, "No se pudo abrir L2CAP hacia ${aparato.address}: ${it.message}") }.getOrNull()

    private fun canalDe(socket: BluetoothSocket, descripcion: String): CanalCerca =
        CanalFlujos(socket.inputStream, socket.outputStream, { socket.close() }, descripcion)

    private fun reanunciar() {
        val anunciador = adaptador?.bluetoothLeAdvertiser ?: return
        val sellos = runCatching { anuncios?.invoke() }.getOrNull().orEmpty().filter { it.size == Cerca.SELLO_BYTES }
        // Con un solo sello que no ha cambiado, el anuncio se deja como está.
        // Antes se paraba y se volvía a arrancar cada medio segundo aunque no
        // hubiera nada que rotar: batería, y conexiones que podían caer en el
        // hueco (visto en el registro del emulador el 27-09).
        val siguiente = if (sellos.isEmpty()) null else sellos[indiceAnuncio % sellos.size]
        if (sellos.size <= 1 && anunciando != null && siguiente != null && anunciado?.contentEquals(siguiente) == true) return
        anunciando?.let { runCatching { anunciador.stopAdvertising(it) } }
        anunciando = null
        anuncioLargo?.let { runCatching { anunciador.stopAdvertisingSet(it) } }
        anuncioLargo = null
        if (sellos.isEmpty()) {
            anunciado = null
            return
        }
        val sello = sellos[indiceAnuncio++ % sellos.size]
        anunciado = sello
        val carga = AnuncioBle.datosFabricante(psm, sello)
        val datos = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(EMPRESA, carga)
            .build()
        val ajustes = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        val callback = object : AdvertiseCallback() {
            override fun onStartFailure(errorCode: Int) {
                Log.w(TAG, "El anuncio BLE falló: $errorCode")
            }
        }
        runCatching { anunciador.startAdvertising(ajustes, datos, callback) }
            .onSuccess { anunciando = callback }
            .onFailure { Log.w(TAG, "No se pudo anunciar", it) }
        if (largoAlcance) {
            val parametros = AdvertisingSetParameters.Builder()
                .setLegacyMode(false)
                .setConnectable(true)
                .setScannable(false)
                .setPrimaryPhy(BluetoothDevice.PHY_LE_CODED)
                .setSecondaryPhy(BluetoothDevice.PHY_LE_CODED)
                .setInterval(AdvertisingSetParameters.INTERVAL_MEDIUM)
                .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_MEDIUM)
                .build()
            val largo = object : AdvertisingSetCallback() {
                override fun onAdvertisingSetStarted(set: AdvertisingSet?, txPower: Int, status: Int) {
                    if (status != ADVERTISE_SUCCESS) Log.w(TAG, "El anuncio de largo alcance falló: $status")
                }
            }
            runCatching { anunciador.startAdvertisingSet(parametros, datos, null, null, null, largo) }
                .onSuccess { anuncioLargo = largo }
                .onFailure { Log.w(TAG, "No se pudo anunciar en largo alcance", it) }
        }
    }

    override fun desactivar() {
        if (!activo) return
        activo = false
        principal.removeCallbacks(rotador)
        anunciando?.let { cb -> runCatching { adaptador?.bluetoothLeAdvertiser?.stopAdvertising(cb) } }
        anunciando = null
        anuncioLargo?.let { cb -> runCatching { adaptador?.bluetoothLeAdvertiser?.stopAdvertisingSet(cb) } }
        anuncioLargo = null
        escaneando?.let { cb -> runCatching { adaptador?.bluetoothLeScanner?.stopScan(cb) } }
        escaneando = null
        escaneandoIphones?.let { cb -> runCatching { adaptador?.bluetoothLeScanner?.stopScan(cb) } }
        escaneandoIphones = null
        runCatching { servidor?.close() }
        servidor = null
        Log.i(TAG, "Bluetooth LE apagado")
    }

    companion object {
        private const val TAG = "MedioBle"

        /** 0xFFFF: el identificador de fabricante que el SIG reserva para uso interno y pruebas. */
        const val EMPRESA = AnuncioBle.EMPRESA
        private const val ROTACION_MS = 500L
    }
}
