// En el paquete de CameraX a propósito: `Recorder.Builder.setVideoEncoderFactory`
// y `setAudioEncoderFactory` son de paquete (marcados RestrictTo LIBRARY) y es
// la única puerta para cambiar lo que CameraX le pide a los códecs. Ver
// ConfigsAcotadas.kt y docs/implementacion.md §4.86 (fallo 81).
@file:Suppress("RestrictedApi")

package androidx.camera.video

import androidx.camera.video.internal.encoder.AudioEncoderConfig
import androidx.camera.video.internal.encoder.AudioEncoderConfigAcotada
import androidx.camera.video.internal.encoder.EncoderFactory
import androidx.camera.video.internal.encoder.EncoderImpl
import androidx.camera.video.internal.encoder.VideoEncoderConfig
import androidx.camera.video.internal.encoder.VideoEncoderConfigCbr

/**
 * La grabadora de CameraX con los códecs **acotados**: vídeo a bitrate
 * constante (para que el «mínimo de calidad» de Android 12+ no lo suba por
 * su cuenta) y audio a como mucho [bitrateAudio]. Con esto, el bitrate que
 * se pide es el que sale, y el tope de bytes de la grabadora corta donde el
 * presupuesto dice, no cinco segundos antes.
 */
fun Recorder.Builder.conCodecsAcotados(bitrateAudio: Int): Recorder.Builder {
    setVideoEncoderFactory(
        EncoderFactory { executor, config, sessionType ->
            val acotada = if (config is VideoEncoderConfig) VideoEncoderConfigCbr(config) else config
            EncoderImpl(executor, acotada, sessionType)
        },
    )
    setAudioEncoderFactory(
        EncoderFactory { executor, config, sessionType ->
            val acotada = if (config is AudioEncoderConfig) AudioEncoderConfigAcotada(config, bitrateAudio) else config
            EncoderImpl(executor, acotada, sessionType)
        },
    )
    return this
}
