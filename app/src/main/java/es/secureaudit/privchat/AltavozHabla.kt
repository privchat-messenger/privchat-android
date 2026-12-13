package es.secureaudit.privchat

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Hace sonar la voz sintética de «Escuchar la traducción»
 * (docs/diseno-traduccion-chats.md §4.3, F3): PCM en memoria por un
 * `AudioTrack` estático. Nada toca el disco y el audio se tira al parar. Una
 * sola a la vez en toda la app: [sonando] dice de qué mensaje es.
 */
object AltavozHabla {

    /** El mensaje cuya traducción suena ahora, o null. Lo leen las pantallas. */
    var sonando by mutableStateOf<String?>(null)
        private set

    private val cerrojo = Any()
    private var pista: AudioTrack? = null

    /** Empieza a sonar [pcm] (mono, [-1, 1]) como la voz del mensaje [mensaje]. false si no se pudo. */
    fun sonar(mensaje: String, pcm: FloatArray, frecuencia: Int): Boolean {
        parar()
        if (pcm.isEmpty() || frecuencia !in 8_000..48_000) return false
        return runCatching {
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(frecuencia)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 4)
                .build()
            if (t.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING) <= 0) {
                t.release()
                return false
            }
            t.notificationMarkerPosition = pcm.size
            t.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
                override fun onMarkerReached(track: AudioTrack) = alTerminar(track)
                override fun onPeriodicNotification(track: AudioTrack) = Unit
            })
            synchronized(cerrojo) { pista = t }
            sonando = mensaje
            t.play()
            true
        }.getOrDefault(false)
    }

    /** Calla lo que suene. */
    fun parar() {
        val t = synchronized(cerrojo) { pista.also { pista = null } }
        sonando = null
        if (t != null) runCatching { t.pause(); t.flush(); t.release() }
    }

    private fun alTerminar(t: AudioTrack) {
        val era = synchronized(cerrojo) { if (pista === t) { pista = null; true } else false }
        if (era) {
            sonando = null
            runCatching { t.release() }
        }
    }
}
