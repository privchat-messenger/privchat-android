package es.secureaudit.privchat.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.LlamadaUi
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.llamada.EstadoLlamada
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope

/**
 * Pide el micrófono si hace falta y, concedido, hace [accion] fuera del hilo
 * de la pantalla. Lo usan «Llamar» y «Contestar» (docs/diseno-videollamadas.md §15.5).
 */
@Composable
fun rememberConMicro(accion: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val sinPermiso = stringResource(R.string.voice_needs_permission)
    val lanzar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) CoroutineScope(Dispatchers.IO).launch { runCatching(accion) }
        else Toast.makeText(context, sinPermiso, Toast.LENGTH_LONG).show()
    }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            CoroutineScope(Dispatchers.IO).launch { runCatching(accion) }
        } else {
            lanzar.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

/** Como [rememberConMicro], con la cámara además (videollamada, §15.7). */
@Composable
fun rememberConCamaraYMicro(accion: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val sinPermiso = stringResource(R.string.voice_needs_permission)
    val permisos = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
    val lanzar = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) CoroutineScope(Dispatchers.IO).launch { runCatching(accion) }
        else Toast.makeText(context, sinPermiso, Toast.LENGTH_LONG).show()
    }
    return {
        if (permisos.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) {
            CoroutineScope(Dispatchers.IO).launch { runCatching(accion) }
        } else {
            lanzar.launch(permisos)
        }
    }
}

/**
 * La llamada en curso, a pantalla completa y encima de todo: suena, marcando,
 * conectando o hablando (docs/diseno-videollamadas.md §15.5). No se cierra
 * con «atrás»: una llamada solo se acaba colgando. Con vídeo en curso, la
 * pantalla de [PantallaVideollamada].
 */
@Composable
fun CapaLlamada(services: PrivChatServices) {
    var estado by remember { mutableStateOf(services.llamadas.estado) }
    DisposableEffect(services) {
        services.llamadas.alCambiar = { estado = it }
        onDispose { services.llamadas.alCambiar = null }
    }
    val e = estado
    // El chat de la 1:1 (01-12): la barra de arriba (ConBarraDeSala) la pinta con este estado; sin llamada, se olvida.
    VistaLlamada.estado = e
    LaunchedEffect(e is EstadoLlamada.EnCurso) { if (e !is EstadoLlamada.EnCurso) VistaLlamada.reiniciar() }
    if (e is EstadoLlamada.Libre || e is EstadoLlamada.Terminada) return
    val st by services.engine.state.collectAsState()
    val peer = when (e) {
        is EstadoLlamada.Saliente -> e.peerId
        is EstadoLlamada.Entrante -> e.peerId
        is EstadoLlamada.Conectando -> e.peerId
        is EstadoLlamada.EnCurso -> e.peerId
        else -> ""
    }
    val contacto = st.contacts.firstOrNull { it.peerId == peer }
    val nombre = contacto?.name ?: peer.take(8)
    val g = services.llamadas
    val contestar = rememberConMicro { g.contestar(conVideo = false) }
    val contestarConVideo = rememberConCamaraYMicro { g.contestar(conVideo = true) }
    // «Chat» (01-12): la llamada se recoge en su barra arriba y debajo se abre la conversación con el otro, sin colgar
    // (como «Chat» en la sala). Lo que llega mientras no se ve, en el globo.
    val mensajes = st.messages(peer)
    val ultimo = mensajes.maxOfOrNull { it.createdAt } ?: 0.0
    LaunchedEffect(peer) { if (VistaLlamada.vistoHasta.isNaN()) VistaLlamada.vistoHasta = ultimo }
    if (e is EstadoLlamada.EnCurso && VistaLlamada.minimizada) {
        // Recogida: el chat está delante, así que lo que llega se ve.
        LaunchedEffect(ultimo) { VistaLlamada.vistoHasta = maxOf(ultimo, VistaLlamada.vistoHasta.takeIf { !it.isNaN() } ?: 0.0) }
        return
    }
    val sinLeer = if (VistaLlamada.vistoHasta.isNaN()) 0 else mensajes.count { !it.outgoing && it.createdAt > VistaLlamada.vistoHasta }
    val alChat: () -> Unit = {
        VistaSala.perfilPedido = false
        VistaSala.chatPedido = peer
        VistaLlamada.minimizada = true
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        // Una videollamada se queda en la pantalla de vídeo aunque las dos cámaras
        // estén apagadas: si no, al apagar la propia con la del otro ya apagada
        // (un iPhone del simulador, sin cámara) se pasaba a la de voz, que no tiene
        // botón de cámara, y no había forma de volver a encenderla (08-11).
        if (e is EstadoLlamada.EnCurso && (e.conVideo || e.camara || e.camaraRemota)) {
            PantallaVideollamada(services, e, peer, nombre, contacto?.foto, alChat, sinLeer)
        } else {
            PantallaVoz(services, e, peer, nombre, contacto?.foto, contestar, contestarConVideo, alChat, sinLeer)
        }
    }
}

