package es.secureaudit.privchat

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import es.secureaudit.privchat.llamada.EncuadreVideo
import es.secureaudit.privchat.llamada.MediosVideo
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Cámara y pantalla de una videollamada en Android (docs/diseno-videollamadas.md §15.7).
 *
 * - **Cámara**: CameraX con dos casos a la vez, la vista previa (la imagen
 *   propia, en la `PreviewView` que ponga la pantalla con [vistaPrevia]) y el
 *   análisis de imagen en YUV a ~320×240, que alimenta un codificador **H.264
 *   Baseline por hardware** (`MediaCodec`) a 15 fps, ~140 kbit/s de tasa
 *   constante y un clave cada 2 s. Al clave se le pone delante el SPS/PPS, para
 *   que el otro pueda empezar por cualquiera. El giro de la cámara viaja con
 *   cada fotograma y quien recibe endereza la imagen.
 * - **Pantalla**: un decodificador H.264 de `MediaCodec` que pinta en la
 *   `Surface` que ponga la pantalla ([superficieRemota]); el codificador y el
 *   decodificador del sistema corren en el proceso aislado de medios de
 *   Android, que es lo que acota R6 aquí.
 *
 * La cámara funciona con la app delante: sin el tipo `camera` en el servicio,
 * Android la corta si la app pasa a segundo plano (la voz sigue, §15.5).
 */
class MediosVideoAndroid(private val context: Context) : MediosVideo {
    private companion object {
        const val TAG = "PrivChatVideo"
        const val ANCHO = 320
        const val ALTO = 240
        const val FPS = 15
        const val TASA = 140_000
        const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
    }

    private val principal = Handler(Looper.getMainLooper())
    private val ciclo = object : LifecycleOwner {
        val registro = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registro
    }
    private val analisis = Executors.newSingleThreadExecutor()

    @Volatile private var alFotograma: ((ByteArray, Boolean, Int) -> Unit)? = null
    @Volatile private var codificador: MediaCodec? = null
    /**
     * El codificador se usa desde el hilo de la cámara (copiar el fotograma en
     * su búfer de entrada), desde el de su salida y desde el que cuelga
     * (soltarlo). Sin este cerrojo, colgar a mitad de una copia escribía en
     * memoria ya liberada y el proceso caía con SIGSEGV en `copiarPlano`
     * (visto el 08-11 al colgar desde Android; Kotlin no puede atraparlo).
     */
    private val cerrojoCodificador = Any()
    @Volatile private var csd: ByteArray? = null
    @Volatile private var ultimoPtsUs = 0L
    @Volatile private var giroCamara = 0
    @Volatile private var vivo = true
    private var preview: Preview? = null
    private var analizador: ImageAnalysis? = null
    /** Cámara delantera (por defecto) o trasera. */
    @Volatile var frontal = true
        private set

    /** La `PreviewView.surfaceProvider` de la imagen propia (la pone la pantalla). */
    var vistaPrevia: Preview.SurfaceProvider? = null
        set(valor) {
            field = valor
            principal.post { preview?.setSurfaceProvider(valor) }
        }

    /** El giro con el que llega la imagen del otro (para enderezarla al pintar). */
    @Volatile var giroRemoto = 0
        private set
    @Volatile var alGiroRemoto: ((Int) -> Unit)? = null

    // ---------------- Cámara y codificador ----------------

