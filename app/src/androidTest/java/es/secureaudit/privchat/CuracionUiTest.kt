package es.secureaudit.privchat

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.CuracionUi
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.ui.ChatScreen
import es.secureaudit.privchat.ui.ResultadoArreglar
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lo que ve la persona de la recuperación invisible (2.24.0,
 * docs/diseno-recuperacion-invisible.md §6), con estados de curación falsos
 * y un motor que solo cuenta. Cada T con su texto (sacado de los recursos,
 * nunca literal) y su condición; y la persona impaciente: cuatro toques en
 * «Arreglar» son UNA llamada al motor (fallo 124, regla 2).
 */
@RunWith(AndroidJUnit4::class)
class CuracionUiTest {

    @get:Rule
    val regla = createComposeRule()

    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun texto(id: Int, vararg args: Any) = ctx.getString(id, *args)

    private val ahora = System.currentTimeMillis() / 1000.0

    private fun contacto(curacion: CuracionUi?, pending: Boolean = false, puedoRehacer: Boolean = true) = ContactUi(
        peerId = "a".repeat(32), name = "Olga", address = null, verified = true,
        fingerprint = "", lastMessage = null, pending = pending, ephemeralTtl = null,
        viaInvitation = null, usedTheirInvitation = false, curacion = curacion, puedoRehacerSesion = puedoRehacer,
    )

    private fun mensaje(id: Char, creado: Double) = MessageUi(
        id = id.toString().repeat(32), outgoing = false, body = "mensaje $id", attachment = null,
        state = MessageState.ACKED, attemptCount = 0, createdAt = creado, time = "00:00",
    )

    private fun pintar(contact: ContactUi, mensajes: List<MessageUi> = emptyList(), arreglar: () -> ResultadoArreglar = { ResultadoArreglar.EN_MARCHA }) {
        regla.setContent {
            MaterialTheme {
                ChatScreen(
                    contact = contact,
                    messages = mensajes,
                    onSend = { _, _, _, _ -> },
                    onAttachFile = {}, onAttachGallery = {}, onAttachCamera = {}, onAttachVideo = {},
                    onSendVoiceNote = { _, _ -> }, cargarAdjunto = { null }, onOpenAttachment = {},
                    onOpenLink = {}, onBack = {}, onSetVerified = {}, onVerifyInPerson = {}, onRename = {},
                    onSetEphemeral = {}, onRetry = {}, onDelete = {},
                    arreglarConversacion = arreglar,
                )
            }
        }
    }

    @Test
    fun mientrasSeCuraNoSeVeNada() {
        pintar(contacto(CuracionUi(CuracionUi.ESTADO_RESTABLECIENDO, desde = ahora - 60, apretones = 1)))
        regla.onNodeWithTag("curacion_t2").assertDoesNotExist()
        regla.onNodeWithTag("curacion_t4").assertDoesNotExist()
        regla.onNodeWithTag("curacion_t1").assertDoesNotExist()
        regla.onNodeWithText(texto(R.string.curacion_banda, "Olga")).assertDoesNotExist()
    }

    @Test
    fun t2SinCuraConSusDosBotonesYT3SinPaquete() {
        pintar(contacto(CuracionUi(CuracionUi.ESTADO_SIN_CURA, desde = ahora - 90_000, apretones = 2), puedoRehacer = false))
        regla.onNodeWithText(texto(R.string.curacion_banda, "Olga")).assertExists()
        regla.onNodeWithText(texto(R.string.curacion_sin_paquete)).assertExists()
        regla.onNodeWithText(texto(R.string.curacion_arreglar_ahora)).assertExists()
        regla.onNodeWithText(texto(R.string.curacion_abrir_invitacion)).assertExists()
    }

    @Test
    fun t2ConPaqueteYSinApretonGastadoNoLlevaT3() {
        pintar(contacto(CuracionUi(CuracionUi.ESTADO_SIN_CURA, desde = ahora - 90_000, apretones = 0), puedoRehacer = true))
        regla.onNodeWithText(texto(R.string.curacion_banda, "Olga")).assertExists()
        regla.onNodeWithTag("curacion_t3").assertDoesNotExist()
    }

    /** 2.24.1: con paquete «con margen» por fecha pero un apretón ya gastado con él y sin cura, T3 también. */
    @Test
    fun t2ConPaqueteYUnApretonGastadoLlevaT3() {
        pintar(contacto(CuracionUi(CuracionUi.ESTADO_SIN_CURA, desde = ahora - 90_000, apretones = 1), puedoRehacer = true))
        regla.onNodeWithText(texto(R.string.curacion_banda, "Olga")).assertExists()
        regla.onNodeWithText(texto(R.string.curacion_sin_paquete)).assertExists()
    }

    /** 2.24.1: si durante el intento le leo, quien no puede leer es él, y T2 lo dice con su nombre. */
    @Test
    fun t2DiceQueEsElQuienNoPuedeLeer() {
        var c by mutableStateOf(contacto(CuracionUi(CuracionUi.ESTADO_SIN_CURA, desde = ahora - 90_000, apretones = 1, noMeLee = true)))
        regla.setContent {
            MaterialTheme {
                ChatScreen(
                    contact = c,
                    messages = emptyList(),
                    onSend = { _, _, _, _ -> },
                    onAttachFile = {}, onAttachGallery = {}, onAttachCamera = {}, onAttachVideo = {},
                    onSendVoiceNote = { _, _ -> }, cargarAdjunto = { null }, onOpenAttachment = {},
                    onOpenLink = {}, onBack = {}, onSetVerified = {}, onVerifyInPerson = {}, onRename = {},
                    onSetEphemeral = {}, onRetry = {}, onDelete = {},
                    arreglarConversacion = { ResultadoArreglar.EN_MARCHA },
                )
            }
        }
        val noMeLee = texto(R.string.curacion_banda_no_me_lee, "Olga")
        val noLeLlega = texto(R.string.curacion_banda, "Olga")
        assertEquals(false, noMeLee == noLeLlega)
        regla.onNodeWithText(noMeLee).assertExists()
        regla.onNodeWithText(noLeLlega).assertDoesNotExist()
        c = contacto(CuracionUi(CuracionUi.ESTADO_SIN_CURA, desde = ahora - 90_000, apretones = 1, noMeLee = false))
        regla.waitForIdle()
        regla.onNodeWithText(noLeLlega).assertExists()
        regla.onNodeWithText(noMeLee).assertDoesNotExist()
    }

