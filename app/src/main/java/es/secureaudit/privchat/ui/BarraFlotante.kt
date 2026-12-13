package es.secureaudit.privchat.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * La barra de escribir flotante (O97 de docs/diseno-apariencia.md, 14-11):
 * una píldora con el campo y sus botones, y fuera un botón redondo con el
 * color de la app. Sin franja de borde a borde: el fondo del chat se ve
 * alrededor. La usan los grupos y los canales; el 1:1 la tiene montada en su
 * `Composer` (con la cita y la grabación dentro de la píldora).
 */
@Composable
internal fun BarraFlotante(
    pildora: @Composable RowScope.() -> Unit,
    boton: (@Composable () -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 3.dp,
            modifier = Modifier.weight(1f),
        ) {
            Row(
                Modifier.heightIn(min = 52.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = pildora,
            )
        }
        if (boton != null) {
            Spacer(Modifier.width(6.dp))
            boton()
        }
    }
}

/** El botón redondo de la derecha: enviar, publicar o el micrófono, con el color de la app. */
@Composable
internal fun BotonRedondo(
    @DrawableRes icono: Int,
    descripcion: String,
    habilitado: Boolean = true,
    alPulsar: () -> Unit,
) {
    // O105 (15-11): igual que el botón del 1:1 (ChatScreen), sin `.alpha()`
    // sobre el botón entero; apagado se dice con el color. Ver el informe de O105.
    val fondo = if (habilitado) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    Box(
        Modifier
            .size(52.dp)
            .shadow(3.dp, CircleShape)
            .clip(CircleShape)
            .background(fondo)
            .clickable(enabled = habilitado, onClickLabel = descripcion, onClick = alPulsar),
        contentAlignment = Alignment.Center,
    ) {
        IconoUi(icono, descripcion, tinte = MaterialTheme.colorScheme.onPrimary.copy(alpha = if (habilitado) 1f else 0.7f))
    }
}

/** Un campo de texto sin borde ni relleno propio: va dentro de la píldora. */
@Composable
internal fun coloresCampoPildora(): TextFieldColors = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
)

/** Una franja encima de la píldora (cita, edición), como tarjeta flotante y no de borde a borde. */
internal fun Modifier.tarjetaSobrePildora(): Modifier = this
    .fillMaxWidth()
    .padding(start = 8.dp, end = 66.dp, top = 4.dp)
    .clip(RoundedCornerShape(16.dp))