    override fun empezarCamara(alFotograma: (datos: ByteArray, clave: Boolean, giro: Int) -> Unit) {
        this.alFotograma = alFotograma
        principal.post {
            runCatching {
                val proveedor = ProcessCameraProvider.getInstance(context).get()
                val selector = ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(Size(ANCHO, ALTO), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                    .build()
                val p = Preview.Builder().build().also { it.setSurfaceProvider(vistaPrevia) }
                val a = ImageAnalysis.Builder()
                    .setResolutionSelector(selector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()
                a.setAnalyzer(analisis) { img -> runCatching { codificar(img) }.onFailure { Log.w(TAG, "Fotograma no codificado", it) }; img.close() }
                ciclo.registro.currentState = Lifecycle.State.RESUMED
                preview = p
                analizador = a
                enlazar()
            }.onFailure { Log.w(TAG, "La cámara no arranca", it) }
        }
    }

    /** Une la vista previa y el análisis a la cámara elegida (en el hilo principal). */
    private fun enlazar() {
        val p = preview ?: return
        val a = analizador ?: return
        val proveedor = ProcessCameraProvider.getInstance(context).get()
        proveedor.unbindAll()
        proveedor.bindToLifecycle(
            ciclo, if (frontal) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, p, a,
        )
    }

    /** Delantera ↔ trasera, sin cortar la llamada; el otro recibe un clave nuevo. */
    fun cambiarCamara() {
        frontal = !frontal
        principal.post { runCatching { enlazar() }.onFailure { Log.w(TAG, "No hay otra cámara", it); frontal = !frontal } }
        pedirClave()
    }

    private fun codificar(img: ImageProxy) {
        val ptsUs = img.imageInfo.timestamp / 1000
        // 15 fps: lo que llegue antes de tiempo se salta.
        if (ptsUs - ultimoPtsUs < 1_000_000L / FPS - 5_000) return
        ultimoPtsUs = ptsUs
        giroCamara = img.imageInfo.rotationDegrees
        synchronized(cerrojoCodificador) {
            // Un fotograma que llega después de colgar no crea otro codificador.
            if (alFotograma == null || !vivo) return
            val c = codificador ?: crearCodificador(img.width, img.height) ?: return
            val i = c.dequeueInputBuffer(0)
            if (i < 0) return
            val destino = c.getInputImage(i) ?: return
            for (k in 0 until 3) {
                val o = img.planes[k]
                val d = destino.planes[k]
                val w = if (k == 0) img.width else img.width / 2
                val h = if (k == 0) img.height else img.height / 2
                copiarPlano(o.buffer, o.rowStride, o.pixelStride, d.buffer, d.rowStride, d.pixelStride, w, h)
            }
            c.queueInputBuffer(i, 0, img.width * img.height * 3 / 2, ptsUs, 0)
        }
    }

    private fun copiarPlano(src: ByteBuffer, srcFila: Int, srcPaso: Int, dst: ByteBuffer, dstFila: Int, dstPaso: Int, w: Int, h: Int) {
        for (y in 0 until h) {
            for (x in 0 until w) {
                val si = y * srcFila + x * srcPaso
                val di = y * dstFila + x * dstPaso
                if (si < src.limit() && di < dst.limit()) dst.put(di, src.get(si))
            }
        }
    }

    private fun crearCodificador(w: Int, h: Int): MediaCodec? = runCatching {
        val f = MediaFormat.createVideoFormat(MIME, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, TASA)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
        }
        val c = MediaCodec.createEncoderByType(MIME)
        runCatching { c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }.getOrElse {
            // Algún codificador no acepta CBR: entonces la tasa por defecto (el
            // cable sigue siendo de tamaño fijo, que es lo que importa).
            f.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
        c.start()
        codificador = c
        thread(name = "privchat-video-salida", isDaemon = true) { sacarCodificados(c) }
        c
    }.onFailure { Log.w(TAG, "Sin codificador H.264", it) }.getOrNull()

    private fun sacarCodificados(c: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (vivo && codificador === c) {
            val o = runCatching { c.dequeueOutputBuffer(info, 50_000) }.getOrElse { return }
            if (o < 0) continue
            // Leer el búfer de salida con el codificador ya suelto también sería memoria liberada.
            val datos = synchronized(cerrojoCodificador) {
                if (codificador !== c) return
                val buf = c.getOutputBuffer(o)
                ByteArray(info.size).also { buf?.position(info.offset); buf?.get(it) }.also { c.releaseOutputBuffer(o, false) }
            }
            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                csd = datos
                continue
            }
            val clave = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
            val salida = if (clave) (csd ?: ByteArray(0)) + datos else datos
            runCatching { alFotograma?.invoke(salida, clave, giroCamara) }
        }
    }

    override fun pedirClave() {
        runCatching { codificador?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) }
    }

