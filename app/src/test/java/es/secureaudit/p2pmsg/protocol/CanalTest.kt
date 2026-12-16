package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.MlDsa

// Un canal de prueba completo: las dos claves de firma, clave de lectura y direccion.
private class CanalDePrueba {
    val firma = CryptoPrimitives.generateEd25519()
    val pq = MlDsa.generar()
    val identidad = Canal.IdentidadCanal(firma.publicKeyRaw, pq.publica)
    val canalHash: ByteArray get() = identidad.canalHash
    val claveLectura = CryptoPrimitives.randomBytes(32)
    val onion = "x".repeat(56) + ".onion"
    fun invitacion(nombre: String = "Mi canal", desdeSeq: Int = 0) = Canal.Invitacion(
        onion = onion, claveLectura = claveLectura,
        canalHash = canalHash, nombreSugerido = nombre, desdeSeq = desdeSeq,
    )
    fun post(seq: Int, fecha: Long, hashAnterior: ByteArray, cuerpo: ByteArray) =
        Canal.firmarPost(firma.jcaPrivate, pq.semilla, identidad, seq, fecha, hashAnterior, cuerpo)
    fun cabecera(nombre: String = "Canal", descripcion: String = "") =
        Canal.encodeCuerpoCabecera(nombre, descripcion, identidad)
    /** Un registro listo para servir, con su sello. */
    fun servible(p: Canal.Post) = Canal.RegistroServible(
        Canal.cifrarPost(claveLectura, canalHash, p),
        Canal.cifrarSello(claveLectura, canalHash, p.seq, p.firmaPq),
    )
}

fun test_canal_invitacion_va_y_vuelve_en_las_dos_formas() {
    val canal = CanalDePrueba()
    val inv = canal.invitacion("Noticias", desdeSeq = 7)
    // Base64 (texto pegable) y bytes crudos (QR): las dos formas decodifican.
    val texto = Canal.encodeInvitacion(inv)
    val bytes = Canal.encodeInvitacionBytes(inv)
    assertTrue(bytes.size < 200, "la invitacion de canal sigue cabiendo en un QR: ${bytes.size} bytes")
    for (forma in listOf(texto, String(bytes, Charsets.ISO_8859_1))) {
        val d = Canal.decodeInvitacion(forma)
        assertTrue(d.onion == inv.onion, "onion")
        assertArrayEquals(inv.claveLectura, d.claveLectura, "clave de lectura")
        assertArrayEquals(inv.canalHash, d.canalHash, "el hash de las claves del canal")
        assertTrue(d.nombreSugerido == "Noticias", "nombre")
        assertTrue(d.desdeSeq == 7, "desde_seq")
        assertTrue(d.canalId == canal.identidad.canalId, "canal_id derivado")
    }
}

fun test_canal_invitacion_rota_se_rechaza() {
    val canal = CanalDePrueba()
    val bytes = Canal.encodeInvitacionBytes(canal.invitacion())
    var rechazadas = 0
    // Truncada, magia rota, sobrante y de la 1.x: las cuatro con el error propio.
    for (mala in listOf(
        bytes.copyOfRange(0, bytes.size - 5),
        bytes.copyOf().also { it[0] = 'X'.code.toByte() },
        bytes + ByteArray(3),
        bytes.copyOf().also { it[3] = 1 },
    )) {
        try {
            Canal.decodeInvitacion(String(mala, Charsets.ISO_8859_1))
        } catch (e: Canal.CanalInvalido) {
            rechazadas++
        }
    }
    assertTrue(rechazadas == 4, "las cuatro invitaciones rotas deben rechazarse ($rechazadas)")
}

