package es.secureaudit.privchat

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.disfraz.Disfraz
import es.secureaudit.privchat.ui.TarjetaDisfraz
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Lo que ve la persona al poner el disfraz (docs/diagnostico-fluidez-calculadora.md
 * §2.2 y §7.10, 2.24.0): tras «Disfrazar», la tarjeta pasa a «Activado» con
 * su línea de estado (P4) y sale el diálogo «Disfraz puesto»; «Probarlo
 * ahora» pide el bloqueo en caliente **sin tocar el alias** del lanzador; y
 * activar pone la cuenta del retardo a cero.
 *
 * La tarjeta recibe un `comprobarPin` de mentira: en la prueba no hay
 * servicios abiertos. Solo en el AVD desechable (`am instrument`), nunca en
 * los emparejados ni con `connectedAndroidTest`. Deja el fichero del disfraz
 * como lo encontró.
 */
@RunWith(AndroidJUnit4::class)
class DisfrazPuestoTest {

    @get:Rule
    val regla = createComposeRule()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("privchat_disfraz", Context.MODE_PRIVATE)
    private var antes: Map<String, *> = emptyMap<String, Any>()

    private fun texto(id: Int, vararg args: Any) = context.getString(id, *args)

    @Before
    fun guardar() {
        antes = prefs.all.toMap()
        prefs.edit().clear().commit()
    }

    @After
    fun restaurar() {
        val e = prefs.edit().clear()
        for ((k, v) in antes) {
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is String -> e.putString(k, v)
            }
        }
        e.commit()
        Disfraz.iniciar(context)
    }

    private fun aliasCalculadora(): Int =
        context.packageManager.getComponentEnabledSetting(ComponentName(context.packageName, "es.secureaudit.privchat.Calculadora"))

    @Test
    fun trasDisfrazarSaleElDialogoLaTarjetaCambiaYProbarloAhoraNoTocaElAlias() {
        // Un retardo heredado de un disfraz anterior: seis fallos hace un instante.
        prefs.edit()
            .putBoolean("puesto", false)
            .putInt("fallos", 6)
            .putLong("fallo_pared_ms", System.currentTimeMillis())
            .putLong("fallo_mono_ms", android.os.SystemClock.elapsedRealtime())
            .commit()
        Disfraz.iniciar(context)
        val aliasAntes = aliasCalculadora()
        var pedidos = 0
        regla.setContent {
            MaterialTheme {
                TarjetaDisfraz(
                    pinEnabled = true,
                    panicPinEnabled = true,
                    screenSecurity = true,
                    onSetPanicPin = {},
                    onSetScreenSecurity = {},
                    comprobarPin = { it == "4321" },
                    onProbar = { pedidos++ },
                )
            }
        }
        regla.onNodeWithText(texto(R.string.disabled)).assertIsDisplayed()
        regla.onNode(isToggleable()).performClick()
        regla.onNodeWithText(texto(R.string.disfraz_hoja_titulo)).assertIsDisplayed()
        // El apartado nuevo «Si te equivocas de PIN» está en la hoja.
        regla.onNodeWithText(texto(R.string.disfraz_hoja_equivocas_titulo)).assertExists()
        regla.onNode(hasSetTextAction()).performTextInput("4321")
        regla.onNodeWithText(texto(R.string.disfraz_disfrazar)).performClick()
        regla.waitUntil(10_000) {
            regla.onAllNodes(androidx.compose.ui.test.hasText(texto(R.string.disfraz_puesto_titulo))).fetchSemanticsNodes().isNotEmpty()
        }
        // El fichero dice puesto y la cuenta del retardo se ha ido con la activación.
        assertTrue(prefs.getBoolean("puesto", false))
        assertFalse("activar pone la cuenta a cero", prefs.contains("fallos"))
        // La tarjeta ya dice «Activado» con su línea de estado (P4).
        regla.onNodeWithText(texto(R.string.enabled)).assertExists()
        regla.onNodeWithText(texto(R.string.disfraz_estado_intentos, 0)).assertExists()
        // Sin retardo en marcha se ofrece «Probarlo ahora»; al pulsarlo se
        // pide el bloqueo y el alias del lanzador sigue como estaba.
        regla.onNodeWithText(texto(R.string.disfraz_probar_ahora)).performClick()
        regla.waitForIdle()
        assertEquals("un toque, una petición de bloqueo", 1, pedidos)
        regla.onNodeWithText(texto(R.string.disfraz_puesto_titulo)).assertDoesNotExist()
        assertEquals("«Probarlo ahora» no toca el alias", aliasAntes, aliasCalculadora())
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, aliasAntes)
    }
}
