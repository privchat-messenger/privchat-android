package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.MatrixLuminanceSource
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.crypto.X3DH

private const val SAMPLE_INVITE_ID = "0123456789abcdef0123456789abcdef"
private val ONION = "x".repeat(56) + ".onion"

private fun sampleInvitation(): Pair<IdentityKeyPair, String> {
    val peer = IdentityKeyPair.generate()
    val generated = PrekeyBundle.generate(peer)
    return peer to Invitation.encode(
        SAMPLE_INVITE_ID,
        "loopback://${peer.peerId}",
        "Alice",
        generated.bundle,
    )
}

fun test_invitation_roundtrip_preserves_identity_and_address() {
    val (peer, text) = sampleInvitation()
    val parsed = Invitation.decode(text)

    assertTrue(parsed.peerId == peer.peerId, "el peer_id debe salir intacto")
    assertTrue(parsed.address == "loopback://${peer.peerId}", "la direccion debe salir intacta")
    assertTrue(parsed.suggestedName == "Alice", "el nombre sugerido debe salir intacto")
    assertTrue(parsed.bundle.identity == peer.publicBundle(), "las tres claves deben salir intactas")
    assertTrue(parsed.bundle.verify(), "la firma hibrida de las prekeys debe verificar")
    assertTrue(parsed.inviteId == SAMPLE_INVITE_ID, "el identificador de la invitacion debe salir intacto")
    // Y leer() dice que es la forma completa.
    assertTrue(Invitation.leer(text) is Invitation.Leida.Completa, "leer() la reconoce como completa")
}

/**
 * Cada invitacion lleva su propio identificador: es lo que permite saber cual
 * de las diez personas a las que diste un codigo es la que te escribe.
 */
fun test_each_invitation_can_carry_a_different_id() {
    val peer = IdentityKeyPair.generate()
    val bundle = PrekeyBundle.generate(peer).bundle
    val first = Invitation.decode(Invitation.encode("a".repeat(32), "loopback://x", "Yo", bundle))
    val second = Invitation.decode(Invitation.encode("b".repeat(32), "loopback://x", "Yo", bundle))

    assertTrue(first.inviteId != second.inviteId, "dos invitaciones del mismo peer se distinguen")
    assertTrue(first.peerId == second.peerId, "aunque la identidad detras sea la misma")
}

fun test_invitation_publishes_a_limited_number_of_one_time_prekeys() {
    val (_, text) = sampleInvitation()
    val parsed = Invitation.decode(text)
    assertTrue(
        parsed.bundle.oneTimePrekeysPublic.size == Invitation.PUBLISHED_ONE_TIME_PREKEYS,
        "la invitacion publica exactamente ${Invitation.PUBLISHED_ONE_TIME_PREKEYS} one-time prekeys",
    )
}

/**
 * Los tamaños que decidieron el diseño (docs/diseno-firmas-postcuanticas.md
 * §4.1 y §4.2): la completa son 6850 bytes con un onion de 62 y sin nombre
 * —diecisiete codigos QR, inaceptable—, y por eso el QR lleva la compacta:
 * 115 bytes, un solo codigo.
 */
fun test_invitation_sizes_are_the_ones_the_design_counts_on() {
    val peer = IdentityKeyPair.generate()
    val bundle = PrekeyBundle.generate(peer).bundle
    // PCI v4 (la que sirve a un 2.1 y la de las presentaciones de grupo) sigue
    // midiendo 6850; la v5 de la 2.2 son cinco bytes mas: capacidades(1) +
    // caduca(4) (docs/diseno-cierre-criptografia.md §8.3).
    val completaV4 = Invitation.encodeBytes(SAMPLE_INVITE_ID, ONION, "", bundle, 4)
    assertTrue(completaV4.size == 6850, "la invitacion completa v4 mide ${completaV4.size} bytes, no 6850")
    val completa = Invitation.encodeBytes(SAMPLE_INVITE_ID, ONION, "", bundle)
    assertTrue(completa.size == 6855, "la invitacion completa v5 mide ${completa.size} bytes, no 6855")
    val compacta = Invitation.encodeCompactaBytes(SAMPLE_INVITE_ID, peer.publicBundle(), ONION)
    assertTrue(compacta.size == 115, "la invitacion compacta mide ${compacta.size} bytes, no 115")
    assertTrue(
        bundle.kemPublic.size == es.secureaudit.p2pmsg.crypto.MlKem.PUBLIC_KEY_BYTES,
        "la completa lleva la clave ML-KEM entera",
    )
}

