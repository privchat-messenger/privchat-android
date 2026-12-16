package es.secureaudit.p2pmsg

import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.protocol.Canal
import es.secureaudit.p2pmsg.protocol.Envelope
import es.secureaudit.p2pmsg.protocol.EnvelopeError
import es.secureaudit.p2pmsg.protocol.Grupo
import es.secureaudit.p2pmsg.protocol.Invitation
import es.secureaudit.p2pmsg.protocol.PacketError
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Fuzzing de los parsers que tocan datos de terceros **sin autenticar**.
 *
 * Es la superficie mas expuesta que tiene la app: cualquiera que conozca tu
 * `.onion` —y esa direccion la aprende quien fotografie tu QR— puede abrir un
 * flujo y mandar los bytes que quiera. Antes de que nada se descifre, esos
 * bytes pasan por `Envelope.open`. Y lo que se escanea con la camara pasa por
 * `Invitation.leer` sin que nadie haya firmado nada todavia; y lo que llega
 * por el onion como respuesta a una peticion de invitacion (2.0), por
 * `Invitation.decodeRespuesta`.
 *
 * Lo que se comprueba no es que rechacen la basura —eso es lo facil— sino
 * **como** la rechazan: con una excepcion prevista y no con un
 * `OutOfMemoryError`, un `NegativeArraySizeException` o un cuelgue. Un parser
 * que lanza lo que no toca desde el hilo de red es una caida remota, y una
 * caida remota en una app de mensajeria es una denegacion de servicio contra la
 * persona a la que quieren silenciar.
 *
 * Semilla fija: un fallo que aparece hoy tiene que poder reproducirse manana.
 */
class ParserFuzzTest {

    private val rnd = Random(0x5ECA11)

    /** Lo que un parser tiene derecho a lanzar ante basura. */
    private fun esperada(e: Throwable): Boolean = when (e) {
        is EnvelopeError,
        is Invitation.InvalidInvitation,
        is PacketError,
        is Grupo.ListaInvalida,
        is Canal.CanalInvalido,
        is IllegalArgumentException,
        is IllegalStateException,
        -> true
        else -> false
    }

    private fun corre(nombre: String, casos: Int, cuerpo: (ByteArray) -> Unit) {
        val inesperadas = mutableListOf<String>()
        repeat(casos) {
            val bytes = ByteArray(rnd.nextInt(4096)).also { b -> rnd.nextBytes(b) }
            try {
                cuerpo(bytes)
            } catch (e: Throwable) {
                if (!esperada(e)) {
                    inesperadas.add("${e.javaClass.simpleName}: ${e.message?.take(60)}")
                }
            }
        }
        assertTrue(
            "$nombre lanzo excepciones no previstas: ${inesperadas.distinct().take(5)}",
            inesperadas.isEmpty(),
        )
    }

    /**
     * El remolque del ratchet post-cuantico (2.1.0) se lee del hueco tras la
     * carga, donde un 2.0.x deja relleno aleatorio: no puede lanzar nunca, y
     * ante basura tiene que decir «no habia nada» (null), no romper.
     */
    @Test
    fun remolque_decode_aguanta_basura() {
        corre("RatchetPq.decode", 20_000) { bytes ->
            if (es.secureaudit.p2pmsg.crypto.RatchetPq.decode(bytes) != null) {
                throw AssertionError("basura aceptada como remolque")
            }
        }
        corre("RatchetPq.decode con magia", 20_000) { bytes ->
            if (bytes.size >= 4) {
                bytes[0] = 'P'.code.toByte(); bytes[1] = 'Q'.code.toByte(); bytes[2] = 'R'.code.toByte(); bytes[3] = 1
            }
            if (es.secureaudit.p2pmsg.crypto.RatchetPq.decode(bytes) != null) {
                throw AssertionError("basura con magia aceptada como remolque")
            }
        }
    }

