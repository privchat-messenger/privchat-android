package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair

private val ID = "0123456789abcdef0123456789abcdef"

fun test_text_payload_edit_and_delete_bits_degrade_to_quoted_replies() {
    val edicion = TextPayload.decode(TextPayload.encode("texto nuevo", ID, esEdicion = true))
    assertTrue(edicion.esEdicion && !edicion.esBorrado && edicion.respuestaA == ID && edicion.texto == "texto nuevo", "edicion decodifica")
    val borrado = TextPayload.decode(TextPayload.encode("", ID, esBorrado = true))
    assertTrue(borrado.esBorrado && !borrado.esEdicion && borrado.respuestaA == ID && borrado.texto.isEmpty(), "borrado decodifica")
    // Sin cita, los bits no significan nada y no se ponen.
    val sinCita = TextPayload.decode(TextPayload.encode("x", null, esEdicion = true, esBorrado = true))
    assertTrue(!sinCita.esEdicion && !sinCita.esBorrado, "sin cita no hay edicion ni borrado")
    // Los bits en el cable (v3, flags de dos bytes): edicion y borrado van
    // SIEMPRE con el bit de respuesta, que es lo que cita el mensaje.
    val bytes = TextPayload.encode("texto nuevo", ID, esEdicion = true)
    assertTrue(bytes[0] == 3.toByte(), "version 3")
    val flags = ((bytes[1].toInt() and 0xFF) shl 8) or (bytes[2].toInt() and 0xFF)
    assertTrue(flags and 0x01 != 0, "una edicion cita: es una respuesta")
    assertTrue(flags and 0x02 == 0, "y no una reaccion")
    assertTrue(flags and 0x04 != 0, "con el bit de edicion")
    assertTrue(flags and 0x08 == 0, "y sin el de borrado")
}

fun test_encuesta_and_voto_roundtrip_and_limits() {
    val e = Grupo.Encuesta(ID, multiple = true, pregunta = "¿Cuándo?", opciones = listOf("Lunes", "Martes", "Jueves"))
    val d = Grupo.decodeEncuesta(Grupo.encodeEncuesta(e)) ?: throw AssertionError("encuesta decodifica")
    assertTrue(d == e, "encuesta ida y vuelta")
    var lanzo = false
    try { Grupo.encodeEncuesta(e.copy(opciones = listOf("solo una"))) } catch (x: IllegalArgumentException) { lanzo = true }
    assertTrue(lanzo, "una sola opcion no es una encuesta")
    assertTrue(Grupo.decodeEncuesta(ByteArray(5)) == null, "basura = null")
    assertTrue(Grupo.decodeEncuesta(Grupo.encodeEncuesta(e) + byteArrayOf(0)) == null, "bytes de mas = null")
    val v = Grupo.Voto(ID, listOf(0, 2))
    assertTrue(Grupo.decodeVoto(Grupo.encodeVoto(v)) == v, "voto ida y vuelta")
    assertTrue(Grupo.decodeVoto(Grupo.encodeVoto(Grupo.Voto(ID, emptyList())))?.indices?.isEmpty() == true, "retirar el voto")
    assertTrue(Grupo.decodeVoto(ByteArray(3)) == null, "voto truncado = null")
}

fun test_roles_are_signed_by_the_admin_and_versioned() {
    val admin = IdentityKeyPair.generate()
    val otro = IdentityKeyPair.generate()
    val gid = CryptoPrimitives.randomBytes(16).joinToString("") { "%02x".format(it) }
    val roles = Grupo.firmarRoles(admin, gid, 3, listOf(ID to Grupo.ROL_SOLO_LECTURA, gid to Grupo.ROL_MIEMBRO))
    val bytes = Grupo.encodeRoles(roles)
    val d = Grupo.decodeRoles(bytes)
    assertTrue(d.version == 3 && d.roles == roles.roles, "roles ida y vuelta")
    assertTrue(Grupo.verificarRoles(d, admin.publicBundle(), gid), "la firma del admin verifica")
    assertTrue(!Grupo.verificarRoles(d, otro.publicBundle(), gid), "otra clave no verifica")
    assertTrue(!Grupo.verificarRoles(d, admin.publicBundle(), ID), "otro grupo no verifica")
    val manipulado = bytes.copyOf().also { it[5 + 16] = Grupo.ROL_MIEMBRO.toByte() }
    assertTrue(!Grupo.verificarRoles(Grupo.decodeRoles(manipulado), admin.publicBundle(), gid), "un rol cambiado rompe la firma")
    var lanzo = false
    try { Grupo.decodeRoles(bytes.copyOf(bytes.size - 1)) } catch (x: Grupo.ListaInvalida) { lanzo = true }
    assertTrue(lanzo, "roles truncados lanzan ListaInvalida")
}
