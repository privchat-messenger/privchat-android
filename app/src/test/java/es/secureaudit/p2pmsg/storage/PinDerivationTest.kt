package es.secureaudit.p2pmsg.storage

import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/**
 * Estos tests replican la derivación de [DatabaseKey] sin tocar Android: la
 * clase real necesita Keystore y disco, pero lo que de verdad hay que
 * comprobar es la matemática — que el PIN estira de verdad, que el secreto del
 * dispositivo es imprescindible, y que cambiar cualquiera de las dos mitades
 * cambia la clave.
 */
private const val MEMORY_KIB = 64 * 1024
private const val ITERATIONS = 3
private const val PARALLELISM = 2
private val INFO = "privchat-db-key-v1".toByteArray(Charsets.US_ASCII)

private fun argon2id(pin: String, salt: ByteArray): ByteArray {
    val generator = Argon2BytesGenerator()
    generator.init(
        Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(MEMORY_KIB)
            .withIterations(ITERATIONS)
            .withParallelism(PARALLELISM)
            .withSalt(salt)
            .build(),
    )
    return ByteArray(32).also { generator.generateBytes(pin.toCharArray(), it) }
}

private fun derive(pin: String?, deviceSecret: ByteArray, salt: ByteArray): String {
    val ikm = if (pin != null) argon2id(pin, salt) + deviceSecret else deviceSecret
    return CryptoPrimitives.hkdf(ikm = ikm, salt = salt, info = INFO, length = 32)
        .joinToString("") { "%02x".format(it) }
}

fun test_pin_key_is_deterministic_for_the_same_inputs() {
    val secret = CryptoPrimitives.randomBytes(32)
    val salt = CryptoPrimitives.randomBytes(16)
    assertTrue(
        derive("1234", secret, salt) == derive("1234", secret, salt),
        "el mismo PIN y el mismo material deben dar la misma clave",
    )
}

fun test_pin_key_needs_both_halves() {
    val secret = CryptoPrimitives.randomBytes(32)
    val otherSecret = CryptoPrimitives.randomBytes(32)
    val salt = CryptoPrimitives.randomBytes(16)

    val reference = derive("1234", secret, salt)
    assertTrue(derive("1235", secret, salt) != reference, "otro PIN debe dar otra clave")
    assertTrue(
        derive("1234", otherSecret, salt) != reference,
        "sin el secreto del Keystore, conocer el PIN no basta",
    )
    assertTrue(derive("1234", secret, CryptoPrimitives.randomBytes(16)) != reference, "otra salt, otra clave")
}

fun test_key_without_pin_differs_from_key_with_pin() {
    val secret = CryptoPrimitives.randomBytes(32)
    val salt = CryptoPrimitives.randomBytes(16)
    assertTrue(
        derive(null, secret, salt) != derive("1234", secret, salt),
        "activar el PIN tiene que cambiar la clave, o no estaria recifrando nada",
    )
}

fun test_derived_key_is_a_full_length_hex_passphrase() {
    val key = derive("1234", CryptoPrimitives.randomBytes(32), CryptoPrimitives.randomBytes(16))
    assertTrue(key.length == 64, "64 caracteres hex = 256 bits para SQLCipher")
    assertTrue(key.all { it in "0123456789abcdef" }, "solo digitos hexadecimales")
}

/**
 * El coste es el punto de Argon2id: si derivar saliese gratis, un PIN de
 * cuatro dígitos se rompería en segundos con un diccionario.
 */
fun test_argon2_parameters_are_actually_expensive() {
    val salt = CryptoPrimitives.randomBytes(16)
    val start = System.nanoTime()
    argon2id("1234", salt)
    val millis = (System.nanoTime() - start) / 1_000_000
    assertTrue(millis > 40, "derivar deberia costar algo; costo $millis ms")
    println("Argon2id (${MEMORY_KIB / 1024} MiB, t=$ITERATIONS, p=$PARALLELISM): $millis ms")
}
