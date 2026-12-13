package es.secureaudit.privchat.ui

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/**
 * Decodificación de un QR a partir del plano de luminancia de un fotograma.
 *
 * Vive aparte de la pantalla y sin nada de Android a propósito: es la parte
 * que de verdad puede fallar en silencio —el relleno por fila del YUV— y así
 * se puede probar con imágenes sintéticas en la JVM, sin cámara.
 */
class QrLuminanceDecoder {

    private val reader = QRCodeReader()

    /**
     * @param data plano Y del fotograma, tal cual lo entrega la cámara.
     * @param rowStride bytes por fila en [data]; puede ser mayor que [width].
     * @return el texto del QR, o null si en este fotograma no hay ninguno.
     */
    fun decode(data: ByteArray, width: Int, height: Int, rowStride: Int): String? {
        val plano = compactRows(data, width, height, rowStride)
        return intentar(plano, width, height, puro = false)
            ?: intentar(plano, width, height, puro = true)
    }

    /**
     * @param puro pide a ZXing que dé por hecho que el fotograma es solo el
     *   código, sin escena alrededor y sin perspectiva.
     *
     * Este segundo intento no es una redundancia por si acaso: el detector
     * normal —el que localiza el código dentro de una escena— **no encuentra**
     * en torno al 3 % de las invitaciones, y lo hace de forma determinista, por
     * el patrón de bits concreto de ese código. Como no depende del fotograma,
     * a esa fracción de usuarios su QR no le escanearía nunca, por mucho que
     * insistiera; medido sobre 400 invitaciones, el respaldo recupera todas.
     *
     * Solo corre cuando el primero no ha encontrado nada, así que no puede
     * estropear un escaneo que ya funcionaba. El coste es un intento de
     * decodificación extra en los fotogramas sin código, que es el caso común:
     * `PURE_BARCODE` se rinde enseguida cuando no hay una región oscura
     * cuadrada, así que sale barato.
     */
    private fun intentar(plano: ByteArray, width: Int, height: Int, puro: Boolean): String? {
        return try {
            val source = PlanarYUVLuminanceSource(plano, width, height, 0, 0, width, height, false)
            // CHARACTER_SET siempre: la invitacion viaja en modo binario, y sin
            // fijar el juego de caracteres ZXing puede decidir interpretarlo
            // como UTF-8 y devolver bytes distintos de los que se codificaron.
            val hints = buildMap<DecodeHintType, Any> {
                put(DecodeHintType.CHARACTER_SET, "ISO-8859-1")
                if (puro) put(DecodeHintType.PURE_BARCODE, true)
            }
            reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        } catch (e: NotFoundException) {
            // Lo normal: en la mayoría de fotogramas no hay ningún QR.
            null
        } catch (e: Exception) {
            // Un fotograma ilegible no debe tumbar el escáner.
            null
        } finally {
            reader.reset()
        }
    }

    /**
     * La cámara suele entregar filas alineadas, con relleno al final de cada
     * una (rowStride > width). Si ese relleno no se quita, la imagen queda
     * cizallada y no se decodifica absolutamente nada — y como el fallo es
     * silencioso, parece que el escáner "no ve" el código.
     */
    private fun compactRows(data: ByteArray, width: Int, height: Int, rowStride: Int): ByteArray {
        if (rowStride == width) return data
        val out = ByteArray(width * height)
        for (row in 0 until height) {
            System.arraycopy(data, row * rowStride, out, row * width, width)
        }
        return out
    }
}
