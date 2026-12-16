package es.secureaudit.privchat

import es.secureaudit.privchat.chat.clipProvisional
import es.secureaudit.privchat.chat.nuevoIdDeMensaje
import es.secureaudit.privchat.ui.HistoriasProvisionales
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.24.1, la construcción del fallo 114 para las historias en Android: la
 * provisional se pinta en cuanto se pulsa «Publicar», se funde con la fila
 * guardada (mismo id) y desaparece al quitarla, también si la publicación falla.
 */
class HistoriasProvisionalesTest {

    @After
    fun limpiar() = HistoriasProvisionales.clips.clear()

    @Test
    fun laProvisionalSaleSeFundeYSeVa() {
        val id = nuevoIdDeMensaje()
        val otro = nuevoIdDeMensaje()
        val provisional = clipProvisional(id, "a".repeat(32), "  pie  ", 1_000_000L)
        assertEquals("pie", provisional.pie)
        assertEquals("caduca a las 24 h", 1_000_000L + 24L * 3600 * 1000, provisional.caducaEn)
        HistoriasProvisionales.clips.add(provisional)
        val guardadaVieja = provisional.copy(id = otro, pie = "ayer")
        assertEquals(
            "lo guardado delante y la provisional detrás",
            listOf(otro, id),
            HistoriasProvisionales.conLasMias(listOf(guardadaVieja)).map { it.id },
        )
        val guardada = provisional.copy(reelId = "r", pie = "guardada")
        val juntas = HistoriasProvisionales.conLasMias(listOf(guardadaVieja, guardada))
        assertEquals("con su fila, ni duplicada ni saltando", listOf(otro, id), juntas.map { it.id })
        assertEquals("guardada", juntas.last().pie)
        HistoriasProvisionales.quitar(id)
        assertTrue(HistoriasProvisionales.clips.isEmpty())
        assertEquals(listOf(otro), HistoriasProvisionales.conLasMias(listOf(guardadaVieja)).map { it.id })
    }
}
