package es.secureaudit.privchat.ui

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import es.secureaudit.privchat.Attachments
import es.secureaudit.privchat.Fotos
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.ClipUi
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.HistoriasAutorUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Historias del perfil (2.9.0, docs/diseno-reels.md §11): la fila de
 * circulos encima de la lista, el visor a pantalla completa, «Mis
 * historias», el dialogo de publicar con el coste delante y la audiencia.
 *
 * Todo lo que hay aqui es local: quien ha visto que no viaja, y el visor no
 * manda nada por abrirse. Lo unico que sale del telefono es lo que el
 * usuario decide mandar (responder, reaccionar) y lo que publica.
 */

private val EMOJIS_HISTORIA = listOf("👍", "❤️", "😂", "😮", "😢", "🔥")

/**
 * La fila de circulos: el mio primero (con «+»), luego los contactos con
 * historias vivas, los que tienen algo sin ver por delante. El anillo de
 * color es «hay algo nuevo»; gris, ya visto. El color del avatar sigue
 * saliendo del peer_id, como en toda la app.
 */
@Composable
fun FilaHistorias(
    historias: List<HistoriasAutorUi>,
    misHistorias: List<ClipUi>,
    miPeerId: String,
    miNombre: String,
    miFoto: ByteArray?,
    onPublicar: () -> Unit,
    onVerMias: () -> Unit,
    onVer: (Int) -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "historias-mias") {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(64.dp).clickable { if (misHistorias.isEmpty()) onPublicar() else onVerMias() },
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    AnilloHistoria(activo = misHistorias.isNotEmpty(), gris = false) {
                        PeerAvatar(miPeerId, miNombre, size = 52.dp, foto = miFoto)
                    }
                    Box(
                        Modifier
                            .size(20.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                            .border(2.dp, MaterialTheme.colorScheme.background, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text(
                    stringResource(R.string.historias_mias_corto),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        items(historias.size, key = { "historias-" + historias[it].peerId }) { i ->
            val h = historias[i]
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(64.dp).clickable { onVer(i) },
            ) {
                AnilloHistoria(activo = true, gris = !h.sinVer) {
                    PeerAvatar(h.peerId, h.nombre, size = 52.dp, foto = h.foto)
                }
                Text(
                    h.nombre,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = if (h.sinVer) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun AnilloHistoria(activo: Boolean, gris: Boolean, contenido: @Composable () -> Unit) {
    val color = when {
        !activo -> Color.Transparent
        gris -> MaterialTheme.colorScheme.outlineVariant
        else -> MaterialTheme.colorScheme.primary
    }
    Box(
        Modifier
            .size(60.dp)
            .border(2.dp, color, CircleShape)
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) { contenido() }
}

/**
 * El visor: pantalla completa y negra, un autor por pagina (se pasa con el
 * dedo), sus clips seguidos con la barra de segmentos arriba. Toque a la
 * derecha, siguiente clip; a la izquierda, el anterior; mantener, pausa. Al
 * acabar el ultimo clip de un autor se pasa al siguiente, y tras el ultimo
 * se cierra. Con FLAG_SECURE pase lo que pase en Ajustes: aqui no se guarda
 * ni se reenvia, y lo que no se puede impedir (otra camara) se dice en
 * Ajustes, no aqui.
 */
@Composable
fun VisorHistorias(
    historias: List<HistoriasAutorUi>,
    inicial: Int,
    cargar: suspend (String) -> ByteArray?,
    onVisto: (String) -> Unit,
    onResponder: (HistoriasAutorUi, ClipUi) -> Unit,
    onReaccionar: (HistoriasAutorUi, ClipUi, String) -> Unit,
    onOcultar: (HistoriasAutorUi) -> Unit,
    onCerrar: () -> Unit,
    /** La traducción (docs/diseno-traduccion-chats.md §7); null = no se ofrece. */
    traduccion: es.secureaudit.p2pmsg.traduccion.ServicioTraduccion? = null,
) {
    if (historias.isEmpty()) {
        LaunchedEffect(Unit) { onCerrar() }
        return
    }
    // El pie de una historia se traduce al pulsar y no se guarda: caduca con ella.
    // Sin «Traducir siempre» (no es una conversación). Los nombres de los autores no se traducen.
    val estadoTraduccion = rememberEstadoTraduccion(traduccion, null, remember(historias) { historias.map { it.nombre } })
    AnfitrionTraduccion(estadoTraduccion)
    // Siempre sin capturas, pase lo que pase en Ajustes, con `securePolicy`:
    // buscar la ventana con `(LocalView.parent as? DialogWindowProvider)` NO
    // ponia la bandera (`VentanaSeguraTest`, 01-11-2026).
    Dialog(
        onDismissRequest = onCerrar,
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        val paginador = rememberPagerState(initialPage = inicial.coerceIn(0, historias.size - 1)) { historias.size }
        val scope = rememberCoroutineScope()
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = paginador, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 0) { pagina ->
                val autor = historias[pagina]
                PaginaAutor(
                    estadoTraduccion = estadoTraduccion,
                    autor = autor,
                    activa = pagina == paginador.currentPage,
                    cargar = cargar,
                    onVisto = onVisto,
                    onResponder = { onResponder(autor, it) },
                    onReaccionar = { clip, emoji -> onReaccionar(autor, clip, emoji) },
                    onOcultar = { onOcultar(autor) },
                    onFinDelAutor = {
                        if (pagina + 1 < historias.size) {
                            scope.launch { paginador.animateScrollToPage(pagina + 1) }
                        } else {
                            onCerrar()
                        }
                    },
                    onAntesDelAutor = {
                        if (pagina > 0) scope.launch { paginador.animateScrollToPage(pagina - 1) }
                    },
                )
            }
            IconButton(onClick = onCerrar, modifier = Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 4.dp)) {
                IconoUi(R.drawable.ic_cerrar, stringResource(R.string.cd_close), tinte = Color.White)
            }
        }
    }
}

@Composable
private fun PaginaAutor(
    autor: HistoriasAutorUi,
    activa: Boolean,
    cargar: suspend (String) -> ByteArray?,
    onVisto: (String) -> Unit,
    onResponder: (ClipUi) -> Unit,
    onReaccionar: (ClipUi, String) -> Unit,
    onOcultar: () -> Unit,
    onFinDelAutor: () -> Unit,
    onAntesDelAutor: () -> Unit,
    estadoTraduccion: EstadoTraduccion? = null,
) {
    val clips = autor.clips
    if (clips.isEmpty()) {
        LaunchedEffect(Unit) { onFinDelAutor() }
        return
    }
    // Se empieza por el primero sin ver; si estan todos vistos, por el primero.
    var indice by remember(autor.peerId) { mutableIntStateOf(clips.indexOfFirst { !it.visto }.coerceAtLeast(0)) }
    val clip = clips[indice.coerceIn(0, clips.size - 1)]
    var pausado by remember { mutableStateOf(false) }
    var progreso by remember(clip.id) { mutableFloatStateOf(0f) }
    var menu by remember { mutableStateOf(false) }
    // Denunciar la historia: el video se para mientras se lee el dialogo.
    var denunciando by remember { mutableStateOf(false) }
    if (denunciando) {
        DialogoDenunciar(
            QueSeDenuncia.HISTORIA,
            onCerrar = { denunciando = false; pausado = false },
            cortar = stringResource(R.string.historias_ocultar),
            onCortar = onOcultar,
        )
    }
    // Los bytes del clip, a null en cuanto cambia el clip (fallo 82): con
    // produceState el valor viejo se quedaba hasta que llegaba el nuevo, el
    // reproductor de abajo no salia nunca de la composicion y se creaba un
    // reproductor con los bytes del clip anterior.
    var bytes by remember(clip.id) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(clip.id) { bytes = cargar(clip.id) }

    LaunchedEffect(clip.id, activa) {
        if (activa && !clip.visto && !clip.propio) onVisto(clip.id)
    }

    fun siguiente() {
        if (indice + 1 < clips.size) indice++ else onFinDelAutor()
    }

    fun anterior() {
        if (indice > 0) indice-- else onAntesDelAutor()
    }

    Box(Modifier.fillMaxSize()) {
        val datos = bytes
        if (datos == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        } else {
            // Un reproductor NUEVO por clip, con su TextureView nueva (fallo
            // 82): sin esto la TextureView era la misma, su superficie ya
            // estaba disponible y el aviso que se la da al reproductor no
            // volvia a llegar: el segundo clip se preparaba y no arrancaba
            // jamas, ni solo ni al tocar.
            key(clip.id) {
                ReproductorClip(
                    bytes = datos,
                    reproducir = activa && !pausado,
                    onProgreso = { progreso = it },
                    onFin = { siguiente() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        // Zonas de toque: izquierda atras, derecha adelante; mantener, pausa.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(clip.id) {
                    detectTapGestures(
                        onTap = { pos -> if (pos.x < size.width / 3f) anterior() else siguiente() },
                        onPress = {
                            pausado = true
                            tryAwaitRelease()
                            pausado = false
                        },
                    )
                },
        )
        // Segmentos y cabecera.
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 8.dp, end = 48.dp, top = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                clips.forEachIndexed { i, _ ->
                    LinearProgressIndicator(
                        progress = {
                            when {
                                i < indice -> 1f
                                i == indice -> progreso
                                else -> 0f
                            }
                        },
                        modifier = Modifier.weight(1f).height(3.dp),
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.35f),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PeerAvatar(autor.peerId, autor.nombre, size = 36.dp, foto = autor.foto)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(autor.nombre, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(clip.hora, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
                }
                if (!clip.propio) {
                    Box {
                        IconButton(onClick = { menu = true }) {
                            IconoUi(R.drawable.ic_mas, stringResource(R.string.chat_more), tinte = Color.White)
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.historias_ocultar)) },
                                onClick = { menu = false; onOcultar() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.denunciar)) },
                                onClick = { menu = false; pausado = true; denunciando = true },
                            )
                        }
                    }
                }
            }
        }
        // Pie y acciones.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 20.dp)) {
            if (clip.pie.isNotBlank()) {
                val traduccionPie = estadoTraduccion.takeIf { !clip.propio }
                if (traduccionPie?.hechas?.containsKey(clip.id to es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.TIPO_PIE) == true) {
                    // Traducido: en su tarjeta, con el original, la etiqueta y «Ver original» (§8.1).
                    SuperficieTraduccion { ConTraduccion(traduccionPie, clip.id, es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.TIPO_PIE, clip.pie) { Text(clip.pie, style = MaterialTheme.typography.bodyMedium) } }
                } else {
                Text(
                    clip.pie,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                )
                }
                ChipTraduccion(
                    traduccionPie, clip.id, es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.TIPO_PIE, clip.pie, remitente = clip.autorPeerId,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
                    guardar = false,
                )
                Spacer(Modifier.height(10.dp))
            }
            if (clip.propio) {
                // Lo mio: lo que me ha llegado, nunca un «visto».
                val entrega = clip.entrega
                Text(
                    buildString {
                        if (entrega != null) append(stringResource(R.string.historias_entrega, entrega.first, entrega.second))
                        if (clip.reacciones.isNotEmpty()) {
                            if (isNotEmpty()) append(" · ")
                            append(clip.reacciones.joinToString(" ") { it.emoji })
                        }
                        if (clip.respuestas > 0) {
                            if (isNotEmpty()) append(" · ")
                            append(stringResource(R.string.historias_respuestas, clip.respuestas))
                        }
                    },
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelMedium,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    // Los emojis se reparten el ancho que sobra; «Responder» no se parte.
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) {
                        for (emoji in EMOJIS_HISTORIA) {
                            Text(
                                emoji,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.clickable { onReaccionar(clip, emoji) }.padding(6.dp),
                            )
                        }
                    }
                    TextButton(onClick = { onResponder(clip) }) {
                        Text(stringResource(R.string.historias_responder), color = Color.White, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

/**
 * El reproductor de un clip: como PaginaVideo del visor de videomensajes
 * (un MediaPlayer por clip, dos efectos, la superficie aparte), pero con
 * arranque solo, avance para la barra de segmentos y aviso de fin para
 * encadenar el siguiente.
 */
@Composable
private fun ReproductorClip(
    bytes: ByteArray,
    reproducir: Boolean,
    onProgreso: (Float) -> Unit,
    onFin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var player by remember(bytes) { mutableStateOf<MediaPlayer?>(null) }
    // La superficie es de la TextureView, que vive lo que este composable,
    // no lo que los bytes: si se reiniciara con ellos, el aviso de
    // «superficie disponible» ya habria pasado y el reproductor nuevo no
    // tendria donde pintar (fallo 82).
    var surface by remember { mutableStateOf<Surface?>(null) }
    var proporcion by remember(bytes) { mutableFloatStateOf(9f / 16f) }
    var fallo by remember(bytes) { mutableStateOf(false) }
    var terminado by remember(bytes) { mutableStateOf(false) }

    LaunchedEffect(bytes) {
        val p = MediaPlayer()
        try {
            p.setDataSource(FuenteMemoria(bytes))
            p.setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0) proporcion = w.toFloat() / h }
            p.setOnCompletionListener { terminado = true }
            withContext(Dispatchers.IO) { p.prepare() }
            player = p
        } catch (e: Exception) {
            runCatching { p.release() }
            if (e is kotlinx.coroutines.CancellationException) throw e
            fallo = true
        }
    }
    LaunchedEffect(player, surface, reproducir) {
        val p = player ?: return@LaunchedEffect
        val destino = surface ?: return@LaunchedEffect
        p.setSurface(destino)
        if (reproducir && !p.isPlaying) p.start() else if (!reproducir && p.isPlaying) p.pause()
    }
    LaunchedEffect(player) {
        val p = player ?: return@LaunchedEffect
        while (true) {
            val dur = runCatching { p.duration }.getOrDefault(0)
            if (dur > 0) onProgreso((runCatching { p.currentPosition }.getOrDefault(0).toFloat() / dur).coerceIn(0f, 1f))
            delay(100)
        }
    }
    LaunchedEffect(terminado) {
        if (terminado) {
            onProgreso(1f)
            onFin()
        }
    }
    // Un clip que no se puede reproducir no bloquea la cadena: se pasa solo.
    LaunchedEffect(fallo) {
        if (fallo) {
            delay(1500)
            onFin()
        }
    }
    DisposableEffect(bytes) {
        onDispose { runCatching { player?.release() } }
    }
    Box(modifier) {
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
            modifier = Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(proporcion),
        )
        if (fallo) {
            Text(stringResource(R.string.video_playback_failed), color = Color.White, modifier = Modifier.align(Alignment.Center))
        }
    }
}

/** El primer fotograma de un clip, para la vista previa y la lista de «Mis historias». */
private suspend fun fotogramaDe(bytes: ByteArray): Bitmap? = withContext(Dispatchers.Default) {
    runCatching {
        val r = MediaMetadataRetriever()
        r.setDataSource(FuenteMemoria(bytes))
        val crudo = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        r.release()
        crudo?.let { c ->
            val lado = maxOf(c.width, c.height)
            if (lado > Fotos.LADO_MINIATURA) {
                val f = Fotos.LADO_MINIATURA.toFloat() / lado
                Bitmap.createScaledBitmap(c, (c.width * f).toInt().coerceAtLeast(1), (c.height * f).toInt().coerceAtLeast(1), true)
            } else {
                c
            }
        }
    }.getOrNull()
}

/**
 * Antes de publicar: la vista previa, el pie, y el coste en cifras
 * (docs/diseno-reels.md §3.4): a cuantos contactos va y cuantos MB son. Si
 * no hay nadie que pueda recibirla, se dice por que.
 */
@Composable
fun DialogoPublicarHistoria(
    bytes: ByteArray,
    coste: Pair<Int, Long>,
    hayCadena: Boolean,
    onPublicar: (pie: String) -> Unit,
    onCancelar: () -> Unit,
) {
    var pie by remember { mutableStateOf("") }
    val fotograma by produceState<Bitmap?>(null, bytes) { value = fotogramaDe(bytes) }
    AlertDialog(
        onDismissRequest = onCancelar,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(if (hayCadena) R.string.historias_anadir else R.string.historias_publicar)) },
        text = {
            Column {
                fotograma?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)),
                    )
                    Spacer(Modifier.height(10.dp))
                }
                OutlinedTextField(
                    value = pie,
                    onValueChange = { if (it.length <= 200) pie = it },
                    label = { Text(stringResource(R.string.historias_pie)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (coste.first == 0) {
                        stringResource(R.string.historias_coste_nadie)
                    } else {
                        stringResource(R.string.historias_coste, coste.first, Attachments.tamanoLegible(coste.second))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(onClick = { onPublicar(pie) }) {
                Text(stringResource(if (hayCadena) R.string.historias_anadir else R.string.historias_publicar))
            }
        },
        dismissButton = { TextButton(onClick = onCancelar) { Text(stringResource(R.string.cancel)) } },
    )
}

/** «Quién puede verlas»: todos los que saben recibirlas menos los que se desmarquen. Local. */
@Composable
fun DialogoAudienciaHistorias(
    contactos: List<ContactUi>,
    onExcluir: (peerId: String, excluido: Boolean) -> Unit,
    onCerrar: () -> Unit,
) {
    val capaces = contactos.filter { it.soportaReels && !it.caducado && !it.esPropio }
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.historias_audiencia_titulo)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.historias_audiencia_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                if (capaces.isEmpty()) {
                    Text(stringResource(R.string.historias_audiencia_nadie), style = MaterialTheme.typography.bodyMedium)
                } else {
                    // O117 (§19.9): la píldora con el filtro sin tildes de la búsqueda.
                    var filtro by remember { mutableStateOf("") }
                    val visibles = capaces.filtrarPorNombre(filtro) { it.name }
                    PildoraFiltro(filtro, { filtro = it })
                    if (visibles.isEmpty()) SinCoincidencias()
                    LazyColumn(Modifier.height(320.dp)) {
                        items(visibles, key = { it.peerId }) { c ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onExcluir(c.peerId, !c.reelsExcluido) }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = !c.reelsExcluido, onCheckedChange = { onExcluir(c.peerId, !it) })
                                PeerAvatar(c.peerId, c.name, size = 32.dp, foto = c.foto)
                                Spacer(Modifier.width(8.dp))
                                Text(c.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onCerrar) { Text(stringResource(R.string.close)) } },
    )
}

