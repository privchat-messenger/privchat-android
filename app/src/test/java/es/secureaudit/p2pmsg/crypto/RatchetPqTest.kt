package es.secureaudit.p2pmsg.crypto

import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.protocol.Buckets
import es.secureaudit.p2pmsg.protocol.Packet
import es.secureaudit.p2pmsg.protocol.decryptPacket
import es.secureaudit.p2pmsg.protocol.encryptPacket
import es.secureaudit.p2pmsg.crypto.ClavePrivadaX25519
import kotlin.random.Random

/**
 * El ratchet post-cuantico (docs/diseno-ratchet-postcuantico.md §9): los dos
 * carriles cierran con trafico real, sobreviven a perdidas y desorden, la
 * prueba de plegado abre con el segundo candidato cuando toca, un secreto
 * que no cuadra para el carril y no la conversacion, y —lo que importa— un
 * atacante que copia el estado **y** resuelve todos los X25519 lee la
 * conversacion de la 2.0 para siempre y la de la 2.1 solo hasta el primer
 * plegado.
 */

private val AAD = "conversacion".toByteArray()

private fun secretos() = SessionSecrets(
    rootKey = CryptoPrimitives.randomBytes(32),
    headerKeyIniciador = CryptoPrimitives.randomBytes(32),
    headerKeyReceptor = CryptoPrimitives.randomBytes(32),
)

private fun parejaPq(): Pair<RatchetState, RatchetState> {
    val s = secretos()
    val bobDh = CryptoPrimitives.generateX25519()
    return RatchetState.initSender(s, bobDh.publicKey) to
        RatchetState.initReceiver(s, bobDh.publicKey, bobDh.jcaPrivate)
}

private fun texto(chars: Int) = ByteArray(chars) { 'x'.code.toByte() }

/** Un texto por el camino de la 2.1: con remolque. */
private fun envia(de: RatchetState, chars: Int = 100): ByteArray =
    encryptPacket(de, Packet.newMessage(texto(chars)), AAD)

private fun ack(de: RatchetState): ByteArray =
    encryptPacket(de, Packet.newAck(ByteArray(16)), AAD)

private fun recibe(en: RatchetState, wire: ByteArray): Packet = decryptPacket(en, wire, AAD)

/** Un intercambio completo: A escribe, B confirma, B escribe, A confirma. */
private fun intercambio(a: RatchetState, b: RatchetState) {
    recibe(b, envia(a))
    recibe(a, ack(b))
    recibe(a, envia(b))
    recibe(b, ack(a))
}

fun test_pq_los_dos_carriles_cierran_en_una_ida_y_vuelta_de_textos_cortos() {
    val (a, b) = parejaPq()
    var intercambios = 0
    while (!(a.pq.curada() && b.pq.curada()) && intercambios < 20) {
        intercambio(a, b)
        intercambios += 1
    }
    assertTrue(a.pq.curada() && b.pq.curada(), "los dos carriles deben cerrar en los dos lados")
    // El diseño (§5.3): el primer plegado llega hacia el quinto mensaje, y
    // con los dos carriles plegados **y reflejados en los dos lados** se
    // esta al cabo de cuatro intercambios (ocho textos con sus ACK). Cada
    // plegado necesita un paso DH, y cada paso DH una cadena nueva del otro:
    // de ahi el intercambio extra. Si esto sube, algo se ha vuelto lento.
    assertTrue(intercambios <= 4, "tardo $intercambios intercambios en cerrar los carriles")
    assertTrue(a.pq.activaDesde > 0 && b.pq.activaDesde > 0, "la fecha de activacion tiene que quedar puesta")
    // Y sigue cerrando epocas: el ratchet no se para tras la primera.
    repeat(6) { intercambio(a, b) }
    assertTrue(a.pq.mi.plegadas >= 2 && b.pq.mi.plegadas >= 2, "las epocas siguen plegandose: ${a.pq.mi.plegadas}/${b.pq.mi.plegadas}")
    assertTrue(a.pq.su.reflejadas == b.pq.mi.plegadas || a.pq.su.reflejadas == b.pq.mi.plegadas - 1, "lo reflejado sigue a lo plegado")
}

fun test_pq_un_monologo_cura_igual_porque_el_ack_lleva_remolque() {
    val (a, b) = parejaPq()
    var mensajes = 0
    while (!(a.pq.curada() && b.pq.curada()) && mensajes < 30) {
        recibe(b, envia(a))
        recibe(a, ack(b))
        mensajes += 1
    }
    assertTrue(a.pq.curada() && b.pq.curada(), "sin que B escriba nada, los dos carriles tienen que cerrar")
    assertTrue(mensajes <= 8, "un monologo tardo $mensajes mensajes en cerrar (el diseño §5.3 dice cinco)")
}

