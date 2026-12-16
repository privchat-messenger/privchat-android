package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair

private fun handshakeOf(sender: IdentityKeyPair) = HandshakeBlock(
    senderEd25519 = sender.publicBundle().ed25519Public,
    senderMlDsa = sender.publicBundle().mlDsaPublic,
    senderX25519 = sender.publicBundle().x25519Public,
    ephemeralPublic = CryptoPrimitives.randomBytes(32),
    usedOneTimePrekey = CryptoPrimitives.randomBytes(32),
    senderAddress = "eochgi3alnzonaqtc5xjix5ulnquqbmxngjbrzrejvwjed2wierguryd.onion",
    inviteId = "fedcba9876543210fedcba9876543210",
    kemCiphertext = CryptoPrimitives.randomBytes(es.secureaudit.p2pmsg.crypto.MlKem.CIPHERTEXT_BYTES),
)

fun test_sealed_sender_roundtrip_with_and_without_handshake() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val sessionBytes = CryptoPrimitives.randomBytes(256)

    for (handshake in listOf(handshakeOf(alice), null)) {
        val sealed = Envelope.seal(
            recipientX25519Public = bob.publicBundle().x25519Public,
            senderPeerId = alice.peerId,
            handshake = handshake,
            sessionBytes = sessionBytes,
        )
        val opened = Envelope.open(bob.x25519.jcaPrivate, sealed)

        assertTrue(opened.senderPeerId == alice.peerId, "el destinatario debe recuperar quien envia")
        assertArrayEquals(opened.sessionBytes, sessionBytes, "los bytes de sesion salen intactos")
        if (handshake == null) {
            assertTrue(opened.handshake == null, "sin handshake debe seguir sin handshake")
        } else {
            val recovered = opened.handshake ?: throw AssertionError("el handshake debe sobrevivir")
            assertArrayEquals(recovered.senderEd25519, handshake.senderEd25519, "clave Ed25519")
            assertArrayEquals(recovered.senderMlDsa, handshake.senderMlDsa, "clave ML-DSA (2.0)")
            assertTrue(recovered.senderAddress == handshake.senderAddress, "direccion de vuelta")
            assertTrue(recovered.inviteId == handshake.inviteId, "identificador de la invitacion")
        }
    }
}

/**
 * La propiedad que justifica todo esto: un observador del sobre no puede
 * distinguir de quien viene. Antes el peer_id iba en claro y bastaba para
 * correlacionar sobres del mismo emisor sin leer nada.
 */
fun test_sealed_sender_does_not_leak_the_peer_id_in_the_clear() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()

    val sealed = Envelope.seal(
        recipientX25519Public = bob.publicBundle().x25519Public,
        senderPeerId = alice.peerId,
        handshake = handshakeOf(alice),
        sessionBytes = CryptoPrimitives.randomBytes(128),
    )

    val peerIdBytes = ByteArray(16) { alice.peerId.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    assertTrue(!contains(sealed, peerIdBytes), "el peer_id no puede aparecer en claro en el sobre")
    assertTrue(
        !contains(sealed, alice.publicBundle().ed25519Public),
        "ni la clave de identidad del emisor, que va dentro del handshake",
    )
}

/** Dos sobres del mismo emisor al mismo destinatario no deben parecerse. */
fun test_sealed_sender_is_unlinkable_between_messages() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val sessionBytes = CryptoPrimitives.randomBytes(64)

    val first = Envelope.seal(bob.publicBundle().x25519Public, alice.peerId, null, sessionBytes)
    val second = Envelope.seal(bob.publicBundle().x25519Public, alice.peerId, null, sessionBytes)

    // Version(1) aparte, no puede haber ningun byte estable comun: ni la
    // efimera ni la cabecera sellada se repiten.
    val prefixLength = 1 + 32 + 2
    assertTrue(
        !first.copyOfRange(1, prefixLength).contentEquals(second.copyOfRange(1, prefixLength)),
        "cada sobre lleva una clave efimera nueva",
    )
    assertTrue(
        !first.contentEquals(second),
        "dos sobres identicos en contenido deben verse distintos por fuera",
    )
}

fun test_sealed_sender_cannot_be_opened_by_anyone_else() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val eve = IdentityKeyPair.generate()

    val sealed = Envelope.seal(
        bob.publicBundle().x25519Public,
        alice.peerId,
        null,
        CryptoPrimitives.randomBytes(64),
    )
    assertTrue(rejects { Envelope.open(eve.x25519.jcaPrivate, sealed) }, "un tercero no puede abrirlo")
}

/**
 * El AAD ata la cabecera a su contenido: recortarla y pegarla delante de otro
 * `session_bytes` tiene que fallar.
 */
fun test_sealed_header_cannot_be_transplanted_onto_another_payload() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()

    val original = Envelope.seal(
        bob.publicBundle().x25519Public,
        alice.peerId,
        null,
        CryptoPrimitives.randomBytes(64),
    )
    val headerLength = 1 + 32 + 2 + ((original[33].toInt() and 0xFF shl 8) or (original[34].toInt() and 0xFF))
    val transplanted = original.copyOfRange(0, headerLength) + CryptoPrimitives.randomBytes(64)

    assertTrue(
        rejects { Envelope.open(bob.x25519.jcaPrivate, transplanted) },
        "la cabecera no puede reutilizarse con otro contenido",
    )
}

fun test_sealed_sender_rejects_unknown_version() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val sealed = Envelope.seal(
        bob.publicBundle().x25519Public,
        alice.peerId,
        null,
        CryptoPrimitives.randomBytes(32),
    )
    sealed[0] = 99
    assertTrue(rejects { Envelope.open(bob.x25519.jcaPrivate, sealed) }, "version desconocida rechazada")
}

private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
    if (needle.isEmpty() || needle.size > haystack.size) return false
    outer@ for (start in 0..haystack.size - needle.size) {
        for (i in needle.indices) {
            if (haystack[start + i] != needle[i]) continue@outer
        }
        return true
    }
    return false
}

private fun rejects(block: () -> Unit): Boolean = try {
    block()
    false
} catch (e: EnvelopeError) {
    true
}


/**
 * El corte limpio con la 1.x (docs/diseno-firmas-postcuanticas.md §4.4): un
 * sobre con la version vieja se descarta AQUI, con «version no soportada», y
 * no mas adentro fallando el AEAD y contando como sesion rota.
 */
fun test_envelope_of_previous_version_is_rejected_by_version() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val viejo = Envelope.seal(
        bob.publicBundle().x25519Public, alice.peerId, null, CryptoPrimitives.randomBytes(64),
        version = Envelope.VERSION_1X,
    )
    assertTrue(viejo[0] == Envelope.VERSION_1X, "el sobre de despedida lleva la version 2")
    val error = try {
        Envelope.open(bob.x25519.jcaPrivate, viejo)
        null
    } catch (e: EnvelopeError) {
        e.message
    }
    assertTrue(error != null && error.contains("no soportada"), "un sobre de 1.x se rechaza por version: $error")
    val nuevo = Envelope.seal(bob.publicBundle().x25519Public, alice.peerId, null, CryptoPrimitives.randomBytes(64))
    assertTrue(nuevo[0] == Envelope.VERSION && Envelope.VERSION == 3.toByte(), "los sobres de 2.0 llevan la version 3")
}
