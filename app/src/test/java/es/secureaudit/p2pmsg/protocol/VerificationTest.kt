package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.MatrixLuminanceSource
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.crypto.PublicIdentity

fun test_verification_roundtrip_preserves_the_identity_hash() {
    val peer = IdentityKeyPair.generate()
    val identidad = peer.publicBundle()

    val decodificado = Verification.decode(Verification.encode(identidad))

    assertArrayEquals(decodificado, identidad.idHash, "el id_hash debe salir intacto")
    assertTrue(PublicIdentity.peerIdDeHash(decodificado) == peer.peerId, "el peer_id derivado debe coincidir")
    assertTrue(Verification.coincide(identidad, decodificado), "y debe coincidir con la identidad")
}

fun test_verification_matches_only_the_same_identity() {
    val ana = IdentityKeyPair.generate().publicBundle()
    val bea = IdentityKeyPair.generate().publicBundle()

    assertTrue(Verification.coincide(ana, ana.idHash), "la propia identidad debe coincidir consigo misma")
    assertTrue(!Verification.coincide(ana, bea.idHash), "identidades distintas no deben coincidir")
}

/**
 * El caso que de verdad importa: alguien conserva dos claves y sustituye la
 * tercera. En la 1.x el peer_id salia solo de la Ed25519 y la verificacion
 * tenia que comparar las dos claves; ahora el hash cubre las tres, asi que
 * cambiar CUALQUIERA cambia tambien el peer_id y rompe la verificacion.
 */
fun test_verification_detects_any_swapped_key() {
    val ana = IdentityKeyPair.generate().publicBundle()
    val otra = IdentityKeyPair.generate().publicBundle()
    for (impostor in listOf(
        PublicIdentity(ana.ed25519Public, ana.mlDsaPublic, otra.x25519Public),
        PublicIdentity(ana.ed25519Public, otra.mlDsaPublic, ana.x25519Public),
        PublicIdentity(otra.ed25519Public, ana.mlDsaPublic, ana.x25519Public),
    )) {
        assertTrue(impostor.peerId != ana.peerId, "cambiar una clave cambia el peer_id")
        assertTrue(!Verification.coincide(ana, impostor.idHash), "y rompe la verificacion")
    }
}

/** Escanear el QR equivocado tiene que decir cual se ha escaneado, en las dos formas. */
fun test_verification_rejects_an_invitation_qr() {
    val peer = IdentityKeyPair.generate()
    val completa = Invitation.encode(
        "0123456789abcdef0123456789abcdef",
        "loopback://${peer.peerId}",
        "Ana",
        PrekeyBundle.generate(peer).bundle,
    )
    val compacta = Invitation.encodeCompacta("0123456789abcdef0123456789abcdef", peer.publicBundle(), "x".repeat(56) + ".onion")

    for (invitacion in listOf(completa, compacta)) {
        val error = try {
            Verification.decode(invitacion)
            null
        } catch (e: Verification.InvalidCode) {
            e.message
        }
        assertTrue(error != null, "una invitacion no debe colar como codigo de verificacion")
        assertTrue(
            error!!.contains("invitación"),
            "el error debe decir que lo escaneado es una invitacion, no un fallo generico: $error",
        )
    }
}

/** Un codigo de la 1.x se rechaza diciendo que es de la 1.x. */
fun test_verification_rejects_a_1x_code() {
    val v1 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
        "PCV".toByteArray() + byteArrayOf(1) + ByteArray(64),
    )
    val error = try {
        Verification.decode(v1)
        null
    } catch (e: Verification.InvalidCode) {
        e.message
    }
    assertTrue(error != null && error.contains("1.x"), "un codigo v1 se rechaza como de la 1.x: $error")
}

fun test_verification_rejects_truncated_input() {
    val completo = Verification.encode(IdentityKeyPair.generate().publicBundle())
    val cortado = completo.take(completo.length - 8)

    val rechazado = try {
        Verification.decode(cortado)
        false
    } catch (e: Verification.InvalidCode) {
        true
    }

    assertTrue(rechazado, "un codigo truncado debe rechazarse, no interpretarse a medias")
}

/**
 * El codigo no vale de nada si no se puede leer de la pantalla de otro movil.
 * Se cifra y se descifra el QR con los mismos ajustes que usa la app.
 */
fun test_verification_survives_a_qr_roundtrip() {
    val identidad = IdentityKeyPair.generate().publicBundle()
    val texto = Verification.encode(identidad)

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

    // PURE_BARCODE porque aqui la imagen es exactamente eso: el codigo y nada
    // mas. Lo que se prueba es que el formato sobrevive al viaje por un QR, no
    // que ZXing sepa localizarlo dentro de una escena.
    val decoded = com.google.zxing.qrcode.QRCodeReader().decode(
        com.google.zxing.BinaryBitmap(
            com.google.zxing.common.HybridBinarizer(MatrixLuminanceSource(matrix)),
        ),
        mapOf(com.google.zxing.DecodeHintType.PURE_BARCODE to true),
    )

    assertTrue(decoded.text == texto, "el QR debe devolver exactamente el mismo codigo")
    assertTrue(
        Verification.coincide(identidad, Verification.decode(decoded.text)),
        "y ese codigo debe seguir identificando a la misma persona",
    )
    // 36 bytes: cabe en un QR de pocos modulos, que es justo lo que hace
    // falta para leerlo de una pantalla pequena y con reflejos.
    assertTrue(
        matrix.width <= 37,
        "el QR de verificacion deberia ser pequeno, y mide ${matrix.width} modulos",
    )
}
