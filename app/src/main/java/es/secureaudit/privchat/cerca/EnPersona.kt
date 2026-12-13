package es.secureaudit.privchat.cerca

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import es.secureaudit.p2pmsg.transport.MedioRedLocal
import es.secureaudit.p2pmsg.transport.TransporteCerca
import es.secureaudit.privchat.chat.ChatEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * El modo «En persona» visto desde la app (docs/diseno-sin-internet.md §7):
 * se enciende para un contacto concreto, con plazo, y nunca en general. Aquí
 * viven las cosas que el transporte no sabe: que la red local va siempre,
 * que Bluetooth va solo si hay permisos y está encendido, y que el secreto
 * del par lo deriva el motor.
 *
 * No se guarda nada: al reiniciar el proceso el modo está apagado, que es lo
 * que el diseño exige («nunca sobrevive a un reinicio»).
 */
class EnPersona(
    private val context: Context,
    private val engine: ChatEngine,
    val transporte: TransporteCerca,
) {
    enum class Duracion(val minutos: Int) {
        CUARTO(15), HORA(60), CUATRO_HORAS(240);

        companion object {
            fun de(minutos: Int): Duracion = entries.firstOrNull { it.minutos == minutos } ?: HORA
        }
    }

    val estado: StateFlow<TransporteCerca.Estado> get() = transporte.estado

    /**
     * Por dónde buscar al contacto (petición del usuario, 28-09): las dos vías a
     * la vez, o solo una. Con las dos, si hay enlace por Wi-Fi y por Bluetooth
     * el transporte se queda con el de Wi-Fi, que es más rápido.
     */
    enum class Via(val medios: Set<String>?) {
        AUTOMATICA(null), WIFI(setOf(MEDIO_RED)), BLUETOOTH(setOf(MEDIO_BLE))
    }

    var via: Via = Via.AUTOMATICA
        private set

    fun elegirVia(v: Via) {
        via = v
        transporte.usarSoloMedios(v.medios)
    }

    /** Si este teléfono está en una wifi (o tiene su propio punto de acceso encendido). */
    fun enUnaWifi(): Boolean {
        if (redAqui != null) return true
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return false
        return runCatching {
            @Suppress("DEPRECATION")
            cm.allNetworks.any { n -> cm.getNetworkCapabilities(n)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true }
        }.getOrDefault(false)
    }

    /** Si el Bluetooth está encendido. */
    fun bluetoothEncendido(): Boolean =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager)?.adapter?.isEnabled == true

    /** Tras dar permiso o encender el Bluetooth con el modo ya encendido: que el medio entre. */
    fun refrescarMedios() {
        if (estado.value.objetivos.isNotEmpty()) asegurarMedios()
    }

    private var redLocal: MedioRedLocal? = null
    private var ble: MedioBle? = null

    fun tienePermisosBle(): Boolean = PERMISOS_BLE.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Enciende el modo con [peerId] hasta dentro de [duracion]. False si el contacto aún no tiene identidad conocida. */
    fun encender(peerId: String, direccion: String?, duracion: Duracion): Boolean {
        val dir = direccion ?: return false
        if (engine.clavesCercaCon(peerId) == null) return false
        asegurarMedios()
        // Las claves se piden cada vez: la semilla del par se renueva
        // mientras el modo está encendido (docs/diseno-sin-internet.md §6.5).
        transporte.activarContacto(peerId, dir, { engine.clavesCercaCon(peerId) }, System.currentTimeMillis() + duracion.minutos * 60_000L)
        return true
    }

    fun apagar(direccion: String) {
        transporte.desactivarContacto(direccion)
        // Sin nadie con quien hablar en persona, la red creada aquí sobra (fallo 86).
        if (estado.value.objetivos.none { !it.invitacion }) cerrarRedAqui()
    }

    fun apagarTodo() {
        transporte.parar()
        cerrarRedAqui()
    }

    /** Mientras se muestra un QR compacto: quien lo escanee puede pedir el resto por el enlace (§6.4). */
    fun mostrandoInvitacion(inviteId: String) {
        asegurarMedios()
        transporte.anunciarInvitacion(inviteId, System.currentTimeMillis() + INVITACION_MS)
    }

    fun invitacionRetirada(inviteId: String) = transporte.quitarInvitacion(inviteId)

    /** Acabo de escanear un QR compacto: si el que lo muestra está cerca, el resto llega por el enlace. */
    fun invitacionEscaneada(inviteId: String, onionInvitador: String) {
        asegurarMedios()
        transporte.buscarInvitacion(inviteId, onionInvitador, System.currentTimeMillis() + INVITACION_MS)
    }

    /** Un contacto nuevo llegó por el enlace de una invitación: que el enlace responda por su dirección. */
    fun contactoNuevoPorInvitacion(inviteId: String, direccion: String?) {
        if (direccion != null) transporte.reasignarInvitacion(inviteId, direccion)
    }

    fun mantenimiento() {
        transporte.mantenimiento()
        // Sin nadie con quien hablar, la red creada aquí sobra.
        if (estado.value.objetivos.none { !it.invitacion }) cerrarRedAqui()
    }

    /**
     * La red creada desde este teléfono, si la hay: nombre y contraseña para
     * que el otro se una. Observable (fallo 86): la pantalla guardaba su propia
     * copia y seguía enseñando una red que Android ya había cerrado.
     */
    private val _redAqui = MutableStateFlow<Pair<String, String>?>(null)
    val redAquiFlujo: StateFlow<Pair<String, String>?> = _redAqui.asStateFlow()
    val redAqui: Pair<String, String>? get() = _redAqui.value

    /**
     * La reserva del punto de acceso. **Hay que sujetarla**: cuando el
     * recolector de basura se la lleva, su finalizador llama a
     * `stopLocalOnlyHotspot` y la red desaparece a los pocos segundos. Eso es
     * justo lo que pasaba (fallo 86): R8 quitó este campo porque solo se
     * escribía, ya que la función que lo cerraba no la llamaba nadie. Ahora la
     * leen `apagar`, `mantenimiento` y `apagarTodo`, y una regla de R8 la fija.
     */
    @Volatile
    private var reservaRed: android.net.wifi.WifiManager.LocalOnlyHotspotReservation? = null

    /**
     * «Crear red aquí» solo desde Android 13: antes, `startLocalOnlyHotspot`
     * exige el permiso de ubicación, que esta app no pide ni va a pedir
     * (docs/diseno-sin-internet.md §2 de la posición de partida). En Android
     * 11 y 12 el botón no se ofrece, en vez de ofrecerse y no hacer nada.
     */
    val redAquiPosible: Boolean get() = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU

    fun tienePermisoRedAqui(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED

    /**
     * «Crear red aquí» (docs/diseno-sin-internet.md §7.1, pregunta 4): un
     * punto de acceso wifi **sin internet** desde este teléfono, con nombre y
     * contraseña que pone el sistema, para que el otro se una y los dos se
     * encuentren por la red local. Android no deja elegir el nombre ni que
     * tenga salida, que es justo lo que se quiere.
     */
    @android.annotation.SuppressLint("MissingPermission")
    fun crearRedAqui(alListo: (Pair<String, String>) -> Unit, alFallo: () -> Unit) {
        redAqui?.let { alListo(it); return }
        val wifi = context.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager ?: return alFallo()
        try {
            wifi.startLocalOnlyHotspot(
                object : android.net.wifi.WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(reservation: android.net.wifi.WifiManager.LocalOnlyHotspotReservation) {
                        reservaRed = reservation
                        val cfg = reservation.softApConfiguration
                        @Suppress("DEPRECATION")
                        val nombre = cfg.ssid ?: ""
                        val datos = nombre to (cfg.passphrase ?: "")
                        _redAqui.value = datos
                        Log.i(TAG, "Red local creada aquí")
                        alListo(datos)
                    }

                    override fun onFailed(reason: Int) {
                        Log.w(TAG, "No se pudo crear la red aquí: $reason")
                        alFallo()
                    }

                    override fun onStopped() {
                        Log.i(TAG, "La red creada aquí se ha cerrado")
                        _redAqui.value = null
                        reservaRed = null
                    }
                },
                null,
            )
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo pedir la red aquí", e)
            alFallo()
        }
    }

    fun cerrarRedAqui() {
        reservaRed?.let { runCatching { it.close() } }
        reservaRed = null
        _redAqui.value = null
    }

    /** Con qué contactos está encendido ahora (dirección → hasta cuándo). */
    fun activos(): Map<String, Long> = estado.value.objetivos.filter { !it.invitacion }.associate { it.direccion to it.hastaMs }

    private fun asegurarMedios() {
        if (redLocal == null) {
            redLocal = MedioRedLocal().also { transporte.anadirMedio(it) }
        }
        if (ble == null && tienePermisosBle() && bluetoothEncendido()) {
            val medio = MedioBle(context)
            if (medio.disponible) {
                ble = medio
                transporte.anadirMedio(medio)
            } else {
                Log.i(TAG, "Bluetooth apagado o sin anunciador: «En persona» va solo por la red local")
            }
        }
    }

    companion object {
        private const val TAG = "EnPersona"
        const val MEDIO_RED = "red-local"
        const val MEDIO_BLE = "bluetooth-le"
        private const val INVITACION_MS = 10 * 60_000L
        val PERMISOS_BLE = arrayOf(
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
    }
}