/** El fondo de la llamada de voz: un degradado oscuro, como el de las apps de llamadas. */
internal val FondoLlamada = Brush.verticalGradient(
    listOf(Color(0xFF2A1F5C), Color(0xFF1B2C78), Color(0xFF0C1236)),
)
internal val RojoColgar = Color(0xFFE53935)

/**
 * La llamada 1:1 recogida para escribir en su chat (01-12-2026; el usuario: «en las llamadas y videollamadas 1:1 no
 * tengo chat y es necesario por si acaso»). Sin mensajes ni cable nuevos: la conversación de siempre, debajo de una
 * barra como la de la sala; al volver, la llamada sigue como estaba.
 */
internal object VistaLlamada {
    var estado by mutableStateOf<EstadoLlamada?>(null)
    var minimizada by mutableStateOf(false)

    /** Hasta dónde se han visto los mensajes del otro (`createdAt`); lo que llega después, en el globo de «Chat». */
    var vistoHasta by mutableStateOf(Double.NaN)

    fun reiniciar() {
        minimizada = false
        vistoHasta = Double.NaN
    }
}

/** La llamada recogida: con quién, el tiempo, el micrófono, colgar y «Volver» (también se vuelve tocándola). */
@Composable
internal fun BarraLlamada(services: PrivChatServices, e: EstadoLlamada.EnCurso) {
    val st by services.engine.state.collectAsState()
    val nombre = st.contacts.firstOrNull { it.peerId == e.peerId }?.name ?: e.peerId.take(8)
    val g = services.llamadas
    val volver = { VistaLlamada.minimizada = false }
    Row(
        Modifier.fillMaxWidth().background(FondoLlamada).clickable(onClick = volver)
            .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars)
            .height(56.dp).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFF6EE7A0)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(nombre, style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(cronometro(e.desdeMs), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.75f), maxLines = 1)
        }
        androidx.compose.material3.IconButton(onClick = { enIo { g.silenciar(!e.silenciado) } }) {
            IconoDecorativo(if (e.silenciado) R.drawable.ic_microfono_tachado else R.drawable.ic_microfono, tam = 20.dp, tinte = Color.White)
        }
        androidx.compose.material3.IconButton(onClick = { enIo { g.colgar() } }) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(RojoColgar), contentAlignment = Alignment.Center) {
                Box(Modifier.rotate(135f)) { IconoDecorativo(R.drawable.ic_telefono, tam = 18.dp, tinte = Color.White) }
            }
        }
        androidx.compose.material3.TextButton(onClick = volver) { Text(stringResource(R.string.sala_volver), color = Color.White, maxLines = 1) }
    }
}
private val VerdeContestar = Color(0xFF2E9E55)

internal fun enIo(accion: () -> Unit) {
    CoroutineScope(Dispatchers.IO).launch { runCatching(accion) }
}

/** «🔒 Cifrado de extremo a extremo», arriba del todo. */
@Composable
internal fun RotuloCifrado() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconoDecorativo(R.drawable.ic_candado, tam = 14.dp, tinte = Color.White.copy(alpha = 0.7f))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.llamada_cifrada), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
    }
}

