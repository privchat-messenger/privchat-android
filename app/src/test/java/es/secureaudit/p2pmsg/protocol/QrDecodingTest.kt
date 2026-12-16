package es.secureaudit.p2pmsg.protocol

import es.secureaudit.privchat.ui.QrLuminanceDecoder
import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle

/**
 * Renderiza un QR a un plano de luminancia como el que entrega la camara y lo
 * pasa por el mismo decodificador que usa el escaner. Cubre la parte que de
 * verdad falla en silencio: el relleno por fila (rowStride) del YUV.
 */
private fun renderLuminance(text: String, scale: Int, rowPadding: Int): Triple<ByteArray, Int, Int> {
    val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(
        text,
        com.google.zxing.BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(
            com.google.zxing.EncodeHintType.ERROR_CORRECTION to
                com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.L,
            com.google.zxing.EncodeHintType.MARGIN to 3,
            com.google.zxing.EncodeHintType.CHARACTER_SET to "ISO-8859-1",
        ),
    )
    val width = matrix.width * scale
    val height = matrix.height * scale
    val rowStride = width + rowPadding
    val data = ByteArray(rowStride * height) { 0x7F } // el relleno lleva basura, como en la camara
    for (y in 0 until height) {
        for (x in 0 until width) {
            data[y * rowStride + x] = if (matrix.get(x / scale, y / scale)) 0 else 0xFF.toByte()
        }
    }
    return Triple(data, width, height)
}

fun test_qr_decoder_reads_an_invitation_from_a_camera_frame() {
    // Desde la 2.0 el QR lleva la invitacion COMPACTA (115 bytes, un codigo).
    val peer = IdentityKeyPair.generate()
    val invitation = String(
        Invitation.encodeCompactaBytes("0123456789abcdef0123456789abcdef", peer.publicBundle(), "loopback://${peer.peerId}"),
        Charsets.ISO_8859_1,
    )

    val (data, width, height) = renderLuminance(invitation, scale = 4, rowPadding = 0)
    val decoded = QrLuminanceDecoder().decode(data, width, height, width)

    assertTrue(decoded == invitation, "el decodificador debe devolver la invitacion completa")
    val leida = Invitation.leer(decoded!!) as Invitation.Leida.Compacta
    assertTrue(leida.compacta.peerId == peer.peerId, "y debe seguir siendo una invitacion valida")
}

/**
 * Con relleno por fila. Sin compactar las filas la imagen sale cizallada y no
 * decodifica nada: este test es el que evita que el escaner "no vea" nunca
 * ningun codigo en dispositivos cuya camara alinea las filas.
 */
fun test_qr_decoder_handles_row_stride_padding() {
    val (data, width, height) = renderLuminance("PRIVCHAT-STRIDE", scale = 6, rowPadding = 37)
    val decoded = QrLuminanceDecoder().decode(data, width, height, width + 37)
    assertTrue(decoded == "PRIVCHAT-STRIDE", "debe decodificar aunque rowStride sea mayor que el ancho")
}

fun test_qr_decoder_returns_null_when_there_is_no_code() {
    val blank = ByteArray(320 * 240) { 0xFF.toByte() }
    assertTrue(
        QrLuminanceDecoder().decode(blank, 320, 240, 320) == null,
        "un fotograma sin QR no debe lanzar, solo devolver null",
    )
}

fun test_qr_decoder_survives_a_truncated_frame() {
    val broken = ByteArray(100)
    assertTrue(
        QrLuminanceDecoder().decode(broken, 320, 240, 320) == null,
        "un fotograma corrupto no debe tumbar el escaner",
    )
}

/**
 * Una invitacion real que el detector normal de ZXing **no encuentra**.
 *
 * No es un caso rebuscado: sobre 400 invitaciones generadas al azar, en torno
 * al 3 % acaban con un patron de bits que el detector no localiza, y siempre
 * el mismo resultado para el mismo contenido —da igual la escala, el margen,
 * el desenfoque o que el codigo este pegado al borde o en medio de la escena—.
 * Es decir: a esa fraccion de usuarios el QR no le escaneaba nunca. Va aqui
 * literal, y no generado al azar, para que la prueba sea la misma cada vez.
 */
