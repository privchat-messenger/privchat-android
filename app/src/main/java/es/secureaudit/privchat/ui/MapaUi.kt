package es.secureaudit.privchat.ui

import es.secureaudit.p2pmsg.mapa.MundoDeSerie
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import es.secureaudit.p2pmsg.mapa.GestorMapas
import es.secureaudit.p2pmsg.mapa.Lugar
import es.secureaudit.p2pmsg.mapa.Lugares
import es.secureaudit.p2pmsg.mapa.Proyeccion
import es.secureaudit.p2pmsg.mapa.Tesela
import es.secureaudit.p2pmsg.mapa.VistaTeselas
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.AppServices
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Un lugar en el mapa, sin permiso de ubicación (docs/diseno-lugar-en-mapa.md).
 *
 * Esta es la copia de Android del visor; la otra está en
 * `:escritorio-app/commonMain/Mapa.kt` (PC + iPhone), con la misma forma y
 * los mismos nombres, como el escáner (§4). **Sin lógica**: qué teselas
 * hacen falta, de dónde salen y cuándo se piden lo decide el núcleo
 * (`VistaTeselas`, `GestorMapas`); aquí se pinta, se arrastra y se hace zoom.
 *
 * Lo que no se hace y queda escrito para que no crezca (§4): rotación,
 * inclinación, rutas, capas, búsqueda, inercia, «mi posición».
 */

/** El gestor del proceso, o null si los servicios aún no están (entonces no hay mapas). */
private fun gestor(): GestorMapas? = runCatching { AppServices.current()?.mapas }.getOrNull()

/**
 * Pinta en la celda de [t] el trozo que le toca de la tesela del mundo
 * [desde] (la misma si es de su zoom, su antepasada si no): se escala la
 * imagen entera y se recorta a la celda. Sirve para cualquier diferencia de
 * zoom, también la de z17 sobre z5 (un trozo de menos de un píxel, ampliado).
 */
private fun DrawScope.pintarMundo(imagen: ImageBitmap, desde: Tesela, t: Tesela, izq: Float, arr: Float, lado: Float) {
    val dz = t.z - desde.z
    val partes = 1 shl dz
    val dst = IntSize(lado.roundToInt() + 1, lado.roundToInt() + 1)
    val dstOff = IntOffset(izq.roundToInt(), arr.roundToInt())
    if (dz <= 8) {
        // Hasta un píxel de la antepasada por celda: el trozo exacto, como el
        // «nivel anterior escalado» de las teselas de verdad. Con un recorte y
        // una escala de la imagen entera, el muestreo bilineal mezclaba el
        // borde de la imagen con lo transparente y salía una línea gris en cada
        // junta (visto en el emulador el 25-10).
        val sub = Proyeccion.TESELA / partes
        val sx = (t.x - desde.x * partes) * sub
        val sy = (t.y - desde.y * partes) * sub
        drawImage(imagen, srcOffset = IntOffset(sx, sy), srcSize = IntSize(sub, sub), dstOffset = dstOff, dstSize = dst)
    } else {
        // Menos de un píxel de la antepasada por celda (z14 o más sobre z5):
        // un solo color, el del píxel que la cubre.
        val px = (((t.x - desde.x * partes).toLong() * Proyeccion.TESELA) / partes).toInt()
        val py = (((t.y - desde.y * partes).toLong() * Proyeccion.TESELA) / partes).toInt()
        drawImage(imagen, srcOffset = IntOffset(px, py), srcSize = IntSize(1, 1), dstOffset = dstOff, dstSize = dst)
    }
}

/** Lo que el visor sabe de una tesela. */
private sealed interface EstadoTesela {
    data object Cargando : EstadoTesela
    class Lista(val imagen: ImageBitmap) : EstadoTesela
    data class Falta(val motivo: GestorMapas.Motivo) : EstadoTesela

    /** Del mundo de serie: la imagen de [desde] (su trozo, ampliado, si es de menos zoom) y por qué no hubo otra. */
    class Mundo(val imagen: ImageBitmap, val desde: Tesela, val motivo: GestorMapas.Motivo) : EstadoTesela
}

/** El motivo de una tesela que no vino de una fuente de verdad (falta o mundo de serie). */
private val EstadoTesela.motivoFalta: GestorMapas.Motivo?
    get() = when (this) {
        is EstadoTesela.Falta -> motivo
        is EstadoTesela.Mundo -> motivo
        else -> null
    }

