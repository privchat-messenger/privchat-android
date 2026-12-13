package es.secureaudit.privchat.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import es.secureaudit.privchat.chat.ContactUi
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import es.secureaudit.privchat.Fotos
import es.secureaudit.privchat.R
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.sp

/**
 * Avatar derivado del peer_id, no del nombre.
 *
 * El nombre lo pone el usuario y puede repetirse o cambiarse; el peer_id es
 * la clave. Que el color venga del peer_id hace que dos contactos con el
 * mismo nombre se distingan a simple vista, que es justo el caso que un
 * suplantador intentaría aprovechar.
 */
@Composable
fun PeerAvatar(
    peerId: String,
    name: String,
    size: Dp = 44.dp,
    foto: ByteArray? = null,
    /** Al tocarlo (1.13.1: ver la foto grande); null = no reacciona. */
    onClick: (() -> Unit)? = null,
) {
    val hue = (peerId.take(6).toIntOrNull(16) ?: 0) % 360
    val tint = Color.hsv(hue.toFloat(), 0.45f, 0.55f)
    // La foto (1.13.0) va DENTRO del mismo anillo de color: el color sale del
    // peer_id y no se puede elegir, asi que dos contactos con la misma foto
    // siguen distinguiendose (docs/diseno-foto-perfil.md §5).
    val imagen = foto?.let { bytes -> remember(peerId, bytes.contentHashCode()) { CacheAvatares.bitmap(peerId, bytes) } }
    Box(
        modifier = Modifier
            .size(size)
            .background(tint.copy(alpha = 0.28f), CircleShape)
            .border(1.dp, tint, CircleShape)
            .then(if (onClick != null) Modifier.clip(CircleShape).clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (imagen != null) {
            Image(
                bitmap = imagen.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().padding(1.5.dp).clip(CircleShape),
            )
        } else {
            Text(
                // «~Nombre» (2.15, nombre visible sin verificar): la inicial es la del nombre, no la tilde.
                text = name.trim().trimStart('~').trim().take(1).uppercase().ifBlank { "?" },
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                // En grande (el perfil, O102) la inicial crece con el círculo; en
                // las listas y cabeceras se queda en el tamaño de texto de siempre.
                fontSize = if (size >= 64.dp) {
                    (size.value * 0.4f).let { androidx.compose.ui.unit.TextUnit(it, androidx.compose.ui.unit.TextUnitType.Sp) }
                } else {
                    androidx.compose.ui.unit.TextUnit.Unspecified
                },
            )
        }
    }
}

/**
 * La foto de perfil a tamaño grande (1.13.1): al tocar el avatar en la
 * cabecera del chat, del grupo, del canal o en Mi identidad. Es la misma
 * foto de 256 px, que a pantalla completa se ve blanda: es lo que viaja y
 * no hay otra. Se cierra tocando en cualquier sitio.
 */
@Composable
fun VisorFotoPerfil(foto: ByteArray, nombre: String, onCerrar: () -> Unit) {
    val bitmap = remember(foto.contentHashCode()) { Fotos.decodificar(foto, Fotos.LADO_PERFIL * 2) }
    Dialog(onDismissRequest = onCerrar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onCerrar), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = nombre,
                    contentScale = ContentScale.Fit,
                    // Cuadrada y a todo el ancho: son 256 px estirados, y se asume.
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).aspectRatio(1f),
                )
            }
            Text(
                nombre,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
            )
            IconButton(onClick = onCerrar, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                IconoUi(R.drawable.ic_cerrar, stringResource(R.string.cd_close), tinte = Color.White)
            }
        }
    }
}

/** Las fotos de perfil decodificadas, por id y contenido: 12 KB de JPEG no se decodifican en cada fila. */
private object CacheAvatares {
    private val lru = android.util.LruCache<String, Bitmap>(96)
    fun bitmap(id: String, bytes: ByteArray): Bitmap? {
        val clave = id + ":" + bytes.contentHashCode()
        lru.get(clave)?.let { return it }
        return Fotos.decodificar(bytes, Fotos.LADO_PERFIL, paraMiniatura = true)?.also { lru.put(clave, it) }
    }
}

/** De donde sale una foto (galeria o camara), o quitar la que hay. Lo usan
 * Mi identidad, el grupo (admin) y el canal (publicador). */
