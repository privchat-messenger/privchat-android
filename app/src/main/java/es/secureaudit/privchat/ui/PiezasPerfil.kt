package es.secureaudit.privchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import es.secureaudit.p2pmsg.protocol.PerfilPayload
import es.secureaudit.privchat.R
import es.secureaudit.privchat.apariencia.Apariencia

/**
 * Las piezas de los perfiles (docs/diseno-apariencia.md §18.2 y §19): el del
 * contacto, «Mi perfil», el del grupo y el del canal comparten la cabecera con
 * portada, los botones grandes y las secciones en tarjeta. Antes vivían
 * privadas en [PerfilContacto]; ahora las usan las cuatro pantallas.
 */

/** Los topes de lo que se escribe en el perfil (lo puro, probado sin interfaz). */
object TopesPerfil {
    /** La frase de estado (O110): hasta 70 caracteres y 140 bytes UTF-8 en el cable. */
    const val FRASE_MAX_CARACTERES = 70
    const val FRASE_MAX_BYTES = PerfilPayload.MAX_ESTADO_BYTES
    const val NOMBRE_MAX_BYTES = PerfilPayload.MAX_NOMBRE_BYTES

    /** Cuántos caracteres cuenta el contador «26/70» (puntos de código: un emoji es uno). */
    fun caracteres(texto: String): Int = texto.codePointCount(0, texto.length)

    /**
     * Lo que cabe de [texto] en la frase: una sola línea (los saltos pasan a
     * espacios), hasta 70 caracteres y 140 bytes; si se pega algo más largo se
     * corta por el último carácter entero que cabe, nunca a mitad de uno.
     */
    fun frase(texto: String): String =
        cortar(texto.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' '), FRASE_MAX_CARACTERES, FRASE_MAX_BYTES)

    /** El nombre visible: hasta 48 bytes (lo que ya decía la pantalla vieja). */
    fun nombre(texto: String): String = cortar(texto.replace('\n', ' '), Int.MAX_VALUE, NOMBRE_MAX_BYTES)

    /** Una portada que esta versión sabe pintar (un fondo de chat); cualquier otra cosa, ninguna. */
    fun portada(token: String?): String? = token?.takeIf { it in Apariencia.FONDOS }

    private fun cortar(texto: String, maxCaracteres: Int, maxBytes: Int): String {
        val sb = StringBuilder()
        var caracteres = 0
        var bytes = 0
        var i = 0
        while (i < texto.length) {
            val cp = texto.codePointAt(i)
            val n = Character.charCount(cp)
            val b = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
            if (caracteres + 1 > maxCaracteres || bytes + b > maxBytes) break
            sb.appendCodePoint(cp)
            caracteres++
            bytes += b
            i += n
        }
        return sb.toString()
    }
}

/**
 * Los perfiles van en un diálogo a pantalla completa, que tiene SU ventana: sin
 * esto, en el tema claro los iconos de la barra de estado salían blancos sobre
 * fondo claro (visto en el emulador el 16-11). Se ponen oscuros u claros según
 * el fondo del tema.
 */
@Composable
internal fun IconosDeBarraSegunTema() {
    val vista = androidx.compose.ui.platform.LocalView.current
    val claro = MaterialTheme.colorScheme.background.luminance() > 0.5f
    androidx.compose.runtime.SideEffect {
        val ventana = (vista.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return@SideEffect
        androidx.core.view.WindowCompat.getInsetsController(ventana, vista).apply {
            isAppearanceLightStatusBars = claro
            isAppearanceLightNavigationBars = claro
        }
    }
}

/** Alto de la portada y lado de la foto que va montada en su borde (§19.1). */
internal val ALTO_PORTADA = 120.dp
internal val LADO_FOTO_PERFIL = 110.dp

/**
 * La cabecera de un perfil: la portada (un fondo de chat, §19.3) con la foto
 * grande montada en su borde de abajo. Sin portada, [conBanda] decide: en «Mi
 * perfil» queda una banda lisa (para que el lápiz tenga dónde estar); en el
 * perfil de un contacto, la foto sola, como antes de la 2.30.
 */
@Composable
internal fun CabeceraConPortada(
    portada: String?,
    conBanda: Boolean,
    onPortada: (() -> Unit)? = null,
    avatar: @Composable (Dp) -> Unit,
) {
    val token = TopesPerfil.portada(portada)
    if (token == null && !conBanda) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { avatar(112.dp) }
        return
    }
    val fondo = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(ALTO_PORTADA + LADO_FOTO_PERFIL / 2)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(ALTO_PORTADA)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(if (token != null) Modifier.fondoDeChat(token) else Modifier),
        )
        if (onPortada != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.Black.copy(alpha = 0.45f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onPortada),
            ) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconoDecorativo(R.drawable.ic_renombrar, tam = 14.dp, tinte = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.perfil_portada), style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
            }
        }
        // El aro del color del fondo separa la foto de la portada, como en la maqueta.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .size(LADO_FOTO_PERFIL + 8.dp)
                .background(fondo, CircleShape)
                .border(4.dp, fondo, CircleShape),
            contentAlignment = Alignment.Center,
        ) { avatar(LADO_FOTO_PERFIL) }
    }
}