/**
 * Un botón redondo con su etiqueta debajo. [activo] lo pinta en blanco (un
 * interruptor encendido); [color] lo rellena (rojo para colgar, verde para
 * contestar).
 */
@Composable
internal fun BotonLlamada(
    @androidx.annotation.DrawableRes icono: Int,
    etiqueta: String,
    activo: Boolean = false,
    color: Color? = null,
    tam: androidx.compose.ui.unit.Dp = 62.dp,
    giro: Float = 0f,
    ancho: androidx.compose.ui.unit.Dp = 84.dp,
    /** Un globo rojo con el número (los mensajes sin leer de «Chat», 01-12); 0, sin globo. */
    insignia: Int = 0,
    alPulsar: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(ancho)) {
        Box {
            Box(
                Modifier.size(tam).clip(CircleShape)
                    .background(color ?: if (activo) Color.White else Color.White.copy(alpha = 0.16f))
                    .clickable(onClick = alPulsar)
                    .semantics { contentDescription = etiqueta },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.rotate(giro)) {
                    IconoDecorativo(icono, tam = 28.dp, tinte = if (activo && color == null) Color(0xFF1B1F3B) else Color.White)
                }
            }
            if (insignia > 0) {
                Text(
                    if (insignia > 99) "99+" else insignia.toString(),
                    style = MaterialTheme.typography.labelSmall, color = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).clip(CircleShape).background(RojoColgar).padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        EtiquetaBotonLlamada(etiqueta, ancho)
    }
}

/** Lo más que se achica la letra de una etiqueta de llamada (O332): de 11 a 8,25. */
private const val ETIQUETA_LLAMADA_MINIMO = 0.75f

/**
 * La etiqueta de un botón de llamada en [ancho] (O332, docs/diseno-llamadas-grupo-y-directos.md §19). Antes iba
 * con `maxLines = 2` y sin más: lo que no cabía desaparecía sin aviso («Выключить мой микрофон» salía «Выключить
 * мой» en la sala). Ahora, si una palabra no cabe a lo ancho o la etiqueta entera no cabe en dos líneas, la letra
 * se achica de 5 en 5 % lo justo; y si ni a 3/4 cabe, se queda a 3/4 y usa las líneas que pida. Nunca se parte una
 * palabra ni se pierde texto. A las que caben no les cambia nada. (El escritorio y el iPhone hacen lo mismo:
 * `ajusteEtiquetaLlamada` en escritorio-app.)
 */
