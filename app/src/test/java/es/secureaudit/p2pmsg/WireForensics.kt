package es.secureaudit.p2pmsg

import es.secureaudit.p2pmsg.crypto.*
import es.secureaudit.p2pmsg.protocol.*
import org.junit.Test

/**
 * Traza forense de la cadena completa: se construyen una invitacion y varios
 * sobres **reales** y se vuelca lo que un observador ve en cada punto.
 *
 * No comprueba comportamiento: es instrumentacion para la auditoria. Solo corre
 * con -Dprivchat.forensics=1 para no ensuciar la suite.
 */
class WireForensics {

    private fun hex(b: ByteArray, from: Int, len: Int) =
        b.copyOfRange(from, minOf(from + len, b.size)).joinToString(" ") { "%02x".format(it) }

    private fun campo(nombre: String, off: Int, len: Int, b: ByteArray, nota: String) {
        val muestra = if (len <= 12) hex(b, off, len) else hex(b, off, 8) + " ..."
        println("  %5d  %5d  %-24s %-28s %s".format(off, len, nombre, muestra, nota))
    }

    @Test
    fun trazaCompleta() {
        if (System.getProperty("privchat.forensics") == null) return

        val alicia = IdentityKeyPair.generate()
        val bruno = IdentityKeyPair.generate()
        val brunoGen = PrekeyBundle.generate(bruno)
        val dirBruno = "brunoxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxd.onion"
        val dirAlicia = "aliciayyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyd.onion"
        val inviteId = "0123456789abcdef0123456789abcdef"

        println("")
        println("================ 2. EMPAREJAMIENTO: la invitacion ================")
        val inv = Invitation.encodeBytes(inviteId, dirBruno, "", brunoGen.bundle)
        val texto = Invitation.encode(inviteId, dirBruno, "", brunoGen.bundle)
        println("  invitacion: ${inv.size} bytes crudos, ${texto.length} caracteres en base64")
        println("  offset    len  campo                    bytes                        que revela")
        var o = 0
        campo("magia PCI", o, 3, inv, "identifica la app"); o += 3
        campo("version", o, 1, inv, "= 4"); o += 1
        campo("invite_id", o, 16, inv, "id de esta invitacion"); o += 16
        campo("ed25519 de Bruno", o, 32, inv, "IDENTIDAD PUBLICA"); o += 32
        campo("ml-dsa-65 de Bruno", o, 1952, inv, "IDENTIDAD PUBLICA (2.0)"); o += 1952
        campo("x25519 de Bruno", o, 32, inv, "IDENTIDAD PUBLICA"); o += 32
        campo("prekey firmada", o, 32, inv, "publica"); o += 32
        campo("clave ML-KEM-768", o, 1184, inv, "publica, post-cuantica"); o += 1184
        val nOtp = inv[o].toInt()
        campo("n prekeys de un uso", o, 1, inv, "= " + nOtp); o += 1
        campo("prekeys de un uso", o, nOtp * 32, inv, nOtp.toString() + " x 32 publicas"); o += nOtp * 32
        campo("firma hibrida spk+kem", o, 3373, inv, "Ed25519 (64) + ML-DSA-65 (3309)"); o += 3373
        val nName = inv[o].toInt()
        campo("len nombre", o, 1, inv, "= " + nName); o += 1
        campo("nombre sugerido", o, nName, inv, if (nName == 0) "VACIO en produccion" else String(inv, o, nName)); o += nName
        val nAddr = inv[o].toInt()
        campo("len direccion", o, 1, inv, "= " + nAddr); o += 1
        println("  %5d  %5d  %-24s %s".format(o, nAddr, "direccion .onion", String(inv, o, nAddr) + "  EN CLARO"))
        o += nAddr
        println("  total leido: " + o + " de " + inv.size)
        println("")
        println("  >> La invitacion es 100% publica. Todo esto lo lee cualquiera que")
        println("     fotografie el QR o vea el texto pegado. Incluye tu .onion.")

        println("")
        println("================ 3. PRIMER MENSAJE: A -> B ================")
        val par = X3DH.initiate(alicia, brunoGen.bundle)
        val raizA = par.first
        val ini = par.second
        val hs = HandshakeBlock(
            senderEd25519 = alicia.ed25519Public,
            senderMlDsa = alicia.mlDsaPublic,
            senderX25519 = alicia.x25519.publicKey,
            ephemeralPublic = ini.senderEphemeralPublic,
            usedOneTimePrekey = ini.usedOneTimePrekey,
            senderAddress = dirAlicia,
            inviteId = inviteId,
            kemCiphertext = ini.kemCiphertext,
        )
        val dhB = CryptoPrimitives.generateX25519()
        val estA = RatchetState.initSender(raizA, dhB.publicKey)
        val aadAB = conversationAad(alicia.peerId, bruno.peerId)
        val sesion1 = encryptPacket(estA, Packet.newMessage("hola".toByteArray()), aadAB)
        val sobre1 = Envelope.seal(bruno.x25519.publicKey, alicia.peerId, hs, sesion1)

        println("  sobre completo: " + sobre1.size + " bytes")
        println("  offset    len  campo                    bytes                        que revela")
        campo("version", 0, 1, sobre1, "= 3, CONSTANTE")
        campo("efimera X25519", 1, 32, sobre1, "nueva por sobre, ilegible")
        val lenCab = ((sobre1[33].toInt() and 0xFF) shl 8) or (sobre1[34].toInt() and 0xFF)
        campo("len cabecera sellada", 33, 2, sobre1, "= " + lenCab + "  <-- delata handshake")
        campo("cabecera sellada", 35, lenCab, sobre1, "cifrada: emisor + handshake")
        campo("session_bytes", 35 + lenCab, sobre1.size - 35 - lenCab, sobre1, "Double Ratchet")
        println("")
        println("  Lo unico legible sin claves: 1 byte de version. Los otros 34 son")
        println("  una clave efimera irrepetible y una longitud.")

        println("")
        println("================ 4. B RECIBE, DESCIFRA Y CONTESTA ================")
        val abierto = Envelope.open(bruno.x25519.jcaPrivate, sobre1)
        val raizB = X3DH.respond(
            brunoGen.signedPrekeyPrivateJca, brunoGen.oneTimePrekeysPrivate, bruno, ini, brunoGen.kemPrivate,
        )
        val estB = RatchetState.initReceiver(raizB, dhB.publicKey, dhB.jcaPrivate)
        val p1 = decryptPacket(estB, abierto.sessionBytes, aadAB)
        println("  emisor recuperado  : " + abierto.senderPeerId.take(8) + "...  correcto=" + (abierto.senderPeerId == alicia.peerId))
        println("  direccion de vuelta: " + abierto.handshake!!.senderAddress)
        println("  texto descifrado   : " + String(p1.payload))

        println("")
        println("================ 5. SEGUNDO MENSAJE A -> B (ya con sesion) ================")
        val sesion2 = encryptPacket(estA, Packet.newMessage("segundo".toByteArray()), aadAB)
        val sobre2 = Envelope.seal(bruno.x25519.publicKey, alicia.peerId, null, sesion2)
        val lenCab2 = ((sobre2[33].toInt() and 0xFF) shl 8) or (sobre2[34].toInt() and 0xFF)
        println("  sobre 2: " + sobre2.size + " bytes   (cabecera sellada " + lenCab2 + " b, sin handshake)")
        println("  DIFERENCIA con el primero: " + (sobre1.size - sobre2.size) + " bytes")
        val p2 = decryptPacket(estB, Envelope.open(bruno.x25519.jcaPrivate, sobre2).sessionBytes, aadAB)
        println("  descifrado         : " + String(p2.payload))

        println("")
        println("================ 6. ENLAZABILIDAD ENTRE SOBRES ================")
        // Alicia manda una rafaga sin que Bruno conteste: es el caso que
        // importa, porque mientras no llegue respuesta la cadena de envio no
        // hace paso de ratchet y antes eso dejaba dhPub congelado en claro.
        val rafaga = (1..5).map {
            Envelope.seal(
                bruno.x25519.publicKey, alicia.peerId, null,
                encryptPacket(estA, Packet.newMessage(("msg" + it).toByteArray()), aadAB),
            )
        }
        println("  5 sobres seguidos de Alicia, sin respuesta de Bruno.")
        println("  tamanos: " + rafaga.map { it.size })
        println("")
        val n = rafaga.minOf { it.size }
        val constantes = mutableListOf<Int>()
        for (i in 0 until n) if (rafaga.all { it[i] == rafaga[0][i] }) constantes.add(i)
        println("  bytes IDENTICOS en los cinco: " + constantes.size + " de " + n)
        println("  posiciones: " + constantes)
        println("  esperado por azar con 5 sobres (1/256^4): practicamente 0")
        println("")
        var iguales = 0
        for (i in 0 until n) if (rafaga[0][i] == rafaga[1][i]) iguales++
        println("  entre el sobre 1 y el 2 solamente: " + iguales + " de " + n)
        println("  esperado por azar (1 de 256)      : " + (n / 256))
        println("")
        // Y el dhPub del ratchet no debe asomar en ningun sitio del sobre.
        val dh = estA.dhSelfPublic
        var asoma = false
        for (sobre in rafaga) {
            for (i in 0..sobre.size - dh.size) {
                if (sobre.copyOfRange(i, i + dh.size).contentEquals(dh)) asoma = true
            }
        }
        println("  dhPub del ratchet visible en claro en algun sobre: " + asoma)
        println("")
        rafaga.forEach { decryptPacket(estB, Envelope.open(bruno.x25519.jcaPrivate, it).sessionBytes, aadAB) }
        println("  los cinco descifran correctamente en Bruno: si")
        println("")
        println("================ 7. RELLENO vs MENSAJE REAL ================")
        val dummy = Envelope.seal(
            bruno.x25519.publicKey, alicia.peerId, null,
            encryptPacket(estA, Packet.newDummy("TEXT"), aadAB),
        )
        val corto = Envelope.seal(
            bruno.x25519.publicKey, alicia.peerId, null,
            encryptPacket(estA, Packet.newMessage("a".toByteArray()), aadAB),
        )
        val largo = Envelope.seal(
            bruno.x25519.publicKey, alicia.peerId, null,
            encryptPacket(estA, Packet.newMessage("x".repeat(900).toByteArray()), aadAB),
        )
        println("  relleno (bucket TEXT) : " + dummy.size + " bytes")
        println("  mensaje de 1 caracter : " + corto.size + " bytes")
        println("  mensaje de 900 chars  : " + largo.size + " bytes")
        println("  los tres identicos: " + (dummy.size == corto.size && corto.size == largo.size))

        println("")
        println("================ 8. VOZ A PULSAR: el clip en el cable ================")
        // docs/diseno-videollamadas.md §4.5 y §7.3: un clip de 8 s de Opus
        // (~13 KB) en un solo paquete del bucket minimo, frente a la nota de
        // voz de hoy, que va en el fragmento de 1 MB.
        val clip = Envelope.seal(
            bruno.x25519.publicKey, alicia.peerId, null,
            encryptPacket(
                estA,
                singleFragmentAttachment(AttachmentPayload.encode("voz-20260905-120000.opus", ByteArray(13_000))),
                aadAB,
            ),
        )
        val dummy16 = Envelope.seal(
            bruno.x25519.publicKey, alicia.peerId, null,
            encryptPacket(estA, Packet.newDummy("TEXT_LARGE"), aadAB),
        )
        val nota = Envelope.seal(
            bruno.x25519.publicKey, alicia.peerId, null,
            encryptPacket(
                estA,
                fragmentAttachment(AttachmentPayload.encode("nota-voz-20260905-120000.aac", ByteArray(64_000))).first(),
                aadAB,
            ),
        )
        val notaNueva = Envelope.seal(
            bruno.x25519.publicKey, alicia.peerId, null,
            encryptPacket(
                estA,
                singleFragmentAttachment(AttachmentPayload.encode("nota-voz-20260905-120000.aac", ByteArray(64_000))),
                aadAB,
            ),
        )
        println("  clip de voz a pulsar (13 KB de Opus)          : " + clip.size + " bytes")
        println("  relleno de bucket TEXT_LARGE                  : " + dummy16.size + " bytes")
        println("  nota de voz de 64 KB hasta la 1.10.x (1 MB)   : " + nota.size + " bytes")
        println("  la misma nota desde la 1.11.0 (bucket minimo) : " + notaNueva.size + " bytes")
        println("  clip y relleno de 16 KB identicos: " + (clip.size == dummy16.size))
        println("")

        println("================ 8. ADJUNTOS EN DISCO ================")
        val secreto = "CONTENIDO SENSIBLE DEL ADJUNTO".toByteArray()
        val conPin = es.secureaudit.p2pmsg.storage.ContentVault.wrap(ByteArray(32) { 7 }, secreto)
        val sinPin = es.secureaudit.p2pmsg.storage.ContentVault.wrap(null, secreto)
        println("  lo que se escribe en filesDir/attachments:")
        println("    CON PIN : " + conPin.size + " b  " + conPin.take(12).joinToString(" ") { "%02x".format(it) } + " ...")
        println("    SIN PIN : " + sinPin.size + " b  " + String(sinPin))
        println("  sin PIN el fichero es el contenido tal cual: " + sinPin.contentEquals(secreto))
        println("")
    }
}
