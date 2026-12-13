// Este fichero vive en el paquete de CameraX a propósito: las clases de
// configuración de los codificadores tienen el constructor de paquete y no hay
// forma pública de tocar el MediaFormat que CameraX le da al códec. Es la
// única manera de decirle al codificador de vídeo «bitrate constante» y al de
// audio «64 kbit/s» sin reescribir la grabadora entera. Ver PuenteGrabadora.kt
// y docs/implementacion.md §4.86 (fallo 81). Anclado a CameraX 1.6.2
// (gradle/libs.versions.toml): si se sube CameraX, revisar estas dos clases.
@file:Suppress("RestrictedApi")

package androidx.camera.video.internal.encoder

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.util.Log
import android.util.Size
import androidx.camera.core.impl.Timebase

private const val TAG = "GrabarVideo"

/**
 * La configuración de vídeo de CameraX tal cual, pero pidiendo al códec
 * **bitrate constante** (`KEY_BITRATE_MODE = CBR`).
 *
 * **Por qué (fallo 81).** Desde Android 12 el sistema aplica un «mínimo de
 * calidad» a los codificadores de vídeo (`libmediaformatshaper`, `VQApply`):
 * si el bitrate pedido está por debajo de un suelo que depende de la
 * resolución (0,1 bit por píxel y fotograma: 1,04 Mbit/s en 720x480 a 30 fps),
 * lo **sube** por su cuenta, y un 20 % más si el códec no admite QP. En el
 * RMX3370 los 480 kbit/s de una historia pasaban a 1,24 Mbit/s: con el audio,
 * 950 000 bytes se llenaban en cinco segundos y la grabadora cortaba ahí.
 * Ese ajuste solo se aplica a VBR («minquality: applies only to VBR
 * encoding»), así que con CBR el códec respeta el bitrate pedido. Para un
 * clip corto en SD el CBR no se nota; el tamaño en el cable, sí.
 *
 * Solo se pide CBR si el codificador que CameraX va a usar (el primero de la
 * lista para ese mime, como hace `createEncoderByType`) lo admite; si no, el
 * formato va sin tocar y la grabación sigue funcionando como antes.
 */
class VideoEncoderConfigCbr(private val base: VideoEncoderConfig) : VideoEncoderConfig() {
    override fun toBuilder(): Builder = base.toBuilder()
    override fun getMimeType(): String = base.mimeType
    override fun getProfile(): Int = base.profile
    override fun getInputTimebase(): Timebase = base.inputTimebase
    override fun getResolution(): Size = base.resolution
    override fun getColorFormat(): Int = base.colorFormat
    override fun getDataSpace(): VideoEncoderDataSpace = base.dataSpace
    override fun getCaptureFrameRate(): Int = base.captureFrameRate
    override fun getEncodeFrameRate(): Int = base.encodeFrameRate
    override fun getIFrameInterval(): Int = base.iFrameInterval
    override fun getBitrate(): Int = base.bitrate

    override fun toMediaFormat(): MediaFormat {
        val formato = base.toMediaFormat()
        if (admiteCbr(base.mimeType)) {
            formato.setInteger(
                MediaFormat.KEY_BITRATE_MODE,
                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR,
            )
        } else {
            Log.w(TAG, "El codificador de ${base.mimeType} no admite CBR: el sistema puede subir el bitrate")
        }
        return formato
    }

    private fun admiteCbr(mime: String): Boolean = runCatching {
        val codec = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .firstOrNull { it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, ignoreCase = true) } }
            ?: return false
        codec.getCapabilitiesForType(mime).encoderCapabilities
            ?.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR) == true
    }.getOrDefault(false)
}

/**
 * La configuración de audio de CameraX con el bitrate **acotado**: CameraX
 * toma el del perfil de cámara del fabricante (156 kbit/s AAC estéreo en el
 * RMX3370) y no lo deja cambiar. Una historia presupuesta 64 kbit/s de audio
 * (docs/diseno-reels.md §4.3) y para voz en un videomensaje sobra igual.
 */
class AudioEncoderConfigAcotada(
    private val base: AudioEncoderConfig,
    private val bitrateMaximo: Int,
) : AudioEncoderConfig() {
    override fun getMimeType(): String = base.mimeType
    override fun getProfile(): Int = base.profile
    override fun getInputTimebase(): Timebase = base.inputTimebase
    override fun getBitrate(): Int = minOf(base.bitrate, bitrateMaximo)
    override fun getCaptureSampleRate(): Int = base.captureSampleRate
    override fun getEncodeSampleRate(): Int = base.encodeSampleRate
    override fun getChannelCount(): Int = base.channelCount
}
