package es.secureaudit.privchat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android, F-E (docs/diseno-vista-llamada.md §3.1 y §3.5): el mosaico de la sala es el mismo cálculo que el del
 * escritorio. Para N teselas 4:3 en el alto que deja la galería (sin la lista, que va tras «Personas»), se queda el
 * número de columnas que da la tesela más grande; nunca dos columnas fijas.
 */
class MosaicoSalaTest {

    @Test
    fun eligeLasColumnasQueDanLaTeselaMasGrandeYSiempre4a3() {
        // Un teléfono de pie (área de vídeo de la galería) y uno tumbado; de 1 a 9 personas.
        for ((w, h) in listOf(386f to 560f, 386f to 420f, 760f to 250f, 600f to 600f)) {
            for (n in 1..9) {
                val m = mosaicoSala(n, w, h)
                assertEquals("4:3 ($n en ${w}x$h)", 4f / 3f, m.ancho / m.alto, 0.001f)
                val filas = (n + m.columnas - 1) / m.columnas
                assertTrue("caben ($n en ${w}x$h)", m.columnas * m.ancho + 6 * (m.columnas - 1) <= w + 0.5f && filas * m.alto + 6 * (filas - 1) <= h + 0.5f)
                for (c in 1..n) {
                    val f = (n + c - 1) / c
                    val otra = minOf((w - 6 * (c - 1)) / c, (h - 6 * (f - 1)) / f * 4f / 3f)
                    assertTrue("con $c columnas no sale más grande ($n en ${w}x$h: $otra > ${m.ancho})", otra <= m.ancho + 0.01f)
                }
            }
        }
    }

    @Test
    fun conTresDePieYConAltoNoSonDosColumnasFijas() {
        // El caso de la prueba del 30-11: tres personas, el teléfono de pie, con el alto que deja la galería.
        val m = mosaicoSala(3, 386f, 560f)
        assertEquals("una columna de tres", 1, m.columnas)
        assertTrue("teselas de casi todo el ancho: ${m.ancho}", m.ancho > 240f)
    }

    /** 01-12-2026: la cabecera de la sala, en una, dos o tres filas según quepa (como el escritorio); nunca pisándose. */
    @Test
    fun laCabeceraVaEnUnaDosOTresFilas() {
        assertEquals(FilasCabeceraSala.UNA, filasCabeceraSala(150, 0, 230, 400, 12))
        assertEquals(FilasCabeceraSala.CADA_UNA, filasCabeceraSala(150, 0, 330, 400, 12))
        assertEquals(FilasCabeceraSala.UNA, filasCabeceraSala(200, 150, 250, 800, 12))
        assertEquals(FilasCabeceraSala.LADOS_Y_CENTRO, filasCabeceraSala(200, 300, 250, 600, 12))
        assertEquals(FilasCabeceraSala.CADA_UNA, filasCabeceraSala(200, 300, 250, 400, 12))
    }

    /** 01-12-2026: todas las personas salen; con más de cuatro, en páginas de 2×2 (el carrusel del teléfono). */
    @Test
    fun conMasDeCuatroVanEnPaginasDe2x2() {
        assertEquals(listOf(listOf(1, 2, 3)), paginasDelMosaicoSala(listOf(1, 2, 3)))
        assertEquals(listOf(listOf(1, 2, 3, 4), listOf(5, 6, 7, 8), listOf(9)), paginasDelMosaicoSala((1..9).toList()))
        // Una página de cuatro en un teléfono de pie: 2×2.
        assertEquals(2, mosaicoSala(TESELAS_POR_PAGINA, 386f, 520f).columnas)
    }

