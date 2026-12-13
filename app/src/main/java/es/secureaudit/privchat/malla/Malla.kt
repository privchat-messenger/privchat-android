package es.secureaudit.privchat.malla

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import es.secureaudit.p2pmsg.storage.SecureStorage
import es.secureaudit.privchat.chat.ChatEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * La malla LoRa vista desde la app (docs/diseno-meshtastic.md §7, §8): el
 * interruptor «Usar la malla», el nodo emparejado y su conexión por
 * Bluetooth, y lo que la pantalla de Ajustes → Malla enseña y propone.
 *
 * Lo que se guarda (en el almacén cifrado): el interruptor y la dirección
 * Bluetooth del nodo. Lo demás se lee del nodo cada vez que se conecta.
 *
 * - El interruptor manda sobre la **emisión** ([TransporteMalla.encendido]);
 *   la conexión al nodo se mantiene mientras esté encendido o mientras la
 *   pantalla de la malla esté abierta (para emparejar y mirar el nodo).
 * - Quién puede hablar por la malla: los contactos con dirección y sesión
 *   ([ChatEngine.clavesMallaCon]): se sella con la clave del par renovada si
 *   la hay y se reconoce con todas las del par (fallo 107).
 */
@SuppressLint("MissingPermission")
class Malla(
    private val context: Context,
    private val engine: ChatEngine,
    private val storage: SecureStorage,
    val transporte: TransporteMalla,
) {
    enum class Conexion { SIN_NODO, DESCONECTADO, CONECTANDO, CONECTADO, LISTO }

    class NodoVisto(val direccion: String, val nombre: String, val emparejado: Boolean)

    data class Estado(
        val encendido: Boolean = false,
        /** Dirección Bluetooth del nodo emparejado y el nombre con que se vio. */
        val nodo: String? = null,
        val nombreNodo: String? = null,
        val conexion: Conexion = Conexion.SIN_NODO,
        val buscando: Boolean = false,
        val encontrados: List<NodoVisto> = emptyList(),
        /** El último motivo por el que se cayó o no se pudo abrir la conexión. */
        val fallo: String? = null,
        /** Sube con cada cambio en el nodo (batería, nombre…) para que la pantalla se repinte. */
        val cambio: Int = 0,
    )

    private val _estado = MutableStateFlow(Estado())
    val estado: StateFlow<Estado> = _estado.asStateFlow()

    private val adaptador: BluetoothAdapter? = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    private val principal = Handler(Looper.getMainLooper())

    @Volatile private var tubo: TuboBle? = null
    @Volatile private var conectando = false
    private var conectandoDesdeMs = 0L
    private var ultimoIntentoMs = 0L
    private var escaneando: ScanCallback? = null

    /** Mientras la pantalla de la malla está abierta se mantiene la conexión aunque el interruptor esté apagado. */
    @Volatile var pantallaAbierta: Boolean = false

    /** Las mallas propias (docs/diseno-meshtastic.md §21): crear, usar la de un contacto, quitar. */
    val propias = es.secureaudit.privchat.malla.MallasPropias(storage) { transporte.radio }

    init {
        val encendido = storage.getSetting(AJUSTE_ENCENDIDO) == "1"
        val nodo = storage.getSetting(AJUSTE_NODO)?.takeIf { it.isNotBlank() }
        val nombre = storage.getSetting(AJUSTE_NOMBRE)
        transporte.encendido = encendido
        transporte.contactos = {
            engine.state.value.contacts.mapNotNull { c ->
                val dir = c.address ?: return@mapNotNull null
                TransporteMalla.Contacto(c.peerId, dir, { engine.clavesMallaCon(c.peerId) }, canal = propias.canalDe(c.peerId))
            }
        }
        // Por radio solo con los contactos marcados; se marcan solos al oírlos (fallo 105).
        transporte.soloCon = { porRadioCon(it) }
        transporte.alContactoOido = { if (!porRadioCon(it)) ponerPorRadioCon(it, true) }
        // Oírle por el canal de su malla propia es saber que la ha aceptado (§21.5).
        transporte.alOidoEnCanal = { peerId, canal -> runCatching { propias.anotarOido(peerId, canal) } }
        _estado.value = Estado(
            encendido = encendido,
            nodo = nodo,
            nombreNodo = nombre,
            conexion = if (nodo == null) Conexion.SIN_NODO else Conexion.DESCONECTADO,
        )
    }

    /** Al arrancar el servicio: si está encendido y hay nodo, a conectar. */
    fun arrancar() = mantenimiento()

    /** Si a [peerId] se le envía por radio (fallo 105). Apagado de fábrica; se enciende solo al oírle. */
    fun porRadioCon(peerId: String): Boolean = storage.getSetting(AJUSTE_CON + peerId) == "1"

    fun ponerPorRadioCon(peerId: String, si: Boolean) {
        storage.setSetting(AJUSTE_CON + peerId, if (si) "1" else "0")
        _estado.update { it.copy(cambio = it.cambio + 1) }
    }


    /** Un contacto que va por una malla propia y lo que se sabe de él en ella (si ya la usa, si no contesta por ella). */
    class ContactoEnPropia(val peerId: String, val nombre: String, val uso: es.secureaudit.privchat.malla.MallasPropias.Uso)

    /** Una malla propia para la pantalla: su índice en el nodo, la malla y los contactos que van por ella. */
    class PropiaEnPantalla(val indice: Int, val malla: es.secureaudit.privchat.malla.MallaPropia, val contactos: List<ContactoEnPropia>)

    /** Las mallas propias guardadas, con quién va por cada una y si ya la usa (diseño §21.5). */
    fun mallasPropias(): List<PropiaEnPantalla> {
        val contactos = engine.state.value.contacts.filter { it.address != null }
        val ahora = System.currentTimeMillis()
        return runCatching { propias.listar() }.getOrDefault(emptyList()).map { p ->
            PropiaEnPantalla(p.indice, p.malla, contactos.filter { propias.canalAsignado(it.peerId) == p.indice }.map {
                ContactoEnPropia(it.peerId, it.nombreVisible ?: it.name, propias.uso(it.peerId, transporte, ahora) ?: es.secureaudit.privchat.malla.MallasPropias.Uso.SIN_NOTICIAS)
            })
        }
    }

    /** La malla propia por la que va [peerId], con lo que se sabe de él en ella; null si va por la de todos. */
    fun mallaPropiaCon(peerId: String): Pair<PropiaEnPantalla, ContactoEnPropia>? {
        val p = runCatching { propias.propiaDe(peerId) }.getOrNull() ?: return null
        val propia = mallasPropias().firstOrNull { it.indice == p.indice } ?: return null
        val c = propia.contactos.firstOrNull { it.peerId == peerId } ?: return null
        return propia to c
    }

    /**
     * Deja de usar con [peerId] su malla propia: vuelve a la de todos. Si
     * nadie más iba por ella (o es aparte), se quita también del nodo.
     */
    fun dejarMallaPropia(peerId: String, alHecho: (Boolean) -> Unit) {
        val p = runCatching { propias.propiaDe(peerId) }.getOrNull() ?: return
        val otros = engine.state.value.contacts.any { it.peerId != peerId && it.address != null && propias.canalAsignado(it.peerId) == p.indice }
        if (p.malla.aparte || !otros) {
            quitarMallaPropia(p.indice, alHecho)
        } else {
            runCatching { propias.asignar(peerId, 0) }
            _estado.update { it.copy(cambio = it.cambio + 1) }
            alHecho(true)
        }
    }

    /** Quita la malla propia [indice] del nodo y del almacén; sus contactos vuelven a la malla de todos. */
    fun quitarMallaPropia(indice: Int, alHecho: (Boolean) -> Unit) {
        propias.quitarConNodo(indice) { enNodo -> alHecho(enNodo); _estado.update { it.copy(cambio = it.cambio + 1) } }
        _estado.update { it.copy(cambio = it.cambio + 1) }
    }

    /** Los contactos con dirección, para la lista de la pantalla: (peerId, nombre). */
    fun contactosParaRadio(): List<Pair<String, String>> =
        engine.state.value.contacts.filter { it.address != null }.map { it.peerId to (it.nombreVisible ?: it.name) }

    // ------------------------------------------------------------ ajustes

    fun encender(si: Boolean) {
        storage.setSetting(AJUSTE_ENCENDIDO, if (si) "1" else "0")
        transporte.encendido = si
        _estado.update { it.copy(encendido = si) }
        if (si) mantenimiento() else if (!pantallaAbierta) desconectar()
    }

    /** Guarda [nodo] como el nodo de este teléfono y se conecta. */
    fun emparejar(nodo: NodoVisto) {
        pararBusqueda()
        storage.setSetting(AJUSTE_NODO, nodo.direccion)
        storage.setSetting(AJUSTE_NOMBRE, nodo.nombre)
        desconectar()
        _estado.update { it.copy(nodo = nodo.direccion, nombreNodo = nodo.nombre, conexion = Conexion.DESCONECTADO, fallo = null, encontrados = emptyList()) }
        conectar()
    }

    fun olvidar() {
        desconectar()
        storage.setSetting(AJUSTE_NODO, "")
        storage.setSetting(AJUSTE_NOMBRE, "")
        _estado.update { it.copy(nodo = null, nombreNodo = null, conexion = Conexion.SIN_NODO, fallo = null) }
    }

    // ------------------------------------------------------------ permisos y Bluetooth

    fun tienePermisos(): Boolean = PERMISOS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    fun bluetoothEncendido(): Boolean = adaptador?.isEnabled == true

    // ------------------------------------------------------------ buscar

    /**
     * Busca nodos Meshtastic durante [segundos] (anuncian su servicio) y
     * añade los que ya estén emparejados con el teléfono por si el escaneo
     * no los ve (en Android 11 el escaneo exige ubicación, que esta app no
     * pide).
     */
    fun buscar(segundos: Int = 12) {
        if (escaneando != null) return
        val adaptador = adaptador ?: return
        val emparejados = runCatching { adaptador.bondedDevices }.getOrNull().orEmpty()
            .filter { it.type != BluetoothDevice.DEVICE_TYPE_CLASSIC }
            .map { NodoVisto(it.address, it.name ?: it.address, true) }
        _estado.update { it.copy(buscando = true, encontrados = emparejados, fallo = null) }
        val escaner = adaptador.bluetoothLeScanner
        if (escaner == null || !tienePermisos()) {
            _estado.update { it.copy(buscando = false) }
            return
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = visto(result)
            override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { visto(it) }
            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "El escaneo de nodos falló: $errorCode")
                principal.post { pararBusqueda() }
            }
        }
        // Nodos Meshtastic y MeshCore (servicio UART de Nordic): la app habla con los dos.
        val filtros = listOf(
            ScanFilter.Builder().setServiceUuid(ParcelUuid(TuboBle.SERVICIO)).build(),
            ScanFilter.Builder().setServiceUuid(ParcelUuid(TuboBle.MESHCORE_SERVICIO)).build(),
        )
        val ajustes = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        val ok = runCatching { escaner.startScan(filtros, ajustes, callback) }.isSuccess
        if (!ok) { _estado.update { it.copy(buscando = false) }; return }
        escaneando = callback
        principal.postDelayed({ pararBusqueda() }, segundos * 1000L)
    }

    private fun visto(r: ScanResult) {
        val d = r.device ?: return
        val nombre = r.scanRecord?.deviceName ?: d.name ?: d.address
        _estado.update { e ->
            if (e.encontrados.any { it.direccion == d.address }) {
                e.copy(encontrados = e.encontrados.map { if (it.direccion == d.address && it.nombre == it.direccion) NodoVisto(d.address, nombre, it.emparejado) else it })
            } else {
                e.copy(encontrados = e.encontrados + NodoVisto(d.address, nombre, d.bondState == BluetoothDevice.BOND_BONDED))
            }
        }
    }

    fun pararBusqueda() {
        val cb = escaneando ?: run { _estado.update { it.copy(buscando = false) }; return }
        escaneando = null
        runCatching { adaptador?.bluetoothLeScanner?.stopScan(cb) }
        _estado.update { it.copy(buscando = false) }
    }

    // ------------------------------------------------------------ conectar

    /** Abre la conexión con el nodo guardado si no está ya abierta. Empareja antes si hace falta. */
    fun conectar() {
        val direccion = _estado.value.nodo ?: return
        if (conectando || tubo?.activo == true) return
        if (!tienePermisos() || !bluetoothEncendido()) return
        val adaptador = adaptador ?: return
        val aparato = runCatching { adaptador.getRemoteDevice(direccion) }.getOrNull() ?: return
        conectando = true
        conectandoDesdeMs = System.currentTimeMillis()
        ultimoIntentoMs = conectandoDesdeMs
        _estado.update { it.copy(conexion = Conexion.CONECTANDO, fallo = null) }
        if (aparato.bondState == BluetoothDevice.BOND_BONDED) {
            abrirTubo(aparato)
        } else {
            emparejarYAbrir(aparato)
        }
    }

    /**
     * El diálogo del PIN del sistema; al quedar emparejado se abre el tubo.
     *
     * El receptor va **exportado** (fallo 96): `ACTION_BOND_STATE_CHANGED` lo
     * manda el sistema, y a un receptor `RECEIVER_NOT_EXPORTED` no le llega,
     * así que tras meter el PIN la pantalla se quedaba en «Conectando…». Y el
     * diálogo del PIN caduca a los 30 s (fallo 98): si no hay emparejamiento
     * en ese plazo, se dice y se puede repetir ([mantenimiento]).
     */
    @Suppress("DEPRECATION")
    private fun emparejarYAbrir(aparato: BluetoothDevice) {
        val receptor = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val d = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                if (d.address != aparato.address) return
                when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)) {
                    BluetoothDevice.BOND_BONDED -> {
                        runCatching { context.unregisterReceiver(this) }
                        receptorEmparejamiento = null
                        Log.w(TAG, "Nodo ${aparato.address} emparejado")
                        abrirTubo(aparato)
                    }
                    BluetoothDevice.BOND_NONE -> {
                        runCatching { context.unregisterReceiver(this) }
                        receptorEmparejamiento = null
                        conectando = false
                        _estado.update { it.copy(conexion = Conexion.DESCONECTADO, fallo = context.getString(es.secureaudit.privchat.R.string.malla_pin_caduco)) }
                    }
                }
            }
        }
        receptorEmparejamiento?.let { runCatching { context.unregisterReceiver(it) } }
        receptorEmparejamiento = receptor
        ContextCompat.registerReceiver(context, receptor, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        if (!aparato.createBond()) {
            runCatching { context.unregisterReceiver(receptor) }
            receptorEmparejamiento = null
            conectando = false
            _estado.update { it.copy(conexion = Conexion.DESCONECTADO, fallo = context.getString(es.secureaudit.privchat.R.string.malla_pin_caduco)) }
        }
    }

    private var receptorEmparejamiento: BroadcastReceiver? = null

    private fun abrirTubo(aparato: BluetoothDevice) {
        // El cliente se crea cuando el tubo sabe de qué red es el nodo (su servicio Bluetooth).
        var actual: RadioMalla? = null
        val t = TuboBle.abrir(
            context,
            aparato,
            alMensaje = { actual?.recibir(it) },
            alListo = { abierto ->
                val cliente = RadioMalla.para(abierto).also { actual = it }
                conectando = false
                _estado.update { it.copy(conexion = Conexion.CONECTADO, fallo = null) }
                // Los avisos de la pantalla ANTES de dárselo al transporte, que los encadena (fallo 97).
                cliente.alListo = {
                    _estado.update { it.copy(conexion = Conexion.LISTO, cambio = it.cambio + 1) }
                    // Un nodo MeshCore no trae las mallas propias de otro nodo: se le ponen (§21).
                    if (cliente.red == RadioMalla.Red.MESHCORE) propias.reponerEnNodo()
                }
                cliente.alCambio = { _estado.update { it.copy(cambio = it.cambio + 1) } }
                transporte.conectar(cliente)
                cliente.arrancar()
                // Como aviso y no como información: en release R8 quita Log.i y
                // este hito es lo primero que se mira cuando algo no va.
                Log.w(TAG, "Nodo ${aparato.address} conectado; se pide su configuración")
            },
            alCaida = { motivo ->
                conectando = false
                // El motivo tecnico (en español, del GATT) va al registro; la
                // pantalla dice lo que pasa en el idioma de la app (2.22.1, §4.125).
                Log.w(TAG, "Nodo caido: $motivo")
                if (tubo?.activo != true) {
                    _estado.update {
                        it.copy(
                            conexion = if (it.nodo == null) Conexion.SIN_NODO else Conexion.DESCONECTADO,
                            fallo = context.getString(es.secureaudit.privchat.R.string.malla_fallo_caida),
                        )
                    }
                }
            },
        )
        tubo = t
    }

    fun desconectar() {
        transporte.desconectar()
        tubo?.cerrar()
        tubo = null
        conectando = false
        _estado.update { it.copy(conexion = if (it.nodo == null) Conexion.SIN_NODO else Conexion.DESCONECTADO) }
    }

    /**
     * Lo que no avisa solo, desde el latido del servicio (cada 30 s): el
     * mantenimiento del transporte (FALTAN, olvidos) y volver a conectar
     * con el nodo cuando se perdió, si toca mantener la conexión.
     */
    fun mantenimiento() {
        transporte.mantenimiento()
        val e = _estado.value
        val ahora = System.currentTimeMillis()
        // Un «Conectando…» que no acaba (el PIN caducó, el nodo no contesta): se
        // suelta con su motivo y se vuelve a intentar en la siguiente vuelta.
        if (conectando && ahora - conectandoDesdeMs > PLAZO_CONECTAR_MS) {
            receptorEmparejamiento?.let { runCatching { context.unregisterReceiver(it) } }
            receptorEmparejamiento = null
            conectando = false
            tubo?.cerrar(); tubo = null
            _estado.update { it.copy(conexion = Conexion.DESCONECTADO, fallo = context.getString(es.secureaudit.privchat.R.string.malla_pin_caduco)) }
        }
        val mantener = e.nodo != null && (e.encendido || pantallaAbierta)
        if (!mantener) return
        if (tubo?.activo == true || conectando) return
        if (ahora - ultimoIntentoMs < REINTENTO_MS) return
        conectar()
    }

    // ------------------------------------------------------------ lo del nodo (§8)

    val cliente: ClienteMalla? get() = transporte.nodo

    /** El nodo si es MeshCore (docs/diseno-meshcore.md): la pantalla enseña lo suyo. */
    val nodoMeshCore: ClienteMeshCore? get() = transporte.nodoMeshCore

    /** La región que se propone por el país del teléfono (la SIM o, si no, el idioma); null si no se sabe. */
    fun regionPropuesta(): Int? {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager
        val pais = runCatching { tm?.networkCountryIso?.takeIf { it.isNotBlank() } ?: tm?.simCountryIso?.takeIf { it.isNotBlank() } }.getOrNull()
            ?: java.util.Locale.getDefault().country
        return pais.takeIf { it.isNotBlank() }?.let { Meshtastic.regionDelPais(it) }
    }

    fun cambiarRegion(region: Int, alHecho: (Boolean) -> Unit) {
        val c = cliente ?: return alHecho(false)
        c.cambiarRegion(region) { ok -> principal.post { alHecho(ok) } }
    }

    fun apagarPosicion(alHecho: (Boolean) -> Unit) {
        val c = cliente ?: return alHecho(false)
        c.apagarPosicion { ok -> principal.post { alHecho(ok) } }
    }

    /** Un nombre que no dice nada de quién lo lleva: «Nodo» y los cuatro últimos dígitos del número del nodo. */
    fun nombreNeutro(): Pair<String, String> {
        val hex = (cliente?.miNodo ?: 0L).toString(16).padStart(4, '0').takeLast(4)
        return "Nodo $hex" to hex
    }

    fun ponerNombreNeutro(alHecho: (Boolean) -> Unit) {
        val c = cliente ?: return alHecho(false)
        val (largo, corto) = nombreNeutro()
        c.ponerNombre(largo, corto) { ok -> principal.post { alHecho(ok) } }
    }

    fun parar() {
        pararBusqueda()
        desconectar()
    }

    companion object {
        private const val TAG = "Malla"
        private const val AJUSTE_ENCENDIDO = "malla_encendida"
        private const val AJUSTE_CON = "malla_con_"
        private const val AJUSTE_NODO = "malla_nodo"
        private const val AJUSTE_NOMBRE = "malla_nodo_nombre"
        private const val REINTENTO_MS = 20_000L
        /** Más que los 30 s del diálogo del PIN del sistema (fallo 98). */
        private const val PLAZO_CONECTAR_MS = 40_000L

        /** Sin `BLUETOOTH_ADVERTISE`: aquí solo se busca y se conecta. */
        val PERMISOS = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    }
}
