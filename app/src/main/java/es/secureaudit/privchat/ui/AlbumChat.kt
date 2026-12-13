package es.secureaudit.privchat.ui

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.secureaudit.privchat.Fotos
import es.secureaudit.privchat.Multimedia
import es.secureaudit.privchat.chat.AttachmentUi
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.ui.theme.colorVerificado
import java.time.Instant
import java.time.ZoneId

/**
 * O107 (diseño de Apariencia §18.6, 15-11): el álbum de fotos del chat 1:1,
 * como en WhatsApp. Es SOLO pintado: cada foto sigue siendo su mensaje (en la
 * base, en el cable y para el motor); aquí únicamente se decide que varias
 * seguidas se dibujen juntas.
 *
 * La lista del chat sigue teniendo un elemento por mensaje: la primera foto
 * del álbum pinta la cuadrícula entera y las demás no pintan nada. Así los
 * índices de la búsqueda, del salto a una cita y de «mensajes nuevos» no se
 * mueven.
 */
object Albumes {

    /** Entre una foto y la siguiente, como mucho esto para ir en el mismo álbum. */
    const val SEPARACION_MAX_S = 60.0

    /** Qué pinta cada mensaje de la lista. */
    sealed interface Papel {
        /** Se pinta como siempre. */
        data object Solo : Papel

        /** La primera foto de un álbum: pinta todas las de [miembros] (índices, en orden). */
        data class Cabeza(val miembros: List<Int>) : Papel

        /** Va dentro del álbum que empieza en [cabeza]: no pinta nada. */
        data class Miembro(val cabeza: Int) : Papel
    }

    /**
     * Una foto que puede ir en un álbum: no pegatinas ni GIF (van sin burbuja o
     * animados), ni de un solo uso, ni a medio llegar o preparándose, ni
     * demasiado grande para el visor de dentro, ni una respuesta (su cita no
     * cabe en la cuadrícula), ni nada que no sea una foto normal.
     */
    fun esFotoDeAlbum(m: MessageUi): Boolean {
        val a = m.attachment ?: return false
        val nombre = a.name.substringAfterLast('/')
        return Multimedia.esImagen(a.name) &&
            !es.secureaudit.p2pmsg.comun.ImagenAnimada.esPegatina(nombre) &&
            !nombre.startsWith(es.secureaudit.p2pmsg.comun.ImagenAnimada.PREFIJO_GIF) &&
            !nombre.endsWith(".gif", ignoreCase = true) &&
            !a.unaVez && !a.enCurso && a.preparando == null &&
            a.sizeBytes <= Multimedia.LIMITE_EN_APP &&
            m.replyTo == null && m.pago == null && m.llamada == null && !m.borradoRemoto && !m.esPanico
    }

    /** El papel de cada mensaje de [mensajes] (en orden de la conversación). */
    fun agrupar(mensajes: List<MessageUi>, zona: ZoneId = ZoneId.systemDefault()): List<Papel> {
        val papeles = MutableList<Papel>(mensajes.size) { Papel.Solo }
        var i = 0
        while (i < mensajes.size) {
            if (!esFotoDeAlbum(mensajes[i])) {
                i++
                continue
            }
            var fin = i
            while (fin + 1 < mensajes.size && vanJuntas(mensajes[fin], mensajes[fin + 1], zona)) fin++
            if (fin > i) {
                papeles[i] = Papel.Cabeza((i..fin).toList())
                for (j in i + 1..fin) papeles[j] = Papel.Miembro(i)
            }
            i = fin + 1
        }
        return papeles
    }

    private fun vanJuntas(a: MessageUi, b: MessageUi, zona: ZoneId): Boolean {
        if (!esFotoDeAlbum(b)) return false
        if (a.outgoing != b.outgoing || a.remitente != b.remitente) return false
        val diferencia = b.createdAt - a.createdAt
        if (diferencia < 0 || diferencia >= SEPARACION_MAX_S) return false
        return dia(a.createdAt, zona) == dia(b.createdAt, zona)
    }

    private fun dia(s: Double, zona: ZoneId) = Instant.ofEpochMilli((s * 1000).toLong()).atZone(zona).toLocalDate()
}

/** El ancho del álbum dentro de la burbuja (como la foto suelta más ancha, O104). */
private val ANCHO_ALBUM = 276.dp
private val HUECO = 2.dp