/**
 * Mis historias: los clips vivos con su hora, cuando caducan, a cuantos han
 * llegado y lo que han contestado; «Quitar» (peticion) y «Guardar fuera».
 * Y el sitio donde se explica, una vez y en dos frases, lo que esta funcion
 * no hace (§7 del diseño).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MisHistoriasScreen(
    clips: List<ClipUi>,
    cargar: suspend (String) -> ByteArray?,
    onPublicar: () -> Unit,
    onVer: (Int) -> Unit,
    onQuitar: (ClipUi) -> Unit,
    onGuardarFuera: (ClipUi) -> Unit,
    onBack: () -> Unit,
) {
    var quitando by remember { mutableStateOf<ClipUi?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.historias_mias)) },
                navigationIcon = { BotonAtras(onBack) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(16.dp)) {
            Text(
                stringResource(R.string.historias_pie_mias),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.historias_nadie_sabe),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onPublicar, enabled = clips.size < es.secureaudit.p2pmsg.protocol.Reels.MAX_CLIPS) {
                Text(stringResource(if (clips.isEmpty()) R.string.historias_publicar else R.string.historias_anadir))
            }
            if (clips.size >= es.secureaudit.p2pmsg.protocol.Reels.MAX_CLIPS) {
                Text(
                    stringResource(R.string.historias_demasiados, es.secureaudit.p2pmsg.protocol.Reels.MAX_CLIPS),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            if (clips.isEmpty()) {
                Text(
                    stringResource(R.string.historias_vacio_mias),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(clips.size, key = { clips[it].id }) { i ->
                        val clip = clips[i]
                        FilaMiClip(clip, cargar, onVer = { onVer(i) }, onQuitar = { quitando = clip }, onGuardarFuera = { onGuardarFuera(clip) })
                    }
                }
            }
        }
    }
    quitando?.let { clip ->
        AlertDialog(
            onDismissRequest = { quitando = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.historias_quitar)) },
            text = { Text(stringResource(R.string.historias_quitar_confirmar)) },
            confirmButton = {
                TextButton(onClick = { quitando = null; onQuitar(clip) }) { Text(stringResource(R.string.historias_quitar)) }
            },
            dismissButton = { TextButton(onClick = { quitando = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun FilaMiClip(
    clip: ClipUi,
    cargar: suspend (String) -> ByteArray?,
    onVer: () -> Unit,
    onQuitar: () -> Unit,
    onGuardarFuera: () -> Unit,
) {
    val fotograma by produceState<Bitmap?>(null, clip.id) {
        value = cargar(clip.id)?.let { fotogramaDe(it) }
    }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(width = 64.dp, height = 88.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onVer),
                contentAlignment = Alignment.Center,
            ) {
                fotograma?.let {
                    Image(bitmap = it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } ?: IconoUi(R.drawable.ic_video, stringResource(R.string.historias_nombre))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (clip.pie.isNotBlank()) clip.pie else stringResource(R.string.historias_clip_numero, clip.indice + 1),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.historias_caduca, horaDeMs(clip.caducaEn)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                clip.entrega?.let { (ok, total) ->
                    Text(
                        stringResource(R.string.historias_entrega, ok, total),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } ?: Text(
                    stringResource(R.string.historias_tras_texto),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (clip.reacciones.isNotEmpty() || clip.respuestas > 0) {
                    Text(
                        buildString {
                            append(clip.reacciones.joinToString(" ") { "${it.emoji} ${it.nombre}" })
                            if (clip.respuestas > 0) {
                                if (isNotEmpty()) append(" · ")
                                append(stringResource(R.string.historias_respuestas, clip.respuestas))
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onGuardarFuera) { Text(stringResource(R.string.historias_guardar_fuera)) }
            OutlinedButton(onClick = onQuitar) { Text(stringResource(R.string.historias_quitar)) }
        }
    }
}

private fun horaDeMs(ms: Long): String =
    java.text.SimpleDateFormat(es.secureaudit.p2pmsg.comun.FormatoDeHora.patron(), java.util.Locale.getDefault()).format(java.util.Date(ms))

/**
 * Los clips provisionales de mis historias (2.24.1, la construcción del fallo
 * 114): «Publicar» pinta el clip en el acto y el motor lo publica después con
 * el mismo id. Fuera de `ReadyApp`, que no debe crecer: la pantalla fusiona
 * esta lista con `state.misHistorias` donde las pinta.
 */
object HistoriasProvisionales {
    val clips = androidx.compose.runtime.mutableStateListOf<ClipUi>()

    /** Lo que se pinta: lo guardado y, detrás, lo provisional cuya fila aún no está. */
    fun conLasMias(guardadas: List<ClipUi>): List<ClipUi> = es.secureaudit.privchat.chat.fusionarClips(guardadas, clips.toList())

    fun quitar(id: String) {
        clips.removeAll { it.id == id }
    }
}
