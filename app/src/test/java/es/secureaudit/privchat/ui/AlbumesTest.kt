package es.secureaudit.privchat.ui

import es.secureaudit.privchat.chat.AttachmentUi
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.ui.Albumes.Papel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** O107 (diseño de Apariencia §18.6): qué fotos se pintan juntas como álbum. */
class AlbumesTest {

    private val utc = ZoneId.of("UTC")
    private val base = LocalDate.of(2026, 11, 15).atStartOfDay(utc).plusHours(12).toEpochSecond().toDouble()
    private var n = 0

    private fun foto(t: Double, saliente: Boolean = true, nombre: String = "foto-${n}.jpg", unaVez: Boolean = false, responde: String? = null) =
        MessageUi(
            id = "m${n++}", outgoing = saliente, body = nombre,
            attachment = AttachmentUi(id = "a$n", name = nombre, sizeBytes = 100_000, unaVez = unaVez),
            replyTo = responde, state = MessageState.ACKED, attemptCount = 0, createdAt = t, time = "",
        )

    private fun texto(t: Double) = MessageUi(
        id = "m${n++}", outgoing = true, body = "hola", attachment = null,
        state = MessageState.ACKED, attemptCount = 0, createdAt = t, time = "",
    )

    private fun albumes(lista: List<MessageUi>) =
        Albumes.agrupar(lista, utc).filterIsInstance<Papel.Cabeza>().map { it.miembros }

    @Test
    fun `dos tres cuatro y seis fotos seguidas son un album cada vez`() {
        for (k in listOf(2, 3, 4, 6)) {
            val lista = (0 until k).map { foto(base + it * 5) }
            assertEquals("con $k", listOf((0 until k).toList()), albumes(lista))
            val papeles = Albumes.agrupar(lista, utc)
            (1 until k).forEach { assertEquals(Papel.Miembro(0), papeles[it]) }
        }
    }

    @Test
    fun `una foto sola no es album`() {
        assertEquals(listOf(Papel.Solo), Albumes.agrupar(listOf(foto(base)), utc))
    }

    @Test
    fun `sesenta segundos o mas cortan el album`() {
        val lista = listOf(foto(base), foto(base + 59), foto(base + 59 + 60), foto(base + 59 + 61))
        assertEquals(listOf(listOf(0, 1), listOf(2, 3)), albumes(lista))
    }

    @Test
    fun `un texto en medio corta el album`() {
        val lista = listOf(foto(base), foto(base + 1), texto(base + 2), foto(base + 3), foto(base + 4))
        assertEquals(listOf(listOf(0, 1), listOf(3, 4)), albumes(lista))
    }

    @Test
    fun `fotos de los dos lados no se mezclan`() {
        val lista = listOf(foto(base), foto(base + 1), foto(base + 2, saliente = false), foto(base + 3, saliente = false))
        assertEquals(listOf(listOf(0, 1), listOf(2, 3)), albumes(lista))
    }

    @Test
    fun `pegatinas gif un solo uso y respuestas no entran`() {
        val lista = listOf(
            foto(base), foto(base + 1, nombre = "pegatina-1.png"),
            foto(base + 2), foto(base + 3, nombre = "gif-1.gif"),
            foto(base + 4), foto(base + 5, unaVez = true),
            foto(base + 6), foto(base + 7, responde = "x"),
        )
        assertEquals(emptyList<List<Int>>(), albumes(lista))
    }

    @Test
    fun `cambiar de dia corta el album aunque haya menos de un minuto`() {
        val medianoche = LocalDate.of(2026, 11, 16).atStartOfDay(utc).toEpochSecond().toDouble()
        val lista = listOf(foto(medianoche - 20), foto(medianoche - 10), foto(medianoche + 5), foto(medianoche + 10))
        assertEquals(listOf(listOf(0, 1), listOf(2, 3)), albumes(lista))
    }
}
