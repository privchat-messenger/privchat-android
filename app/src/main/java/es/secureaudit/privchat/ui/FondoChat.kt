package es.secureaudit.privchat.ui

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import es.secureaudit.privchat.R

/**
 * Fondos de chat, para el 1:1, los grupos y los canales por igual.
 *
 * Son tintes y dibujos de la propia app, nunca una imagen del usuario, y no
 * es pereza: una imagen habria que cifrarla en reposo, incluirla en el
 * borrado seguro y en los efimeros, y vigilarla en capturas — todo un frente
 * de superficie nueva para un adorno. Un degradado o un dibujo no guardan
 * nada del usuario: la eleccion es un token en la tabla settings de la base
 * cifrada.
 *
 * Dos familias. Los **degradados** (desde la 1.10.1) van con alfa baja SOBRE
 * el fondo del tema. Los **dibujos** (1.12.1, lo que hacen WhatsApp y
 * Telegram con sus garabatos) son una loseta vectorial de 96×96 que se
 * repite en mosaico, pintada con el color de texto del tema a alfa muy baja:
 * asi el mismo token vale en claro y en oscuro sin duplicar nada, y el
 * dibujo se hace con el mismo metodo que los iconos (guia-iconos.md §7).
 */
object FondosChat {
    /**
     * «Sin fondo» elegido en el chat (O24 de docs/diseno-apariencia.md):
     * ninguno, aunque Ajustes → Apariencia tenga uno por defecto. Vacío es
     * «el de Apariencia».
     */
    const val NINGUNO = "ninguno"

    val DEGRADADOS = listOf("oceano", "bosque", "ocaso", "lavanda", "arena", "grafito")

    /** Los dibujos, en el orden del selector; el valor es la loseta. */
    /** El fondo de serie (O98): el mismo token que `Apariencia.FONDO_DE_SERIE`. */
    const val DE_SERIE = es.secureaudit.privchat.apariencia.Apariencia.FONDO_DE_SERIE

    val PATRONES: Map<String, Int> = linkedMapOf(
        // O98 (14-11): el de serie, garabatos propios (herramientas/fondos/fondo_privchat.py).
        DE_SERIE to R.drawable.fondo_privchat,
        "puntos" to R.drawable.fondo_puntos,
        "lineas" to R.drawable.fondo_lineas,
        "rejilla" to R.drawable.fondo_rejilla,
        "ondas" to R.drawable.fondo_ondas,
        "hojas" to R.drawable.fondo_hojas,
        "garabatos" to R.drawable.fondo_garabatos,
    )

    /** Todos los tokens disponibles, en el orden del selector. */
    val TOKENS: List<String> = DEGRADADOS + PATRONES.keys

    private fun colores(token: String): Pair<Color, Color>? = when (token) {
        "oceano" -> Color(0xFF1565C0) to Color(0xFF00838F)
        "bosque" -> Color(0xFF2E7D32) to Color(0xFF1B5E20)
        "ocaso" -> Color(0xFFEF6C00) to Color(0xFF880E4F)
        "lavanda" -> Color(0xFF6A1B9A) to Color(0xFF283593)
        "arena" -> Color(0xFFBCAAA4) to Color(0xFF8D6E63)
        "grafito" -> Color(0xFF546E7A) to Color(0xFF263238)
        else -> null
    }

    /** El pincel de un degradado, o null si el token no es uno (o es null). */
    fun brocha(token: String?): Brush? {
        val (arriba, abajo) = colores(token ?: return null) ?: return null
        return Brush.verticalGradient(
            listOf(arriba.copy(alpha = 0.20f), abajo.copy(alpha = 0.30f)),
        )
    }

    /** La loseta de un dibujo, o null si el token no es uno. */
    @DrawableRes
    fun patron(token: String?): Int? = token?.let { PATRONES[it] }

    /** Lado de la loseta en dp. 96 cabe cuatro veces en un movil normal y no se repite a la vista. */
    val LADO_LOSETA = 96.dp

    /** La del fondo de serie es grande (360 dp, ~25 garabatos): que no se vea repetirse. */
    val LADO_LOSETA_SERIE = 360.dp

    /** Alfa del dibujo sobre el fondo (0–255). A 30 se ve y no compite con el texto. */
    const val ALFA_PATRON = 30
}

