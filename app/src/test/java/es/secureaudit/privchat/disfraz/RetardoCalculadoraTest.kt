package es.secureaudit.privchat.disfraz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * El retardo creciente de la calculadora (docs/diseno-calculadora.md,
 * Apéndice D.1): 5 libres, 30 s que se doblan hasta 1 h, tope en 37, medido
 * contra el reloj de pared y el monotónico, y gana el plazo más largo.
 */
class RetardoCalculadoraTest {

    private val almacen = AlmacenEnMemoria()
    private val reloj = RelojFalso()
    private val puerta = PuertaSecreta(almacen, reloj)

    private var intento = 0

    /** Fallos con tiras DISTINTAS: repetir la misma seguida ya no cuenta (P1, 2.24.0). */
    private fun fallar(veces: Int) {
        repeat(veces) {
            intento++
            val p = puerta.alIgual((1000 + intento).toString())
            check(p != null) { "la puerta no dejó comprobar en el fallo ${it + 1}" }
            puerta.terminar(abre = false)
        }
    }

    @Test
    fun losPlazos() {
        assertEquals(0, PuertaSecreta.plazoMs(0))
        assertEquals(0, PuertaSecreta.plazoMs(5))
        assertEquals(30_000, PuertaSecreta.plazoMs(6))
        assertEquals(60_000, PuertaSecreta.plazoMs(7))
        assertEquals(120_000, PuertaSecreta.plazoMs(8))
        assertEquals(1_920_000, PuertaSecreta.plazoMs(12))
        assertEquals(3_600_000, PuertaSecreta.plazoMs(13))
        assertEquals(3_600_000, PuertaSecreta.plazoMs(37))
        assertEquals(3_600_000, PuertaSecreta.plazoMs(1000))
    }

    @Test
    fun cincoLibresYLuegoTreintaSegundos() {
        fallar(5)
        assertEquals(0, puerta.restanteMs())
        fallar(1)
        assertEquals(30_000, puerta.restanteMs())
        // Durante el retardo no se comprueba nada, en silencio.
        assertNull(puerta.alIgual("1234"))
        reloj.pasan(29_999)
        assertNull(puerta.alIgual("1234"))
        reloj.pasan(1)
        assertEquals("1234", puerta.alIgual("1234"))
        puerta.terminar(abre = false)
        // Séptimo fallo: 60 s.
        assertEquals(60_000, puerta.restanteMs())
    }

    @Test
    fun unPinBuenoPoneLaCuentaACero() {
        fallar(5)
        assertEquals("1234", puerta.alIgual("1234"))
        puerta.terminar(abre = true)
        assertEquals(0, almacen.estado.fallos)
        fallar(5)
        assertEquals(0, puerta.restanteMs())
    }

    @Test
    fun elPinDePanicoNoCuentaComoFallo() {
        fallar(5)
        puerta.alIgual("9999")
        puerta.terminar(abre = false, panico = true)
        assertEquals(5, almacen.estado.fallos)
    }

    @Test
    fun adelantarElRelojDeParedNoSirve() {
        fallar(6)
        // Quien tiene el teléfono adelanta la hora un día: el monotónico manda.
        reloj.pared += 86_400_000L
        assertEquals(30_000, puerta.restanteMs())
        assertNull(puerta.alIgual("1234"))
        reloj.mono += 30_000
        assertEquals(0, puerta.restanteMs())
    }

    @Test
    fun reiniciarNoSirve() {
        // Ocho fallos (120 s), el último ahora mismo.
        almacen.estado = PuertaSecreta.Estado(8, reloj.pared, reloj.mono)
        // Reinicio: el monotónico vuelve a casi cero; han pasado 20 s de pared.
        reloj.mono = 5_000
        reloj.pared += 20_000
        // Por pared quedan 100 s; por monotónico, 115 s (solo cuenta lo encendido): gana el más largo.
        assertEquals(115_000, puerta.restanteMs())
    }

    @Test
    fun reiniciarYAdelantarLaHoraTampoco() {
        almacen.estado = PuertaSecreta.Estado(8, reloj.pared, reloj.mono)
        reloj.mono = 5_000
        reloj.pared += 86_400_000L
        assertEquals(115_000, puerta.restanteMs())
    }

    @Test
    fun atrasarLaHoraNoEncierraMasQueElPlazo() {
        fallar(6)
        reloj.pared -= 86_400_000L
        // Se ancla en «ahora»: como mucho el plazo entero, no un día.
        assertEquals(30_000, puerta.restanteMs())
        reloj.pasan(30_000)
        assertEquals(0, puerta.restanteMs())
    }

    @Test
    fun laCuentaSeParaEnElTope() {
        almacen.estado = PuertaSecreta.Estado(PuertaSecreta.TOPE_FALLOS, reloj.pared - 10_000_000, reloj.mono - 10_000_000)
        puerta.alIgual("1")
        puerta.terminar(abre = false)
        assertEquals(PuertaSecreta.TOPE_FALLOS, almacen.estado.fallos)
        assertEquals(3_600_000, puerta.restanteMs())
    }

    @Test
    fun unEstadoIlegibleNoAbreMas() {
        // Cuenta negativa o mayor que el tope: se trata como el tope (1 h), no como cero.
        almacen.estado = PuertaSecreta.Estado(-3, reloj.pared, reloj.mono)
        assertEquals(3_600_000, puerta.restanteMs())
        almacen.estado = PuertaSecreta.Estado(500, reloj.pared, reloj.mono)
        assertEquals(3_600_000, puerta.restanteMs())
        assertNull(puerta.alIgual("1234"))
    }

    @Test
    fun persistenteAunqueSeRecreeLaPuerta() {
        fallar(6)
        // La app se cierra y se abre: una puerta nueva sobre el mismo almacén.
        val otra = PuertaSecreta(almacen, reloj)
        assertTrue(otra.restanteMs() > 0)
        assertNull(otra.alIgual("1234"))
    }
}