/** Centro y zoom del visor, en píxeles del mundo (= dp: una tesela se pinta a 256 dp). */
class EstadoVisor(lat: Double, lon: Double, z: Int) {
    var z by mutableIntStateOf(z.coerceIn(0, Proyeccion.ZOOM_TESELA_MAX))
        private set
    var cx by mutableStateOf(Proyeccion.aPixel(lat, lon, this.z).first)
        private set
    var cy by mutableStateOf(Proyeccion.aPixel(lat, lon, this.z).second)
        private set

    /** El pellizco a medias: se pinta escalado hasta que cambia de nivel entero (Apéndice B 11). */
    var escala by mutableStateOf(1f)

    val centro: Pair<Double, Double> get() = Proyeccion.aLatLon(cx, cy, z)

    fun mover(dxDp: Float, dyDp: Float) {
        cx = Proyeccion.envolverX(cx - dxDp / escala, z)
        cy = (cy - dyDp / escala).coerceIn(0.0, Proyeccion.ladoMundo(z))
    }

    fun ponerZoom(nuevo: Int) {
        val n = nuevo.coerceIn(0, Proyeccion.ZOOM_TESELA_MAX)
        if (n == z) return
        val f = Math.pow(2.0, (n - z).toDouble())
        cx = Proyeccion.envolverX(cx * f, n)
        cy = (cy * f).coerceIn(0.0, Proyeccion.ladoMundo(n))
        z = n
    }

    fun centrar(lat: Double, lon: Double, zoom: Int) {
        z = zoom.coerceIn(0, Proyeccion.ZOOM_TESELA_MAX)
        val (x, y) = Proyeccion.aPixel(lat, lon, z)
        cx = x
        cy = y
    }

    /** Aplica la escala acumulada del pellizco: a ×1,5 sube un nivel, a ×0,67 baja. */
    fun escalar(factor: Float) {
        escala *= factor
        while (escala >= 1.5f && z < Proyeccion.ZOOM_TESELA_MAX) { ponerZoom(z + 1); escala /= 2f }
        while (escala <= 0.67f && z > 0) { ponerZoom(z - 1); escala *= 2f }
        escala = escala.coerceIn(0.5f, 2f)
    }
}

/** Decodifica una tesela para pintarla (los bytes ya pasaron por `ImagenTesela.aceptable`). */
private fun decodificar(bytes: ByteArray): ImageBitmap? =
    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()

/**
 * El mapa: una rejilla de teselas de 256 dp desplazada por el centro, con
 * arrastre, pellizco y doble toque. Pide al núcleo **solo las visibles y el
 * anillo** y, mientras llega el nivel nuevo, escala el anterior (§4).
 *
 * @param punto el lugar recibido, donde va el marcador (null = el marcador
 *   fijo en el centro del selector).
 */
