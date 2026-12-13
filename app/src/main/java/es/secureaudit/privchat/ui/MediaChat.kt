package es.secureaudit.privchat.ui

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.util.LruCache
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import es.secureaudit.privchat.Fotos
import es.secureaudit.privchat.GrabadoraVoz
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.AttachmentUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Piezas multimedia de la pantalla de chat: miniatura de imagen, visor a
 * pantalla completa, burbuja de audio con su reproductor y barra de grabación.
 *
 * La regla común a todas: el contenido descifrado vive solo en memoria. La
 * miniatura se decodifica de los bytes descifrados, el visor también, y el
 * audio se reproduce por [MediaDataSource] — a diferencia de "abrir en otra
 * app", que obliga a dejar una copia en claro en la caché, aquí no se escribe
 * ni un byte de claro en disco.
 */

/**
 * Miniaturas ya decodificadas, para no descifrar y decodificar el mismo
 * adjunto en cada pasada de scroll. Acotada en bytes, no en entradas: una
 * miniatura RGB_565 de 512 px son ~0,5 MB, así que caben decenas.
 */
class CacheMiniaturas(maxBytes: Int = 32 * 1024 * 1024) {
    private val lru = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    // Las duraciones de los videos, aparte: pesan nada y perderlas obligaria
    // a descifrar el adjunto entero solo para volver a leer un numero.
    private val duraciones = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun get(id: String): Bitmap? = lru.get(id)
    fun put(id: String, bitmap: Bitmap) { lru.put(id, bitmap) }
    fun duracionMs(id: String): Int? = duraciones[id]
    fun ponDuracionMs(id: String, ms: Int) { duraciones[id] = ms }
}

private sealed interface EstadoMiniatura {
    data object Cargando : EstadoMiniatura
    data class Lista(val bitmap: Bitmap) : EstadoMiniatura
    /** Un GIF o WebP animado (O99): se pinta moviéndose, como en las apps grandes. */
    data class Animada(val dibujo: android.graphics.drawable.AnimatedImageDrawable) : EstadoMiniatura
    /** No se pudo descifrar o decodificar: la burbuja cae al adjunto genérico. */
    data object Fallida : EstadoMiniatura
}

/**
 * La imagen dentro de la burbuja.
 *
 * @param cargar descifra el adjunto (E/S: ya viene despachada a IO).
 * @param generico qué pintar si los bytes no decodifican: el adjunto de
 *   siempre, con lo que un fichero corrupto sigue siendo abrible fuera.
 */
@Composable
fun MiniaturaImagen(
    attachment: AttachmentUi,
    cache: CacheMiniaturas,
    cargar: suspend (String) -> ByteArray?,
    onVer: () -> Unit,
    generico: @Composable () -> Unit,
) {
    // O99: un .gif o .webp puede estar animado; se mira en los bytes (la
    // caché de mapas de bits solo guarda fotogramas quietos).
    val animable = attachment.name.substringAfterLast('.').lowercase() in setOf("gif", "webp")
    val pegatina = es.secureaudit.p2pmsg.comun.ImagenAnimada.esPegatina(attachment.name)
    val estado by produceState<EstadoMiniatura>(EstadoMiniatura.Cargando, attachment.id) {
        if (!animable) cache.get(attachment.id)?.let {
            value = EstadoMiniatura.Lista(it)
            return@produceState
        }
        val bytes = cargar(attachment.id)
        if (bytes != null && animable && es.secureaudit.p2pmsg.comun.ImagenAnimada.esAnimada(bytes)) {
            val dibujo = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes)))
                }.getOrNull()
            }
            if (dibujo is android.graphics.drawable.AnimatedImageDrawable) {
                value = EstadoMiniatura.Animada(dibujo)
                return@produceState
            }
        }
        val bitmap = bytes?.let { Fotos.decodificar(it, if (pegatina) Fotos.LADO_MINIATURA else Fotos.LADO_BURBUJA, paraMiniatura = true) }
        value = if (bitmap != null) {
            cache.put(attachment.id, bitmap)
            EstadoMiniatura.Lista(bitmap)
        } else {
            EstadoMiniatura.Fallida
        }
    }

    when (val actual = estado) {
        is EstadoMiniatura.Cargando -> Box(
            Modifier
                .size(width = 240.dp, height = 180.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }

        is EstadoMiniatura.Lista -> {
            val proporcion = actual.bitmap.width.toFloat() / actual.bitmap.height.toFloat()
            Image(
                bitmap = actual.bitmap.asImageBitmap(),
                contentDescription = attachment.name,
                contentScale = ContentScale.Fit,
                modifier = tamMiniatura(proporcion, pegatina).clickable { onVer() },
            )
        }

        is EstadoMiniatura.Animada -> {
            val dibujo = actual.dibujo
            val proporcion = dibujo.intrinsicWidth.toFloat() / dibujo.intrinsicHeight.coerceAtLeast(1).toFloat()
            // Con «animaciones reducidas» se queda quieto en su primer fotograma.
            val moverse = es.secureaudit.privchat.ui.theme.LocalApariencia.current.animaciones != es.secureaudit.privchat.apariencia.Animaciones.REDUCIDAS
            DisposableEffect(dibujo, moverse) {
                if (moverse) dibujo.start()
                onDispose { dibujo.stop() }
            }
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { ctx ->
                    android.widget.ImageView(ctx).apply {
                        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                        setImageDrawable(dibujo)
                        contentDescription = attachment.name
                    }
                },
                modifier = tamMiniatura(proporcion, pegatina, anchoFijo = true).clickable { onVer() },
            )
        }

        is EstadoMiniatura.Fallida -> generico()
    }
}

