package es.secureaudit.privchat.ui

import es.secureaudit.privchat.chat.AttachmentUi
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.MessageUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** O106 (diseño de Apariencia §18.5): la búsqueda en el chat, sin mayúsculas ni tildes. */
class BusquedaTextoTest {

    private fun mensaje(id: String, body: String, createdAt: Double = 0.0, adjunto: AttachmentUi? = null) =
        MessageUi(
            id = id, outgoing = false, body = body, attachment = adjunto,
            state = MessageState.values().first(), attemptCount = 0, createdAt = createdAt, time = "",
        )

    @Test
    fun `normaliza sin mayusculas ni tildes`() {
        assertEquals("holi", BusquedaTexto.normalizar("Holí"))
        assertEquals("cancion nino", BusquedaTexto.normalizar("CANCIÓN Niño"))
        assertEquals("uber", BusquedaTexto.normalizar("Über"))
    }

    @Test
    fun `holi encuentra Holi con tilde y el rango es el del texto original`() {
        val texto = "Dijo «Holí, ¿qué tal?» y luego HOLI otra vez"
        val rangos = BusquedaTexto.rangos(texto, "holi")
        assertEquals(2, rangos.size)
        assertEquals("Holí", texto.substring(rangos[0].first, rangos[0].second))
        assertEquals("HOLI", texto.substring(rangos[1].first, rangos[1].second))
    }

    @Test
    fun `una tilde en la consulta tambien vale`() {
        assertTrue(BusquedaTexto.coincide("la cancion de ayer", "canción"))
    }

    @Test
    fun `los emojis y los pares sustitutos no rompen los rangos`() {
        val texto = "😀 café 😀 Cafe"
        val rangos = BusquedaTexto.rangos(texto, "cafe")
        assertEquals(listOf("café", "Cafe"), rangos.map { texto.substring(it.first, it.second) })
    }

    @Test
    fun `consulta vacia no encuentra nada`() {
        assertTrue(BusquedaTexto.rangos("hola", "   ").isEmpty())
        assertFalse(BusquedaTexto.coincide(null, "hola"))
    }

    @Test
    fun `busca tambien en el pie de la foto y en el nombre del archivo`() {
        val foto = AttachmentUi(id = "a", name = "foto-1.jpg", sizeBytes = 1, pie = "Atardecer en la sierra")
        val pdf = AttachmentUi(id = "b", name = "Presupuesto_Reforma.pdf", sizeBytes = 1)
        assertTrue(BusquedaTexto.mensajeCoincide(mensaje("1", "", adjunto = foto), "SIERRA"))
        assertTrue(BusquedaTexto.mensajeCoincide(mensaje("2", "", adjunto = pdf), "reforma"))
        assertFalse(BusquedaTexto.mensajeCoincide(mensaje("3", "nada que ver", adjunto = foto), "reforma"))
    }

    @Test
    fun `ir a una fecha da el primer mensaje de ese dia o el siguiente que haya`() {
        val utc = ZoneId.of("UTC")
        fun s(d: LocalDate, h: Int) = d.atStartOfDay(utc).plusHours(h.toLong()).toEpochSecond().toDouble()
        val d1 = LocalDate.of(2026, 11, 10)
        val d3 = LocalDate.of(2026, 11, 12)
        val lista = listOf(mensaje("a", "x", s(d1, 9)), mensaje("b", "y", s(d1, 20)), mensaje("c", "z", s(d3, 8)))
        fun dia(d: LocalDate) = d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals(0, BusquedaTexto.indiceDesdeDia(lista, dia(d1), utc))
        // El 11 no hay nada: el siguiente que existe, el del 12.
        assertEquals(2, BusquedaTexto.indiceDesdeDia(lista, dia(LocalDate.of(2026, 11, 11)), utc))
        // Después del último: ninguno.
        assertEquals(-1, BusquedaTexto.indiceDesdeDia(lista, dia(LocalDate.of(2026, 11, 13)), utc))
    }
}
