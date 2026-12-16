package es.secureaudit.p2pmsg

import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.protocol.Invitation
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Utilidad de desarrollo: genera una invitacion valida de un peer sintetico y
 * la escribe como PNG con su QR, para poder probar el escaner apuntando a una
 * pantalla o al poster de la escena virtual del emulador.
 *
 * No es un test del comportamiento de la app: solo corre si se le pasa
 * -Dprivchat.qrFixtureDir=<ruta>.
 */
class QrFixtureDump {

    @Test
    fun dumpInvitationQr() {
        val dir = System.getProperty("privchat.qrFixtureDir") ?: return
        val target = File(dir).also { it.mkdirs() }

        val peer = IdentityKeyPair.generate()
        val bundle = PrekeyBundle.generate(peer).bundle
        val invitation = Invitation.encode(
            "0123456789abcdef0123456789abcdef",
            "loopback://${peer.peerId}",
            "Ana",
            bundle,
        )

        File(target, "invitation.txt").writeText(invitation)
        File(target, "peer_id.txt").writeText(peer.peerId)

        val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(
            invitation,
            com.google.zxing.BarcodeFormat.QR_CODE,
            0,
            0,
            mapOf(
                com.google.zxing.EncodeHintType.ERROR_CORRECTION to
                    com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.L,
                com.google.zxing.EncodeHintType.MARGIN to 2,
                com.google.zxing.EncodeHintType.CHARACTER_SET to "ISO-8859-1",
            ),
        )

        val scale = 12
        val image = BufferedImage(matrix.width * scale, matrix.height * scale, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val on = matrix.get(x / scale, y / scale)
                image.setRGB(x, y, if (on) 0x000000 else 0xFFFFFF)
            }
        }
        ImageIO.write(image, "png", File(target, "invitation_qr.png"))

        // QR de baja densidad, para distinguir "la camara no ve el poster" de
        // "el QR es demasiado denso para esta camara".
        writeQr("PRIVCHAT-TEST", File(target, "simple_qr.png"), scale = 24)

        println("QR fixture: ${target.absolutePath}  peer_id=${peer.peerId}  chars=${invitation.length}")
    }

    private fun writeQr(text: String, file: File, scale: Int) {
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
        val image = BufferedImage(matrix.width * scale, matrix.height * scale, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                image.setRGB(x, y, if (matrix.get(x / scale, y / scale)) 0x000000 else 0xFFFFFF)
            }
        }
        ImageIO.write(image, "png", file)
        println("QR ${file.name}: ${matrix.width} modulos, ${image.width} px")
    }
}
