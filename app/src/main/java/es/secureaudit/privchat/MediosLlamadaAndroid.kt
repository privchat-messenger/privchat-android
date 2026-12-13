package es.secureaudit.privchat

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Log
import es.secureaudit.p2pmsg.audio.DistorsionVoz
import es.secureaudit.privchat.llamada.DescodificadorVoz
import es.secureaudit.privchat.llamada.MediosLlamada
import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusDecoder
import io.github.jaredmdobson.concentus.OpusEncoder
import io.github.jaredmdobson.concentus.OpusSignal
import kotlin.concurrent.thread

/**
 * Micro y altavoz de una llamada en Android (docs/diseno-videollamadas.md §15.4).
 *
 * - **Micro**: `AudioRecord` con la fuente `VOICE_COMMUNICATION`, que es la que
 *   trae la cancelación de eco y el control de ganancia del fabricante (y, si
 *   el aparato los ofrece aparte, se encienden `AcousticEchoCanceler` y
 *   `NoiseSuppressor`). 16 kHz mono, tramas de 20 ms, Opus de Concentus a
 *   **12 kbit/s CBR sin DTX**: el mismo códec y los mismos bytes que el
 *   escritorio, sin depender del codificador de cada fabricante. Silenciado =
 *   ceros codificados (la tasa no sigue al habla, §15.1). La distorsión del
 *   contacto va entre el micro y el códec (§15.6).
 * - **Altavoz**: `AudioTrack` de uso `VOICE_COMMUNICATION` (sale por el
 *   auricular; el altavoz se elige con [altavoz], y una videollamada empieza
 *   en él salvo con auriculares); una trama del búfer cada 20 ms o la
 *   ocultación de pérdidas de Opus.
 *
 * Mientras dura la llamada el audio del sistema está en `MODE_IN_COMMUNICATION`;
 * al parar se devuelve al modo que tenía.
 */
