package es.secureaudit.privchat

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.disfraz.Disfraz
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 2.24.2, visto en el teléfono ROOT el 30-10-2026: tras quitar el PIN (y con
 * él el disfraz) el icono seguía siendo «Calculadora». El lanzador solo se
 * conmutaba en onStop, y el proceso murió con la app delante (un ANR en
 * Ajustes → Mapas), así que onStop no llegó nunca.
 *
 * Aquí se deja el teléfono como quedó el suyo (disfraz quitado en el fichero,
 * alias de la calculadora encendido y el de PrivChat apagado) y se comprueba
 * que se corrige desde el servicio con nadie mirando, que no se toca con una
 * pantalla a la vista ni durante un giro, y al abrir solo si la tarea no se
 * abrió con el icono que hay que apagar.
 */
@RunWith(AndroidJUnit4::class)
class DisfrazLanzadorTest {

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val pm get() = ctx.packageManager
    private val privchat = ComponentName(ctx.packageName, "es.secureaudit.privchat.MainActivity")
    private val calculadora = ComponentName(ctx.packageName, "es.secureaudit.privchat.Calculadora")

    private fun calculadoraEncendida() = pm.getComponentEnabledSetting(calculadora) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    private fun privchatApagado() = pm.getComponentEnabledSetting(privchat) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    /** El caso real: el fichero dice «sin disfraz» y el lanzador sigue en calculadora. */
    private fun comoElTelefonoRoot() {
        Disfraz.quitar(ctx)
        pm.setComponentEnabledSetting(calculadora, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        pm.setComponentEnabledSetting(privchat, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        Disfraz.olvidarVistaParaPruebas()
    }

    @Before fun antes() = comoElTelefonoRoot()

    @After fun despues() {
        Disfraz.quitar(ctx)
        pm.setComponentEnabledSetting(privchat, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
        pm.setComponentEnabledSetting(calculadora, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
        Disfraz.olvidarVistaParaPruebas()
    }

    @Test
    fun elServicioLoCorrigeSiNadieMira() {
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        assertEquals("el icono vuelve a PrivChat", false, calculadoraEncendida())
        assertEquals(false, privchatApagado())
    }

    @Test
    fun conLaAppALaVistaOGirandoNoSeToca() {
        Disfraz.alVerse()
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        assertEquals("con la pantalla delante no se toca (cerraría la tarea)", true, calculadoraEncendida())
        // Un giro: onStop con cambio de configuración y onStart de la nueva.
        Disfraz.alOcultarse(porCambioDeConfiguracion = true)
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        assertEquals("durante un giro tampoco", true, calculadoraEncendida())
        Disfraz.alVerse()
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        assertEquals(true, calculadoraEncendida())
        // Ahora sí sale de la vista.
        Disfraz.alOcultarse(porCambioDeConfiguracion = false)
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        assertEquals(false, calculadoraEncendida())
    }

    @Test
    fun alAbrirSoloSiNoSeAbrioConElIconoQueSeApaga() {
        // Abierta con el icono de la calculadora: apagarlo cerraría la tarea.
        Disfraz.aplicarLanzadorAlAbrir(ctx, calculadora.className, esRaiz = true)
        assertEquals("abierta con la calculadora, espera a onStop", true, calculadoraEncendida())
        // Abierta desde una notificación (la actividad por su nombre) pero sin ser la raíz: tampoco.
        Disfraz.aplicarLanzadorAlAbrir(ctx, "es.secureaudit.privchat.ActividadPrincipal", esRaiz = false)
        assertEquals(true, calculadoraEncendida())
        // Raíz y abierta por otro camino: se corrige ya.
        Disfraz.aplicarLanzadorAlAbrir(ctx, "es.secureaudit.privchat.ActividadPrincipal", esRaiz = true)
        assertEquals("se corrige al abrir", false, calculadoraEncendida())
        assertEquals(false, privchatApagado())
    }

    @Test
    fun conElDisfrazPuestoNoSeQuita() {
        // Lo contrario no se rompe: disfraz puesto y lanzador en calculadora, nada cambia.
        Disfraz.poner(ctx)
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        assertEquals(true, calculadoraEncendida())
        Disfraz.aplicarLanzadorAlAbrir(ctx, "es.secureaudit.privchat.ActividadPrincipal", esRaiz = true)
        assertEquals(true, calculadoraEncendida())
    }
}