/**
 * El tamaño de la imagen en la burbuja (O104, 15-11): la foto ENTERA, hasta
 * 280 dp de ancho y 440 dp de alto, y con el tamaño EXACTO de lo que se pinta.
 * Antes era «hasta 240 de ancho» con un alto de como mucho 320: una foto
 * vertical quedaba en ~180×320 dentro de una caja de 240 y una burbuja de 300,
 * con un hueco vacío al lado (y el GIF fallido de O100, pequeño en una burbuja
 * enorme). Una pegatina (O99) sigue más pequeña, 160 dp, sin burbuja.
 */
private fun tamMiniatura(proporcion: Float, pegatina: Boolean, @Suppress("UNUSED_PARAMETER") anchoFijo: Boolean = false): Modifier {
    val base = tamExacto(proporcion, if (pegatina) 160f else ANCHO_FOTO_BURBUJA, if (pegatina) 200f else ALTO_FOTO_BURBUJA)
    return if (pegatina) base else base.clip(RoundedCornerShape(12.dp))
}

/**
 * Una barra de avance del ancho de la burbuja que NO le impone el suyo (O104):
 * la barra de Material pide 240 dp de ancho mínimo, y en una burbuja que se
 * ajusta a una foto más estrecha la volvía a ensanchar. Dentro de una caja de
 * `matchParentSize` no cuenta para medir.
 */
@Composable
internal fun BarraSinAnchoPropio(barra: @Composable (Modifier) -> Unit) {
    Box(Modifier.fillMaxWidth().height(4.dp)) { barra(Modifier.matchParentSize()) }
}

/** Lo máximo que ocupa una foto en la burbuja (O104). */
internal const val ANCHO_FOTO_BURBUJA = 280f
internal const val ALTO_FOTO_BURBUJA = 440f

/**
 * El tamaño exacto de una foto de [proporcion] (ancho/alto) que cabe entera en
 * [anchoMax]×[altoMax]: ni más ancha de lo que se pinta (sin hueco al lado) ni
 * más baja de 80 dp (una panorámica muy estrecha). Lo usa también la burbuja
 * provisional de lo que se está enviando.
 */
internal fun tamExacto(proporcion: Float, anchoMax: Float = ANCHO_FOTO_BURBUJA, altoMax: Float = ALTO_FOTO_BURBUJA): Modifier {
    val p = if (proporcion.isFinite() && proporcion > 0f) proporcion else 1f
    var ancho = anchoMax
    var alto = ancho / p
    if (alto > altoMax) {
        alto = altoMax
        ancho = alto * p
    }
    return Modifier.size(width = ancho.dp, height = alto.coerceAtLeast(80f).dp)
}

/**
 * Las imagenes a pantalla completa, decodificadas a mas resolucion que la
 * miniatura pero siempre desde memoria. "Abrir en otra app" queda como
 * salida explicita —para guardarla o compartirla— porque ese camino si deja
 * la copia en claro en cache y debe ser una decision, no un efecto.
 *
 * Desde la 1.13.1 el visor recibe **todas** las fotos de la conversacion y
 * pasa de una a otra con el dedo: antes habia que salir y volver a entrar.
 * El pellizco sigue haciendo zoom; solo consume el gesto cuando hay zoom (o
 * dos dedos), para que el arrastre a un dedo sin zoom sea el del paginador.
 */
