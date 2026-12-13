package es.secureaudit.privchat.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import es.secureaudit.p2pmsg.escaner.Bordes
import es.secureaudit.p2pmsg.escaner.Cuadrilatero
import es.secureaudit.p2pmsg.escaner.DocumentoPdf
import es.secureaudit.p2pmsg.escaner.EscanerPdf
import es.secureaudit.p2pmsg.escaner.Estabilidad
import es.secureaudit.p2pmsg.escaner.FiltroEscaner
import es.secureaudit.p2pmsg.escaner.PaginasEscaneadas
import es.secureaudit.p2pmsg.escaner.Perspectiva
import es.secureaudit.p2pmsg.escaner.Punto
import es.secureaudit.p2pmsg.escaner.Raster
import es.secureaudit.privchat.CodecAndroid
import es.secureaudit.privchat.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Escanear documentos a PDF (docs/diseno-escaner-pdf.md §3), con motor
 * propio: CameraX (que ya estaba), la detección de bordes y el enderezado
 * comunes de `:nucleo` y el PDF con nuestro escritor. Sin el escáner de
 * Google (ML Kit), que exige Play Services: la app no los usa en ningún
 * sitio y en un móvil sin Google el botón no funcionaría.
 *
 * Tres pasos: la cámara (con la hoja resaltada en vivo, disparo automático
 * cuando está quieta y el botón de siempre), el recorte (esquinas
 * arrastrables) y las páginas (orden, giro, filtro y nombre). Las páginas se
 * guardan cifradas con una clave que solo vive en memoria y se borran al
 * enviar o al salir.
 */

/** El lado mayor de la vista del recorte en pantalla. */
private const val LADO_VISTA_RECORTE = 1280

/** Cada cuánto se analiza un fotograma de la vista previa (unos 5 por segundo). */
private const val ANALISIS_CADA_MS = 200L

private enum class PasoEscaner { CAMARA, RECORTE, PAGINAS }

private class PaginaEnLista(val pagina: PaginasEscaneadas.Pagina, val giro: Int)