fun test_compact_invitation_roundtrip_in_both_pastable_forms() {
    val peer = IdentityKeyPair.generate()
    val bytes = Invitation.encodeCompactaBytes(SAMPLE_INVITE_ID, peer.publicBundle(), ONION)
    val texto = Invitation.encodeCompacta(SAMPLE_INVITE_ID, peer.publicBundle(), ONION)
    assertTrue(texto.startsWith("UENL"), "la compacta pegable empieza por UENL")
    assertTrue(Invitation.asPastableText(String(bytes, Charsets.ISO_8859_1)) == texto, "de bytes a pegable")
    for (forma in listOf(texto, String(bytes, Charsets.ISO_8859_1))) {
        assertTrue(Invitation.pareceInvitacion(forma), "se enruta como invitacion")
        val leida = Invitation.leer(forma)
        assertTrue(leida is Invitation.Leida.Compacta, "leer() la reconoce como compacta")
        val c = (leida as Invitation.Leida.Compacta).compacta
        assertTrue(c.inviteId == SAMPLE_INVITE_ID, "invite_id")
        assertTrue(c.address == ONION, "direccion")
        assertArrayEquals(c.idHash, peer.publicBundle().idHash, "el hash de la identidad")
        assertTrue(c.peerId == peer.peerId, "el peer_id sale del hash")
    }
    // decode() (solo completas) la rechaza diciendo que es compacta.
    val error = try {
        Invitation.decode(texto)
        null
    } catch (e: Invitation.InvalidInvitation) {
        e.message
    }
    assertTrue(error != null && error.contains("compacta"), "decode() dice que es compacta: $error")
}

/** El ancla: la completa que llega por el onion tiene que ser la que el QR comprometio. */
fun test_compact_invitation_anchors_the_full_one() {
    val peer = IdentityKeyPair.generate()
    val bundle = PrekeyBundle.generate(peer).bundle
    val compacta = (Invitation.leer(Invitation.encodeCompacta(SAMPLE_INVITE_ID, peer.publicBundle(), ONION)) as Invitation.Leida.Compacta).compacta
    val completa = Invitation.decode(Invitation.encode(SAMPLE_INVITE_ID, ONION, "", bundle))
    assertTrue(Invitation.cuadraConCompacta(completa, compacta), "la misma persona, invitacion y direccion cuadra")

    val otraPersona = Invitation.decode(Invitation.encode(SAMPLE_INVITE_ID, ONION, "", PrekeyBundle.generate(IdentityKeyPair.generate()).bundle))
    assertTrue(!Invitation.cuadraConCompacta(otraPersona, compacta), "otra identidad NO cuadra aunque diga el mismo invite_id")
    val otroId = Invitation.decode(Invitation.encode("f".repeat(32), ONION, "", bundle))
    assertTrue(!Invitation.cuadraConCompacta(otroId, compacta), "otro invite_id no cuadra")
    val otraDireccion = Invitation.decode(Invitation.encode(SAMPLE_INVITE_ID, "y".repeat(56) + ".onion", "", bundle))
    assertTrue(!Invitation.cuadraConCompacta(otraDireccion, compacta), "otra direccion no cuadra")
}

/** La peticion y la respuesta por el onion: tallas fijas, y la respuesta «no disponible» mide lo mismo. */
fun test_invitation_request_and_response_have_fixed_sizes() {
    val peticion = Invitation.encodePeticion(SAMPLE_INVITE_ID)
    assertTrue(peticion.size == Invitation.PETICION_BYTES && Invitation.PETICION_BYTES == 64, "peticion de 64")
    assertTrue(Invitation.esPeticion(peticion), "se reconoce como peticion")
    assertTrue(Invitation.decodePeticion(peticion)?.inviteId == SAMPLE_INVITE_ID, "el invite_id pedido")
    assertTrue(Invitation.decodePeticion(peticion)?.version == 2, "la 2.2 pide con v2")
    assertTrue(!Invitation.esPeticion(ByteArray(64)), "64 bytes de ceros no son una peticion")
    assertTrue(Invitation.decodePeticion(peticion.copyOf(63)) == null, "truncada -> null")

    val peer = IdentityKeyPair.generate()
    val completa = Invitation.encodeBytes(SAMPLE_INVITE_ID, ONION, "", PrekeyBundle.generate(peer).bundle)
    val con = Invitation.encodeRespuesta(completa)
    val sin = Invitation.encodeRespuesta(null)
    assertTrue(con.size == Invitation.RESPUESTA_BYTES && sin.size == Invitation.RESPUESTA_BYTES, "las dos respuestas miden igual")
    assertArrayEquals(Invitation.decodeRespuesta(con)!!, completa, "la invitacion sale intacta")
    assertTrue(Invitation.decodeRespuesta(sin) == null, "«no disponible» es null, no un error")
    assertTrue(
        Invitation.decode(String(Invitation.decodeRespuesta(con)!!, Charsets.ISO_8859_1)).peerId == peer.peerId,
        "y lo que trae es una invitacion completa valida",
    )
}

