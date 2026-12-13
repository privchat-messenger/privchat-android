package es.secureaudit.privchat.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.Preferences

/**
 * Lo que la pauta 1.2 de la App Store pide a una app donde la gente publica
 * (rechazos de macOS del 20-09 y del 02-10-2026), llevado tambien a Android
 * por decision del usuario («camino 1 para todas las plataformas»): las
 * condiciones de uso que hay que aceptar antes de entrar, «Denunciar» en los
 * menus y el contacto dentro de la app.
 *
 * Nada de esto anade un servidor ni manda nada por su cuenta. La denuncia es
 * un borrador de correo que la persona ve entero antes de enviarlo: PrivChat
 * no puede leer lo que denuncia, asi que solo nos llega lo que ella escriba.
 */
const val CORREO_SOPORTE = "privchat.wiki@proton.me"

private val PUNTOS = listOf(
    R.string.condiciones_1,
    R.string.condiciones_2,
    R.string.condiciones_3,
    R.string.condiciones_4,
    R.string.condiciones_5,
    R.string.condiciones_6,
)

/**
 * La puerta: hasta aceptar las condiciones no se compone lo de dentro. Va
 * envolviendo a `ReadyApp` desde fuera a proposito, porque ese metodo esta al
 * limite de tamano de la JVM y no admite ni una rama mas.
 */
@Composable
fun ConCondiciones(contenido: @Composable () -> Unit) {
    val context = LocalContext.current
    var aceptadas by remember { mutableStateOf(Preferences.condicionesAceptadas(context)) }
    if (aceptadas) {
        contenido()
    } else {
        Condiciones(soloLectura = false) {
            Preferences.setCondicionesAceptadas(context)
            aceptadas = true
        }
    }
}

/** Las mismas condiciones, abiertas desde Ajustes: se leen y se cierran. */
@Composable
fun DialogoCondiciones(onCerrar: () -> Unit) {
    Dialog(onDismissRequest = onCerrar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Condiciones(soloLectura = true, onCerrar = onCerrar)
    }
}

@Composable
private fun Condiciones(soloLectura: Boolean, onCerrar: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().systemBarsPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
                Text(
                    stringResource(R.string.condiciones_titulo),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.condiciones_intro), style = MaterialTheme.typography.bodyLarge)
                    for (punto in PUNTOS) {
                        Text(
                            // El 4 lleva la direccion de contacto; a los demas el argumento les sobra.
                            conTitulo(stringResource(punto, CORREO_SOPORTE), MaterialTheme.colorScheme.onSurface),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (!soloLectura) {
                    Text(
                        stringResource(R.string.condiciones_pie),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Button(onClick = onCerrar, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (soloLectura) R.string.close else R.string.condiciones_aceptar))
                }
            }
        }
    }
}

/**
 * Cada punto es «Titulo. Cuerpo» en una sola cadena (asi el traductor ve la
 * frase entera): el titulo, hasta el primer punto, va en negrita. En chino el
 * punto es «。».
 */
private fun conTitulo(texto: String, colorTitulo: Color): AnnotatedString {
    val corte = listOf(texto.indexOf(". "), texto.indexOf("。")).filter { it >= 0 }.minOrNull()
        ?: return AnnotatedString(texto)
    return buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colorTitulo)) { append(texto.substring(0, corte + 1)) }
        append(texto.substring(corte + 1))
    }
}

/** Que se denuncia: solo cambia una palabra del borrador. */
enum class QueSeDenuncia(internal val nombre: Int) {
    CONTACTO(R.string.denuncia_tipo_contacto),
    GRUPO(R.string.denuncia_tipo_grupo),
    CANAL(R.string.denuncia_tipo_canal),
    HISTORIA(R.string.denuncia_tipo_historia),
    OTRO(R.string.denuncia_tipo_otro),
}

/**
 * «Denunciar»: cuenta la verdad (no vemos el contenido, la denuncia es un
 * correo que escribe la persona) y ofrece al lado lo que SI corta el abuso en
 * el acto y en este telefono: [cortar] es el rotulo de esa accion (bloquear,
 * salir del grupo, dejar el canal, no ver sus historias) y [onCortar] la abre
 * con su confirmacion de siempre. Sin ellos solo queda el correo.
 */
@Composable
fun DialogoDenunciar(
    que: QueSeDenuncia,
    onCerrar: () -> Unit,
    cortar: String? = null,
    onCortar: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val asunto = stringResource(R.string.denuncia_asunto)
    val cuerpo = listOf(
        stringResource(R.string.denuncia_cuerpo_que, stringResource(que.nombre)),
        "",
        stringResource(R.string.denuncia_cuerpo_paso),
        "",
        "",
        "",
        stringResource(R.string.denuncia_cuerpo_nota),
    ).joinToString("\n")
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.denunciar_titulo)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SelectionContainer {
                    Text(stringResource(R.string.denunciar_texto, CORREO_SOPORTE), style = MaterialTheme.typography.bodyMedium)
                }
                if (cortar != null && onCortar != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.denunciar_cortar),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { onCerrar(); onCortar() }) {
                        Text(cortar, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                abrirCorreoDeDenuncia(context, asunto, cuerpo)
                onCerrar()
            }) { Text(stringResource(R.string.denunciar_escribir)) }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Lo de dentro de la tarjeta «Soporte y denuncias» de Ajustes: la direccion a
 * la vista (se puede seleccionar y copiar), la denuncia que no nace de ningun
 * chat, la pagina de soporte y las condiciones.
 */
@Composable
fun SoporteYDenuncias() {
    val context = LocalContext.current
    var condiciones by remember { mutableStateOf(false) }
    var denunciando by remember { mutableStateOf(false) }
    val soporte = stringResource(R.string.web_soporte)
    SelectionContainer {
        Text(
            stringResource(R.string.ajustes_soporte_texto, CORREO_SOPORTE),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(6.dp))
    TextButton(onClick = { denunciando = true }) { Text(stringResource(R.string.denunciar_titulo)) }
    TextButton(onClick = {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(soporte)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }) { Text(stringResource(R.string.ajustes_soporte_web)) }
    TextButton(onClick = { condiciones = true }) { Text(stringResource(R.string.ajustes_condiciones)) }
    if (condiciones) DialogoCondiciones { condiciones = false }
    if (denunciando) DialogoDenunciar(QueSeDenuncia.OTRO, onCerrar = { denunciando = false })
}

/**
 * Abre el programa de correo con el borrador. `ACTION_SENDTO` con `mailto:`
 * solo lo atienden los programas de correo (no «compartir con» cualquier
 * cosa). Si no hay ninguno no pasa nada: la direccion esta escrita en el
 * dialogo y se puede copiar.
 */
private fun abrirCorreoDeDenuncia(context: Context, asunto: String, cuerpo: String) {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(CORREO_SOPORTE))
        putExtra(Intent.EXTRA_SUBJECT, asunto)
        putExtra(Intent.EXTRA_TEXT, cuerpo)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}