@Composable
fun VisorMapa(
    estado: EstadoVisor,
    gestor: GestorMapas,
    punto: Pair<Double, Double>?,
    descripcion: String,
    modifier: Modifier = Modifier,
) {
    val fondo = MaterialTheme.colorScheme.surfaceVariant
    val rejilla = MaterialTheme.colorScheme.outlineVariant
    val marcador = MaterialTheme.colorScheme.primary
    val teselas = remember { mutableStateMapOf<Tesela, EstadoTesela>() }
    val trabajos = remember { HashMap<Tesela, Job>() }
    // Caché en memoria de 64 imágenes (§12, rendimiento): el arrastre no decodifica dos veces.
    val memoria = remember { object : LinkedHashMap<Tesela, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Tesela, ImageBitmap>?) = size > 64
    } }
    val ambito = rememberCoroutineScope()
    var tamano by remember { mutableStateOf(IntSize.Zero) }
    val densidad = androidx.compose.ui.platform.LocalDensity.current.density
    val cambios by gestor.cambios.collectAsState()
    // Las teselas del mundo de serie ya decodificadas, por la que cubre (z0..z5).
    val memoriaMundo = remember { HashMap<Tesela, ImageBitmap>() }
    var ajustesMapas by remember { mutableStateOf(false) }

    val anchoDp = tamano.width / densidad
    val altoDp = tamano.height / densidad
    val necesarias = if (tamano == IntSize.Zero) emptyList() else
        VistaTeselas.conAnillo(estado.cx, estado.cy, estado.z, anchoDp / estado.escala.toDouble(), altoDp / estado.escala.toDouble())

    // Pedir lo que falta y soltar lo que ya no se ve: una tesela que deja de
    // verse cancela su petición si aún esperaba turno (§7.2).
    // Lo que falló (un descriptor que no bajó, un plazo vencido) se vuelve a
    // pedir mientras se esté mirando, cada 30 s; el núcleo no repite un 404 ni
    // un fallo de hace menos de un minuto (GestorMapas.ESPERA_TRAS_FALLO_MS).
    var reintento by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000)
            if (teselas.values.any { val m = it.motivoFalta; m != null && m != GestorMapas.Motivo.FUERA_DEL_IMPORTADO && m != GestorMapas.Motivo.SIN_MAPAS }) reintento++
        }
    }
    LaunchedEffect(necesarias, cambios, reintento) {
        val quiero = necesarias.toSet()
        for ((t, j) in trabajos.entries.toList()) if (t !in quiero) { j.cancel(); trabajos.remove(t); teselas.remove(t) }
        for (t in teselas.keys.toList()) if (t !in quiero) teselas.remove(t)
        for (t in necesarias) {
            if (teselas[t] is EstadoTesela.Lista || trabajos[t]?.isActive == true) continue
            memoria[t]?.let { teselas[t] = EstadoTesela.Lista(it); continue }
            if (teselas[t] == null) teselas[t] = EstadoTesela.Cargando
            trabajos[t] = ambito.launch {
                val r = gestor.tesela(t)
                teselas[t] = when (r) {
                    is GestorMapas.Resultado.Lista -> withContext(Dispatchers.Default) { decodificar(r.bytes) }
                        ?.also { memoria[t] = it }?.let { EstadoTesela.Lista(it) } ?: EstadoTesela.Falta(GestorMapas.Motivo.NO_DISPONIBLE)
                    is GestorMapas.Resultado.Falta -> EstadoTesela.Falta(r.motivo)
                    is GestorMapas.Resultado.Mundo -> (memoriaMundo[r.desde] ?: withContext(Dispatchers.Default) { decodificar(r.bytes) }?.also { memoriaMundo[r.desde] = it })
                        ?.let { EstadoTesela.Mundo(it, r.desde, r.motivo) } ?: EstadoTesela.Falta(r.motivo)
                }
                trabajos.remove(t)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { trabajos.values.forEach { it.cancel() } } }

    // «Fuera del mapa importado» (§9.2): lo que el paquete no tiene, dicho, no una pantalla rota.
    val fuera = teselas.values.any { it.motivoFalta == GestorMapas.Motivo.FUERA_DEL_IMPORTADO }
    // Por encima del mundo de serie y sin mapas propios: decirlo, con el camino (decisión del 25-10).
    val soloMundo = gestor.mundo?.let { estado.z > it.maxZoom } == true && !gestor.hayMapas()
    Box(modifier) {
    Canvas(
        Modifier.fillMaxSize()
            // Sin recorte, la rejilla y las teselas del anillo se pintaban encima de la barra y del pie.
            .clipToBounds()
            .background(fondo)
            .semantics { contentDescription = descripcion }
            .pointerInput(estado) {
                detectTransformGestures { _, pan, zoom, _ ->
                    estado.mover(pan.x / densidad, pan.y / densidad)
                    if (zoom != 1f) estado.escalar(zoom)
                }
            }
            .pointerInput(estado) {
                detectTapGestures(onDoubleTap = { estado.ponerZoom(estado.z + 1) })
            },
    ) {
        tamano = IntSize(size.width.toInt(), size.height.toInt())
        val lado = Proyeccion.TESELA * densidad * estado.escala
        val n = 1 shl estado.z
        val mundo = n * Proyeccion.TESELA.toDouble()
        for (t in necesarias) {
            // La x más cercana al centro, por si el mapa da la vuelta.
            var dx = t.x * Proyeccion.TESELA - estado.cx
            if (dx > mundo / 2) dx -= mundo
            if (dx < -mundo / 2) dx += mundo
            val izq = (size.width / 2 + dx * densidad * estado.escala).toFloat()
            val arr = (size.height / 2 + (t.y * Proyeccion.TESELA - estado.cy) * densidad * estado.escala).toFloat()
            val e = teselas[t]
            if (e is EstadoTesela.Lista) {
                drawImage(e.imagen, dstOffset = IntOffset(izq.roundToInt(), arr.roundToInt()), dstSize = IntSize(lado.roundToInt() + 1, lado.roundToInt() + 1))
            } else if (e is EstadoTesela.Mundo) {
                pintarMundo(e.imagen, e.desde, t, izq, arr, lado.toFloat())
            } else {
                // El nivel anterior, escalado, mientras llega este (Apéndice B 11).
                val padre = if (t.z > 0) memoria[Tesela(t.z - 1, t.x / 2, t.y / 2)] else null
                if (padre != null) {
                    val sx = (t.x % 2) * 128
                    val sy = (t.y % 2) * 128
                    drawImage(padre, srcOffset = IntOffset(sx, sy), srcSize = IntSize(128, 128),
                        dstOffset = IntOffset(izq.roundToInt(), arr.roundToInt()), dstSize = IntSize(lado.roundToInt() + 1, lado.roundToInt() + 1))
                } else {
                    celdaVacia(izq, arr, lado, rejilla, e)
                }
            }
        }
        val (mx, my) = if (punto == null) size.width / 2 to size.height / 2 else {
            val (px, py) = Proyeccion.aPixel(punto.first, punto.second, estado.z)
            var dx = px - estado.cx
            if (dx > mundo / 2) dx -= mundo
            if (dx < -mundo / 2) dx += mundo
            (size.width / 2 + dx * densidad * estado.escala).toFloat() to (size.height / 2 + (py - estado.cy) * densidad * estado.escala).toFloat()
        }
        pintarMarcador(Offset(mx, my), marcador, densidad)
    }
    if (soloMundo) Column(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)).padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(stringResource(R.string.lugar_mundo_franja), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { ajustesMapas = true }) { Text(stringResource(R.string.lugar_mundo_ir)) }
    } else if (fuera) Text(
        stringResource(R.string.lugar_fuera_del_mapa),
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.align(Alignment.TopCenter).padding(8.dp)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)).padding(horizontal = 8.dp, vertical = 4.dp),
    )
    }
    if (ajustesMapas) MapasAjustesPantalla { ajustesMapas = false }
}