    /** 2.2: abrir probando claves de sesion y privadas KEM tampoco puede lanzar otra cosa. */
    @Test
    fun envelope_abrir_aguanta_basura() {
        val yo = es.secureaudit.p2pmsg.crypto.IdentityKeyPair.generate()
        val kem = es.secureaudit.p2pmsg.crypto.MlKem.generateKeyPair()
        val candidatos = listOf("a" to listOf(ByteArray(32) { 1 }, ByteArray(32) { 2 }))
        corre("Envelope.abrir", 3_000) { bytes ->
            Envelope.abrir(bytes, candidatos, yo.x25519.jcaPrivate, listOf(kem.privateKey))
        }
        corre("Envelope.abrir con version 4", 2_000) { bytes ->
            if (bytes.isNotEmpty()) bytes[0] = 4
            Envelope.abrir(bytes, candidatos, yo.x25519.jcaPrivate, listOf(kem.privateKey))
        }
    }

    @Test
    fun envelope_open_aguanta_basura() {
        val yo = IdentityKeyPair.generate()
        corre("Envelope.open", 20_000) { Envelope.open(yo.x25519.jcaPrivate, it) }
    }

    /**
     * Auditoria 2026-09 (B-1): el fuzz aleatorio nunca genera un punto de
     * orden pequeno, y con uno el acuerdo X25519 lanzaba InvalidKeyException,
     * que no es lo que `abrir` promete. Los puntos conocidos, a mano.
     */
    @Test
    fun envelope_abrir_con_campo_de_orden_pequeno() {
        val yo = IdentityKeyPair.generate()
        val kem = es.secureaudit.p2pmsg.crypto.MlKem.generateKeyPair()
        val puntos = listOf(
            ByteArray(32),
            ByteArray(32).also { it[0] = 1 },
            ByteArray(32).also { it[0] = 0xe0.toByte(); it[1] = 0xeb.toByte(); it[2] = 0x7a; it[3] = 0x7c },
            ByteArray(32) { 0xff.toByte() }.also { it[0] = 0xec.toByte() },
        )
        for ((i, campo) in puntos.withIndex()) {
            for (version in listOf(Envelope.VERSION, Envelope.VERSION_HIBRIDO)) {
                val extra = if (version == Envelope.VERSION_HIBRIDO) es.secureaudit.p2pmsg.crypto.MlKem.CIPHERTEXT_BYTES else 0
                val sobre = java.nio.ByteBuffer.allocate(1 + 32 + extra + 2 + 33 + 1121).apply {
                    put(version); put(campo); put(ByteArray(extra)); putShort(33); put(ByteArray(33)); put(ByteArray(1121))
                }.array()
                val e = try { Envelope.abrir(sobre, emptyList(), yo.x25519.jcaPrivate, listOf(kem.privateKey)); null } catch (t: Throwable) { t }
                assertTrue("punto $i version $version -> ${e?.javaClass?.simpleName}", e is EnvelopeError)
            }
        }
    }

    /**
     * Auditoria 2026-09 (A-3): el parser de framing, despues del AEAD, con el
     * bucket entero de bytes aleatorios y la version valida. Solo puede salir
     * PacketError: ni NegativeArraySize, ni OutOfMemory, ni NoSuchElement.
     */
    @Test
    fun packet_fromPlaintext_aguanta_basura() {
        val rnd = Random(7)
        val inesperadas = mutableListOf<String>()
        repeat(20_000) {
            val bytes = ByteArray(es.secureaudit.p2pmsg.protocol.Buckets.SIZES.getValue("TEXT") - 33).also { rnd.nextBytes(it) }
            bytes[0] = es.secureaudit.p2pmsg.protocol.PROTOCOL_VERSION
            try {
                es.secureaudit.p2pmsg.protocol.Packet.fromPlaintext(bytes, "TEXT")
            } catch (e: PacketError) {
            } catch (t: Throwable) {
                inesperadas.add("${t.javaClass.simpleName}: ${t.message}")
            }
        }
        assertTrue("Packet.fromPlaintext solo lanza PacketError: $inesperadas", inesperadas.isEmpty())
    }

