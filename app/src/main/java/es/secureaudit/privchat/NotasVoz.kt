package es.secureaudit.privchat

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaRecorder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Grabadora de notas de voz que no toca el disco.
 *
 * El camino es AudioRecord → MediaCodec (Opus) → páginas Ogg acumuladas en
 * memoria, y esa arquitectura es una decisión de seguridad, no de estilo:
 * MediaRecorder y MediaMuxer exigen un fichero de salida —una nota de voz en
 * claro en disco, justo lo que toda la app evita—, y Ogg es un formato de
 * flujo que se escribe página a página en un buffer (ver [MuxerOgg]).
 *
 * **Opus y no AAC desde la 1.11.1.** Es el códec de las notas de voz de
 * WhatsApp, Signal y Telegram, y con voz da la misma inteligibilidad con cinco
 * veces menos bytes (12 kbit/s frente a 64): una nota de un minuto pasa de
 * ~480 KB a ~90 KB y en el cable del bucket de 1 MB al de 256 KB; diez
 * segundos caben en el de 16 KB; y los diez minutos del tope caben en **un
 * solo paquete** de 1 MB (`OggTest`). Las notas AAC/ADTS ya recibidas se
 * siguen reproduciendo y midiendo: [duracionMs] entiende los dos formatos.
 *
 * El PCM intermedio no se acumula: cada lectura del micro entra al codec y se
 * descarta, de modo que en memoria solo vive el Opus (~90 KB por minuto).
 *
 * Uso: [start] en cualquier hilo; [stop] devuelve los bytes (bloquea lo que
 * tarde el codec en vaciarse, milisegundos) y [cancel] descarta. Una instancia
 * sirve para una sola grabación. El micrófono solo está abierto entre [start]
 * y [stop]/[cancel].
 */
