package es.secureaudit.privchat.ui

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import es.secureaudit.privchat.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executors

/**
 * Escáner de invitaciones por QR.
 *
 * Decodifica con ZXing sobre los fotogramas de CameraX, no con ML Kit: ML Kit
 * arrastra Google Play Services, y meter una dependencia de Google en la ruta
 * del primer contacto de una app cuyo objetivo es no tener servidores sería
 * contradecir el diseño entero. ZXing es una librería local, sin red.
 *
 * Los fotogramas no se guardan en ningún sitio: se analizan y se descartan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanQrScreen(
    onScanned: (String) -> Unit,
    onCancel: () -> Unit,
    /**
     * La misma cámara sirve para añadir a alguien y para verificarlo, pero no
     * son lo mismo y el usuario tiene que saber cuál está haciendo: por eso el
     * texto entra por parámetro en vez de estar fijo.
     */
    title: String? = null,
    hint: String? = null,
) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var denied by remember { mutableStateOf(false) }
    // Desde la 2.0 todo QR de PrivChat cabe en un solo codigo (la invitacion
    // 1:1 va compacta: docs/diseno-firmas-postcuanticas.md §4.2). El cerrojo
    // sigue aqui, fuera de la camara, para que un segundo fotograma del mismo
    // codigo no entregue dos veces.
    var yaEntregado by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        denied = !granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(title ?: stringResource(R.string.scan_title)) },
                navigationIcon = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            Modifier.padding(innerPadding).fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (hasPermission) {
                CameraPreview(
                    onQrDetected = { texto ->
                        if (yaEntregado) return@CameraPreview
                        yaEntregado = true
                        onScanned(texto)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .background(Color.Black, RoundedCornerShape(16.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    hint ?: stringResource(R.string.scan_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            } else {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = if (denied) {
                            stringResource(R.string.scan_no_permission_denied)
                        } else {
                            stringResource(R.string.scan_no_permission)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.scan_go_back)) }
                }
            }
        }
    }
}

@Composable
private fun CameraPreview(onQrDetected: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = remember(context) { context.findLifecycleOwner() }
    val executor = remember { Executors.newSingleThreadExecutor() }
    // Un QR se detecta muchas veces por segundo: sin esto, un solo escaneo
    // dispararia decenas de "anadir contacto".

    DisposableEffect(Unit) {
        onDispose {
            executor.shutdown()
            ProcessCameraProvider.getInstance(context).get().unbindAll()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            val previewView = PreviewView(viewContext).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
            val providerFuture = ProcessCameraProvider.getInstance(viewContext)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    // Sin esto CameraX analiza a 640x480, y esa es la unica
                    // resolucion que importa: el QR se lee del plano de
                    // luminancia del analisis, no de la vista previa.
                    //
                    // 1080 y no 720. Con PQXDH la invitacion son 155 modulos, y
                    // el calculo hay que hacerlo con el encuadre que la gente
                    // hace de verdad, no con el ideal:
                    //
                    //   llenando el fotograma   720p: 4,29   1080p: 6,43
                    //   llenando el 60%         720p: 2,57   1080p: 3,86
                    //
                    // Por debajo de ~3 px por modulo no hay decodificador
                    // fiable. A 720p con un encuadre normal se cae por debajo —
                    // comprobado en hardware real: el QR del otro dispositivo no
                    // se reconocia. La primera medida uso el mejor caso y se
                    // quedo corta.
                    //
                    // KEEP_ONLY_LATEST se encarga del coste: si un fotograma
                    // mayor tarda mas en analizarse, se descartan los de en
                    // medio en vez de acumular retraso.
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(1920, 1080),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                ),
                            )
                            .build(),
                    )
                    .build()
                analysis.setAnalyzer(executor, QrAnalyzer { text ->
                    previewView.post { onQrDetected(text) }
                })
                provider.unbindAll()
                if (lifecycleOwner != null) {
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                }
            }, ContextCompat.getMainExecutor(viewContext))
            previewView
        },
    )
}

private class QrAnalyzer(private val onQr: (String) -> Unit) : ImageAnalysis.Analyzer {

    private val decoder = QrLuminanceDecoder()

    override fun analyze(image: ImageProxy) {
        try {
            // Solo el plano Y del YUV: la luminancia es lo unico que necesita
            // el decodificador, y evita convertir a RGB en cada fotograma.
            val plane = image.planes[0]
            val buffer = plane.buffer
            val data = ByteArray(buffer.remaining()).also { buffer.get(it) }
            decoder.decode(data, image.width, image.height, plane.rowStride)?.let(onQr)
        } finally {
            image.close()
        }
    }
}

/**
 * El LifecycleOwner al que atar la camara. Se busca desenvolviendo el
 * Context en vez de usar androidx.lifecycle.compose, para no anadir otra
 * dependencia solo por esto.
 */
private fun Context.findLifecycleOwner(): LifecycleOwner? {
    var current: Context? = this
    while (current != null) {
        if (current is LifecycleOwner) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}