fun test_pq_sobrevive_a_perder_paquetes_portadores_y_rebobina() {
    val (a, b) = parejaPq()
    val rnd = Random(7)
    var intercambios = 0
    while (!(a.pq.curada() && b.pq.curada()) && intercambios < 60) {
        // Se pierde uno de cada tres paquetes, en cualquiera de los dos
        // sentidos, mensajes y ACK por igual: el relleno no se reintenta.
        val t1 = envia(a); if (rnd.nextInt(3) != 0) recibe(b, t1)
        val k1 = ack(b); if (rnd.nextInt(3) != 0) recibe(a, k1)
        val t2 = envia(b); if (rnd.nextInt(3) != 0) recibe(a, t2)
        val k2 = ack(a); if (rnd.nextInt(3) != 0) recibe(b, k2)
        intercambios += 1
    }
    assertTrue(a.pq.curada() && b.pq.curada(), "con perdidas los carriles tienen que cerrar igual, tardando mas")
    assertTrue(intercambios <= 30, "con un tercio de perdidas tardo $intercambios intercambios")
    // Y la conversacion sigue sana en los dos sentidos.
    recibe(b, envia(a)); recibe(a, envia(b))
}

fun test_pq_sobrevive_a_trozos_desordenados() {
    val (a, b) = parejaPq()
    var vueltas = 0
    while (!(a.pq.curada() && b.pq.curada()) && vueltas < 20) {
        // Rafaga de tres textos de A en la misma cadena, que llegan al reves.
        val t1 = envia(a); val t2 = envia(a); val t3 = envia(a)
        recibe(b, t3); recibe(b, t1); recibe(b, t2)
        val k1 = ack(b); val k2 = ack(b); val k3 = ack(b)
        recibe(a, k2); recibe(a, k3); recibe(a, k1)
        vueltas += 1
    }
    assertTrue(a.pq.curada() && b.pq.curada(), "el reensamblado por rangos tiene que aguantar el desorden")
}

/**
 * Un plegado con mensajes saltados en la misma cadena: el receptor tiene que
 * probar dos candidatos **y** derivar claves saltadas dentro de la prueba,
 * y el mensaje atrasado tiene que abrir despues con su clave guardada.
 */
fun test_pq_el_plegado_convive_con_las_claves_saltadas() {
    val (a, b) = parejaPq()
    var vueltas = 0
    while (b.pq.mi.ssPendiente == null && vueltas < 20) {
        intercambio(a, b)
        vueltas += 1
    }
    assertTrue(b.pq.mi.ssPendiente != null, "B tiene que llegar a tener un secreto pendiente de plegar")
    // El plegado ocurre en un paso DH de B, y B solo da un paso DH al recibir
    // una cadena nueva de A; y A solo abre cadena nueva tras recibir una
    // nueva de B. Asi que primero B habla (cadena nueva para A), luego A
    // contesta (cadena nueva para B), y ahi B pliega en su medio paso de envio.
    recibe(a, envia(b))
    val plegadasAntes = b.pq.mi.plegadas
    recibe(b, envia(a))
    assertTrue(b.pq.mi.plegadas == plegadasAntes + 1, "B debe plegar al crear su cadena de envio")
    // B manda dos en la cadena plegada; el primero se retrasa.
    val p0 = envia(b)
    val p1 = envia(b)
    val reflejadasAntes = a.pq.su.reflejadas
    recibe(a, p1)
    assertTrue(a.pq.su.reflejadas == reflejadasAntes + 1, "A refleja el plegado con el segundo candidato, saltando el primero")
    recibe(a, p0)
    // Y todo sigue.
    intercambio(a, b)
}

fun test_pq_un_secreto_que_no_cuadra_para_el_carril_y_no_la_conversacion() {
    val (a, b) = parejaPq()
    intercambio(a, b)
    assertTrue(b.pq.mi.ct != null && !b.pq.mi.parado, "B tiene que estar esperando un encapsulado")
    // Un encapsulado entero, con una confirmacion que no es la del secreto.
    val falso = RatchetPq.encode(
        RatchetPq.Remolque(
            miCarrilParado = false,
            ecoMi = RatchetPq.Eco(1, 0),
            ecoSu = RatchetPq.Eco(1, 0),
            trozos = listOf(
                RatchetPq.Trozo(1, b.pq.mi.epoca, 0, CryptoPrimitives.randomBytes(8), CryptoPrimitives.randomBytes(RatchetPq.CT_BYTES)),
            ),
        ),
    )
    b.pq.recibir(falso)
    assertTrue(b.pq.mi.parado, "el carril de B tiene que pararse")
    assertTrue(b.pq.mi.ssPendiente == null && b.pq.mi.semilla == null, "un secreto que no cuadra no llega nunca a la raiz")
    // La conversacion no se entera, y A se entera del carril parado.
    repeat(4) { intercambio(a, b) }
    assertTrue(a.pq.su.parado, "A tiene que saber que ese carril esta parado")
    assertTrue(!a.pq.curada() && !b.pq.curada(), "sin ese carril no hay curacion completa, y se dice")
    // El otro carril sigue vivo.
    assertTrue(a.pq.mi.plegadas >= 1, "el carril de A sigue plegando: ${a.pq.mi.plegadas}")
}

