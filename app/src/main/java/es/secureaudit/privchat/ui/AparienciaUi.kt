package es.secureaudit.privchat.ui

import android.provider.Settings
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.apariencia.Animaciones
import es.secureaudit.privchat.apariencia.ColorBurbuja
import es.secureaudit.privchat.ui.theme.LocalApariencia

/*
 * Lo que las pantallas leen de Ajustes → Apariencia (fase 3 de
 * docs/diseno-apariencia.md, §5). Con los valores por defecto todo sale
 * exactamente como antes: forma 18/4, relleno 14/10, separación 6, el verde de
 * siempre, sin fondo y con animaciones.
 */

/** La forma de una burbuja: el radio elegido y la esquina de la cola abajo, del lado de quien habla. */
@Composable
internal fun formaBurbuja(saliente: Boolean): RoundedCornerShape {
    val f = LocalApariencia.current.burbuja
    return RoundedCornerShape(
        topStart = f.radio.dp,
        topEnd = f.radio.dp,
        bottomStart = if (saliente) f.radio.dp else f.cola.dp,
        bottomEnd = if (saliente) f.cola.dp else f.radio.dp,
    )
}

/**
 * Pinta [contenido] con el color elegido para **mis** burbujas: cambia
 * `primaryContainer` y `onPrimaryContainer` solo ahí dentro, así que la
 * burbuja y lo que lleva (cita, pie) siguen leyendo los mismos nombres. Con el
 * verde, o en las ajenas, no envuelve nada.
 */
@Composable
internal fun ConColorPropio(saliente: Boolean, contenido: @Composable () -> Unit) {
    val color = LocalApariencia.current.colorPropio
    // Con el color de la app cambiado (O4), `primaryContainer` ya no es el
    // verde de siempre: la burbuja verde también se pone a mano.
    if (!saliente || (color == ColorBurbuja.VERDE && LocalApariencia.current.acento == es.secureaudit.privchat.apariencia.Acento.VERDE)) {
        contenido()
        return
    }
    val esquema = MaterialTheme.colorScheme
    // El oscuro y el negro comparten colores; se distingue por el fondo del tema.
    val oscuro = esquema.background.luminanciaBaja()
    MaterialTheme(
        colorScheme = esquema.copy(
            primaryContainer = Color(color.colorFondo(oscuro)),
            onPrimaryContainer = Color(color.colorTexto(oscuro)),
        ),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = contenido,
    )
}

private fun Color.luminanciaBaja(): Boolean = (red * 0.2126f + green * 0.7152f + blue * 0.0722f) < 0.5f

/**
 * true si hay que ahorrar movimiento: lo eligió la persona, o el sistema lo
 * pide (Opciones de accesibilidad → «Quitar animaciones», que deja la escala
 * de animaciones a 0).
 */
@Composable
internal fun animacionesReducidas(): Boolean {
    val elegidas = LocalApariencia.current.animaciones == Animaciones.REDUCIDAS
    val context = LocalContext.current
    val delSistema = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    return elegidas || delSistema
}

/** Ir a un elemento de la lista: con animación, o de golpe si se han reducido. */
internal suspend fun LazyListState.irA(indice: Int, reducidas: Boolean) {
    if (reducidas) scrollToItem(indice) else animateScrollToItem(indice)
}

/**
 * El fondo de un chat: el suyo si lo tiene; si no, el de por defecto de
 * Ajustes → Apariencia (null = ninguno, lo de siempre).
 */
@Composable
internal fun Modifier.fondoDeChatConDefecto(propio: String?): Modifier =
    fondoDeChat(propio ?: LocalApariencia.current.fondo)
