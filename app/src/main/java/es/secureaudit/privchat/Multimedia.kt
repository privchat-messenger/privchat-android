package es.secureaudit.privchat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Qué es cada adjunto, decidido por la extensión del nombre.
 *
 * La extensión y no un campo de tipo en el protocolo: el nombre viaja dentro
 * del cifrado (ver AttachmentPayload) y los clientes 1.0.x ya en producción no
 * entienden campos nuevos. Un cliente viejo que reciba una foto o una nota de
 * voz la ve como el adjunto genérico de siempre y la abre igual; uno nuevo la
 * pinta en condiciones. Nada que negociar, nada que romper.
 */
object Multimedia {

    /**
     * Hasta aqui los visores de dentro de la app (foto, video, nota) cargan el
     * adjunto entero en memoria (1.18.0). Por encima, la fila de archivo de
     * siempre y «abrir en otra app», que va en flujo.
     */
    const val LIMITE_EN_APP = 32L * 1024 * 1024

    private val EXT_IMAGEN = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
    // "c2": la nota de voz Codec2 de la malla (2.20.1, fallo 109: sin esto se
    // pintaba como archivo y no se podía escuchar).
    private val EXT_AUDIO = setOf("aac", "m4a", "mp3", "ogg", "opus", "wav", "flac", "c2")
    private val EXT_VIDEO = setOf("mp4", "m4v", "webm", "3gp", "mkv", "mov")

    private fun extension(nombre: String) = nombre.substringAfterLast('.', "").lowercase()

    fun esImagen(nombre: String): Boolean = extension(nombre) in EXT_IMAGEN

    fun esAudio(nombre: String): Boolean = extension(nombre) in EXT_AUDIO

    fun esVideo(nombre: String): Boolean = extension(nombre) in EXT_VIDEO
}

/**
 * Constantes del videomensaje (fase 3 multimedia).
 *
 * Los límites no son de UX sino de presupuesto: el adjunto tope es de 8 MB
 * (`Attachments.MAX_BYTES`), y a ~900 kbps de vídeo SD más el AAC del audio
 * salen ~1 Mbps: un minuto ronda los 7,5 MB. El límite de tamaño se le pasa a
 * la grabadora de CameraX, que corta sola antes de pasarse; el de duración
 * existe para que el corte normal sea por tiempo, no por bytes.
 */
object Videos {

    /** Margen bajo los 8 MB: nombre + cabeceras de fragmento también cuentan. */
    const val LIMITE_BYTES = 7_500_000L

    const val LIMITE_MS = 60_000L

    /** Bitrate de vídeo pedido al codificador; el audio AAC va aparte. */
    const val BITRATE_VIDEO = 900_000

    /**
     * El audio de cualquier grabación: AAC a 64 kbit/s, lo que presupuesta una
     * historia (docs/diseno-reels.md §4.3) y sobra para voz. Antes lo ponía
     * CameraX con el perfil del fabricante (156 kbit/s en el RMX3370) y no se
     * podía cambiar; ahora se acota (fallo 81, `conCodecsAcotados`).
     */
    const val BITRATE_AUDIO = 64_000

    /** Por debajo de esto SD no se ve; si el presupuesto pide menos, corta la grabadora. */
    const val BITRATE_VIDEO_MINIMO = 150_000

    /**
     * El bitrate de vídeo que cabe en el presupuesto: el [pedido], o menos si
     * con el audio no entra en [limiteBytes] durante [limiteMs]. Cuenta que la
     * grabadora de CameraX corta al 95 % del tope que se le da (`Recorder`) y
     * deja un 3 % para lo que el CBR se pasa en los primeros fotogramas. Así
     * el corte normal es por tiempo: una historia dura sus 15 s en cualquier
     * teléfono (fallo 81).
     */
    fun bitrateQueCabe(pedido: Int, limiteMs: Long, limiteBytes: Long, bitrateAudio: Int = BITRATE_AUDIO): Int {
        val presupuesto = limiteBytes * 0.95 * 8.0 / (limiteMs / 1000.0)
        val video = (presupuesto * 0.97 - bitrateAudio).toInt()
        return pedido.coerceAtMost(video).coerceAtLeast(BITRATE_VIDEO_MINIMO)
    }

