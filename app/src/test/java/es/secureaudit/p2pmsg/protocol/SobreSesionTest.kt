package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.MlKem
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.crypto.RatchetState
import es.secureaudit.p2pmsg.crypto.SessionSecrets
import es.secureaudit.p2pmsg.crypto.X3DH

/**
 * El sobre de sesion (2.2, docs/diseno-cierre-criptografia.md §3): la
 * cabecera sellada deja de depender de la X25519 de identidad y pasa a
 * sellarse con una clave que sale del ratchet. Lo que fijan estas pruebas:
 * que abre en cada epoca y con los sobres atrasados, que mide lo mismo que
 * el de siempre, que la sal nunca se repite, que un 2.1 sigue recibiendo lo
 * que sabe abrir, y —lo que importa— que **la identidad ya no abre** un
 * sobre de sesion. Y el primer sobre hibrido (§4), que sin la privada KEM no
 * se abre.
 */

private val AAD = "conversacion".toByteArray()

private class Pareja(val alice: IdentityKeyPair, val bob: IdentityKeyPair, val a: RatchetState, val b: RatchetState)

/**
 * Dos ratchets nacidos de un PQXDH de verdad: con claves de sobre desde el
 * primer paquete. Con [anunciar], los dos parten con el bit puesto; sin el,
 * el bit lo lleva el remolque de cada paquete, como en el motor.
 */
private fun parejaPqxdh(anunciar: Boolean = true): Pareja {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val bobGen = PrekeyBundle.generate(bob)
    val (secretosA, inicial) = X3DH.initiate(alice, bobGen.bundle)
    val secretosB = X3DH.respond(bobGen.signedPrekeyPrivateJca, bobGen.oneTimePrekeysPrivate, bob, inicial, bobGen.kemPrivate)
    val a = RatchetState.initSender(secretosA, bobGen.bundle.signedPrekeyPublic)
    val b = RatchetState.initReceiver(secretosB, bobGen.bundle.signedPrekeyPublic, bobGen.signedPrekeyPrivateJca)
    // Los dos han dicho que abren sobres de sesion (el bit del remolque).
    if (anunciar) {
        a.pq.suAbreSobres = true
        b.pq.suAbreSobres = true
    }
    return Pareja(alice, bob, a, b)
}

/**
 * Lo que decide `ChatEngine.sellar` sin handshake: de sesion si el otro
 * puso el bit y hay clave; si no, a la identidad. Devuelve el sobre y si
 * fue de sesion.
 */
private fun sellarComoElMotor(de: RatchetState, remitente: IdentityKeyPair, destinatario: IdentityKeyPair, texto: String): Pair<ByteArray, Boolean> {
    val session = encryptPacket(de, Packet.newMessage(texto.toByteArray()), AAD)
    val clave = if (de.pq.suAbreSobres) de.claveDeSobreParaSellar() else null
    return if (clave != null) {
        Envelope.sealConClaveDeSesion(clave, remitente.peerId, session) to true
    } else {
        Envelope.seal(destinatario.publicBundle().x25519Public, remitente.peerId, null, session) to false
    }
}

/** Un ratchet tal como lo carga la 2.2 desde un `ratchet_state` de 2.1: sin ninguna clave de sobre y sin el bit. */
private fun comoRecienActualizado(estado: RatchetState): RatchetState {
    val json = org.json.JSONObject(es.secureaudit.p2pmsg.storage.RatchetStateCodec.encode(estado))
    for (k in listOf("sobre_send", "nsobre_send", "sobre_recv", "nsobre_recv")) json.remove(k)
    json.getJSONObject("pq").remove("abre_sobres")
    val saltadas = json.optJSONArray("skipped_keys")
    if (saltadas != null) for (i in 0 until saltadas.length()) saltadas.getJSONObject(i).remove("sobre_key")
    val cargado = es.secureaudit.p2pmsg.storage.RatchetStateCodec.decode(json.toString())
    assertTrue(cargado.claveDeSobreParaSellar() == null && cargado.clavesDeSobreParaAbrir().isEmpty() && !cargado.pq.suAbreSobres, "cargado como de 2.1: sin claves ni bit")
    return cargado
}

