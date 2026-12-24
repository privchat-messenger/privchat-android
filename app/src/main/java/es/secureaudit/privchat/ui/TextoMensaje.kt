package es.secureaudit.privchat.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.secureaudit.privchat.R

/**
 * Texto de mensaje con enlaces: detección, pintado y —sobre todo— la
 * advertencia antes de abrir.
 *
 * Decisiones que son de seguridad y no de estilo:
 *
 *  - **Nunca se abre un enlace directamente.** Abrir una URL en el navegador
 *    sale de la app y sale de Tor: el sitio ve la IP real del usuario y sabe
 *    el momento exacto de la visita. En una app cuyo argumento es que nadie
 *    sepa ni con quién hablas, un toque despistado no puede costar eso. El
 *    diálogo enseña la URL **completa** —un enlace larguísimo truncado en la
 *    burbuja puede terminar en un dominio distinto del que aparenta— y deja
 *    elegir: abrir, copiar o nada.
 *  - **Solo se enlazan esquemas explícitos** `http://` y `https://`. Nada de
 *    convertir `algo.com` a enlace por parecerlo: cada conversión automática
 *    es una oportunidad de phishing gratis.
 *  - **Jamás vista previa de enlaces.** La tarjetita con título e imagen que
 *    enseñan otras apps exige pedir la página en cuanto llega el mensaje: una
 *    petición de red automática, sin consentimiento, provocable por el otro
 *    extremo. Exactamente lo que este diseño no hace.
 *  - Un `.onion` no abre en un navegador normal (y buscarlo en uno filtraría
 *    la dirección al buscador). Desde el lote de endurecimiento (punto 6;
 *    idea de Anonomi §2.6) el aviso ofrece **Tor Browser** si está instalado
 *    —para un `.onion` es la única forma de abrirlo, y para cualquier otro
 *    enlace es la forma de no enseñar la IP— y, si no lo está, con un
 *    `.onion` solo deja copiar: un navegador normal lo intentaría por la red
 *    directa y fallaría, o filtraría la consulta DNS por el camino.
 *  - En todo aviso, una línea que recuerda que abrir un enlace enseña la IP
 *    al sitio salvo que se abra con Tor Browser.
 */

/**
 * Un emoji que hace de icono, con nombre para el lector de pantalla.
 *
 * Sin esto, TalkBack le lee a un usuario ciego el nombre Unicode del glifo
 * ("micrófono", "clip") o nada — inútil para operar la app. `clearAndSetSemantics`
 * sustituye esa lectura por la acción real ("Grabar nota de voz").
 */
/**
 * Un icono de la interfaz, dibujado como vector.
 *
 * Sustituye al uso de emojis como iconos, que era lo que habia: un emoji es
 * una ilustracion a todo color con su propio estilo, asi que nunca pega con
 * una interfaz sobria y ademas cambia de dibujo segun el telefono. Un vector
 * hereda el color del tema y se ve igual en todas partes.
 *
 * [EmojiIcono] sigue existiendo para el emoji que es **contenido** —las
 * reacciones—, que ahi si debe verse como el emoji del sistema.
 */
@Composable
fun IconoUi(
    @androidx.annotation.DrawableRes recurso: Int,
    descripcion: String,
    tam: androidx.compose.ui.unit.Dp = 22.dp,
    tinte: Color = androidx.compose.material3.LocalContentColor.current,
) {
    androidx.compose.material3.Icon(
        painter = androidx.compose.ui.res.painterResource(recurso),
        contentDescription = descripcion,
        tint = tinte,
        modifier = Modifier.size(tam),
    )
}

/**
 * Un icono que acompaña a un texto (una entrada de menú, la etiqueta de una
 * sección) y por eso NO lleva descripción: TalkBack lee el texto de al lado,
 * y leer además «icono de papelera» antes de «Borrar» sería decirlo dos
 * veces. Para un icono que va solo —un botón sin texto— es [IconoUi], con su
 * descripción obligatoria.
 */
@Composable
fun IconoDecorativo(
    @androidx.annotation.DrawableRes recurso: Int,
    tam: androidx.compose.ui.unit.Dp = 20.dp,
    tinte: Color = androidx.compose.material3.LocalContentColor.current,
) {
    androidx.compose.material3.Icon(
        painter = androidx.compose.ui.res.painterResource(recurso),
        contentDescription = null,
        tint = tinte,
        modifier = Modifier.size(tam),
    )
}

