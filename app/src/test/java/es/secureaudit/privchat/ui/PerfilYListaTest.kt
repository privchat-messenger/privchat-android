package es.secureaudit.privchat.ui

import es.secureaudit.privchat.apariencia.Apariencia
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.chat.MiembroGrupoUi
import es.secureaudit.privchat.chat.PostUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §19 del diseño de Apariencia (16-11): los topes de Mi perfil (O110, O111),
 * el orden de los miembros (O113), la búsqueda en la lista de chats y en las
 * listas de elegir (O115, O117) y el orden único de «Todo» (O118).
 */
class PerfilYListaTest {

    private fun mensaje(id: String, body: String, createdAt: Double, outgoing: Boolean = false, remitente: String? = null) =
        MessageUi(
            id = id, outgoing = outgoing, body = body, attachment = null,
            state = MessageState.values().first(), attemptCount = 0, createdAt = createdAt, time = "",
            remitenteNombre = remitente,
        )

    // ---------------- O110: la frase ----------------

    @Test
    fun `la frase se corta en 70 caracteres`() {
        val larga = "a".repeat(90)
        assertEquals(70, TopesPerfil.frase(larga).length)
        assertEquals(70, TopesPerfil.FRASE_MAX_CARACTERES)
    }

    @Test
    fun `la frase no pasa de 140 bytes aunque tenga menos de 70 caracteres`() {
        // «ñ» son 2 bytes: 70 caben en 140; con emojis (4 bytes) caben 35.
        assertEquals(70, TopesPerfil.frase("ñ".repeat(80)).length)
        val emojis = TopesPerfil.frase("🌍".repeat(50))
        assertEquals(35, TopesPerfil.caracteres(emojis))
        assertTrue(emojis.toByteArray(Charsets.UTF_8).size <= 140)
        assertEquals(140, TopesPerfil.FRASE_MAX_BYTES)
    }

    @Test
    fun `la frase nunca parte un emoji ni deja saltos de linea`() {
        val f = TopesPerfil.frase("a".repeat(69) + "🌍🌍")
        assertEquals(70, TopesPerfil.caracteres(f))
        assertTrue(f.endsWith("🌍"))
        assertEquals("uno dos tres", TopesPerfil.frase("uno\ndos\r\ntres"))
    }

    @Test
    fun `el contador cuenta un emoji como un caracter`() {
        assertEquals(25, TopesPerfil.caracteres("De viaje hasta el lunes 🌍"))
        assertEquals(1, TopesPerfil.caracteres("🌍"))
    }

    @Test
    fun `el nombre visible no pasa de 48 bytes`() {
        assertTrue(TopesPerfil.nombre("é".repeat(40)).toByteArray(Charsets.UTF_8).size <= 48)
        assertEquals(24, TopesPerfil.nombre("é".repeat(40)).length)
    }

    // ---------------- O111: la portada ----------------

    @Test
    fun `la portada es uno de los 13 fondos y lo desconocido es sin portada`() {
        assertEquals(13, Apariencia.FONDOS.size)
        for (f in Apariencia.FONDOS) assertEquals(f, TopesPerfil.portada(f))
        assertNull(TopesPerfil.portada("galaxia"))
        assertNull(TopesPerfil.portada(""))
        assertNull(TopesPerfil.portada(null))
        // Por el cable va el nombre: todos caben en los 16 bytes.
        assertTrue(Apariencia.FONDOS.all { it.toByteArray().size <= 16 })
    }

    // ---------------- O113: los miembros ----------------

    @Test
    fun `los miembros van yo primero, el admin, los moderadores y el resto, sin los que salieron`() {
        fun m(id: String, nombre: String?, admin: Boolean = false, mod: Boolean = false, estado: String = "activo") =
            MiembroGrupoUi(peerId = id, nombre = nombre, estado = estado, esAdmin = admin, tieneSesion = true, moderador = mod)
        val orden = ordenMiembros(
            listOf(m("1", "Bea"), m("2", "Ana", admin = true), m("3", null), m("4", "Ciro", mod = true), m("5", "Ido", estado = "salido")),
        )
        assertEquals(listOf("3", "2", "4", "1"), orden.map { it.peerId })
    }

    // ---------------- O115 y O117: buscar ----------------

    @Test
    fun `el filtro de las listas de elegir no distingue mayusculas ni tildes`() {
        val nombres = listOf("Álvaro", "María José", "Nuño", "Pedro")
        assertEquals(listOf("Álvaro"), nombres.filtrarPorNombre("alva") { it })
        assertEquals(listOf("María José"), nombres.filtrarPorNombre("JOSE") { it })
        assertEquals(listOf("Nuño"), nombres.filtrarPorNombre("nuno") { it })
        assertEquals(nombres, nombres.filtrarPorNombre("  ") { it })
    }

    @Test
    fun `la lista encuentra mensajes de contactos, grupos y canales, el mas reciente primero`() {
        val chats = listOf(
            BusquedaLista.Chat("ana", 'c', "Ana", listOf(mensaje("a1", "¿Quedamos mañana?", 10.0), mensaje("a2", "nada", 20.0))),
            BusquedaLista.Chat(
                "g", 'g', "Montaña",
                listOf(mensaje("g1", "MAÑANA hay clase", 30.0, remitente = "Bea"), mensaje("g2", "manana yo no", 5.0, outgoing = true)),
            ),
            BusquedaLista.Chat("k", 'k', "Noticias", publicaciones = listOf(PostUi(7, "Mañana, nueva versión", 25.0))),
        )
        val hits = BusquedaLista.mensajes(chats, "manana")
        assertEquals(listOf("g1", "", "a1", "g2"), hits.map { it.mensajeId })
        assertEquals("Bea", hits[0].remitente)
        assertEquals(7, hits[1].seq)
        assertEquals("Ana", hits[2].remitente)
        assertNull(hits[3].remitente)
        assertTrue(BusquedaLista.mensajes(chats, " ").isEmpty())
    }

    @Test
    fun `los nombres de los chats tambien se buscan sin tildes`() {
        assertTrue(BusquedaLista.nombreCoincide("Montaña ⚓", "montana"))
        assertTrue(BusquedaLista.nombreCoincide("Ana", ""))
        assertTrue(!BusquedaLista.nombreCoincide("Ana", "bea"))
    }

    @Test
    fun `el trozo empieza cerca de la palabra y en una sola linea`() {
        val texto = "Esto es un mensaje bastante largo que habla de muchas cosas\ny al final dice mañana"
        val trozo = BusquedaLista.fragmento(texto, "manana")
        assertTrue(trozo.startsWith("…"))
        assertTrue(trozo.endsWith("mañana"))
        assertTrue('\n' !in trozo)
        assertEquals("corto mañana", BusquedaLista.fragmento("corto mañana", "manana"))
    }

    // ---------------- O118: el orden de «Todo» ----------------

    @Test
    fun `todo va por la ultima actividad con las invitaciones pendientes delante`() {
        data class F(val id: String, val t: Double, val pendiente: Boolean = false)
        val filas = listOf(F("notas", 5.0), F("ana", 50.0), F("grupo", 30.0), F("canal", 40.0), F("invitacion", 1.0, true), F("bea", 0.0))
        val orden = BusquedaLista.porActividad(filas, { it.t }, { it.pendiente })
        assertEquals(listOf("invitacion", "ana", "canal", "grupo", "notas", "bea"), orden.map { it.id })
    }
}