fun test_invitation_response_manipulated_is_rejected() {
    val peer = IdentityKeyPair.generate()
    val completa = Invitation.encodeBytes(SAMPLE_INVITE_ID, ONION, "", PrekeyBundle.generate(peer).bundle)
    val buena = Invitation.encodeRespuesta(completa)
    var rechazadas = 0
    for (mala in listOf(
        buena.copyOf(buena.size - 1),
        buena.copyOf().also { it[0] = 'X'.code.toByte() },
        buena.copyOf().also { it[4] = 9 },
        buena.copyOf().also { it[5] = 7 },
        buena.copyOf().also { it[6] = 0x7F; it[7] = 0x7F },
    )) {
        try {
            Invitation.decodeRespuesta(mala)
        } catch (e: Invitation.InvalidInvitation) {
            rechazadas++
        }
    }
    assertTrue(rechazadas == 5, "las cinco respuestas rotas deben rechazarse ($rechazadas)")
    // Una invitacion manipulada dentro de una respuesta bien formada cae en decode().
    val manipulada = completa.copyOf().also { it[100] = (it[100].toInt() xor 0xFF).toByte() }
    assertTrue(rejects(String(Invitation.decodeRespuesta(Invitation.encodeRespuesta(manipulada))!!, Charsets.ISO_8859_1)), "manipulada dentro: rechazada")
}

fun test_tampered_invitation_is_rejected() {
    val (_, text) = sampleInvitation()

    val truncated = text.dropLast(20)
    assertTrue(rejects(truncated), "una invitacion truncada debe rechazarse")

    assertTrue(rejects("esto no es una invitacion"), "texto arbitrario debe rechazarse")

    // Se cambia un byte de la signed prekey: la firma deja de cuadrar.
    val raw = java.util.Base64.getUrlDecoder().decode(text)
    val spkOffset = 3 + 1 + 16 + es.secureaudit.p2pmsg.crypto.PublicIdentity.BYTES + 4
    raw[spkOffset] = (raw[spkOffset].toInt() xor 0xFF).toByte()
    val tampered = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    assertTrue(rejects(tampered), "una signed prekey manipulada debe rechazarse")

    // Un byte de la clave ML-DSA: cambia la identidad, y la firma ya no es de ella.
    val raw2 = java.util.Base64.getUrlDecoder().decode(text)
    raw2[3 + 1 + 16 + 32 + 500] = (raw2[3 + 1 + 16 + 32 + 500].toInt() xor 0xFF).toByte()
    assertTrue(rejects(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(raw2)), "una ML-DSA manipulada debe rechazarse")
}

/** Una invitacion de la 1.x se rechaza diciendo que es de la 1.x. */
fun test_1x_invitation_is_rejected_as_previous_version() {
    val v3 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
        "PCI".toByteArray() + byteArrayOf(3) + ByteArray(1650),
    )
    val motivo = try {
        Invitation.decode(v3)
        null
    } catch (e: Invitation.InvalidInvitation) {
        e.motivo
    }
    assertTrue(motivo == Invitation.MotivoInvitacionInvalida.DE_VERSION_ANTERIOR, "motivo DE_VERSION_ANTERIOR, fue $motivo")
}

/**
 * Prueba de verdad del camino del QR: se codifica la invitacion COMPACTA en
 * un QR y se vuelve a leer de la matriz de modulos, sin camara de por medio.
 * Y se comprueba que es un solo codigo pequeño: 41 modulos.
 */