@Composable
fun EmojiIcono(
    emoji: String,
    descripcion: String,
    fontSize: androidx.compose.ui.unit.TextUnit = 18.sp,
    color: Color = Color.Unspecified,
) {
    Text(
        emoji,
        fontSize = fontSize,
        color = color,
        modifier = Modifier.clearAndSetSemantics { contentDescription = descripcion },
    )
}

private val REGEX_URL = Regex("""https?://\S+""")

/** Caracteres de cierre que casi siempre son puntuación pegada, no URL. */
private const val PUNTUACION_FINAL = ".,;:!?)»\"'"

/**
 * true si el cuerpo contiene algún enlace; para decidir si la burbuja
 * necesita el tratamiento con anotaciones o le vale el Text de siempre.
 */
fun tieneEnlaces(body: String): Boolean =
    REGEX_URL.containsMatchIn(body) || (body.contains("geo:", ignoreCase = true) && es.secureaudit.p2pmsg.mapa.Lugares.detectar(body).isNotEmpty())

/**
 * Los tramos tocables de un cuerpo: las URL de siempre y, además, los
 * lugares `geo:` (docs/diseno-lugar-en-mapa.md §5.2). Un enlace de OSM ya es
 * una URL; un `geo:` no lo era. El toque de los dos acaba en el menú del
 * lugar ([AvisoEnlaceOLugar]), nunca en el navegador directamente.
 */
private fun tramosTocables(body: String): List<Pair<IntRange, String>> {
    val urls = REGEX_URL.findAll(body).map { m ->
        val url = m.value.trimEnd(*PUNTUACION_FINAL.toCharArray())
        m.range.first until (m.range.first + url.length) to url
    }.toList()
    val geos = es.secureaudit.p2pmsg.mapa.Lugares.detectar(body)
        .filter { c -> c.textoEn(body).startsWith("geo:", ignoreCase = true) }
        .map { c -> c.inicio until c.fin to c.textoEn(body) }
        .filter { (r, _) -> urls.none { (u, _) -> r.first <= u.last && u.first <= r.last } }
    return (urls + geos).sortedBy { it.first.first }
}

/**
 * El cuerpo con los enlaces anotados y clicables. El toque NO abre nada:
 * entrega la URL a [onEnlace], que es quien enseña la advertencia.
 */
fun textoConEnlaces(
    body: String,
    colorEnlace: Color,
    onEnlace: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    var ultimo = 0
    for ((rango, url) in tramosTocables(body)) {
        append(body.substring(ultimo, rango.first))
        withLink(
            LinkAnnotation.Clickable(
                tag = url,
                styles = TextLinkStyles(
                    style = SpanStyle(color = colorEnlace, textDecoration = TextDecoration.Underline),
                ),
                linkInteractionListener = { onEnlace(url) },
            ),
        ) { append(url) }
        ultimo = rango.last + 1
    }
    append(body.substring(ultimo))
}

/** El paquete de Tor Browser para Android (el del Tor Project; declarado en `<queries>` del manifiesto). */
const val PAQUETE_TOR_BROWSER = "org.torproject.torbrowser"

/** true si Tor Browser está instalado y puede abrir una URL. */
fun torBrowserInstalado(context: Context): Boolean = runCatching {
    context.packageManager.getLaunchIntentForPackage(PAQUETE_TOR_BROWSER) != null
}.getOrDefault(false)

/**
 * true si la URL apunta a un servicio onion: el **host** termina en `.onion`,
 * no cualquier aparición del texto (un `https://ejemplo.com/?q=x.onion` no
 * lo es). Sin host legible, se mira el texto entero por si acaso.
 */
fun esEnlaceOnion(url: String): Boolean {
    val host = runCatching { android.net.Uri.parse(url).host }.getOrNull()
    return if (host != null) host.lowercase().endsWith(".onion") else url.lowercase().contains(".onion")
}

/**
 * Abre [url] con Tor Browser, y solo con él (`setPackage`): si no está, no se
 * cae en el navegador normal. Devuelve false si no se pudo.
 */
fun abrirEnTorBrowser(context: Context, url: String): Boolean = runCatching {
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
        .setPackage(PAQUETE_TOR_BROWSER)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
}.getOrDefault(false)

/**
 * La advertencia antes de abrir un enlace. La URL va completa y en
 * monoespaciada: que se pueda leer el dominio real, no la parte bonita.
 *
 * Con Tor Browser instalado se ofrece abrirlo ahí (para un `.onion`, es la
 * única opción de abrir; para el resto, la que no enseña la IP). Sin Tor
 * Browser, un `.onion` solo se puede copiar, y el aviso dice por qué.
 * [onAbrir] sigue siendo el camino de siempre: el navegador que elija el
 * sistema, fuera de Tor.
 */
