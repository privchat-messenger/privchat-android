package es.secureaudit.privchat

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.CuracionUi
import es.secureaudit.privchat.ui.ChatScreen
import es.secureaudit.privchat.ui.ResultadoArreglar
import es.secureaudit.privchat.ui.theme.PrivChatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * DIAGNÓSTICO del lote 5: deja «Arreglando…» en pantalla 12 s para poder
 * hacer la captura (adb screencap) de T5 mientras trabaja, que en la app real
 * dura lo que tarda el motor y no se puede congelar. Con el tema de la app.
 * No es una prueba: siempre pasa.
 */
@RunWith(AndroidJUnit4::class)
class CapturaArreglandoTest {

    @get:Rule
    val regla = createComposeRule()

    private fun texto(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Test
    fun arreglandoEnPantalla() {
        val ahora = System.currentTimeMillis() / 1000.0
        val contacto = ContactUi(
            peerId = "a".repeat(32), name = "Olga", address = null, verified = true,
            fingerprint = "", lastMessage = null, pending = true, ephemeralTtl = null,
            viaInvitation = null, usedTheirInvitation = false, puedoRehacerSesion = false,
            curacion = CuracionUi(CuracionUi.ESTADO_SIN_CURA, desde = ahora - 90_000, apretones = 2),
        )
        regla.setContent {
            PrivChatTheme {
                ChatScreen(
                    contact = contacto, messages = emptyList(),
                    onSend = { _, _, _, _ -> },
                    onAttachFile = {}, onAttachGallery = {}, onAttachCamera = {}, onAttachVideo = {},
                    onSendVoiceNote = { _, _ -> }, cargarAdjunto = { null }, onOpenAttachment = {},
                    onOpenLink = {}, onBack = {}, onSetVerified = {}, onVerifyInPerson = {}, onRename = {},
                    onSetEphemeral = {}, onRetry = {}, onDelete = {},
                    arreglarConversacion = { Thread.sleep(20_000); ResultadoArreglar.EN_MARCHA },
                )
            }
        }
        regla.onNodeWithText(texto(R.string.curacion_arreglar_ahora)).performClick()
        regla.onNodeWithContentDescription(texto(R.string.chat_more)).performClick()
        regla.waitForIdle()
        // La captura se hace desde fuera mientras tanto.
        Thread.sleep(12_000)
    }
}
