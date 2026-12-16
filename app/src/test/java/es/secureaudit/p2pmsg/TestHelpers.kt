package es.secureaudit.p2pmsg

fun assertTrue(condition: Boolean, msg: String) {
    if (!condition) throw AssertionError(msg)
}

fun assertArrayEquals(a: ByteArray, b: ByteArray, msg: String) {
    if (!a.contentEquals(b)) throw AssertionError("$msg (a.size=${a.size}, b.size=${b.size})")
}

/**
 * Presenta una `BitMatrix` de ZXing como imagen en escala de grises, para
 * poder releer un QR recien generado sin pasar por una camara de verdad.
 *
 * Vive aqui y no en un fichero de test concreto porque lo usan las pruebas de
 * invitaciones y las de codigos de verificacion: los dos formatos tienen que
 * sobrevivir al viaje por un QR.
 */
internal class MatrixLuminanceSource(
    private val matrix: com.google.zxing.common.BitMatrix,
    private val scale: Int = 4,
) : com.google.zxing.LuminanceSource(matrix.width * scale, matrix.height * scale) {

    override fun getRow(y: Int, row: ByteArray?): ByteArray {
        val out = if (row != null && row.size >= width) row else ByteArray(width)
        for (x in 0 until width) {
            out[x] = if (matrix.get(x / scale, y / scale)) 0 else 0xFF.toByte()
        }
        return out
    }

    override fun getMatrix(): ByteArray {
        val out = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                out[y * width + x] = if (matrix.get(x / scale, y / scale)) 0 else 0xFF.toByte()
            }
        }
        return out
    }
}