/**
 * El pincel de un dibujo: la loseta pintada con el color de texto del tema a
 * alfa baja y repetida en las dos direcciones. Se dibuja una vez por
 * (loseta, color, densidad) y se recuerda: es un bitmap de ~250 px de lado.
 */
@Composable
private fun brochaPatron(@DrawableRes loseta: Int, lado: androidx.compose.ui.unit.Dp = FondosChat.LADO_LOSETA): Brush {
    val context = LocalContext.current
    val density = LocalDensity.current
    val color = MaterialTheme.colorScheme.onSurface
    return remember(loseta, color, density, lado) {
        val px = with(density) { lado.roundToPx() }.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val dibujo = ContextCompat.getDrawable(context, loseta)!!.mutate()
        dibujo.setTint(color.toArgb())
        dibujo.alpha = FondosChat.ALFA_PATRON
        dibujo.setBounds(0, 0, px, px)
        dibujo.draw(android.graphics.Canvas(bitmap))
        ShaderBrush(ImageShader(bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    }
}

/**
 * Pinta el fondo elegido detras del contenido de la conversacion. Es
 * composable porque un dibujo depende del tema (el color) y de la densidad.
 */
@Composable
fun Modifier.fondoDeChat(token: String?): Modifier {
    val loseta = FondosChat.patron(token)
    // El de serie va sobre un degradado suave del color de la app, en diagonal.
    if (token == FondosChat.DE_SERIE && loseta != null) return background(brochaSerie()).background(brochaPatron(loseta, FondosChat.LADO_LOSETA_SERIE))
    if (loseta != null) return background(brochaPatron(loseta))
    val brocha = FondosChat.brocha(token) ?: return this
    return background(brocha)
}

/** El degradado de debajo del fondo de serie: el color de la app, muy suave, en diagonal. */
@Composable
private fun brochaSerie(): Brush {
    val acento = MaterialTheme.colorScheme.primary
    return remember(acento) { Brush.linearGradient(listOf(acento.copy(alpha = 0.13f), acento.copy(alpha = 0.03f))) }
}

/** Selector de fondo: muestras tocables —degradados y dibujos— mas la opcion de quitarlo. */
@Composable
fun FondoDialog(
    actual: String?,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.fondo_menu)) },
        text = {
            Column {
                FondosChat.TOKENS.chunked(3).forEachIndexed { indice, fila ->
                    if (indice > 0) Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        fila.forEach { token ->
                            MuestraFondo(token, token == actual) { onPick(token) }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                // O24: «Sin fondo» es ninguno aunque haya uno por defecto, y
                // «El de Apariencia» vuelve al de por defecto (vacío).
                TextButton(onClick = { onPick(FondosChat.NINGUNO) }) {
                    Text(stringResource(R.string.fondo_none))
                    if (actual == FondosChat.NINGUNO) {
                        Spacer(Modifier.width(8.dp))
                        IconoDecorativo(R.drawable.ic_marca, tam = 16.dp, tinte = MaterialTheme.colorScheme.primary)
                    }
                }
                TextButton(onClick = { onPick(null) }) {
                    Text(stringResource(R.string.fondo_por_defecto))
                    if (actual == null) {
                        Spacer(Modifier.width(8.dp))
                        IconoDecorativo(R.drawable.ic_marca, tam = 16.dp, tinte = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Una muestra tocable de un fondo; también la usa Ajustes → Apariencia (fondo por defecto). */
@Composable
internal fun MuestraFondo(token: String, activa: Boolean, tam: androidx.compose.ui.unit.Dp = 64.dp, onClick: () -> Unit) {
    val loseta = FondosChat.patron(token)
    val brocha = if (loseta != null) brochaPatron(loseta) else FondosChat.brocha(token) ?: return
    val serie = if (token == FondosChat.DE_SERIE) brochaSerie() else null
    Box(
        Modifier
            .size(tam)
            .background(MaterialTheme.colorScheme.background, RoundedCornerShape(12.dp))
            .then(if (serie != null) Modifier.background(serie, RoundedCornerShape(12.dp)) else Modifier)
            .background(brocha, RoundedCornerShape(12.dp))
            .border(
                width = if (activa) 2.dp else 1.dp,
                color = if (activa) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (activa) {
            IconoUi(R.drawable.ic_marca, stringResource(R.string.cd_seleccionado), tam = 20.dp, tinte = MaterialTheme.colorScheme.primary)
        }
    }
}