/** La identidad del canal son sus dos claves; el hash cubre las dos. */
fun test_canal_identidad_y_hash_cubren_las_dos_claves() {
    val a = CanalDePrueba()
    val otraEd = CryptoPrimitives.generateEd25519().publicKeyRaw
    val otraPq = MlDsa.generar().publica
    assertTrue(!Canal.IdentidadCanal(otraEd, a.pq.publica).canalHash.contentEquals(a.canalHash), "otra Ed25519, otro canal")
    assertTrue(!Canal.IdentidadCanal(a.firma.publicKeyRaw, otraPq).canalHash.contentEquals(a.canalHash), "otra ML-DSA, otro canal")
    assertTrue(Canal.canalId(a.canalHash).length == 32, "canal_id de 32 hex")
}

fun test_canal_post_firmado_cifrado_va_y_vuelve() {
    val canal = CanalDePrueba()
    val post = canal.post(7, 1_756_800_123, CryptoPrimitives.randomBytes(32), "hola lectores — con acentos y 📡".toByteArray())
    assertTrue(post.fechaSegundos % 60 == 0L, "la fecha se redondea al minuto")
    assertTrue(post.firma.size == 64 && post.firmaPq.size == MlDsa.SIGNATURE_BYTES, "las dos firmas")
    val cifrado = Canal.cifrarPost(canal.claveLectura, canal.canalHash, post)
    val abierto = Canal.abrirPost(canal.claveLectura, canal.canalHash, cifrado)
    assertTrue(abierto.seq == 7, "seq")
    assertTrue(String(abierto.cuerpo) == "hola lectores — con acentos y 📡", "cuerpo")
    assertArrayEquals(post.hash, abierto.hash, "el hash del registro coincide en los dos lados")
    assertTrue(Canal.verificarPost(canal.identidad, abierto), "la Ed25519 verifica")
    assertTrue(Canal.verificarSello(canal.identidad, abierto, post.firmaPq), "y la ML-DSA tambien")
}

fun test_canal_clave_equivocada_no_abre() {
    val canal = CanalDePrueba()
    val post = canal.post(1, 0, Canal.HASH_GENESIS, "x".toByteArray())
    val cifrado = Canal.cifrarPost(canal.claveLectura, canal.canalHash, post)
    var threw = false
    try {
        Canal.abrirPost(CryptoPrimitives.randomBytes(32), canal.canalHash, cifrado)
    } catch (e: Canal.CanalInvalido) {
        threw = true
    }
    assertTrue(threw, "sin la clave de lectura no se abre nada")
}

fun test_canal_firma_de_otro_canal_no_verifica() {
    val canal = CanalDePrueba()
    val impostor = CanalDePrueba()
    // Firmado por el impostor pero presentado como del canal legitimo.
    val post = Canal.firmarPost(impostor.firma.jcaPrivate, impostor.pq.semilla, canal.identidad, 1, 0, Canal.HASH_GENESIS, "falso".toByteArray())
    val abierto = Canal.abrirPost(canal.claveLectura, canal.canalHash, Canal.cifrarPost(canal.claveLectura, canal.canalHash, post))
    assertTrue(!Canal.verificarPost(canal.identidad, abierto), "una Ed25519 que no es del canal no verifica")
    assertTrue(!Canal.verificarSello(canal.identidad, abierto, post.firmaPq), "ni su ML-DSA")
    // Y el caso hibrido: Ed25519 legitima pero ML-DSA de otro. Nada se acepta con una sola.
    val mixto = canal.post(1, 0, Canal.HASH_GENESIS, "mixto".toByteArray())
    val pqAjena = Canal.firmarPost(canal.firma.jcaPrivate, impostor.pq.semilla, canal.identidad, 1, 0, Canal.HASH_GENESIS, "mixto".toByteArray()).firmaPq
    assertTrue(Canal.verificarPost(canal.identidad, mixto), "la Ed25519 del canal verifica")
    assertTrue(!Canal.verificarSello(canal.identidad, mixto, pqAjena), "pero un sello ML-DSA ajeno no")
}