/** Una foto esperando a que se ajusten sus esquinas; [deCamara] dice adónde se vuelve después. */
private class RecorteAndroid(val original: Raster, val vista: ImageBitmap, val detectado: Cuadrilatero?, val deCamara: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EscanerScreen(
    /** Manda el PDF (se llama fuera del hilo principal); lanza si no sale. */
    enviar: (String, DocumentoPdf) -> Unit,
    onSalir: () -> Unit,
    /**
     * 2.24.0 (docs/diagnostico-fluidez-calculadora.md §4.3): si está, «Enviar»
     * vuelve al chat EN EL ACTO y el PDF se monta en segundo plano, con su
     * avance en una burbuja provisional. Recibe el nombre, cómo montarlo (con
     * su avance) y cómo borrar las páginas cuando ya no hagan falta: desde
     * ese momento son de quien lo recibe, no de esta pantalla.
     */
    enviarEnFondo: ((nombre: String, preparar: (avance: (Int, Int) -> Unit) -> DocumentoPdf, cerrar: () -> Unit) -> Unit)? = null,
) {
    val context = LocalContext.current
    val res = LocalResources.current
    val ambito = rememberCoroutineScope()
    val paginas = remember {
        val dir = File(context.cacheDir, "escaner")
        PaginasEscaneadas.limpiarRestos(dir)
        // Una carpeta por escaneo (2.24.0): un PDF que todavía se está
        // montando en segundo plano usa la suya mientras se abre otro.
        PaginasEscaneadas(File(dir, "actual-" + System.nanoTime()))
    }
    // Entregadas a un envío en segundo plano: entonces las borra él, no esta pantalla al cerrarse.
    val entregadas = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) { onDispose { if (!entregadas[0]) runCatching { paginas.cerrar() } } }

    val lista = remember { mutableStateListOf<PaginaEnLista>() }
    val pendientes = remember { mutableStateListOf<Uri>() }
    var paso by remember { mutableStateOf(PasoEscaner.CAMARA) }
    var recorte by remember { mutableStateOf<RecorteAndroid?>(null) }
    var cuadro by remember { mutableStateOf(Cuadrilatero.marco()) }
    var cargando by remember { mutableStateOf(false) }
    var enderezando by remember { mutableStateOf(false) }
    var filtro by remember { mutableStateOf(EscanerPdf.FILTRO_POR_DEFECTO) }
    val porDefecto = stringResource(
        R.string.escaner_nombre_defecto,
        SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date()),
    )
    var nombre by remember { mutableStateOf(porDefecto) }
    var preparando by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var aviso by remember { mutableStateOf<String?>(null) }
    var confirmarSalida by remember { mutableStateOf(false) }

    fun hueco() = EscanerPdf.MAX_PAGINAS - lista.size - pendientes.size

    fun salir() {
        if (lista.isEmpty()) onSalir() else confirmarSalida = true
    }

    val galeria = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        val caben = uris.take(maxOf(0, hueco()))
        if (caben.size < uris.size) aviso = res.getString(R.string.escaner_tope, EscanerPdf.MAX_PAGINAS)
        pendientes.addAll(caben)
    }
    fun abrirGaleria() = galeria.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    // Las imágenes elegidas de la galería pasan al recorte de una en una.
    // Un solo bucle: las claves de un LaunchedEffect no sirven, porque el
    // propio trabajo las cambiaría y lo cancelaría a medias.
    LaunchedEffect(Unit) {
        snapshotFlow { pendientes.isNotEmpty() && recorte == null && !enderezando }
            .collect { toca ->
                if (!toca) return@collect
                val uri = pendientes.removeAt(0)
                cargando = true
                val listo = withContext(Dispatchers.Default) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { entrada ->
                            // Tope de 64 MB por imagen: más es otra cosa.
                            val b = entrada.readBytes()
                            if (b.size > 64 * 1024 * 1024) null else b
                        } ?: return@runCatching null
                        prepararRecorte(bytes, 0, null, deCamara = false)
                    }.getOrNull()
                }
                cargando = false
                if (listo == null) {
                    aviso = res.getString(R.string.escaner_ilegible)
                } else {
                    cuadro = listo.detectado ?: Cuadrilatero.marco()
                    recorte = listo
                    paso = PasoEscaner.RECORTE
                }
            }
    }

    BackHandler(enabled = true) {
        when {
            preparando != null -> Unit
            paso == PasoEscaner.RECORTE -> {
                val deCamara = recorte?.deCamara == true
                recorte = null
                paso = if (deCamara) PasoEscaner.CAMARA else PasoEscaner.PAGINAS
            }
            paso == PasoEscaner.CAMARA && lista.isNotEmpty() -> paso = PasoEscaner.PAGINAS
            else -> salir()
        }
    }

    val r = recorte
    when {
        preparando != null -> PreparandoAndroid(preparando!!)
        paso == PasoEscaner.RECORTE && r != null -> RecorteScreen(
            recorte = r,
            cuadro = cuadro,
            alCambiar = { cuadro = it },
            alRepetir = {
                recorte = null
                paso = if (r.deCamara) PasoEscaner.CAMARA else PasoEscaner.PAGINAS
            },
            alUsar = {
                val q = cuadro
                enderezando = true
                recorte = null
                paso = if (r.deCamara && lista.size + 1 < EscanerPdf.MAX_PAGINAS) PasoEscaner.CAMARA else PasoEscaner.PAGINAS
                ambito.launch {
                    withContext(Dispatchers.Default) {
                        runCatching {
                            val hoja = Perspectiva.enderezar(r.original, q, EscanerPdf.LADO_PAGINA)
                            paginas.anadir(CodecAndroid.codificar(hoja, 95))
                        }.getOrNull()
                    }?.let { lista.add(PaginaEnLista(it, 0)) }
                    enderezando = false
                }
            },
        )
        paso == PasoEscaner.CAMARA -> CamaraEscaner(
            paginasHechas = lista.size + (if (enderezando) 1 else 0),
            onFoto = { bytes, rotacion, vivo ->
                cargando = true
                ambito.launch {
                    val listo = withContext(Dispatchers.Default) {
                        runCatching { prepararRecorte(bytes, rotacion, vivo, deCamara = true) }.getOrNull()
                    }
                    cargando = false
                    if (listo != null) {
                        cuadro = listo.detectado ?: Cuadrilatero.marco()
                        recorte = listo
                        paso = PasoEscaner.RECORTE
                    }
                }
            },
            ocupado = cargando,
            onGaleria = ::abrirGaleria,
            onVerPaginas = { paso = PasoEscaner.PAGINAS },
            onCancel = { if (lista.isEmpty()) onSalir() else paso = PasoEscaner.PAGINAS },
        )
        else -> PaginasScreen(
            paginas = paginas,
            lista = lista,
            trabajando = cargando || enderezando || pendientes.isNotEmpty(),
            filtro = filtro,
            alFiltro = { filtro = it },
            nombre = nombre,
            alNombre = { nombre = it },
            aviso = aviso,
            alAnadirCamara = { paso = PasoEscaner.CAMARA },
            alAnadirImagenes = ::abrirGaleria,
            alCerrar = ::salir,
            alEnviar = {
                val orden = lista.map { it.pagina to it.giro }
                val final = EscanerPdf.nombreLimpio(nombre, porDefecto)
                val f = filtro
                if (enviarEnFondo != null) {
                    entregadas[0] = true
                    enviarEnFondo(
                        final,
                        { avance -> paginas.preparar(orden, f, CodecAndroid, final.removeSuffix(".pdf"), avance) },
                        { paginas.cerrar() },
                    )
                    onSalir()
                    return@PaginasScreen
                }
                preparando = 0 to orden.size
                ambito.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val doc = paginas.preparar(orden, f, CodecAndroid, final.removeSuffix(".pdf")) { hechas, total ->
                                preparando = hechas to total
                            }
                            enviar(final, doc)
                            // Enviado: las páginas intermedias sobran ya, sin esperar a cerrar la pantalla.
                            paginas.cerrar()
                        }.isSuccess
                    }
                    preparando = null
                    if (ok) onSalir() else aviso = res.getString(R.string.escaner_fallo)
                }
            },
        )
    }

    if (confirmarSalida) {
        AlertDialog(
            onDismissRequest = { confirmarSalida = false },
            title = { Text(stringResource(R.string.escaner_descartar_titulo)) },
            text = { Text(stringResource(R.string.escaner_descartar_texto)) },
            confirmButton = {
                TextButton(onClick = { confirmarSalida = false; onSalir() }) {
                    Text(stringResource(R.string.escaner_descartar), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmarSalida = false }) { Text(stringResource(R.string.escaner_seguir)) } },
        )
    }
}

