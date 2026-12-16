package es.secureaudit.privchat.disfraz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Diagnóstico de la incidencia 2 del anexo de la 2.24.0
 * (docs/prompt-anexo-fluidez-y-calculadora.md, «la calculadora no se
 * activa», lectura B; docs/diagnostico-fluidez-calculadora.md). Pruebas
 * **de medida**: dicen qué hace hoy la puerta con el uso real de una
 * calculadora y qué debería hacer. Las que describen lo que DEBE pasar y
 * hoy salen rojas lo dicen en su nombre y en su comentario; no se tocan
 * para ponerlas en verde, se arregla el código en la 2.24.0.
 *
 * Reloj y almacén de mentira, como en `RetardoCalculadoraTest`.
 */
class DiagnosticoCalculadoraTest {

    private val almacen = AlmacenEnMemoria()
    private val reloj = RelojFalso()
    private val puerta = PuertaSecreta(almacen, reloj)

    /** Teclea [teclas] en una calculadora nueva y pasa cada «=» por la puerta, como hace `CalculadoraScreen`. */
    private fun sesion(vararg cuentas: String, pin: String = "4321") {
        val calc = Calculadora()
        for (cuenta in cuentas) {
            for (c in cuenta) {
                val r = calc.teclear(c.toString())
                if (c == '=') {
                    val candidata = puerta.alIgual(r.candidata) ?: continue
                    puerta.terminar(abre = candidata == pin)
                }
            }
        }
    }

    /**
     * Una tarde de cuentas de verdad (sumas, porcentajes, cadenas, un
     * resultado de cuatro cifras seguido de «=» otra vez, retrocesos) no
     * gasta ni un intento: solo un número suelto de 4+ cifras tecleado a mano
     * y seguido de «=» pasa por la puerta. Verde hoy: es la propiedad de
     * §5.2 del diseño y conviene tenerla medida con un uso realista, no solo
     * con casos sueltos.
     */
    @Test
    fun unaTardeDeCuentasNoGastaNingunIntento() {
        sesion(
            "1250+3499=", "=", "=",            // suma de 4 cifras y «=» repetido sobre el resultado
            "12345×3=", "99999÷7=",            // cadenas con números de 5 cifras
            "2500%=", "1500+10%=",             // porcentajes
            "4321+0=",                         // el PIN dentro de una cuenta: no es un número suelto
            "7777C", "8888<=",                 // borrado total y retroceso antes de «=»
            "1234,5=", "0,1234=",              // con coma: no es una tira de cifras
            "−1234=",                          // con signo
        )
        assertEquals("ninguna cuenta real debe contar como intento", 0, almacen.estado.fallos)
        assertEquals(0, puerta.restanteMs())
    }

    /**
     * Lo que SÍ gasta hoy, medido: un número suelto de 4+ cifras y «=», que
     * en una calculadora normal es «fijar» un número (2500 =). Seis de esos
     * que no sean el PIN y la puerta calla 30 s; dentro de ese plazo **el PIN
     * bueno no abre y no se dice nada**. Es el comportamiento de D.1 tal
     * cual, verde hoy; está aquí para que el informe tenga la cifra: seis
     * «=» sobre números sueltos bastan, y son el gesto más común de quien
     * prueba la calculadora por primera vez.
     */
    @Test
    fun seisNumerosSueltosQueNoSonElPinCallanLaPuertaTreintaSegundosSinAvisar() {
        sesion("2500=", "1000=", "1500=", "3000=", "4500=")
        assertEquals(5, almacen.estado.fallos)
        assertEquals("los cinco primeros son libres", 0, puerta.restanteMs())
        sesion("6000=")
        assertEquals(6, almacen.estado.fallos)
        assertEquals(30_000, puerta.restanteMs())
        // El PIN bueno, 10 s después: la puerta ni lo mira.
        reloj.pasan(10_000)
        assertNull("durante el retardo el PIN bueno no se comprueba", puerta.alIgual("4321"))
        reloj.pasan(20_000)
        assertNotNull(puerta.alIgual("4321"))
        puerta.terminar(abre = true)
        assertEquals("el PIN bueno pone la cuenta a cero", 0, almacen.estado.fallos)
    }

