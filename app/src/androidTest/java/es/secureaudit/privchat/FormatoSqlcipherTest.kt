package es.secureaudit.privchat

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import es.secureaudit.privchat.chat.abrirSecureStorage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Deja una base creada por sqlcipher-android con una passphrase conocida,
 * SIN borrarla, para que el criterio 5 de la fase 0 de docs/diseno-bots.md
 * pueda comprobarse desde fuera: el almacen JDBC del nucleo (SQLite3
 * MultipleCiphers, `cipher=sqlcipher legacy=4`) tiene que abrir este mismo
 * fichero. Se extrae con
 *
 *   adb -s <avd> exec-out run-as es.secureaudit.privchat cat databases/formato_e2e.db > formato_e2e.db
 *
 * y se abre con `./gradlew :nucleo:test --tests "*FormatoApp*" -Pformato=<ruta>`.
 */
@RunWith(AndroidJUnit4::class)
class FormatoSqlcipherTest {

    @Test
    fun dejaUnaBaseConPassphraseConocida() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getDatabasePath("formato_e2e.db").delete()
        val storage = abrirSecureStorage(context, "formato_e2e.db", "clave-de-prueba".toCharArray())
        storage.setSetting("origen", "sqlcipher-android")
        storage.enqueueMessage(
            msgId = "m-formato", peerId = "peer-formato", direction = "incoming",
            ciphertextBlob = ByteArray(3) { 1 }, bucketSize = "TEXT", body = "escrito por la app",
        )
        assertEquals("sqlcipher-android", storage.getSetting("origen"))
        storage.close()
    }
}
