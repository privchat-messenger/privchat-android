package es.secureaudit.p2pmsg.crypto

import es.secureaudit.p2pmsg.assertTrue

private fun secretosDePrueba() = SessionSecrets(
    rootKey = CryptoPrimitives.randomBytes(32),
    headerKeyIniciador = CryptoPrimitives.randomBytes(32),
    headerKeyReceptor = CryptoPrimitives.randomBytes(32),
)

private fun setupRatchetPair(): Pair<RatchetState, RatchetState> {
    val secretos = secretosDePrueba()
    val bobDh = CryptoPrimitives.generateX25519()
    val alice = RatchetState.initSender(secretos, bobDh.publicKey)
    val bob = RatchetState.initReceiver(secretos, bobDh.publicKey, bobDh.jcaPrivate)
    return alice to bob
}

fun test_ratchet_sequential_messages_alice_to_bob() {
    val (alice, bob) = setupRatchetPair()
    val aad = "test-session".toByteArray()
    val ct1 = alice.encrypt("Hola Bob".toByteArray(), aad, 0)
    val pt1 = bob.decrypt(ct1, aad).plaintext
    assertTrue(String(pt1) == "Hola Bob", "primer mensaje debe descifrar correctamente")
}

fun test_ratchet_out_of_order_messages_are_recovered() {
    val (alice, bob) = setupRatchetPair()
    val aad = "test-session".toByteArray()
    val ct3 = alice.encrypt("Mensaje tres".toByteArray(), aad, 0)
    val ct4 = alice.encrypt("Mensaje cuatro".toByteArray(), aad, 0)
    val pt4 = bob.decrypt(ct4, aad).plaintext
    assertTrue(String(pt4) == "Mensaje cuatro", "mensaje 4 debe descifrar")
    val pt3 = bob.decrypt(ct3, aad).plaintext
    assertTrue(String(pt3) == "Mensaje tres", "mensaje 3 debe recuperarse")
}

fun test_ratchet_bidirectional_dh_ratchet_provides_post_compromise_security() {
    val (alice, bob) = setupRatchetPair()
    val aad = "test-session".toByteArray()
    val rootBefore = alice.rootKey.copyOf()
    val ct1 = alice.encrypt("Hola".toByteArray(), aad, 0)
    bob.decrypt(ct1, aad)
    val ct2 = bob.encrypt("Respuesta de Bob".toByteArray(), aad, 0)
    val pt2 = alice.decrypt(ct2, aad).plaintext
    assertTrue(String(pt2) == "Respuesta de Bob", "la respuesta de Bob debe descifrar")
    assertTrue(!alice.rootKey.contentEquals(rootBefore), "la root key debe cambiar")
}

fun test_ratchet_multiple_round_trips_keep_working() {
    val (alice, bob) = setupRatchetPair()
    val aad = "test-session".toByteArray()
    var senderTurn = alice
    var receiverTurn = bob
    for (i in 1..10) {
        val ct = senderTurn.encrypt("mensaje numero $i".toByteArray(), aad, 0)
        val pt = receiverTurn.decrypt(ct, aad).plaintext
        assertTrue(String(pt) == "mensaje numero $i", "ronda $i debe descifrar")
        val tmp = senderTurn
        senderTurn = receiverTurn
        receiverTurn = tmp
    }
}

fun test_ratchet_tampered_ciphertext_fails_to_decrypt() {
    val (alice, bob) = setupRatchetPair()
    val aad = "test-session".toByteArray()
    val ct = alice.encrypt("mensaje original".toByteArray(), aad, 0)
    val tampered = ct.copyOf()
    tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 0xFF).toByte()
    var threw = false
    try {
        bob.decrypt(tampered, aad)
    } catch (e: Exception) {
        threw = true
    }
    assertTrue(threw, "manipulado debe fallar")
}

// ---------------- Cabecera cifrada ----------------

/**
 * La propiedad por la que se cifro la cabecera: **ningun byte constante** entre
 * mensajes consecutivos de la misma cadena de envio.
 *
 * Antes fallaba de forma escandalosa: los 32 de `dhPub` mas el bucket mas los
 * bytes altos de los contadores coincidian siempre, en desplazamiento fijo.
 */
fun test_ratchet_header_encryption_leaves_no_constant_bytes() {
    val (alice, _) = setupRatchetPair()
    val aad = "test-session".toByteArray()
    val paquetes = (1..5).map { alice.encrypt("mensaje $it".toByteArray(), aad, 0) }

    val n = paquetes.minOf { it.size }
    var constantes = 0
    for (i in 0 until n) {
        if (paquetes.all { it[i] == paquetes[0][i] }) constantes++
    }
    // Con 5 paquetes, que un byte coincida por azar en los cinco tiene
    // probabilidad 1/256^4: en 1100 bytes eso es ~0. Cualquier constante que
    // aparezca aqui es estructural, no casualidad.
    assertTrue(constantes == 0, "no debe quedar ningun byte constante, hay $constantes")
}

/** Y la cabecera no se puede trasplantar de un paquete a otro. */
fun test_ratchet_header_cannot_be_moved_to_another_body() {
    val (alice, bob) = setupRatchetPair()
    val aad = "test-session".toByteArray()
    val uno = alice.encrypt("mensaje uno".toByteArray(), aad, 0)
    val dos = alice.encrypt("mensaje dos".toByteArray(), aad, 0)

    val frankenstein = uno.copyOfRange(0, ENCRYPTED_HEADER_SIZE) +
        dos.copyOfRange(ENCRYPTED_HEADER_SIZE, dos.size)
    var threw = false
    try {
        bob.decrypt(frankenstein, aad)
    } catch (e: Exception) {
        threw = true
    }
    assertTrue(threw, "una cabecera pegada a otro cuerpo no debe descifrar")

    // Y el estado tiene que haber quedado intacto: los dos originales siguen
    // descifrando en orden.
    assertTrue(String(bob.decrypt(uno, aad).plaintext) == "mensaje uno", "el original sigue valiendo")
    assertTrue(String(bob.decrypt(dos, aad).plaintext) == "mensaje dos", "y el segundo tambien")
}

/** Un tercero con la clave de cabecera equivocada no lee nada de la cabecera. */
fun test_ratchet_header_is_unreadable_without_the_header_key() {
    val (alice, _) = setupRatchetPair()
    val aad = "test-session".toByteArray()
    val paquete = alice.encrypt("hola".toByteArray(), aad, 0)
    val cabecera = paquete.copyOfRange(0, ENCRYPTED_HEADER_SIZE)

    var abrio = false
    try {
        CryptoPrimitives.aeadDecrypt(CryptoPrimitives.randomBytes(32), aad, cabecera)
        abrio = true
    } catch (e: Exception) {
        // esperado
    }
    assertTrue(!abrio, "la cabecera no debe abrirse con otra clave")
    // Y el dhPub no asoma en claro en ninguna parte del paquete.
    val dhPub = alice.dhSelfPublic
    var encontrado = false
    for (i in 0..paquete.size - dhPub.size) {
        if (paquete.copyOfRange(i, i + dhPub.size).contentEquals(dhPub)) encontrado = true
    }
    assertTrue(!encontrado, "dhPub no debe aparecer en claro dentro del paquete")
}