fun test_pq_un_paquete_malo_no_pierde_el_secreto_pendiente() {
    val (a, b) = parejaPq()
    var vueltas = 0
    while (a.pq.mi.ssPendiente == null && vueltas < 20) {
        intercambio(a, b)
        vueltas += 1
    }
    assertTrue(a.pq.mi.ssPendiente != null, "A tiene que llegar a tener un secreto pendiente")
    val epoca = a.pq.mi.epoca
    val roto = envia(b).also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
    var lanzo = false
    try {
        recibe(a, roto)
    } catch (e: Exception) {
        lanzo = true
    }
    assertTrue(lanzo, "un paquete manipulado tiene que fallar")
    assertTrue(a.pq.mi.ssPendiente != null && a.pq.mi.epoca == epoca, "la instantanea tiene que devolver el estado PQ intacto")
    while (a.pq.mi.plegadas == 0 && vueltas < 40) {
        intercambio(a, b)
        vueltas += 1
    }
    assertTrue(a.pq.mi.plegadas >= 1, "y el secreto acaba plegandose")
}

fun test_pq_el_relleno_aleatorio_nunca_parece_un_remolque() {
    val rnd = Random(0x50515)
    // Con la magia puesta a proposito: lo que tiene que parar es la forma y el hash.
    repeat(200_000) {
        val bytes = ByteArray(26 + rnd.nextInt(1200)).also { rnd.nextBytes(it) }
        bytes[0] = 'P'.code.toByte(); bytes[1] = 'Q'.code.toByte(); bytes[2] = 'R'.code.toByte(); bytes[3] = 1
        assertTrue(RatchetPq.decode(bytes) == null, "un remolque falso con magia valida no puede parsear")
    }
    repeat(200_000) {
        val bytes = ByteArray(rnd.nextInt(1200)).also { rnd.nextBytes(it) }
        assertTrue(RatchetPq.decode(bytes) == null, "relleno aleatorio no puede parsear")
    }
    // Y un remolque de verdad si.
    val bueno = RatchetPq.encode(RatchetPq.Remolque(false, RatchetPq.Eco(1, 0), RatchetPq.Eco(1, 0), emptyList()))
    assertTrue(RatchetPq.decode(bueno + CryptoPrimitives.randomBytes(500)) != null, "un remolque real seguido de relleno parsea")
    // Un byte cambiado, y ya no.
    val tocado = bueno.copyOf().also { it[10] = (it[10].toInt() xor 1).toByte() }
    assertTrue(RatchetPq.decode(tocado) == null, "el hash tiene que detectar un byte cambiado")
}

// ---------------- Un extremo 2.0, tal cual ----------------

/** Lo que hace un cliente 2.0.x: cifra sin remolque y no mira el hueco. */
private fun envia20(de: RatchetState, chars: Int = 100): ByteArray {
    val p = Packet.newMessage(texto(chars))
    return de.encrypt(p.toPlaintext(), AAD, Buckets.ORDER.indexOf(p.bucket))
}

private fun recibe20(en: RatchetState, wire: ByteArray): Packet {
    val d = en.decrypt(wire, AAD)
    return Packet.fromPlaintext(d.plaintext, Buckets.ORDER[d.bucketId])
}

fun test_pq_un_extremo_20_sigue_hablando_y_nunca_se_pliega_nada() {
    val (a, b) = parejaPq()
    repeat(30) {
        assertTrue(String(recibe20(b, envia(a)).payload).all { it == 'x' }, "el 2.0 lee lo del 2.1 ignorando el remolque")
        assertTrue(String(recibe(a, envia20(b)).payload).all { it == 'x' }, "el 2.1 lee lo del 2.0")
    }
    assertTrue(a.pq.mi.epoca == 1 && a.pq.mi.plegadas == 0, "sin encapsulados de vuelta, mi carril no avanza")
    assertTrue(a.pq.su.reflejadas == 0 && (a.pq.su.pk?.prefijo() ?: 0) == 0, "el relleno aleatorio del 2.0 nunca parece un trozo")
    assertTrue(!a.pq.curada(), "y la ficha lo dira: pendiente")
    assertTrue(b.pq.mi.semilla == null, "el 2.0 no ha tocado nada suyo")
}

// ---------------- El atacante con ordenador cuantico ----------------

