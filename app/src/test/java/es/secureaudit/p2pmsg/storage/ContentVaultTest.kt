package es.secureaudit.p2pmsg.storage

import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives

fun test_content_vault_without_key_is_a_passthrough() {
    val data = CryptoPrimitives.randomBytes(64)
    val wrapped = ContentVault.wrap(null, data)
    assertArrayEquals(wrapped, data, "sin PIN el blob sale tal cual: ya lo sella el Keystore")
    assertTrue(!ContentVault.isProtected(wrapped), "y no lleva la marca de la capa")
}

fun test_content_vault_roundtrip_with_key() {
    val key = CryptoPrimitives.randomBytes(32)
    val data = CryptoPrimitives.randomBytes(4096)

    val wrapped = ContentVault.wrap(key, data)
    assertTrue(ContentVault.isProtected(wrapped), "con PIN el blob va marcado")
    assertTrue(!contains(wrapped, data), "y el contenido no aparece en claro")
    assertArrayEquals(ContentVault.unwrap(key, wrapped), data, "la clave correcta lo recupera")
}

fun test_content_vault_rejects_the_wrong_key() {
    val data = CryptoPrimitives.randomBytes(128)
    val wrapped = ContentVault.wrap(CryptoPrimitives.randomBytes(32), data)

    val rejected = try {
        ContentVault.unwrap(CryptoPrimitives.randomBytes(32), wrapped)
        false
    } catch (e: WrongPinException) {
        true
    }
    assertTrue(rejected, "otra clave no puede abrirlo")
}

/**
 * Sin clave, un blob protegido tiene que pedir el PIN en vez de devolver
 * basura: es lo que hace que la app sepa que esta bloqueada.
 */
fun test_content_vault_asks_for_the_pin_when_it_is_missing() {
    val wrapped = ContentVault.wrap(CryptoPrimitives.randomBytes(32), CryptoPrimitives.randomBytes(32))
    val asked = try {
        ContentVault.unwrap(null, wrapped)
        false
    } catch (e: PinRequiredException) {
        true
    }
    assertTrue(asked, "un blob protegido sin clave debe pedir el PIN")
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