    fun nombre(): String =
        "video-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".mp4"

    /** Un clip de historia (2.9.0): mismo formato, otro prefijo; el receptor no lo enseña. */
    fun nombreReel(): String =
        "reel-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".mp4"
}

/**
 * Procesado de imágenes antes de enviarlas y para pintarlas en el chat.
 *
 * Todo lo que sale como imagen pasa por [procesarParaEnvio], y eso no es una
 * optimización sino una regla de seguridad: una foto de la galería lleva EXIF
 * con coordenadas GPS, modelo de móvil y fecha real de captura, y en una app
 * cuyo argumento es el anonimato, reenviar eso tal cual es filtrar la
 * ubicación del usuario al destinatario. Decodificar y volver a comprimir
 * produce un JPEG limpio: BitmapFactory ignora los metadatos y compress() no
 * escribe ninguno.
 *
 * Efecto colateral asumido: un GIF animado queda en su primer fotograma y un
 * PNG con transparencia pierde el alfa. Es el precio de la regla única "toda
 * imagen se recomprime", que es la que se puede auditar.
 */
object Fotos {

    /** Lado mayor del JPEG que se envía. A calidad 85 cabe siempre en el tope de 8 MB. */
    private const val LADO_MAX_ENVIO = 2048

    private const val CALIDAD_JPEG = 85

    /** Lado mayor de la miniatura de la burbuja. RGB_565: media memoria por píxel. */
    const val LADO_MINIATURA = 512

    /**
     * Lado mayor de la foto DENTRO de la burbuja (O104, 15-11): ahora se pinta
     * hasta 280×440 dp, y a 512 px quedaba borrosa en un móvil de 3× de
     * densidad. RGB_565: una de 1024×576 son ~1,2 MB; la caché sigue en 32 MB.
     */
    const val LADO_BURBUJA = 1024

    /** Lado mayor al abrir la imagen a pantalla completa. */
    const val LADO_VISOR = 2048

    /** El fichero dice ser imagen pero no hay decodificador que lo abra. */
    class NoDecodificable : Exception("attachment has an image extension but cannot be decoded")

    /**
     * Deja la imagen lista para enviar: orientada, acotada a [LADO_MAX_ENVIO]
     * y sin un solo byte de metadatos. El nombre original del usuario se
     * descarta a propósito —también es metadato— y se sustituye por uno
     * generado.
     *
     * @param rotacionFallback grados de rotación cuando la fuente no trae
     *   orientación EXIF; lo necesita la captura en memoria de CameraX.
     */
    fun procesarParaEnvio(original: ByteArray, rotacionFallback: Int = 0): Attachments.Picked {
        val bitmap = decodificar(original, LADO_MAX_ENVIO) ?: throw NoDecodificable()
        val orientado = corregirOrientacion(original, bitmap, rotacionFallback)
        val acotado = acotar(orientado, LADO_MAX_ENVIO)

        val salida = ByteArrayOutputStream()
        acotado.compress(Bitmap.CompressFormat.JPEG, CALIDAD_JPEG, salida)
        val nombre = "foto-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".jpg"
        return Attachments.Picked(nombre, salida.toByteArray())
    }

    /** Lado mayor de una pegatina (O99). */
    const val LADO_PEGATINA = 512