@Composable
internal fun EtiquetaBotonLlamada(etiqueta: String, ancho: androidx.compose.ui.unit.Dp) {
    val base = MaterialTheme.typography.labelSmall
    val medidor = androidx.compose.ui.text.rememberTextMeasurer()
    val densidad = androidx.compose.ui.platform.LocalDensity.current
    val (estilo, lineas) = remember(etiqueta, ancho, base, densidad) {
        val anchoPx = with(densidad) { ancho.toPx() }.toInt().coerceAtLeast(1)
        // En chino se puede partir entre dos caracteres cualesquiera: cada uno cuenta como una palabra.
        val palabras = etiqueta.split(' ').filter { it.isNotEmpty() }
            .flatMap { w -> if (w.any { it.code in 0x3000..0x9FFF || it.code in 0xFF00..0xFFEF }) w.map { it.toString() } else listOf(w) }
        fun escalado(f: Float): androidx.compose.ui.text.TextStyle = if (f >= 1f) base else base.copy(
            fontSize = base.fontSize * f,
            letterSpacing = if (base.letterSpacing.isSp) base.letterSpacing * f else base.letterSpacing,
        )
        fun cabe(estilo: androidx.compose.ui.text.TextStyle): Boolean {
            val palabraMasAncha = palabras.maxOfOrNull { medidor.measure(it, estilo, softWrap = false, maxLines = 1).size.width } ?: 0
            if (palabraMasAncha > anchoPx) return false
            return !medidor.measure(etiqueta, estilo, maxLines = 2, constraints = androidx.compose.ui.unit.Constraints(maxWidth = anchoPx)).hasVisualOverflow
        }
        var f = 1f
        var hallado: Pair<androidx.compose.ui.text.TextStyle, Int>? = null
        while (hallado == null && f >= ETIQUETA_LLAMADA_MINIMO - 0.001f) {
            val e = escalado(f)
            if (cabe(e)) hallado = e to 2
            f -= 0.05f
        }
        hallado ?: (escalado(ETIQUETA_LLAMADA_MINIMO) to Int.MAX_VALUE)
    }
    Text(
        etiqueta,
        style = estilo,
        color = Color.White.copy(alpha = 0.85f),
        maxLines = lineas,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

/** La llamada de voz (o la que aún no tiene vídeo): foto, nombre, estado y botones redondos. */
@Composable
private fun PantallaVoz(
    services: PrivChatServices,
    e: EstadoLlamada,
    peer: String,
    nombre: String,
    foto: ByteArray?,
    contestar: () -> Unit,
    contestarConVideo: () -> Unit,
    alChat: (() -> Unit)? = null,
    sinLeer: Int = 0,
) {
    val g = services.llamadas
    Box(Modifier.fillMaxSize().background(FondoLlamada).padding(horizontal = 20.dp, vertical = 28.dp)) {
        Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            RotuloCifrado()
            Spacer(Modifier.height(14.dp))
            Text(nombre, style = MaterialTheme.typography.titleLarge, color = Color.White)
            Spacer(Modifier.height(4.dp))
            val estadoTexto = when (e) {
                is EstadoLlamada.Saliente -> stringResource(if (e.sonando) R.string.llamada_sonando else R.string.llamada_preparando)
                is EstadoLlamada.Entrante -> stringResource(if (e.conVideo) R.string.llamada_video_entrante else R.string.llamada_entrante)
                is EstadoLlamada.Conectando -> stringResource(R.string.llamada_conectando)
                is EstadoLlamada.EnCurso -> cronometro(e.desdeMs)
                else -> ""
            }
            Text(
                estadoTexto,
                style = MaterialTheme.typography.bodyMedium,
                color = if (e is EstadoLlamada.EnCurso) Color(0xFF6EE7A0) else Color.White.copy(alpha = 0.75f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            // Un halo suave alrededor del avatar de siempre (con foto o con inicial).
            Box(Modifier.size(164.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                PeerAvatar(peer, nombre, size = 140.dp, foto = foto)
            }
            if (e is EstadoLlamada.EnCurso) {
                Spacer(Modifier.height(18.dp))
                Text(
                    stringResource(R.string.llamada_calidad, e.bufferMs, (e.ocultadasPorMil + 5) / 10, e.caminos),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.55f),
                )
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            // R1, dicho donde se nota: lo que ve la red durante la llamada.
            Text(
                stringResource(R.string.llamada_se_ve),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.5f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
                when (e) {
                    is EstadoLlamada.Entrante -> {
                        BotonLlamada(R.drawable.ic_telefono, stringResource(R.string.llamada_rechazar), color = RojoColgar, tam = 70.dp, giro = 135f) { enIo { g.rechazar() } }
                        if (e.conVideo) {
                            BotonLlamada(R.drawable.ic_telefono, stringResource(R.string.llamada_solo_voz), color = VerdeContestar, tam = 70.dp, alPulsar = contestar)
                            BotonLlamada(R.drawable.ic_video, stringResource(R.string.llamada_contestar), color = VerdeContestar, tam = 70.dp, alPulsar = contestarConVideo)
                        } else {
                            BotonLlamada(R.drawable.ic_telefono, stringResource(R.string.llamada_contestar), color = VerdeContestar, tam = 70.dp, alPulsar = contestar)
                        }
                    }
                    is EstadoLlamada.EnCurso -> {
                        BotonLlamada(
                            if (e.silenciado) R.drawable.ic_microfono_tachado else R.drawable.ic_microfono,
                            stringResource(R.string.llamada_microfono), activo = e.silenciado,
                        ) { enIo { g.silenciar(!e.silenciado) } }
                        BotonLlamada(R.drawable.ic_altavoz, stringResource(R.string.llamada_altavoz), activo = e.altavoz) {
                            enIo { g.altavoz(!e.altavoz) }
                        }
                        BotonLlamada(R.drawable.ic_microfono_distorsion, stringResource(R.string.llamada_distorsion), activo = e.distorsion) {
                            enIo { g.distorsion(!e.distorsion) }
                        }
                        if (alChat != null) {
                            BotonLlamada(R.drawable.ic_chat_burbuja, stringResource(R.string.sala_chat), insignia = sinLeer, alPulsar = alChat)
                        }
                        BotonLlamada(R.drawable.ic_telefono, stringResource(R.string.llamada_colgar), color = RojoColgar, giro = 135f) { enIo { g.colgar() } }
                    }
                    else -> BotonLlamada(R.drawable.ic_telefono, stringResource(R.string.llamada_colgar), color = RojoColgar, tam = 70.dp, giro = 135f) { enIo { g.colgar() } }
                }
            }
        }
    }
}

/**
 * La videollamada (§15.7): el otro llenando la pantalla (enderezado según el
 * giro de su cámara y recortado como en las apps de llamadas), yo en una
 * esquina con bordes redondeados, cifrado y tiempo arriba, nombre y botones
 * redondos abajo sobre un velo oscuro para que se lean encima de la imagen.
 */
@Composable
private fun PantallaVideollamada(
    services: PrivChatServices,
    e: EstadoLlamada.EnCurso,
    peer: String,
    nombre: String,
    foto: ByteArray?,
    alChat: (() -> Unit)? = null,
    sinLeer: Int = 0,
) {
    val g = services.llamadas
    // Se lee en cada repintado (es barato): guardarlo la primera vez dejaba un nulo para siempre.
    val mv = g.mediosVideoActivos() as? es.secureaudit.privchat.MediosVideoAndroid
    var giro by remember { mutableStateOf(mv?.giroRemoto ?: 0) }
    DisposableEffect(mv) {
        mv?.alGiroRemoto = { giro = it }
        onDispose { mv?.alGiroRemoto = null }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (e.camaraRemota && mv != null) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
                // La imagen llega en 4:3 y de lado según el giro: se le da el
                // tamaño que, ya girada, cubre toda la pantalla.
                val girada = giro % 180 != 0
                val anchoCubrir = if (girada) maxHeight else maxWidth
                val altoCubrir = if (girada) maxWidth else maxHeight
                val ancho = maxOf(anchoCubrir, altoCubrir * 4f / 3f)
                val alto = ancho * 3f / 4f
                AndroidView(
                    modifier = Modifier.requiredSize(ancho, alto).rotate(giro.toFloat()),
                    factory = { ctx ->
                        android.view.TextureView(ctx).apply {
                            surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                                    mv.superficieRemota(android.view.Surface(st))
                                }
                                override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {}
                                override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                                    mv.superficieRemota(null)
                                    return true
                                }
                                override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
                            }
                        }
                    },
                )
            }
        } else {
            // Su cámara apagada: su foto, como en una llamada de voz.
            Column(Modifier.fillMaxSize().background(FondoLlamada), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(144.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                    PeerAvatar(peer, nombre, size = 120.dp, foto = foto)
                }
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.llamada_camara_apagada, nombre), color = Color.White.copy(alpha = 0.8f))
            }
        }
        // Velo de arriba: cifrado y tiempo.
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)))
                .padding(top = 28.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RotuloCifrado()
            Spacer(Modifier.height(4.dp))
            Text(cronometro(e.desdeMs), style = MaterialTheme.typography.bodyMedium, color = Color.White)
        }
        // Yo, en la esquina.
        if (e.camara && mv != null) {
            AndroidView(
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 72.dp, end = 16.dp)
                    .size(width = 104.dp, height = 150.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.5.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(18.dp)),
                factory = { ctx ->
                    androidx.camera.view.PreviewView(ctx).apply {
                        implementationMode = androidx.camera.view.PreviewView.ImplementationMode.COMPATIBLE
                        mv.vistaPrevia = surfaceProvider
                    }
                },
            )
        }
        // Velo de abajo: nombre, calidad y botones.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                .padding(top = 40.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(nombre, style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text(
                stringResource(R.string.llamada_calidad, e.bufferMs, (e.ocultadasPorMil + 5) / 10, e.caminos),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(18.dp))
            // Cinco botones tienen que caber a lo ancho del teléfono más estrecho. 01-12: con la voz distorsionada y «Chat»,
            // en dos filas: arriba lo de la imagen y el sonido; abajo, voz distorsionada, chat y colgar.
            val ancho = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp / 5).coerceAtMost(84.dp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
                BotonLlamada(
                    if (e.silenciado) R.drawable.ic_microfono_tachado else R.drawable.ic_microfono,
                    stringResource(R.string.llamada_microfono), activo = e.silenciado, ancho = ancho,
                ) { enIo { g.silenciar(!e.silenciado) } }
                BotonLlamada(R.drawable.ic_altavoz, stringResource(R.string.llamada_altavoz), activo = e.altavoz, ancho = ancho) {
                    enIo { g.altavoz(!e.altavoz) }
                }
                BotonLlamada(
                    if (e.camara) R.drawable.ic_video else R.drawable.ic_video_tachado,
                    stringResource(R.string.llamada_camara), activo = !e.camara, ancho = ancho,
                ) { enIo { g.camara(!e.camara) } }
                if (e.camara && mv != null) {
                    BotonLlamada(R.drawable.ic_cambiar_camara, stringResource(R.string.llamada_cambiar_camara), ancho = ancho) { mv.cambiarCamara() }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
                BotonLlamada(R.drawable.ic_microfono_distorsion, stringResource(R.string.llamada_distorsion), activo = e.distorsion, ancho = ancho) {
                    enIo { g.distorsion(!e.distorsion) }
                }
                if (alChat != null) {
                    BotonLlamada(R.drawable.ic_chat_burbuja, stringResource(R.string.sala_chat), ancho = ancho, insignia = sinLeer, alPulsar = alChat)
                }
                BotonLlamada(R.drawable.ic_telefono, stringResource(R.string.llamada_colgar), color = RojoColgar, giro = 135f, ancho = ancho) { enIo { g.colgar() } }
            }
        }
    }
}