private fun DrawScope.celdaVacia(izq: Float, arr: Float, lado: Float, rejilla: Color, e: EstadoTesela?) {
    drawRect(rejilla.copy(alpha = 0.35f), topLeft = Offset(izq, arr), size = Size(lado, lado), style = Stroke(1f))
    if (e == null || e is EstadoTesela.Cargando) {
        drawCircle(rejilla, radius = lado / 40, center = Offset(izq + lado / 2, arr + lado / 2))
    }
}

/** El marcador: una gota con punto, del color primario, con la punta en el lugar. */
private fun DrawScope.pintarMarcador(punta: Offset, color: Color, d: Float) {
    val r = 11f * d
    val c = Offset(punta.x, punta.y - r * 2.1f)
    val camino = androidx.compose.ui.graphics.Path().apply {
        moveTo(punta.x, punta.y)
        cubicTo(punta.x - r * 1.05f, c.y + r * 0.9f, c.x - r, c.y + r * 0.2f, c.x - r, c.y)
        arcTo(androidx.compose.ui.geometry.Rect(c.x - r, c.y - r, c.x + r, c.y + r), 180f, 180f, false)
        cubicTo(c.x + r, c.y + r * 0.2f, punta.x + r * 1.05f, c.y + r * 0.9f, punta.x, punta.y)
        close()
    }
    drawPath(camino, Color.White.copy(alpha = 0.9f), style = Stroke(3f * d))
    drawPath(camino, color)
    drawCircle(Color.White, radius = r * 0.38f, center = c)
}

/** «z16 · 1 px ≈ 2 m» (§9.3). */
@Composable
private fun textoEscala(lat: Double, z: Int): String =
    stringResource(R.string.lugar_zoom_escala, z, Proyeccion.escalaTexto(lat, z))

/** Las coordenadas como viajan: con los decimales del zoom (§6.2). */
private fun coordenadas(lat: Double, lon: Double, z: Int): String {
    val d = Proyeccion.decimales(z)
    return "${Proyeccion.formatear(lat, d)}, ${Proyeccion.formatear(lon, d)}"
}

