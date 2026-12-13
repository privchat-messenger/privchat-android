package es.secureaudit.privchat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import es.secureaudit.p2pmsg.storage.SecureDelete
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Puente entre el almacenamiento de documentos de Android y la capa de
 * adjuntos.
 *
 * Dos caminos (1.18.0, docs/diseno-archivos-grandes-y-presentacion.md §1):
 * las fotos se cargan enteras en memoria para recomprimirlas y quitarles el
 * EXIF, con tope [MAX_BYTES]; todo lo demas va **en flujo** hasta
 * [MAX_BYTES_ARCHIVO], leyendo el documento a trozos mientras el motor
 * cifra y encola cada fragmento de 1 MB. Por encima de [UMBRAL_AVISO] se
 * avisa del tamaño y del tiempo por Tor antes de salir.
 */
object Attachments {

    /** Camino en memoria (fotos). */
    const val MAX_BYTES = 32 * 1024 * 1024

    /**
     * Hasta aqui el emisor guarda copia local del archivo, como hasta la
     * 1.19.0. Por encima no hay tope de tamaño (docs/diseno-archivos-gb.md):
     * el limite lo pone el protocolo, ~64 GiB, y lo dice el motor con
     * `techoBytes()`. Este numero sigue importando por dos cosas: por encima
     * no se guarda segunda copia, y por encima hace falta que el otro
     * telefono tenga la 1.20.0.
     */
    const val COPIA_LOCAL_MAX = 512L * 1024 * 1024

    /** A partir de aqui se avisa del tamaño y del tiempo antes de enviar. */
    const val UMBRAL_AVISO = 32L * 1024 * 1024

    /**
     * El mensaje que ve el usuario NO se construye aqui.
     *
     * Esta clase no tiene Context, asi que no puede consultar un recurso. Lleva
     * los numeros y deja que la interfaz los ponga en la frase traducida; el
     * texto de la excepcion se queda en ingles para el log.
     */
    class TooLarge(val sizeBytes: Long, val maxBytes: Long = MAX_BYTES.toLong()) : Exception(
        "attachment is ${sizeBytes / (1024 * 1024)} MB, max is ${maxBytes / (1024 * 1024)} MB",
    ) {
        val megasAdjunto: Int get() = (sizeBytes / (1024 * 1024)).toInt()
        val megasMaximo: Int get() = (maxBytes / (1024 * 1024)).toInt()
    }

    data class Picked(val name: String, val content: ByteArray)

    /** Nombre y tamaño de un documento sin leerlo; tamaño -1 si el proveedor no lo dice. */
    data class Info(val name: String, val size: Long)

    fun inspect(context: Context, uri: Uri): Info {
        val resolver = context.contentResolver
        var name = "adjunto"
        var size = -1L
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
        return Info(name, size)
    }

    /** El documento como flujo, para el camino grande. */
    fun abrir(context: Context, uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri) ?: throw IllegalStateException(context.getString(R.string.error_leer_fichero))

    /**
     * El documento colocado en el byte [desde], o null si ya no esta. Es lo
     * que necesita el motor para **continuar** una transferencia despues de
     * que Android congele o mate el proceso (docs/diseno-archivos-gb.md §4).
     *
     * Se intenta primero con el descriptor, que en la mayoria de proveedores
     * permite saltar de golpe; si no, se leen y se tiran los bytes, que es
     * lento pero funciona con cualquiera.
     */
    fun abrirDesde(context: Context, uri: Uri, desde: Long): InputStream? {
        val resolver = context.contentResolver
        if (desde > 0) {
            val porDescriptor = runCatching {
                val pfd = resolver.openFileDescriptor(uri, "r") ?: return@runCatching null
                val fis = android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd)
                fis.channel.position(desde)
                fis as InputStream
            }.getOrNull()
            if (porDescriptor != null) return porDescriptor
        }
        val entrada = runCatching { resolver.openInputStream(uri) }.getOrNull() ?: return null
        var quedan = desde
        val basura = ByteArray(64 * 1024)
        while (quedan > 0) {
            val n = runCatching { entrada.read(basura, 0, minOf(quedan, basura.size.toLong()).toInt()) }.getOrDefault(-1)
            if (n < 0) {
                runCatching { entrada.close() }
                return null
            }
            quedan -= n
        }
        return entrada
    }

    /**
     * Pide el permiso **persistente** de lectura sobre el documento. Sin
     * esto el permiso muere con el proceso y una transferencia larga no se
     * podria continuar. Devuelve false si el proveedor no lo concede.
     */
    fun retenerPermiso(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    }.getOrDefault(false)

    /** «12,5 MB», «800 KB», «12 B». */
    fun tamanoLegible(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
        bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
        bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }

    fun read(context: Context, uri: Uri): Picked {
        val resolver = context.contentResolver
        var name = "adjunto"
        var size = -1L
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
        if (size > MAX_BYTES) throw TooLarge(size)

        val content = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException(context.getString(R.string.error_leer_fichero))
        if (content.size > MAX_BYTES) throw TooLarge(content.size.toLong())
        return Picked(name, content)
    }

    /**
     * Abre un adjunto en otra app.
     *
     * Con el PIN activo el fichero esta cifrado en disco, asi que para que
     * otra app pueda verlo hay que dejar una copia en claro en la cache y
     * compartir esa. Es un compromiso inevitable —el visor no sabe descifrar—
     * pero acotado: la copia vive en cacheDir, se borra la anterior en cada
     * apertura, se limpia al arrancar la app (ver [clearOutbox]) y el sistema
     * la puede limpiar cuando quiera.
     *
     * Acotado no es lo mismo que inexistente: mientras el proceso vive, ese
     * fichero está en claro aunque haya PIN. Quitarlo del todo exigiría servir
     * los bytes desde memoria por una tubería, con un ContentProvider propio en
     * vez de FileProvider; a cambio, los visores que necesitan un descriptor
     * con búsqueda —los de PDF, típicamente— dejarían de abrir el adjunto.
     */
    fun open(context: Context, content: ByteArray, name: String) = open(context, name) { it.write(content) }

    /** Lo mismo, en flujo (1.18.0): [escribir] vuelca el claro en la copia de la cache. */
    fun open(context: Context, name: String, escribir: (OutputStream) -> Unit) {
        val outbox = File(context.cacheDir, OUTBOX_DIR)
        borrar(outbox)
        outbox.mkdirs()

        val file = File(outbox, name.substringAfterLast('/').ifBlank { "adjunto" })
        file.outputStream().buffered().use { escribir(it) }

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.attachments", file)
        val extension = name.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, name))
    }

    /**
     * Borra las copias en claro que quedasen de aperturas anteriores.
     *
     * Hay que llamarla al arrancar la app, no al irse a segundo plano: abrir
     * un adjunto **es** irse a segundo plano —el visor pasa al frente— y
     * borrarlo ahí se lo quitaría de las manos antes de que lo lea.
     *
     * Hace E/S: fuera del hilo principal.
     */
    fun clearOutbox(context: Context) {
        borrar(File(context.cacheDir, OUTBOX_DIR))
    }

    /**
     * Sobrescribe antes de desenlazar. El porqué y sus límites, en
     * [SecureDelete]: aquí es donde importan, porque esto es texto claro y no
     * ciphertext como el resto de lo que la app deja en disco.
     */
    private fun borrar(outbox: File) = SecureDelete.wipeDirectory(outbox)

    private const val OUTBOX_DIR = "abiertos"
}
