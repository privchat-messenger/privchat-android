package es.secureaudit.privchat.disfraz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cuándo se conmuta el lanzador si solo cambia el color del icono
 * (21-11-2026, docs/implementacion.md §4.147): solo cuando la persona se ha
 * ido de verdad de la app. Antes se conmutaba en cualquier `onStop`, y con un
 * selector de archivos delante o la pantalla apagada la tarea se cerraba.
 */
class EsperaDelColorTest {

    private val no = EsperaDelColor.NO_AHORA
    private val gracia = EsperaDelColor.GRACIA_MS

    /** Lo normal: se fue hace [hace] ms, con la pantalla en uso y sin nada encima. */
    private fun espera(
        vistas: Int = 0,
        girando: Boolean = false,
        ocultaDesde: Long = 100_000L,
        hace: Long = gracia,
        sigueDentro: Boolean = false,
        pantallaEnUso: Boolean = true,
        tapada: Boolean = false,
    ): Long = EsperaDelColor.espera(
        vistas = vistas,
        girando = girando,
        ocultaDesdeMs = ocultaDesde,
        ahoraMs = ocultaDesde + hace,
        sigueDentro = sigueDentro,
        pantallaEnUso = { pantallaEnUso },
        tareaTapada = { tapada },
    )

    @Test
    fun conLaAppALaVistaOGirandoNoSeToca() {
        assertEquals(no, espera(vistas = 1))
        assertEquals(no, espera(girando = true))
    }

    @Test
    fun alIrseSeEsperaLaGraciaYLuegoSeConmuta() {
        assertEquals(gracia, espera(hace = 0))
        assertEquals(gracia - 1_500, espera(hace = 1_500))
        assertEquals(1L, espera(hace = gracia - 1))
        assertEquals(0L, espera(hace = gracia))
        assertEquals(0L, espera(hace = gracia + 60_000))
    }

    @Test
    fun siLaPersonaSigueDentroNoSeTocaPorMuchoQuePase() {
        // Pantalla apagada con la app delante, o un selector que abrió la app.
        assertEquals(no, espera(sigueDentro = true, hace = 0))
        assertEquals(no, espera(sigueDentro = true, hace = 3_600_000))
    }

    @Test
    fun conOtraAppEncimaDeLaTareaNoSeToca() {
        assertEquals(no, espera(tapada = true))
        // Durante la gracia ni se pregunta: sigue contando.
        assertEquals(gracia, espera(tapada = true, hace = 0))
    }

    @Test
    fun habiendoSalidoDeVerdadLaPantallaYaNoImporta() {
        // Salió al inicio y luego apagó el teléfono: nadie mira, se conmuta.
        assertEquals(0L, espera(pantallaEnUso = false))
    }

    @Test
    fun enUnProcesoSinPantallasSoloSeMiraLaPantalla() {
        // Lo arrancó el servicio: no se sabe cómo se fue la app.
        assertEquals(0L, espera(ocultaDesde = 0L))
        assertEquals(no, espera(ocultaDesde = 0L, pantallaEnUso = false))
        assertEquals(no, espera(ocultaDesde = 0L, tapada = true))
        // Sin gracia: no hay «acaba de irse».
        assertEquals(0L, espera(ocultaDesde = 0L, hace = 0))
    }

    @Test
    fun enUnProcesoSinPantallasMandaLoQueDejoApuntadoElAnterior() {
        // El sistema mató el proceso con la persona en un enlace que abrió la
        // app; el servicio lo rearranca: no se conmuta.
        assertEquals(no, espera(ocultaDesde = 0L, sigueDentro = true))
    }

    @Test
    fun noPreguntaAlSistemaSiNoHaceFalta() {
        var preguntas = 0
        val r = EsperaDelColor.espera(
            vistas = 1, girando = false, ocultaDesdeMs = 5L, ahoraMs = 50_000L, sigueDentro = false,
            pantallaEnUso = { preguntas++; true }, tareaTapada = { preguntas++; false },
        )
        assertEquals(no, r)
        assertEquals(0, preguntas)
    }

    @Test
    fun sigueDentroSiSeApagoLaPantallaOLaAppAbrioAlgo() {
        // Se fue con la pantalla en uso y sin haber abierto nada: se ha ido.
        assertFalse(EsperaDelColor.sigueDentro(pantallaEnUsoAlIrse = true, abrioOtra = false))
        // La pantalla se apagó o se bloqueó con la app delante.
        assertTrue(EsperaDelColor.sigueDentro(pantallaEnUsoAlIrse = false, abrioOtra = false))
        // La app abrió un selector, un enlace o una hoja de compartir y no ha
        // vuelto delante, tarde lo que tarde la persona en elegir.
        assertTrue(EsperaDelColor.sigueDentro(pantallaEnUsoAlIrse = true, abrioOtra = true))
        assertTrue(EsperaDelColor.sigueDentro(pantallaEnUsoAlIrse = false, abrioOtra = true))
    }

    @Test
    fun trasLaGraciaNoSeTocaSiSigueDentroAunqueNoEsteTapada() {
        // Un enlace abierto por la app en OTRA tarea: encima de la nuestra no hay nada ajeno.
        assertEquals(no, espera(sigueDentro = true, tapada = false, hace = gracia + 30_000))
    }
}