fun test_canal_registro_no_sirve_para_otro_canal() {
    // Mismo secreto de lectura en dos canales (no deberia pasar, pero gratis
    // es): el AAD ata el cifrado al hash de SU canal.
    val a = CanalDePrueba()
    val otro = CanalDePrueba()
    val post = a.post(1, 0, Canal.HASH_GENESIS, "x".toByteArray())
    val cifrado = Canal.cifrarPost(a.claveLectura, a.canalHash, post)
    var threw = false
    try {
        Canal.abrirPost(a.claveLectura, otro.canalHash, cifrado)
    } catch (e: Canal.CanalInvalido) {
        threw = true
    }
    assertTrue(threw, "un registro trasplantado a otro canal no debe descifrar")
}

fun test_canal_la_cadena_detecta_una_reescritura() {
    val canal = CanalDePrueba()
    val p1 = canal.post(0, 60, Canal.HASH_GENESIS, canal.cabecera("Canal"))
    val p2 = canal.post(1, 120, p1.hash, "segunda".toByteArray())
    // La cadena legitima enlaza.
    assertArrayEquals(p1.hash, p2.hashAnterior, "p2 encadena sobre p1")
    // Una p1 sustituida (mismo seq, otro cuerpo) produce OTRO hash: cualquier
    // lector que tuviera la p1 original detecta que p2 ya no encadena con ella.
    val p1bis = canal.post(0, 60, Canal.HASH_GENESIS, canal.cabecera("Canal reescrito"))
    assertTrue(!p1bis.hash.contentEquals(p1.hash), "reescribir cambia el hash: la bifurcacion es visible")
}

/** La cabecera lleva las claves (2.0): es de donde el lector las saca, y el hash de la invitacion las ancla. */
fun test_canal_cabecera_lleva_las_claves_y_va_y_vuelve() {
    val canal = CanalDePrueba()
    val cuerpo = Canal.encodeCuerpoCabecera("Noticias del barrio", "Avisos y actas", canal.identidad)
    assertTrue(Canal.esCuerpoCabecera(cuerpo), "es una cabecera")
    val c = Canal.cabeceraDe(cuerpo)!!
    assertTrue(c.nombre == "Noticias del barrio", "nombre")
    assertTrue(c.descripcion == "Avisos y actas", "descripcion")
    assertTrue(c.identidad == canal.identidad, "las dos claves")
    assertArrayEquals(c.identidad.canalHash, canal.canalHash, "y su hash es el que la invitacion lleva")
    assertTrue(Canal.cabeceraDe("hola".toByteArray()) == null, "un texto no es una cabecera")
    assertTrue(Canal.cabeceraDe(cuerpo.copyOf(40)) == null, "una cabecera truncada es null, no una excepcion")
}

fun test_canal_peticiones_todas_identicas_en_tamano() {
    val p0 = Canal.encodePeticion(0)
    val p9 = Canal.encodePeticion(9999)
    assertTrue(p0.size == Canal.PETICION_BYTES && p9.size == Canal.PETICION_BYTES, "tamano fijo")
    assertTrue(Canal.decodePeticion(p9) == 9999, "epoca recuperada")
    assertTrue(Canal.decodePeticion(CryptoPrimitives.randomBytes(Canal.PETICION_BYTES)) == null, "basura -> null")
    assertTrue(Canal.decodePeticion(p0.copyOfRange(0, 20)) == null, "truncada -> null")
    // Una peticion de la 1.x (version 1) no vale: nada que un cliente viejo pueda pedir.
    assertTrue(Canal.decodePeticion(p0.copyOf().also { it[4] = 1 }) == null, "version 1 -> null")
}

