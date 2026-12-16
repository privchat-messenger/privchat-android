package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.chat.entregaEnDuda

private val ID_C = "0123456789abcdef0123456789abcdef"

fun test_attachment_cola_v2_una_vez_roundtrip() {
    val foto = ByteArray(300) { (it * 7).toByte() }
    for (pie in listOf("", "un pie")) {
        val d = AttachmentPayload.decode(AttachmentPayload.encode("f.jpg", foto, pie, unaVez = true))
        assertTrue(d.unaVez, "la bandera vuelve (pie='$pie')")
        assertTrue(d.pie == pie, "el pie vuelve con la cola v2")
        assertTrue(d.content.contentEquals(foto), "el contenido queda intacto")
        assertTrue(d.name == "f.jpg", "y el nombre")
    }
}

fun test_attachment_without_una_vez_is_byte_identical_to_1_15() {
    val foto = ByteArray(200) { it.toByte() }
    val conPie = AttachmentPayload.encode("f.jpg", foto, "pie")
    assertTrue(conPie.last() == 0x01.toByte(), "con pie y sin bandera: cola v1, como en la 1.15.0")
    val sinPie = AttachmentPayload.encode("f.jpg", foto)
    assertTrue(sinPie.size == 2 + 5 + foto.size, "sin pie y sin bandera: sin cola")
    assertTrue(!AttachmentPayload.decode(conPie).unaVez && !AttachmentPayload.decode(sinPie).unaVez, "y ninguna es de un solo uso")
    // Una cola v2 truncada o rota no tira nada: todo es contenido.
    val v2 = AttachmentPayload.encode("f.jpg", foto, "", unaVez = true)
    val roto = v2.copyOf().also { it[it.size - 3] = 'X'.code.toByte() }
    val d = AttachmentPayload.decode(roto)
    assertTrue(!d.unaVez && d.content.size == foto.size + (v2.size - 7 - foto.size), "marca rota = contenido, sin lanzar")
}


fun test_entrega_en_duda_only_after_the_calm_window() {
    val ahora = 1_000_000.0
    fun m(state: MessageState, hace: Double, propio: Boolean = true) = MessageUi(
        id = ID_C, outgoing = propio, body = "x", attachment = null, state = state,
        attemptCount = 1, createdAt = ahora - hace, time = "",
    )
    assertTrue(!m(MessageState.PENDING, 5.0).entregaEnDuda(ahora), "recien enviado, en cola: sin alarma")
    assertTrue(!m(MessageState.SENT_UNCONFIRMED, 300.0).entregaEnDuda(ahora), "cinco minutos sin ACK: sin alarma")
    assertTrue(m(MessageState.SENT_UNCONFIRMED, RetryPolicy.CALMA_SECONDS + 1).entregaEnDuda(ahora), "pasada la ventana: alarma")
    assertTrue(m(MessageState.PENDING, RetryPolicy.CALMA_SECONDS + 1).entregaEnDuda(ahora), "tambien en cola")
    assertTrue(m(MessageState.FAILED, 1.0).entregaEnDuda(ahora), "rendido: alarma siempre")
    assertTrue(!m(MessageState.ACKED, 99999.0).entregaEnDuda(ahora), "entregado: nunca")
    assertTrue(!m(MessageState.PROGRAMADO, 99999.0).entregaEnDuda(ahora), "programado: nunca")
    assertTrue(!m(MessageState.FAILED, 1.0, propio = false).entregaEnDuda(ahora), "lo ajeno no cuenta")
}