@Composable
fun AvisoEnlaceDialog(
    url: String,
    onAbrir: () -> Unit,
    onCopiar: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val esOnion = esEnlaceOnion(url)
    val hayTorBrowser = remember(url) { torBrowserInstalado(context) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.link_dialog_title)) },
        text = {
            Column {
                Text(
                    url,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(
                        when {
                            esOnion && hayTorBrowser -> R.string.link_dialog_warning_onion_tor_browser
                            esOnion -> R.string.link_dialog_warning_onion
                            else -> R.string.link_dialog_warning
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                // El recordatorio de la IP, en todo aviso (punto 6 b).
                Text(
                    stringResource(R.string.link_dialog_ip_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Column {
                if (hayTorBrowser) {
                    TextButton(onClick = { if (abrirEnTorBrowser(context, url)) onDismiss() }) {
                        Text(stringResource(R.string.link_dialog_open_tor_browser))
                    }
                }
                // Un .onion no tiene «Abrir» a secas: un navegador normal lo
                // intentaria por la red directa y fallaria o filtraria el DNS.
                if (!esOnion) {
                    TextButton(onClick = onAbrir) { Text(stringResource(R.string.link_dialog_open)) }
                }
            }
        },
        dismissButton = {
            Column {
                TextButton(onClick = onCopiar) { Text(stringResource(R.string.link_dialog_copy)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/**
 * Selección libre de una parte del mensaje. Vive en un diálogo y no en la
 * burbuja porque en la burbuja la pulsación larga ya significa "menú", y dos
 * gestos en el mismo sitio terminan en el que no querías.
 *
 * Es un campo de texto de solo lectura y no un `SelectionContainer` a
 * propósito: dentro de un AlertDialog la selección del contenedor no llega a
 * activarse (comprobado en hardware real — se veía el texto y nada más),
 * mientras que un campo de texto trae la selección nativa completa: asas,
 * seleccionar todo y copiar, con `readOnly` impidiendo editar sin impedir
 * seleccionar.
 */
@Composable
fun SeleccionTextoDialog(texto: String, onDismiss: () -> Unit) {
    var valor by remember { mutableStateOf(TextFieldValue(texto)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.msg_select_text)) },
        text = {
            TextField(
                value = valor,
                // readOnly bloquea la edición; esto solo deja pasar los
                // cambios de selección, con el texto clavado por si acaso.
                onValueChange = { valor = it.copy(text = texto) },
                readOnly = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_close)) }
        },
    )
}

/**
 * Copia al portapapeles marcando el contenido como **sensible**: desde
 * Android 13 eso apaga la vista previa flotante del sistema y les dice a los
 * portapapeles sincronizados que esto no viaja. Es texto de una conversación
 * cifrada: el sistema no tiene por qué enseñarlo en pantalla ni subirlo a
 * ninguna nube de "continuar en el otro dispositivo".
 */
fun copiarSensible(context: Context, texto: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText("PrivChat", texto)
    clip.description.extras = PersistableBundle().apply {
        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
    }
    clipboard.setPrimaryClip(clip)
}

/** La tarjeta de enlace de una nota, recordada por cuerpo (docs/diseno-diario-notas.md §6). */
@Composable
fun tarjetaEnlaceDe(body: String): es.secureaudit.privchat.agenda.TarjetaEnlace? =
    remember(body) { es.secureaudit.privchat.agenda.TarjetasEnlace.de(body) }

/**
 * Un enlace guardado en «Mis notas»: el dominio en grande, el título que
 * vino con él y la nota de la persona. Sin imagen y sin pedir nada a nadie.
 * Tocarla entrega la URL a [onEnlace], que enseña el aviso de siempre.
 */
@Composable
fun TarjetaEnlaceNota(tarjeta: es.secureaudit.privchat.agenda.TarjetaEnlace, onEnlace: (String) -> Unit) {
    Column {
        androidx.compose.material3.Surface(
            onClick = { onEnlace(tarjeta.url) },
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (tarjeta.titulo.isNotEmpty()) {
                    Text(
                        tarjeta.titulo,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        maxLines = 3,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    tarjeta.dominio,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Text(
                    tarjeta.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        if (tarjeta.nota.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(tarjeta.nota, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