/**
 * La burbuja del álbum: la cuadrícula, el pie de la primera foto debajo y la
 * hora y el estado de la última (o de la que falle o siga en cola, que es lo
 * que hay que ver). Tocar una foto abre el visor, que se desliza por todas;
 * la pulsación larga la selecciona, como un mensaje cualquiera.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BurbujaAlbum(
    fotos: List<MessageUi>,
    cache: CacheMiniaturas,
    cargarAdjunto: suspend (String) -> ByteArray?,
    esPropio: Boolean,
    ahoraSegundos: Double,
    resaltado: Boolean,
    busqueda: String,
    coincidenciaActual: Boolean,
    seleccionActiva: Boolean,
    seleccionados: Set<String>,
    onVerImagen: (AttachmentUi) -> Unit,
    onAlternarSeleccion: (String) -> Unit,
    onEmpezarSeleccion: (String) -> Unit,
) {
    val saliente = fotos.first().outgoing
    val container = when {
        resaltado -> MaterialTheme.colorScheme.tertiaryContainer
        saliente -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (saliente) Alignment.End else Alignment.Start) {
        Surface(color = container, shape = formaBurbuja(saliente)) {
            Column(Modifier.width(ANCHO_ALBUM + 8.dp).padding(4.dp)) {
                val tesela: @Composable (Int, Modifier) -> Unit = { i, mod ->
                    val m = fotos[i]
                    TeselaAlbum(
                        adjunto = m.attachment!!,
                        cache = cache,
                        cargar = cargarAdjunto,
                        // La cuarta queda tapada por el «+N», así que cuenta como no vista
                        // (6 fotos = «+3»), igual que en el PC y en WhatsApp.
                        mas = if (i == 3 && fotos.size > 4) fotos.size - 3 else 0,
                        seleccionada = m.id in seleccionados,
                        onClick = { if (seleccionActiva) onAlternarSeleccion(m.id) else onVerImagen(m.attachment!!) },
                        onLongClick = { if (seleccionActiva) onAlternarSeleccion(m.id) else onEmpezarSeleccion(m.id) },
                        modifier = mod,
                    )
                }
                Cuadricula(fotos.size, tesela)
                val pie = fotos.first().attachment?.pie.orEmpty()
                if (pie.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        resaltarBusqueda(AnnotatedString(pie), busqueda, fondoResaltado(coincidenciaActual)),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
                Spacer(Modifier.height(2.dp))
                // La hora es la de la última; el estado, el de la que más importa ver.
                val ultima = fotos.last()
                val importante = fotos.firstOrNull { it.state == MessageState.FAILED || it.state == MessageState.PERDIDO }
                    ?: fotos.firstOrNull { it.state == MessageState.PENDING }
                    ?: ultima
                Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(ultima.time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (saliente && !esPropio) {
                        Text(
                            text = "  ·  " + importante.state.etiqueta(importante.attemptCount, importante.programadoPara, importante.createdAt, ahoraSegundos),
                            style = MaterialTheme.typography.labelSmall,
                            color = when (importante.state) {
                                MessageState.FAILED, MessageState.PERDIDO -> MaterialTheme.colorScheme.error
                                MessageState.ACKED -> colorVerificado
                                MessageState.EN_PAQUETE, MessageState.EN_BUZON, MessageState.POR_RADIO -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 2 lado a lado; 3 = una grande a la izquierda y dos apiladas; 4 o más = 2×2. */
@Composable
private fun Cuadricula(n: Int, tesela: @Composable (Int, Modifier) -> Unit) {
    val fila = Arrangement.spacedBy(HUECO)
    when (n) {
        2 -> Row(Modifier.width(ANCHO_ALBUM), horizontalArrangement = fila) {
            tesela(0, Modifier.weight(1f).aspectRatio(0.8f))
            tesela(1, Modifier.weight(1f).aspectRatio(0.8f))
        }
        3 -> Row(Modifier.width(ANCHO_ALBUM).height(ANCHO_ALBUM), horizontalArrangement = fila) {
            tesela(0, Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = fila) {
                tesela(1, Modifier.weight(1f).fillMaxWidth())
                tesela(2, Modifier.weight(1f).fillMaxWidth())
            }
        }
        else -> Column(Modifier.width(ANCHO_ALBUM), verticalArrangement = fila) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = fila) {
                tesela(0, Modifier.weight(1f).aspectRatio(1f))
                tesela(1, Modifier.weight(1f).aspectRatio(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = fila) {
                tesela(2, Modifier.weight(1f).aspectRatio(1f))
                tesela(3, Modifier.weight(1f).aspectRatio(1f))
            }
        }
    }
}

/** Una foto del álbum, recortada a su hueco; la cuarta de un álbum grande lleva «+N». */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TeselaAlbum(
    adjunto: AttachmentUi,
    cache: CacheMiniaturas,
    cargar: suspend (String) -> ByteArray?,
    mas: Int,
    seleccionada: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    val bitmap by produceState<Bitmap?>(cache.get(adjunto.id), adjunto.id) {
        if (value == null) {
            value = cargar(adjunto.id)?.let { Fotos.decodificar(it, Fotos.LADO_MINIATURA, paraMiniatura = true) }
                ?.also { cache.put(adjunto.id, it) }
        }
    }
    val forma = RoundedCornerShape(10.dp)
    Box(
        modifier
            .clip(forma)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (seleccionada) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, forma) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(it.asImageBitmap(), contentDescription = adjunto.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (mas > 0) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                Text("+$mas", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
