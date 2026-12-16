package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.assertArrayEquals
import kotlin.uuid.ExperimentalUuidApi

@OptIn(ExperimentalUuidApi::class)
fun test_packet_msg_id_is_16_bytes_from_uuid() {
    val p = Packet.newMessage("hola".toByteArray())
    assertTrue(p.msgId.size == 16, "msgId 16 bytes")
}

fun test_short_and_long_text_occupy_same_wire_size() {
    val short = Packet.newMessage("hola".toByteArray())
    val long = Packet.newMessage("x".repeat(900).toByteArray())
    assertTrue(short.bucket == long.bucket, "mismo bucket")
    assertTrue(short.toPlaintext().size == long.toPlaintext().size, "mismo tamaño serializado")
}

fun test_packet_roundtrip_recovers_exact_payload() {
    val original = "test".toByteArray()
    val p = Packet.newMessage(original)
    val pt = p.toPlaintext()
    val recovered = Packet.fromPlaintext(pt, p.bucket)
    assertArrayEquals(original, recovered.payload, "payload recuperado")
}

fun test_dummy_packet_has_dummy_type_and_valid_bucket() {
    val d = Packet.newDummy()
    assertTrue(d.msgType == MsgType.DUMMY, "tipo dummy")
}

fun test_ack_payload_roundtrip_without_fragment() {
    val originalMsgId = Packet.newMessage("x".toByteArray()).msgId
    val ack = Packet.newAck(originalMsgId)
    val storageId = Packet.parseAckPayload(ack.payload)
    assertTrue(storageId == originalMsgId.joinToString("") { "%02x".format(it) }, "storage_id ack")
}

fun test_ack_payload_roundtrip_with_fragment_index() {
    val originalMsgId = Packet.newMessage("x".toByteArray()).msgId
    val ack = Packet.newAck(originalMsgId, fragmentIndex = 2)
    val storageId = Packet.parseAckPayload(ack.payload)
    assertTrue(storageId.endsWith("-2"), "storage_id fragmento")
}

fun test_fragment_attachment_reassembles_exactly() {
    val data = ByteArray(2 * 1024 * 1024) { 1 }
    val fragments = fragmentAttachment(data)
    val reassembled = fragments.sortedBy { it.fragmentIndex }.fold(ByteArray(0)) { acc, p -> acc + p.payload }
    assertArrayEquals(data, reassembled, "reensamblado")
}

fun test_wire_size_is_constant_per_bucket() {
    for (name in Buckets.ORDER) {
        val size = wireSize(name)
        val expected = Buckets.SIZES.getValue(name) + 12 + 16
        assertTrue(size == expected, "wireSize para $name debe ser constante")
    }
}

fun test_single_fragment_attachment_uses_the_smallest_bucket() {
    // docs/diseno-videollamadas.md §7.3: el clip de voz a pulsar viaja en el
    // bucket minimo, con la misma forma (indice 0 de 1) que un adjunto de un
    // fragmento. Es lo que hace que un 1.x lo reensamble sin saber nada.
    val chico = singleFragmentAttachment(ByteArray(500))
    assertTrue(chico.bucket == "TEXT" && chico.fragmentIndex == 0 && chico.totalFragments == 1, "500 B → TEXT, 0 de 1")
    val clip = singleFragmentAttachment(ByteArray(13_000))
    assertTrue(clip.bucket == "TEXT_LARGE", "13 KB → TEXT_LARGE")
    val medio = singleFragmentAttachment(ByteArray(100_000))
    assertTrue(medio.bucket == "ATTACHMENT_SMALL", "100 KB → ATTACHMENT_SMALL")
    val vuelta = Packet.fromPlaintext(clip.toPlaintext(), clip.bucket)
    assertTrue(vuelta.msgType == MsgType.ATTACHMENT_FRAGMENT && vuelta.totalFragments == 1, "tipo y total tras ida y vuelta")
    assertArrayEquals(clip.payload, vuelta.payload, "carga tras ida y vuelta")
    assertTrue(clip.toPlaintext().size == Buckets.TEXT_LARGE, "ocupa el bucket entero, relleno incluido")
}

fun test_bucket_capacity_is_the_boundary_of_the_small_attachment_path() {
    assertTrue(capacidadBucket("TEXT_LARGE") == 16 * 1024 - HEADER_SIZE, "capacidad de TEXT_LARGE")
    assertTrue(capacidadBucket("TEXT_LARGE") == 16358, "16 358 bytes de carga")
    assertTrue(singleFragmentAttachment(ByteArray(16358)).bucket == "TEXT_LARGE", "justo cabe")
    assertTrue(singleFragmentAttachment(ByteArray(16359)).bucket == "ATTACHMENT_SMALL", "uno mas ya no")
}

/**
 * El remolque del ratchet post-cuantico (2.1.0) va donde antes solo habia
 * relleno. Lo que fija esta prueba es que el parser **de la 2.0** —que es
 * este mismo `fromPlaintext`, sin cambios— no lo ve, y que el tamaño no
 * cambia.
 */
fun test_packet_trailer_is_invisible_to_the_20_parser() {
    val remolque = ByteArray(300) { (it * 7).toByte() }
    val p = Packet.newMessage("hola".toByteArray())
    val conRemolque = p.toPlaintext(remolque = remolque)
    val sinRemolque = p.toPlaintext()
    assertTrue(conRemolque.size == sinRemolque.size, "el remolque no cambia el tamaño del paquete")
    val leido = Packet.fromPlaintext(conRemolque, p.bucket)
    assertArrayEquals("hola".toByteArray(), leido.payload, "la carga se lee igual")
    val resto = Packet.restoTrasLaCarga(conRemolque)
    assertArrayEquals(remolque, resto.copyOfRange(0, remolque.size), "el hueco empieza por el remolque")
    assertTrue(resto.size == Buckets.TEXT - HEADER_SIZE - 4, "el hueco es todo lo que queda del bucket")
}

fun test_packet_trailer_that_does_not_fit_is_rejected() {
    val p = Packet.newMessage(ByteArray(capacidadBucket("TEXT")))
    var lanzo = false
    try {
        p.toPlaintext(remolque = ByteArray(10))
    } catch (e: PacketError) {
        lanzo = true
    }
    assertTrue(lanzo, "un remolque que no cabe es un error de programacion, no un paquete mas grande")
    assertTrue(p.toPlaintext().size == Buckets.TEXT, "sin remolque, la carga maxima sigue cabiendo")
}
