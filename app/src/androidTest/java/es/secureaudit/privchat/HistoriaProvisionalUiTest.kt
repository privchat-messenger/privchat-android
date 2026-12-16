package es.secureaudit.privchat

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.chat.clipProvisional
import es.secureaudit.privchat.chat.nuevoIdDeMensaje
import es.secureaudit.privchat.ui.HistoriasProvisionales
import es.secureaudit.privchat.ui.MisHistoriasScreen
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 2.24.1, la construcción del fallo 114 en las historias: al pulsar
 * «Publicar» la historia sale en «Mis historias» al momento, sin fichero
 * todavía (sin fotograma, sin entrega), y se va si la publicación termina
 * sin fila (falla) o la sustituye la guardada.
 */
@RunWith(AndroidJUnit4::class)
class HistoriaProvisionalUiTest {

    @get:Rule
    val regla = createComposeRule()

    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    @After
    fun limpiar() = HistoriasProvisionales.clips.clear()

    @Test
    fun laProvisionalSePintaAlMomentoYSeVaAlQuitarla() {
        val id = nuevoIdDeMensaje()
        regla.setContent {
            MaterialTheme {
                MisHistoriasScreen(
                    clips = HistoriasProvisionales.conLasMias(emptyList()),
                    cargar = { null },
                    onPublicar = {}, onVer = {}, onQuitar = {}, onGuardarFuera = {}, onBack = {},
                )
            }
        }
        regla.onNodeWithText(ctx.getString(R.string.historias_vacio_mias)).assertExists()
        regla.runOnIdle { HistoriasProvisionales.clips.add(clipProvisional(id, "a".repeat(32), "recién publicada", System.currentTimeMillis())) }
        regla.onNodeWithText("recién publicada").assertExists()
        regla.onNodeWithText(ctx.getString(R.string.historias_vacio_mias)).assertDoesNotExist()
        regla.runOnIdle { HistoriasProvisionales.quitar(id) }
        regla.onNodeWithText("recién publicada").assertDoesNotExist()
        regla.onNodeWithText(ctx.getString(R.string.historias_vacio_mias)).assertExists()
    }
}
