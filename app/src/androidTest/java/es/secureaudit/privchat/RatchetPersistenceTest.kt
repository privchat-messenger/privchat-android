package es.secureaudit.privchat

import androidx.test.ext.junit.runners.AndroidJUnit4
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.RatchetState
import es.secureaudit.p2pmsg.crypto.SessionSecrets
import es.secureaudit.p2pmsg.protocol.Packet
import es.secureaudit.p2pmsg.protocol.decryptPacket
import es.secureaudit.p2pmsg.protocol.encryptPacket
import es.secureaudit.p2pmsg.storage.RatchetStateCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * El ratchet no vive en memoria: cada paso se serializa a JSON y se vuelve a
 * leer de la base. Esa ida y vuelta era la unica pieza del camino critico **sin
 * un solo test**, y es donde un campo perdido produciria justo lo que se
 * observo entre dos dispositivos reales — la conversacion funciona un rato y
 * despues ningun paquete vuelve a descifrarse en ninguna direccion.
 *
 * Va en androidTest y no en los tests de JVM por una razon concreta:
 * `RatchetStateCodec` usa `org.json`, que en `android.jar` es un stub que lanza
 * "Stub!" en cuanto se toca. La alternativa era meter `org.json:json` en el
 * classpath de test, pero en esta maquina hay algo interceptando TLS y Gradle
 * no puede descargar dependencias nuevas (§7). Aqui corre contra el org.json de
 * verdad del dispositivo, que ademas es el que usa la app en produccion.
 *
 * Actualizado al API del cifrado de cabecera (hallazgo A de la auditoria):
 * `encrypt` devuelve un solo blob (cabecera cifrada | cuerpo) y las claves de
 * cabecera nacen de PQXDH via [SessionSecrets]. La version anterior de este
 * fichero usaba el API previo y llevaba sin compilar desde ese cambio.
 */
@RunWith(AndroidJUnit4::class)
class RatchetPersistenceTest {

    private val aad = "conversacion".toByteArray()

    private fun pareja(): Pair<RatchetState, RatchetState> {
        val secretos = SessionSecrets(
            rootKey = CryptoPrimitives.randomBytes(32),
            headerKeyIniciador = CryptoPrimitives.randomBytes(32),
            headerKeyReceptor = CryptoPrimitives.randomBytes(32),
        )
        val bobDh = CryptoPrimitives.generateX25519()
        return RatchetState.initSender(secretos, bobDh.publicKey) to
            RatchetState.initReceiver(secretos, bobDh.publicKey, bobDh.jcaPrivate)
    }

    /** Lo que hace la app entre paso y paso. */
    private fun RatchetState.porDisco(): RatchetState =
        RatchetStateCodec.decode(RatchetStateCodec.encode(this))

    @Test
    fun elCodecConservaTodosLosCampos() {
        val (a, _) = pareja()
        val copia = a.porDisco()

        assertArrayEquals("root_key", a.rootKey, copia.rootKey)
        assertArrayEquals("dh_self_public", a.dhSelfPublic, copia.dhSelfPublic)
        assertArrayEquals("dh_remote_public", a.dhRemotePublic, copia.dhRemotePublic)
        assertArrayEquals("chain_key_send", a.chainKeySend, copia.chainKeySend)
        // Las claves de cabecera son las que no existian antes del hallazgo A:
        // perder una al serializar deja las cabeceras ilegibles para siempre.
        assertArrayEquals("hk_send", a.hkSend, copia.hkSend)
        assertArrayEquals("nhk_send", a.nhkSend, copia.nhkSend)
        assertArrayEquals("nhk_recv", a.nhkRecv, copia.nhkRecv)
        assertEquals("n_send", a.nSend, copia.nSend)
        assertEquals("n_recv", a.nRecv, copia.nRecv)
        assertEquals("prev_chain_len", a.prevChainLen, copia.prevChainLen)
    }

    /**
     * La clave privada DH es la que mas facilmente se pierde al serializar, y
     * sin ella el lado receptor no puede volver a abrir una epoca nunca mas.
     */
    @Test
    fun laClavePrivadaSobreviveLoBastanteParaSeguirCifrando() {
        val (a, b) = pareja()

        b.decrypt(a.encrypt("uno".toByteArray(), aad, 0), aad)

        val bResucitado = b.porDisco()
        val respuesta = bResucitado.encrypt("respuesta".toByteArray(), aad, 0)

        assertEquals("respuesta", String(a.decrypt(respuesta, aad).plaintext))
    }

