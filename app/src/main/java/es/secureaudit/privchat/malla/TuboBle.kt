package es.secureaudit.privchat.malla

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.UUID

/**
 * El «tubo» hacia un nodo de la malla por Bluetooth LE: Meshtastic
 * (docs/diseno-meshtastic.md §11) o MeshCore (docs/diseno-meshcore.md §3); lo
 * dice el servicio que tenga el nodo ([red]).
 *
 * **MeshCore** usa el servicio UART de Nordic: se escribe cada trama entera
 * en `RX` y cada notificación de `TX` es una trama entera del nodo.
 *
 * **Meshtastic**: cliente GATT del servicio del nodo. Tres características:
 *
 * - `ToRadio`: se **escribe** cada mensaje entero (sin cabecera de cable).
 * - `FromRadio`: se **lee** hasta que devuelve vacío; cada lectura es un mensaje.
 * - `FromNum`: **avisa** (notificación) de que hay algo que leer.
 *
 * Android solo admite una operación GATT en vuelo: aquí van en cola y cada
 * respuesta dispara la siguiente. Tras cada escritura se lee hasta vaciar,
 * que es lo que hace la app oficial y lo que trae la configuración después
 * de `want_config_id`.
 *
 * El nodo exige cifrado en sus características: si el teléfono no está
 * emparejado con él, la primera lectura hace saltar el diálogo del PIN
 * (123456 en los nodos sin pantalla) y la pila repite la operación al
 * emparejar. Quien abre el tubo ([Malla]) empareja antes para que el diálogo
 * salga con la pantalla delante y no en segundo plano.
 */