class MediosLlamadaAndroid(private val context: Context) : MediosLlamada {
    private companion object {
        const val TAG = "PrivChatMedios"
        const val TASA = 16_000
        const val MUESTRAS = 320

        /**
         * Salidas personales: con una de estas, la videollamada no se pasa al
         * altavoz. A2DP no cuenta: un altavoz Bluetooth solo de música no sirve
         * para llamadas, y unos auriculares aparecen además como SCO.
         */
        val AURICULARES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_HEARING_AID,
            26, // TYPE_BLE_HEADSET (API 31)
        )
    }

    @Volatile private var vivo = false
    @Volatile private var silenciado = false
    @Volatile private var filtro: DistorsionVoz? = null
    private var micro: AudioRecord? = null
    private var pista: AudioTrack? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var modoAnterior = AudioManager.MODE_NORMAL
    private val audio get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    override fun empezar(distorsion: Boolean, alTrama: (ByteArray) -> Unit, sacarTrama: () -> ByteArray?) {
        arrancar(distorsion, alTrama) {
            // Una llamada: una voz, un descodificador. Sin trama, la ocultación de pérdidas de Opus.
            val dec = descodificador()
            return@arrancar { dec.descodificar(sacarTrama()) }
        }
    }

    /**
     * Una sala (docs/diseno-llamadas-grupo-y-directos.md §5.5): el micro, con
     * su cancelación de eco, es el mismo; el altavoz pide cada 20 ms el PCM ya
     * mezclado de todas las voces.
     */
    override fun empezarMezcla(distorsion: Boolean, alTrama: (ByteArray) -> Unit, sacarPcm: () -> ShortArray): Boolean {
        arrancar(distorsion, alTrama) { sacarPcm }
        return true
    }

    /**
     * Una sala **solo para escuchar** (un oyente): el altavoz, igual; el
     * micrófono no se abre (no hace falta su permiso) y no sale ninguna trama.
     */
    override fun empezarEscucha(sacarPcm: () -> ShortArray): Boolean {
        arrancar(false, {}, conMicro = false) { sacarPcm }
        return true
    }

    /** Si se puede abrir el micrófono: con el permiso concedido. Sin él, a una sala se entra a escuchar. */
    override fun hayMicrofono(): Boolean =
        context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** El Opus de Concentus para una voz: cada voz de una sala lleva el suyo. */
    override fun descodificador(): DescodificadorVoz = object : DescodificadorVoz {
        private val dec = OpusDecoder(TASA, 1)
        private val pcm = ShortArray(MUESTRAS)
        override fun descodificar(trama: ByteArray?): ShortArray {
            val n = if (trama != null) dec.decode(trama, 0, trama.size, pcm, 0, MUESTRAS, false) else dec.decode(null, 0, 0, pcm, 0, MUESTRAS, false)
            if (n < MUESTRAS) pcm.fill(0, n.coerceAtLeast(0), MUESTRAS)
            return pcm
        }
    }

    /**
     * Abre el micro y el altavoz. [fuente] se llama en el hilo del altavoz y da de dónde saca cada trama de 20 ms.
     * Con [conMicro] a false (quien solo escucha en una sala) el micro ni se abre ni hay hilo que mande tramas.
     */
    @SuppressLint("MissingPermission") // RECORD_AUDIO se pide antes de llamar, contestar o unirse.
    private fun arrancar(distorsion: Boolean, alTrama: (ByteArray) -> Unit, conMicro: Boolean = true, fuente: () -> (() -> ShortArray)) {
        modoAnterior = audio.mode
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        val minIn = AudioRecord.getMinBufferSize(TASA, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val m: AudioRecord? = if (!conMicro) null else AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, TASA, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minIn, MUESTRAS * 2 * 8),
        )
        if (m != null) {
            check(m.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord no inicializa" }
            if (AcousticEchoCanceler.isAvailable()) aec = runCatching { AcousticEchoCanceler.create(m.audioSessionId)?.apply { enabled = true } }.getOrNull()
            if (NoiseSuppressor.isAvailable()) ns = runCatching { NoiseSuppressor.create(m.audioSessionId)?.apply { enabled = true } }.getOrNull()
        }
        val minOut = AudioTrack.getMinBufferSize(TASA, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val p = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(TASA).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),
            )
            .setBufferSizeInBytes(maxOf(minOut, MUESTRAS * 2 * 8))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        micro = m
        pista = p
        filtro = if (distorsion) DistorsionVoz.alAzar() else null
        vivo = true
        m?.startRecording()
        p.play()

        if (m != null) thread(name = "privchat-llamada-micro", isDaemon = true) {
            val cod = OpusEncoder(TASA, 1, OpusApplication.OPUS_APPLICATION_VOIP).apply {
                setBitrate(12_000)
                setUseVBR(false)
                setUseDTX(false)
                setSignalType(OpusSignal.OPUS_SIGNAL_VOICE)
            }
            val bruto = ByteArray(MUESTRAS * 2)
            val muestras = ShortArray(MUESTRAS)
            val salida = ByteArray(256)
            var cola = ByteArray(0)
            runCatching {
                while (vivo) {
                    var leidos = 0
                    while (leidos < bruto.size && vivo) {
                        val n = m.read(bruto, leidos, bruto.size - leidos)
                        if (n <= 0) break
                        leidos += n
                    }
                    if (leidos < bruto.size) break
                    if (silenciado) bruto.fill(0)
                    cola += filtro?.empujar(bruto) ?: bruto
                    while (cola.size >= MUESTRAS * 2) {
                        for (i in 0 until MUESTRAS) {
                            muestras[i] = ((cola[2 * i].toInt() and 0xFF) or (cola[2 * i + 1].toInt() shl 8)).toShort()
                        }
                        cola = cola.copyOfRange(MUESTRAS * 2, cola.size)
                        val n = cod.encode(muestras, 0, MUESTRAS, salida, 0, salida.size)
                        if (n > 0) alTrama(salida.copyOf(n))
                    }
                }
            }.onFailure { Log.w(TAG, "Micro de la llamada caído", it) }
        }

        thread(name = "privchat-llamada-altavoz", isDaemon = true) {
            val silencio = ShortArray(MUESTRAS)
            runCatching {
                val siguiente = fuente()
                while (vivo) {
                    val pcm = siguiente().takeIf { it.size >= MUESTRAS } ?: silencio
                    // Bloquea hasta que hay sitio: marca el paso de 20 ms.
                    p.write(pcm, 0, MUESTRAS)
                }
            }.onFailure { Log.w(TAG, "Altavoz de la llamada caído", it) }
        }
    }

    override fun silenciar(si: Boolean) {
        silenciado = si
    }

    override fun distorsion(si: Boolean) {
        filtro = if (si) DistorsionVoz.alAzar() else null
    }

    override fun altavoz(si: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ponerSalidaS(si) else ponerAltavozViejo(si)
        }.onFailure { Log.w(TAG, "No se pudo cambiar el altavoz", it) }
    }

    override fun altavozAlEmpezarVideo(): Boolean =
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { it.type in AURICULARES }

    /** Desde Android 12 la salida de una llamada se elige con `setCommunicationDevice`. */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
    private fun ponerSalidaS(si: Boolean) {
        if (!si) {
            audio.clearCommunicationDevice()
            return
        }
        val altavoz = audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        if (altavoz == null || !audio.setCommunicationDevice(altavoz)) {
            Log.w(TAG, "setCommunicationDevice no aceptó el altavoz")
            ponerAltavozViejo(true)
        }
    }

    @Suppress("DEPRECATION")
    private fun ponerAltavozViejo(si: Boolean) {
        audio.isSpeakerphoneOn = si
    }

    override fun parar() {
        vivo = false
        runCatching { micro?.stop(); micro?.release() }
        runCatching { pista?.stop(); pista?.release() }
        runCatching { aec?.release(); ns?.release() }
        micro = null
        pista = null
        aec = null
        ns = null
        altavoz(false)
        runCatching { ponerAltavozViejo(false) }
        runCatching { audio.mode = modoAnterior }
    }
}
