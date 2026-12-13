package es.secureaudit.privchat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import es.secureaudit.privchat.llamada.BuclePantalla
import es.secureaudit.privchat.llamada.CuentasPantallaComun
import es.secureaudit.privchat.llamada.FuentePantalla
import es.secureaudit.privchat.llamada.ImagenPantalla
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.thread

/**
 * Lo que este teléfono comparte ahora (O333, docs/diseno-compartir-pantalla.md §8.2): mientras es true, PrivChat pone
 * `FLAG_SECURE` en su ventana (sale en negro en lo que se captura) y sus avisos van sin texto ni nombre.
 */
object PantallaPropia {
    private val _compartiendo = MutableStateFlow(false)
    val compartiendo: StateFlow<Boolean> = _compartiendo

    /** Lo compartido no está a la vista (la app elegida pasó a segundo plano): no se manda nada y se dice en la sala. */
    private val _oculta = MutableStateFlow(false)
    val oculta: StateFlow<Boolean> = _oculta

    internal fun compartiendo(si: Boolean) {
        _compartiendo.value = si
        if (!si) _oculta.value = false
    }

    internal fun oculta(si: Boolean) {
        _oculta.value = si
    }
}

/** La pantalla de este teléfono, ya concedida por la persona en el diálogo del sistema. */
class FuenteProyeccion(val proyeccion: MediaProjection) : FuentePantalla

/**
 * El emisor de la pantalla compartida desde Android (O333, §8.3): la proyección pinta en una pantalla virtual del tamaño
 * ya reducido (como mucho 1280×720, o 720×1280 de pie); un hilo propio coge la última imagen como mucho dos veces por
 * segundo y solo con el cable vacío, y [BuclePantalla] decide qué se manda, con [CodificadorPantallaAndroid].
 *
 * Si la persona la corta desde el sistema (`onStop`), llama a [alCaer] con true; si se cae sola, con false. Al girar el teléfono rehace la pantalla
 * virtual con el tamaño nuevo y sale un clave. Si lo capturado deja de verse (la app elegida pasa a segundo plano), no
 * manda nada: quien mira se queda con lo último. Al apagarse la pantalla del teléfono se corta, como al dejar de
 * compartir (§8.3, paso 6): lo siguiente sería la pantalla de bloqueo.
 */
class EmisorPantallaAndroid(private val context: Context) {
    private companion object {
        const val TAG = "PrivChatPantalla"
    }

    @Volatile private var vivo = false
    @Volatile private var visible = true
    @Volatile private var bucle: BuclePantalla? = null
    private var proyeccion: MediaProjection? = null
    private var pantallaVirtual: VirtualDisplay? = null
    private var lector: ImageReader? = null
    private var hiloSistema: HandlerThread? = null
    private var alApagar: BroadcastReceiver? = null
    private val cerrojo = Any()

    /** El tamaño de la pantalla de verdad, en puntos (cambia al girar). */
    private fun tamanoReal(): Pair<Int, Int> {
        val b = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        return b.width() to b.height()
    }

    fun empezar(fuente: FuentePantalla, listo: () -> Boolean, alCaer: (porLaPersona: Boolean) -> Unit, alFotograma: (datos: ByteArray, clave: Boolean, giro: Int) -> Unit) {
        val p = (fuente as? FuenteProyeccion)?.proyeccion ?: error("fuente de pantalla de otra plataforma")
        // Antes de capturar nada: PrivChat pasa a FLAG_SECURE (y sus avisos, a sin texto).
        PantallaPropia.compartiendo(true)
        try {
            arrancar(p, listo, alCaer, alFotograma)
        } catch (e: Throwable) {
            PantallaPropia.compartiendo(false)
            throw e
        }
    }

    private fun arrancar(p: MediaProjection, listo: () -> Boolean, alCaer: (porLaPersona: Boolean) -> Unit, alFotograma: (datos: ByteArray, clave: Boolean, giro: Int) -> Unit) {
        val hilo = HandlerThread("privchat-proyeccion").also { it.start() }
        val manejador = Handler(hilo.looper)
        // Desde Android 14 hay que registrarlo ANTES de crear la pantalla virtual.
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (vivo) {
                    Log.i(TAG, "La proyección se ha parado desde el sistema")
                    parar()
                    runCatching { alCaer(true) }
                }
            }

