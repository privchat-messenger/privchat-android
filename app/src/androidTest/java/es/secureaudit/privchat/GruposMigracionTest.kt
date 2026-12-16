package es.secureaudit.privchat

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import es.secureaudit.p2pmsg.storage.SecureStorage
import es.secureaudit.privchat.chat.abrirSecureStorage
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * La actualizacion real: una base creada por una version SIN grupos, abierta
 * por el codigo actual. Es el unico tramo nuevo del camino de migracion — las
 * columnas `remitente` y `group_parent` entran por ADDED_COLUMNS, y el indice
 * sobre `group_parent` tiene que crearse DESPUES de migrar, porque en la base
 * vieja la columna no existe cuando corre el schema. Si ese orden se rompiera
 * algun dia, la app cascaria al arrancar justo en los dispositivos ya
 * instalados, que es el peor sitio posible.
 */
@RunWith(AndroidJUnit4::class)
class GruposMigracionTest {

    @Test
    fun unaBaseViejaSeAbreYMigraSola() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val nombre = "test_migracion_${System.nanoTime()}.db"
        val ruta = context.getDatabasePath(nombre)
        ruta.parentFile?.mkdirs()

        // La base tal como la dejaba la version sin grupos: messages con sus
        // columnas de entonces (read incluida, que entro en la 1.4.0) y sin
        // rastro de groups ni group_members.
        System.loadLibrary("sqlcipher")
        val vieja = SQLiteDatabase.openOrCreateDatabase(ruta.absolutePath, "clave-de-prueba", null, null)
        vieja.execSQL(
            """CREATE TABLE messages (
               id TEXT PRIMARY KEY, peer_id TEXT NOT NULL, direction TEXT NOT NULL,
               ciphertext_blob BLOB NOT NULL, body TEXT, msg_type TEXT NOT NULL DEFAULT 'text',
               bucket_size TEXT NOT NULL, fragment_index INTEGER, total_fragments INTEGER,
               state TEXT NOT NULL DEFAULT 'pending', reply_to TEXT,
               attempt_count INTEGER NOT NULL DEFAULT 0, next_retry_at REAL,
               created_at REAL NOT NULL, acked_at REAL, ephemeral_ttl INTEGER,
               read INTEGER NOT NULL DEFAULT 1)""",
        )
        vieja.execSQL(
            "INSERT INTO messages (id, peer_id, direction, ciphertext_blob, bucket_size, body, created_at) " +
                "VALUES ('viejo-1', 'peer1', 'incoming', x'00', 'TEXT', 'hola de antes', 1.0)",
        )
        vieja.close()

        // Abrir con el codigo actual ES la migracion.
        val storage = abrirSecureStorage(context, nombre, "clave-de-prueba".toCharArray())
        try {
            // Lo viejo sigue ahi y se lee por el camino nuevo (con remitente null).
            val mensajes = storage.messagesFor("peer1")
            assertEquals(1, mensajes.size)
            assertEquals("hola de antes", mensajes[0].body)
            assertTrue(mensajes[0].remitente == null)

            // Y las piezas nuevas funcionan sobre la base migrada: una copia
            // de grupo con su padre, consultable por group_parent (el indice
            // se creo sin cascar aunque la columna acababa de nacer).
            storage.enqueueMessage(
                msgId = "padre-1", peerId = "grupo-x", direction = "outgoing",
                ciphertextBlob = ByteArray(0), bucketSize = "TEXT", body = "texto",
                msgType = "group_text",
            )
            storage.enqueueMessage(
                msgId = "copia-1", peerId = "peer1", direction = "outgoing",
                ciphertextBlob = ByteArray(4) { 9 }, bucketSize = "TEXT",
                msgType = "group_copy", groupParent = "padre-1",
            )
            assertEquals("padre-1", storage.groupParentOf("copia-1"))
            assertEquals(0 to 1, storage.groupCopyProgress("padre-1"))
            storage.markAcked("copia-1")
            assertTrue(storage.allGroupCopiesAcked("padre-1"))
        } finally {
            storage.close()
            ruta.delete()
        }
    }
}
