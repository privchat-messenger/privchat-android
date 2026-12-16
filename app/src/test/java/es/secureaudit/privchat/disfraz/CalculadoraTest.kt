package es.secureaudit.privchat.disfraz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La calculadora del disfraz (docs/diseno-calculadora.md §5.1 y §10.1): tiene
 * que calcular como cualquier calculadora básica, porque quien teclea
 * «7 + 3 =» y no ve «10» ya sabe lo que es.
 */
class CalculadoraTest {

    private fun resultado(teclas: String, separador: Char = ','): String =
        Calculadora().apply { teclear(teclas) }.pantalla(separador)

    @Test
    fun lasCuatroOperaciones() {
        assertEquals("10", resultado("7+3="))
        assertEquals("4", resultado("7-3="))
        assertEquals("21", resultado("7*3="))
        assertEquals("2,5", resultado("5/2="))
        assertEquals("-4", resultado("3-7="))
    }

    @Test
    fun encadenadaSinPrecedencia() {
        // Pregunta 4: encadenada, como las básicas de Samsung y del AOSP.
        assertEquals("20", resultado("2+3*4="))
        assertEquals("2", resultado("10-4/3="))
        // El operador intermedio ya enseña lo acumulado.
        val c = Calculadora()
        c.teclear("2+3*")
        assertEquals("5", c.pantalla())
        assertEquals("5 ×", c.expresion())
    }

    @Test
    fun dosOperadoresSeguidosElSegundoSustituye() {
        assertEquals("6", resultado("2+*3="))
    }

    @Test
    fun seguirDesdeUnResultado() {
        assertEquals("15", resultado("2+3=*3="))
        // Una cifra tras el resultado empieza un número nuevo.
        assertEquals("9", resultado("2+3=4+5="))
    }

    @Test
    fun porcentaje() {
        assertEquals("0,5", resultado("50%"))
        assertEquals("55", resultado("50+10%="))
        assertEquals("45", resultado("50-10%="))
        assertEquals("5", resultado("50*10%="))
    }

    @Test
    fun cambioDeSigno() {
        assertEquals("-5", resultado("5s"))
        assertEquals("5", resultado("5ss"))
        assertEquals("-2", resultado("5s+3="))
        assertEquals("-8", resultado("5+3=s"))
    }

    @Test
    fun decimalesConComaYConPunto() {
        assertEquals("3,5", resultado("1,5+2="))
        assertEquals("3.5", resultado("1.5+2=", '.'))
        // Mientras se teclea, lo tecleado tal cual (la coma de cola incluida).
        assertEquals("3,", resultado("3,"))
        assertEquals("0,5", resultado(",5"))
        // Una segunda coma no hace nada.
        assertEquals("1,25", resultado("1,2,5"))
        // 1/3 con 12 cifras significativas.
        assertEquals("0,333333333333", resultado("1/3="))
    }

    @Test
    fun dividirPorCeroEsErrorYCLoLimpia() {
        val c = Calculadora()
        c.teclear("5/0=")
        assertTrue(c.error)
        c.teclear("C")
        assertFalse(c.error)
        assertEquals("0", c.pantalla())
        // Una cifra tras el error empieza de nuevo.
        c.teclear("5/0=7+1=")
        assertEquals("8", c.pantalla())
    }

    @Test
    fun quinceCifrasYNotacionCientifica() {
        val c = Calculadora()
        c.teclear("1234567890123456789")
        // Se para en 15 cifras tecleadas.
        assertEquals("123456789012345", c.pantalla())
        assertEquals("1,2345E+15", resultado("12345*100000000000="))
        assertEquals("999999999999", resultado("999999999999="))
        assertEquals("1E+12", resultado("999999999999+1="))
        assertEquals("1E-10", resultado("1/10000000000="))
    }

    @Test
    fun retrocesoYBorrarTodo() {
        assertEquals("12", resultado("123<"))
        assertEquals("0", resultado("1<"))
        assertEquals("0", resultado("12+3C"))
        assertEquals("19", resultado("12+3<7="))
    }

    @Test
    fun ceroDelanteSeVeSinCerosPeroLaTiraLosGuarda() {
        val c = Calculadora()
        c.teclear("0042")
        assertEquals("42", c.pantalla())
        assertEquals("0042", c.teclear("=").candidata)
        assertEquals("42", c.pantalla())
    }
}