    /**
     * Lo que NO debe acabar en JPEG (O99 de docs/diseno-apariencia.md, 14-11):
     *
     * - un GIF o WebP **animado** sale animado, pero limpio: [ImagenAnimada.limpiar]
     *   deja solo paleta, fotogramas, tiempos y bucle (fuera comentarios, XMP,
     *   EXIF, ICC). Es la regla de «toda imagen se recomprime», ampliada;
     * - del **teclado**, una imagen con transparencia es una pegatina: se
     *   recodifica a PNG (sin metadatos, como el JPEG) y se acota a 512 px.
     *
     * null = una foto normal, que va por [procesarParaEnvio].
     */
    fun procesarEspecial(original: ByteArray, delTeclado: Boolean): Attachments.Picked? {
        val sello = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        if (es.secureaudit.p2pmsg.comun.ImagenAnimada.esAnimada(original)) {
            val (formato, limpio) = es.secureaudit.p2pmsg.comun.ImagenAnimada.limpiar(original) ?: throw NoDecodificable()
            // Una animada del teclado con transparencia es una pegatina animada.
            val pegatina = delTeclado && decodificar(limpio, LADO_PEGATINA)?.let(::conTransparencia) == true
            val prefijo = if (pegatina) es.secureaudit.p2pmsg.comun.ImagenAnimada.PREFIJO_PEGATINA else es.secureaudit.p2pmsg.comun.ImagenAnimada.PREFIJO_GIF
            return Attachments.Picked(prefijo + sello + "." + formato.extension, limpio)
        }
        if (!delTeclado) return null
        val bitmap = decodificar(original, LADO_PEGATINA) ?: throw NoDecodificable()
        if (!conTransparencia(bitmap)) return null
        val salida = ByteArrayOutputStream()
        acotar(bitmap, LADO_PEGATINA).compress(Bitmap.CompressFormat.PNG, 100, salida)
        return Attachments.Picked(es.secureaudit.p2pmsg.comun.ImagenAnimada.PREFIJO_PEGATINA + sello + ".png", salida.toByteArray())
    }

