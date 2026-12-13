package es.secureaudit.privchat.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileDescriptorOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.video.conCodecsAcotados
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.LifecycleOwner
import es.secureaudit.privchat.Mp4
import es.secureaudit.privchat.R
import es.secureaudit.privchat.Videos
import java.io.FileDescriptor
import java.io.FileInputStream

private const val TAG = "GrabarVideo"

/**
 * Grabación de un videomensaje sin que el claro toque el disco.
 *
 * El problema que esta pantalla resuelve: un MP4 necesita un descriptor **con
 * búsqueda** —el muxer vuelve atrás a escribir el `moov` al terminar—, así que
 * ni MediaRecorder ni el Recorder de CameraX aceptan un flujo en memoria como
 * el ADTS de las notas de voz. La salida clásica sería un fichero temporal, es
 * decir, un vídeo en claro en disco: justo lo que la app promete no hacer.
 *
 * La solución es `memfd_create` (API 30+; minSdk es 33): un fichero anónimo
 * que vive **en RAM**, con búsqueda, sin ruta en ningún sistema de ficheros y
 * que muere con sus descriptores. CameraX escribe ahí su MP4 completo; al
 * terminar se leen los bytes, se cierran los descriptores y el contenido
 * desaparece. Del sensor a la memoria, de la memoria al cifrado.
 *
 * Los límites de tamaño y duración van en las opciones de salida: los aplica
 * la propia grabadora, que corta sola con el vídeo **válido** (el `Finalize`
 * llega con `ERROR_FILE_SIZE_LIMIT_REACHED` o `ERROR_DURATION_LIMIT_REACHED`
 * pero con salida usable). Así el clip nunca puede pasarse del tope de
 * adjunto por una carrera entre la UI y el codificador.
 *
 * Tres cosas que un teléfono de verdad enseñó (fallo 81, 2.9.2): el tope de
 * bytes de la grabadora cuenta solo las muestras codificadas, y el muxer de
 * media3 que usa CameraX 1.6 añade 400 KB de relleno al MP4 ([Mp4.sinRelleno]
 * lo quita al terminar); Android 12+ sube por su cuenta un bitrate de vídeo
 * que le parece bajo, salvo en CBR (`conCodecsAcotados`); y el audio iba al
 * bitrate del perfil del fabricante (ahora [Videos.BITRATE_AUDIO]). Con eso,
 * el bitrate que se pide es el que sale y [Videos.bitrateQueCabe] hace que el
 * corte normal sea por tiempo, no por bytes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrabarVideoScreen(
    /** El MP4 completo, tal cual salió del muxer. */
    onVideo: (ByteArray) -> Unit,
    onCancel: () -> Unit,
    /**
     * Cámara frontal al abrir. Lo pide «responder con vídeo»
     * (docs/diseno-videollamadas.md §7.5): la respuesta a un videomensaje
     * suele ser una cara, y ahorrar el toque de girar la cámara es parte del
     * ritmo que esa función viene a dar.
     */
    frontalInicial: Boolean = false,
    /**
     * Los limites de la grabadora (2.9.0): por defecto los del videomensaje;
     * una historia pasa los suyos ([es.secureaudit.p2pmsg.protocol.Reels]:
     * 15 s, 480 kbit/s y un fichero que cabe en un fragmento). Los aplica la
     * propia grabadora, como siempre, y el titulo y la pista lo dicen.
     */
    limiteMs: Long = Videos.LIMITE_MS,
    limiteBytes: Long = Videos.LIMITE_BYTES,
    bitrate: Int = Videos.BITRATE_VIDEO,
    titulo: Int = R.string.attach_video,
    pista: Int = R.string.video_hint,
    textoParar: Int = R.string.chat_send,
) {
    val context = LocalContext.current

    fun tienePermisos() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    var hasPermissions by remember { mutableStateOf(tienePermisos()) }
    var denied by remember { mutableStateOf(false) }
    var frontal by remember { mutableStateOf(frontalInicial) }
    var segundos by remember { mutableIntStateOf(0) }
    var fallo by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { resultado ->
        hasPermissions = resultado.values.all { it }
        denied = !hasPermissions
    }

    LaunchedEffect(Unit) {
        if (!hasPermissions) {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    val recorder = remember {
        Recorder.Builder()
            // SD y ~900 kbps: es lo que hace que un minuto quepa en el tope de
            // 8 MB del adjunto. Ver Videos en Multimedia.kt.
            .setQualitySelector(
                QualitySelector.from(Quality.SD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)),
            )
            .setTargetVideoEncodingBitRate(Videos.bitrateQueCabe(bitrate, limiteMs, limiteBytes))
            .conCodecsAcotados(Videos.BITRATE_AUDIO)
            .build()
    }
    val videoCapture = remember { VideoCapture.withOutput(recorder) }
    /** La grabación en curso y sus descriptores; null si no se está grabando. */
    var enCurso by remember { mutableStateOf<GrabacionEnMemoria?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            // Salir de la pantalla a media grabación descarta el clip: se
            // avisa a la grabadora y los descriptores se cierran en Finalize.
            enCurso?.descartar()
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
        }
    }

    // El permiso se comprueba en tienePermisos(); el lint no sigue esa pista.
    @SuppressLint("MissingPermission")
    fun empezar() {
        if (enCurso != null) return
        val grabacion = GrabacionEnMemoria()
        try {
            val opciones = FileDescriptorOutputOptions.Builder(grabacion.pfd)
                .setFileSizeLimit(limiteBytes)
                .setDurationLimitMillis(limiteMs)
                .build()
            grabacion.recording = recorder
                .prepareRecording(context, opciones)
                .withAudioEnabled()
                .start(ContextCompat.getMainExecutor(context)) { evento ->
                    when (evento) {
                        is VideoRecordEvent.Status ->
                            segundos = (evento.recordingStats.recordedDurationNanos / 1_000_000_000L).toInt()

                        is VideoRecordEvent.Finalize -> {
                            enCurso = null
                            segundos = 0
                            val bytes = grabacion.terminar(evento)
                            if (bytes != null && bytes.isNotEmpty()) {
                                onVideo(bytes)
                            } else if (!grabacion.descartado) {
                                fallo = true
                            }
                        }

                        else -> Unit
                    }
                }
            enCurso = grabacion
            fallo = false
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo empezar a grabar", e)
            grabacion.cerrar()
            fallo = true
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(titulo)) },
                navigationIcon = {
                    TextButton(onClick = {
                        enCurso?.descartar()
                        onCancel()
                    }) { Text(stringResource(R.string.cancel)) }
                },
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
            if (hasPermissions) {
                key(frontal) {
                    VistaCamaraVideo(
                        frontal = frontal,
                        videoCapture = videoCapture,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(Color.Black, RoundedCornerShape(16.dp)),
                    )
                }
                Spacer(Modifier.height(12.dp))
                if (fallo) {
                    Text(
                        stringResource(R.string.video_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (enCurso != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.error, CircleShape))
                        Spacer(Modifier.size(8.dp))
                        val topeSeg = (limiteMs / 1000).toInt()
                        Text(
                            "%d:%02d / %d:%02d".format(segundos / 60, segundos % 60, topeSeg / 60, topeSeg % 60),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    Text(
                        stringResource(pista),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Cambiar de cámara reharía el enlace y cortaría el clip:
                    // solo antes de empezar.
                    TextButton(onClick = { frontal = !frontal }, enabled = enCurso == null) {
                        IconoUi(R.drawable.ic_cambiar_camara, stringResource(R.string.cd_switch_camera), tam = 24.dp)
                    }
                    if (enCurso == null) {
                        Button(onClick = ::empezar) {
                            IconoUi(R.drawable.ic_grabar, stringResource(R.string.cd_record_video), tam = 26.dp)
                        }
                    } else {
                        // Parar es enviar: el Finalize entrega los bytes.
                        Button(onClick = { enCurso?.recording?.stop() }) {
                            Text(stringResource(textoParar))
                        }
                    }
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
                            stringResource(R.string.video_no_permission)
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

/**
 * El memfd de una grabación y su ciclo de vida completo.
 *
 * Dos descriptores sobre el mismo fichero en RAM: `fd` para leerlo al final y
 * `pfd` (un dup) para que escriba CameraX. Se cierran los dos en [terminar] o
 * [cerrar]; con ambos cerrados el contenido deja de existir.
 */
private class GrabacionEnMemoria {
    val fd: FileDescriptor = Os.memfd_create("privchat-video", 0)
    val pfd: ParcelFileDescriptor = ParcelFileDescriptor.dup(fd)
    var recording: Recording? = null

    /** true si el usuario canceló: el Finalize entonces solo limpia. */
    @Volatile
    var descartado = false
        private set

    fun descartar() {
        descartado = true
        recording?.stop()
    }

    /**
     * Lee el MP4 del memfd si la grabación acabó bien. Los cortes por límite
     * de tamaño o duración cuentan como bien: la grabadora cierra el fichero
     * en un estado válido antes de avisar.
     */
    fun terminar(evento: VideoRecordEvent.Finalize): ByteArray? {
        try {
            if (descartado) return null
            val valido = !evento.hasError() ||
                evento.error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED ||
                evento.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
            if (!valido) {
                Log.w(TAG, "Grabacion fallida: error ${evento.error}", evento.cause)
                return null
            }
            Os.lseek(fd, 0, OsConstants.SEEK_SET)
            // use{} cierra el stream y con él fd; pfd se cierra en cerrar().
            val crudo = FileInputStream(fd).use { it.readBytes() }
            // El muxer deja 400 KB de relleno por delante del mdat (fallo 81):
            // fuera, antes de que cuenten contra el tope del adjunto.
            val limpio = Mp4.sinRelleno(crudo)
            Log.i(TAG, "Grabacion terminada: ${crudo.size} B, sin relleno ${limpio.size} B")
            return limpio
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo leer el video de memoria", e)
            return null
        } finally {
            cerrar()
        }
    }

    fun cerrar() {
        runCatching { pfd.close() }
        runCatching { Os.close(fd) }
    }
}

@Composable
private fun VistaCamaraVideo(
    frontal: Boolean,
    videoCapture: VideoCapture<Recorder>,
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
                val lifecycleOwner = viewContext.buscarLifecycleOwnerVideo()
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
                        videoCapture,
                    )
                }
            }, ContextCompat.getMainExecutor(viewContext))
            previewView
        },
    )
}

private fun Context.buscarLifecycleOwnerVideo(): LifecycleOwner? {
    var current: Context? = this
    while (current != null) {
        if (current is LifecycleOwner) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}
