package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertTrue

fun test_text_payload_sin_cita_va_y_vuelve() {
    val bytes = TextPayload.encode("hola qué tal")
    val c = TextPayload.decode(bytes)
    assertTrue(c.texto == "hola qué tal", "el texto debe sobrevivir")
    assertTrue(c.respuestaA == null, "sin cita no debe aparecer ninguna")
}

fun test_text_payload_con_cita_va_y_vuelve() {
    val id = "0123456789abcdef0123456789abcdef"
    val c = TextPayload.decode(TextPayload.encode("respondo a eso", id))
    assertTrue(c.texto == "respondo a eso", "el texto debe sobrevivir")
    assertTrue(c.respuestaA == id, "la cita debe volver igual, era $id y vino ${c.respuestaA}")
}

/**
 * Lo que **no** debe viajar: el texto citado. Va solo el identificador, para
 * que una cita no pueda resucitar un mensaje efimero ya borrado.
 */
fun test_text_payload_no_lleva_el_texto_citado() {
    val original = "esto es el mensaje original y es secreto"
    val bytes = TextPayload.encode("de acuerdo", "0123456789abcdef0123456789abcdef")
    assertTrue(
        !String(bytes, Charsets.ISO_8859_1).contains(original),
        "el payload no puede contener el texto del mensaje citado",
    )
    // Y el tamaño lo demuestra: 3 de cabecera (version y dos bytes de flags,
    // 2.0) + 16 del id + el texto propio.
    assertTrue(
        bytes.size == 3 + 16 + "de acuerdo".toByteArray().size,
        "el payload solo debe crecer lo que ocupa el identificador, mide ${bytes.size}",
    )
}

fun test_text_payload_acentos_y_emojis_sobreviven() {
    val texto = "ñandú 🐦 çava — «comillas»"
    assertTrue(TextPayload.decode(TextPayload.encode(texto)).texto == texto, "UTF-8 intacto")
}

/**
 * Va dentro del AEAD, asi que estos bytes estan autenticados. Aun asi, un peer
 * con otra version o un fallo propio no pueden tirar la recepcion: lo peor que
 * puede pasar es un mensaje sin cita.
 */
fun test_text_payload_aguanta_basura() {
    val casos = listOf(
        ByteArray(0),
        byteArrayOf(3),
        byteArrayOf(3, 0, 1),
        byteArrayOf(3, 0, 1, 2, 3),
        byteArrayOf(1, 0x40, 2, 3),
        byteArrayOf(99, 1, 2, 3),
        "texto plano sin cabecera".toByteArray(),
    )
    for (bytes in casos) {
        var lanzo = false
        try {
            TextPayload.decode(bytes)
        } catch (e: Exception) {
            lanzo = true
        }
        assertTrue(!lanzo, "decode no debe lanzar con ${bytes.size} bytes")
    }
}

/** Un payload con la bandera de cita puesta pero truncado no debe romper. */
fun test_text_payload_cita_truncada_no_rompe() {
    val entero = TextPayload.encode("hola", "0123456789abcdef0123456789abcdef")
    for (corte in 3 until entero.size) {
        var lanzo = false
        try {
            TextPayload.decode(entero.copyOfRange(0, corte))
        } catch (e: Exception) {
            lanzo = true
        }
        assertTrue(!lanzo, "cortado en $corte no debe lanzar")
    }
}
