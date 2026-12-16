package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.crypto.*

fun test_session_full_pipeline_x3dh_ratchet_framing() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val bobGenerated = PrekeyBundle.generate(bob)
    val (rootAlice, initialMsg) = X3DH.initiate(alice, bobGenerated.bundle)
    val rootBob = X3DH.respond(bobGenerated.signedPrekeyPrivateJca, bobGenerated.oneTimePrekeysPrivate, bob, initialMsg, bobGenerated.kemPrivate)
    val bobDh = CryptoPrimitives.generateX25519()
    val stateAlice = RatchetState.initSender(rootAlice, bobDh.publicKey)
    val stateBob = RatchetState.initReceiver(rootBob, bobDh.publicKey, bobDh.jcaPrivate)
    val aad = "test".toByteArray()
    val packet = Packet.newMessage("mensaje".toByteArray())
    val wire = encryptPacket(stateAlice, packet, aad)
    val recovered = decryptPacket(stateBob, wire, aad)
    assertTrue(String(recovered.payload) == "mensaje", "pipeline completa")
}

fun test_session_wire_size_is_constant_for_different_text_lengths() {
    val (stateA, stateB) = setupSessionPair()
    val aad = "test".toByteArray()
    val wireShort = encryptPacket(stateA, Packet.newMessage("a".toByteArray()), aad)
    val wireLong = encryptPacket(stateA, Packet.newMessage("x".repeat(500).toByteArray()), aad)
    assertTrue(wireShort.size == wireLong.size, "wire size constante")
}

private fun setupSessionPair(): Pair<RatchetState, RatchetState> {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val bobGenerated = PrekeyBundle.generate(bob)
    val (rootAlice, initialMsg) = X3DH.initiate(alice, bobGenerated.bundle)
    val rootBob = X3DH.respond(bobGenerated.signedPrekeyPrivateJca, bobGenerated.oneTimePrekeysPrivate, bob, initialMsg, bobGenerated.kemPrivate)
    val bobDh = CryptoPrimitives.generateX25519()
    val stateAlice = RatchetState.initSender(rootAlice, bobDh.publicKey)
    val stateBob = RatchetState.initReceiver(rootBob, bobDh.publicKey, bobDh.jcaPrivate)
    return stateAlice to stateBob
}

fun test_session_ack_roundtrip() {
    val (stateA, stateB) = setupSessionPair()
    val origMsgId = CryptoPrimitives.randomBytes(16)
    val ackPacket = Packet.newAck(origMsgId)
    val aad = "ack-test".toByteArray()

    val wire = encryptPacket(stateA, ackPacket, aad)
    val recovered = decryptPacket(stateB, wire, aad)

    assertTrue(recovered.msgType == MsgType.ACK, "debe ser un ACK")
    val recoveredId = Packet.parseAckPayload(recovered.payload)
    val expectedId = origMsgId.joinToString("") { "%02x".format(it) }
    assertTrue(recoveredId == expectedId, "ID de ack debe coincidir")
}

/**
 * El emisor manda varios paquetes que el receptor **nunca ve** —se pierden en
 * la red, o el receptor todavia no tenia sesion y los descarto— y despues uno
 * que si llega.
 *
 * Es exactamente lo que produce el trafico de relleno cuando se envia antes de
 * que el otro extremo haya establecido la sesion: la cadena de envio avanza,
 * la de recepcion no. Si el ratchet no sabe recuperar ese hueco, el primer
 * mensaje real de una conversacion nueva no se descifra nunca.
 */
fun test_ratchet_recovers_when_the_first_packets_never_arrive() {
    val (stateA, stateB) = setupSessionPair()
    val aad = "test".toByteArray()

    // Cinco paquetes al vacio: se cifran y se tiran.
    repeat(5) { encryptPacket(stateA, Packet.newDummy(), aad) }

    val wire = encryptPacket(stateA, Packet.newMessage("primero que llega".toByteArray()), aad)
    val recovered = decryptPacket(stateB, wire, aad)

    assertTrue(
        String(recovered.payload) == "primero que llega",
        "el receptor debe saltarse los paquetes perdidos y descifrar el que llega",
    )
}