    /** true si algún píxel es transparente (se mira una rejilla, no todos: basta para una pegatina). */
    private fun conTransparencia(b: Bitmap): Boolean {
        if (!b.hasAlpha()) return false
        val paso = maxOf(1, minOf(b.width, b.height) / 32)
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                if ((b.getPixel(x, y) ushr 24) < 250) return true
                x += paso
            }
            y += paso
        }
        return false
    }

    /** Lado de la foto de perfil y su tope en bytes (docs/diseno-foto-perfil.md §3.1). */
    const val LADO_PERFIL = 256
    const val PERFIL_MAX_BYTES = 12_000

    /**
     * De un JPEG ya limpio (salido de [procesarParaEnvio]) a la foto de
     * perfil: recorte cuadrado centrado, [LADO_PERFIL] px y como mucho
     * [PERFIL_MAX_BYTES], bajando calidad y luego lado hasta caber. Sin EXIF,
     * como todo lo que sale; el recorte es automatico, sin editor (v1).
     */
    fun paraPerfil(jpeg: ByteArray): ByteArray {
        val bmp = decodificar(jpeg, LADO_PERFIL * 2) ?: throw NoDecodificable()
        val lado = minOf(bmp.width, bmp.height)
        return comprimirPerfil(Bitmap.createBitmap(bmp, (bmp.width - lado) / 2, (bmp.height - lado) / 2, lado, lado))
    }

    /**
     * Recorte a mano (1.13.1, `RecorteFotoScreen`): el cuadrado elegido como
     * fracciones de la imagen entera (x, y, ancho, alto en 0..1), para no
     * depender de a que resolucion se pinto en pantalla.
     */
    fun recortarPerfil(jpeg: ByteArray, fx: Float, fy: Float, fw: Float, fh: Float): ByteArray {
        val bmp = decodificar(jpeg, LADO_PERFIL * 4) ?: throw NoDecodificable()
        val x = (fx * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val y = (fy * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        val w = (fw * bmp.width).toInt().coerceIn(1, bmp.width - x)
        val h = (fh * bmp.height).toInt().coerceIn(1, bmp.height - y)
        val lado = minOf(w, h)
        return comprimirPerfil(Bitmap.createBitmap(bmp, x, y, lado, lado))
    }

    private fun comprimirPerfil(cuadrado: Bitmap): ByteArray {
        for (ladoSalida in intArrayOf(LADO_PERFIL, 224, 192, 160)) {
            val escalado = Bitmap.createScaledBitmap(cuadrado, ladoSalida, ladoSalida, true)
            for (calidad in intArrayOf(85, 75, 65, 55)) {
                val salida = ByteArrayOutputStream()
                escalado.compress(Bitmap.CompressFormat.JPEG, calidad, salida)
                val bytes = salida.toByteArray()
                if (bytes.size <= PERFIL_MAX_BYTES) return bytes
            }
        }
        throw NoDecodificable()
    }

    /**
     * Acota un JPEG ya limpio (salido de [procesarParaEnvio]) a [maxBytes],
     * recomprimiendo por escalones de lado y calidad. Lo piden los canales
     * (lote 2): el bucket de respuesta de 1 MB pone el techo del post, y el
     * publicador paga ese tamaño una vez por lector — mejor pequeño.
     */
    fun acotarABytes(jpeg: ByteArray, maxBytes: Int): ByteArray {
        if (jpeg.size <= maxBytes) return jpeg
        for ((lado, calidad) in listOf(2048 to 75, 1600 to 72, 1280 to 68, 1024 to 62, 800 to 55)) {
            val bmp = decodificar(jpeg, lado) ?: throw NoDecodificable()
            val salida = ByteArrayOutputStream()
            acotar(bmp, lado).compress(Bitmap.CompressFormat.JPEG, calidad, salida)
            val bytes = salida.toByteArray()
            if (bytes.size <= maxBytes) return bytes
        }
        // A 800 px y calidad 55 un JPEG no llega ni de lejos a 900 KB; si se
        // llega aqui, los bytes no eran una foto de verdad.
        throw NoDecodificable()
    }

    /**
     * Decodifica acotando por submuestreo, sin cargar nunca la imagen entera:
     * los bytes vienen del otro extremo del cable, y una imagen de 8 MB puede
     * declarar dimensiones que al descomprimir revienten la memoria del
     * proceso. Con inSampleSize el coste queda acotado por [ladoMax], no por
     * lo que declare el fichero.
     *
     * @return null si los bytes no son una imagen decodificable.
     */
    fun decodificar(bytes: ByteArray, ladoMax: Int, paraMiniatura: Boolean = false): Bitmap? {
        val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, limites)
        if (limites.outWidth <= 0 || limites.outHeight <= 0) return null

        var muestra = 1
        while (limites.outWidth / (muestra * 2) >= ladoMax || limites.outHeight / (muestra * 2) >= ladoMax) {
            muestra *= 2
        }
        val opciones = BitmapFactory.Options().apply {
            inSampleSize = muestra
            if (paraMiniatura) inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opciones)
    }

    /**
     * Aplica la orientación EXIF de los bytes originales al bitmap ya
     * decodificado. Hay que hacerlo aquí porque la recompresión tira el EXIF
     * entero, incluida la orientación: sin este paso, toda foto hecha en
     * vertical llegaría tumbada.
     */
    private fun corregirOrientacion(original: ByteArray, bitmap: Bitmap, rotacionFallback: Int): Bitmap {
        val orientacion = try {
            ExifInterface(ByteArrayInputStream(original))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_UNDEFINED
        }

        val matriz = Matrix()
        when (orientacion) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matriz.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matriz.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matriz.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matriz.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matriz.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matriz.postRotate(90f); matriz.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matriz.postRotate(270f); matriz.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_NORMAL -> return bitmap
            else -> {
                if (rotacionFallback % 360 == 0) return bitmap
                matriz.postRotate(rotacionFallback.toFloat())
            }
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matriz, true)
    }

    /**
     * Escala final a [ladoMax] exacto. El submuestreo de [decodificar] es en
     * potencias de dos y puede dejar la imagen hasta al doble del lado pedido.
     */
    private fun acotar(bitmap: Bitmap, ladoMax: Int): Bitmap {
        val lado = maxOf(bitmap.width, bitmap.height)
        if (lado <= ladoMax) return bitmap
        val factor = ladoMax.toFloat() / lado
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * factor).toInt().coerceAtLeast(1),
            (bitmap.height * factor).toInt().coerceAtLeast(1),
            true,
        )
    }
}
