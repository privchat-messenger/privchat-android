package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair

// Utiles compartidos por estas pruebas: un grupo y una identidad de admin.

private fun idHex(n: Int = Grupo.GROUP_ID_BYTES): String =
    CryptoPrimitives.randomBytes(n).joinToString("") { "%02x".format(it) }

private fun miembroDePrueba(onion: String = "abc.onion"): Grupo.Miembro =
    Grupo.Miembro(peerId = idHex(Grupo.MSG_ID_BYTES), onion = onion)

fun test_grupo_frame_va_y_vuelve() {
    val groupId = idHex()
    val cuerpo = "cuerpo de prueba".toByteArray()
    val bytes = Grupo.encode(Grupo.Subtipo.MENSAJE, groupId, cuerpo)
    val frame = Grupo.decode(bytes)
    assertTrue(frame.gversion == Grupo.GVERSION && Grupo.GVERSION == 2.toByte(), "gversion 2 desde la 2.0")
    assertTrue(frame.subtipo == Grupo.Subtipo.MENSAJE, "subtipo")
    assertTrue(frame.groupId == groupId, "group_id")
    assertArrayEquals(cuerpo, frame.cuerpo, "cuerpo")
}

fun test_grupo_subtipo_desconocido_no_casca() {
    val bytes = Grupo.encode(Grupo.Subtipo.MENSAJE, idHex(), ByteArray(4))
    bytes[1] = 0x7F
    val frame = Grupo.decode(bytes)
    assertTrue(frame.subtipo == null, "subtipo desconocido debe ser null, no una excepcion")
}

fun test_grupo_gversion_futura_o_de_1x_se_trata_como_desconocida() {
    for (v in listOf(9.toByte(), 1.toByte())) {
        val bytes = Grupo.encode(Grupo.Subtipo.ACEPTO, idHex())
        bytes[0] = v
        val frame = Grupo.decode(bytes)
        assertTrue(frame.gversion == v, "gversion se conserva")
        assertTrue(frame.subtipo == null, "una gversion $v no debe interpretarse")
    }
}

fun test_grupo_frame_truncado_lanza_packet_error() {
    var threw = false
    try {
        Grupo.decode(ByteArray(5))
    } catch (e: PacketError) {
        threw = true
    }
    assertTrue(threw, "un marco truncado debe lanzar PacketError, no otra cosa")
}

fun test_grupo_mensaje_va_y_vuelve_con_texto_y_cita() {
    val grupoMsgId = idHex(Grupo.MSG_ID_BYTES)
    val cita = idHex(16)
    val payload = TextPayload.encode("hola grupo — con acentos y 🎉", cita)
    val cuerpo = Grupo.encodeMensaje(grupoMsgId, payload)
    val mensaje = Grupo.decodeMensaje(cuerpo)
    assertTrue(mensaje.grupoMsgId == grupoMsgId, "grupo_msg_id")
    val texto = TextPayload.decode(mensaje.textoPayload)
    assertTrue(texto.texto == "hola grupo — con acentos y 🎉", "texto")
    assertTrue(texto.respuestaA == cita, "cita")
}

fun test_grupo_mensaje_de_texto_cabe_en_el_bucket_pequeno() {
    val payload = Grupo.encode(
        Grupo.Subtipo.MENSAJE,
        idHex(),
        Grupo.encodeMensaje(idHex(Grupo.MSG_ID_BYTES), TextPayload.encode("x".repeat(800))),
    )
    assertTrue(pickBucket(payload.size) == "TEXT", "un texto normal de grupo va en el bucket TEXT")
}