/** Un nombre o una frase centrados con su lápiz (✎) a la derecha. */
@Composable
internal fun TextoConLapiz(
    texto: String,
    estilo: androidx.compose.ui.text.TextStyle,
    color: Color = Color.Unspecified,
    maxLineas: Int = 2,
    descripcionLapiz: String,
    onEditar: (() -> Unit)?,
    peso: androidx.compose.ui.text.font.FontWeight? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            texto,
            style = estilo,
            color = color,
            fontWeight = peso,
            maxLines = maxLineas,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (onEditar != null) {
            androidx.compose.material3.IconButton(onClick = onEditar, modifier = Modifier.size(36.dp)) {
                IconoUi(R.drawable.ic_renombrar, descripcionLapiz, tam = 18.dp)
            }
        }
    }
}

/** Botón grande de la fila de acciones del perfil (Llamar · Vídeo · Buscar…). */
@Composable
internal fun RowScope.BotonPerfil(texto: String, icono: Int, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
    ) {
        Column(
            Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            IconoDecorativo(icono, tam = 22.dp, tinte = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            // Dos líneas: en ruso «Поделиться ссылкой» no cabe en una (visto el 16-11).
            Text(
                texto,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** La fila de botones grandes, con el margen de la cabecera. */
@Composable
internal fun FilaBotonesPerfil(contenido: @Composable RowScope.() -> Unit) {
    Row(
        // Todos del mismo alto aunque uno parta su texto en dos líneas.
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = contenido,
    )
}

/** Una sección en tarjeta, con su título (y su icono, si lo lleva) en el color de la app, o sin título. */
@Composable
internal fun SeccionPerfil(titulo: String?, icono: Int? = null, contenido: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            if (titulo != null && icono != null) {
                // Como las tarjetas de «Mi identidad» hasta la 2.29: icono y título.
                Row(Modifier.padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconoDecorativo(icono, tam = 18.dp, tinte = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(titulo, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
            } else if (titulo != null) {
                Text(
                    titulo,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                )
            }
            contenido()
        }
    }
}

/** Una fila de una sección: icono, título, detalle debajo y, si se toca, su acción. */
@Composable
internal fun FilaPerfil(
    titulo: String,
    detalle: String? = null,
    icono: Int? = null,
    color: Color? = null,
    /** Algo corto a la derecha («2 sin usar ›»). */
    final: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icono != null) {
            IconoDecorativo(icono, tam = 20.dp, tinte = color ?: MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(titulo, style = MaterialTheme.typography.bodyLarge, color = color ?: MaterialTheme.colorScheme.onSurface)
            if (detalle != null) {
                Text(
                    detalle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (final != null) {
            Spacer(Modifier.width(8.dp))
            Text(final, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
internal fun FilaInterruptorPerfil(titulo: String, icono: Int, encendido: Boolean, alternar: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = alternar).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconoDecorativo(icono, tam = 20.dp, tinte = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        Text(titulo, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = encendido, onCheckedChange = { alternar() })
    }
}

/** Un texto explicativo pequeño dentro de una sección o de un diálogo. */
@Composable
internal fun NotaPerfil(texto: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(texto, style = MaterialTheme.typography.bodySmall, color = color, modifier = Modifier.padding(bottom = 6.dp))
}

/**
 * O110: «Tu frase». Una línea, contador «26/70», y Quitar · Cancelar · Guardar.
 * Guardar es explícito porque cambiarla manda el perfil a cada contacto (§19.2).
 */
@Composable
internal fun FraseEstadoDialog(actual: String?, onGuardar: (String?) -> Unit, onDismiss: () -> Unit) {
    var texto by remember { mutableStateOf(actual.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.perfil_frase_titulo)) },
        text = {
            Column {
                NotaPerfil(stringResource(R.string.perfil_frase_explicacion))
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = texto,
                    onValueChange = { texto = TopesPerfil.frase(it) },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.perfil_frase_placeholder)) },
                    supportingText = {
                        Text(
                            stringResource(R.string.perfil_frase_contador, TopesPerfil.caracteres(texto), TopesPerfil.FRASE_MAX_CARACTERES),
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.End,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onDismiss(); onGuardar(texto.trim().ifEmpty { null }) },
                enabled = texto.trim() != actual.orEmpty(),
            ) { Text(stringResource(R.string.chat_save)) }
        },
        dismissButton = {
            Row {
                if (!actual.isNullOrEmpty()) {
                    TextButton(onClick = { onDismiss(); onGuardar(null) }) {
                        Text(stringResource(R.string.perfil_quitar), color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/** El nombre visible, con lo que antes iba suelto en la pantalla (§19.1). */
@Composable
internal fun NombreVisibleDialog(actual: String?, onGuardar: (String) -> Unit, onDismiss: () -> Unit) {
    var texto by remember { mutableStateOf(actual.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.perfil_nombre_titulo)) },
        text = {
            Column {
                NotaPerfil(stringResource(R.string.perfil_nombre_pie))
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = texto,
                    onValueChange = { texto = TopesPerfil.nombre(it) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onDismiss(); onGuardar(texto.trim()) },
                enabled = texto.trim() != actual.orEmpty(),
            ) { Text(stringResource(R.string.chat_save)) }
        },
        dismissButton = {
            Row {
                if (!actual.isNullOrEmpty()) {
                    TextButton(onClick = { onDismiss(); onGuardar("") }) {
                        Text(stringResource(R.string.perfil_quitar), color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/**
 * O111: la portada. «Sin portada» y los 13 fondos de chat con sus muestras;
 * Cancelar · Guardar. Por el cable va solo el nombre del fondo (§19.3).
 */
@Composable
internal fun PortadaDialog(actual: String?, onGuardar: (String?) -> Unit, onDismiss: () -> Unit) {
    var elegida by remember { mutableStateOf(TopesPerfil.portada(actual)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.perfil_portada)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                NotaPerfil(stringResource(R.string.perfil_portada_explicacion))
                Spacer(Modifier.height(6.dp))
                val opciones: List<String?> = listOf<String?>(null) + FondosChat.TOKENS
                opciones.chunked(4).forEachIndexed { i, fila ->
                    if (i > 0) Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        fila.forEach { token ->
                            if (token == null) {
                                SinPortadaMuestra(activa = elegida == null) { elegida = null }
                            } else {
                                MuestraFondo(token, token == elegida, tam = 56.dp) { elegida = token }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onDismiss(); onGuardar(elegida) },
                enabled = elegida != TopesPerfil.portada(actual),
            ) { Text(stringResource(R.string.chat_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SinPortadaMuestra(activa: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(56.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp))
            .border(
                width = if (activa) 2.dp else 1.dp,
                color = if (activa) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(12.dp),
            )
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.perfil_portada_ninguna),
            style = MaterialTheme.typography.labelSmall,
            color = if (activa) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/**
 * O117 (§19.9): el filtro de las listas de elegir (reenviar, añadir miembros,
 * enviar a un contacto…), una píldora pequeña con el mismo filtro sin tildes
 * que la búsqueda del chat ([BusquedaTexto]).
 */
@Composable
internal fun PildoraFiltro(consulta: String, onConsulta: (String) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconoDecorativo(R.drawable.ic_buscar, tam = 18.dp, tinte = MaterialTheme.colorScheme.onSurfaceVariant)
            TextField(
                value = consulta,
                onValueChange = onConsulta,
                placeholder = { Text(stringResource(R.string.busqueda_placeholder)) },
                singleLine = true,
                colors = coloresCampoPildora(),
                modifier = Modifier.weight(1f),
            )
            if (consulta.isNotEmpty()) {
                androidx.compose.material3.IconButton(onClick = { onConsulta("") }, modifier = Modifier.size(40.dp)) {
                    IconoUi(R.drawable.ic_cerrar, stringResource(R.string.cd_close), tam = 18.dp)
                }
            }
        }
    }
}

/** Lo que pasa el filtro: todo con la consulta vacía; si no, lo que la contiene sin mayúsculas ni tildes. */
internal fun <T> List<T>.filtrarPorNombre(consulta: String, nombre: (T) -> String): List<T> =
    if (consulta.isBlank()) this else filter { BusquedaTexto.coincide(nombre(it), consulta) }

/** «Sin coincidencias» bajo la píldora cuando el filtro lo deja todo fuera. */
@Composable
internal fun SinCoincidencias() {
    Text(
        stringResource(R.string.chat_search_none),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 12.dp),
    )
}
