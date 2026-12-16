package es.secureaudit.privchat

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.ui.ConfirmarSinPin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

/**
 * Confirmar en el monedero (ver la semilla, borrar, enviar): lo confirmado tiene
 * que llegar a terminar aunque el diálogo se cierre (docs/diseno-monedero-monero.md
 * §18). Las pruebas del servicio no pasan por este diálogo, y en la app real
 * ver la semilla no hacía nada.
 */
@RunWith(AndroidJUnit4::class)
class ConfirmacionMonederoTest {

    @get:Rule
    val compose = createComposeRule()

    private val confirmar = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.monedero_confirmar)

    /** Una acción que, como traer la semilla o emitir, se suspende antes de terminar. */
    private val fin = AtomicReference("sin empezar")
    private val accion: suspend () -> Unit = {
        fin.set("empezada")
        withContext(Dispatchers.IO) { Thread.sleep(300) }
        fin.set("terminada")
    }

    private fun pulsarYEsperar(): String {
        compose.onNodeWithText(confirmar).performClick()
        compose.waitForIdle()
        Thread.sleep(1500)
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        return fin.get()
    }

    @Test
    fun loConfirmadoTerminaAunqueSeCierreElDialogo() {
        compose.setContent {
            val pantalla = rememberCoroutineScope()
            var abierto by remember { mutableStateOf(true) }
            if (abierto) ConfirmarSinPin("¿Seguro?", pantalla, { abierto = false }, accion)
        }
        assertEquals("terminada", pulsarYEsperar())
    }

    /** El patrón que había: el ámbito del propio diálogo muere al cerrarlo y se lleva la acción. */
    @Test
    fun conElAmbitoDelDialogoSeCortaAMedias() {
        compose.setContent {
            var abierto by remember { mutableStateOf(true) }
            if (abierto) DialogoConSuAmbito { abierto = false }
        }
        assertEquals("empezada", pulsarYEsperar())
    }

    @Composable
    private fun DialogoConSuAmbito(onDismiss: () -> Unit) {
        val suyo = rememberCoroutineScope()
        AlertDialog(
            onDismissRequest = onDismiss,
            text = { Text("¿Seguro?") },
            confirmButton = { TextButton(onClick = { onDismiss(); suyo.launch { accion() } }) { Text(confirmar) } },
        )
    }
}