/** Y despues de recuperarse, la conversacion tiene que seguir en orden. */
fun test_ratchet_keeps_working_after_recovering_a_gap() {
    val (stateA, stateB) = setupSessionPair()
    val aad = "test".toByteArray()

    repeat(3) { encryptPacket(stateA, Packet.newDummy(), aad) }
    decryptPacket(stateB, encryptPacket(stateA, Packet.newMessage("uno".toByteArray()), aad), aad)

    val segundo = decryptPacket(stateB, encryptPacket(stateA, Packet.newMessage("dos".toByteArray()), aad), aad)
    assertTrue(String(segundo.payload) == "dos", "el siguiente mensaje debe seguir descifrandose")
}

/**
 * Un duplicado no puede romper la conversacion.
 *
 * Cuando se pierde un ACK, la cola de reintentos retransmite **los mismos
 * bytes** —tiene que hacerlo, volver a cifrar desincronizaria el ratchet— y el
 * receptor ya gasto esa clave. Ese duplicado debe rechazarse **sin tocar el
 * estado**: si adelanta la cadena de recepcion, todos los mensajes siguientes
 * dejan de descifrarse y la conversacion queda muerta para siempre.
 */
fun test_ratchet_survives_a_duplicate_message() {
    val (stateA, stateB) = setupSessionPair()
    val aad = "test".toByteArray()

    val primero = encryptPacket(stateA, Packet.newMessage("uno".toByteArray()), aad)
    assertTrue(String(decryptPacket(stateB, primero, aad).payload) == "uno", "el primero debe llegar")

    // El mismo paquete otra vez: se rechaza.
    val rechazado = try {
        decryptPacket(stateB, primero, aad)
        false
    } catch (e: Exception) {
        true
    }
    assertTrue(rechazado, "un duplicado no puede descifrarse dos veces")

    // Y la conversacion sigue viva, que es lo que de verdad se prueba aqui.
    val segundo = encryptPacket(stateA, Packet.newMessage("dos".toByteArray()), aad)
    assertTrue(
        String(decryptPacket(stateB, segundo, aad).payload) == "dos",
        "tras un duplicado, el siguiente mensaje legitimo debe seguir descifrandose",
    )
}

/** Lo mismo con un paquete manipulado: rechazarlo no puede costar la sesion. */
fun test_ratchet_survives_a_tampered_message() {
    val (stateA, stateB) = setupSessionPair()
    val aad = "test".toByteArray()

    val bueno = encryptPacket(stateA, Packet.newMessage("intacto".toByteArray()), aad)
    val manipulado = bueno.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }

    val rechazado = try {
        decryptPacket(stateB, manipulado, aad)
        false
    } catch (e: Exception) {
        true
    }
    assertTrue(rechazado, "un paquete manipulado debe rechazarse")

    assertTrue(
        String(decryptPacket(stateB, bueno, aad).payload) == "intacto",
        "y el original debe seguir descifrandose despues",
    )
}

/** Con la carga al tope del bucket no hay hueco: no hay remolque, y la sesion sigue. */
fun test_session_without_free_room_sends_no_trailer_and_still_works() {
    val (a, b) = setupSessionPair()
    val aad = "test".toByteArray()
    for (largo in listOf(capacidadBucket("TEXT"), capacidadBucket("TEXT") - 20, capacidadBucket("TEXT") - 60, 900)) {
        val wire = encryptPacket(a, Packet.newMessage(ByteArray(largo)), aad)
        assertTrue(wire.size == wireSize("TEXT") + ENCRYPTED_HEADER_SIZE, "mismo tamaño de siempre con carga de $largo")
        assertTrue(decryptPacket(b, wire, aad).payload.size == largo, "descifra con carga de $largo")
    }
    assertTrue(a.pq.mi.semilla != null, "el carril propio arranca aunque no haya sitio: la clave se genera al primer envio")
}