/** Lo que hace el motor al enviar: cuerpo por el ratchet, sobre con la clave de la epoca. */
private fun enviarSesion(de: RatchetState, remitente: IdentityKeyPair, texto: String): ByteArray {
    val session = encryptPacket(de, Packet.newMessage(texto.toByteArray()), AAD)
    val clave = de.claveDeSobreParaSellar() ?: throw AssertionError("sin clave de sobre de envio")
    return Envelope.sealConClaveDeSesion(clave, remitente.peerId, session)
}

/** Lo que hace el motor al recibir: abrir el sobre probando las claves del contacto, luego el ratchet. */
private fun recibirSesion(en: RatchetState, contacto: String, priv: es.secureaudit.p2pmsg.crypto.ClavePrivadaX25519, sobre: ByteArray): Pair<String, String> {
    val abierto = Envelope.abrir(sobre, listOf(contacto to en.clavesDeSobreParaAbrir()), priv, emptyList())
    val paquete = decryptPacket(en, abierto.sobre.sessionBytes, AAD)
    return String(paquete.payload) to (abierto.contacto ?: "identidad")
}

fun test_sobre_de_sesion_va_y_vuelve_y_mide_lo_mismo() {
    val p = parejaPqxdh()
    val sobre = enviarSesion(p.a, p.alice, "hola")
    val deIdentidad = Envelope.seal(p.bob.publicBundle().x25519Public, p.alice.peerId, null, encryptPacket(p.a, Packet.newMessage("hola".toByteArray()), AAD))
    assertTrue(sobre.size == deIdentidad.size, "el sobre de sesion mide lo mismo que el de identidad: ${sobre.size} vs ${deIdentidad.size}")
    assertTrue(sobre[0] == Envelope.VERSION, "misma version de sobre")
    val (texto, quien) = recibirSesion(p.b, p.alice.peerId, p.bob.x25519.jcaPrivate, sobre)
    assertTrue(texto == "hola" && quien == p.alice.peerId, "abre con la clave de sesion de Alice y dice quien es")
}

fun test_las_claves_de_sobre_siguen_al_ratchet_epoca_a_epoca() {
    val p = parejaPqxdh()
    var abiertosPorSesion = 0
    repeat(6) { i ->
        val ida = enviarSesion(p.a, p.alice, "a$i")
        val (t1, q1) = recibirSesion(p.b, p.alice.peerId, p.bob.x25519.jcaPrivate, ida)
        assertTrue(t1 == "a$i", "ida $i")
        if (q1 == p.alice.peerId) abiertosPorSesion++
        val vuelta = enviarSesion(p.b, p.bob, "b$i")
        val (t2, q2) = recibirSesion(p.a, p.bob.peerId, p.alice.x25519.jcaPrivate, vuelta)
        assertTrue(t2 == "b$i", "vuelta $i")
        if (q2 == p.bob.peerId) abiertosPorSesion++
    }
    assertTrue(abiertosPorSesion == 12, "cada paso DH cambia la clave de sobre y el otro la tiene ya derivada: $abiertosPorSesion de 12 por sesion")
}