fun test_compact_invitation_survives_a_qr_roundtrip() {
    val peer = IdentityKeyPair.generate()
    val bytes = Invitation.encodeCompactaBytes(SAMPLE_INVITE_ID, peer.publicBundle(), ONION)
    val texto = String(bytes, Charsets.ISO_8859_1)
    val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(
        texto,
        com.google.zxing.BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(
            com.google.zxing.EncodeHintType.ERROR_CORRECTION to
                com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.L,
            com.google.zxing.EncodeHintType.MARGIN to 1,
            com.google.zxing.EncodeHintType.CHARACTER_SET to "ISO-8859-1",
        ),
    )
    assertTrue(matrix.width <= 43, "la compacta cabe en un QR pequeño, y mide ${matrix.width} modulos")

    val decoded = com.google.zxing.qrcode.QRCodeReader().decode(
        com.google.zxing.BinaryBitmap(
            com.google.zxing.common.HybridBinarizer(MatrixLuminanceSource(matrix)),
        ),
        mapOf(com.google.zxing.DecodeHintType.PURE_BARCODE to true),
    )

    assertTrue(decoded.text == texto, "el QR debe devolver exactamente la misma invitacion")
    val leida = Invitation.leer(decoded.text) as Invitation.Leida.Compacta
    assertTrue(leida.compacta.peerId == peer.peerId, "y esa invitacion debe seguir siendo valida")
}

fun test_x3dh_picks_a_random_one_time_prekey() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val bundle = PrekeyBundle.generate(bob, numOneTime = 10).bundle

    val used = (1..40).map { X3DH.initiate(alice, bundle).second.usedOneTimePrekey!!.toList() }.toSet()
    assertTrue(
        used.size > 1,
        "el iniciador no puede coger siempre la misma one-time prekey: dejaria de ser de un solo uso",
    )
}

private fun rejects(text: String): Boolean = try {
    Invitation.decode(text)
    false
} catch (e: Invitation.InvalidInvitation) {
    true
}

/**
 * Dos invitaciones del mismo usuario tienen que diferenciarse **solo** en el
 * `invite_id`, en las dos formas.
 */
fun test_two_invitations_differ_only_in_the_invite_id() {
    val peer = IdentityKeyPair.generate()
    val bundle = PrekeyBundle.generate(peer).bundle
    val direccion = "loopback://${peer.peerId}"

    val idAna = "0123456789abcdef0123456789abcdef"
    val idBea = "fedcba9876543210fedcba9876543210"
    for ((paraAna, paraBea) in listOf(
        Invitation.decodeBytes(Invitation.encode(idAna, direccion, "Yo", bundle)) to
            Invitation.decodeBytes(Invitation.encode(idBea, direccion, "Yo", bundle)),
        Invitation.encodeCompactaBytes(idAna, peer.publicBundle(), direccion) to
            Invitation.encodeCompactaBytes(idBea, peer.publicBundle(), direccion),
    )) {
        assertTrue(paraAna.size == paraBea.size, "dos invitaciones deben medir lo mismo")
        val distintos = paraAna.indices.filter { paraAna[it] != paraBea[it] }
        // La cabecera es la magia + version = 4 bytes; el invite_id son los 16
        // siguientes. Cualquier diferencia fuera de ese rango significa que algo
        // del destinatario se ha colado en el codigo.
        val fuera = distintos.filter { it < 4 || it >= 4 + Invitation.INVITE_ID_BYTES }
        assertTrue(fuera.isEmpty(), "solo el invite_id puede cambiar entre invitaciones; cambian tambien los bytes $fuera")
    }
}


// ---------------- 2.2: invitacion v5, PCIF v2 (docs/diseno-cierre-criptografia.md §8.3, §8.4) ----------------

