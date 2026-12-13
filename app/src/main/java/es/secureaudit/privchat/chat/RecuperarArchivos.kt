package es.secureaudit.privchat.chat

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import es.secureaudit.p2pmsg.protocol.AttachmentPayload
import es.secureaudit.p2pmsg.storage.ContentVault
import java.io.File

/**
 * El tercer botón de la pantalla del estado roto (fallo 124, §1.5.f del
 * diagnóstico): con la base ilegible pero la clave de contenido viva, los
 * adjuntos que abren se copian a una carpeta que elige la persona. Es a la
 * vez la comprobación («cuántos abren») y la recuperación.
 *
 * El nombre original viaja dentro del contenido cuando el adjunto se guardó
 * como [AttachmentPayload] (lo normal); si no se puede leer, el fichero sale
 * como `adjunto-N` con la extensión que diga su cabecera. Los de varios MB
 * se copian en flujo, tal cual, sin intentar separar el nombre.
 */
object RecuperarArchivos {

    data class Resultado(val recuperados: Int, val fallidos: Int)

    private const val EN_MEMORIA = 32L * 1024 * 1024

    /** Bloquea (Argon2id + lectura de todos los adjuntos): desde IO. */
    fun exportar(context: Context, pin: String?, arbol: Uri): Resultado {
        val app = context.applicationContext
        val keys = clavesDe(app).derive(pin)
        try {
            val resolver = app.contentResolver
            val raiz = DocumentsContract.buildDocumentUriUsingTree(arbol, DocumentsContract.getTreeDocumentId(arbol))
            val dir = File(app.filesDir, "attachments")
            var n = 0
            var ok = 0
            var mal = 0
            dir.listFiles()?.sortedBy { it.name }?.forEach { f ->
                if (!f.isFile || f.name.endsWith(".tmp") || f.name.endsWith(".rewrap")) return@forEach
                n++
                try {
                    if (f.length() <= EN_MEMORIA) {
                        val claro = leerClaro(keys.contentKey, f)
                        val decodificado = runCatching { AttachmentPayload.decode(claro) }.getOrNull()
                        val nombre = sanear(decodificado?.name) ?: ("adjunto-$n" + extension(decodificado?.content ?: claro))
                        val contenido = decodificado?.content ?: claro
                        val uri = DocumentsContract.createDocument(resolver, raiz, "application/octet-stream", nombre)
                            ?: throw IllegalStateException("No se pudo crear $nombre")
                        resolver.openOutputStream(uri, "w")?.use { it.write(contenido) } ?: throw IllegalStateException("No se pudo escribir $nombre")
                    } else {
                        val nombre = "adjunto-$n.bin"
                        val uri = DocumentsContract.createDocument(resolver, raiz, "application/octet-stream", nombre)
                            ?: throw IllegalStateException("No se pudo crear $nombre")
                        resolver.openOutputStream(uri, "w")?.use { salida ->
                            abrirClaro(keys.contentKey, f).use { it.copyTo(salida) }
                        } ?: throw IllegalStateException("No se pudo escribir $nombre")
                    }
                    ok++
                } catch (e: Exception) {
                    Log.w("RecuperarArchivos", "Adjunto ${f.name.take(8)} no recuperado", e)
                    mal++
                }
            }
            Log.i("RecuperarArchivos", "Recuperados $ok de $n adjuntos; $mal no abren")
            return Resultado(ok, mal)
        } finally {
            keys.borrar()
        }
    }

    private fun abrirClaro(key: ByteArray, f: File) =
        if (ContentVault.esPorFragmentos(f)) ContentVault.leerV3(key, f, 0, 0) else ContentVault.leer(key, f)

    private fun leerClaro(key: ByteArray, f: File): ByteArray = abrirClaro(key, f).use { it.readBytes() }

    private fun sanear(nombre: String?): String? {
        val limpio = nombre?.trim()?.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), "_")?.take(120)
        return limpio?.takeIf { it.isNotBlank() && it != "." && it != ".." }
    }

    private fun extension(b: ByteArray): String = when {
        b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte() -> ".jpg"
        b.size >= 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() -> ".png"
        b.size >= 4 && b[0] == '%'.code.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'D'.code.toByte() && b[3] == 'F'.code.toByte() -> ".pdf"
        b.size >= 4 && b[0] == 'O'.code.toByte() && b[1] == 'g'.code.toByte() && b[2] == 'g'.code.toByte() && b[3] == 'S'.code.toByte() -> ".ogg"
        b.size >= 12 && b[4] == 'f'.code.toByte() && b[5] == 't'.code.toByte() && b[6] == 'y'.code.toByte() && b[7] == 'p'.code.toByte() -> ".mp4"
        else -> ".bin"
    }
}
