package es.secureaudit.privchat

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.util.Log
import es.secureaudit.privchat.llamada.CodificadorPantalla
import es.secureaudit.privchat.llamada.CuentasPantallaComun

/**
 * El codificador H.264 de la **pantalla compartida desde Android** (O333, docs/diseno-compartir-pantalla.md §8.3): un
 * `MediaCodec` por hardware al que se le da un NV12 y se le espera el fotograma, para que [BuclePantalla] pueda bajar
 * de peldaño y volver a codificar el mismo si no cabe (lo que hace el escritorio con su nativa).
 *
 * El peldaño pone la tasa y, desde Android 12 (API 31), el QP entre su mínimo y su máximo; en Android 11 cuenta solo la
 * tasa, como en Linux o macOS. Claves solo cuando se piden (intervalo de un día): los decide el bucle. Al clave se le
 * pone delante el SPS/PPS, como a la cámara, para que quien mira pueda empezar por cualquiera.
 *
 * Todavía sin botón y sin `MediaProjection`: eso espera a la aprobación del manifiesto (§8.5, A1).
 */
class CodificadorPantallaAndroid : CodificadorPantalla {
    private companion object {
        const val TAG = "PrivChatPantalla"
        const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC

        /** Cuánto se espera a que salga el fotograma que se acaba de meter (a 2 fps sobra). */
        const val ESPERA_SALIDA_US = 400_000L
    }

    private var codec: MediaCodec? = null
    private var ancho = 0
    private var alto = 0
    private var csd: ByteArray? = null
    private var ptsUs = 0L

    override fun abrir(ancho: Int, alto: Int, peldano: CuentasPantallaComun.Peldano): Boolean {
        cerrar()
        val c = runCatching { MediaCodec.createEncoderByType(MIME) }.getOrElse { Log.w(TAG, "Sin codificador H.264", it); return false }
        val f = MediaFormat.createVideoFormat(MIME, ancho, alto).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, peldano.tasa)
            setInteger(MediaFormat.KEY_FRAME_RATE, CuentasPantallaComun.FPS_DECLARADOS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 86_400)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setInteger(MediaFormat.KEY_VIDEO_QP_MIN, peldano.qpMin)
                setInteger(MediaFormat.KEY_VIDEO_QP_MAX, peldano.qpMax)
            }
        }
        val bien = runCatching { c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }.recoverCatching {
            // Algún codificador no acepta el QP acotado: solo la tasa (tras un configure fallido, desde cero).
            c.reset()
            f.removeKey(MediaFormat.KEY_VIDEO_QP_MIN)
            f.removeKey(MediaFormat.KEY_VIDEO_QP_MAX)
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }.mapCatching { c.start() }
        if (bien.isFailure) {
            Log.w(TAG, "El codificador no arranca a ${ancho}x$alto", bien.exceptionOrNull())
            runCatching { c.release() }
            return false
        }
        codec = c
        this.ancho = ancho
        this.alto = alto
        csd = null
        return true
    }

    override fun codificar(nv12: ByteArray, clave: Boolean): Pair<ByteArray, Boolean>? {
        val c = codec ?: return null
        if (clave) c.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        val i = c.dequeueInputBuffer(ESPERA_SALIDA_US)
        if (i < 0) return null
        val destino = c.getInputImage(i) ?: return null
        copiarNv12(nv12, ancho, alto, destino)
        ptsUs += 1_000_000L / CuentasPantallaComun.FPS_DECLARADOS
        c.queueInputBuffer(i, 0, ancho * alto * 3 / 2, ptsUs, 0)
        val info = MediaCodec.BufferInfo()
        val limite = System.nanoTime() + ESPERA_SALIDA_US * 1000
        while (System.nanoTime() < limite) {
            val o = c.dequeueOutputBuffer(info, 50_000)
            if (o < 0) continue
            val buf = c.getOutputBuffer(o)
            val datos = ByteArray(info.size).also { buf?.position(info.offset); buf?.get(it) }
            c.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                csd = datos
                continue
            }
            val esClave = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
            return (if (esClave) (csd ?: ByteArray(0)) + datos else datos) to esClave
        }
        return null
    }

    override fun cerrar() {
        val c = codec ?: return
        codec = null
        runCatching { c.stop() }
        runCatching { c.release() }
    }
}

/** [nv12] (Y entero y después U y V entrelazados) en los planos de [destino], con sus pasos de fila y de punto. */
internal fun copiarNv12(nv12: ByteArray, ancho: Int, alto: Int, destino: android.media.Image) {
    val y = destino.planes[0]
    val u = destino.planes[1]
    val v = destino.planes[2]
    val yb = y.buffer
    for (fila in 0 until alto) {
        val base = fila * y.rowStride
        if (y.pixelStride == 1) {
            yb.position(base)
            yb.put(nv12, fila * ancho, ancho)
        } else {
            for (x in 0 until ancho) yb.put(base + x * y.pixelStride, nv12[fila * ancho + x])
        }
    }
    val uv0 = ancho * alto
    for (fila in 0 until alto / 2) {
        for (x in 0 until ancho / 2) {
            val o = uv0 + fila * ancho + x * 2
            u.buffer.put(fila * u.rowStride + x * u.pixelStride, nv12[o])
            v.buffer.put(fila * v.rowStride + x * v.pixelStride, nv12[o + 1])
        }
    }
}
