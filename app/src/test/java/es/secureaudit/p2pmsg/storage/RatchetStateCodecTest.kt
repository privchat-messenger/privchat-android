package es.secureaudit.p2pmsg.storage

import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.RatchetState
import es.secureaudit.p2pmsg.crypto.SessionSecrets
import es.secureaudit.p2pmsg.protocol.Buckets
import es.secureaudit.p2pmsg.protocol.Packet
import es.secureaudit.p2pmsg.protocol.decryptPacket
import es.secureaudit.p2pmsg.protocol.encryptPacket
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * El codec guarda el estado del ratchet entre arranques. Con la cabecera
 * cifrada hay cuatro claves nuevas que persistir, y olvidarse de una no rompe
 * nada hasta que el usuario reinicia la app: exactamente el fallo que no se ve
 * en una prueba manual.
 */
class RatchetStateCodecTest {

    private fun par(): Pair<RatchetState, RatchetState> {
        val secretos = SessionSecrets(
            rootKey = CryptoPrimitives.randomBytes(32),
            headerKeyIniciador = CryptoPrimitives.randomBytes(32),
            headerKeyReceptor = CryptoPrimitives.randomBytes(32),
        )
        val dhB = CryptoPrimitives.generateX25519()
        return RatchetState.initSender(secretos, dhB.publicKey) to
            RatchetState.initReceiver(secretos, dhB.publicKey, dhB.jcaPrivate)
    }

    @Test
    fun las_cuatro_claves_de_cabecera_sobreviven_al_guardado() {
        val (a, _) = par()
        val vuelto = RatchetStateCodec.decode(RatchetStateCodec.encode(a))

        assertArrayEquals("hkSend", a.hkSend, vuelto.hkSend)
        assertArrayEquals("nhkSend", a.nhkSend, vuelto.nhkSend)
        assertArrayEquals("nhkRecv", a.nhkRecv, vuelto.nhkRecv)
        assertEquals("hkRecv sigue siendo null en el iniciador", a.hkRecv, vuelto.hkRecv)
        assertArrayEquals("rootKey", a.rootKey, vuelto.rootKey)
    }

    /**
     * La prueba que de verdad importa: una sesion guardada y recargada tiene
     * que seguir hablando con la otra punta, que no se reinicio.
     */
    @Test
    fun una_sesion_recargada_sigue_descifrando() {
        val (a, b) = par()
        val aad = "codec".toByteArray()

        val primero = encryptPacket(a, Packet.newMessage("antes".toByteArray()), aad)
        assertEquals("antes", String(decryptPacket(b, primero, aad).payload))

        // A se reinicia: su estado pasa por disco y vuelve.
        val aRecargada = RatchetStateCodec.decode(RatchetStateCodec.encode(a))

        val segundo = encryptPacket(aRecargada, Packet.newMessage("despues".toByteArray()), aad)
        assertEquals("despues", String(decryptPacket(b, segundo, aad).payload))

        // Y en el otro sentido, con B recargada tambien.
        val respuesta = encryptPacket(b, Packet.newMessage("vuelta".toByteArray()), aad)
        val bRecargada = RatchetStateCodec.decode(RatchetStateCodec.encode(b))
        assertEquals("vuelta", String(decryptPacket(aRecargada, respuesta, aad).payload))

        val ultimo = encryptPacket(bRecargada, Packet.newMessage("final".toByteArray()), aad)
        assertEquals("final", String(decryptPacket(aRecargada, ultimo, aad).payload))
    }

    /** Las claves de mensajes salteados se indexan ya por clave de cabecera. */
    fun claves_salteadas_sobreviven() {
        val (a, b) = par()
        val aad = "codec".toByteArray()
        val uno = encryptPacket(a, Packet.newMessage("uno".toByteArray()), aad)
        val dos = encryptPacket(a, Packet.newMessage("dos".toByteArray()), aad)

        // Llega el segundo primero: el primero queda como salteado.
        assertEquals("dos", String(decryptPacket(b, dos, aad).payload))
        assertTrue("debe haber una clave salteada", b.skippedKeys.size == 1)

        val bRecargada = RatchetStateCodec.decode(RatchetStateCodec.encode(b))
        assertEquals("uno", String(decryptPacket(bRecargada, uno, aad).payload))
    }

    @Test
    fun claves_salteadas_sobreviven_al_guardado() = claves_salteadas_sobreviven()

    /** Un estado de la version anterior se rechaza en vez de leerse a medias. */
    @Test
    fun un_estado_v1_se_rechaza() {
        val (a, _) = par()
        val v1 = RatchetStateCodec.encode(a).replace("\"v\":4", "\"v\":1")
        assertTrue("la prueba tiene que haber tocado la version", v1.contains("\"v\":1"))
        var lanzo = false
        try {
            RatchetStateCodec.decode(v1)
        } catch (e: Exception) {
            lanzo = true
        }
        assertTrue("un estado v1 no debe leerse", lanzo)
    }