/**
 * La sombra: copia el estado de B en el momento del compromiso y, a partir
 * de ahi, **resuelve cada X25519** —se le dan las privadas de B conforme B
 * las genera, que es exactamente lo que Shor le daria a partir de las
 * publicas del cable— y rehace el ratchet a mano con la KDF de siempre.
 *
 * Es un atacante algo mas debil que el peor posible: no usa los secretos
 * ML-KEM que hubiera en el estado copiado. Lo que fija esta prueba es la
 * diferencia que importa: **con el cable de la 2.0 lo lee todo para
 * siempre; con el de la 2.1 deja de leer y no vuelve.**
 */
private class Sombra(b: RatchetState) {
    private var root = b.rootKey.copyOf()
    private var chainRecv = b.chainKeyRecv?.copyOf()
    private var hkRecv = b.hkRecv?.copyOf()
    private var nhkRecv = b.nhkRecv?.copyOf()
    private var nRecv = b.nRecv
    private var bPriv: ClavePrivadaX25519 = b.dhSelfPrivate

    private fun abrir(key: ByteArray?, enc: ByteArray): RatchetHeader? {
        if (key == null) return null
        return try {
            RatchetHeader.fromBytes(CryptoPrimitives.aeadDecrypt(key, AAD, enc))
        } catch (e: Exception) {
            null
        }
    }

    /** Intenta leer un mensaje A→B; [bDespues] es B tras procesarlo (de ahi sale la privada nueva). */
    fun lee(wire: ByteArray, bDespues: RatchetState): Boolean {
        val enc = wire.copyOfRange(0, ENCRYPTED_HEADER_SIZE)
        val body = wire.copyOfRange(ENCRYPTED_HEADER_SIZE, wire.size)
        var header = abrir(hkRecv, enc)
        var chain = chainRecv
        if (header == null) {
            header = abrir(nhkRecv, enc) ?: return false
            val dhR = CryptoPrimitives.x25519Agree(bPriv, header.dhPub)
            val o1 = CryptoPrimitives.hkdf(dhR, salt = root, info = "dr-root-step-he".toByteArray(), length = 96)
            root = o1.copyOfRange(0, 32); chain = o1.copyOfRange(32, 64)
            hkRecv = nhkRecv; nhkRecv = o1.copyOfRange(64, 96)
            bPriv = bDespues.dhSelfPrivate
            val dhS = CryptoPrimitives.x25519Agree(bPriv, header.dhPub)
            val o2 = CryptoPrimitives.hkdf(dhS, salt = root, info = "dr-root-step-he".toByteArray(), length = 96)
            root = o2.copyOfRange(0, 32)
            nRecv = 0
        }
        var ck = chain ?: return false
        var mk: ByteArray? = null
        while (nRecv <= header.n) {
            val o = CryptoPrimitives.hkdf(ck, salt = ByteArray(32), info = "dr-chain-step".toByteArray(), length = 64)
            ck = o.copyOfRange(0, 32); mk = o.copyOfRange(32, 64)
            nRecv += 1
        }
        chainRecv = ck
        return try {
            CryptoPrimitives.aeadDecrypt(mk!!, AAD + enc, body)
            true
        } catch (e: Exception) {
            false
        }
    }
}

/** Devuelve, por cada mensaje A→B tras el compromiso, si la sombra lo leyo. */
private fun conversacionBajoSombra(con21: Boolean): List<Boolean> {
    val (a, b) = parejaPq()
    val env: (RatchetState) -> ByteArray = if (con21) { s -> envia(s) } else { s -> envia20(s) }
    val rec: (RatchetState, ByteArray) -> Unit = if (con21) { s, w -> recibe(s, w) } else { s, w -> recibe20(s, w) }
    repeat(3) { rec(b, env(a)); rec(a, env(b)) }
    val sombra = Sombra(b)   // el compromiso: una copia del estado de B, aqui y ahora
    val leidos = mutableListOf<Boolean>()
    repeat(24) {
        val w = env(a)
        rec(b, w)
        leidos.add(sombra.lee(w, b))
        rec(a, env(b))
    }
    return leidos
}

fun test_pq_el_atacante_cuantico_lee_la_20_para_siempre_y_la_21_solo_hasta_el_primer_plegado() {
    val clasico = conversacionBajoSombra(con21 = false)
    assertTrue(clasico.all { it }, "con el cable de la 2.0, quien copia el estado y resuelve X25519 lo lee todo: $clasico")

    val pq = conversacionBajoSombra(con21 = true)
    val primerFallo = pq.indexOf(false)
    assertTrue(primerFallo >= 0, "con la 2.1 la sombra tiene que perder el hilo en algun momento")
    assertTrue(pq.drop(primerFallo).none { it }, "y una vez perdido no lo recupera nunca: $pq")
    assertTrue(primerFallo < 8, "la curacion llega en menos de ocho mensajes tras el compromiso, llego en $primerFallo")
}