private const val INVITACION_QUE_EL_DETECTOR_NO_ENCUENTRA =
    "UENJAyx0_5LghvKYXPA38K_4ntAP8rdgyMN_PF1hZWIt1dVgyA66FLhtk5SQ_Ec0SevYsW9KkOlktjdUWuTjXChCvOISFYhB8MsjxhHzhQXm6YpgkKHVnaq8TvwROiPsttVWX8Rioi33EOZ_YcvG-Xr2VHA6vOffxroXpV19JEOW2mtdvtNvP7PbYdm_kJj0R2-ByWMQkGYrc9xPHUTeUi_RFCjsQteqcDCNVlQd6RZODD4NUeCeAKWslyJDMTlaaeLAWHU1BCdrjubHCLh1-7g70wwpF8lWz3O9u7RZZwdrXcMhhIOi3YVMXTRRw7enKrc7IsWf0dA6pfML_OqxnPAmT2KJIHhWX9tDIXlwwrIqW4RuVTwmuZmJ6fV_QSN4S3pvEWZao9u0Vmema9YrLes0kNFlkgChg9Q-5ph9ytyq6Ht5zfWiMbS4GVIwjIkmjwUoxZBR1wBvQmJLfNa6IBinu1Oas8fHWGc3pvZe6keesYqXDonEaCa8MeKofPkmE2qaM4aA-TMbRwIjKiS5sCdLq0DOYVG1bkcL_5I-3WhPL9mukXVtghyfPcIVsgHNo1kjgmVZbJTHWCgxQ8oZb_wfmJWh-6ovplCX1ggKW8C9iLoA9AqIQunCSpeTWjoRr3LHnYsBm1gp3PM_ctEv9AISYDyVEbfB7jyS75JuD4YtviGkiQwNB5G_G1sXviG6HFxA6ScZUMwbalJJVkWu6vEAA6eU80g0-IWj_4BgN1UhBMsS9pIaM4LL_ExfUfU5ghMCBlQYs1VyKtYuYACRyzxNn_drBODIpuVWEVZ0X7vGYgKharieGFOlAzlbIItipHEhAWpADIUp7PA0aJpwHpF2YMEik7fGgGBakVmO2mqmEjXN8Js-ybmJhPFcp5DK5ZdLrESTZ9PKAZu4ItUbk9Rb27C1jimwXpVqGRKhmNcsW_bBusMRZtZ-4nEN0pcuKEVKblcYWAtsvOuG9zkhyeYbEuxd-IAaCwgMdfvHPXgHl7CqcLNoqHMMpNtw8toX_OG-swdZdpdXidZ-YdOOn4lZQ2oDrwYB1QUcLISfXQaR-_ya_clIg5Ci51avNaNoLeAumMBBz_NdBsGogkZiJ5h1LlXL4dMBKLBqEXe7iCZ2LJNVWggbxywixkNqutDFVHiw8RlaM-sIwOzNxJKztsy0dtVyKXUUpno1zIEfRRBqzxYqHukHLgwvf9JxjgcM4uuyQpqylNNYXRhj7SN2H4kxerqB8eAXBIlwWDmD-akMewnAFUwOcYyskacwUGuBs4UU3wIrYuxO4MGV4EXFV9qI1CwbIne6ZbgWUTSeypoerclKx3iMv9kxFwcWr-lh1LIZEYgm4EhJbjRSw4KmleEqEhZc_6mhyBwpA_IW8fFcsOVpuNGT_OJupSet47vKULZa59u7BdYFQqmee4JYaPOTiPzKC1qkikS8LfDEsYNazsN_pPkrTZigopitg-mzOqNC_LErBUpBIMTHxtWWkCgdGZphfyki8zWVStiySzN0pjU3YyiDHWM1QXKEsnsb3ygaECcT9ZYWO0jBtpCUdBO3fhYoF5GaCagToQUexCUb5se_a7HFDzpp1TPJqPasSzijp8VVotSqk1VA75vNAUKkM1qZ3DiACPgXVnC5_vktrQNoZlcQsqsmMPIclbco0bau8zhY9Am__YkT3NuWnzygNxWPIympFSgc2YodMOWnfVluMZCS_IRJ8dQImItjw6WodEJSFVEfhyuAxzV9_-QzIzRV1aWhTWBLWwQB7AxTspsym73AU16MK9bsQut0S2_yxdipR8XWNdQlLoka1J2oVvGodsSDcKhL5C7HZpU17MSBxPsHkxnL-2Pvd6Wbqw-uj8yRGPnUQES82kv0is8h9b0sN2reZhgsHAPsA4Jt4zEOBYrnGsuYUvaZORXEOhkGEmfNNlYgZ3wMeNUWYYl3kVUwsMQzhdZ7MZERd8mkQwInaMUo7FUCmqfm-U3MRSzdjGXR4irfTP9A1NbNgr3DZh7ITYBlrafl_Fj5FPNdubMKanGK8hMY0y5mOm6N_cvZr6-oc42DHAPSLnzWSSv7c1AOFDXqEjkWlwLqeX0l2PF4tRiAJzbuBgYcckC_0VFgZ10DQW5hK2xvb3BiYWNrOi8vNDM4MDQyMzcwZWY0Yjc0MmY3ODZmNjU2NjI4NGEyYmQ"

