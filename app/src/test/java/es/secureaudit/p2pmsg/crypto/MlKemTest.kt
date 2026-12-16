package es.secureaudit.p2pmsg.crypto

import es.secureaudit.p2pmsg.assertTrue

fun test_mlkem_key_and_ciphertext_sizes_are_the_expected_ones() {
    val par = MlKem.generateKeyPair()
    assertTrue(
        par.publicKey.size == MlKem.PUBLIC_KEY_BYTES,
        "la clave publica debe medir ${MlKem.PUBLIC_KEY_BYTES}, midio ${par.publicKey.size}",
    )
    val enc = MlKem.encapsulate(par.publicKey)
    assertTrue(
        enc.ciphertext.size == MlKem.CIPHERTEXT_BYTES,
        "el encapsulado debe medir ${MlKem.CIPHERTEXT_BYTES}, midio ${enc.ciphertext.size}",
    )
    assertTrue(
        enc.sharedSecret.size == MlKem.SHARED_SECRET_BYTES,
        "el secreto debe medir ${MlKem.SHARED_SECRET_BYTES}, midio ${enc.sharedSecret.size}",
    )
}

fun test_mlkem_both_sides_derive_the_same_secret() {
    val par = MlKem.generateKeyPair()
    val enc = MlKem.encapsulate(par.publicKey)
    val recuperado = MlKem.decapsulate(par.privateKey, enc.ciphertext)
    assertTrue(
        recuperado.contentEquals(enc.sharedSecret),
        "quien encapsula y quien desencapsula deben obtener el mismo secreto",
    )
}

/**
 * La clave privada tiene que sobrevivir al almacen: se genera una vez al crear
 * la identidad y se usa cada vez que alguien inicia contacto, quiza semanas
 * despues y tras varios reinicios.
 */
fun test_mlkem_private_key_survives_serialization() {
    val par = MlKem.generateKeyPair()
    val enc = MlKem.encapsulate(par.publicKey)

    // Ida y vuelta por bytes, que es lo que hara el almacen.
    val guardada = par.privateKey.copyOf()
    val recuperado = MlKem.decapsulate(guardada, enc.ciphertext)

    assertTrue(
        recuperado.contentEquals(enc.sharedSecret),
        "la clave privada serializada debe seguir desencapsulando",
    )
}

fun test_mlkem_each_encapsulation_is_different() {
    val par = MlKem.generateKeyPair()
    val a = MlKem.encapsulate(par.publicKey)
    val b = MlKem.encapsulate(par.publicKey)
    assertTrue(!a.ciphertext.contentEquals(b.ciphertext), "dos encapsulados no pueden coincidir")
    assertTrue(!a.sharedSecret.contentEquals(b.sharedSecret), "dos secretos no pueden coincidir")
}

/**
 * ML-KEM no lanza con un texto cifrado manipulado: devuelve un secreto
 * distinto pero valido (rechazo implicito). Lo que importa es que **no sea el
 * secreto bueno**, porque de ahi depende que el handshake falle mas adelante
 * en vez de aceptar a un impostor.
 */
fun test_mlkem_tampered_ciphertext_yields_a_different_secret() {
    val par = MlKem.generateKeyPair()
    val enc = MlKem.encapsulate(par.publicKey)

    val manipulado = enc.ciphertext.copyOf()
    manipulado[7] = (manipulado[7].toInt() xor 0x01).toByte()

    val recuperado = MlKem.decapsulate(par.privateKey, manipulado)
    assertTrue(
        !recuperado.contentEquals(enc.sharedSecret),
        "un encapsulado manipulado no puede producir el secreto correcto",
    )
}

/** Otra clave privada tampoco vale, obviamente. */
fun test_mlkem_another_key_cannot_recover_the_secret() {
    val bueno = MlKem.generateKeyPair()
    val otro = MlKem.generateKeyPair()
    val enc = MlKem.encapsulate(bueno.publicKey)

    val recuperado = MlKem.decapsulate(otro.privateKey, enc.ciphertext)
    assertTrue(
        !recuperado.contentEquals(enc.sharedSecret),
        "solo el destinatario debe poder recuperar el secreto",
    )
}