fun test_grupo_lista_firmada_va_y_vuelve_y_verifica() {
    val admin = IdentityKeyPair.generate()
    val groupId = idHex()
    val miembros = listOf(miembroDePrueba(), miembroDePrueba(), miembroDePrueba())
    val lista = Grupo.firmarLista(admin, groupId, 3, "Los del barrio", miembros)
    val bytes = Grupo.encodeLista(lista)
    val recuperada = Grupo.decodeLista(bytes)
    assertTrue(recuperada.version == 3, "version")
    assertTrue(recuperada.nombre == "Los del barrio", "nombre")
    assertTrue(recuperada.miembros.size == 3, "n miembros")
    assertTrue(recuperada.miembros[0] == miembros[0], "el miembro (peer_id y onion) va tal cual")
    assertTrue(Grupo.verificarLista(recuperada, admin.publicBundle(), groupId), "la lista legitima debe verificar")
}

fun test_grupo_lista_manipulada_no_verifica() {
    val admin = IdentityKeyPair.generate()
    val groupId = idHex()
    val lista = Grupo.firmarLista(admin, groupId, 1, "Grupo", listOf(miembroDePrueba()))
    val bytes = Grupo.encodeLista(lista)
    bytes[6] = (bytes[6].toInt() xor 1).toByte() // un bit del nombre
    val alterada = Grupo.decodeLista(bytes)
    assertTrue(!Grupo.verificarLista(alterada, admin.publicBundle(), groupId), "una lista alterada NO debe verificar")
    // Y una con la mitad ML-DSA tocada tampoco: hibrido de verdad.
    val bytesPq = Grupo.encodeLista(lista).also { it[it.size - 100] = (it[it.size - 100].toInt() xor 1).toByte() }
    assertTrue(!Grupo.verificarLista(Grupo.decodeLista(bytesPq), admin.publicBundle(), groupId), "con la ML-DSA tocada NO verifica")
}

fun test_grupo_lista_firmada_por_otro_no_verifica() {
    val admin = IdentityKeyPair.generate()
    val impostor = IdentityKeyPair.generate()
    val groupId = idHex()
    val lista = Grupo.firmarLista(impostor, groupId, 1, "Grupo", listOf(miembroDePrueba()))
    assertTrue(
        !Grupo.verificarLista(lista, admin.publicBundle(), groupId),
        "una lista firmada por quien no es el admin NO debe verificar",
    )
}

fun test_grupo_lista_no_sirve_para_otro_grupo() {
    val admin = IdentityKeyPair.generate()
    val lista = Grupo.firmarLista(admin, idHex(), 1, "Grupo", listOf(miembroDePrueba()))
    assertTrue(
        !Grupo.verificarLista(lista, admin.publicBundle(), idHex()),
        "la lista de un grupo no debe valer para otro",
    )
}

fun test_grupo_lista_por_encima_del_techo_se_rechaza() {
    val admin = IdentityKeyPair.generate()
    val demasiados = (1..Grupo.MAX_MIEMBROS_PROTOCOLO + 1).map { miembroDePrueba() }
    var threw = false
    try {
        Grupo.firmarLista(admin, idHex(), 1, "Grupo", demasiados)
    } catch (e: Grupo.ListaInvalida) {
        threw = true
    }
    assertTrue(threw, "firmar por encima del techo debe rechazarse")

    val enElTecho = (1..Grupo.MAX_MIEMBROS_PROTOCOLO).map { miembroDePrueba() }
    val lista = Grupo.firmarLista(admin, idHex(), 1, "Grupo", enElTecho)
    val bytes = Grupo.encodeLista(lista)
    assertTrue(Grupo.decodeLista(bytes).miembros.size == Grupo.MAX_MIEMBROS_PROTOCOLO, "el techo exacto pasa")
}

fun test_grupo_lista_version_invalida_se_rechaza() {
    var threw = false
    try {
        Grupo.firmarLista(IdentityKeyPair.generate(), idHex(), 0, "G", listOf(miembroDePrueba()))
    } catch (e: Grupo.ListaInvalida) {
        threw = true
    }
    assertTrue(threw, "la version 0 no existe: las listas empiezan en 1")
}

