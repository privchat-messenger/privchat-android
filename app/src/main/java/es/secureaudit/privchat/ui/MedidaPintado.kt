package es.secureaudit.privchat.ui

import android.util.Log
import android.view.Choreographer
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import es.secureaudit.privchat.BuildConfig

/**
 * Cuánto tarda en verse la burbuja propia desde que se pulsa «Enviar»
 * (fallo 114, docs/implementacion.md §4.126). Solo en depuración: en release
 * [activa] es false y R8 se lleva todo esto.
 *
 * Se mide con dos marcas: la del gesto (`SystemClock.uptimeMillis()` en el
 * manejador del botón) y la del primer fotograma en que la burbuja de ese
 * texto se DIBUJA, que es el `frameTimeNanos` del Choreographer del
 * fotograma en curso: el mismo reloj, y el momento en que el sistema
 * compone lo que se acaba de dibujar. La línea del registro es
 * `PINTADO <ms> ms`, y la prueba y la medida en el emulador la leen tal cual.
 */
internal object MedidaPintado {

    val activa: Boolean = BuildConfig.DEBUG

    @Volatile
    private var pendiente: Pair<String, Long>? = null

    @Volatile
    private var esperandoVaciado: Long? = null

    /** El gesto: se llama en el manejador de «Enviar», antes de nada más. */
    fun marcarEnvio(texto: String) {
        if (!activa) return
        val ahora = System.nanoTime() / 1_000_000
        pendiente = texto to ahora
        esperandoVaciado = ahora
    }

    /**
     * El campo se dibuja vacío por primera vez tras el gesto. Junto con
     * `PINTADO` dice si los dos cambios salieron en el MISMO fotograma: las
     * dos líneas llevan el `frameTimeNanos` del fotograma siguiente.
     */
    fun vaciado() {
        val t = esperandoVaciado ?: return
        esperandoVaciado = null
        Choreographer.getInstance().postFrameCallback { frameNanos ->
            Log.i("PrivChatPintado", "VACIADO ${frameNanos / 1_000_000 - t} ms (fotograma ${frameNanos / 1_000_000})")
        }
    }

    /** La burbuja de [texto] se está dibujando: si era la que se esperaba, se anota una vez. */
    fun dibujada(texto: String, propia: Boolean) {
        if (!activa || !propia) return
        val p = pendiente ?: return
        if (p.first != texto) return
        pendiente = null
        Choreographer.getInstance().postFrameCallback { frameNanos ->
            // El callback corre al empezar el SIGUIENTE fotograma; lo que se
            // dibujo en este se compuso en ese instante. Es la cota honrada.
            val ms = frameNanos / 1_000_000 - p.second
            Log.i("PrivChatPintado", "PINTADO $ms ms (fotograma ${frameNanos / 1_000_000})")
        }
    }
}

/** El modificador que avisa a [MedidaPintado] cuando la burbuja se dibuja. */
internal fun Modifier.medirPintado(texto: String, propia: Boolean): Modifier =
    if (!MedidaPintado.activa || !propia) this
    else drawWithContent {
        drawContent()
        MedidaPintado.dibujada(texto, propia)
    }

/** Avisa a [MedidaPintado] cuando el campo de texto se dibuja vacío. */
internal fun Modifier.medirVaciado(vacio: Boolean): Modifier =
    if (!MedidaPintado.activa || !vacio) this
    else drawWithContent {
        drawContent()
        MedidaPintado.vaciado()
    }