/** Botones ± (y lo único que hace falta para usar el mapa sin pellizco, §12 accesibilidad). */
@Composable
private fun BotonesZoom(estado: EstadoVisor, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val mas = stringResource(R.string.cd_lugar_acercar)
        val menos = stringResource(R.string.cd_lugar_alejar)
        FilledTonalButton(onClick = { estado.ponerZoom(estado.z + 1) }, modifier = Modifier.semantics { contentDescription = mas }) { Text("+") }
        FilledTonalButton(onClick = { estado.ponerZoom(estado.z - 1) }, modifier = Modifier.semantics { contentDescription = menos }) { Text("−") }
    }
}

/** Atribución abajo a la izquierda y, en línea, los bytes por Tor de esta vista (§9.2). */
@Composable
private fun PieMapa(gestor: GestorMapas, base: Long, modifier: Modifier = Modifier) {
    val bytes by gestor.bytesPorTor.collectAsState()
    // Con collectAsState y no `.value`: la atribución se recalcula cuando cambian los mapas.
    val cambios by gestor.cambios.collectAsState()
    val atrib = remember(cambios) { gestor.atribucion() }
    Row(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
        val texto = when {
            !gestor.hayMapas() && gestor.mundo != null -> MundoDeSerie.ATRIBUCION
            gestor.mundo != null -> (atrib ?: stringResource(R.string.lugar_atribucion_osm)) + " · " + MundoDeSerie.ATRIBUCION
            else -> atrib ?: stringResource(R.string.lugar_atribucion_osm)
        }
        Text(texto, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (gestor.enLineaActivo()) Text(stringResource(R.string.lugar_bytes_sesion, tamanoLegible(bytes - base)), style = MaterialTheme.typography.labelSmall)
    }
}

fun tamanoLegible(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "${b / 1024} KB"
    else -> "${Proyeccion.formatear(b / (1024.0 * 1024.0), 1).replace('.', ',')} MB"
}

/** La franja «sin Tor no se piden mapas» (§9.2), si en línea está encendido y Tor no está. */
@Composable
private fun FranjaSinTor(gestor: GestorMapas) {
    val tor = AppServices.current()?.torStatus?.collectAsState()?.value
    if (gestor.enLineaActivo() && tor !is es.secureaudit.p2pmsg.transport.TorStatus.Online) {
        Text(
            stringResource(R.string.lugar_sin_tor),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(8.dp),
        )
    }
}

// ---------------- Ver un lugar recibido (§5.3, §9.2) ----------------

/** Pantalla entera con el mapa del lugar recibido; el marcador se queda en el punto. */
@Composable
fun VerLugarPantalla(lugar: Lugar, onDismiss: () -> Unit) {
    val g = gestor() ?: return onDismiss()
    val context = LocalContext.current
    val estado = remember(lugar) { EstadoVisor(lugar.lat, lugar.lon, lugar.zoomOPorDefecto) }
    val base = remember { g.bytesPorTor.value }
    var menu by remember { mutableStateOf(false) }
    var fuera by remember { mutableStateOf(false) }
    var otraApp by remember { mutableStateOf(false) }
    var google by remember { mutableStateOf(false) }
    val titulo = lugar.etiqueta ?: stringResource(R.string.lugar_tarjeta_sin_etiqueta)
    val copiado = stringResource(R.string.lugar_copiado)
    val chatMas = stringResource(R.string.chat_more)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { IconoUi(R.drawable.ic_atras, stringResource(R.string.cd_lugar_cerrar)) }
                    Text(titulo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box {
                        TextButton(onClick = { menu = true }) { Text("⋮", modifier = Modifier.semantics { contentDescription = chatMas }) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.lugar_copiar)) }, onClick = {
                                menu = false
                                copiarSensible(context, Lugares.geoUri(lugar))
                                android.widget.Toast.makeText(context, copiado, android.widget.Toast.LENGTH_SHORT).show()
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.lugar_abrir_fuera)) }, onClick = { menu = false; fuera = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.lugar_abrir_otra_app)) }, onClick = { menu = false; otraApp = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.lugar_abrir_google)) }, onClick = { menu = false; google = true })
                        }
                    }
                }
                FranjaSinTor(g)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    VisorMapa(estado, g, punto = lugar.lat to lugar.lon, descripcion = "$titulo: ${lugar.textoLat}, ${lugar.textoLon}", modifier = Modifier.fillMaxSize())
                    BotonesZoom(estado, Modifier.align(Alignment.CenterEnd).padding(12.dp))
                    PieMapa(g, base, Modifier.align(Alignment.BottomStart))
                }
                Text(
                    "${lugar.textoLat}, ${lugar.textoLon} · z${estado.z}" + (lugar.incertidumbreM?.let { " · " + stringResource(R.string.lugar_incertidumbre, it) } ?: ""),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }
    }
    if (fuera) AbrirFueraDialog(lugar) { fuera = false }
    if (otraApp) OtraAppDialog(lugar) { otraApp = false }
    if (google) GoogleMapsDialog(lugar) { google = false }
}