    /**
     * Basura con la version correcta: llega mas adentro del parser, hasta la
     * longitud de la cabecera sellada, que es un campo controlado por el
     * atacante.
     */
    @Test
    fun envelope_open_aguanta_basura_con_version_valida() {
        val yo = IdentityKeyPair.generate()
        corre("Envelope.open (version valida)", 20_000) {
            if (it.isNotEmpty()) it[0] = Envelope.VERSION
            Envelope.open(yo.x25519.jcaPrivate, it)
        }
    }

    @Test
    fun invitation_decode_aguanta_basura() {
        corre("Invitation.decode", 20_000) { Invitation.decode(String(it, Charsets.ISO_8859_1)) }
    }

    @Test
    fun invitation_decode_aguanta_basura_con_magia_valida() {
        corre("Invitation.decode (magia valida)", 20_000) {
            Invitation.decode("PCI" + String(it, Charsets.ISO_8859_1))
        }
    }

    /** La forma compacta del QR (2.0) y la peticion/respuesta por el onion. */
    @Test
    fun invitacion_compacta_y_peticion_aguantan_basura() {
        corre("Invitation.leer (PCK)", 20_000) {
            Invitation.leer("PCK" + String(it, Charsets.ISO_8859_1))
        }
        corre("Invitation.decodePeticion/decodeRespuesta", 20_000) {
            Invitation.decodePeticion(it)
            Invitation.decodeRespuesta(it)
            Invitation.decodeRespuesta(("PCIR".toByteArray() + it).copyOf(Invitation.RESPUESTA_BYTES))
        }
    }

    /**
     * Mutacion de un sobre **valido**: un bit cambiado en un mensaje real llega
     * mucho mas adentro que la basura pura, porque las longitudes siguen siendo
     * plausibles.
     */
    @Test
    fun envelope_open_aguanta_sobres_validos_mutados() {
        val alicia = IdentityKeyPair.generate()
        val bruno = IdentityKeyPair.generate()
        val sobre = Envelope.seal(
            bruno.x25519.publicKey, alicia.peerId, null, CryptoPrimitives.randomBytes(1121),
        )
        val inesperadas = mutableListOf<String>()
        repeat(20_000) {
            val mutado = sobre.copyOf()
            repeat(1 + rnd.nextInt(3)) {
                mutado[rnd.nextInt(mutado.size)] = rnd.nextInt(256).toByte()
            }
            try {
                Envelope.open(bruno.x25519.jcaPrivate, mutado)
            } catch (e: Throwable) {
                if (!esperada(e)) inesperadas.add("${e.javaClass.simpleName}: ${e.message?.take(60)}")
            }
        }
        assertTrue("sobres mutados: ${inesperadas.distinct().take(5)}", inesperadas.isEmpty())
    }

    /**
     * Los parsers de grupo procesan bytes que vienen de otro miembro. Que
     * lleguen autenticados por su sesion no los exime: un miembro malicioso
     * es parte del modelo de amenazas de un grupo.
     */
    @Test
    fun grupo_decode_aguanta_basura() {
        corre("Grupo.decode", 20_000) {
            val frame = Grupo.decode(it)
            // Y los decodificadores de cuerpo, con el cuerpo que salga.
            Grupo.decodeMensaje(frame.cuerpo)
        }
    }

    @Test
    fun grupo_decode_lista_aguanta_basura() {
        corre("Grupo.decodeLista", 20_000) { Grupo.decodeLista(it) }
    }

    @Test
    fun grupo_decode_presentacion_aguanta_basura() {
        corre("Grupo.decodePresentacion", 20_000) { Grupo.decodePresentacion(it) }
    }

    /** Los codecs del regimen grande (2.15, docs/diseno-grupos-200.md §3): bytes de un miembro, que puede ser malicioso. */
    @Test
    fun grupo_codecs_v3_aguantan_basura() {
        corre("Grupo.decodeLista3", 20_000) { Grupo.decodeLista3(it) }
        corre("Grupo.decodeRoles3", 20_000) { Grupo.decodeRoles3(it) }
        corre("Grupo.decodePermisos3", 20_000) { Grupo.decodePermisos3(it) }
        corre("Grupo.decodeMensaje2", 20_000) { Grupo.decodeMensaje2(it) }
        corre("PerfilPayload.decode", 20_000) { es.secureaudit.p2pmsg.protocol.PerfilPayload.decode(it) }
    }