@Composable
fun VisorImagenes(
    fotos: List<AttachmentUi>,
    inicial: Int,
    cargar: suspend (String) -> ByteArray?,
    onAbrirFuera: (AttachmentUi) -> Unit,
    onGuardar: (AttachmentUi) -> Unit,
    onCerrar: () -> Unit,
) {
    Dialog(onDismissRequest = onCerrar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val paginador = androidx.compose.foundation.pager.rememberPagerState(
                initialPage = inicial.coerceIn(0, (fotos.size - 1).coerceAtLeast(0)),
            ) { fotos.size }
            androidx.compose.foundation.pager.HorizontalPager(
                state = paginador,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
            ) { pagina ->
                PaginaImagen(fotos[pagina], cargar)
            }
            val actual = fotos[paginador.currentPage]
            IconButton(onClick = onCerrar, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                IconoUi(R.drawable.ic_cerrar, stringResource(R.string.cd_close), tinte = Color.White)
            }
            if (fotos.size > 1) {
                Text(
                    "${paginador.currentPage + 1} / ${fotos.size}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
                )
            }
            Column(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (actual.pie.isNotBlank()) {
                    Text(
                        actual.pie,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = 4,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onGuardar(actual) }) {
                        Text(stringResource(R.string.msg_save), color = Color.White)
                    }
                    TextButton(onClick = { onAbrirFuera(actual) }) {
                        Text(stringResource(R.string.image_open_external), color = Color.White)
                    }
                }
            }
        }
    }
}

/** El visor de una sola imagen: el de siempre, sobre [VisorImagenes]. */
@Composable
fun VisorImagen(
    attachment: AttachmentUi,
    cargar: suspend (String) -> ByteArray?,
    /** Pie de la foto (1.12.1), debajo de la imagen; vacio = nada. */
    pie: String = "",
    onAbrirFuera: () -> Unit,
    onGuardar: () -> Unit,
    onCerrar: () -> Unit,
) {
    VisorImagenes(
        fotos = listOf(if (pie.isNotBlank() && attachment.pie.isBlank()) attachment.copy(pie = pie) else attachment),
        inicial = 0,
        cargar = cargar,
        onAbrirFuera = { onAbrirFuera() },
        onGuardar = { onGuardar() },
        onCerrar = onCerrar,
    )
}

/** Una pagina del visor: la imagen con su zoom por pellizco y doble toque. */
@Composable
private fun PaginaImagen(attachment: AttachmentUi, cargar: suspend (String) -> ByteArray?) {
    Box(Modifier.fillMaxSize()) {
        val bitmap by produceState<Bitmap?>(null, attachment.id) {
            value = cargar(attachment.id)?.let { Fotos.decodificar(it, Fotos.LADO_VISOR) }
        }
        val actual = bitmap
        var escala by remember(attachment.id) { mutableFloatStateOf(1f) }
        var desplazamiento by remember(attachment.id) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        if (actual != null) {
            Image(
                bitmap = actual.asImageBitmap(),
                contentDescription = attachment.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 48.dp)
                    .pointerInput(attachment.id) {
                        // Zoom y arrastre solo cuando toca: con un dedo y sin
                        // zoom no se consume nada, y el paginador pasa de foto.
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val evento = awaitPointerEvent()
                                val zoom = evento.calculateZoom()
                                val arrastre = evento.calculatePan()
                                if (evento.changes.size > 1 || escala > 1f) {
                                    escala = (escala * zoom).coerceIn(1f, 6f)
                                    desplazamiento = if (escala > 1f) {
                                        desplazamiento + arrastre
                                    } else {
                                        androidx.compose.ui.geometry.Offset.Zero
                                    }
                                    evento.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } while (evento.changes.any { it.pressed })
                        }
                    }
                    .pointerInput(attachment.id) {
                        detectTapGestures(onDoubleTap = {
                            escala = 1f
                            desplazamiento = androidx.compose.ui.geometry.Offset.Zero
                        })
                    }
                    .graphicsLayer {
                        scaleX = escala
                        scaleY = escala
                        translationX = desplazamiento.x
                        translationY = desplazamiento.y
                    },
            )
        } else {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
}

/** [MediaPlayer] leyendo de un ByteArray: el audio descifrado nunca pisa el disco. */
/**
 * Una nota de voz Codec2 de la malla (cuerpo `PCV2`) → PCM 16 kHz → WAV, para
 * que `MediaPlayer` la reproduzca como cualquier otra (docs/diseno-codec2-voip.md
 * §2). Lo que no empiece por `PCV2` (Opus, AAC) sale tal cual.
 */
private fun aReproducible(bytes: ByteArray): ByteArray {
    if (bytes.size < 7 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'C'.code.toByte() ||
        bytes[2] != 'V'.code.toByte() || bytes[3] != '2'.code.toByte()
    ) return bytes
    val nota = es.secureaudit.p2pmsg.protocol.VozMalla.decode(bytes) ?: return bytes
    val pcm = es.secureaudit.p2pmsg.audio.Codec2Nativo.descodificar(nota.tramas, nota.modo) ?: return bytes
    return wavDePcm16(pcm, 16_000)
}

