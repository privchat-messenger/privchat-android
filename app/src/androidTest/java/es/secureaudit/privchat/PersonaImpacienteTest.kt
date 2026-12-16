package es.secureaudit.privchat

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.ui.SetPinDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * La prueba de la persona impaciente (fallo 124, regla §4.2): pulsar
 * «Activar» dos y cuatro veces seguidas es UN solo `enablePin`. El diálogo
 * no se cierra, el botón se bloquea al primer toque y se queda «Poniendo el
 * PIN…» hasta que la operación termina.
 */
@RunWith(AndroidJUnit4::class)
class PersonaImpacienteTest {

    @get:Rule
    val regla = createComposeRule()

    private fun texto(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Test
    fun cuatroToquesEnActivarSonUnSoloEnablePin() {
        var confirmaciones = 0
        var cerrado = 0
        regla.setContent {
            MaterialTheme {
                SetPinDialog(onDismiss = { cerrado++ }, onConfirm = { confirmaciones++ })
            }
        }
        regla.onNodeWithText(texto(R.string.pin_understood)).performClick()
        val campos = regla.onAllNodes(hasSetTextAction())
        campos[0].performTextInput("2468")
        campos[1].performTextInput("2468")
        val activar = regla.onNodeWithText(texto(R.string.pin_enable))
        repeat(4) { runCatching { activar.performClick() } }
        regla.waitForIdle()
        assertEquals("cuatro toques, un solo enablePin", 1, confirmaciones)
        assertEquals("el dialogo no se cierra solo", 0, cerrado)
        activar.assertIsNotEnabled()
        regla.onNodeWithText(texto(R.string.claves_poniendo)).assertExists()
    }
}