    override fun pararCamara() {
        alFotograma = null
        principal.post {
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
            ciclo.registro.currentState = Lifecycle.State.CREATED
            preview = null
            analizador = null
        }
        synchronized(cerrojoCodificador) {
            val c = codificador
            codificador = null
            runCatching { c?.stop(); c?.release() }
        }
        csd = null
    }

    // ---------------- Decodificador ----------------

    private val entrantes = LinkedBlockingQueue<EncuadreVideo.Fotograma>(60)
    @Volatile private var superficie: Surface? = null
    @Volatile private var decodificador: MediaCodec? = null
    private var hiloDecodificador: Thread? = null

    /**
     * El descodificador solo se toca con este cerrojo: al girar, la pantalla quita la superficie y lo para desde su hilo
     * mientras el de entrada escribe en uno de sus búferes; sin cerrojo, `put` escribía en memoria ya soltada (SIGSEGV,
     * la misma carrera que la sala, 30-11).
     */
    private val cerrojoDecodificador = Any()

    /** Llegó un fotograma que no es clave sin descodificador: hay que pedirle uno al otro (lo lee el gestor). */
    @Volatile private var faltaClave = false

    override fun necesitaClaveLeida(): Boolean = faltaClave.also { if (it) faltaClave = false }

    /** La superficie donde se pinta al otro (la pone la pantalla; null al quitarla). */
    fun superficieRemota(s: Surface?) {
        synchronized(cerrojoDecodificador) {
            superficie = s
            val d = decodificador
            decodificador = null
            runCatching { d?.stop(); d?.release() }
        }
    }

    override fun pintar(f: EncuadreVideo.Fotograma) {
        if (f.giro != giroRemoto) {
            giroRemoto = f.giro
            alGiroRemoto?.invoke(f.giro)
        }
        if (!entrantes.offer(f)) {
            entrantes.clear()
            entrantes.offer(f)
        }
        if (hiloDecodificador == null) hiloDecodificador = thread(name = "privchat-video-entrada", isDaemon = true) { bucleDecodificar() }
    }

    private fun bucleDecodificar() {
        val info = MediaCodec.BufferInfo()
        var pts = 0L
        while (vivo) {
            val f = entrantes.poll(200, TimeUnit.MILLISECONDS) ?: continue
            pts = synchronized(cerrojoDecodificador) { meter(f, info, pts) }
        }
    }

    /** Un fotograma al descodificador (abriéndolo si hace falta); devuelve el pts que sigue. Con [cerrojoDecodificador]. */
    private fun meter(f: EncuadreVideo.Fotograma, info: MediaCodec.BufferInfo, ptsAntes: Long): Long {
        var pts = ptsAntes
        val s = superficie ?: return pts
        var d = decodificador
        if (d == null) {
            // Se empieza por un clave (lleva el SPS/PPS delante): sin él, se pide uno en vez de esperar al periódico.
            if (!f.clave) {
                faltaClave = true
                return pts
            }
            d = runCatching {
                MediaCodec.createDecoderByType(MIME).apply {
                    configure(MediaFormat.createVideoFormat(MIME, ANCHO, ALTO), s, null, 0)
                    start()
                }
            }.onFailure { Log.w(TAG, "Sin decodificador H.264", it) }.getOrNull() ?: return pts
            decodificador = d
        }
        runCatching {
            val i = d.dequeueInputBuffer(20_000)
            if (i >= 0) {
                val b = d.getInputBuffer(i)!!
                b.clear()
                b.put(f.datos, 0, minOf(f.datos.size, b.capacity()))
                pts += 1_000_000L / FPS
                d.queueInputBuffer(i, 0, minOf(f.datos.size, b.capacity()), pts, if (f.clave) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            }
            var o = d.dequeueOutputBuffer(info, 0)
            while (o >= 0) {
                d.releaseOutputBuffer(o, true)
                o = d.dequeueOutputBuffer(info, 0)
            }
        }.onFailure {
            Log.w(TAG, "Decodificador caído; se espera al siguiente clave", it)
            runCatching { d.release() }
            decodificador = null
        }
        return pts
    }

    override fun parar() {
        vivo = false
        pararCamara()
        superficieRemota(null)
        entrantes.clear()
        analisis.shutdown()
    }
}