    /**
     * 01-12-2026 (punto C): tocar una tesela con la cámara encendida que no recibo la pide; si no, se amplía; lo compartido
     * no hace nada (tiene su pellizco). Nunca se enciende la cámara de nadie: «ver» es recibir la que ya está puesta.
     */
    @Test
    fun tocarLaTeselaDeUnaCamaraQueNoReciboLaPideYSiNoLaAmplia() {
        assertEquals(AlTocarTesela.VER_CAMARA, alTocarTesela(pantalla = false, sinRecibir = true))
        assertEquals(AlTocarTesela.AMPLIAR, alTocarTesela(pantalla = false, sinRecibir = false))
        // 02-12: una pantalla de la tira (o del mosaico) va al escenario; ya en él, tocarla no hace nada (su pellizco).
        assertEquals(AlTocarTesela.AMPLIAR, alTocarTesela(pantalla = true, sinRecibir = false))
        assertEquals(AlTocarTesela.NADA, alTocarTesela(pantalla = true, sinRecibir = false, enElEscenario = true))
        // Una cámara en el escenario sí: tocarla otra vez vuelve al mosaico.
        assertEquals(AlTocarTesela.AMPLIAR, alTocarTesela(pantalla = false, sinRecibir = false, enElEscenario = true))
    }

    @Test
    fun loCompartidoVaAlEscenarioPorDelanteDeUnaCamaraApagadaYLoTocadoManda() {
        // La sala del 02-12: yo, «3cf3» con la cámara apagada (avatar), «b23a» compartiendo su pantalla, y una cámara.
        val ids = listOf("yo", "3cf3", "b23a", "pantalla:b23a", "cam")
        val pantallas = setOf("pantalla:b23a")
        fun escenario(fijada: String?, vista: VistaSalaAndroid, habla: String? = null) = teselaDelEscenario(ids, pantallas, fijada, vista, habla, "yo")
        assertEquals("Automática: lo compartido, no la cámara apagada", "pantalla:b23a", escenario(null, VistaSalaAndroid.AUTOMATICA))
        assertEquals("Quien habla: también lo compartido primero", "pantalla:b23a", escenario(null, VistaSalaAndroid.HABLA, habla = "3cf3"))
        assertEquals("en Mosaico, nada grande", null, escenario(null, VistaSalaAndroid.MOSAICO))
        // Lo tocado manda: una cámara con la pantalla en el escenario (el caso al revés) y luego la pantalla otra vez.
        assertEquals("tocar una cámara la lleva al escenario", "cam", escenario("cam", VistaSalaAndroid.AUTOMATICA))
        assertEquals("tocar la pantalla de la tira la devuelve", "pantalla:b23a", escenario("pantalla:b23a", VistaSalaAndroid.AUTOMATICA))
        assertEquals("también en Mosaico", "pantalla:b23a", escenario("pantalla:b23a", VistaSalaAndroid.MOSAICO))
        assertEquals("lo tocado que ya no está no cuenta", "pantalla:b23a", escenario("se-fue", VistaSalaAndroid.AUTOMATICA))
        // Sin pantallas, en Automática no hay escenario (mosaico) y en Quien habla, quien habla.
        assertEquals(null, teselaDelEscenario(listOf("yo", "a", "b"), emptySet(), null, VistaSalaAndroid.AUTOMATICA, "a", "yo"))
        assertEquals("a", teselaDelEscenario(listOf("yo", "a", "b"), emptySet(), null, VistaSalaAndroid.HABLA, "a", "yo"))
    }

    @Test
    fun alEmpezarAlguienACompartirSeSueltaLoTocadoSalvoEnMosaico() {
        val nada = emptySet<String>()
        val una = setOf("pantalla:b23a")
        assertTrue("empieza a compartir: su pantalla al escenario", soltarFijadaAlCompartir(VistaSalaAndroid.AUTOMATICA, nada, una))
        assertTrue(soltarFijadaAlCompartir(VistaSalaAndroid.HABLA, nada, una))
        assertTrue("otra más", soltarFijadaAlCompartir(VistaSalaAndroid.AUTOMATICA, una, una + "pantalla:c"))
        assertFalse("en Mosaico, la pantalla va como una más", soltarFijadaAlCompartir(VistaSalaAndroid.MOSAICO, nada, una))
        assertFalse("nada nuevo", soltarFijadaAlCompartir(VistaSalaAndroid.AUTOMATICA, una, una))
        assertFalse("deja de compartir", soltarFijadaAlCompartir(VistaSalaAndroid.AUTOMATICA, una, nada))
    }
}
