package es.secureaudit.p2pmsg.storage

import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair

private fun roundtrip(identity: IdentityKeyPair): IdentityKeyPair =
    IdentityCodec.decode(IdentityCodec.encode(identity))

fun test_identity_roundtrip_preserves_peer_id_and_fingerprint() {
    val original = IdentityKeyPair.generate()
    val restored = roundtrip(original)
    assertTrue(restored.peerId == original.peerId, "el peer_id debe sobrevivir a la persistencia")
    assertTrue(
        restored.publicBundle().fingerprint() == original.publicBundle().fingerprint(),
        "el fingerprint debe sobrevivir a la persistencia",
    )
    assertArrayEquals(
        restored.publicBundle().x25519Public,
        original.publicBundle().x25519Public,
        "la clave publica X25519 debe sobrevivir a la persistencia",
    )
}

fun test_restored_identity_signature_verifies_against_original_public_key() {
    val original = IdentityKeyPair.generate()
    val restored = roundtrip(original)
    val data = "mensaje firmado tras reiniciar la app".toByteArray()
    val signature = restored.sign(data)
    assertTrue(
        original.publicBundle().verify(data, signature),
        "las dos claves privadas restauradas deben firmar como las originales",
    )
    assertArrayEquals(restored.mlDsaPublic, original.mlDsaPublic, "la publica ML-DSA sobrevive")
}

fun test_restored_identity_x25519_agrees_with_peer() {
    val original = IdentityKeyPair.generate()
    val restored = roundtrip(original)
    val peer = CryptoPrimitives.generateX25519()
    val fromRestored = CryptoPrimitives.x25519Agree(restored.x25519.jcaPrivate, peer.publicKey)
    val fromPeer = CryptoPrimitives.x25519Agree(peer.jcaPrivate, original.publicBundle().x25519Public)
    assertArrayEquals(fromRestored, fromPeer, "el DH debe seguir funcionando con la clave restaurada")
}

fun test_restored_identity_prekey_bundle_still_verifies() {
    val original = IdentityKeyPair.generate()
    val restored = roundtrip(original)
    val generated = es.secureaudit.p2pmsg.crypto.PrekeyBundle.generate(restored, numOneTime = 3)
    assertTrue(generated.bundle.verify(), "el bundle firmado por la identidad restaurada debe verificar")
}

fun test_corrupt_identity_blob_is_rejected_instead_of_silently_regenerating() {
    val blob = IdentityCodec.encode(IdentityKeyPair.generate())

    val badMagic = blob.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
    assertTrue(rejects(badMagic), "una cabecera invalida debe rechazarse")

    val truncated = blob.copyOf(blob.size / 2)
    assertTrue(rejects(truncated), "un blob truncado debe rechazarse")

    val trailingGarbage = blob + byteArrayOf(0, 1, 2)
    assertTrue(rejects(trailingGarbage), "bytes sobrantes deben rechazarse")

    val badVersion = blob.copyOf().also { it[4] = 99 }
    assertTrue(rejects(badVersion), "una version desconocida debe rechazarse")
}

private fun rejects(blob: ByteArray): Boolean = try {
    IdentityCodec.decode(blob)
    false
} catch (e: CorruptIdentityException) {
    true
}

/**
 * Un blob de la 1.x (version 1, cinco campos) NO es corrupcion: es la
 * identidad de una instalacion anterior, y el codec la devuelve como
 * [IdentidadDeVersionAnterior] con el peer_id que tenia — lo unico que la
 * migracion necesita de ella (docs/diseno-firmas-postcuanticas.md §3.4).
 */
fun test_a_1x_identity_blob_is_recognised_with_its_old_peer_id() {
    val ed = CryptoPrimitives.generateEd25519()
    val x = CryptoPrimitives.generateX25519()
    val campos = listOf(
        ed.publicKeyRaw,
        CryptoPrimitives.ed25519PublicToX509(ed.jcaPublic),
        CryptoPrimitives.ed25519PrivateToPkcs8(ed.jcaPrivate),
        x.publicKey,
        CryptoPrimitives.x25519PrivateToPkcs8(x.jcaPrivate),
    )
    val buf = java.nio.ByteBuffer.allocate(5 + campos.sumOf { 2 + it.size })
    buf.put("PCID".toByteArray()).put(1)
    for (c in campos) buf.putShort(c.size.toShort()).put(c)
    val peerIdViejo = try {
        IdentityCodec.decode(buf.array())
        null
    } catch (e: IdentidadDeVersionAnterior) {
        e.peerIdViejo
    }
    val esperado = java.security.MessageDigest.getInstance("SHA-256").digest(ed.publicKeyRaw)
        .joinToString("") { "%02x".format(it) }.take(32)
    assertTrue(peerIdViejo == esperado, "el peer_id de 1.x era sha256(ed25519)[0..16]: $peerIdViejo")
    assertTrue(IdentityCodec.versionDe(buf.array()) == 1.toByte(), "versionDe dice 1")
    assertTrue(IdentityCodec.versionDe(IdentityCodec.encode(IdentityKeyPair.generate())) == 2.toByte(), "y 2 para las nuevas")
}