/**
 * «Abrir en Google Maps» (decisión del usuario del 25-10-2026; Apéndice D del
 * diseño): una salida **explícita** de PrivChat, siempre con este aviso y su
 * texto propio —Google verá el lugar, la IP y la cuenta si está abierta—,
 * nunca sola ni al recibir. No hay nada de Google dentro de la app: es un
 * enlace, como cualquier otro, que la persona decide abrir.
 */
@Composable
fun GoogleMapsDialog(lugar: Lugar, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val url = Lugares.enlaceGoogle(lugar)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.lugar_abrir_google)) },
        text = {
            Column {
                Text(url, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.lugar_google_aviso), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.link_dialog_ip_notice), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text(stringResource(R.string.link_dialog_open)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onDismiss(); copiarSensible(context, url) }) { Text(stringResource(R.string.link_dialog_copy)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/** «Abrir fuera» (§5.4): el enlace de OSM por el aviso de enlace de siempre. */
@Composable
fun AbrirFueraDialog(lugar: Lugar, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val url = Lugares.enlaceOsm(lugar)
    AvisoEnlaceDialog(
        url = url,
        onAbrir = {
            onDismiss()
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        },
        onCopiar = { onDismiss(); copiarSensible(context, url) },
        onDismiss = onDismiss,
    )
}

/**
 * «Abrir con otra app de mapas» (§5.4): el `geo:` como `ACTION_VIEW` sin
 * paquete, con el selector del sistema. Antes, el mismo aviso: esa app no
 * es PrivChat ni va por Tor.
 */
@Composable
fun OtraAppDialog(lugar: Lugar, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val geo = Lugares.geoUri(lugar)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.lugar_abrir_otra_app)) },
        text = {
            Column {
                Text(geo, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.link_dialog_warning), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.link_dialog_ip_notice), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                val i = Intent(Intent.ACTION_VIEW, Uri.parse(geo))
                runCatching { context.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text(stringResource(R.string.link_dialog_open)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Quien no tiene mapas (§9.5): sin visor, nunca una pantalla gris que parezca rota. */
@Composable
fun SinMapasDialog(lugar: Lugar, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var fuera by remember { mutableStateOf(false) }
    var otraApp by remember { mutableStateOf(false) }
    var ajustes by remember { mutableStateOf(false) }
    var google by remember { mutableStateOf(false) }
    val copiado = stringResource(R.string.lugar_copiado)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(lugar.etiqueta ?: stringResource(R.string.lugar_tarjeta_sin_etiqueta)) },
        text = {
            Column {
                Text("${lugar.textoLat}, ${lugar.textoLon}", fontFamily = FontFamily.Monospace)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.lugar_sin_mapas_titulo), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.lugar_sin_mapas_texto), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { fuera = true }) { Text(stringResource(R.string.lugar_abrir_fuera)) }
                TextButton(onClick = { otraApp = true }) { Text(stringResource(R.string.lugar_abrir_otra_app)) }
                TextButton(onClick = { google = true }) { Text(stringResource(R.string.lugar_abrir_google)) }
                TextButton(onClick = {
                    copiarSensible(context, Lugares.geoUri(lugar))
                    android.widget.Toast.makeText(context, copiado, android.widget.Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.lugar_copiar)) }
            }
        },
        confirmButton = { TextButton(onClick = { ajustes = true }) { Text(stringResource(R.string.lugar_anadir_mapas)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
    if (fuera) AbrirFueraDialog(lugar) { fuera = false }
    if (otraApp) OtraAppDialog(lugar) { otraApp = false }
    if (google) GoogleMapsDialog(lugar) { google = false }
    if (ajustes) MapasAjustesPantalla { ajustes = false; onDismiss() }
}

/** «Ver en el mapa»: el visor si hay mapas o al menos el mundo de serie, la hoja de §9.5 si no. */
@Composable
fun VerOSinMapas(lugar: Lugar, onDismiss: () -> Unit) {
    val hay = remember(lugar) { gestor()?.hayAlgoQueVer() == true }
    if (hay) VerLugarPantalla(lugar, onDismiss) else SinMapasDialog(lugar, onDismiss)
}

// ---------------- La burbuja (§5.2, §9.1) ----------------

/**
 * La tarjeta de un mensaje que es **solo** un lugar: icono, etiqueta,
 * coordenadas con los decimales que vinieron y «Ver en el mapa». **Sin
 * miniatura**, nunca (§5.2): no pide nada y es igual para todos los lugares.
 */
@Composable
fun TarjetaLugar(lugar: Lugar) {
    var ver by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconoDecorativo(R.drawable.ic_lugar, tam = 22.dp, tinte = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(
                lugar.etiqueta ?: stringResource(R.string.lugar_tarjeta_sin_etiqueta),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            "${lugar.textoLat}, ${lugar.textoLon}" + (lugar.incertidumbreM?.let { "  ± $it m" } ?: ""),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 30.dp, top = 2.dp),
        )
        Spacer(Modifier.height(6.dp))
        FilledTonalButton(onClick = { ver = true }, modifier = Modifier.padding(start = 22.dp)) {
            Text(stringResource(R.string.lugar_ver_en_mapa))
        }
    }
    if (ver) VerOSinMapas(lugar) { ver = false }
}

/**
 * El toque en un enlace de un mensaje: si es un lugar (un `geo:` o un enlace
 * de OSM), el menú del lugar —«Ver en el mapa», «Copiar», «Abrir fuera»,
 * «Cancelar» (§5.2)—; si no, el aviso de enlace de siempre.
 */
@Composable
fun AvisoEnlaceOLugar(url: String, onAbrir: () -> Unit, onCopiar: () -> Unit, onDismiss: () -> Unit) {
    val lugar = remember(url) { Lugares.detectar(url).singleOrNull()?.takeIf { it.inicio == 0 && it.fin == url.length }?.lugar }
    if (lugar == null) {
        AvisoEnlaceDialog(url = url, onAbrir = onAbrir, onCopiar = onCopiar, onDismiss = onDismiss)
        return
    }
    val context = LocalContext.current
    var accion by remember { mutableStateOf(0) }
    when (accion) {
        1 -> VerOSinMapas(lugar, onDismiss)
        2 -> AbrirFueraDialog(lugar, onDismiss)
        3 -> OtraAppDialog(lugar, onDismiss)
        4 -> GoogleMapsDialog(lugar, onDismiss)
        else -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(lugar.etiqueta ?: stringResource(R.string.lugar_tarjeta_sin_etiqueta)) },
            text = {
                Column {
                    Text("${lugar.textoLat}, ${lugar.textoLon}", fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { accion = 1 }) { Text(stringResource(R.string.lugar_ver_en_mapa)) }
                    TextButton(onClick = { copiarSensible(context, url); onDismiss() }) { Text(stringResource(R.string.lugar_copiar)) }
                    TextButton(onClick = { accion = 2 }) { Text(stringResource(R.string.lugar_abrir_fuera)) }
                    TextButton(onClick = { accion = 3 }) { Text(stringResource(R.string.lugar_abrir_otra_app)) }
                    TextButton(onClick = { accion = 4 }) { Text(stringResource(R.string.lugar_abrir_google)) }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

// ---------------- Mandar un lugar (§6, §9.3) ----------------

/**
 * El selector: el mapa bajo un marcador **fijo en el centro**; se mueve el
 * mapa. Abre donde se miró la última vez, o en el mundo entero (z2): **no hay
 * «mi posición»** ni botón que lo sugiera. Lo que se ve abajo es exactamente
 * lo que viaja (redondeado por zoom).
 */
@Composable
fun SelectorLugarPantalla(onEnviar: (String) -> Unit, onDismiss: () -> Unit) {
    val g = gestor() ?: return onDismiss()
    val inicial = remember { g.ultimoCentro() ?: g.centroDeImportados() ?: Triple(20.0, 0.0, Proyeccion.ZOOM_LUGAR_MIN) }
    val estado = remember { EstadoVisor(inicial.first, inicial.second, inicial.third.coerceAtLeast(Proyeccion.ZOOM_LUGAR_MIN)) }
    var etiqueta by remember { mutableStateOf("") }
    var notaCerrada by remember { mutableStateOf(g.notaSinGpsCerrada) }
    val hayMapas = remember { g.hayMapas() }
    val base = remember { g.bytesPorTor.value }
    // El zoom que viaja no baja de 2 ni sube de 19.
    LaunchedEffect(estado.z) { if (estado.z < Proyeccion.ZOOM_LUGAR_MIN) estado.ponerZoom(Proyeccion.ZOOM_LUGAR_MIN) }
    val (lat, lon) = estado.centro
    val z = estado.z.coerceIn(Proyeccion.ZOOM_LUGAR_MIN, Proyeccion.ZOOM_LUGAR_MAX)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { IconoUi(R.drawable.ic_cerrar, stringResource(R.string.cd_lugar_cerrar)) }
                    Text(stringResource(R.string.lugar_adjuntar), style = MaterialTheme.typography.titleMedium)
                }
                OutlinedTextField(
                    value = etiqueta,
                    onValueChange = { nuevo ->
                        // Pegar unas coordenadas o un geo: centra el mapa ahí (§6.1: lo único que «busca»).
                        val pegado = Lugares.detectar(nuevo).firstOrNull()?.lugar ?: coordenadasSueltas(nuevo)
                        // Solo lo PEGADO (llega de golpe): tecleando a mano, «40.4,-3» ya se
                        // reconocía a medias, centraba y vaciaba el campo, y el resto
                        // de lo tecleado acababa de etiqueta (visto en el emulador, 25-10).
                        val deGolpe = nuevo.length - etiqueta.length >= 3
                        if (deGolpe && pegado != null && pegado.etiqueta == null && nuevo.trim().length > 6) {
                            estado.centrar(pegado.lat, pegado.lon, pegado.zoom ?: maxOf(estado.z, 15))
                            etiqueta = ""
                        } else {
                            etiqueta = nuevo.replace('\n', ' ').take(Lugares.ETIQUETA_MAX)
                        }
                    },
                    label = { Text(stringResource(R.string.lugar_etiqueta)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                )
                FranjaSinTor(g)
                Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
                    VisorMapa(estado, g, punto = null, descripcion = coordenadas(lat, lon, z), modifier = Modifier.fillMaxSize())
                    BotonesZoom(estado, Modifier.align(Alignment.CenterEnd).padding(12.dp))
                    PieMapa(g, base, Modifier.align(Alignment.BottomStart))
                    if (!hayMapas) {
                        Text(
                            stringResource(R.string.lugar_sin_mapas_texto),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.align(Alignment.TopCenter).padding(12.dp)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)).padding(8.dp),
                        )
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("${coordenadas(lat, lon, z)} · ${textoEscala(lat, z)}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                    if (!notaCerrada) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.lugar_nota_sin_gps), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { notaCerrada = true; g.notaSinGpsCerrada = true }) { Text(stringResource(R.string.close)) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = {
                            g.guardarUltimoCentro(lat, lon, z)
                            onEnviar(Lugares.componer(lat, lon, z, etiqueta))
                        }) { Text(stringResource(R.string.lugar_enviar)) }
                    }
                }
            }
        }
    }
}

/** «40.4168, -3.7038» pegado a mano, sin `geo:`. */
private fun coordenadasSueltas(s: String): Lugar? {
    val p = s.trim().split(',', ';', ' ').filter { it.isNotBlank() }
    if (p.size != 2) return null
    val la = p[0].trim().toDoubleOrNull() ?: return null
    val lo = p[1].trim().toDoubleOrNull() ?: return null
    if (la !in -90.0..90.0 || lo !in -180.0..180.0 || !la.isFinite() || !lo.isFinite()) return null
    return Lugar(la, lo, null, null, null, p[0].trim(), p[1].trim())
}

/** El lugar de un cuerpo que es **solo** un lugar, o null. Barato: sin «geo:» ni mira. */
fun lugarDe(body: String): Lugar? = if (body.contains("geo:", ignoreCase = true)) Lugares.soloLugar(body) else null