fun test_qr_decoder_reads_a_code_the_plain_detector_cannot_find() {
    val (data, width, height) = renderLuminance(
        INVITACION_QUE_EL_DETECTOR_NO_ENCUENTRA,
        scale = 6,
        rowPadding = 0,
    )

    val decoded = QrLuminanceDecoder().decode(data, width, height, width)

    assertTrue(
        decoded == INVITACION_QUE_EL_DETECTOR_NO_ENCUENTRA,
        "sin el respaldo de PURE_BARCODE este codigo no se lee nunca",
    )
    // Es una invitacion de la 1.x (se conserva literal por el patron de bits
    // que interesa): la app la reconoce como tal y lo dice.
    val motivo = try {
        Invitation.decode(decoded!!)
        null
    } catch (e: Invitation.InvalidInvitation) {
        e.motivo
    }
    assertTrue(motivo == Invitation.MotivoInvitacionInvalida.DE_VERSION_ANTERIOR, "una invitacion de 1.x se reconoce: $motivo")
}

/**
 * El QR lleva la invitacion en bytes crudos, no en base64.
 *
 * Es donde mas facil se rompe algo en silencio: si ZXing decide interpretar el
 * modo binario como UTF-8 en vez de ISO-8859-1, los bytes que salen no son los
 * que entraron, y el fallo no aparece hasta que alguien intenta emparejarse.
 * Por eso se comprueba el viaje completo —codificar, renderizar, decodificar y
 * volver a parsear— y no solo que las cadenas coincidan.
 */
fun test_qr_carries_the_invitation_as_raw_bytes() {
    val peer = IdentityKeyPair.generate()
    val inviteId = "0123456789abcdef0123456789abcdef"
    val direccion = "loopback://${peer.peerId}"

    val bytes = Invitation.encodeCompactaBytes(inviteId, peer.publicBundle(), direccion)
    val payload = String(bytes, Charsets.ISO_8859_1)

    // Menos modulos que en base64: es la razon de ser de todo esto.
    val modulosBytes = es.secureaudit.privchat.ui.encodeQr(payload).width
    val modulosBase64 = es.secureaudit.privchat.ui.encodeQr(
        Invitation.encodeCompacta(inviteId, peer.publicBundle(), direccion),
    ).width
    assertTrue(
        modulosBytes < modulosBase64,
        "en bytes deben salir menos modulos que en base64: $modulosBytes vs $modulosBase64",
    )

    val (data, width, height) = renderLuminance(payload, scale = 4, rowPadding = 0)
    val leido = QrLuminanceDecoder().decode(data, width, height, width)

    assertTrue(leido != null, "el codigo en modo binario debe decodificarse")
    assertTrue(
        leido!!.toByteArray(Charsets.ISO_8859_1).contentEquals(bytes),
        "los bytes leidos deben ser exactamente los codificados",
    )

    val parsed = (Invitation.leer(leido) as Invitation.Leida.Compacta).compacta
    assertTrue(parsed.peerId == peer.peerId, "y debe seguir siendo la invitacion de ese peer")
    assertTrue(parsed.address == direccion, "con su direccion intacta")
    assertTrue(parsed.idHash.contentEquals(peer.publicBundle().idHash), "y anclar su identidad")
}

