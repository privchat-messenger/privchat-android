package es.secureaudit.p2pmsg.protocol

import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives

fun test_perfil_payload_roundtrip_and_removal() {
    val foto = CryptoPrimitives.randomBytes(9_000)
    val con = PerfilPayload.decode(PerfilPayload.encode(1_700_000_000_123L, foto))
        ?: throw AssertionError("una foto valida decodifica")
    assertTrue(con.contador == 1_700_000_000_123L, "el contador sobrevive")
    assertArrayEquals(con.foto ?: ByteArray(0), foto, "la foto sobrevive")
    val sin = PerfilPayload.decode(PerfilPayload.encode(5L, null)) ?: throw AssertionError("sin foto decodifica")
    assertTrue(sin.contador == 5L && sin.foto == null, "«sin foto» viaja como tal")
    assertTrue(PerfilPayload.encode(5L, null).size == 12, "sin foto son 12 bytes")
}

fun test_perfil_payload_rejects_what_does_not_fit_without_throwing() {
    val bueno = PerfilPayload.encode(7L, CryptoPrimitives.randomBytes(100))
    assertTrue(PerfilPayload.decode(bueno.copyOf(bueno.size - 1)) == null, "truncado = null")
    assertTrue(PerfilPayload.decode(bueno + byteArrayOf(0)) == null, "con bytes de mas = null")
    assertTrue(PerfilPayload.decode(byteArrayOf(2) + bueno.copyOfRange(1, bueno.size)) == null, "version desconocida = null")
    assertTrue(PerfilPayload.decode(ByteArray(0)) == null, "vacio = null")
    assertTrue(PerfilPayload.decode(ByteArray(PerfilPayload.MAX_CARGA_BYTES + 100)) == null, "demasiado grande = null")
    // flags dice «sin foto» pero trae bytes: no cuadra.
    val raro = bueno.copyOf().also { it[1] = 0x01 }
    assertTrue(PerfilPayload.decode(raro) == null, "sin_foto con bytes = null")
}


fun test_canal_profile_body_roundtrip_and_is_not_a_post() {
    val jpeg = CryptoPrimitives.randomBytes(4_000)
    val cuerpo = Canal.encodeCuerpoPerfil(jpeg)
    assertTrue(Canal.esCuerpoPerfil(cuerpo), "se reconoce como foto de canal")
    assertArrayEquals(Canal.decodeCuerpoPerfil(cuerpo)!!.foto ?: ByteArray(0), jpeg, "la foto vuelve")
    val quitar = Canal.encodeCuerpoPerfil(null)
    assertTrue(Canal.esCuerpoPerfil(quitar) && Canal.decodeCuerpoPerfil(quitar)!!.foto == null, "«sin foto» viaja como un byte")
    assertTrue(Canal.decodeCuerpoPerfil("hola".toByteArray()) == null, "un texto no es una foto de canal")
    assertTrue(Canal.decodeCuerpoPerfil(Canal.encodeCuerpoMedia(Canal.CUERPO_FOTO, "pie", jpeg)) == null, "una foto publicada tampoco")
    // Lo que veria un lector 1.8.0-1.12.1: su decodeCuerpoMedia rechaza el tipo 3.
    assertTrue(cuerpo[0] == Canal.MAGIA_CUERPO && cuerpo[1] == Canal.CUERPO_PERFIL, "cuerpo v2 de tipo 3")
}