/**
 * De la foto a lo que necesita el recorte: los píxeles (acotados a 4096 de
 * lado), la hoja buscada en la foto entera (o, si ahí no aparece, la que se
 * vio en la vista previa) y una vista reducida para la pantalla.
 */
private fun prepararRecorte(bytes: ByteArray, rotacion: Int, vivo: Cuadrilatero?, deCamara: Boolean): RecorteAndroid? {
    val original = CodecAndroid.descodificar(bytes, EscanerPdf.LADO_FOTO, rotacion) ?: return null
    val vista = original.reducida(LADO_VISTA_RECORTE)
    val detectado = Bordes.detectar(vista) ?: vivo
    return RecorteAndroid(original, CodecAndroid.aBitmap(vista).asImageBitmap(), detectado, deCamara)
}

@Composable
private fun PreparandoAndroid(progreso: Pair<Int, Int>) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.escaner_preparando, minOf(progreso.first + 1, progreso.second), progreso.second),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}

// ------------------------------------------------------------- la cámara

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CamaraEscaner(
    paginasHechas: Int,
    /** Bytes JPEG del sensor, grados pendientes y la hoja vista en la vista previa (o null). */
    onFoto: (ByteArray, Int, Cuadrilatero?) -> Unit,
    ocupado: Boolean,
    onGaleria: () -> Unit,
    onVerPaginas: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    var permiso by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var denegado by remember { mutableStateOf(false) }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permiso = it
        denegado = !it
    }
    LaunchedEffect(Unit) { if (!permiso) pedir.launch(Manifest.permission.CAMERA) }

    /** La hoja detectada en el último fotograma analizado, ya en la orientación de la pantalla. */
    var vivo by remember { mutableStateOf<Cuadrilatero?>(null) }
    /** Ancho/alto del fotograma tal como se ve (para dibujar encima de la vista previa). */
    var aspecto by remember { mutableStateOf(3f / 4f) }
    var auto by remember { mutableStateOf(true) }
    var linterna by remember { mutableStateOf(false) }
    var camara by remember { mutableStateOf<Camera?>(null) }
    var capturando by remember { mutableStateOf(false) }
    var estable by remember { mutableStateOf(false) }
    /** Cuenta los fotogramas analizados: la hoja quieta da el mismo cuadrilátero y sin esto no se volvería a mirar. */
    var fotograma by remember { mutableStateOf(0L) }

    val ejecutor = remember { Executors.newSingleThreadExecutor() }
    val analisis = remember { Executors.newSingleThreadExecutor() }
    val captura = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                    .build(),
            )
            .build()
    }
    DisposableEffect(Unit) {
        onDispose {
            ejecutor.shutdown()
            analisis.shutdown()
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
        }
    }

    val vivoActual by rememberUpdatedState(vivo)
    val alFoto by rememberUpdatedState(onFoto)
    fun disparar() {
        if (capturando || ocupado) return
        capturando = true
        val hoja = vivoActual
        captura.takePicture(
            ejecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
                    val rotacion = image.imageInfo.rotationDegrees
                    image.close()
                    ContextCompat.getMainExecutor(context).execute {
                        capturando = false
                        alFoto(bytes, rotacion, hoja)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    ContextCompat.getMainExecutor(context).execute { capturando = false }
                }
            },
        )
    }

    // El disparo automático: con la hoja quieta un segundo (decisión 3).
    val estabilidad = remember { Estabilidad() }
    LaunchedEffect(fotograma, auto) {
        val listo = estabilidad.observar(vivo, System.currentTimeMillis())
        estable = vivo != null && listo
        if (auto && listo && !capturando && !ocupado) {
            estabilidad.reiniciar()
            disparar()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.escaner_menu), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
                actions = {
                    IconButton(onClick = onGaleria) { IconoUi(R.drawable.ic_galeria, stringResource(R.string.escaner_anadir_imagenes)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
    ) { relleno ->
        if (!permiso) {
            Column(
                Modifier.padding(relleno).fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource(if (denegado) R.string.scan_no_permission_denied else R.string.scan_no_permission),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.scan_go_back)) }
            }
            return@Scaffold
        }
        Column(Modifier.padding(relleno).fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val vista = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
                        val futuro = ProcessCameraProvider.getInstance(ctx)
                        futuro.addListener({
                            val proveedor = futuro.get()
                            val selector43 = ResolutionSelector.Builder()
                                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                                .build()
                            val previa = Preview.Builder().setResolutionSelector(selector43).build()
                                .also { it.surfaceProvider = vista.surfaceProvider }
                            val analizador = ImageAnalysis.Builder()
                                .setResolutionSelector(selector43)
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            var ultimo = 0L
                            analizador.setAnalyzer(analisis) { imagen ->
                                val ahora = System.currentTimeMillis()
                                if (ahora - ultimo < ANALISIS_CADA_MS) {
                                    imagen.close()
                                    return@setAnalyzer
                                }
                                ultimo = ahora
                                val (q, a) = runCatching { analizar(imagen) }.getOrDefault(null to null)
                                imagen.close()
                                ContextCompat.getMainExecutor(ctx).execute {
                                    vivo = q
                                    fotograma++
                                    if (a != null) aspecto = a
                                }
                            }
                            val dueno = ctx.buscarDuenoCiclo()
                            proveedor.unbindAll()
                            if (dueno != null) {
                                camara = runCatching {
                                    proveedor.bindToLifecycle(dueno, CameraSelector.DEFAULT_BACK_CAMERA, previa, captura, analizador)
                                }.getOrNull()
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        vista
                    },
                )
                // La hoja, encima de la vista previa: donde la imagen queda
                // encajada (FIT_CENTER) dentro del hueco.
                val acento = MaterialTheme.colorScheme.primary
                Canvas(Modifier.fillMaxSize()) {
                    val q = vivo ?: return@Canvas
                    val hueco = size.width / size.height
                    val (w, h) = if (aspecto > hueco) size.width to size.width / aspecto else size.height * aspecto to size.height
                    val x0 = (size.width - w) / 2
                    val y0 = (size.height - h) / 2
                    val e = q.esquinas.map { Offset(x0 + it.x.toFloat() * w, y0 + it.y.toFloat() * h) }
                    val camino = Path().apply {
                        moveTo(e[0].x, e[0].y)
                        for (k in 1..3) lineTo(e[k].x, e[k].y)
                        close()
                    }
                    val color = if (estable) Color(0xFF4CAF50) else acento
                    drawPath(camino, color.copy(alpha = 0.22f))
                    drawPath(camino, color, style = Stroke(width = 3.dp.toPx()))
                }
                Text(
                    stringResource(if (vivo == null) R.string.escaner_buscando else R.string.escaner_quieto),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                        .background(Color(0x99000000), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
                if (ocupado || capturando) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                }
            }
            Row(
                Modifier.fillMaxWidth().background(Color.Black).padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Izquierda: automático y linterna.
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                    FilterChip(
                        selected = auto,
                        onClick = { auto = !auto },
                        label = { Text(stringResource(R.string.escaner_auto), maxLines = 1, softWrap = false) },
                    )
                    if (camara?.cameraInfo?.hasFlashUnit() == true) {
                        FilterChip(
                            selected = linterna,
                            onClick = {
                                linterna = !linterna
                                camara?.cameraControl?.enableTorch(linterna)
                            },
                            label = { Text(stringResource(R.string.escaner_linterna), maxLines = 1, softWrap = false) },
                        )
                    }
                }
                // El disparador, siempre a mano.
                FilledIconButton(
                    onClick = ::disparar,
                    enabled = !capturando && !ocupado,
                    modifier = Modifier.size(72.dp),
                    shape = CircleShape,
                ) { IconoUi(R.drawable.ic_camara, stringResource(R.string.escaner_disparar), tam = 30.dp) }
                // Derecha: las páginas hechas.
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (paginasHechas > 0) {
                        Button(onClick = onVerPaginas) {
                            Text(stringResource(R.string.escaner_paginas, paginasHechas), maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Un fotograma de la vista previa: el plano Y (la luminancia) reducido a
 * unos 320 píxeles saltando filas y columnas, la hoja buscada ahí y el
 * resultado girado a la orientación de la pantalla. Devuelve la hoja (o
 * null) y la proporción ancho/alto del fotograma ya girado.
 */
private fun analizar(imagen: ImageProxy): Pair<Cuadrilatero?, Float> {
    val plano = imagen.planes[0]
    val buffer = plano.buffer
    val paso = plano.rowStride
    val pixel = plano.pixelStride
    val w = imagen.width
    val h = imagen.height
    val salto = maxOf(1, maxOf(w, h) / Bordes.LADO_TRABAJO)
    val nw = w / salto
    val nh = h / salto
    val luma = IntArray(nw * nh)
    for (y in 0 until nh) {
        val fila = y * salto * paso
        for (x in 0 until nw) luma[y * nw + x] = buffer.get(fila + x * salto * pixel).toInt() and 0xFF
    }
    val rot = imagen.imageInfo.rotationDegrees
    val girado = if (rot % 180 == 0) w.toFloat() / h else h.toFloat() / w
    val q = Bordes.detectarLuma(luma, nw, nh) ?: return null to girado
    var g = q
    repeat(((rot / 90) % 4 + 4) % 4) { g = g.giradoUnCuarto() }
    return g to girado
}

private fun android.content.Context.buscarDuenoCiclo(): androidx.lifecycle.LifecycleOwner? {
    var actual: android.content.Context? = this
    while (actual != null) {
        if (actual is androidx.lifecycle.LifecycleOwner) return actual
        actual = (actual as? android.content.ContextWrapper)?.baseContext
    }
    return null
}

// -------------------------------------------------------------- el recorte

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecorteScreen(
    recorte: RecorteAndroid,
    cuadro: Cuadrilatero,
    alCambiar: (Cuadrilatero) -> Unit,
    alRepetir: () -> Unit,
    alUsar: () -> Unit,
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.escaner_recortar_titulo), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
    ) { relleno ->
        Column(Modifier.padding(relleno).fillMaxSize().padding(12.dp)) {
            Text(
                stringResource(R.string.escaner_recortar_pista),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            EditorEsquinasAndroid(
                imagen = recorte.vista,
                cuadro = cuadro,
                alCambiar = alCambiar,
                modifier = Modifier.fillMaxWidth().weight(1f).background(Color.Black, RoundedCornerShape(12.dp)),
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = alRepetir) {
                    Text(stringResource(if (recorte.deCamara) R.string.escaner_repetir else R.string.escaner_saltar), maxLines = 1, softWrap = false)
                }
                TextButton(onClick = { alCambiar(Cuadrilatero.marco(0.0)) }) {
                    Text(stringResource(R.string.escaner_todo), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = alUsar, enabled = cuadro.convexo()) {
                    Text(stringResource(R.string.escaner_usar), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** La foto con el cuadrilátero y una asa en cada esquina; se arrastra la más cercana al dedo. */
@Composable
private fun EditorEsquinasAndroid(
    imagen: ImageBitmap,
    cuadro: Cuadrilatero,
    alCambiar: (Cuadrilatero) -> Unit,
    modifier: Modifier = Modifier,
) {
    val actual by rememberUpdatedState(cuadro)
    val cambiar by rememberUpdatedState(alCambiar)
    val acento = MaterialTheme.colorScheme.primary
    BoxWithConstraints(modifier.padding(16.dp)) {
        val anchoHueco = constraints.maxWidth.toFloat()
        val altoHueco = constraints.maxHeight.toFloat()
        val escala = minOf(anchoHueco / imagen.width, altoHueco / imagen.height)
        val w = imagen.width * escala
        val h = imagen.height * escala
        val x0 = (anchoHueco - w) / 2
        val y0 = (altoHueco - h) / 2
        var arrastrando by remember { mutableStateOf(-1) }
        Canvas(
            Modifier.fillMaxSize().pointerInput(imagen) {
                detectDragGestures(
                    onDragStart = { p ->
                        val esquinas = actual.esquinas.map { Offset(x0 + it.x.toFloat() * w, y0 + it.y.toFloat() * h) }
                        val (i, d) = esquinas.mapIndexed { i, e -> i to hypot(e.x - p.x, e.y - p.y) }.minBy { it.second }
                        arrastrando = if (d < 56.dp.toPx()) i else -1
                    },
                    onDragEnd = { arrastrando = -1 },
                    onDragCancel = { arrastrando = -1 },
                    onDrag = { cambio, delta ->
                        cambio.consume()
                        val i = arrastrando
                        if (i >= 0) {
                            val e = actual.esquinas[i]
                            cambiar(actual.con(i, Punto((e.x + delta.x / w).coerceIn(0.0, 1.0), (e.y + delta.y / h).coerceIn(0.0, 1.0))))
                        }
                    },
                )
            },
        ) {
            drawImage(
                imagen,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(imagen.width, imagen.height),
                dstOffset = IntOffset(x0.toInt(), y0.toInt()),
                dstSize = IntSize(w.toInt(), h.toInt()),
            )
            val e = cuadro.esquinas.map { Offset(x0 + it.x.toFloat() * w, y0 + it.y.toFloat() * h) }
            val camino = Path().apply {
                moveTo(e[0].x, e[0].y)
                for (k in 1..3) lineTo(e[k].x, e[k].y)
                close()
            }
            drawPath(camino, acento.copy(alpha = 0.18f))
            drawPath(camino, acento, style = Stroke(width = 2.5.dp.toPx()))
            e.forEachIndexed { i, p ->
                val radio = (if (i == arrastrando) 16 else 13).dp.toPx()
                drawCircle(Color.White, radius = radio, center = p)
                drawCircle(acento, radius = radio, center = p, style = Stroke(3.dp.toPx()))
            }
        }
    }
}

// -------------------------------------------------------------- las páginas

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaginasScreen(
    paginas: PaginasEscaneadas,
    lista: MutableList<PaginaEnLista>,
    trabajando: Boolean,
    filtro: FiltroEscaner,
    alFiltro: (FiltroEscaner) -> Unit,
    nombre: String,
    alNombre: (String) -> Unit,
    aviso: String?,
    alAnadirCamara: () -> Unit,
    alAnadirImagenes: () -> Unit,
    alCerrar: () -> Unit,
    alEnviar: () -> Unit,
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.escaner_menu), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.escaner_paginas, lista.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = alCerrar) { IconoUi(R.drawable.ic_cerrar, stringResource(R.string.cd_close)) } },
                actions = { if (trabajando) CircularProgressIndicator(Modifier.size(22.dp).padding(end = 4.dp), strokeWidth = 2.dp) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
    ) { relleno ->
        Column(Modifier.padding(relleno).fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (lista.isEmpty()) {
                    Text(
                        stringResource(R.string.escaner_sin_paginas),
                        modifier = Modifier.align(Alignment.Center),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyVerticalGrid(columns = GridCells.Adaptive(140.dp), modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(lista, key = { _, p -> p.pagina.id }) { i, p ->
                            TarjetaPaginaAndroid(
                                paginas = paginas,
                                pagina = p,
                                indice = i,
                                total = lista.size,
                                filtro = filtro,
                                alGirar = { lista[i] = PaginaEnLista(p.pagina, (p.giro + 1) % 4) },
                                alQuitar = {
                                    lista.removeAt(i)
                                    paginas.quitar(p.pagina)
                                },
                                alMover = { destino -> lista.add(destino, lista.removeAt(i)) },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    FiltroEscaner.COLOR to R.string.escaner_filtro_color,
                    FiltroEscaner.GRISES to R.string.escaner_filtro_grises,
                    FiltroEscaner.DOCUMENTO to R.string.escaner_filtro_documento,
                ).forEach { (f, texto) ->
                    FilterChip(selected = filtro == f, onClick = { alFiltro(f) }, label = { Text(stringResource(texto), maxLines = 1) })
                }
            }
            OutlinedTextField(
                value = nombre,
                onValueChange = { alNombre(it.take(120)) },
                label = { Text(stringResource(R.string.escaner_nombre)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                aviso ?: stringResource(R.string.escaner_privado),
                style = MaterialTheme.typography.bodySmall,
                color = if (aviso != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp),
            )
            // Con la letra grande no cabe todo en una fila (fallo 91): añadir
            // arriba y «Enviar» en su propia línea a la derecha.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = alAnadirCamara, enabled = lista.size < EscanerPdf.MAX_PAGINAS, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.escaner_anadir), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClick = alAnadirImagenes, enabled = lista.size < EscanerPdf.MAX_PAGINAS, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.escaner_anadir_imagenes), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                Button(onClick = alEnviar, enabled = lista.isNotEmpty() && !trabajando) {
                    Text(stringResource(R.string.escaner_enviar), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun TarjetaPaginaAndroid(
    paginas: PaginasEscaneadas,
    pagina: PaginaEnLista,
    indice: Int,
    total: Int,
    filtro: FiltroEscaner,
    alGirar: () -> Unit,
    alQuitar: () -> Unit,
    alMover: (Int) -> Unit,
) {
    val miniatura by produceState<ImageBitmap?>(null, pagina.pagina.id, pagina.giro, filtro) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                paginas.miniatura(pagina.pagina, filtro, pagina.giro, CodecAndroid)?.let { CodecAndroid.aBitmap(it).asImageBitmap() }
            }.getOrNull()
        }
    }
    Column(
        Modifier.padding(5.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.707f).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(6.dp))) {
            val m = miniatura
            if (m != null) {
                Image(m, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                CircularProgressIndicator(Modifier.size(20.dp).align(Alignment.Center), strokeWidth = 2.dp)
            }
        }
        Text(
            stringResource(R.string.escaner_pagina, indice + 1),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { alMover(indice - 1) }, enabled = indice > 0, modifier = Modifier.size(32.dp)) {
                IconoUi(R.drawable.ic_atras, stringResource(R.string.escaner_antes), tam = 16.dp)
            }
            IconButton(onClick = alGirar, modifier = Modifier.size(32.dp)) {
                IconoUi(R.drawable.ic_girar, stringResource(R.string.escaner_girar), tam = 18.dp)
            }
            IconButton(onClick = alQuitar, modifier = Modifier.size(32.dp)) {
                IconoUi(R.drawable.ic_borrar, stringResource(R.string.escaner_quitar), tam = 18.dp)
            }
            IconButton(onClick = { alMover(indice + 1) }, enabled = indice < total - 1, modifier = Modifier.size(32.dp).rotate(180f)) {
                IconoUi(R.drawable.ic_atras, stringResource(R.string.escaner_despues), tam = 16.dp)
            }
        }
    }
}