    /**
     * P1 (2.24.0, aprobada el 28-10): repetir la MISMA tira equivocada
     * seguida no es un intento nuevo de adivinar (quien adivina cambia de
     * número; quien repite es la persona que teclea su PIN con un dedo
     * torpe, o que fija el mismo número dos veces). No cuesta nada en
     * seguridad: una tira que ya falló no da información nueva, y además se
     * ahorra la derivación de Argon2id. Hasta la 2.23.1 cada repetición
     * contaba un fallo y derivaba otra vez.
     */
    @Test
    fun repetirLaMismaTiraEquivocadaSeguidaNoDeberiaGastarOtroIntento() {
        sesion("2500=", "2500=", "2500=", "2500=", "2500=", "2500=")
        assertEquals("seis veces el mismo número suelto deben contar como UN fallo", 1, almacen.estado.fallos)
        assertEquals(0, puerta.restanteMs())
    }

    /**
     * P1 solo perdona la repetición INMEDIATA: una tira distinta vuelve a
     * contar, y la misma tira después de otra también. Así el que adivina
     * no gana nada: cada número nuevo le cuesta un intento.
     */
    @Test
    fun soloLaRepeticionInmediataNoCuenta() {
        sesion("2500=", "2500=", "1000=", "2500=")
        assertEquals("2500, 1000 y otra vez 2500: tres fallos", 3, almacen.estado.fallos)
    }

    /**
     * P1 no deriva: la tira repetida no pasa por la puerta (`alIgual` devuelve
     * null), así que no hay Argon2id ni `terminar`; la cuenta y el plazo se
     * quedan como estaban, y el PIN bueno después sigue abriendo.
     */
    @Test
    fun laTiraRepetidaNoPasaPorLaPuerta() {
        assertNotNull(puerta.alIgual("2500"))
        puerta.terminar(abre = false)
        assertNull("la misma tira seguida no se comprueba", puerta.alIgual("2500"))
        assertEquals(1, almacen.estado.fallos)
        assertNotNull("el PIN bueno sí pasa", puerta.alIgual("4321"))
        puerta.terminar(abre = true)
        assertEquals(0, almacen.estado.fallos)
        // Tras abrir, la memoria de la tira fallida se olvida: 2500 vuelve a contar.
        assertNotNull(puerta.alIgual("2500"))
    }

    /**
     * P2 (fallo 124, §7.9): con la identidad abierta y la base ilegible el
     * PIN era el bueno. Para la puerta eso ABRE (hacia la pantalla del
     * estado roto) y no cuenta como fallo; solo «PIN incorrecto» cuenta.
     */
    @Test
    fun laBaseIlegibleAbreYNoCuentaComoFallo() {
        assertTrue(es.secureaudit.privchat.ui.abreConLaCarga(es.secureaudit.privchat.AppLoad.BaseIlegible(conPin = true)))
        assertTrue(es.secureaudit.privchat.ui.abreConLaCarga(es.secureaudit.privchat.AppLoad.Unavailable("x")))
        assertTrue(es.secureaudit.privchat.ui.abreConLaCarga(es.secureaudit.privchat.AppLoad.MigracionPendiente))
        assertFalse(es.secureaudit.privchat.ui.abreConLaCarga(es.secureaudit.privchat.AppLoad.Locked(wrongPin = true)))
        assertFalse(es.secureaudit.privchat.ui.abreConLaCarga(es.secureaudit.privchat.AppLoad.Locked(wrongPin = false)))
    }

    /**
     * «Probarlo ahora» (§7.10): solo cuando la puerta comprueba. Con un
     * retardo en marcha no se ofrece, para no dejar a la persona ante una
     * calculadora muda con la app que acababa de tener abierta.
     */
    @Test
    fun probarAhoraSoloSinRetardoEnMarcha() {
        assertTrue(es.secureaudit.privchat.ui.ofreceProbarAhora(puerta))
        sesion("1000=", "2000=", "3000=", "5000=", "6000=", "7000=")
        assertEquals(30_000, puerta.restanteMs())
        assertFalse(es.secureaudit.privchat.ui.ofreceProbarAhora(puerta))
        reloj.pasan(30_000)
        assertTrue(es.secureaudit.privchat.ui.ofreceProbarAhora(puerta))
    }
}
