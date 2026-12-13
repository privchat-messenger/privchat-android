package es.secureaudit.privchat.chat

import android.content.Context
import es.secureaudit.privchat.R
import es.secureaudit.p2pmsg.storage.DatabaseKey
import es.secureaudit.p2pmsg.storage.IdentityStore
import es.secureaudit.p2pmsg.storage.KeystoreVault
import es.secureaudit.p2pmsg.storage.PrekeyStore
import es.secureaudit.p2pmsg.storage.SecureStorage
import es.secureaudit.p2pmsg.transport.LoopbackTransport
import java.io.File

/**
 * Segundo peer completo dentro del mismo dispositivo, para poder mantener
 * una conversación real mientras no exista el transporte de Tor.
 *
 * "De prueba" se refiere a que vive en tu propio móvil, no a que use
 * criptografía de juguete: tiene su propia identidad Ed25519/X25519, sus
 * propias prekeys, su propia base cifrada y su propio estado de ratchet. El
 * X3DH y el Double Ratchet entre los dos peers son exactamente los mismos
 * que correrían entre dos dispositivos distintos, y los bytes que cruzan el
 * bus loopback son los mismos que irían por la red.
 *
 * Su identidad también se persiste: si se regenerase en cada arranque, su
 * peer_id cambiaría y quedaría como un contacto muerto en la lista — el
 * mismo problema que se arregló para la identidad propia.
 */
class TestPeer private constructor(val engine: ChatEngine, val prekeys: PrekeyStore, val storage: SecureStorage) {

    companion object {

        /**
         * El nombre se guarda en forma canónica y se pinta en el idioma de la
         * app (§4.125, [TextosMotor.nombreParaPintar]).
         */
        const val NAME = TextosMotor.MARCA_PEER_PRUEBA

        private const val IDENTITY_FILE = "test_peer_identity.bin"
        private const val IDENTITY_ALIAS = "privchat_test_peer_identity_v1"
        private const val PREKEYS_FILE = "test_peer_prekeys.bin"
        private const val PREKEYS_ALIAS = "privchat_test_peer_prekeys_v1"
        private const val DB_NAME = "test_peer.db"
        private const val ATTACHMENTS_DIR = "attachments_test_peer"

        fun exists(context: Context): Boolean =
            File(context.applicationContext.filesDir, IDENTITY_FILE).exists()

        fun create(context: Context, keys: DatabaseKey.Keys): TestPeer {
            val app = context.applicationContext
            val identity = IdentityStore(app.filesDir, KeystoreVault, IDENTITY_FILE, IDENTITY_ALIAS, keys.contentKey).loadOrCreate()
            // El almacen de prekeys se queda a mano para el cambio de PIN
            // (fallo 124): aunque el motor del peer de prueba use el paquete en
            // memoria, el fichero se recifra con todo lo demas.
            val almacenPrekeys = PrekeyStore(app.filesDir, KeystoreVault, PREKEYS_FILE, PREKEYS_ALIAS, keys.contentKey)
            val prekeys = almacenPrekeys.loadOrCreate(identity)
            val storage = abrirSecureStorage(app, DB_NAME, keys.databasePassphrase)

            val engine = ChatEngine(
                identity = identity,
                prekeys = prekeys,
                storage = storage,
                transport = LoopbackTransport(PrivChatServices.loopbackAddress(identity.peerId)),
                displayName = NAME,
                attachmentsDir = File(app.filesDir, ATTACHMENTS_DIR),
                contentKey = keys.contentKey,
            )
            engine.direccionesLocalesPermitidas = true
            engine.onIncomingText = { peerId, text -> engine.sendText(peerId, replyTo(app, text)) }
            engine.start()
            return TestPeer(engine, almacenPrekeys, storage)
        }

        /**
         * Respuesta automática. Devuelve algo que solo se puede componer
         * habiendo descifrado el mensaje: si el ratchet estuviera roto, la
         * respuesta no cuadraría con lo enviado.
         */
        private val ICONOS_ADJUNTO = listOf("📷", "🎬", "🎤", "🎵", "📄", "📎", "✨", "🎞️")

        private fun replyTo(context: Context, text: String): String {
            val trimmed = text.trim()
            // En el idioma de la app (2.22.1, §4.125): la respuesta viaja como
            // un mensaje de quien la escribe, y quien la escribe es este aparato.
            // Un adjunto llega como su línea de la lista: el icono de su clase y
            // su pie o su nombre («📷 Foto», «📎 mapa.mbtiles»; TextoAviso).
            val iconoAdjunto = ICONOS_ADJUNTO.firstOrNull { trimmed.startsWith("$it ") }
            return when {
                iconoAdjunto != null ->
                    context.getString(R.string.peer_prueba_adjunto, trimmed.removePrefix(iconoAdjunto).trim())
                trimmed.endsWith("?") || trimmed.endsWith("？") -> context.getString(R.string.peer_prueba_pregunta, trimmed.length)
                trimmed.equals("hola", ignoreCase = true) || trimmed.equals(context.getString(R.string.peer_prueba_saludo_clave), ignoreCase = true) ->
                    context.getString(R.string.peer_prueba_hola)
                else -> context.getString(R.string.peer_prueba_recibido, trimmed)
            }
        }
    }
}