/** El texto para copiar y pegar sigue siendo base64, y las dos formas coinciden. */
fun test_pasted_base64_and_scanned_bytes_give_the_same_invitation() {
    val peer = IdentityKeyPair.generate()
    val bundle = PrekeyBundle.generate(peer).bundle
    val inviteId = "fedcba9876543210fedcba9876543210"
    val direccion = "loopback://${peer.peerId}"

    val texto = Invitation.encode(inviteId, direccion, "Ana", bundle)
    val crudo = String(Invitation.encodeCompactaBytes(inviteId, peer.publicBundle(), direccion), Charsets.ISO_8859_1)

    assertTrue(texto.startsWith("UENJ"), "el texto pegable (completo) debe seguir siendo base64")
    assertTrue(crudo.startsWith("PCK"), "el payload del QR (compacto) debe empezar por su cabecera cruda")

    val desdeTexto = Invitation.decode(texto)
    val desdeQr = (Invitation.leer(crudo) as Invitation.Leida.Compacta).compacta
    assertTrue(desdeTexto.peerId == desdeQr.peerId, "las dos formas deben dar el mismo peer")
    assertTrue(desdeTexto.inviteId == desdeQr.inviteId, "y la misma invitacion")
    assertTrue(Invitation.cuadraConCompacta(desdeTexto, desdeQr), "y la completa cuadra con la compacta")
}

/**
 * Lo que se escanea son bytes; lo que el usuario ve tiene que ser base64.
 *
 * Sin esto, tras escanear un QR el campo de "Invitación" mostraba el payload
 * crudo: empezaba por PCI, los bytes binarios se pintaban como caracteres
 * ilegibles, y esa cadena no se podia reenviar por otro canal. Funcionaba —el
 * parser acepta las dos formas— pero parecia rota.
 */
fun test_scanned_payload_is_normalised_to_pastable_text() {
    val peer = IdentityKeyPair.generate()
    val bundle = PrekeyBundle.generate(peer).bundle
    val inviteId = "00112233445566778899aabbccddeeff"
    val direccion = "loopback://${peer.peerId}"

    val crudo = String(
        Invitation.encodeCompactaBytes(inviteId, peer.publicBundle(), direccion),
        Charsets.ISO_8859_1,
    )
    val pegable = Invitation.asPastableText(crudo)

    assertTrue(pegable.startsWith("UENL"), "lo que se enseña debe ser base64, fue: ${pegable.take(8)}")
    assertTrue(
        pegable.all { it.code in 32..126 },
        "no puede quedar ningun caracter no imprimible en el texto pegable",
    )
    assertTrue(
        pegable == Invitation.encodeCompacta(inviteId, peer.publicBundle(), direccion),
        "y debe coincidir exactamente con el texto que genera la propia app",
    )
    assertTrue(
        (Invitation.leer(pegable) as Invitation.Leida.Compacta).compacta.peerId == peer.peerId,
        "y seguir siendo una invitacion valida",
    )
    // La completa tambien se normaliza, y sigue empezando por UENJ.
    val completa = String(Invitation.encodeBytes(inviteId, direccion, "Ana", bundle), Charsets.ISO_8859_1)
    assertTrue(Invitation.asPastableText(completa) == Invitation.encode(inviteId, direccion, "Ana", bundle), "la completa tambien")

    // Idempotente: pasarle algo que ya es base64 no debe estropearlo.
    assertTrue(Invitation.asPastableText(pegable) == pegable, "debe ser idempotente")
}
