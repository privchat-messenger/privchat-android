package es.secureaudit.privchat

import es.secureaudit.p2pmsg.traduccion.AudioVoz
import io.github.jaredmdobson.concentus.OpusDecoder

/**
 * Una nota de voz como la pide el transcriptor (docs/diseno-traduccion-chats.md
 * §9.1): PCM mono a 16 kHz en [-1, 1], en memoria. Para oírla la app usa
 * `MediaPlayer`, que no da las muestras; aquí se descodifica con Concentus
 * (el mismo de las llamadas), que saca los 16 kHz directamente.
 *
 * Solo Ogg Opus: las notas antiguas en AAC y las Codec2 de la malla no se
 * transcriben.
 */
object VozAPcm {

    /** Null si los bytes no son una nota Ogg Opus o no se pudo descodificar. Bloquea. Nunca lanza. */
    fun deNota(bytes: ByteArray): FloatArray? {
        if (!LectorOgg.esOggOpus(bytes)) return null
        return runCatching {
            val paquetes = AudioVoz.paquetesOgg(bytes) ?: return null
            val (_, preSkip) = AudioVoz.cabeceraOpus(paquetes[0]) ?: return null
            val decodificador = OpusDecoder(AudioVoz.FRECUENCIA, 1)
            var pcm = ShortArray(AudioVoz.FRECUENCIA * 10)
            var largo = 0
            val muestras = ShortArray(MAX_TRAMA)
            for (p in paquetes.drop(2)) {
                if (p.isEmpty()) continue
                val n = decodificador.decode(p, 0, p.size, muestras, 0, MAX_TRAMA, false)
                if (largo + n > MAX_MUESTRAS) return null
                if (largo + n > pcm.size) pcm = pcm.copyOf(maxOf(pcm.size * 2, largo + n))
                System.arraycopy(muestras, 0, pcm, largo, n)
                largo += n
            }
            // El pre-skip del OpusHead va en muestras de 48 kHz (RFC 7845 §4.2).
            val saltar = (preSkip / 3).coerceAtMost(largo)
            if (largo - saltar <= 0) return null
            AudioVoz.deCortos(pcm, saltar, largo)
        }.getOrNull()
    }

    /** 120 ms a 16 kHz: el paquete más largo de Opus. */
    private const val MAX_TRAMA = 1920
    /** 15 minutos: el tope del transcriptor. */
    private const val MAX_MUESTRAS = AudioVoz.FRECUENCIA * 60 * 15
}