@Composable
private fun FilaInterruptor(texto: String, valor: Boolean, alCambiar: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(texto, modifier = Modifier.weight(1f))
        Switch(checked = valor, onCheckedChange = alCambiar)
    }
}

@Composable
internal fun cronometro(desdeMs: Long): String {
    var ahora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(desdeMs) {
        while (true) {
            ahora = System.currentTimeMillis()
            delay(500)
        }
    }
    val s = ((ahora - desdeMs) / 1000).coerceAtLeast(0)
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/** Una llamada del historial, dentro de su burbuja. */
@Composable
fun FilaLlamada(l: LlamadaUi) {
    val texto = when (l.resultado) {
        "hecha" -> stringResource(
            when {
                l.conVideo && l.saliente -> R.string.llamada_hist_video_saliente
                l.conVideo -> R.string.llamada_hist_video_entrante
                l.saliente -> R.string.llamada_hist_saliente
                else -> R.string.llamada_hist_entrante
            },
        ) +
            " · ${l.segundos / 60}:${(l.segundos % 60).toString().padStart(2, '0')}"
        "perdida" -> stringResource(R.string.llamada_hist_perdida)
        "rechazada" -> stringResource(R.string.llamada_hist_rechazada)
        "no_disponible" -> stringResource(R.string.llamada_hist_no_disponible)
        "sin_respuesta" -> stringResource(R.string.llamada_hist_sin_respuesta)
        "ocupado" -> stringResource(R.string.llamada_hist_ocupado)
        "cancelada" -> stringResource(R.string.llamada_hist_cancelada)
        else -> stringResource(R.string.llamada_hist_fallida)
    }
    // El mismo icono que el iPhone y el PC.
    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.material3.Icon(
            androidx.compose.ui.res.painterResource(if (l.conVideo) R.drawable.ic_video else R.drawable.ic_telefono), null,
            modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Text(texto, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Lo que sale al pulsar llamar cuando todavía no se puede: activarlas con el
 * aviso de privacidad (R1–R3), esperar al otro o encenderlas en Ajustes.
 */
@Composable
fun DialogoLlamadasChat(
    nombre: String,
    disponibilidad: es.secureaudit.privchat.llamada.DisponibilidadLlamada?,
    onCerrar: () -> Unit,
    onActivar: (Boolean) -> Unit,
    onEncender: () -> Unit,
) {
    val cerrar = @Composable { texto: Int, accion: () -> Unit ->
        androidx.compose.material3.TextButton(onClick = accion) { Text(stringResource(texto)) }
    }
    when (disponibilidad) {
        es.secureaudit.privchat.llamada.DisponibilidadLlamada.SIN_ACTIVAR,
        es.secureaudit.privchat.llamada.DisponibilidadLlamada.INVITA -> AlertDialog(
            onDismissRequest = onCerrar,
            title = { Text(stringResource(R.string.llamadas_chat_activar_titulo, nombre)) },
            text = { Text(stringResource(if (disponibilidad == es.secureaudit.privchat.llamada.DisponibilidadLlamada.INVITA) R.string.llamadas_chat_aviso_invita else R.string.llamadas_chat_aviso, nombre)) },
            confirmButton = { cerrar(R.string.llamadas_chat_activar) { onActivar(true) } },
            dismissButton = { cerrar(R.string.llamadas_chat_cancelar, onCerrar) },
        )
        es.secureaudit.privchat.llamada.DisponibilidadLlamada.ESPERANDO -> AlertDialog(
            onDismissRequest = onCerrar,
            text = { Text(stringResource(R.string.llamadas_chat_esperando, nombre)) },
            confirmButton = { cerrar(R.string.llamadas_chat_entendido, onCerrar) },
            dismissButton = { cerrar(R.string.llamadas_chat_desactivar_corto) { onActivar(false) } },
        )
        es.secureaudit.privchat.llamada.DisponibilidadLlamada.APAGADAS -> AlertDialog(
            onDismissRequest = onCerrar,
            text = { Text(stringResource(R.string.llamadas_chat_apagadas)) },
            confirmButton = { cerrar(R.string.llamadas_chat_encender, onEncender) },
            dismissButton = { cerrar(R.string.llamadas_chat_cancelar, onCerrar) },
        )
        else -> LaunchedEffect(Unit) { onCerrar() }
    }
}

/** La banda del chat cuando el otro las ha activado y yo no. */
@Composable
fun BandaInvitacionLlamadas(nombre: String, onActivar: () -> Unit, onCerrar: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.llamadas_chat_invita, nombre),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        androidx.compose.material3.TextButton(onClick = onCerrar) { Text(stringResource(R.string.llamadas_chat_ahora_no)) }
        androidx.compose.material3.TextButton(onClick = onActivar) { Text(stringResource(R.string.llamadas_chat_activar_tambien)) }
    }
}

/** Ajustes → Privacidad → Llamadas: el ajuste general, que apaga todas; lo que da permiso es activarlas en cada chat. */
@Composable
fun SeccionLlamadas() {
    val context = LocalContext.current
    var recibir by remember { mutableStateOf(es.secureaudit.privchat.chat.Preferences.recibirLlamadas(context)) }
    // Sin relleno propio: la tarjeta ya pone el suyo (revisión 13-11, O64).
    Column {
        Text(stringResource(R.string.llamadas_titulo), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.llamadas_recibir_texto),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FilaInterruptor(stringResource(R.string.llamadas_recibir), recibir) { si ->
            recibir = si
            es.secureaudit.privchat.chat.Preferences.setRecibirLlamadas(context, si)
        }
    }
}