@Composable
fun FotoOrigenDialog(
    titulo: String,
    tieneFoto: Boolean,
    onGaleria: () -> Unit,
    onCamara: () -> Unit,
    onQuitar: () -> Unit,
    onDismiss: () -> Unit,
    /** Mi perfil (§19.1): «Ver la foto» delante de las demás; null = no se ofrece. */
    onVer: (() -> Unit)? = null,
    /** Lo que se dice antes de elegir (Mi perfil: a quién llega y que no demuestra nada). */
    explicacion: String? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(titulo) },
        text = {
            Column {
                if (explicacion != null) {
                    Text(
                        explicacion,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                if (onVer != null) {
                    TextButton(onClick = { onDismiss(); onVer() }) {
                        IconoDecorativo(R.drawable.ic_identidad)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.perfil_foto_ver))
                    }
                }
                TextButton(onClick = { onDismiss(); onGaleria() }) {
                    IconoDecorativo(R.drawable.ic_galeria)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.attach_gallery))
                }
                TextButton(onClick = { onDismiss(); onCamara() }) {
                    IconoDecorativo(R.drawable.ic_camara)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.attach_camera))
                }
                if (tieneFoto) {
                    TextButton(onClick = { onDismiss(); onQuitar() }) {
                        IconoDecorativo(R.drawable.ic_borrar, tinte = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.perfil_foto_quitar), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Etiqueta compacta para estados: verificado, efímero, sin entregar. */
@Composable
fun Chip(text: String, tint: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(tint.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text = text, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun Mono(text: String, size: Int = 13, color: Color = MaterialTheme.colorScheme.onSurface) {
    Text(text = text, fontFamily = FontFamily.Monospace, fontSize = size.sp, color = color)
}

@Composable
fun SectionLabel(text: String, @androidx.annotation.DrawableRes icono: Int? = null) {
    // Con icono (1.12.0) la etiqueta lo lleva delante, pequeño y del mismo
    // color: es decoracion, TalkBack lee el texto.
    androidx.compose.foundation.layout.Row(
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        if (icono != null) {
            IconoDecorativo(icono, tam = 14.dp, tinte = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            letterSpacing = 1.sp,
        )
    }
}

/**
 * Tarjeta gris de las pantallas de ajustes.
 *
 * Vive aqui y no en IdentityScreen porque la usan tambien las pantallas de
 * donaciones e invitaciones: era privada de una pantalla y la segunda que la
 * necesito no podia verla.
 */
@Composable
fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .padding(16.dp),
        content = content,
    )
}

/**
 * El «Atrás» de toda barra superior: una flecha, con «Atrás» como descripción
 * para TalkBack. Hasta la 1.12.0 era texto; pasó a icono el
 * 06-09-2026 para que fuera como en las mensajerías grandes.
 */
@Composable
fun BotonAtras(onBack: () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onBack) {
        IconoUi(
            es.secureaudit.privchat.R.drawable.ic_atras,
            androidx.compose.ui.res.stringResource(es.secureaudit.privchat.R.string.back),
            tam = 24.dp,
        )
    }
}

/** El «Más» del chat, el grupo y el canal: tres puntos, con «Más» como descripción. */
@Composable
fun BotonMas(onClick: () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onClick) {
        IconoUi(
            es.secureaudit.privchat.R.drawable.ic_mas,
            androidx.compose.ui.res.stringResource(es.secureaudit.privchat.R.string.chat_more),
            tam = 24.dp,
        )
    }
}

/**
 * Los tres niveles de confianza de un contacto (1.14.0, lote A). No es
 * nada nuevo: es ponerle nombre a lo que la app ya sabia. Solo el tercero
 * significa que alguien comprobo la huella.
 */
enum class NivelConfianza(val etiqueta: Int, val explicacion: Int) {
    PRESENTADO(R.string.confianza_presentado, R.string.confianza_presentado_expl),
    INVITACION(R.string.confianza_invitacion, R.string.confianza_invitacion_expl),
    VERIFICADO(R.string.confianza_verificado, R.string.confianza_verificado_expl),
}

fun nivelConfianza(c: ContactUi): NivelConfianza = when {
    c.verified -> NivelConfianza.VERIFICADO
    c.viaGrupo != null -> NivelConfianza.PRESENTADO
    else -> NivelConfianza.INVITACION
}

/** Presets de «cuando» (epoch segundos) para recordatorios y envios programados. */
private fun presetsDeTiempo(): List<Pair<Int, Double>> {
    val ahora = java.util.Calendar.getInstance()
    fun a(hora: Int, diasMas: Int): Double {
        val c = ahora.clone() as java.util.Calendar
        c.add(java.util.Calendar.DAY_OF_YEAR, diasMas)
        c.set(java.util.Calendar.HOUR_OF_DAY, hora)
        c.set(java.util.Calendar.MINUTE, 0)
        c.set(java.util.Calendar.SECOND, 0)
        return c.timeInMillis / 1000.0
    }
    val ahoraS = ahora.timeInMillis / 1000.0
    val noche = a(20, 0).let { if (it > ahoraS + 60) it else a(20, 1) }
    return listOf(
        R.string.tiempo_1h to ahoraS + 3600,
        R.string.tiempo_noche to noche,
        R.string.tiempo_manana to a(9, 1),
        R.string.tiempo_semana to ahoraS + 7 * 24 * 3600,
    )
}

/** Elegir un momento entre cuatro presets (recordatorio, envio programado). */
@Composable
fun OpcionesTiempoDialog(
    titulo: String,
    conQuitar: Boolean,
    onElegir: (Double) -> Unit,
    onQuitar: () -> Unit = {},
    /** «Elegir fecha y hora…»: quien llama abre el selector. Null = solo los plazos fijos. */
    onFechaLibre: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val presets = remember { presetsDeTiempo() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(titulo) },
        text = {
            Column {
                for ((etiqueta, cuando) in presets) {
                    TextButton(onClick = { onDismiss(); onElegir(cuando) }) { Text(stringResource(etiqueta)) }
                }
                if (onFechaLibre != null) {
                    TextButton(onClick = { onDismiss(); onFechaLibre() }) {
                        Text(stringResource(R.string.agenda_elegir_fecha))
                    }
                }
                if (conQuitar) {
                    TextButton(onClick = { onDismiss(); onQuitar() }) {
                        Text(stringResource(R.string.recordatorio_quitar), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** La nota privada de un chat: tuya, local, nunca viaja. */
@Composable
fun NotaDialog(actual: String, onGuardar: (String) -> Unit, onDismiss: () -> Unit) {
    var texto by remember(actual) { mutableStateOf(actual) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.nota_menu)) },
        text = {
            OutlinedTextField(
                value = texto,
                onValueChange = { if (it.length <= 2000) texto = it },
                placeholder = { Text(stringResource(R.string.nota_placeholder)) },
                minLines = 3,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onDismiss(); onGuardar(texto) }) { Text(stringResource(R.string.msg_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** «Eliminar para todos» es una peticion, y el dialogo lo dice (lote B §2). */
@Composable
fun EliminarParaTodosDialog(onConfirmar: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.eliminar_todos_titulo)) },
        text = { Text(stringResource(R.string.eliminar_todos_texto)) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirmar() }) {
                Text(stringResource(R.string.msg_eliminar_todos), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Crear una encuesta de grupo (lote B §3): pregunta, hasta seis opciones, una o varias respuestas. */
@Composable
fun EncuestaDialog(onCrear: (pregunta: String, opciones: List<String>, multiple: Boolean) -> Unit, onDismiss: () -> Unit) {
    var pregunta by remember { mutableStateOf("") }
    val opciones = remember { mutableStateListOf("", "", "", "", "", "") }
    var multiple by remember { mutableStateOf(false) }
    val validas = opciones.map { it.trim() }.filter { it.isNotEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.encuesta_nueva)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = pregunta,
                    onValueChange = { if (it.length <= 200) pregunta = it },
                    placeholder = { Text(stringResource(R.string.encuesta_pregunta)) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                for (i in opciones.indices) {
                    if (i >= 2 && opciones[i - 1].isBlank() && opciones[i].isBlank()) continue
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = opciones[i],
                        onValueChange = { if (it.length <= 80) opciones[i] = it },
                        placeholder = { Text(stringResource(R.string.encuesta_opcion, i + 1)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(checked = multiple, onCheckedChange = { multiple = it })
                    Text(stringResource(R.string.encuesta_multiple), style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    stringResource(R.string.encuesta_coste),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = pregunta.isNotBlank() && validas.size >= 2,
                onClick = { onDismiss(); onCrear(pregunta.trim(), validas, multiple) },
            ) { Text(stringResource(R.string.encuesta_crear)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** La encuesta en la conversacion: opciones tocables, recuento y tu voto (lote B §3). */
@Composable
internal fun EncuestaBurbuja(
    e: es.secureaudit.privchat.chat.EncuestaUi,
    onVotar: (List<Int>) -> Unit,
    /** La traducción de la conversación (docs/diseno-traduccion-chats.md §7.2); null = no se ofrece (o la encuesta es mía). */
    traduccion: EstadoTraduccion? = null,
    /** Quién la ha hecho, para recordar su idioma. */
    remitente: String? = null,
) {
    // La pregunta va con el tipo «texto» y cada opción con «o<n>», bajo la clave de la encuesta.
    val idTraduccion = es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.claveEncuesta(e.id)
    val clavePregunta = idTraduccion to es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.TIPO_TEXTO
    if (traduccion != null) androidx.compose.runtime.LaunchedEffect(idTraduccion) { traduccion.cargarPrefijo(idTraduccion) }
    val hecha = traduccion?.hechas?.get(clavePregunta)
    val traducida = hecha?.takeIf { traduccion.viendoOriginal[clavePregunta] != true }
    Column {
        Text(traducida?.texto ?: e.pregunta, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        val mias = e.opciones.withIndex().filter { it.value.mia }.map { it.index }.toSet()
        for ((i, o) in e.opciones.withIndex()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (o.mia) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                    // Cerrada (1.21.0): el recuento se queda, pero ya no se vota.
                    .clickable(enabled = !e.cerrada) {
                        val nuevas = if (e.multiple) {
                            if (i in mias) mias - i else mias + i
                        } else {
                            if (i in mias) emptySet() else setOf(i)
                        }
                        onVotar(nuevas.sorted())
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (o.mia) {
                    IconoDecorativo(R.drawable.ic_marca, tam = 16.dp, tinte = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    // La opción que no se pudo traducir se queda en original.
                    traducida?.let { traduccion?.hechas?.get(idTraduccion to "o$i")?.texto } ?: o.texto,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    o.votos.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (e.votantes == 0) stringResource(R.string.encuesta_sin_votos) else stringResource(R.string.encuesta_votantes, e.votantes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (e.cerrada) {
                Spacer(Modifier.width(6.dp))
                Chip(stringResource(R.string.encuesta_cerrada), MaterialTheme.colorScheme.secondary)
            }
        }
        // Traducida: sus avisos y la etiqueta que no se quita, con «Ver original» a un toque (§8.1).
        // Sin traducir: «Traducir del ruso», que traduce la pregunta y las opciones.
        if (traduccion != null) {
            if (hecha == null) {
                ChipTraduccion(
                    traduccion, idTraduccion, es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.TIPO_TEXTO, e.pregunta, remitente,
                    extras = e.opciones.mapIndexed { i, o -> "o$i" to o.texto },
                )
            } else if (traducida != null) {
                AvisosTraduccion(traducida.avisos)
                EtiquetaTraduccion(stringResource(R.string.traduccion_ver_original)) { traduccion.alternarOriginal(clavePregunta) }
            } else {
                EtiquetaTraduccion(stringResource(R.string.traduccion_ver_traduccion), conEtiqueta = false) { traduccion.alternarOriginal(clavePregunta) }
            }
        }
    }
}

/**
 * Reloj de pantalla (1.16.0): segundos epoch que avanzan cada [periodoMs]
 * mientras la composicion viva. Sirve para que «enviando…» pase a «sin
 * confirmar» al cumplirse la ventana de RetryPolicy.CALMA_SECONDS aunque el
 * motor no haya refrescado nada entre medias.
 */
@Composable
fun rememberAhoraSegundos(periodoMs: Long = 30_000L): Double {
    var ahora by remember { mutableStateOf(System.currentTimeMillis() / 1000.0) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(periodoMs)
            ahora = System.currentTimeMillis() / 1000.0
        }
    }
    return ahora
}

/**
 * El vacio de una conversacion, un grupo o un canal, en tarjeta (1.16.0):
 * un icono y el texto de siempre sobre una superficie redondeada, en vez de
 * una linea suelta en medio de la pantalla. Solo apariencia; el texto es el
 * mismo que decia antes.
 */
@Composable
fun TarjetaVacia(icono: Int, texto: String, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconoDecorativo(icono, tam = 28.dp, tinte = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(10.dp))
            Text(
                texto,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

/**
 * Antes de mandar un archivo por encima de Attachments.UMBRAL_AVISO (1.18.0):
 * el tamaño, el tiempo previsible por Tor (a 400 KB/s, que es lo habitual)
 * y el recordatorio de que el otro tiene que estar encendido.
 */
@Composable
fun ArchivoGrandeDialog(nombre: String, bytes: Long, onEnviar: () -> Unit, onCancel: () -> Unit) {
    // Por Tor se miden ~400 KB/s. Con varios GB el resultado son horas, y
    // decirlo en minutos («440 minutos») no ayuda a nadie (1.20.0).
    val minutos = kotlin.math.ceil(bytes / (400.0 * 1024) / 60.0).toInt()
    val tiempo = when {
        minutos <= 1 -> stringResource(R.string.archivo_grande_menos_minuto)
        minutos < 90 -> stringResource(R.string.archivo_grande_minutos, minutos)
        else -> stringResource(R.string.archivo_grande_horas, kotlin.math.ceil(minutos / 60.0).toInt())
    }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.archivo_grande_titulo)) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(
                    stringResource(
                        R.string.archivo_grande_cuerpo,
                        nombre,
                        es.secureaudit.privchat.Attachments.tamanoLegible(bytes),
                        tiempo,
                    ),
                )
                // Con horas por delante hay dos condiciones que conviene decir
                // antes y no despues: el otro telefono encendido y el tuyo con
                // bateria. La transferencia se reanuda sola, pero no avanza si
                // no hay nadie al otro lado.
                if (minutos >= 90) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.archivo_grande_horas_aviso),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onEnviar) { Text(stringResource(R.string.archivo_grande_enviar)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