    @Test
    fun t4ALaTerceraVezYEntendidoLaQuita() {
        pintar(contacto(CuracionUi(CuracionUi.ESTADO_RESTABLECIENDO, desde = ahora - 100, apretones = 0, restablecidaEn = ahora - 100, vecesEstaSemana = 3)))
        regla.onNodeWithText(texto(R.string.curacion_tres_veces, "Olga")).assertExists()
        regla.onNodeWithText(texto(R.string.curacion_entendido)).performClick()
        regla.onNodeWithTag("curacion_t4").assertDoesNotExist()
    }

    @Test
    fun dosVecesNoEsT4() {
        pintar(contacto(CuracionUi(CuracionUi.ESTADO_RESTABLECIENDO, desde = ahora - 100, apretones = 0, restablecidaEn = ahora - 100, vecesEstaSemana = 2)))
        regla.onNodeWithTag("curacion_t4").assertDoesNotExist()
    }

    @Test
    fun t1EnSuSitioEntreLosMensajes() {
        pintar(
            contacto(CuracionUi(CuracionUi.ESTADO_RESTABLECIENDO, desde = ahora - 500, apretones = 0, restablecidaEn = ahora - 500, vecesEstaSemana = 1)),
            mensajes = listOf(mensaje('b', ahora - 1000), mensaje('c', ahora - 100)),
        )
        regla.onNodeWithText(texto(R.string.curacion_restablecida)).assertExists()
    }

    @Test
    fun t1TrasElUltimoMensaje() {
        pintar(
            contacto(CuracionUi(CuracionUi.ESTADO_RESTABLECIENDO, desde = ahora - 10, apretones = 0, restablecidaEn = ahora - 10, vecesEstaSemana = 1)),
            mensajes = listOf(mensaje('b', ahora - 1000)),
        )
        regla.onNodeWithText(texto(R.string.curacion_restablecida)).assertExists()
    }

    /** La persona impaciente: cuatro toques en «Arreglar ahora» mientras trabaja son una sola llamada. */
    @Test
    fun cuatroToquesSonUnSoloIntento() {
        val llamadas = AtomicInteger()
        val suelta = CountDownLatch(1)
        pintar(contacto(CuracionUi(CuracionUi.ESTADO_SIN_CURA, desde = ahora - 90_000, apretones = 2))) {
            llamadas.incrementAndGet()
            suelta.await(10, TimeUnit.SECONDS)
            ResultadoArreglar.EN_MARCHA
        }
        val boton = texto(R.string.curacion_arreglar_ahora)
        regla.onNodeWithText(boton).performClick()
        regla.waitUntil(5_000) { llamadas.get() == 1 }
        // Ya trabajando: el botón dice «Arreglando…» y no se puede pulsar.
        regla.onNodeWithText(texto(R.string.curacion_arreglando)).assertIsNotEnabled()
        repeat(3) { runCatching { regla.onNodeWithText(texto(R.string.curacion_arreglando)).performClick() } }
        // Y la entrada del menú (T5) también está en «Arreglando…», deshabilitada.
        regla.onNodeWithContentDescription(texto(R.string.chat_more)).performClick()
        regla.onNodeWithTag("curacion_t5").assertIsNotEnabled()
        suelta.countDown()
        regla.waitUntil(5_000) { runCatching { regla.onNodeWithTag("curacion_resultado").assertExists(); true }.getOrDefault(false) }
        assertEquals("cuatro toques, una llamada", 1, llamadas.get())
        regla.onNodeWithText(texto(R.string.curacion_en_marcha, "Olga")).assertExists()
    }

    /** T6: sin paquete ni respuesta, o el freno de una hora. */
    @Test
    fun t6CuandoNoSePuedeAhora() {
        pintar(contacto(null, pending = true)) { ResultadoArreglar.SE_INTENTARA }
        regla.onNodeWithContentDescription(texto(R.string.chat_more)).performClick()
        regla.onNodeWithText(texto(R.string.curacion_menu)).performClick()
        regla.waitUntil(5_000) { runCatching { regla.onNodeWithTag("curacion_resultado").assertExists(); true }.getOrDefault(false) }
        regla.onNodeWithText(texto(R.string.curacion_se_intentara, "Olga")).assertExists()
    }

    /** «No hay nada que arreglar»: sin señales de que algo vaya mal, ni se llama al motor. */
    @Test
    fun nadaQueArreglarNoLlamaAlMotor() {
        var llamadas by mutableStateOf(0)
        pintar(contacto(null, pending = false)) { llamadas++; ResultadoArreglar.EN_MARCHA }
        regla.onNodeWithContentDescription(texto(R.string.chat_more)).performClick()
        regla.onNodeWithText(texto(R.string.curacion_menu)).performClick()
        regla.onNodeWithText(texto(R.string.curacion_nada)).assertExists()
        assertEquals(0, llamadas)
    }
}
