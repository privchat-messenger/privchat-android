package es.secureaudit.privchat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import es.secureaudit.p2pmsg.escaner.CodecImagen
import es.secureaudit.p2pmsg.escaner.Raster
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * El códec del escáner de documentos en Android (docs/diseno-escaner-pdf.md
 * §3): `BitmapFactory` para leer, reduciendo al leer, y `Bitmap.compress`
 * para escribir. Codificar desde el bitmap es lo que deja fuera el EXIF, el
 * GPS y el modelo del teléfono; lo demás (enderezar, filtros, PDF) es el
 * código común de `:nucleo`.
 */
object CodecAndroid : CodecImagen {

    override fun descodificar(bytes: ByteArray, ladoMax: Int): Raster? = descodificar(bytes, ladoMax, 0)

    /**
     * Como [descodificar], con la orientación aplicada: la del EXIF si la
     * hay (fotos de la galería) y si no [rotacionFallback] (la que da CameraX
     * con la foto en memoria). Igual que `Fotos.procesarParaEnvio`.
     */
    fun descodificar(bytes: ByteArray, ladoMax: Int, rotacionFallback: Int): Raster? = runCatching {
        val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, medidas)
        val w = medidas.outWidth
        val h = medidas.outHeight
        // Medidas absurdas: una imagen que se comería la memoria al expandirse.
        if (w <= 0 || h <= 0 || w.toLong() * h > 200_000_000L) return@runCatching null
        var muestra = 1
        while (maxOf(w, h) / (muestra * 2) >= ladoMax) muestra *= 2
        val opciones = BitmapFactory.Options().apply {
            inSampleSize = muestra
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opciones) ?: return@runCatching null
        val px = IntArray(bm.width * bm.height)
        bm.getPixels(px, 0, bm.width, 0, 0, bm.width, bm.height)
        val r = Raster(bm.width, bm.height, px)
        bm.recycle()
        r.girada(cuartosDeGiro(bytes, rotacionFallback)).reducida(ladoMax)
    }.getOrNull()

    override fun codificar(r: Raster, calidad: Int): ByteArray {
        val bm = Bitmap.createBitmap(r.pixeles, r.ancho, r.alto, Bitmap.Config.ARGB_8888)
        try {
            val salida = ByteArrayOutputStream()
            bm.compress(Bitmap.CompressFormat.JPEG, calidad, salida)
            return salida.toByteArray()
        } finally {
            bm.recycle()
        }
    }

    /** Para pintar en Compose una página ya preparada. */
    fun aBitmap(r: Raster): Bitmap = Bitmap.createBitmap(r.pixeles, r.ancho, r.alto, Bitmap.Config.ARGB_8888)

    /** Los cuartos de vuelta que pide el EXIF; las imágenes espejadas, rarísimas en una cámara, se dejan como vienen. */
    private fun cuartosDeGiro(bytes: ByteArray, rotacionFallback: Int): Int {
        val orientacion = runCatching {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
        }.getOrDefault(ExifInterface.ORIENTATION_UNDEFINED)
        return when (orientacion) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 1
            ExifInterface.ORIENTATION_ROTATE_180 -> 2
            ExifInterface.ORIENTATION_ROTATE_270 -> 3
            ExifInterface.ORIENTATION_NORMAL -> 0
            else -> ((rotacionFallback / 90) % 4 + 4) % 4
        }
    }
}
