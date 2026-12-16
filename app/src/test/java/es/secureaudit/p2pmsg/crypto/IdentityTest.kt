package es.secureaudit.p2pmsg.crypto

import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.assertTrue

fun test_identity_peer_id_is_deterministic_from_public_key() {
    val alice = IdentityKeyPair.generate()
    assertTrue(alice.peerId == alice.publicBundle().peerId, "peer_id debe ser determinista")
    assertTrue(alice.peerId.length == 32, "peer_id largo correcto")
    assertTrue(alice.peerId == PublicIdentity.peerIdDeHash(alice.publicBundle().idHash), "el peer_id sale del id_hash")
}

/** Las tres claves son la identidad: cambiar cualquiera cambia el peer_id (2.0, §3.3). */
fun test_identity_peer_id_covers_all_three_keys() {
    val alice = IdentityKeyPair.generate().publicBundle()
    val otra = IdentityKeyPair.generate().publicBundle()
    val soloEd = PublicIdentity(otra.ed25519Public, alice.mlDsaPublic, alice.x25519Public)
    val soloPq = PublicIdentity(alice.ed25519Public, otra.mlDsaPublic, alice.x25519Public)
    val soloX = PublicIdentity(alice.ed25519Public, alice.mlDsaPublic, otra.x25519Public)
    assertTrue(soloEd.peerId != alice.peerId, "otra Ed25519 es otra persona")
    assertTrue(soloPq.peerId != alice.peerId, "otra ML-DSA es otra persona: la PQ esta DENTRO de la identidad")
    assertTrue(soloX.peerId != alice.peerId, "otra X25519 es otra persona")
    assertTrue(PublicIdentity.fromBytes(alice.bytes) == alice, "la identidad serializada va y vuelve")
    assertTrue(alice.bytes.size == PublicIdentity.BYTES && PublicIdentity.BYTES == 2016, "2016 bytes de identidad")
}

fun test_identity_fingerprint_is_stable_and_grouped() {
    val alice = IdentityKeyPair.generate()
    val fp1 = alice.publicBundle().fingerprint()
    val fp2 = alice.publicBundle().fingerprint()
    assertTrue(fp1 == fp2, "fingerprint estable")
    assertTrue(fp1.split(" ").size == 6, "fingerprint grupos")
    // Sale del id_hash: quien solo tenga el hash (el QR compacto) calcula la misma.
    assertTrue(fp1 == PublicIdentity.fingerprintDeHash(alice.publicBundle().idHash), "la huella sale del id_hash")
    // Y no comparte digitos con el peer_id: son dos hashes con etiqueta distinta.
    assertTrue(!fp1.replace(" ", "").contains(alice.peerId.take(6)), "la huella no lleva el peer_id dentro")
}

fun test_hybrid_signature_needs_both_halves() {
    val alice = IdentityKeyPair.generate()
    val datos = "un mensaje cualquiera".toByteArray()
    val firma = alice.sign(datos)
    assertTrue(firma.size == FirmaHibrida.BYTES && FirmaHibrida.BYTES == 64 + 3309, "64 de Ed25519 y 3309 de ML-DSA-65")
    assertTrue(alice.publicBundle().verify(datos, firma), "la firma hibrida verifica")
    assertTrue(!alice.publicBundle().verify("otro".toByteArray(), firma), "sobre otro mensaje no")

    // Romper la mitad Ed25519: no vale.
    val sinEd = firma.copyOf().also { it[3] = (it[3].toInt() xor 0xFF).toByte() }
    assertTrue(!alice.publicBundle().verify(datos, sinEd), "sin la Ed25519 no verifica")
    // Romper la mitad ML-DSA: tampoco. Nunca se esta por debajo de la 1.x.
    val sinPq = firma.copyOf().also { it[64 + 100] = (it[64 + 100].toInt() xor 0xFF).toByte() }
    assertTrue(!alice.publicBundle().verify(datos, sinPq), "sin la ML-DSA no verifica")
    // Una talla equivocada no lanza: es «no verifica».
    assertTrue(!alice.publicBundle().verify(datos, firma.copyOf(64)), "solo la Ed25519 no es una firma")
}

