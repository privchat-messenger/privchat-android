package es.secureaudit.privchat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.PrivChatServices
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 2.24.1: la calculadora pasa a la pantalla de carga en cuanto el PIN se
 * confirma (la identidad abre con él), sin esperar a la base, las prekeys ni
 * Tor. El gancho de [PrivChatServices.create] tiene que llamarse con el PIN
 * bueno, una sola vez y ANTES de que `create` termine; y nunca con uno malo
 * (la calculadora seguiría «cargando» con un PIN que no abre).
 *
 * En un AVD desechable con `am instrument -e class` (nunca
 * `connectedAndroidTest`, nunca un teléfono real): borra el estado local.
 */
@RunWith(AndroidJUnit4::class)
class ConfirmarPinTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val pin = "2468"

    /** El singleton se queda con la instancia que cerramos; se vacía para la siguiente apertura. */
    private fun soltarSingleton() {
        AppServices.current()?.close()
        AppServices::class.java.getDeclaredField("services").apply { isAccessible = true }.set(AppServices, null)
    }

    @Before
    fun conPinPuesto() {
        AppServices.factoryReset(ctx)
        val s = AppServices.getOrCreate(ctx)
        s.enablePin(pin)
        soltarSingleton()
    }

    @After
    fun limpiar() {
        runCatching { soltarSingleton() }
        AppServices.factoryReset(ctx)
    }

    @Test
    fun conElPinBuenoAvisaUnaVezAntesDeTerminar() {
        val avisos = AtomicInteger()
        val cuando = AtomicLong()
        val inicio = System.nanoTime()
        val load = loadApp(ctx, pin) { avisos.incrementAndGet(); cuando.set(System.nanoTime()) }
        val fin = System.nanoTime()
        assertTrue("con el PIN bueno abre: $load", load is AppLoad.Ready)
        assertEquals("un aviso", 1, avisos.get())
        assertTrue("el aviso llega antes de que termine create", cuando.get() in inicio until fin)
        android.util.Log.i(
            "ConfirmarPin",
            "MEDIDA: aviso a ${(cuando.get() - inicio) / 1_000_000} ms, abierto a ${(fin - inicio) / 1_000_000} ms",
        )
        assertNotNull(AppServices.current())
    }

    @Test
    fun conUnPinMaloNoAvisa() {
        val avisos = AtomicInteger()
        val load = loadApp(ctx, "1357") { avisos.incrementAndGet() }
        assertTrue("con el PIN malo no abre: $load", load is AppLoad.Locked && load.wrongPin)
        assertEquals("ni un aviso", 0, avisos.get())
        // Y después el bueno sí.
        val bueno = loadApp(ctx, pin) { avisos.incrementAndGet() }
        assertTrue(bueno is AppLoad.Ready)
        assertEquals(1, avisos.get())
    }

    @Test
    fun unFalloDelAvisoNoImpideAbrir() {
        val load = loadApp(ctx, pin) { throw IllegalStateException("la pantalla se fue") }
        assertTrue("el aviso es de la pantalla: si falla, se abre igual: $load", load is AppLoad.Ready)
    }
}
