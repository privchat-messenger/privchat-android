package es.secureaudit.privchat

import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

/**
 * ¿Lleva FLAG_SECURE la ventana de un diálogo a pantalla entera? En la fase 2
 * del monedero, buscar la ventana con `(LocalView.current.parent as?
 * DialogWindowProvider)` (el patrón de `VisorUnaVez` y `VisorHistorias`) dejó
 * la ventana SIN la bandera (`dumpsys window` en el AVD), y la captura salía
 * entera. Esta prueba lo mira aislado, con las mismas propiedades que
 * `VisorUnaVez`, y lo compara con `securePolicy = SecureOn`.
 *
 * Resultado (01-11-2026, AVD API 35): el patrón viejo deja la ventana SIN
 * FLAG_SECURE; `securePolicy = SecureOn` la protege. Solo en un AVD desechable
 * con `am instrument -e class`.
 */
@RunWith(AndroidJUnit4::class)
class VentanaSeguraTest {

    @get:Rule
    val compose = createComposeRule()

    /** Las banderas de la ventana del diálogo, leídas desde dentro tras pintarse. */
    private fun banderas(propiedades: DialogProperties, conPatronViejo: Boolean): Int {
        val ventana = AtomicReference<android.view.Window?>()
        compose.setContent {
            Dialog(onDismissRequest = {}, properties = propiedades) {
                val vista = LocalView.current
                DisposableEffect(vista) {
                    if (conPatronViejo) {
                        (vista.parent as? DialogWindowProvider)?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                    var p: Any? = vista
                    while (p != null && p !is DialogWindowProvider) p = (p as? android.view.View)?.parent ?: (p as? android.view.ViewParent)?.parent
                    ventana.set((p as? DialogWindowProvider)?.window)
                    onDispose { }
                }
                Box(Modifier.fillMaxSize()) { Text("prueba") }
            }
        }
        compose.waitForIdle()
        val v = ventana.get() ?: error("no se encontró la ventana del diálogo")
        return v.attributes.flags
    }

    @Test
    fun elPatronDeVisorUnaVez() {
        val f = banderas(DialogProperties(usePlatformDefaultWidth = false), conPatronViejo = true)
        val segura = f and WindowManager.LayoutParams.FLAG_SECURE != 0
        // Medido el 01-11-2026 (API 35): NO la protege. Si un día lo hiciera,
        // esta prueba avisa de que el comentario de arriba ya no es verdad.
        assertTrue("el patrón de VisorUnaVez ahora SÍ protege: revisar", !segura)
    }

    @Test
    fun conSecurePolicy() {
        val f = banderas(DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn), conPatronViejo = false)
        assertTrue("securePolicy = SecureOn: la ventana lleva FLAG_SECURE", f and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }
}