fun test_canal_respuesta_lleva_el_sello_del_ultimo_registro() {
    val canal = CanalDePrueba()
    var anterior = Canal.HASH_GENESIS
    val posts = (0..2).map { i ->
        val p = canal.post(i, 60L * i, anterior, "publicacion $i".toByteArray())
        anterior = p.hash
        p
    }
    val vacia = Canal.encodeRespuesta(5, emptyList())
    assertTrue(vacia.size == Canal.BUCKETS_RESPUESTA[0], "sin novedades: el bucket minimo")
    assertTrue(Canal.decodeRespuesta(vacia).sello == null && Canal.decodeRespuesta(vacia).registros.isEmpty(), "vacia: sin registros y sin sello")

    val llena = Canal.encodeRespuesta(5, posts.map { canal.servible(it) })
    assertTrue(llena.size in Canal.BUCKETS_RESPUESTA, "la respuesta va en un bucket")
    val d = Canal.decodeRespuesta(llena)
    assertTrue(d.epocaActual == 5, "epoca actual")
    assertTrue(d.registros.size == 3, "los tres registros")
    val abiertos = d.registros.map { Canal.abrirPost(canal.claveLectura, canal.canalHash, it) }
    assertTrue(abiertos.all { Canal.verificarPost(canal.identidad, it) }, "los tres verifican la Ed25519")
    val sello = Canal.abrirSello(canal.claveLectura, canal.canalHash, d.sello!!)
    assertTrue(sello.seq == 2, "el sello es del ULTIMO registro servido")
    assertTrue(Canal.verificarSello(canal.identidad, abiertos[2], sello.firmaPq), "y verifica sobre el")
    assertTrue(!Canal.verificarSello(canal.identidad, abiertos[1], sello.firmaPq), "sobre otro no")
}

/** Con registros y sin sello no hay nada que aceptar: se rechaza al decodificar, para que nadie lo olvide. */
fun test_canal_respuesta_con_registros_y_sin_sello_se_rechaza() {
    val canal = CanalDePrueba()
    val p = canal.post(0, 0, Canal.HASH_GENESIS, "x".toByteArray())
    val buena = Canal.encodeRespuesta(0, listOf(canal.servible(p)))
    // Se pone len_sello = 0 a mano: tras los registros.
    val tras = 4 + 1 + 4 + 2 + 4 + (buena.let { java.nio.ByteBuffer.wrap(it, 11, 4).int })
    val sinSello = buena.copyOf().also { it[tras] = 0; it[tras + 1] = 0; it[tras + 2] = 0; it[tras + 3] = 0 }
    var threw = false
    try {
        Canal.decodeRespuesta(sinSello)
    } catch (e: Canal.CanalInvalido) {
        threw = true
    }
    assertTrue(threw, "registros sin sello: rechazado")
    // Y un sello que no descifra, o manipulado, tampoco vale.
    val d = Canal.decodeRespuesta(buena)
    var noAbre = false
    try {
        Canal.abrirSello(CryptoPrimitives.randomBytes(32), canal.canalHash, d.sello!!)
    } catch (e: Canal.CanalInvalido) {
        noAbre = true
    }
    assertTrue(noAbre, "un sello con otra clave no abre")
    val abierto = Canal.abrirSello(canal.claveLectura, canal.canalHash, d.sello!!)
    val tocado = abierto.firmaPq.copyOf().also { it[7] = (it[7].toInt() xor 0xFF).toByte() }
    assertTrue(!Canal.verificarSello(canal.identidad, Canal.abrirPost(canal.claveLectura, canal.canalHash, d.registros[0]), tocado), "un sello tocado no verifica")
}

/**
 * Lo que decidio el diseño (§4.5): una epoca entera de 32 publicaciones
 * cortas, con su sello, sigue cabiendo en el bucket de 16 KB — el mismo que
 * en la 1.x. Con ML-DSA en cada registro iria al de 256 KB.
 */