fun test_mldsa_keys_and_seed_roundtrip() {
    val par = MlDsa.generar()
    assertTrue(par.publica.size == MlDsa.PUBLIC_KEY_BYTES && MlDsa.PUBLIC_KEY_BYTES == 1952, "publica de 1952")
    assertTrue(par.semilla.size == MlDsa.SEED_BYTES, "semilla de 32")
    assertArrayEquals(MlDsa.publicaDe(par.semilla), par.publica, "de la semilla sale la misma publica")
    val msg = "hola".toByteArray()
    val firma = MlDsa.firmar(par.semilla, msg)
    assertTrue(firma.size == MlDsa.SIGNATURE_BYTES && MlDsa.SIGNATURE_BYTES == 3309, "firma de 3309")
    assertTrue(MlDsa.verificar(par.publica, msg, firma), "verifica")
    assertTrue(!MlDsa.verificar(par.publica, "adios".toByteArray(), firma), "otro mensaje no")
    assertTrue(!MlDsa.verificar(MlDsa.generar().publica, msg, firma), "otra clave no")
    assertTrue(!MlDsa.verificar(par.publica, msg, ByteArray(10)), "talla mala: false, sin lanzar")
}

fun test_prekey_bundle_verifies_own_signature() {
    val bob = IdentityKeyPair.generate()
    val generated = PrekeyBundle.generate(bob, numOneTime = 5)
    assertTrue(generated.bundle.verify(), "bundle verifica")
}

fun test_prekey_bundle_reconstructed_from_raw_bytes_still_verifies() {
    val bob = IdentityKeyPair.generate()
    val generated = PrekeyBundle.generate(bob, numOneTime = 3)
    val reconstructed = PrekeyBundle(
        identity = PublicIdentity.fromBytes(generated.bundle.identity.bytes.copyOf()),
        signedPrekeyPublic = generated.bundle.signedPrekeyPublic.copyOf(),
        oneTimePrekeysPublic = generated.bundle.oneTimePrekeysPublic.map { it.copyOf() },
        kemPublic = generated.bundle.kemPublic.copyOf(),
        firma = generated.bundle.firma.copyOf(),
    )
    assertTrue(reconstructed.verify(), "reconstruido verifica")
}

fun test_prekey_bundle_tampered_signature_fails_verification() {
    val bob = IdentityKeyPair.generate()
    val generated = PrekeyBundle.generate(bob)
    val tamperedSig = generated.bundle.firma.copyOf()
    tamperedSig[0] = (tamperedSig[0].toInt() xor 0xFF).toByte()
    val tampered = PrekeyBundle(
        identity = generated.bundle.identity,
        signedPrekeyPublic = generated.bundle.signedPrekeyPublic,
        oneTimePrekeysPublic = generated.bundle.oneTimePrekeysPublic,
        kemPublic = generated.bundle.kemPublic,
        firma = tamperedSig,
    )
    assertTrue(!tampered.verify(), "tampered falla")
}

/**
 * La firma combinada ata la spk y la kem entre si (2.0, §3.5): la spk de un
 * paquete con la kem de otro de la MISMA identidad no verifica, cosa que en
 * la 1.x, con dos firmas separadas, si pasaba.
 */
fun test_prekey_bundle_cannot_mix_spk_and_kem_from_two_bundles() {
    val bob = IdentityKeyPair.generate()
    val a = PrekeyBundle.generate(bob).bundle
    val b = PrekeyBundle.generate(bob).bundle
    val mezcla = PrekeyBundle(a.identity, a.signedPrekeyPublic, a.oneTimePrekeysPublic, b.kemPublic, a.firma)
    assertTrue(!mezcla.verify(), "spk de un paquete con kem de otro: no verifica")
}

fun test_two_identities_have_different_peer_ids() {
    val a = IdentityKeyPair.generate()
    val b = IdentityKeyPair.generate()
    assertTrue(a.peerId != b.peerId, "distintos peer id")
}
