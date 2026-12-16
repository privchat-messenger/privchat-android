package es.secureaudit.privchat

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.chat.AttachmentUi
import es.secureaudit.privchat.chat.ClipUi
import es.secureaudit.privchat.chat.HistoriasAutorUi
import es.secureaudit.privchat.ui.VisorHistorias
import es.secureaudit.privchat.ui.VisorUnaVez
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * La foto de un solo uso y las historias se ven SIN capturas
 * (docs/diseno-foto-un-solo-uso.md §4, docs/diseno-reels.md): se pintan los
 * visores de verdad y se mira en `dumpsys window` que la ventana de su diálogo
 * lleve FLAG_SECURE. Hasta el 01-11-2026 no la llevaban (`VentanaSeguraTest`).
 *
 * Solo en un AVD desechable con `am instrument -e class`.
 */
@RunWith(AndroidJUnit4::class)
class VisoresSegurosTest {

    @get:Rule
    val compose = createComposeRule()

    private val paquete = InstrumentationRegistry.getInstrumentation().targetContext.packageName

    /** ¿Alguna ventana de diálogo de esta app (tipo APPLICATION) lleva SECURE? */
    private fun hayVentanaSegura(): Boolean {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("dumpsys window windows")
        val texto = android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().readText()
        var deLaApp = false
        var dialogo = false
        for (l in texto.lines()) {
            val t = l.trim()
            if (t.startsWith("Window #")) { deLaApp = t.contains(paquete); dialogo = false }
            if (deLaApp && t.contains("ty=APPLICATION") && !t.contains("ty=APPLICATION_")) dialogo = true
            if (deLaApp && dialogo && t.startsWith("fl=") && t.contains("SECURE")) return true
        }
        return false
    }

    private fun espera(): Boolean {
        repeat(20) {
            compose.waitForIdle()
            if (hayVentanaSegura()) return true
            Thread.sleep(250)
        }
        return false
    }

    @Test
    fun laFotoDeUnSoloUsoNoSePuedeCapturar() {
        compose.setContent {
            VisorUnaVez(AttachmentUi(id = "a", name = "foto.jpg", sizeBytes = 10, unaVez = true), cargar = { null }, onCerrar = {})
        }
        assertTrue("la ventana de VisorUnaVez lleva FLAG_SECURE", espera())
    }

    @Test
    fun lasHistoriasNoSePuedenCapturar() {
        val clip = ClipUi(
            id = "c", reelId = "r", indice = 0, publicadoEn = 0, caducaEn = Long.MAX_VALUE, pie = "",
            visto = false, propio = false, autorPeerId = "p", hora = "12:00",
        )
        compose.setContent {
            VisorHistorias(
                historias = listOf(HistoriasAutorUi("p", "Ana", null, listOf(clip), sinVer = true)),
                inicial = 0, cargar = { null }, onVisto = {}, onResponder = { _, _ -> },
                onReaccionar = { _, _, _ -> }, onOcultar = {}, onCerrar = {},
            )
        }
        assertTrue("la ventana de VisorHistorias lleva FLAG_SECURE", espera())
    }
}