    /** Conversacion entera con las dos partes pasando por disco en cada paso. */
    @Test
    fun laConversacionSobreviveAGuardarYRecargarLosDosLados() {
        var (a, b) = pareja()

        repeat(6) { vuelta ->
            a = a.porDisco()
            val ida = a.encrypt("a->b $vuelta".toByteArray(), aad, 0)
            a = a.porDisco()

            b = b.porDisco()
            assertEquals("vuelta $vuelta a->b", "a->b $vuelta", String(b.decrypt(ida, aad).plaintext))
            b = b.porDisco()

            val vuelta2 = b.encrypt("b->a $vuelta".toByteArray(), aad, 0)
            b = b.porDisco()

            a = a.porDisco()
            assertEquals("vuelta $vuelta b->a", "b->a $vuelta", String(a.decrypt(vuelta2, aad).plaintext))
        }
    }

    /**
     * Las claves omitidas son lo que salva un paquete perdido. Si no sobreviven
     * al disco, un reinicio deja sin descifrar todo lo que estuviera en vuelo.
     */
    @Test
    fun lasClavesOmitidasSobrevivenAUnReinicio() {
        val (a, b) = pareja()

        val uno = a.encrypt("uno".toByteArray(), aad, 0)
        val dos = a.encrypt("dos".toByteArray(), aad, 0)
        val tres = a.encrypt("tres".toByteArray(), aad, 0)

        assertEquals("tres", String(b.decrypt(tres, aad).plaintext))

        val bResucitado = b.porDisco()

        assertEquals("uno", String(bResucitado.decrypt(uno, aad).plaintext))
        assertEquals("dos", String(bResucitado.decrypt(dos, aad).plaintext))
    }

    /**
     * Perdida y reinicio a la vez: el caso real. El relleno no pasa por la cola
     * de reintentos, asi que perderse es su comportamiento normal.
     */
    @Test
    fun perdidaMasReinicioNoRompenLaCadena() {
        val (a, b) = pareja()

        b.decrypt(a.encrypt("uno".toByteArray(), aad, 0), aad)

        var bb = b.porDisco()
        val ack = bb.encrypt("ack".toByteArray(), aad, 0)
        bb = bb.porDisco()
        assertEquals("ack", String(a.decrypt(ack, aad).plaintext))

        // Relleno que se pierde, con reinicio por medio.
        bb.encrypt("relleno perdido".toByteArray(), aad, 0)
        bb = bb.porDisco()

        val ack2 = bb.encrypt("ack-2".toByteArray(), aad, 0)
        assertEquals("ack-2", String(a.decrypt(ack2, aad).plaintext))
    }

    /** Y el bucket viaja dentro de la cabecera cifrada, no en claro. */
    @Test
    fun elBucketSobreviveAlViaje() {
        val (a, b) = pareja()
        val wire = a.encrypt("con bucket".toByteArray(), aad, 2)
        assertEquals(2, b.decrypt(wire, aad).bucketId)
    }

    /**
     * Los carriles del ratchet post-cuantico (2.1.0) viven en el mismo JSON
     * y pasan por el `org.json` de verdad del dispositivo en cada paquete.
     * Con los dos lados recargandose a cada paso, tienen que cerrar igual.
     */
    @Test
    fun losCarrilesPostCuanticosCierranPasandoPorDisco() {
        var (a, b) = pareja()
        var intercambios = 0
        while (!(a.pq.curada() && b.pq.curada()) && intercambios < 10) {
            val ida = encryptPacket(a, Packet.newMessage(ByteArray(100)), aad); a = a.porDisco()
            decryptPacket(b, ida, aad); b = b.porDisco()
            val ack = encryptPacket(b, Packet.newAck(ByteArray(16)), aad); b = b.porDisco()
            decryptPacket(a, ack, aad); a = a.porDisco()
            val vuelta = encryptPacket(b, Packet.newMessage(ByteArray(100)), aad); b = b.porDisco()
            decryptPacket(a, vuelta, aad); a = a.porDisco()
            val ack2 = encryptPacket(a, Packet.newAck(ByteArray(16)), aad); a = a.porDisco()
            decryptPacket(b, ack2, aad); b = b.porDisco()
            intercambios += 1
        }
        assertTrue("los carriles cierran pasando por disco (tardo $intercambios)", a.pq.curada() && b.pq.curada())
        val copia = a.porDisco()
        assertEquals(a.pq.mi.epoca, copia.pq.mi.epoca)
        assertArrayEquals("semilla", a.pq.mi.semilla, copia.pq.mi.semilla)
        assertArrayEquals("pk", a.pq.mi.pk, copia.pq.mi.pk)
        assertEquals(a.pq.mi.plegadas, copia.pq.mi.plegadas)
        assertEquals(a.pq.su.reflejadas, copia.pq.su.reflejadas)
        assertEquals(a.pq.activaDesde, copia.pq.activaDesde)
    }