/** Envuelve PCM de 16 bits mono LE en una cabecera WAV mínima. */
private fun wavDePcm16(pcm: ByteArray, tasa: Int): ByteArray {
    val bb = java.nio.ByteBuffer.allocate(44 + pcm.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    bb.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
    bb.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        .putInt(tasa).putInt(tasa * 2).putShort(2).putShort(16)
    bb.put("data".toByteArray()).putInt(pcm.size).put(pcm)
    return bb.array()
}

internal class FuenteMemoria(private val datos: ByteArray) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= datos.size) return -1
        val n = minOf(size, datos.size - position.toInt())
        System.arraycopy(datos, position.toInt(), buffer, offset, n)
        return n
    }

    override fun getSize(): Long = datos.size.toLong()
    override fun close() {}
}

/**
 * Un reproductor para toda la conversación: darle al play en una nota para la
 * anterior, como en cualquier app de mensajería. Vive `remember`-izado en
 * ChatScreen y se libera al salir de la pantalla.
 */
class ReproductorVoz {
    /** Id del adjunto cargado en el reproductor (sonando o en pausa), o null. */
    var enCurso by mutableStateOf<String?>(null)
        private set
    var sonando by mutableStateOf(false)
        private set
    var duracionMs by mutableIntStateOf(0)
        private set
    var posicionMs by mutableIntStateOf(0)

    private var player: MediaPlayer? = null

    /**
     * Que hacer cuando una nota acaba. La conversacion lo usa para encadenar
     * notas consecutivas —la siguiente suena sola si el mensaje de despues
     * tambien es audio; cualquier otro mensaje en medio corta— y la galeria
     * para recorrer su lista de notas. Desde el 05-09-2026.
     * Recibe el id de la que acabo.
     */
    var alTerminar: ((String) -> Unit)? = null

    /** Play/pausa sobre [id]; si hay otra nota cargada, la sustituye. */
    fun alternar(id: String, bytes: ByteArray) {
        if (enCurso == id) {
            val p = player ?: return
            if (sonando) p.pause() else p.start()
            sonando = !sonando
            return
        }
        liberar()
        try {
            val p = MediaPlayer()
            p.setDataSource(FuenteMemoria(aReproducible(bytes)))
            p.prepare()
            p.setOnCompletionListener {
                sonando = false
                posicionMs = 0
                val terminada = enCurso
                if (terminada != null) alTerminar?.invoke(terminada)
            }
            // MediaPlayer no sabe la duración de un flujo ADTS (da -1); se
            // cuenta sobre las tramas. Otros formatos (mp3, m4a) sí la traen.
            duracionMs = if (p.duration > 0) p.duration else GrabadoraVoz.duracionMs(bytes)
            player = p
            enCurso = id
            posicionMs = 0
            p.start()
            sonando = true
            // La velocidad elegida se hereda en la nota siguiente.
            if (velocidad != 1f) aplicarVelocidad()
        } catch (e: Exception) {
            liberar()
        }
    }

    /**
     * Velocidad de reproduccion. Se recuerda entre notas dentro de la misma
     * pantalla: quien escucha al doble lo quiere para todas, no para una.
     *
     * `PlaybackParams` existe desde API 23 y aqui el minimo es 33, asi que no
     * hace falta guardarla. Si el dispositivo la rechaza —algunos decodifican
     * a velocidad fija— se vuelve a 1x en vez de dejar el reproductor mudo.
     */
    var velocidad by mutableStateOf(1f)
        private set

    private val VELOCIDADES = listOf(1f, 1.5f, 2f)

    /** Pasa a la siguiente velocidad del ciclo y la aplica si algo suena. */
    fun siguienteVelocidad() {
        val i = VELOCIDADES.indexOfFirst { kotlin.math.abs(it - velocidad) < 0.01f }
        velocidad = VELOCIDADES[(i + 1) % VELOCIDADES.size]
        aplicarVelocidad()
    }

    private fun aplicarVelocidad() {
        val p = player ?: return
        try {
            val sonabaAntes = sonando
            p.playbackParams = p.playbackParams.setSpeed(velocidad)
            // setSpeed arranca la reproduccion en algunas versiones: si estaba
            // en pausa, se vuelve a pausar para no sorprender al usuario.
            if (!sonabaAntes && p.isPlaying) p.pause()
        } catch (e: Exception) {
            velocidad = 1f
        }
    }

    fun posicionActual(): Int = try {
        player?.currentPosition ?: 0
    } catch (e: Exception) {
        0
    }

    fun liberar() {
        runCatching { player?.release() }
        player = null
        enCurso = null
        sonando = false
        duracionMs = 0
        posicionMs = 0
    }
}