    /** Una LISTA3 valida y firmada, mutada: ninguna mutacion verifica ni casca. */
    @Test
    fun grupo_lista3_valida_mutada_no_casca_y_no_verifica() {
        val admin = IdentityKeyPair.generate()
        val groupId = "cd".repeat(16)
        val miembros = (1..200).map {
            Grupo.Miembro(CryptoPrimitives.randomBytes(16).joinToString("") { b -> "%02x".format(b) }, "")
        }
        val bytes = Grupo.encodeLista3(Grupo.firmarLista3(admin, groupId, 3, "Doscientos", miembros))
        assertTrue("cabe en 16 KB: ${bytes.size}", bytes.size < 16_384 - 64)
        val inesperadas = mutableListOf<String>()
        var verificoAlgunaMutada = false
        repeat(20_000) {
            val mutado = bytes.copyOf()
            repeat(1 + rnd.nextInt(3)) {
                mutado[rnd.nextInt(mutado.size)] = rnd.nextInt(256).toByte()
            }
            if (mutado.contentEquals(bytes)) return@repeat
            try {
                val lista = Grupo.decodeLista3(mutado)
                if (Grupo.verificarLista3(lista, admin.publicBundle(), groupId)) verificoAlgunaMutada = true
            } catch (e: Throwable) {
                if (!esperada(e)) inesperadas.add("${e.javaClass.simpleName}: ${e.message?.take(60)}")
            }
        }
        assertTrue("listas v3 mutadas: ${inesperadas.distinct().take(5)}", inesperadas.isEmpty())
        assertTrue("ninguna lista v3 mutada debe verificar la firma", !verificoAlgunaMutada)
    }

    /** Mutacion de una lista valida y firmada: llega mas adentro que la basura. */
    @Test
    fun grupo_lista_valida_mutada_no_casca_y_no_verifica() {
        val admin = IdentityKeyPair.generate()
        val groupId = "ab".repeat(16)
        val miembros = (1..5).map {
            Grupo.Miembro(
                CryptoPrimitives.randomBytes(16).joinToString("") { b -> "%02x".format(b) },
                "x".repeat(56) + ".onion",
            )
        }
        val bytes = Grupo.encodeLista(Grupo.firmarLista(admin, groupId, 2, "Grupo", miembros))
        val inesperadas = mutableListOf<String>()
        var verificoAlgunaMutada = false
        repeat(20_000) {
            val mutado = bytes.copyOf()
            repeat(1 + rnd.nextInt(3)) {
                mutado[rnd.nextInt(mutado.size)] = rnd.nextInt(256).toByte()
            }
            if (mutado.contentEquals(bytes)) return@repeat
            try {
                val lista = Grupo.decodeLista(mutado)
                if (Grupo.verificarLista(lista, admin.publicBundle(), groupId)) verificoAlgunaMutada = true
            } catch (e: Throwable) {
                if (!esperada(e)) inesperadas.add("${e.javaClass.simpleName}: ${e.message?.take(60)}")
            }
        }
        assertTrue("listas mutadas: ${inesperadas.distinct().take(5)}", inesperadas.isEmpty())
        assertTrue("ninguna lista mutada debe verificar la firma", !verificoAlgunaMutada)
    }

    /**
     * Los parsers de canal procesan bytes de desconocidos POR DEFINICION: el
     * servicio del canal acepta flujos anonimos, y el lector abre lo que un
     * publicador cualquiera le sirva.
     */
    @Test
    fun canal_decode_invitacion_aguanta_basura() {
        corre("Canal.decodeInvitacion", 20_000) {
            Canal.decodeInvitacion(String(it, Charsets.ISO_8859_1))
        }
    }