    /**
     * 2.2: las claves de sobre viven en el mismo JSON. Con los dos lados por
     * disco a cada paso, un sobre de sesion tiene que abrir con lo recargado.
     */
    @Test
    fun lasClavesDeSobreSobrevivenAlDisco() {
        val secretos = SessionSecrets(
            rootKey = CryptoPrimitives.randomBytes(32),
            headerKeyIniciador = CryptoPrimitives.randomBytes(32),
            headerKeyReceptor = CryptoPrimitives.randomBytes(32),
            sobreIniciador = CryptoPrimitives.randomBytes(32),
            sobreReceptor = CryptoPrimitives.randomBytes(32),
        )
        val bobDh = CryptoPrimitives.generateX25519()
        var a = RatchetState.initSender(secretos, bobDh.publicKey)
        var b = RatchetState.initReceiver(secretos, bobDh.publicKey, bobDh.jcaPrivate)
        val yo = "0123456789abcdef0123456789abcdef"
        repeat(4) { i ->
            val session = encryptPacket(a, Packet.newMessage("m$i".toByteArray()), aad); a = a.porDisco()
            val sobre = es.secureaudit.p2pmsg.protocol.Envelope.sealConClaveDeSesion(a.claveDeSobreParaSellar()!!, yo, session)
            b = b.porDisco()
            val abierto = es.secureaudit.p2pmsg.protocol.Envelope.abrir(sobre, listOf(yo to b.clavesDeSobreParaAbrir()), bobDh.jcaPrivate, emptyList())
            assertEquals("abre con la clave de sesion tras recargar", yo, abierto.contacto)
            assertEquals("m$i", String(decryptPacket(b, abierto.sobre.sessionBytes, aad).payload)); b = b.porDisco()
            val vuelta = encryptPacket(b, Packet.newMessage("r$i".toByteArray()), aad); b = b.porDisco()
            val sobreVuelta = es.secureaudit.p2pmsg.protocol.Envelope.sealConClaveDeSesion(b.claveDeSobreParaSellar()!!, yo, vuelta)
            a = a.porDisco()
            val abiertoVuelta = es.secureaudit.p2pmsg.protocol.Envelope.abrir(sobreVuelta, listOf(yo to a.clavesDeSobreParaAbrir()), bobDh.jcaPrivate, emptyList())
            assertEquals("r$i", String(decryptPacket(a, abiertoVuelta.sobre.sessionBytes, aad).payload)); a = a.porDisco()
        }
    }

    /** Una sesion guardada por un 2.0.x (v2, sin carriles) se acepta y arranca sola. */
    @Test
    fun unaSesionDe20SeAceptaYArrancaLosCarriles() {
        val (a, b) = pareja()
        decryptPacket(b, encryptPacket(a, Packet.newMessage("hola".toByteArray()), aad), aad)
        // El codec escribe v4 en Base64; un 2.0.x guardaba v2 en hexadecimal,
        // asi que se convierte antes de rebajar la version (como en la JVM).
        val json = aHexadecimal(org.json.JSONObject(RatchetStateCodec.encode(b)))
        json.put("v", 2)
        json.remove("pq")
        val bDe20 = RatchetStateCodec.decode(json.toString())
        assertTrue("carriles a cero", bDe20.pq.mi.semilla == null && !bDe20.pq.curada())
        val vuelta = encryptPacket(bDe20, Packet.newMessage("sigo".toByteArray()), aad)
        assertEquals("sigo", String(decryptPacket(a, vuelta, aad).payload))
        assertTrue("el primer envio genera la clave", bDe20.pq.mi.semilla != null)
    }

    /** Pasa cada campo Base64 del codec v4 a hexadecimal, que es lo que escribian v2 y v3. */
    private fun aHexadecimal(json: org.json.JSONObject): org.json.JSONObject {
        fun hex(b64: String) = java.util.Base64.getDecoder().decode(b64).joinToString("") { "%02x".format(it) }
        for (k in json.keys().asSequence().toList()) {
            if (k == "v" || k == "pq" || k == "skipped_keys" || json.isNull(k)) continue
            val v = json.get(k)
            if (v is String) json.put(k, hex(v))
        }
        val skipped = json.getJSONArray("skipped_keys")
        for (i in 0 until skipped.length()) {
            val s = skipped.getJSONObject(i)
            for (k in listOf("header_key", "message_key", "sobre_key")) {
                if (s.has(k) && !s.isNull(k)) s.put(k, hex(s.getString(k)))
            }
        }
        return json
    }
}