class GrabadoraVoz(
    /**
     * Voz distorsionada (docs/diseno-panico-y-voz.md §4): el PCM pasa por
     * `DistorsionVoz` **entre el micro y el codec**, en memoria y en flujo,
     * con factores nuevos del CSPRNG para esta nota. Nada toca el disco y el
     * Opus que sale es el de siempre.
     */
    private val distorsion: Boolean = false,
) {

    companion object {
        const val SAMPLE_RATE = 16_000

        /** SILK banda ancha: voz clara con ~1,5 KB por segundo. */
        const val BIT_RATE = 12_000

        /** 10 min ≈ 950 KB de Ogg Opus: un solo paquete del bucket de 1 MB. */
        const val MAX_SEGUNDOS = 10 * 60

        /** Menos de esto es un roce del botón, no una nota. */
        const val MIN_MS = 500

        fun nombreNota(): String =
            "nota-voz-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".opus"

        /**
         * Si el adjunto es una nota de voz grabada por la app: las de ahora
         * (`nota-voz-*.opus`), las AAC de hasta la 1.11.0 (`nota-voz-*.aac`) y
         * los clips de la 1.11.0 (`voz-*.opus`), que fueron una función de un
         * día y ya solo son notas cortas.
         */
        fun esNota(nombre: String): Boolean =
            (nombre.startsWith("nota-voz-") || nombre.startsWith("voz-")) &&
                (nombre.endsWith(".opus") || nombre.endsWith(".aac") || nombre.endsWith(".c2"))

        /**
         * Duración en milisegundos de una nota, sea Ogg Opus (nueva) o ADTS
         * (antigua). 0 si los bytes no se entienden. Existe porque
         * `MediaPlayer` no sabe la duración de un ADTS (devuelve -1) y porque
         * la burbuja quiere enseñarla sin arrancar un reproductor.
         */
        fun duracionMs(bytes: ByteArray): Int = when {
            // Nota Codec2 de la malla (PCV2): la duración va en su cabecera.
            es.secureaudit.p2pmsg.protocol.VozMalla.decode(bytes) != null ->
                es.secureaudit.p2pmsg.protocol.VozMalla.decode(bytes)!!.duracionMs
            LectorOgg.esOggOpus(bytes) -> LectorOgg.duracionMs(bytes)
            else -> duracionSegundosAdts(bytes) * 1000
        }

        /** Duración en segundos de un flujo ADTS, contando tramas de 1024 muestras. */
        fun duracionSegundosAdts(adts: ByteArray): Int {
            var pos = 0
            var tramas = 0L
            var sampleRate = 44_100
            while (pos + 7 <= adts.size) {
                // Sincronismo 0xFFF: si no está, el flujo no es ADTS o está roto.
                if (adts[pos].toInt() and 0xFF != 0xFF || adts[pos + 1].toInt() and 0xF0 != 0xF0) break
                if (tramas == 0L) {
                    val indice = (adts[pos + 2].toInt() shr 2) and 0x0F
                    FRECUENCIAS_ADTS.getOrNull(indice)?.let { sampleRate = it }
                }
                val longitud = ((adts[pos + 3].toInt() and 0x03) shl 11) or
                    ((adts[pos + 4].toInt() and 0xFF) shl 3) or
                    ((adts[pos + 5].toInt() and 0xFF) shr 5)
                if (longitud < 7) break
                tramas++
                pos += longitud
            }
            return (tramas * 1024 / sampleRate).toInt()
        }

        /** Tabla de frecuencias del índice ADTS (ISO 14496-3). */
        private val FRECUENCIAS_ADTS = intArrayOf(
            96000, 88200, 64000, 48000, 44100, 32000,
            24000, 22050, 16000, 12000, 11025, 8000, 7350,
        )
    }

    /** Milisegundos ya grabados; lo lee la interfaz para el contador. */
    @Volatile
    var milisegundos: Int = 0
        private set

    /** Segundos ya grabados (la barra de manos libres cuenta en segundos). */
    val segundos: Int get() = milisegundos / 1000

    @Volatile
    private var grabando = false

    @Volatile
    private var fallo: Exception? = null

    private var resultado: ByteArray? = null
    private var hilo: Thread? = null

    /**
     * Arranca micro y codec en un hilo propio.
     *
     * @throws IllegalStateException si el micrófono no se pudo abrir. El
     *   permiso RECORD_AUDIO debe estar concedido antes de llamar; lo
     *   comprueba la UI, que es quien puede pedirlo.
     */
    fun start() {
        check(hilo == null) { "una GrabadoraVoz solo graba una vez" }
        grabando = true
        hilo = Thread({ bucleGrabacion() }, "privchat-voz").apply { start() }
    }

    /** Para y devuelve el Ogg Opus completo, o null si algo falló por dentro. */
    fun stop(): ByteArray? {
        grabando = false
        hilo?.join()
        return if (fallo != null) null else resultado
    }

    /** Para y descarta lo grabado. */
    fun cancel() {
        grabando = false
        hilo?.join()
        resultado = null
    }

    // El permiso lo comprueba quien llama (la UI, que puede pedirlo); aquí
    // AudioRecord fallaría en tiempo de ejecución si de verdad falta.
    @SuppressLint("MissingPermission")
    private fun bucleGrabacion() {
        var micro: AudioRecord? = null
        var codec: MediaCodec? = null
        var muxer: MuxerOgg? = null
        try {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            micro = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, 8192),
            )
            check(micro.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord no inicializado" }

            val formato = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS).apply {
                configure(formato, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            micro.startRecording()

            // 20 ms de PCM por lectura: la trama natural de Opus.
            val pcm = ByteArray(SAMPLE_RATE / 50 * 2)
            val info = MediaCodec.BufferInfo()
            var muestrasLeidas = 0L
            var muestrasCodec = 0L
            var finEnviado = false
            // Voz distorsionada: el filtro va entre el micro y el codec, en
            // flujo. Lo que devuelve en cada lectura no mide lo mismo que lo
            // leido (lleva 48 ms de retardo fijo), asi que pasa por una cola
            // de la que el codec coge lo que le cabe; al parar se vacia el
            // filtro antes del fin de flujo. Sin distorsion la cola es un paso.
            val filtro = if (distorsion) es.secureaudit.p2pmsg.audio.DistorsionVoz.alAzar() else null
            val cola = ColaPcm()
            var filtroVaciado = false

            while (true) {
                if (!finEnviado) {
                    val entrada = codec.dequeueInputBuffer(10_000)
                    if (entrada >= 0) {
                        val buffer = codec.getInputBuffer(entrada)!!
                        val parar = !grabando || milisegundos >= MAX_SEGUNDOS * 1000
                        if (parar && filtro != null && !filtroVaciado) {
                            cola.anadir(filtro.terminar())
                            filtroVaciado = true
                        }
                        if (parar && cola.vacia) {
                            codec.queueInputBuffer(entrada, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            finEnviado = true
                        } else {
                            if (!parar) {
                                val leidos = micro.read(pcm, 0, pcm.size)
                                if (leidos > 0) {
                                    muestrasLeidas += leidos / 2
                                    milisegundos = (muestrasLeidas * 1000 / SAMPLE_RATE).toInt()
                                    if (filtro != null) cola.anadir(filtro.empujar(pcm, 0, leidos)) else cola.anadir(pcm, leidos)
                                }
                            }
                            buffer.clear()
                            val n = cola.sacar(buffer, minOf(buffer.capacity(), pcm.size))
                            if (n > 0) {
                                val pts = muestrasCodec * 1_000_000L / SAMPLE_RATE
                                muestrasCodec += n / 2
                                codec.queueInputBuffer(entrada, 0, n, pts, 0)
                            } else {
                                codec.queueInputBuffer(entrada, 0, 0, 0, 0)
                            }
                        }
                    }
                }

                val idx = codec.dequeueOutputBuffer(info, 10_000)
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    // csd-0 es la OpusHead del codificador, con su pre-skip
                    // real. Si no viene, el muxer pone la de libopus.
                    val csd0 = codec.outputFormat.getByteBuffer("csd-0")?.let { b ->
                        ByteArray(b.remaining()).also { b.duplicate().get(it) }
                    }
                    if (muxer == null) muxer = MuxerOgg(1, SAMPLE_RATE, csd0)
                } else if (idx >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val out = codec.getOutputBuffer(idx)!!
                        val paquete = ByteArray(info.size)
                        out.position(info.offset)
                        out.get(paquete)
                        (muxer ?: MuxerOgg(1, SAMPLE_RATE).also { muxer = it }).paquete(paquete)
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            resultado = muxer?.cerrar() ?: ByteArray(0)
        } catch (e: Exception) {
            fallo = e
        } finally {
            runCatching { micro?.stop() }
            runCatching { micro?.release() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
    }
}

/**
 * Una cola de bytes PCM en memoria entre el filtro y el codec: se añade lo que
 * sale del filtro y el codec saca lo que le cabe. Un `ByteArrayOutputStream`
 * no sirve porque no se puede consumir por delante.
 */
private class ColaPcm {
    private var datos = ByteArray(8192)
    private var inicio = 0
    private var fin = 0

    val vacia: Boolean get() = inicio == fin

    fun anadir(bytes: ByteArray, n: Int = bytes.size) {
        if (n == 0) return
        if (fin + n > datos.size) {
            if (inicio > 0) {
                datos.copyInto(datos, 0, inicio, fin)
                fin -= inicio
                inicio = 0
            }
            while (fin + n > datos.size) datos = datos.copyOf(datos.size * 2)
        }
        bytes.copyInto(datos, fin, 0, n)
        fin += n
    }

    /** Pasa hasta [max] bytes (pares: muestras enteras) a [destino]; devuelve cuántos. */
    fun sacar(destino: java.nio.ByteBuffer, max: Int): Int {
        val n = minOf(max, fin - inicio) and 1.inv()
        if (n <= 0) return 0
        destino.put(datos, inicio, n)
        inicio += n
        return n
    }
}

/**
 * Grabadora de la **nota de voz Codec2 para la malla** (docs/diseno-codec2-voip.md
 * §2). Como [GrabadoraVoz] pero sin MediaCodec: captura PCM de 16 kHz en
 * memoria y, al parar, lo codifica con Codec2 (1300) por la biblioteca nativa
 * `privchat_codec2` (cargada de jniLibs). Tope 30 s (el aire es de todos). El
 * PCM no toca la flash: vive en RAM y se descarta al codificar.
 */
class GrabadoraCodec2(
    /** Voz distorsionada (docs/diseno-panico-y-voz.md §4): el mismo filtro que en [GrabadoraVoz], antes de Codec2. */
    private val distorsion: Boolean = false,
) {
    @Volatile private var grabando = false
    private var hilo: Thread? = null
    private val pcm = java.io.ByteArrayOutputStream()
    @Volatile var milisegundos = 0; private set

    companion object {
        private const val SAMPLE_RATE = 16_000
        const val MAX_SEGUNDOS = 30
        val disponible: Boolean get() = es.secureaudit.p2pmsg.audio.Codec2Nativo.disponible

        fun nombre(): String =
            "nota-voz-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".c2"
    }

    fun start() {
        check(hilo == null) { "una GrabadoraCodec2 solo graba una vez" }
        grabando = true
        hilo = Thread({ bucle() }, "privchat-voz-c2").apply { start() }
    }

    /** Para y devuelve las tramas Codec2, o null si no hubo voz. */
    fun stop(): ByteArray? {
        grabando = false
        hilo?.join()
        val datos = pcm.toByteArray()
        if (datos.isEmpty()) return null
        return es.secureaudit.p2pmsg.audio.Codec2Nativo.codificar(datos, es.secureaudit.p2pmsg.protocol.VozMalla.MODO_1300)
            ?.takeIf { it.isNotEmpty() }
    }

    fun cancel() {
        grabando = false
        hilo?.join()
        pcm.reset()
    }

    @SuppressLint("MissingPermission")
    private fun bucle() {
        var micro: AudioRecord? = null
        try {
            val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            micro = AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, 8192),
            )
            check(micro.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord no inicializado" }
            micro.startRecording()
            val buf = ByteArray(SAMPLE_RATE / 50 * 2) // 20 ms
            val tope = MAX_SEGUNDOS * SAMPLE_RATE * 2
            val filtro = if (distorsion) es.secureaudit.p2pmsg.audio.DistorsionVoz.alAzar() else null
            var leidosTotal = 0
            while (grabando && leidosTotal < tope) {
                val n = micro.read(buf, 0, buf.size)
                if (n > 0) {
                    leidosTotal += n
                    milisegundos = leidosTotal / 2 * 1000 / SAMPLE_RATE
                    if (filtro != null) {
                        val f = filtro.empujar(buf, 0, n)
                        pcm.write(f, 0, f.size)
                    } else {
                        pcm.write(buf, 0, n)
                    }
                }
            }
            // El filtro lleva 48 ms de retardo: lo que falta sale al terminar.
            if (filtro != null) {
                val f = filtro.terminar()
                pcm.write(f, 0, f.size)
            }
        } catch (e: Exception) {
            // Si el micro falla, se queda sin PCM: stop() devuelve null.
            pcm.reset()
        } finally {
            runCatching { micro?.stop() }
            runCatching { micro?.release() }
        }
    }
}