            override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
                visible = isVisible
                PantallaPropia.oculta(!isVisible)
            }
        }, manejador)
        // La pantalla del teléfono se apaga: se corta, como si la persona hubiera pulsado «Dejar de compartir».
        val apagado = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (vivo) {
                    Log.i(TAG, "Pantalla apagada: se deja de compartir")
                    parar()
                    runCatching { alCaer(true) }
                }
            }
        }
        context.registerReceiver(apagado, IntentFilter(Intent.ACTION_SCREEN_OFF), null, manejador)
        val (rw, rh) = tamanoReal()
        val (tw, th) = CuentasPantallaComun.tamano(rw, rh, vertical = true)
        val r = ImageReader.newInstance(tw, th, PixelFormat.RGBA_8888, 2)
        val dpi = context.resources.displayMetrics.densityDpi
        val vd = p.createVirtualDisplay("privchat-pantalla", tw, th, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, manejador)
            ?: run { r.close(); runCatching { context.unregisterReceiver(apagado) }; hilo.quitSafely(); error("la pantalla virtual no se crea") }
        synchronized(cerrojo) {
            proyeccion = p
            pantallaVirtual = vd
            lector = r
            hiloSistema = hilo
            alApagar = apagado
        }
        val b = BuclePantalla(CodificadorPantallaAndroid(), vertical = true)
        bucle = b
        vivo = true
        visible = true
        thread(name = "privchat-pantalla-compartida", isDaemon = true) {
            val bien = runCatching { capturar(b, listo, alFotograma, rw to rh) }
                .onFailure { Log.w(TAG, "Pantalla compartida caída", it) }.isSuccess
            b.cerrar()
            if (!bien && vivo) {
                parar()
                runCatching { alCaer(false) }
            }
        }
    }

    private fun capturar(b: BuclePantalla, listo: () -> Boolean, alFotograma: (ByteArray, Boolean, Int) -> Unit, inicial: Pair<Int, Int>) {
        var real = inicial
        // La primera captura, a los 600 ms como pronto: que el FLAG_SECURE recién puesto ya esté pintado.
        var ultimo = SystemClock.elapsedRealtime() + 600L - 1000L / CuentasPantallaComun.FPS_MAX
        var ultima: ImagenPantalla? = null
        var argb = IntArray(0)
        while (vivo) {
            Thread.sleep(40)
            if (!vivo) break
            // Al girar: la pantalla virtual, al tamaño nuevo (y [BuclePantalla] abre otro codificador y saca un clave).
            val ahoraReal = tamanoReal()
            if (ahoraReal != real) {
                real = ahoraReal
                val (tw, th) = CuentasPantallaComun.tamano(real.first, real.second, vertical = true)
                synchronized(cerrojo) {
                    val vd = pantallaVirtual ?: return
                    val nuevo = ImageReader.newInstance(tw, th, PixelFormat.RGBA_8888, 2)
                    vd.resize(tw, th, context.resources.displayMetrics.densityDpi)
                    vd.surface = nuevo.surface
                    lector?.close()
                    lector = nuevo
                }
                ultima = null
            }
            val ahora = SystemClock.elapsedRealtime()
            if (ahora - ultimo < 1000L / CuentasPantallaComun.FPS_MAX || !listo()) continue
            ultimo = ahora
            // Lo último que se pintó; si la pantalla no ha cambiado, el sistema no da imagen nueva y vale la de antes.
            val img = synchronized(cerrojo) { lector?.acquireLatestImage() }
            if (img != null) {
                img.use { i ->
                    val plano = i.planes[0]
                    val w = i.width
                    val h = i.height
                    if (argb.size != w * h) argb = IntArray(w * h)
                    val buf = plano.buffer
                    val fila = plano.rowStride
                    val paso = plano.pixelStride
                    for (y in 0 until h) {
                        var o = y * fila
                        val base = y * w
                        for (x in 0 until w) {
                            val r = buf.get(o).toInt() and 0xff
                            val g = buf.get(o + 1).toInt() and 0xff
                            val bl = buf.get(o + 2).toInt() and 0xff
                            argb[base + x] = (r shl 16) or (g shl 8) or bl
                            o += paso
                        }
                    }
                    ultima = ImagenPantalla(argb, w, h)
                }
            }
            val captura = if (visible) ultima else null
            if (captura == null && visible) continue
            when (val s = b.paso(captura, ahora)) {
                is BuclePantalla.Salida.Fotograma -> alFotograma(s.datos, s.clave, 0)
                is BuclePantalla.Salida.NoCabe -> Log.w(TAG, "Fotograma de ${s.bytes} B: no cabe en el cable")
                else -> {}
            }
        }
    }

    fun pedirClave() {
        bucle?.pedirClave()
    }

    fun parar() {
        vivo = false
        val (p, vd, r, h) = synchronized(cerrojo) {
            val t = Cuatro(proyeccion, pantallaVirtual, lector, hiloSistema)
            alApagar?.let { runCatching { context.unregisterReceiver(it) } }
            alApagar = null
            proyeccion = null
            pantallaVirtual = null
            lector = null
            hiloSistema = null
            t
        }
        runCatching { vd?.release() }
        runCatching { r?.close() }
        runCatching { p?.stop() }
        runCatching { h?.quitSafely() }
        PantallaPropia.compartiendo(false)
        // El servicio deja el tipo `mediaProjection`: ya no hace falta.
        es.secureaudit.privchat.service.PrivChatService.proyectando(false)
    }

    private data class Cuatro(val p: MediaProjection?, val vd: VirtualDisplay?, val r: ImageReader?, val h: HandlerThread?)
}