/**
 * Lo que decidio el diseño (§4.6): con `peer_id ‖ onion` por miembro y la
 * firma hibrida, la lista de 16 sigue en el bucket de 16 KB, el mismo de la
 * 1.x. Con 2016 bytes de claves por miembro iria al de 256 KB.
 */
fun test_grupo_lista_con_16_miembros_cabe_en_text_large() {
    val admin = IdentityKeyPair.generate()
    val miembros = (1..Grupo.MAX_MIEMBROS_PROTOCOLO).map {
        miembroDePrueba("x".repeat(56) + ".onion")
    }
    val lista = Grupo.firmarLista(admin, idHex(), 1, "n".repeat(21), miembros)
    val payload = Grupo.encode(Grupo.Subtipo.LISTA, idHex(), Grupo.encodeLista(lista))
    assertTrue(pickBucket(payload.size) == "TEXT_LARGE", "la lista maxima va en TEXT_LARGE y mide ${payload.size}")
}

fun test_grupo_presentacion_va_y_vuelve() {
    val destinatario = idHex(16)
    val invitacion = CryptoPrimitives.randomBytes(6850) // el tamano real de una invitacion completa
    val cuerpo = Grupo.encodePresentacion(destinatario, invitacion)
    val p = Grupo.decodePresentacion(cuerpo)
    assertTrue(p.peerId == destinatario, "destinatario")
    assertArrayEquals(invitacion, p.invitacion, "la invitacion viaja intacta")
    // Y cabe, con el marco de grupo, en el bucket de 16 KB.
    assertTrue(pickBucket(Grupo.encode(Grupo.Subtipo.PRESENTACION, idHex(), cuerpo).size) == "TEXT_LARGE", "una presentacion va en TEXT_LARGE")
}

/** INVITACION_DE lleva la identidad del admin, y solo vale si es la del peer_id que dice. */
fun test_grupo_invitacion_de_lleva_la_identidad_del_admin() {
    val admin = IdentityKeyPair.generate()
    val lista = Grupo.encodeLista(Grupo.firmarLista(admin, idHex(), 1, "Grupo", listOf(Grupo.Miembro(admin.peerId, "a.onion"))))
    val cuerpo = Grupo.encodeInvitacionDe(admin.peerId, admin.publicBundle(), lista)
    val d = Grupo.decodeInvitacionDe(cuerpo)!!
    assertTrue(d.adminPeerId == admin.peerId, "peer_id del admin")
    assertTrue(d.admin == admin.publicBundle(), "su identidad")
    assertArrayEquals(d.lista, lista, "y la lista")
    // Un estafeta que meta OTRA identidad bajo el peer_id del admin: null.
    val impostor = IdentityKeyPair.generate()
    assertTrue(Grupo.decodeInvitacionDe(Grupo.encodeInvitacionDe(admin.peerId, impostor.publicBundle(), lista)) == null, "identidad que no es del peer_id: descartada")
    assertTrue(Grupo.decodeInvitacionDe(cuerpo.copyOf(100)) == null, "truncada: null")
}

fun test_grupo_peticion_anadir_lleva_peer_id_y_onion() {
    val m = miembroDePrueba("z".repeat(56) + ".onion")
    val p = Grupo.decodePeticion(Grupo.encodePeticion(Grupo.Peticion(Grupo.PETICION_ANADIR, m.peerId, m)))!!
    assertTrue(p.tipo == Grupo.PETICION_ANADIR && p.peerId == m.peerId && p.miembro == m, "ida y vuelta")
}

fun test_grupo_inicia_el_par_es_deterministico_y_asimetrico() {
    val a = "0a".repeat(16)
    val b = "0b".repeat(16)
    assertTrue(Grupo.iniciaElPar(a, b), "el peer_id menor inicia")
    assertTrue(!Grupo.iniciaElPar(b, a), "el mayor NO inicia")
    assertTrue(!Grupo.iniciaElPar(a, a), "nadie se inicia a si mismo")
}
