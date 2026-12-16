package es.secureaudit.privchat.disfraz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cuándo la calculadora pide comprobar el PIN y cuándo no
 * (docs/diseno-calculadora.md §5.2 y §10.1): solo con un número suelto de 4
 * cifras o más, tecleado a mano, sin operador pendiente, seguido de «=». Lo
 * que se compara es la tira de teclas, no el número.
 */
class SecuenciaSecretaTest {

    private fun candidata(teclas: String): String? = Calculadora().teclear(teclas).candidata

    @Test
    fun pinSueltoYIgual() {
        assertEquals("1234", candidata("1234="))
        assertEquals("98765432", candidata("98765432="))
    }

    @Test
    fun pinConCerosDelante() {
        // La pantalla enseña 42; la tira es 0042, que es lo que se compara.
        assertEquals("0042", candidata("0042="))
        assertEquals("0000", candidata("0000="))
    }

    @Test
    fun menosDeCuatroCifrasNoSeComprueba() {
        assertNull(candidata("123="))
        assertNull(candidata("1="))
        assertNull(candidata("="))
    }

    @Test
    fun conOperadorPendienteNoSeComprueba() {
        // «7 + 1234 =» es una cuenta: calcula 1241 y no comprueba nada.
        val c = Calculadora()
        assertNull(c.teclear("7+1234=").candidata)
        assertEquals("1241", c.pantalla())
        assertNull(candidata("1234+="))
        assertNull(candidata("1234*"))
    }

    @Test
    fun trasUnResultadoUnNumeroNuevoSiCuenta() {
        // 2 + 3 = 5, y luego 1234 = : el número suelto es nuevo, sin nada pendiente.
        assertEquals("1234", candidata("2+3=1234="))
    }

    @Test
    fun signoPorcentajeOComaLaInvalidan() {
        assertNull(candidata("1234s="))
        assertNull(candidata("1234ss="))
        assertNull(candidata("1234%="))
        assertNull(candidata("12,34="))
        assertNull(candidata("1234,="))
    }

    @Test
    fun elRetrocesoQuitaDeLaTira() {
        assertEquals("1234", candidata("12345<="))
        assertNull(candidata("1234<="))
    }

    @Test
    fun unSegundoIgualSobreElResultadoNoVuelveAComprobar() {
        val c = Calculadora()
        assertEquals("1234", c.teclear("1234=").candidata)
        assertNull(c.teclear("=").candidata)
    }

    @Test
    fun laPuertaIgnoraElSegundoIgualMientrasComprueba() {
        val almacen = AlmacenEnMemoria()
        val puerta = PuertaSecreta(almacen, RelojFalso())
        assertEquals("1234", puerta.alIgual("1234"))
        assertTrue(puerta.comprobando)
        // Un niño que aporrea «=» mientras Argon2id trabaja: no se encola.
        assertNull(puerta.alIgual("1234"))
        assertNull(puerta.alIgual("5678"))
        puerta.terminar(abre = false)
        assertEquals("5678", puerta.alIgual("5678"))
    }

    @Test
    fun sinCandidataLaPuertaNoHaceNada() {
        val puerta = PuertaSecreta(AlmacenEnMemoria(), RelojFalso())
        assertNull(puerta.alIgual(null))
    }
}

/** Para las pruebas: la cuenta del retardo en memoria. */
internal class AlmacenEnMemoria(var estado: PuertaSecreta.Estado = PuertaSecreta.Estado()) : PuertaSecreta.Almacen {
    override fun leer() = estado
    override fun escribir(estado: PuertaSecreta.Estado) {
        this.estado = estado
    }
}

/** Dos relojes que se mueven a mano. */
internal class RelojFalso(var pared: Long = 1_800_000_000_000L, var mono: Long = 3_600_000L) : PuertaSecreta.Reloj {
    override fun paredMs() = pared
    override fun monotonicoMs() = mono
    fun pasan(ms: Long) {
        pared += ms
        mono += ms
    }
}