fun test_canal_una_epoca_de_32_cortas_cabe_en_16_kb() {
    val canal = CanalDePrueba()
    var anterior = Canal.HASH_GENESIS
    val registros = (0 until Canal.POSTS_POR_EPOCA).map { i ->
        val p = canal.post(i, 60L * i, anterior, "publicacion corta numero $i con algo de texto normal y corriente".toByteArray())
        anterior = p.hash
        canal.servible(p)
    }
    val respuesta = Canal.encodeRespuesta(0, registros)
    assertTrue(respuesta.size == 16 * 1024, "una epoca de 32 cortas mide ${respuesta.size}, no 16 KB")
    assertTrue(Canal.decodeRespuesta(respuesta).registros.size == Canal.POSTS_POR_EPOCA, "y van las 32")
}

fun test_canal_epoca_de_una_secuencia() {
    assertTrue(Canal.epocaDe(0) == 0, "seq 0 -> epoca 0")
    assertTrue(Canal.epocaDe(Canal.POSTS_POR_EPOCA - 1) == 0, "ultima de la epoca 0")
    assertTrue(Canal.epocaDe(Canal.POSTS_POR_EPOCA) == 1, "primera de la epoca 1")
}

fun test_canal_cuerpo_media_va_y_vuelve_con_pie() {
    val media = CryptoPrimitives.randomBytes(4096)
    val cuerpo = Canal.encodeCuerpoMedia(Canal.CUERPO_FOTO, "El pie, con acentos y 📷", media)
    val d = Canal.decodeCuerpoMedia(cuerpo)!!
    assertTrue(d.tipo == Canal.CUERPO_FOTO, "tipo")
    assertTrue(d.pie == "El pie, con acentos y 📷", "pie")
    assertArrayEquals(media, d.media, "media identica")
    // Pie vacio permitido: el formato lo exige, el contenido no.
    val sinPie = Canal.decodeCuerpoMedia(Canal.encodeCuerpoMedia(Canal.CUERPO_VOZ, "", media))!!
    assertTrue(sinPie.pie == "" && sinPie.tipo == Canal.CUERPO_VOZ, "pie vacio")
}

fun test_canal_cuerpo_texto_no_es_media_y_el_v2_roto_se_rechaza() {
    assertTrue(Canal.decodeCuerpoMedia("hola 0x01 en medio ".toByteArray()) == null, "texto -> null")
    assertTrue(Canal.decodeCuerpoMedia(ByteArray(0)) == null, "vacio -> null")
    var rechazados = 0
    val bueno = Canal.encodeCuerpoMedia(Canal.CUERPO_FOTO, "pie", CryptoPrimitives.randomBytes(64))
    for (malo in listOf(
        bueno.copyOf().also { it[1] = 9 },
        bueno.copyOfRange(0, 3),
        bueno.copyOfRange(0, 4 + 3),
    )) {
        try {
            Canal.decodeCuerpoMedia(malo)
        } catch (e: Canal.CanalInvalido) {
            rechazados++
        }
    }
    assertTrue(rechazados == 3, "los tres cuerpos rotos deben rechazarse ($rechazados)")
}

fun test_canal_post_con_foto_cabe_en_el_bucket_grande() {
    val canal = CanalDePrueba()
    val foto = CryptoPrimitives.randomBytes(Canal.MAX_MEDIA_BYTES)
    val cuerpo = Canal.encodeCuerpoMedia(Canal.CUERPO_FOTO, "pie de la guia", foto)
    val post = canal.post(1, 60, Canal.HASH_GENESIS, cuerpo)
    val respuesta = Canal.encodeRespuesta(0, listOf(canal.servible(post)))
    assertTrue(respuesta.size == Canal.BUCKETS_RESPUESTA.last(), "la foto tope llena el bucket de 1 MB")
    val vuelta = Canal.decodeRespuesta(respuesta)
    val abierto = Canal.abrirPost(canal.claveLectura, canal.canalHash, vuelta.registros[0])
    val media = Canal.decodeCuerpoMedia(abierto.cuerpo)!!
    assertArrayEquals(foto, media.media, "la foto sobrevive firma+cifrado+bucket")
    assertTrue(media.pie == "pie de la guia", "y el pie tambien")
}