fun test_invitation_v5_carries_signed_capabilities_and_expiry() {
    val peer = IdentityKeyPair.generate()
    val gen = PrekeyBundle.generate(peer, numOneTime = 0)
    val v5 = Invitation.encodeBytes(SAMPLE_INVITE_ID, ONION, "Ana", gen.bundle)
    val v4 = Invitation.encodeBytes(SAMPLE_INVITE_ID, ONION, "Ana", gen.bundle, 4)
    assertTrue(v5.size == v4.size + 5, "la v5 son la v4 mas capacidades(1) y caduca(4): ${v5.size} vs ${v4.size}")
    assertTrue(v5[3] == 5.toByte() && v4[3] == 4.toByte(), "cada una con su version")

    val p5 = Invitation.decode(String(v5, Charsets.ISO_8859_1))
    assertTrue(p5.version == 5, "leida como v5")
    assertTrue(p5.bundle.abreSobreHibrido(), "dice que abre el primer sobre hibrido")
    assertTrue(p5.bundle.caduca == gen.bundle.caduca && p5.bundle.caduca > 0, "y hasta cuando vale")
    assertTrue(p5.bundle.verify(), "verifica (con la firma v3)")
    assertTrue(p5.bundle.firmaV3 != null && p5.bundle.firma.isEmpty(), "en una v5 solo viaja la firma v3")

    val p4 = Invitation.decode(String(v4, Charsets.ISO_8859_1))
    assertTrue(p4.version == 4 && !p4.bundle.abreSobreHibrido() && p4.bundle.caduca == 0, "una v4 no sabe nada de eso")
    assertTrue(p4.bundle.verify() && !p4.bundle.caducada(), "y verifica con la firma v2, sin caducidad conocida")
}

fun test_invitation_v5_tampered_capabilities_are_rejected() {
    val peer = IdentityKeyPair.generate()
    val gen = PrekeyBundle.generate(peer, numOneTime = 0)
    val v5 = Invitation.encodeBytes(SAMPLE_INVITE_ID, ONION, "", gen.bundle)
    // capacidades va justo despues de invite_id(16) + identidad(2016) + spk(32) + kem(1184), tras magia(3) y version(1)
    val idx = 3 + 1 + 16 + 2016 + 32 + 1184
    val tocada = v5.copyOf().also { it[idx] = 0 }
    var motivo: Invitation.MotivoInvitacionInvalida? = null
    try {
        Invitation.decode(String(tocada, Charsets.ISO_8859_1))
    } catch (e: Invitation.InvalidInvitation) {
        motivo = e.motivo
    }
    assertTrue(motivo == Invitation.MotivoInvitacionInvalida.MANIPULADA, "quitar la capacidad rompe la firma: $motivo")
}

fun test_invitation_v5_expired_is_rejected_before_creating_anything() {
    val peer = IdentityKeyPair.generate()
    val hace40Dias = System.currentTimeMillis() - 40L * 24 * 60 * 60 * 1000
    val vieja = PrekeyBundle.generate(peer, numOneTime = 0, ahoraMs = hace40Dias)
    assertTrue(vieja.bundle.caducada(), "una generacion de hace 40 dias ha caducado (vale 28)")
    var motivo: Invitation.MotivoInvitacionInvalida? = null
    try {
        Invitation.decode(String(Invitation.encodeBytes(SAMPLE_INVITE_ID, ONION, "", vieja.bundle), Charsets.ISO_8859_1))
    } catch (e: Invitation.InvalidInvitation) {
        motivo = e.motivo
    }
    assertTrue(motivo == Invitation.MotivoInvitacionInvalida.CADUCADA, "y se dice con su motivo: $motivo")
    // La misma en v4 no lleva fecha: no se puede saber, y no se rechaza.
    val p4 = Invitation.decode(String(Invitation.encodeBytes(SAMPLE_INVITE_ID, ONION, "", vieja.bundle, 4), Charsets.ISO_8859_1))
    assertTrue(!p4.bundle.caducada(), "una v4 no caduca porque no dice cuando")
}

fun test_pcif_v1_and_v2_are_served_their_own_invitation_version() {
    val v2 = Invitation.decodePeticion(Invitation.encodePeticion(SAMPLE_INVITE_ID))!!
    val v1 = Invitation.decodePeticion(Invitation.encodePeticion(SAMPLE_INVITE_ID, 1))!!
    assertTrue(v2.version == 2 && v2.versionInvitacion == Invitation.VERSION_5, "quien pide con v2 recibe v5")
    assertTrue(v1.version == 1 && v1.versionInvitacion == 4.toByte(), "quien pide con v1 (un 2.1) recibe v4")
    val desconocida = Invitation.encodePeticion(SAMPLE_INVITE_ID, 3)
    assertTrue(Invitation.decodePeticion(desconocida) == null, "una version que no se conoce no se atiende")
}
