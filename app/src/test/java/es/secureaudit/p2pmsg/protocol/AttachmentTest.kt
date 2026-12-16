package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives

fun test_attachment_payload_roundtrip_preserves_name_and_content() {
    val content = CryptoPrimitives.randomBytes(5000)
    val decoded = AttachmentPayload.decode(AttachmentPayload.encode("informe final.pdf", content))
    assertTrue(decoded.name == "informe final.pdf", "el nombre debe sobrevivir")
    assertArrayEquals(decoded.content, content, "el contenido debe sobrevivir")
}

fun test_attachment_survives_fragmentation_and_reassembly() {
    // 2.5 MB fuerza tres fragmentos del bucket de 1 MB.
    val content = CryptoPrimitives.randomBytes(2_500_000)
    val payload = AttachmentPayload.encode("video.mp4", content)
    val fragments = fragmentAttachment(payload)
    assertTrue(fragments.size >= 3, "2,5 MB deben repartirse en al menos 3 fragmentos")
    assertTrue(fragments.all { it.msgId.contentEquals(fragments[0].msgId) }, "todos comparten msg_id")
    assertTrue(fragments.all { it.totalFragments == fragments.size }, "total_fragments coherente")

    val pairs = fragments.map { it.fragmentIndex to it.payload }
    val whole = reassembleAttachment(pairs, fragments.size)
        ?: throw AssertionError("con todos los fragmentos debe reensamblar")
    val decoded = AttachmentPayload.decode(whole)
    assertTrue(decoded.name == "video.mp4", "nombre tras reensamblar")
    assertArrayEquals(decoded.content, content, "contenido identico tras reensamblar")
}

fun test_attachment_reassembly_waits_for_every_fragment() {
    val payload = AttachmentPayload.encode("x.bin", CryptoPrimitives.randomBytes(2_100_000))
    val fragments = fragmentAttachment(payload)
    val incomplete = fragments.drop(1).map { it.fragmentIndex to it.payload }
    assertTrue(
        reassembleAttachment(incomplete, fragments.size) == null,
        "sin el fragmento 0 no se puede reensamblar: nunca debe devolver algo a medias",
    )
}

fun test_attachment_reassembly_is_order_independent() {
    val content = CryptoPrimitives.randomBytes(2_100_000)
    val payload = AttachmentPayload.encode("x.bin", content)
    val fragments = fragmentAttachment(payload)
    // Llegan desordenados, que es lo normal en una red real.
    val shuffled = fragments.map { it.fragmentIndex to it.payload }.shuffled()
    val whole = reassembleAttachment(shuffled, fragments.size)
        ?: throw AssertionError("debe reensamblar aunque lleguen desordenados")
    assertArrayEquals(AttachmentPayload.decode(whole).content, content, "orden reconstruido por fragment_index")
}

fun test_attachment_v2_pie_roundtrip() {
    val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + CryptoPrimitives.randomBytes(3000) + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    val decoded = AttachmentPayload.decode(AttachmentPayload.encode("foto.jpg", jpeg, "En la playa, con acentos: ñ, é, 你好"))
    assertTrue(decoded.name == "foto.jpg", "nombre con pie")
    assertTrue(decoded.pie == "En la playa, con acentos: ñ, é, 你好", "el pie sobrevive en UTF-8")
    assertArrayEquals(decoded.content, jpeg, "el contenido vuelve sin la cola")
}

fun test_attachment_without_pie_is_byte_identical_to_v1() {
    // Sin pie no se añade ni un byte: un 1.12.0 y un 1.12.1 producen lo mismo.
    val content = CryptoPrimitives.randomBytes(900)
    val v1 = AttachmentPayload.encode("x.bin", content)
    val v2 = AttachmentPayload.encode("x.bin", content, "")
    assertArrayEquals(v1, v2, "sin pie, v2 == v1")
    assertTrue(AttachmentPayload.decode(v1).pie == "", "sin cola, pie vacio")
}

fun test_attachment_v2_keeps_the_photo_readable_for_an_old_client() {
    // Un cliente anterior a la 1.12.1 lee name_len | name | resto y toma el
    // resto como contenido: la foto va delante, intacta, y la cola detras.
    val jpeg = CryptoPrimitives.randomBytes(2000)
    val payload = AttachmentPayload.encode("foto.jpg", jpeg, "pie")
    val nameLen = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
    val restoViejo = payload.copyOfRange(2 + nameLen, payload.size)
    assertTrue(restoViejo.size > jpeg.size, "el cliente viejo ve foto + cola")
    assertArrayEquals(restoViejo.copyOf(jpeg.size), jpeg, "y la foto esta entera al principio")
}

fun test_attachment_bogus_trailer_is_treated_as_content() {
    // Un contenido que termina como la marca pero con un pie_len imposible no
    // es un pie: se devuelve entero y nunca se lanza.
    val marca = "PCPIE".toByteArray(Charsets.US_ASCII) + byteArrayOf(0x01)
    val content = CryptoPrimitives.randomBytes(40) + byteArrayOf(0x7F, 0xFF.toByte()) + marca
    val decoded = AttachmentPayload.decode(AttachmentPayload.encode("x.bin", content))
    assertTrue(decoded.pie == "", "cola incoherente = sin pie")
    assertArrayEquals(decoded.content, content, "y el contenido no se toca")
}

fun test_retry_backoff_follows_the_documented_schedule() {
    val expected = listOf(30.0, 60.0, 300.0, 900.0, 1800.0)
    for ((attempt, seconds) in expected.withIndex()) {
        assertTrue(
            RetryPolicy.nextBackoff(attempt) == seconds,
            "intento $attempt debe esperar $seconds s",
        )
    }
    assertTrue(RetryPolicy.nextBackoff(99) == 1800.0, "el techo de 30 min se repite")
}

fun test_dummy_packets_are_mostly_small_like_real_traffic() {
    val buckets = (1..400).map { Packet.newDummy().bucket }
    assertTrue(buckets.all { it in Buckets.ORDER }, "todo dummy usa un bucket valido")
    val textShare = buckets.count { it == "TEXT" } / buckets.size.toDouble()
    // Con p=0.8 y n=400 la probabilidad de bajar de 0.7 es despreciable.
    assertTrue(textShare > 0.7, "el relleno debe parecerse al trafico real: casi todo texto corto")
    assertTrue(buckets.any { it != "TEXT" }, "pero no todo el relleno puede ser del mismo tamano")
}