@SuppressLint("MissingPermission")
class TuboBle private constructor(
    private val alMensaje: (ByteArray) -> Unit,
    private val alListo: (TuboBle) -> Unit,
    private val alCaida: (String) -> Unit,
) : TuboMalla {

    private val principal = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var aRadio: BluetoothGattCharacteristic? = null
    private var deRadio: BluetoothGattCharacteristic? = null

    /** El nodo es MeshCore (servicio UART de Nordic): ni lecturas ni `FromNum`, todo llega por notificación. */
    @Volatile private var meshCore = false
    override val red: RadioMalla.Red get() = if (meshCore) RadioMalla.Red.MESHCORE else RadioMalla.Red.MESHTASTIC

    @Volatile override var activo: Boolean = false
        private set
    private var cerrado = false

    /** Operaciones GATT pendientes; cada una devuelve si la pila la aceptó. */
    private val cola = ArrayDeque<() -> Boolean>()
    private var enVuelo = false
    private var drenando = false
    private var mtu = 23

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                Log.i(TAG, "Conectado al nodo; se pide MTU")
                principal.post { if (!g.requestMtu(MTU_PEDIDA)) descubrir(g) }
            } else {
                Log.i(TAG, "Desconectado del nodo (estado $status)")
                caer("desconectado ($status)")
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            this@TuboBle.mtu = if (status == BluetoothGatt.GATT_SUCCESS) mtu else 23
            principal.post { descubrir(g) }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val uart = g.getService(MESHCORE_SERVICIO)
            if (g.getService(SERVICIO) == null && uart != null) {
                val rx = uart.getCharacteristic(MESHCORE_RX)
                val tx = uart.getCharacteristic(MESHCORE_TX)
                if (rx == null || tx == null) { caer("servicio UART sin sus características"); return }
                meshCore = true
                aRadio = rx
                g.setCharacteristicNotification(tx, true)
                val cccdTx = tx.getDescriptor(CCCD)
                if (cccdTx == null) { caer("sin descriptor de notificación"); return }
                Log.w(TAG, "El nodo es MeshCore")
                encolar { activarAvisos(g, cccdTx) }
                return
            }
            val servicio = g.getService(SERVICIO)
            val a = servicio?.getCharacteristic(A_RADIO)
            val de = servicio?.getCharacteristic(DE_RADIO)
            val num = servicio?.getCharacteristic(DE_NUMERO)
            if (servicio == null || a == null || de == null || num == null) {
                caer("no es un nodo Meshtastic (sin su servicio)")
                return
            }
            aRadio = a; deRadio = de
            // Avisos de FromNum: la notificación local y el descriptor en el nodo.
            g.setCharacteristicNotification(num, true)
            val cccd = num.getDescriptor(CCCD)
            if (cccd == null) { caer("sin descriptor de notificación"); return }
            encolar { activarAvisos(g, cccd) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                // 5 / 15 / 8: hace falta emparejar; la pila lo pide y repite. Si no, se cae.
                if (status !in setOf(5, 8, 15)) { terminar(); caer("no se pudo activar la notificación ($status)"); return }
            }
            val primera = !activo
            activo = true
            terminar()
            if (primera) {
                Log.w(TAG, "Tubo Bluetooth listo (MTU $mtu)")
                alListo(this@TuboBle)
                drenar()
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (c.uuid == MESHCORE_TX) entregar(value)
            else if (c.uuid == DE_NUMERO) drenar()
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            if (c.uuid == MESHCORE_TX) entregar(c.value ?: ByteArray(0))
            else if (c.uuid == DE_NUMERO) drenar()
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) =
            leido(c, value, status)

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) leido(c, c.value ?: ByteArray(0), status)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) Log.w(TAG, "Escritura al nodo con estado $status")
            terminar()
            // Lo que el nodo conteste a lo escrito.
            drenar()
        }
    }

    /**
     * Pide los servicios del nodo **sin la copia guardada** de Android: un
     * nodo emparejado que cambió de firmware (Meshtastic ↔ MeshCore) seguía
     * pareciendo el de antes, porque Android guarda los servicios de los
     * aparatos emparejados (visto el 12-10 con el Realme). `refresh` no es
     * pública; es lo que hacen las apps de Meshtastic y de nRF. Si no está,
     * se sigue sin ella.
     */
    private fun descubrir(g: BluetoothGatt) {
        val vaciada = runCatching { g.javaClass.getMethod("refresh").invoke(g) as? Boolean }.getOrNull() == true
        if (vaciada) principal.postDelayed({ if (!cerrado) g.discoverServices() }, 300) else g.discoverServices()
    }

    private fun activarAvisos(g: BluetoothGatt, cccd: BluetoothGattDescriptor): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == android.bluetooth.BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }

    /** Una trama de MeshCore: cada notificación es una entera. */
    private fun entregar(value: ByteArray) {
        if (value.isEmpty()) return
        runCatching { alMensaje(value) }.onFailure { Log.w(TAG, "El cliente rechazó una trama del nodo", it) }
    }

    private fun leido(c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
        if (c.uuid != DE_RADIO) { terminar(); return }
        if (status != BluetoothGatt.GATT_SUCCESS) {
            Log.w(TAG, "Lectura del nodo con estado $status")
            drenando = false
            terminar()
            return
        }
        if (value.isEmpty()) {
            drenando = false
            terminar()
            return
        }
        terminar()
        runCatching { alMensaje(value) }.onFailure { Log.w(TAG, "El cliente rechazó un mensaje del nodo", it) }
        // Hay más hasta que venga vacío.
        encolar { leer() }
    }

    private fun leer(): Boolean {
        val g = gatt ?: return false
        val de = deRadio ?: return false
        @Suppress("DEPRECATION")
        return g.readCharacteristic(de)
    }

    /** Vacía FromRadio: una lectura detrás de otra hasta que venga vacío. */
    private fun drenar() {
        if (meshCore) return
        principal.post {
            if (drenando || !activo || cerrado) return@post
            drenando = true
            encolar { leer() }
        }
    }

    // ------------------------------------------------------------ la cola

    private fun encolar(op: () -> Boolean) {
        principal.post {
            cola.addLast(op)
            siguiente()
        }
    }

    private fun terminar() {
        principal.post {
            enVuelo = false
            siguiente()
        }
    }

    private fun siguiente() {
        if (enVuelo || cerrado) return
        val op = cola.removeFirstOrNull() ?: return
        enVuelo = true
        val aceptada = runCatching { op() }.getOrDefault(false)
        if (!aceptada) {
            // La pila no la ha cogido: no habrá respuesta, así que no se espera.
            enVuelo = false
            drenando = false
            principal.post { siguiente() }
        }
    }

    // ------------------------------------------------------------ TuboMalla

    override fun enviar(mensaje: ByteArray): Boolean {
        if (!activo || cerrado) return false
        if (mensaje.size > mtu - 3) {
            Log.w(TAG, "Mensaje de ${mensaje.size} B no cabe en la MTU $mtu")
            return false
        }
        encolar {
            val g = gatt ?: return@encolar false
            val a = aRadio ?: return@encolar false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(a, mensaje, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == android.bluetooth.BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                a.value = mensaje
                a.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION")
                g.writeCharacteristic(a)
            }
        }
        return true
    }

    override fun cerrar() {
        principal.post {
            if (cerrado) return@post
            cerrado = true
            activo = false
            cola.clear()
            runCatching { gatt?.disconnect() }
            runCatching { gatt?.close() }
            gatt = null
        }
    }

    private fun caer(motivo: String) {
        val estabaActivo = activo || !cerrado
        cerrar()
        if (estabaActivo) alCaida(motivo)
    }

    companion object {
        private const val TAG = "TuboBle"
        /** Lo máximo que Android deja pedir; el nodo da 512 y sobra para un `ToRadio`. */
        private const val MTU_PEDIDA = 517

        val SERVICIO: UUID = UUID.fromString("6ba1b218-15a8-461f-9fa8-5dcae273eafd")
        val A_RADIO: UUID = UUID.fromString("f75c76d2-129e-4dad-a1dd-7866124401e7")
        val DE_RADIO: UUID = UUID.fromString("2c55e69e-4993-11ed-b878-0242ac120002")
        val DE_NUMERO: UUID = UUID.fromString("ed9da18c-a800-4f66-a670-aa7547e34453")

        /** MeshCore, firmware «compañero» por Bluetooth: el servicio UART de Nordic. */
        val MESHCORE_SERVICIO: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val MESHCORE_RX: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
        val MESHCORE_TX: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        /**
         * Abre el tubo hacia [aparato]. [alListo] se llama una vez, cuando ya
         * se puede escribir; [alCaida], si se pierde después (o si no llegó a
         * abrirse), con el motivo.
         */
        fun abrir(
            context: Context,
            aparato: BluetoothDevice,
            alMensaje: (ByteArray) -> Unit,
            alListo: (TuboBle) -> Unit,
            alCaida: (String) -> Unit,
        ): TuboBle {
            val t = TuboBle(alMensaje, alListo, alCaida)
            t.principal.post {
                t.gatt = aparato.connectGatt(context, false, t.callback, BluetoothDevice.TRANSPORT_LE)
                if (t.gatt == null) t.caer("no se pudo abrir GATT")
            }
            return t
        }
    }
}
