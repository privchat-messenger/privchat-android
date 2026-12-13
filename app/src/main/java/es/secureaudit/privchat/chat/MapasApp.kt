package es.secureaudit.privchat.chat

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import es.secureaudit.p2pmsg.mapa.ImagenTesela
import es.secureaudit.p2pmsg.mapa.ImportarMapa
import es.secureaudit.p2pmsg.storage.Almacen
import es.secureaudit.p2pmsg.storage.Filas

/**
 * La cara Android de los mapas (docs/diseno-lugar-en-mapa.md §7.1, §11): el
 * decodificador de teselas, abrir un MBTiles del selector de documentos sin
 * copiarlo en claro, y recorrer una carpeta `z/x/y` elegida con
 * `OpenDocumentTree`. Nada de esto pide permisos: el selector del sistema da
 * acceso a lo que la persona elige y a nada más.
 */
object MapasApp {

    /** true si son 256×256 y decodifican (después de [ImagenTesela.aceptable], que ya miró la cabecera). */
    fun decodifica(bytes: ByteArray): Boolean {
        if (!ImagenTesela.aceptable(bytes)) return false
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth != 256 || o.outHeight != 256) return false
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
        b.recycle()
        return true
    }

    /** El nombre que enseña el selector (para el nombre del mapa si su metadata no trae uno). */
    fun nombreDe(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: "mapa.mbtiles"

    /**
     * Un MBTiles abierto para leerlo. Primero **sin copiarlo**: el SQLite del
     * sistema lee el descriptor del selector por `/proc/self/fd/N`. Con el
     * almacenamiento con ámbito de Android 11+ eso da «Permission denied» para
     * un fichero de Descargas (visto en el emulador, API 35), así que el
     * segundo camino copia el paquete a `no_backup/` de la app (privado, sin
     * copia de seguridad del sistema), lo lee y lo **tritura** al cerrar con
     * el borrado seguro de los adjuntos. Es el «doble de disco mientras dura
     * la importación» de §7.1; si la app muere a medias, [limpiarTemporal] lo
     * barre en el siguiente arranque.
     */
    class Abierto(val almacen: Almacen, private val pfd: ParcelFileDescriptor?, private val temporal: java.io.File?) : AutoCloseable {
        override fun close() {
            runCatching { almacen.cerrar() }
            runCatching { pfd?.close() }
            temporal?.let { runCatching { es.secureaudit.p2pmsg.storage.SecureDelete.wipe(it) } }
        }
    }

    private const val TEMPORAL = "mapa-importando.tmp"

    /** Lo que una importación a medias pudo dejar (el proceso murió con el temporal abierto). */
    fun limpiarTemporal(context: Context) {
        val f = java.io.File(context.noBackupFilesDir, TEMPORAL)
        if (f.exists()) runCatching { es.secureaudit.p2pmsg.storage.SecureDelete.wipe(f) }
    }

    /** Todo temporal de importación, apartado o no, en el acto: el borrado de fábrica y el pánico. */
    fun borrarTemporales(context: Context) {
        context.noBackupFilesDir.listFiles { x -> x.name.startsWith(TEMPORAL) }.orEmpty()
            .forEach { runCatching { es.secureaudit.p2pmsg.storage.SecureDelete.wipe(it) } }
    }

    /**
     * Lo mismo al crear el gestor, que se hace desde la pantalla (2.24.2):
     * el temporal puede ser de gigas y triturarlo en el acto congelaba
     * Ajustes → Mapas hasta que Android cerraba la app. Se aparta con un
     * renombrado (instantáneo: una importación nueva ya no lo pisa) y se
     * tritura en un hilo aparte, con lo que quedara de una vez anterior.
     */
    fun limpiarTemporalDespues(context: Context) {
        val dir = context.noBackupFilesDir
        val f = java.io.File(dir, TEMPORAL)
        if (f.exists()) f.renameTo(java.io.File(dir, "$TEMPORAL.borrando-${System.nanoTime()}"))
        val apartados = dir.listFiles { x -> x.name.startsWith("$TEMPORAL.borrando-") }.orEmpty()
        if (apartados.isEmpty()) return
        Thread({
            synchronized(TEMPORAL) {
                for (a in apartados) if (a.exists()) runCatching { es.secureaudit.p2pmsg.storage.SecureDelete.wipe(a) }
            }
        }, "mapas-temporal").start()
    }

    private fun abrirPlano(ruta: String): Almacen = AlmacenSqlitePlano(
        SQLiteDatabase.openDatabase(ruta, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS),
    )

    fun abrirMbtiles(context: Context, uri: Uri): Abierto {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: throw ImportarMapa.Invalido(ImportarMapa.Motivo.NO_ES_MAPA)
        try {
            return Abierto(abrirPlano("/proc/self/fd/${pfd.fd}"), pfd, null)
        } catch (e: Exception) {
            runCatching { pfd.close() }
        }
        val tam = runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1L
        if (tam > 4L * 1024 * 1024 * 1024) throw ImportarMapa.Invalido(ImportarMapa.Motivo.DEMASIADO_GRANDE)
        if (tam > 0 && context.noBackupFilesDir.usableSpace < tam * 2 + 64L * 1024 * 1024) throw ImportarMapa.Invalido(ImportarMapa.Motivo.SIN_ESPACIO)
        limpiarTemporal(context)
        val temporal = java.io.File(context.noBackupFilesDir, TEMPORAL)
        try {
            context.contentResolver.openInputStream(uri)?.use { entrada -> temporal.outputStream().use { entrada.copyTo(it) } }
                ?: throw ImportarMapa.Invalido(ImportarMapa.Motivo.NO_ES_MAPA)
            return Abierto(abrirPlano(temporal.path), null, temporal)
        } catch (e: Exception) {
            // Sin la ruta: el nombre del fichero dice qué ciudad importa.
            android.util.Log.w("Mapas", "MBTiles no abre: ${e.javaClass.simpleName}")
            runCatching { es.secureaudit.p2pmsg.storage.SecureDelete.wipe(temporal) }
            throw (e as? ImportarMapa.Invalido) ?: ImportarMapa.Invalido(ImportarMapa.Motivo.NO_ES_MAPA)
        }
    }

    /** Un SQLite en claro de solo lectura, con la forma de [Almacen]: lo justo para leer un MBTiles. */
    private class AlmacenSqlitePlano(private val db: SQLiteDatabase) : Almacen {
        override fun ejecutar(sql: String, args: Array<out Any?>) = throw UnsupportedOperationException("solo lectura")
        override fun consultar(sql: String, args: Array<out Any?>): Filas =
            FilasCursor(db.rawQuery(sql, Array(args.size) { args[it]?.toString() }))
        override fun cambiarPassphrase(nueva: CharArray) = throw UnsupportedOperationException("sin clave")
        override fun cerrar() = db.close()
    }

    private class FilasCursor(private val c: Cursor) : Filas {
        override fun siguiente(): Boolean = c.moveToNext()
        override fun primera(): Boolean = c.moveToFirst()
        override fun texto(i: Int): String? = if (c.isNull(i)) null else c.getString(i)
        override fun bytes(i: Int): ByteArray? = if (c.isNull(i)) null else runCatching { c.getBlob(i) }.getOrNull()
        override fun entero(i: Int): Int = if (c.isNull(i)) 0 else c.getInt(i)
        override fun largo(i: Int): Long = if (c.isNull(i)) 0 else c.getLong(i)
        override fun real(i: Int): Double = if (c.isNull(i)) 0.0 else c.getDouble(i)
        override fun esNulo(i: Int): Boolean = c.isNull(i)
        override fun columna(nombre: String): Int = c.getColumnIndex(nombre)
        override fun close() = c.close()
    }

    /** Una carpeta elegida con `OpenDocumentTree`, recorrida con [DocumentsContract] (sin dependencias). */
    fun carpeta(context: Context, arbol: Uri): ImportarMapa.Nodo {
        val raiz = DocumentsContract.getTreeDocumentId(arbol)
        val nombre = runCatching {
            context.contentResolver.query(
                DocumentsContract.buildDocumentUriUsingTree(arbol, raiz),
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: "z/x/y"
        return NodoDocumento(context, arbol, raiz, nombre, esCarpeta = true, tamano = 0)
    }

    private class NodoDocumento(
        private val context: Context,
        private val arbol: Uri,
        private val id: String,
        override val nombre: String,
        override val esCarpeta: Boolean,
        override val tamano: Long,
    ) : ImportarMapa.Nodo {
        override fun hijos(): List<ImportarMapa.Nodo> {
            if (!esCarpeta) return emptyList()
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(arbol, id)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            val l = mutableListOf<ImportarMapa.Nodo>()
            runCatching {
                context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val hijo = c.getString(0) ?: continue
                        val n = c.getString(1) ?: continue
                        val carpeta = c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                        val t = if (c.isNull(3)) 0L else c.getLong(3)
                        l.add(NodoDocumento(context, arbol, hijo, n, carpeta, t))
                    }
                }
            }
            return l
        }

        override fun leer(): ByteArray? {
            if (esCarpeta || tamano > ImagenTesela.TOPE_BYTES) return null
            return runCatching {
                context.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(arbol, id))?.use { entrada ->
                    // Con tope aunque el tamaño anunciado mienta.
                    val salida = java.io.ByteArrayOutputStream()
                    val b = ByteArray(16 * 1024)
                    while (true) {
                        val n = entrada.read(b)
                        if (n < 0) break
                        salida.write(b, 0, n)
                        if (salida.size() > ImagenTesela.TOPE_BYTES) return null
                    }
                    salida.toByteArray()
                }
            }.getOrNull()
        }
    }

    /** Intentar borrar el original tras importar (§7.1): solo si la persona lo pide y el proveedor lo permite. */
    fun borrarOriginal(context: Context, uri: Uri): Boolean = runCatching {
        DocumentsContract.deleteDocument(context.contentResolver, uri)
    }.getOrDefault(false)
}