    /**
     * Una sesion de 2.0.x (v2, sin carriles) **se acepta**: la sesion sigue,
     * con los carriles a cero, y el primer envio los arranca. Es lo que hace
     * que actualizar a 2.1 no rehaga ninguna conversacion.
     */
    @Test
    fun una_sesion_v2_se_acepta_con_los_carriles_a_cero() {
        val (a, b) = par()
        val aad = "codec".toByteArray()
        assertEquals("hola", String(decryptPacket(b, encryptPacket(a, Packet.newMessage("hola".toByteArray()), aad), aad).payload))

        // Un v2 de verdad: los campos en hexadecimal, como los escribia la 2.0.
        val json = aHexadecimal(org.json.JSONObject(RatchetStateCodec.encode(b)))
        json.put("v", 2)
        json.remove("pq")
        val bDe20 = RatchetStateCodec.decode(json.toString())

        assertEquals("carril propio a cero", 1, bDe20.pq.mi.epoca)
        assertTrue("sin clave todavia", bDe20.pq.mi.semilla == null)
        assertEquals("nada plegado", 0, bDe20.pq.mi.plegadas)
        assertTrue("la ficha dira pendiente", !bDe20.pq.curada())

        // Y habla: el primer envio genera la clave del carril.
        val vuelta = encryptPacket(bDe20, Packet.newMessage("sigo".toByteArray()), aad)
        assertEquals("sigo", String(decryptPacket(a, vuelta, aad).payload))
        assertTrue("el carril arranca con el primer envio", bDe20.pq.mi.semilla != null)
    }

    /** Lo que escribia la 2.0/2.1: los campos del ratchet en hexadecimal (los de `pq` ya iban en Base64). */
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

    /** Un v3 (2.1) tambien se acepta: hexadecimal y con carriles, sin claves de sobre. */
    @Test
    fun una_sesion_v3_se_acepta_sin_claves_de_sobre() {
        val (a, b) = par()
        val aad = "codec".toByteArray()
        decryptPacket(b, encryptPacket(a, Packet.newMessage("hola".toByteArray()), aad), aad)
        val json = aHexadecimal(org.json.JSONObject(RatchetStateCodec.encode(b)))
        json.put("v", 3)
        for (k in listOf("sobre_send", "nsobre_send", "sobre_recv", "nsobre_recv")) json.remove(k)
        val bDe21 = RatchetStateCodec.decode(json.toString())
        assertTrue("sin claves de sobre todavia", bDe21.claveDeSobreParaSellar() == null)
        assertEquals("los carriles se conservan", b.pq.mi.epoca, bDe21.pq.mi.epoca)
        val vuelta = encryptPacket(bDe21, Packet.newMessage("sigo".toByteArray()), aad)
        assertEquals("sigo", String(decryptPacket(a, vuelta, aad).payload))
    }

    /** Las claves de sobre (2.2) y la de cada clave saltada sobreviven al disco. */
    @Test
    fun las_claves_de_sobre_sobreviven_al_codec() {
        val (a, b) = par()
        val aad = "codec".toByteArray()
        val uno = encryptPacket(a, Packet.newMessage("uno".toByteArray()), aad)
        val dos = encryptPacket(a, Packet.newMessage("dos".toByteArray()), aad)
        decryptPacket(b, dos, aad)
        decryptPacket(a, encryptPacket(b, Packet.newMessage("r".toByteArray()), aad), aad)
        val copia = RatchetStateCodec.decode(RatchetStateCodec.encode(b))
        assertArrayEquals("sobre_send", b.sobreSend, copia.sobreSend)
        assertArrayEquals("nsobre_send", b.nsobreSend, copia.nsobreSend)
        assertArrayEquals("sobre_recv", b.sobreRecv, copia.sobreRecv)
        assertArrayEquals("nsobre_recv", b.nsobreRecv, copia.nsobreRecv)
        assertEquals("una clave saltada", 1, copia.skippedKeys.size)
        assertArrayEquals("con su clave de sobre", b.skippedKeys[0].sobreKey, copia.skippedKeys[0].sobreKey)
        assertEquals("y las mismas con que abrir", b.clavesDeSobreParaAbrir().size, copia.clavesDeSobreParaAbrir().size)
        assertEquals("uno", String(decryptPacket(copia, uno, aad).payload))
    }

    /**
     * Los carriles pasan por disco en **cada** paquete. Se recorre una
     * conversacion entera con los dos lados recargandose a cada paso, y al
     * final los carriles tienen que haber cerrado igual que en memoria.
     */
    @Test
    fun los_carriles_sobreviven_al_disco_en_cada_paso() {
        var (a, b) = par()
        val aad = "codec".toByteArray()
        fun RatchetState.porDisco() = RatchetStateCodec.decode(RatchetStateCodec.encode(this))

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
        assertTrue("la fecha de activacion sobrevive", a.porDisco().pq.activaDesde == a.pq.activaDesde && a.pq.activaDesde > 0)

        // Campo a campo, en el momento mas cargado: publica y encapsulado en vuelo.
        val copia = a.porDisco()
        assertEquals(a.pq.mi.epoca, copia.pq.mi.epoca)
        assertArrayEquals("semilla", a.pq.mi.semilla, copia.pq.mi.semilla)
        assertArrayEquals("pk", a.pq.mi.pk, copia.pq.mi.pk)
        assertEquals(a.pq.mi.cursor.enviadoHasta, copia.pq.mi.cursor.enviadoHasta)
        assertEquals(a.pq.mi.cursor.confirmado, copia.pq.mi.cursor.confirmado)
        assertEquals(a.pq.mi.plegadas, copia.pq.mi.plegadas)
        assertEquals(a.pq.su.pkEsperada, copia.pq.su.pkEsperada)
        assertEquals(a.pq.su.ctEpoca, copia.pq.su.ctEpoca)
        assertEquals(a.pq.su.reflejadas, copia.pq.su.reflejadas)
        assertArrayEquals("ct", a.pq.su.ct, copia.pq.su.ct)
        assertArrayEquals("ss suyo pendiente", a.pq.su.ssPendiente, copia.pq.su.ssPendiente)
        assertEquals(a.pq.su.pk?.prefijo() ?: -1, copia.pq.su.pk?.prefijo() ?: -1)
        assertEquals(a.pq.mi.ct?.rangos?.size ?: -1, copia.pq.mi.ct?.rangos?.size ?: -1)
    }
}
