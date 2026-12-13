package es.secureaudit.privchat.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import es.secureaudit.privchat.R
import java.util.concurrent.Executors

/**
 * Cámara para hacer una foto y mandarla al chat, sin pasar por la galería.
 *
 * La captura es **en memoria** (ImageProxy, no fichero): la foto no existe en
 * la galería del sistema ni en ningún fichero en claro — va del sensor a los
 * bytes, y de ahí al recompresor que le quita metadatos y al cifrado. Es la
 * diferencia con delegar en la app de cámara del sistema, que habría escrito
 * el JPEG donde hubiera querido.
 *
 * La estructura calca [ScanQrScreen], que ya resolvió permiso y ciclo de vida
 * de CameraX; aquí el caso de uso es ImageCapture en vez de ImageAnalysis.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CapturaFotoScreen(
    /** Bytes JPEG tal como salen del sensor y grados de rotación pendientes. */
    onFoto: (ByteArray, Int) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var denied by remember { mutableStateOf(false) }
    var frontal by remember { mutableStateOf(false) }
    /** Cerrojo del disparador: una pulsación, una foto. */
    var capturando by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        denied = !granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    val executor = remember { Executors.newSingleThreadExecutor() }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }

    DisposableEffect(Unit) {
        onDispose {
            executor.shutdown()
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.capture_title)) },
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
                // key(frontal): cambiar de cámara rehace la vista y el enlace
                // al ciclo de vida con el selector nuevo.
                key(frontal) {
                    VistaCamara(
                        frontal = frontal,
                        imageCapture = imageCapture,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(Color.Black, RoundedCornerShape(16.dp)),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { frontal = !frontal }) {
                        IconoUi(R.drawable.ic_cambiar_camara, stringResource(R.string.cd_switch_camera), tam = 24.dp)
                    }
                    Button(
                        enabled = !capturando,
                        onClick = {
                            capturando = true
                            imageCapture.takePicture(
                                executor,
                                object : ImageCapture.OnImageCapturedCallback() {
                                    override fun onCaptureSuccess(image: ImageProxy) {
                                        val buffer = image.planes[0].buffer
                                        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
                                        val rotacion = image.imageInfo.rotationDegrees
                                        image.close()
                                        onFoto(bytes, rotacion)
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        capturando = false
                                    }
                                },
                            )
                        },
                    ) { IconoUi(R.drawable.ic_camara, stringResource(R.string.cd_take_photo), tam = 26.dp) }
                    // Hueco simétrico para que el disparador quede centrado.
                    TextButton(onClick = {}, enabled = false) { Text(" ", fontSize = 22.sp) }
                }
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
private fun VistaCamara(
    frontal: Boolean,
    imageCapture: ImageCapture,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            val previewView = PreviewView(viewContext).apply {
                scaleType = PreviewView.ScaleType.FIT_CENTER
            }
            val providerFuture = ProcessCameraProvider.getInstance(viewContext)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val lifecycleOwner = viewContext.buscarLifecycleOwner()
                provider.unbindAll()
                if (lifecycleOwner != null) {
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        if (frontal) {
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        } else {
                            CameraSelector.DEFAULT_BACK_CAMERA
                        },
                        preview,
                        imageCapture,
                    )
                }
            }, ContextCompat.getMainExecutor(viewContext))
            previewView
        },
    )
}

/** Como el findLifecycleOwner de ScanQrScreen, que es privado de aquel fichero. */
private fun android.content.Context.buscarLifecycleOwner(): androidx.lifecycle.LifecycleOwner? {
    var current: android.content.Context? = this
    while (current != null) {
        if (current is androidx.lifecycle.LifecycleOwner) return current
        current = (current as? android.content.ContextWrapper)?.baseContext
    }
    return null
}