    @Test
    fun canal_decode_respuesta_y_posts_aguantan_basura() {
        val clave = CryptoPrimitives.randomBytes(32)
        val hash = CryptoPrimitives.randomBytes(32)
        corre("Canal.decodeRespuesta/abrirPost/abrirSello", 20_000) {
            // decodePeticion devuelve null ante basura, nunca lanza: se
            // comprueba de paso en cada caso.
            Canal.decodePeticion(it)
            val r = Canal.decodeRespuesta(it)
            for (registro in r.registros) Canal.abrirPost(clave, hash, registro)
            r.sello?.let { sello -> Canal.abrirSello(clave, hash, sello) }
            // Y la cabecera con las claves del canal (2.0): null o CanalInvalido.
            Canal.cabeceraDe(it)
            Canal.decodeCabecera(it)
        }
    }

    /** El cuerpo v2 (multimedia con pie, lote 2): texto -> null, basura que
     * dice ser v2 -> CanalInvalido, jamas otra cosa. */
    @Test
    fun canal_decode_cuerpo_media_aguanta_basura() {
        corre("Canal.decodeCuerpoMedia", 20_000) {
            Canal.decodeCuerpoMedia(it)
            // Y forzado a v2: la misma basura con la magia delante.
            Canal.decodeCuerpoMedia(byteArrayOf(Canal.MAGIA_CUERPO) + it)
        }
    }

    /** Y lo mismo con una invitacion real a la que se le cambian bytes. */
    @Test
    fun invitation_decode_aguanta_invitaciones_validas_mutadas() {
        val peer = IdentityKeyPair.generate()
        val bundle = PrekeyBundle.generate(peer).bundle
        val inv = Invitation.encodeBytes(
            "0123456789abcdef0123456789abcdef", "x".repeat(56) + ".onion", "", bundle,
        )
        val inesperadas = mutableListOf<String>()
        repeat(20_000) {
            val mutado = inv.copyOf()
            repeat(1 + rnd.nextInt(3)) {
                mutado[rnd.nextInt(mutado.size)] = rnd.nextInt(256).toByte()
            }
            try {
                Invitation.decode(String(mutado, Charsets.ISO_8859_1))
            } catch (e: Throwable) {
                if (!esperada(e)) inesperadas.add("${e.javaClass.simpleName}: ${e.message?.take(60)}")
            }
        }
        assertTrue("invitaciones mutadas: ${inesperadas.distinct().take(5)}", inesperadas.isEmpty())
    }

    /**
     * El lector de Ogg de la voz a pulsar (docs/diseno-videollamadas.md §10,
     * fase 1, criterio 2). Es lo unico que la app parsea del contenedor —la
     * decodificacion es de MediaPlayer— y recibe bytes del otro extremo:
     * basura pura y clips validos mutados byte a byte. No lanza nunca.
     */
    @Test
    fun elLectorDeOggNoLanzaConNada() {
        val muxer = es.secureaudit.privchat.MuxerOgg(1, 16_000)
        repeat(120) { muxer.paquete(ByteArray(30) { i -> if (i == 0) 0x48 else (i * 7).toByte() }) }
        val valido = muxer.cerrar()
        assertTrue(es.secureaudit.privchat.LectorOgg.duracionMs(valido) > 2000)
        repeat(20_000) {
            val bytes = ByteArray(rnd.nextInt(600)).also { rnd.nextBytes(it) }
            es.secureaudit.privchat.LectorOgg.duracionMs(bytes)
            es.secureaudit.privchat.LectorOgg.esOggOpus(bytes)
        }
        repeat(20_000) {
            val mutado = valido.copyOf(if (rnd.nextInt(4) == 0) rnd.nextInt(valido.size + 1) else valido.size)
            if (mutado.isNotEmpty()) {
                repeat(1 + rnd.nextInt(4)) { mutado[rnd.nextInt(mutado.size)] = rnd.nextInt(256).toByte() }
            }
            es.secureaudit.privchat.LectorOgg.duracionMs(mutado)
            es.secureaudit.privchat.LectorOgg.esOggOpus(mutado)
        }
    }
}