fun test_un_sobre_atrasado_abre_con_la_clave_de_su_epoca() {
    val p = parejaPqxdh()
    val p1 = enviarSesion(p.a, p.alice, "uno")
    val p2 = enviarSesion(p.a, p.alice, "dos")
    // Llega el segundo; el primero se retrasa: su clave de mensaje queda
    // guardada, y con ella la clave de sobre de su epoca.
    assertTrue(recibirSesion(p.b, p.alice.peerId, p.bob.x25519.jcaPrivate, p2).first == "dos", "dos")
    // Dos epocas mas adelante.
    recibirSesion(p.a, p.bob.peerId, p.alice.x25519.jcaPrivate, enviarSesion(p.b, p.bob, "r1"))
    recibirSesion(p.b, p.alice.peerId, p.bob.x25519.jcaPrivate, enviarSesion(p.a, p.alice, "tres"))
    recibirSesion(p.a, p.bob.peerId, p.alice.x25519.jcaPrivate, enviarSesion(p.b, p.bob, "r2"))
    recibirSesion(p.b, p.alice.peerId, p.bob.x25519.jcaPrivate, enviarSesion(p.a, p.alice, "cuatro"))
    // Y ahora el atrasado.
    val (texto, quien) = recibirSesion(p.b, p.alice.peerId, p.bob.x25519.jcaPrivate, p1)
    assertTrue(texto == "uno" && quien == p.alice.peerId, "el sobre atrasado abre con la clave de sobre guardada junto a su clave saltada")
}

fun test_la_sal_del_sobre_nunca_se_repite() {
    val clave = CryptoPrimitives.randomBytes(32)
    val peer = IdentityKeyPair.generate().peerId
    val sales = HashSet<String>()
    repeat(300) {
        val sobre = Envelope.sealConClaveDeSesion(clave, peer, CryptoPrimitives.randomBytes(64))
        val sal = sobre.copyOfRange(1, 33)
        assertTrue(!sal.contentEquals(clave), "la sal no es la clave")
        sales.add(sal.joinToString("") { "%02x".format(it) })
    }
    assertTrue(sales.size == 300, "trescientos sobres, trescientas sales")
}

/**
 * Un 2.1 no pone el bit y no sabe abrir sobres de sesion: lo que hace el
 * motor de un 2.2 con el es sellar a la identidad, y eso un 2.1 lo abre con
 * `Envelope.open` de siempre. Y un 2.2 con el bit puesto pero sin clave
 * todavia (sesion heredada) tambien sella a la identidad.
 */
fun test_un_21_recibe_sobres_a_la_identidad_y_los_abre() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    // Sesion heredada de la 2.1: secretos sin claves de sobre.
    val secretos = SessionSecrets(CryptoPrimitives.randomBytes(32), CryptoPrimitives.randomBytes(32), CryptoPrimitives.randomBytes(32))
    val bobDh = CryptoPrimitives.generateX25519()
    val a = RatchetState.initSender(secretos, bobDh.publicKey)
    val b = RatchetState.initReceiver(secretos, bobDh.publicKey, bobDh.jcaPrivate)
    assertTrue(a.claveDeSobreParaSellar() == null, "una sesion heredada no tiene clave de sobre hasta su primer paso DH")

    // Lo que decide el motor: sin clave (o sin bit), a la identidad.
    val session = encryptPacket(a, Packet.newMessage("de un 2.2 a un 2.1".toByteArray()), AAD)
    val sobre = Envelope.seal(bob.publicBundle().x25519Public, alice.peerId, null, session)
    val abierto21 = Envelope.open(bob.x25519.jcaPrivate, sobre)
    assertTrue(String(decryptPacket(b, abierto21.sessionBytes, AAD).payload) == "de un 2.2 a un 2.1", "el 2.1 lo abre como siempre")

    // Tras un paso DH la sesion heredada YA tiene claves de sobre, en los dos lados.
    val vuelta = encryptPacket(b, Packet.newMessage("respuesta".toByteArray()), AAD)
    decryptPacket(a, vuelta, AAD)
    assertTrue(a.claveDeSobreParaSellar() != null, "tras el primer paso DH la sesion heredada ya sella de sesion")
    assertTrue(b.clavesDeSobreParaAbrir().isNotEmpty(), "y el otro ya tiene con que abrir")
}