internal fun tiempo(ms: Int): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** La nota de voz (o cualquier audio) dentro de la burbuja: play/pausa y progreso. */
@Composable
fun BurbujaAudio(
    attachment: AttachmentUi,
    reproductor: ReproductorVoz,
    cargar: suspend (String) -> ByteArray?,
    cache: CacheMiniaturas? = null,
) {
    val scope = rememberCoroutineScope()
    var cargando by remember { mutableStateOf(false) }
    val esEsta = reproductor.enCurso == attachment.id
    val descVelocidad = stringResource(R.string.voz_velocidad)
    // La nota enseña su duracion en vez de sus KB, como cualquier mensajeria:
    // se descifra una vez, se mide (Ogg Opus o ADTS, GrabadoraVoz.duracionMs)
    // y se recuerda en la cache, como la duracion de los videos.
    val duracion by produceState(cache?.duracionMs(attachment.id), attachment.id) {
        if (value != null) return@produceState
        val bytes = cargar(attachment.id) ?: return@produceState
        val ms = GrabadoraVoz.duracionMs(bytes)
        cache?.ponDuracionMs(attachment.id, ms)
        value = ms
    }

    // El progreso se muestrea mientras suena; al pausar se queda donde está.
    LaunchedEffect(esEsta, reproductor.sonando) {
        while (esEsta && reproductor.sonando) {
            reproductor.posicionMs = reproductor.posicionActual()
            delay(200)
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = {
                if (esEsta) {
                    reproductor.alternar(attachment.id, ByteArray(0))
                } else if (!cargando) {
                    cargando = true
                    scope.launch {
                        val bytes = cargar(attachment.id)
                        cargando = false
                        if (bytes != null && bytes.isNotEmpty()) reproductor.alternar(attachment.id, bytes)
                    }
                }
            },
            enabled = !cargando,
        ) {
            val sonandoAhora = esEsta && reproductor.sonando
            IconoUi(
                if (sonandoAhora) R.drawable.ic_pausa else R.drawable.ic_reproducir,
                stringResource(if (sonandoAhora) R.string.cd_pause else R.string.cd_play),
            )
        }
        Column(Modifier.widthIn(min = 140.dp, max = 200.dp)) {
            Text(
                // Las notas propias llevan nombre generado; se enseña la
                // etiqueta traducida. Un audio cualquiera conserva su nombre.
                text = if (GrabadoraVoz.esNota(attachment.name)) stringResource(R.string.voice_note) else attachment.name,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(4.dp))
            if (esEsta && reproductor.duracionMs > 0) {
                LinearProgressIndicator(
                    progress = {
                        (reproductor.posicionMs.toFloat() / reproductor.duracionMs).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${tiempo(reproductor.posicionMs)} / ${tiempo(reproductor.duracionMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    // La velocidad solo aparece con una nota cargada: fuera de
                    // ahi no tendria nada sobre lo que actuar.
                    Text(
                        text = if (reproductor.velocidad == 1f) "1x"
                        else if (reproductor.velocidad == 1.5f) "1,5x" else "2x",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { reproductor.siguienteVelocidad() }
                            .semantics { contentDescription = descVelocidad }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            } else {
                Text(
                    duracion?.takeIf { it > 0 }?.let { tiempo(it) } ?: attachment.humanSize(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Sustituye al campo de texto mientras se graba: punto rojo parpadeante,
 * contador, descartar y enviar. El contador lee [GrabadoraVoz.segundos] por
 * muestreo — la grabadora vive en su hilo y no empuja estado a Compose.
 */
@Composable
fun BarraGrabacion(
    grabadora: GrabadoraVoz,
    onCancelar: () -> Unit,
    onEnviar: () -> Unit,
    /** Voz distorsionada (docs/diseno-panico-y-voz.md §7.3): el chip junto al contador. */
    distorsionada: Boolean = false,
    /**
     * El tope (ms) de esta nota si es el de su chat (un grupo,
     * docs/diseno-llamadas-grupo-y-directos.md §8.1): al llegar se envía sola
     * y se enseña junto al contador. 0 = el de la grabadora.
     */
    topeMs: Int = 0,
) {
    var segundos by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(true) }
    val enviarActual by rememberUpdatedState(onEnviar)
    LaunchedEffect(grabadora) {
        val limite = if (topeMs > 0) topeMs else GrabadoraVoz.MAX_SEGUNDOS * 1000
        var vuelta = 0
        while (true) {
            segundos = grabadora.segundos
            // El punto parpadea cada medio segundo; el tope se mira cada 100 ms,
            // para que una nota de 8 s no se pase medio segundo de su cuanto.
            if (vuelta++ % 5 == 0) visible = !visible
            // El tope de siempre lo corta la propia grabadora; aquí se remata la UI.
            if (grabadora.milisegundos >= limite) {
                enviarActual()
                break
            }
            delay(100)
        }
    }

    // 2.22.1 (§4.125): con la letra del sistema grande y la voz distorsionada,
    // el chip y el contador se comian la fila y «Grabando…» y «Enviar» salian
    // letra a letra en vertical (captura del usuario). Ahora el chip va ENCIMA
    // de la fila, como en la barra de mantener pulsado; el contador, la X y
    // «Enviar» no se parten nunca, y lo unico que cede es «Grabando…», que se
    // recorta con puntos suspensivos antes que romper una palabra.
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        if (distorsionada) {
            ChipVozDistorsionada()
            Spacer(Modifier.height(4.dp))
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .background(
                        if (visible) MaterialTheme.colorScheme.error else Color.Transparent,
                        CircleShape,
                    ),
            )
            Text(
                contadorNota(segundos * 1000, topeMs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                stringResource(R.string.voice_recording),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onCancelar) { IconoUi(R.drawable.ic_cerrar, stringResource(R.string.cd_close)) }
            Button(
                onClick = onEnviar,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) { Text(stringResource(R.string.chat_send), maxLines = 1, softWrap = false) }
        }
    }
}

// ---------------- Video (fase 3) ----------------

private sealed interface EstadoVideo {
    data object Cargando : EstadoVideo
    data class Lista(val fotograma: Bitmap, val duracionMs: Int) : EstadoVideo
    data object Fallida : EstadoVideo
}

/**
 * El videomensaje dentro de la burbuja: primer fotograma con un ▶ encima y la
 * duración. Como con las imágenes, todo sale de descifrar a memoria —
 * [MediaMetadataRetriever] acepta un [MediaDataSource] igual que MediaPlayer.
 */
@Composable
fun BurbujaVideo(
    attachment: AttachmentUi,
    cache: CacheMiniaturas,
    cargar: suspend (String) -> ByteArray?,
    onVer: () -> Unit,
    generico: @Composable () -> Unit,
    /** Celda de la galería: cuadrada, recortada, sin el aspecto propio del vídeo. */
    compacta: Boolean = false,
) {
    val estado by produceState<EstadoVideo>(EstadoVideo.Cargando, attachment.id) {
        val enCache = cache.get(attachment.id)
        val duracion = cache.duracionMs(attachment.id)
        if (enCache != null && duracion != null) {
            value = EstadoVideo.Lista(enCache, duracion)
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            val bytes = cargar(attachment.id) ?: return@withContext EstadoVideo.Fallida
            try {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(FuenteMemoria(bytes))
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toIntOrNull() ?: 0
                val crudo = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                retriever.release()
                if (crudo == null) return@withContext EstadoVideo.Fallida
                val lado = maxOf(crudo.width, crudo.height)
                val fotograma = if (lado > Fotos.LADO_MINIATURA) {
                    val factor = Fotos.LADO_MINIATURA.toFloat() / lado
                    Bitmap.createScaledBitmap(
                        crudo,
                        (crudo.width * factor).toInt().coerceAtLeast(1),
                        (crudo.height * factor).toInt().coerceAtLeast(1),
                        true,
                    )
                } else {
                    crudo
                }
                cache.put(attachment.id, fotograma)
                cache.ponDuracionMs(attachment.id, durMs)
                EstadoVideo.Lista(fotograma, durMs)
            } catch (e: Exception) {
                EstadoVideo.Fallida
            }
        }
    }

    when (val actual = estado) {
        is EstadoVideo.Cargando -> Box(
            (if (compacta) Modifier.fillMaxWidth().height(110.dp) else Modifier.size(width = 240.dp, height = 180.dp))
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }

        is EstadoVideo.Lista -> {
            val proporcion = actual.fotograma.width.toFloat() / actual.fotograma.height.toFloat()
            Box(
                (
                    if (compacta) {
                        Modifier.fillMaxWidth().height(110.dp)
                    } else {
                        Modifier.widthIn(max = 240.dp).height((240 / proporcion).coerceIn(80f, 320f).dp)
                    }
                    )
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onVer() },
            ) {
                Image(
                    bitmap = actual.fotograma.asImageBitmap(),
                    contentDescription = attachment.name,
                    contentScale = if (compacta) ContentScale.Crop else ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(44.dp)
                        .background(Color.Black.copy(alpha = 0.55f), androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoUi(R.drawable.ic_reproducir, stringResource(R.string.cd_play), tam = 30.dp, tinte = Color.White)
                }
                Text(
                    tiempo(actual.duracionMs),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }

        is EstadoVideo.Fallida -> generico()
    }
}

/**
 * El videomensaje a pantalla completa: MediaPlayer sobre los bytes
 * descifrados ([FuenteMemoria]) pintando en un TextureView. Tocar el vídeo
 * pausa y reanuda. Como en [VisorImagen], «Abrir en otra app» es la única
 * salida que escribe claro, y es una elección.
 *
 * Desde la 1.16.0 es un envoltorio de [VisorVideos] con un solo video.
 */
@Composable
fun VisorVideo(
    attachment: AttachmentUi,
    cargar: suspend (String) -> ByteArray?,
    onAbrirFuera: () -> Unit,
    onGuardar: () -> Unit,
    onCerrar: () -> Unit,
    /** Responder con un videomensaje (solo para los recibidos); null = sin botón. */
    onResponderVideo: (() -> Unit)? = null,
) {
    VisorVideos(
        videos = listOf(attachment),
        inicial = 0,
        propios = if (onResponderVideo == null) setOf(attachment.id) else emptySet(),
        cargar = cargar,
        onAbrirFuera = { onAbrirFuera() },
        onGuardar = { onGuardar() },
        onCerrar = onCerrar,
        onResponderVideo = { onResponderVideo?.invoke() },
    )
}

/**
 * Los videomensajes de la conversacion, en orden, y se pasa de uno a otro
 * con el dedo (1.16.0), como [VisorImagenes] con las fotos. Solo suena la
 * pagina que se ve: al pasar, la anterior se pausa y la nueva arranca.
 * «Responder con video» solo sobre uno recibido (diseno-videollamadas.md
 * §7.5): [propios] dice cuales son los enviados.
 */
@Composable
fun VisorVideos(
    videos: List<AttachmentUi>,
    inicial: Int,
    propios: Set<String>,
    cargar: suspend (String) -> ByteArray?,
    onAbrirFuera: (AttachmentUi) -> Unit,
    onGuardar: (AttachmentUi) -> Unit,
    onCerrar: () -> Unit,
    onResponderVideo: () -> Unit,
) {
    Dialog(onDismissRequest = onCerrar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val paginador = androidx.compose.foundation.pager.rememberPagerState(
                initialPage = inicial.coerceIn(0, (videos.size - 1).coerceAtLeast(0)),
            ) { videos.size }
            androidx.compose.foundation.pager.HorizontalPager(
                state = paginador,
                modifier = Modifier.fillMaxSize(),
                // Sin paginas de mas: un MediaPlayer por video visible y ya.
                beyondViewportPageCount = 0,
            ) { pagina ->
                PaginaVideo(videos[pagina], activa = pagina == paginador.currentPage, cargar = cargar)
            }
            val actual = videos[paginador.currentPage]
            IconButton(onClick = onCerrar, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                IconoUi(R.drawable.ic_cerrar, stringResource(R.string.cd_close), tinte = Color.White)
            }
            if (videos.size > 1) {
                Text(
                    "${paginador.currentPage + 1} / ${videos.size}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
                )
            }
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = { onGuardar(actual) }) {
                    Text(stringResource(R.string.msg_save), color = Color.White)
                }
                TextButton(onClick = { onAbrirFuera(actual) }) {
                    Text(stringResource(R.string.image_open_external), color = Color.White)
                }
                if (actual.id !in propios) {
                    TextButton(onClick = onResponderVideo) {
                        Text(stringResource(R.string.video_responder), color = Color.White)
                    }
                }
            }
        }
    }
}

/**
 * Una pagina del visor de videos: el reproductor de uno, que solo arranca y
 * suena mientras [activa]. Al dejar de serlo se pausa; al volver, sigue.
 */
@Composable
private fun PaginaVideo(attachment: AttachmentUi, activa: Boolean, cargar: suspend (String) -> ByteArray?) {
    val bytes by produceState<ByteArray?>(null, attachment.id) { value = cargar(attachment.id) }
    var player by remember(attachment.id) { mutableStateOf<MediaPlayer?>(null) }
    var surface by remember(attachment.id) { mutableStateOf<Surface?>(null) }
    var sonando by remember(attachment.id) { mutableStateOf(false) }
    var duracionMs by remember(attachment.id) { mutableIntStateOf(0) }
    var posicionMs by remember(attachment.id) { mutableIntStateOf(0) }
    var proporcion by remember(attachment.id) { mutableFloatStateOf(16f / 9f) }
    var fallo by remember(attachment.id) { mutableStateOf(false) }

    // Dos efectos y no uno, a proposito. El primero crea y prepara UN
    // reproductor cuando llegan los bytes; el segundo le engancha la
    // superficie cuando existe. Con un solo efecto con clave
    // (bytes, superficie), un cambio de superficie a mitad de prepare()
    // relanzaba el bloque y creaba un segundo MediaPlayer que intentaba
    // conectar una Surface ya conectada: setVideoSurfaceTexture -22 y
    // "no se puede reproducir" sin motivo real.
    var arrancado by remember(attachment.id) { mutableStateOf(false) }
    LaunchedEffect(bytes) {
        val datos = bytes ?: return@LaunchedEffect
        if (player != null) return@LaunchedEffect
        val p = MediaPlayer()
        try {
            p.setDataSource(FuenteMemoria(datos))
            p.setOnVideoSizeChangedListener { _, w, h ->
                if (w > 0 && h > 0) proporcion = w.toFloat() / h
            }
            p.setOnCompletionListener {
                sonando = false
                posicionMs = duracionMs
            }
            withContext(Dispatchers.IO) { p.prepare() }
            duracionMs = p.duration.coerceAtLeast(0)
            player = p
        } catch (e: Exception) {
            // Tambien la cancelacion (cerrar el dialogo a media carga):
            // el reproductor a medio configurar no debe quedar vivo.
            runCatching { p.release() }
            if (e is kotlinx.coroutines.CancellationException) throw e
            fallo = true
        }
    }
    LaunchedEffect(player, surface, activa) {
        val p = player ?: return@LaunchedEffect
        val destino = surface ?: return@LaunchedEffect
        p.setSurface(destino)
        if (activa && !arrancado) {
            arrancado = true
            p.start()
            sonando = true
        } else if (!activa && sonando) {
            // Se paso a otra pagina: este se calla hasta que vuelvan.
            p.pause()
            sonando = false
        }
    }
    LaunchedEffect(sonando) {
        while (sonando) {
            posicionMs = try {
                player?.currentPosition ?: 0
            } catch (e: Exception) {
                0
            }
            delay(200)
        }
    }
    DisposableEffect(attachment.id) {
        onDispose {
            runCatching { player?.release() }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            surface = Surface(st)
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            surface = null
                            return true
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .aspectRatio(proporcion)
                .clickable {
                    val p = player ?: return@clickable
                    if (sonando) p.pause() else p.start()
                    sonando = !sonando
                },
        )
        if (player == null && !fallo) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        if (fallo) {
            Text(
                stringResource(R.string.video_playback_failed),
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        if (duracionMs > 0) {
            // Encima de la fila de botones del visor, que es comun a las paginas.
            Column(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp).fillMaxWidth(0.85f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LinearProgressIndicator(
                    progress = { (posicionMs.toFloat() / duracionMs).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${tiempo(posicionMs)} / ${tiempo(duracionMs)}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

/**
 * La foto de un solo uso (1.16.0, docs/diseno-foto-un-solo-uso.md §4): la
 * imagen sola, sin guardar ni abrir fuera, con capturas bloqueadas en esta
 * ventana pase lo que pase en Ajustes, y «Al cerrar se borra» abajo. Cerrar
 * es borrar: lo hace quien la abre, en [onCerrar], y por eso no hay «volver
 * a ver».
 */
@Composable
fun VisorUnaVez(attachment: AttachmentUi, cargar: suspend (String) -> ByteArray?, onCerrar: () -> Unit) {
    // La ventana del dialogo es otra distinta de la de la actividad: el
    // FLAG_SECURE de Ajustes no la cubre, y aqui va siempre. Con
    // `securePolicy`: buscar la ventana con `(LocalView.parent as?
    // DialogWindowProvider)` NO ponia la bandera (la captura salia entera;
    // `VentanaSeguraTest`, 01-11-2026).
    Dialog(
        onDismissRequest = onCerrar,
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            PaginaImagen(attachment, cargar)
            IconButton(onClick = onCerrar, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                IconoUi(R.drawable.ic_cerrar, stringResource(R.string.cd_close), tinte = Color.White)
            }
            Text(
                stringResource(R.string.una_vez_al_cerrar),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
            )
        }
    }
}

/**
 * La burbuja de una foto de un solo uso: icono y texto, nunca miniatura. La
 * entrante se toca para abrirla (una vez); la propia no se abre nunca,
 * porque no hay fichero; la ya vista lo dice.
 */
@Composable
fun BurbujaUnaVez(attachment: AttachmentUi, propia: Boolean, onVer: () -> Unit) {
    val abrible = !propia && !attachment.vista
    val texto = when {
        propia -> stringResource(R.string.una_vez_propia)
        attachment.vista -> stringResource(R.string.una_vez_vista)
        else -> stringResource(R.string.una_vez_toca)
    }
    val tinte = if (abrible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (abrible) Modifier.clickable { onVer() } else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconoDecorativo(R.drawable.ic_una_vez, tam = 22.dp, tinte = tinte)
        Spacer(Modifier.width(10.dp))
        Text(
            texto,
            style = MaterialTheme.typography.bodyMedium,
            color = if (abrible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
