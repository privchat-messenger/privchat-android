package es.secureaudit.p2pmsg.crypto

import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.assertArrayEquals

/**
 * Los dos extremos tienen que coincidir en **los tres** secretos. Comparar solo
 * la raiz dejaria pasar un fallo en el que las claves de cabecera divergen: la
 * sesion arrancaria y solo se rompería al primer mensaje, que es justo el tipo
 * de fallo que un test debe atrapar antes.
 */
private fun mismosSecretos(a: SessionSecrets, b: SessionSecrets): Boolean =
    a.rootKey.contentEquals(b.rootKey) &&
        a.headerKeyIniciador.contentEquals(b.headerKeyIniciador) &&
        a.headerKeyReceptor.contentEquals(b.headerKeyReceptor)

fun test_x3dh_both_sides_derive_same_root_key() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val bobGenerated = PrekeyBundle.generate(bob)
    val (rootAlice, initialMsg) = X3DH.initiate(alice, bobGenerated.bundle)
    val rootBob = X3DH.respond(
        bobGenerated.signedPrekeyPrivateJca,
        bobGenerated.oneTimePrekeysPrivate,
        bob,
        initialMsg,
        bobGenerated.kemPrivate,
    )
    assertTrue(mismosSecretos(rootAlice, rootBob), "PQXDH converge en los tres secretos")
}

fun test_x3dh_rejects_bundle_with_invalid_signature() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val bobGenerated = PrekeyBundle.generate(bob)
    val tamperedSig = bobGenerated.bundle.firma.copyOf()
    tamperedSig[0] = (tamperedSig[0].toInt() xor 0xFF).toByte()
    val tamperedBundle = PrekeyBundle(
        identity = bobGenerated.bundle.identity,
        signedPrekeyPublic = bobGenerated.bundle.signedPrekeyPublic,
        oneTimePrekeysPublic = bobGenerated.bundle.oneTimePrekeysPublic,
        kemPublic = bobGenerated.bundle.kemPublic,
        firma = tamperedSig,
    )
    var threw = false
    try {
        X3DH.initiate(alice, tamperedBundle)
    } catch (e: SecurityException) {
        threw = true
    }
    assertTrue(threw, "X3DH rechaza MITM")
}

fun test_x3dh_without_one_time_prekeys_still_works() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val bobGenerated = PrekeyBundle.generate(bob, numOneTime = 0)
    val (rootAlice, initialMsg) = X3DH.initiate(alice, bobGenerated.bundle)
    val rootBob = X3DH.respond(bobGenerated.signedPrekeyPrivateJca, emptyMap(), bob, initialMsg, bobGenerated.kemPrivate)
    assertTrue(mismosSecretos(rootAlice, rootBob), "PQXDH sin OTP funciona")
}

fun test_x3dh_different_sessions_produce_different_root_keys() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val bobGenerated = PrekeyBundle.generate(bob, numOneTime = 2)
    val (root1, _) = X3DH.initiate(alice, bobGenerated.bundle)
    val bobGenerated2 = PrekeyBundle.generate(bob, numOneTime = 2)
    val (root2, _) = X3DH.initiate(alice, bobGenerated2.bundle)
    assertTrue(!mismosSecretos(root1, root2), "distintas root keys")
}

/**
 * La firma de la clave ML-KEM tiene que comprobarse, no acompanar.
 *
 * Si no se comprobara, un intermediario capaz de alterar la invitacion
 * sustituiria esa clave por una suya, conoceria el secreto post-cuantico, y
 * PQXDH no protegeria de nada — mientras la app afirma que si. Este test es lo
 * que separa lo uno de lo otro.
 */
fun test_pqxdh_rejects_a_substituted_kem_key() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val bobGenerated = PrekeyBundle.generate(bob)

    // El atacante pone SU clave ML-KEM, dejando el resto del bundle intacto.
    val delAtacante = MlKem.generateKeyPair()
    val sustituido = PrekeyBundle(
        identity = bobGenerated.bundle.identity,
        signedPrekeyPublic = bobGenerated.bundle.signedPrekeyPublic,
        oneTimePrekeysPublic = bobGenerated.bundle.oneTimePrekeysPublic,
        kemPublic = delAtacante.publicKey,
        firma = bobGenerated.bundle.firma, // la de Bob, que ya no cuadra
    )

    assertTrue(!sustituido.verify(), "un bundle con la clave ML-KEM cambiada no debe verificar")

    var lanzo = false
    try {
        X3DH.initiate(alice, sustituido)
    } catch (e: SecurityException) {
        lanzo = true
    }
    assertTrue(lanzo, "initiate debe negarse a encapsular contra una clave ML-KEM no firmada")
}

/**
 * Falla cerrado: con un encapsulado que no es el bueno, las dos partes derivan
 * raices distintas y el primer mensaje no descifra. ML-KEM no lanza en ese caso
 * —devuelve un secreto distinto pero valido, por diseno—, asi que lo que hay
 * que comprobar es que esa diferencia llega hasta la raiz.
 */
fun test_pqxdh_wrong_encapsulation_gives_a_different_root_key() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val bobGenerated = PrekeyBundle.generate(bob)

    val (rootAlice, initial) = X3DH.initiate(alice, bobGenerated.bundle)

    val manipulado = initial.kemCiphertext.copyOf()
    manipulado[100] = (manipulado[100].toInt() xor 0x01).toByte()

    val rootBob = X3DH.respond(
        bobGenerated.signedPrekeyPrivateJca,
        bobGenerated.oneTimePrekeysPrivate,
        bob,
        X3DHInitialMessage(
            initial.senderIdentity,
            initial.senderEphemeralPublic,
            initial.usedOneTimePrekey,
            manipulado,
        ),
        bobGenerated.kemPrivate,
    )

    assertTrue(
        !mismosSecretos(rootAlice, rootBob),
        "un encapsulado manipulado no puede llevar a la misma raiz",
    )
}

/** Y el camino bueno tiene que seguir convergiendo, con la parte PQ incluida. */
fun test_pqxdh_both_sides_converge_with_the_post_quantum_half() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val bobGenerated = PrekeyBundle.generate(bob)

    val (rootAlice, initial) = X3DH.initiate(alice, bobGenerated.bundle)
    assertTrue(
        initial.kemCiphertext.size == MlKem.CIPHERTEXT_BYTES,
        "el mensaje inicial debe llevar el encapsulado completo",
    )

    val rootBob = X3DH.respond(
        bobGenerated.signedPrekeyPrivateJca,
        bobGenerated.oneTimePrekeysPrivate,
        bob,
        initial,
        bobGenerated.kemPrivate,
    )
    assertTrue(mismosSecretos(rootAlice, rootBob), "PQXDH debe converger en los mismos secretos")
}