/** La propiedad que justifica todo esto: la X25519 de identidad no abre un sobre de sesion. */
fun test_la_identidad_no_abre_un_sobre_de_sesion() {
    val p = parejaPqxdh()
    val sobreSesion = enviarSesion(p.a, p.alice, "secreto")
    var abierto = false
    try {
        Envelope.open(p.bob.x25519.jcaPrivate, sobreSesion)
        abierto = true
    } catch (e: EnvelopeError) {
    }
    assertTrue(!abierto, "quien tenga la X25519 de identidad de Bob no puede abrir un sobre de sesion")
    // Ni tampoco quien tenga las claves de OTRO contacto.
    var conOtras = false
    try {
        Envelope.abrir(sobreSesion, listOf("otro" to listOf(CryptoPrimitives.randomBytes(32))), p.bob.x25519.jcaPrivate, emptyList())
        conOtras = true
    } catch (e: EnvelopeError) {
    }
    assertTrue(!conOtras, "otras claves de sesion tampoco")
    // Y con la buena, si: y la cabecera tiene que decir que es de ese contacto.
    val ok = Envelope.abrir(sobreSesion, listOf(p.alice.peerId to p.b.clavesDeSobreParaAbrir()), p.bob.x25519.jcaPrivate, emptyList())
    assertTrue(ok.contacto == p.alice.peerId && ok.sobre.senderPeerId == p.alice.peerId, "abre con la de Alice y es de Alice")
}

/** Un sobre de sesion cuya cabecera dice ser de otro es un error, no un contacto cambiado. */
fun test_un_sobre_de_sesion_con_cabecera_de_otro_se_rechaza() {
    val p = parejaPqxdh()
    val session = encryptPacket(p.a, Packet.newMessage("x".toByteArray()), AAD)
    val impostor = IdentityKeyPair.generate().peerId
    val sobre = Envelope.sealConClaveDeSesion(p.a.claveDeSobreParaSellar()!!, impostor, session)
    var lanzo = false
    try {
        Envelope.abrir(sobre, listOf(p.alice.peerId to p.b.clavesDeSobreParaAbrir()), p.bob.x25519.jcaPrivate, emptyList())
    } catch (e: EnvelopeError) {
        lanzo = true
    }
    assertTrue(lanzo, "la clave de Alice abre una cabecera que dice ser de otro: rechazado")
}

// ---------------- El primer sobre hibrido (sobre v4) ----------------

private fun handshakeDe(sender: IdentityKeyPair) = HandshakeBlock(
    senderEd25519 = sender.publicBundle().ed25519Public,
    senderMlDsa = sender.publicBundle().mlDsaPublic,
    senderX25519 = sender.publicBundle().x25519Public,
    ephemeralPublic = CryptoPrimitives.randomBytes(32),
    usedOneTimePrekey = null,
    senderAddress = "eochgi3alnzonaqtc5xjix5ulnquqbmxngjbrzrejvwjed2wierguryd.onion",
    inviteId = "fedcba9876543210fedcba9876543210",
    kemCiphertext = CryptoPrimitives.randomBytes(MlKem.CIPHERTEXT_BYTES),
)

