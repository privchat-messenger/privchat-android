package es.secureaudit.privchat

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.apariencia.Acento
import es.secureaudit.privchat.apariencia.Apariencia
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.disfraz.Disfraz
import es.secureaudit.privchat.disfraz.EsperaDelColor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * El lanzador cuando solo cambia el **color del icono** (21-11-2026,
 * docs/implementacion.md §4.147). `DisfrazLanzadorTest` pasa entera por el
 * camino del disfraz; esta pasa por el del color: no se conmuta con la app a
 * la vista, ni nada más irse (se espera), ni si la propia app abrió lo que la
 * tapa; y el borrado devuelve el verde en el acto.
 *
 * SOLO en un emulador desechable: apagar `.MainActivity` cierra la tarea de
 * la app que haya abierta, y una de las pruebas borra la identidad
 * (`AppServices.factoryReset`). Con la pantalla apagada o bloqueada se saltan
 * (no pueden pasar: la regla es justo no conmutar entonces).
 */
@RunWith(AndroidJUnit4::class)
class IconoLanzadorTest {

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val pm get() = ctx.packageManager
    private val alias = listOf("MainActivity", "IconoAzul", "IconoVioleta", "IconoRosa", "IconoAmbar", "Calculadora")

    private fun estado(nombre: String) =
        pm.getComponentEnabledSetting(ComponentName(ctx.packageName, "es.secureaudit.privchat.$nombre"))

    private fun deFabrica() {
        for (a in alias) {
            pm.setComponentEnabledSetting(
                ComponentName(ctx.packageName, "es.secureaudit.privchat.$a"),
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    private fun azulEncendido() = estado("IconoAzul") == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    private fun verdeApagado() = estado("MainActivity") == PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    private fun esperarLaGracia() = Thread.sleep(EsperaDelColor.GRACIA_MS + 1_500)

    private lateinit var aparienciaDeAntes: Apariencia
    private val disfraz get() = ctx.getSharedPreferences("privchat_disfraz", Context.MODE_PRIVATE)
    private var disfrazDeAntes: Map<String, *> = emptyMap<String, Any>()

    @Before
    fun antes() {
        val energia = ctx.getSystemService(PowerManager::class.java)
        val bloqueo = ctx.getSystemService(KeyguardManager::class.java)
        assumeTrue("pantalla encendida y sin bloqueo", energia.isInteractive && !bloqueo.isKeyguardLocked)
        aparienciaDeAntes = Preferences.apariencia(ctx)
        // El disfraz entero fuera (también «solo calculadora», que quitar() deja)
        // y lo que apuntase otra prueba; se devuelve en @After.
        disfrazDeAntes = HashMap(disfraz.all)
        disfraz.edit().clear().commit()
        deFabrica()
        Disfraz.olvidarVistaParaPruebas()
        Preferences.setApariencia(ctx, Apariencia(icono = Acento.AZUL))
    }

    @After
    fun despues() {
        Disfraz.olvidarVistaParaPruebas()
        if (!::aparienciaDeAntes.isInitialized) return
        Preferences.setApariencia(ctx, aparienciaDeAntes)
        deFabrica()
        val e = disfraz.edit().clear()
        for ((k, v) in disfrazDeAntes) when (v) {
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Long -> e.putLong(k, v)
            is String -> e.putString(k, v)
        }
        e.commit()
    }

    @Test
    fun conLaAppALaVistaNoSeToca() {
        Disfraz.alVerse()
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        esperarLaGracia()
        assertEquals("con la pantalla delante no se toca", false, azulEncendido())
        assertEquals(false, verdeApagado())
    }

    @Test
    fun alIrseEsperaYLuegoConmuta() {
        Disfraz.alVerse()
        Disfraz.alOcultarse(porCambioDeConfiguracion = false)
        Disfraz.alIrseAlFondo(ctx)
        assertEquals("nada más irse no se conmuta: se espera", false, azulEncendido())
        // El servicio, que pasa cada 30 s, tampoco se salta la espera.
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        assertEquals(false, azulEncendido())
        esperarLaGracia()
        assertEquals("pasada la espera, el icono azul", true, azulEncendido())
        assertEquals(true, verdeApagado())
        for (a in listOf("IconoVioleta", "IconoRosa", "IconoAmbar", "Calculadora")) {
            assertEquals(a, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, estado(a))
        }
    }

    @Test
    fun siLaAppAbrioLoQueLaTapaNoSeConmutaHastaQueSeVaDeVerdad() {
        Disfraz.alVerse()
        Disfraz.alAbrirOtraPantalla(ctx)
        Disfraz.alOcultarse(porCambioDeConfiguracion = false)
        Disfraz.alIrseAlFondo(ctx)
        esperarLaGracia()
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        assertEquals("con un selector que abrió la app delante, no", false, azulEncendido())
        assertEquals(false, verdeApagado())
        // Vuelve a la app y ahora sí se va.
        Disfraz.alVerse()
        Disfraz.alVolverAlFrente(ctx)
        Disfraz.alOcultarse(porCambioDeConfiguracion = false)
        Disfraz.alIrseAlFondo(ctx)
        esperarLaGracia()
        assertEquals(true, azulEncendido())
    }

    @Test
    fun deUnColorAlVerdeQuedaComoDeFabrica() {
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        assertEquals("sin pantallas en este proceso y con la pantalla en uso, se conmuta", true, azulEncendido())
        Preferences.setApariencia(ctx, Apariencia())
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        for (a in alias) assertEquals(a, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, estado(a))
    }

    @Test
    fun elBorradoBarreLaAparienciaYDevuelveElVerdeEnElActo() {
        Disfraz.aplicarLanzadorSiNadieMira(ctx)
        assertEquals(true, azulEncendido())
        // Restaurar una copia o importar una mudanza conservan la apariencia.
        AppServices.factoryReset(ctx, conservarApariencia = true)
        assertEquals(Acento.AZUL, Preferences.apariencia(ctx).icono)
        assertEquals(true, azulEncendido())
        // El pánico y «Borrar todo», no: con la app «delante» incluida.
        Disfraz.alVerse()
        AppServices.factoryReset(ctx)
        assertEquals(Apariencia(), Preferences.apariencia(ctx))
        for (a in alias) assertEquals(a, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, estado(a))
    }
}
