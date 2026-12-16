package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.crypto.RatchetState
import es.secureaudit.p2pmsg.crypto.X3DH

/** Arranque real de una sesion: X3DH y ratchets, sin atajos de test. */
private fun bootstrapPair(
    alice: IdentityKeyPair,
    bob: IdentityKeyPair,
): Pair<RatchetState, RatchetState> {
    val bobBundle = PrekeyBundle.generate(bob)
    val (rootAlice, initial) = X3DH.initiate(alice, bobBundle.bundle)
    val rootBob = X3DH.respond(
        bobBundle.signedPrekeyPrivateJca,
        bobBundle.oneTimePrekeysPrivate,
        bob,
        initial,
        bobBundle.kemPrivate,
    )
    return RatchetState.initSender(rootAlice, bobBundle.bundle.signedPrekeyPublic) to
        RatchetState.initReceiver(
            rootBob,
            bobBundle.bundle.signedPrekeyPublic,
            bobBundle.signedPrekeyPrivateJca,
        )
}

/**
 * El AAD lleva el par (emisor, destinatario). Un paquete reenviado a otro
 * destinatario no debe descifrar aunque el atacante conserve el ciphertext
 * intacto: es lo que impide reutilizar un mensaje capturado contra un
 * tercero.
 */
fun test_packet_does_not_decrypt_under_a_different_conversation_aad() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val (stateAlice, stateBob) = bootstrapPair(alice, bob)

    val wire = encryptPacket(
        stateAlice,
        Packet.newMessage("secreto".toByteArray()),
        conversationAad(alice.peerId, bob.peerId),
    )

    val failed = try {
        // Mismo ciphertext, presentado como si fuese para otro destinatario.
        decryptPacket(stateBob, wire, conversationAad(alice.peerId, "f".repeat(32)))
        false
    } catch (e: Exception) {
        true
    }
    assertTrue(failed, "el AEAD debe rechazar un paquete con AAD de otra conversacion")
}

/** Y con el AAD correcto la misma pipeline si descifra. */
fun test_full_pipeline_between_two_peers_with_real_x3dh_bootstrap() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val (stateAlice, stateBob) = bootstrapPair(alice, bob)

    val aad = conversationAad(alice.peerId, bob.peerId)
    val wire = encryptPacket(stateAlice, Packet.newMessage("hola bob".toByteArray()), aad)
    val recovered = decryptPacket(stateBob, wire, aad)
    assertTrue(String(recovered.payload) == "hola bob", "el arranque real del ratchet debe descifrar")
}