fun test_primer_sobre_hibrido_abre_con_dh_y_kem_y_sin_kem_no() {
    val alice = IdentityKeyPair.generate()
    val bob = IdentityKeyPair.generate()
    val gen = PrekeyBundle.generate(bob)
    val session = CryptoPrimitives.randomBytes(1121)
    val hibrido = Envelope.sealHibrido(bob.publicBundle().x25519Public, gen.bundle.kemPublic, alice.peerId, handshakeDe(alice), session)
    val clasico = Envelope.seal(bob.publicBundle().x25519Public, alice.peerId, handshakeDe(alice), session)
    assertTrue(hibrido.size == clasico.size + MlKem.CIPHERTEXT_BYTES, "+1088 B, solo en ese sobre: ${hibrido.size} vs ${clasico.size}")
    assertTrue(hibrido[0] == Envelope.VERSION_HIBRIDO, "version 4")

    val ok = Envelope.abrir(hibrido, emptyList(), bob.x25519.jcaPrivate, listOf(gen.kemPrivate))
    assertTrue(ok.sobre.senderPeerId == alice.peerId && ok.sobre.handshake != null && ok.contacto == null, "abre con DH + KEM y trae el handshake")
    assertArrayEquals(ok.sobre.sessionBytes, session, "los bytes de sesion salen intactos")

    var sinKem = false
    try {
        Envelope.abrir(hibrido, emptyList(), bob.x25519.jcaPrivate, emptyList())
        sinKem = true
    } catch (e: EnvelopeError) {
    }
    assertTrue(!sinKem, "con la X25519 de identidad sola NO se abre: hace falta la privada KEM")

    // Varias generaciones: la buena es la ultima que se prueba.
    val otra = PrekeyBundle.generate(bob)
    val conTrial = Envelope.abrir(hibrido, emptyList(), bob.x25519.jcaPrivate, listOf(otra.kemPrivate, gen.kemPrivate))
    assertTrue(conTrial.sobre.senderPeerId == alice.peerId, "probando generaciones, abre con la que toca")

    // Un 2.1 lo descarta por version sin abrirlo (su Envelope solo admite la 3;
    // eso no se puede ejecutar aqui). Lo que si se comprueba: la entrada de
    // compatibilidad, que solo tiene la identidad, tampoco lo abre.
    var soloIdentidad = false
    try {
        Envelope.open(bob.x25519.jcaPrivate, hibrido)
        soloIdentidad = true
    } catch (e: EnvelopeError) {
    }
    assertTrue(!soloIdentidad, "sin la privada KEM no hay sobre v4 que valga")
}

/**
 * Fallo 65 (Tor real, 09-09-2026). Bruno estaba en 2.1 mientras Alicia, ya
 * en 2.2, derivaba claves de sobre en cada paso; Bruno se actualiza y carga
 * el ratchet sin ninguna. Si Bruno anunciara el bit de entrada, Alicia
 * sellaria con la clave de la epoca en curso —que Bruno nunca tuvo— y Bruno
 * descartaria sobre tras sobre hasta dar la sesion por rota. Lo que se fija:
 * el bit solo se pone cuando se tiene la clave de la proxima epoca del otro,
 * a Bruno le llegan primero sobres a la identidad, y en cuanto da un medio
 * paso en 2.2 la conversacion pasa sola a sobres de sesion en los dos
 * sentidos sin perder ni uno.
 */
fun test_un_22_recien_actualizado_no_anuncia_claves_que_no_tiene() {
    val p = parejaPqxdh(anunciar = false)
    // Unas cuantas idas y vueltas con los dos «en 2.2»: Alicia tiene claves
    // de sobre de todas las epocas.
    repeat(3) { i ->
        val (ida, _) = sellarComoElMotor(p.a, p.alice, p.bob, "ida $i")
        recibirSesion(p.b, p.alice.peerId, p.bob.x25519.jcaPrivate, ida)
        val (vuelta, _) = sellarComoElMotor(p.b, p.bob, p.alice, "vuelta $i")
        recibirSesion(p.a, p.bob.peerId, p.alice.x25519.jcaPrivate, vuelta)
    }
    // Bruno «era 2.1» durante todo eso: su estado no tiene claves de sobre
    // ni bit, y Alicia nunca le vio el bit.
    val bruno = comoRecienActualizado(p.b)
    p.a.pq.suAbreSobres = false

    // 1. Bruno escribe primero: su remolque NO lleva el bit (no tiene la
    //    clave de la proxima epoca de Alicia), y sella a la identidad.
    val (b1, s1) = sellarComoElMotor(bruno, p.bob, p.alice, "hola desde la 2.2 recien puesta")
    assertTrue(!s1, "Bruno sella a la identidad")
    val (t1, _) = recibirSesion(p.a, p.bob.peerId, p.alice.x25519.jcaPrivate, b1)
    assertTrue(t1 == "hola desde la 2.2 recien puesta" && !p.a.pq.suAbreSobres, "Alicia lee el mensaje y sigue sin ver el bit")

    // 2. Alicia contesta: a la identidad, porque Bruno no ha anunciado nada.
    //    Con el bit pegado de antes, este sobre iria con una clave que Bruno
    //    no tiene y no abriria.
    val (a1, s2) = sellarComoElMotor(p.a, p.alice, p.bob, "te leo")
    assertTrue(!s2, "Alicia sella a la identidad mientras Bruno no tenga la clave")
    val (t2, q2) = recibirSesion(bruno, p.alice.peerId, p.bob.x25519.jcaPrivate, a1)
    assertTrue(t2 == "te leo" && q2 == "identidad", "Bruno lo abre con la identidad")
    // Ese paquete traia una epoca DH nueva: Bruno ya dio un medio paso en 2.2
    // y tiene la clave de la proxima epoca de Alicia.
    assertTrue(bruno.clavesDeSobreParaAbrir().isNotEmpty(), "Bruno ya tiene clave de sobre para abrir")

    // 3. Bruno vuelve a escribir: ahora si anuncia el bit. Alicia lo ve y,
    //    con la epoca que ese paquete le abre, sella de sesion.
    val (b2, _) = sellarComoElMotor(bruno, p.bob, p.alice, "segundo")
    recibirSesion(p.a, p.bob.peerId, p.alice.x25519.jcaPrivate, b2)
    assertTrue(p.a.pq.suAbreSobres, "Alicia ve el bit de Bruno")
    var deSesion = 0
    repeat(5) { i ->
        val (ida, s) = sellarComoElMotor(p.a, p.alice, p.bob, "sesion $i")
        assertTrue(s, "Alicia sella de sesion desde ahora")
        val (t, q) = recibirSesion(bruno, p.alice.peerId, p.bob.x25519.jcaPrivate, ida)
        assertTrue(t == "sesion $i" && q == p.alice.peerId, "y Bruno lo abre con la clave de sesion, no con la identidad")
        val (vuelta, sv) = sellarComoElMotor(bruno, p.bob, p.alice, "vuelta $i")
        val (tv, qv) = recibirSesion(p.a, p.bob.peerId, p.alice.x25519.jcaPrivate, vuelta)
        assertTrue(tv == "vuelta $i", "vuelta $i")
        if (sv && qv == p.bob.peerId) deSesion++
    }
    assertTrue(deSesion == 5, "las cinco vueltas de Bruno fueron de sesion y abrieron asi: $deSesion")
}

/** Una conversacion entera, sobres de sesion en los dos sentidos, con el ratchet de verdad debajo. */
fun test_conversacion_entera_con_sobres_de_sesion() {
    val p = parejaPqxdh()
    var porSesion = 0
    var total = 0
    repeat(15) { i ->
        val ida = enviarSesion(p.a, p.alice, "ida $i")
        val (t1, q1) = recibirSesion(p.b, p.alice.peerId, p.bob.x25519.jcaPrivate, ida)
        assertTrue(t1 == "ida $i", "ida $i")
        total++; if (q1 == p.alice.peerId) porSesion++
        // Un ACK y un texto de vuelta, en la misma epoca de B.
        val ack = Envelope.sealConClaveDeSesion(p.b.claveDeSobreParaSellar()!!, p.bob.peerId, encryptPacket(p.b, Packet.newAck(ByteArray(16)), AAD))
        val (_, q2) = recibirSesion(p.a, p.bob.peerId, p.alice.x25519.jcaPrivate, ack)
        total++; if (q2 == p.bob.peerId) porSesion++
        val vuelta = enviarSesion(p.b, p.bob, "vuelta $i")
        val (t3, q3) = recibirSesion(p.a, p.bob.peerId, p.alice.x25519.jcaPrivate, vuelta)
        assertTrue(t3 == "vuelta $i", "vuelta $i")
        total++; if (q3 == p.bob.peerId) porSesion++
    }
    assertTrue(porSesion == total, "todos los sobres abrieron con clave de sesion: $porSesion de $total")
}
