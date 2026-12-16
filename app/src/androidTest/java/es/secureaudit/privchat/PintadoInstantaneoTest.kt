package es.secureaudit.privchat

import android.os.StrictMode
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.chat.PestanasState
import es.secureaudit.privchat.ui.ChatScreen
import es.secureaudit.privchat.ui.ContactsScreen
import es.secureaudit.privchat.ui.EnviosProvisionales
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fallo 114 (docs/implementacion.md §4.126): al pulsar «Enviar», la burbuja
 * propia tiene que pintarse en el MISMO fotograma en que se vacía el campo,
 * sin esperar al motor. Hasta la 2.22.1 aparecía cuando el motor terminaba
 * de cifrar, guardar y publicar la conversación: 0,35–1,4 s en los teléfonos
 * reales, y el campo vacío mientras tanto.
 *
 * El motor de esta prueba **no contesta nunca**: si la burbuja depende de
 * él, no aparece y la prueba falla. El reloj de Compose va a mano y se
 * avanza UN fotograma después del toque.
 */
@RunWith(AndroidJUnit4::class)
class PintadoInstantaneoTest {

    @get:Rule
    val regla = createComposeRule()

    private val contacto = ContactUi(
        peerId = "a".repeat(32), name = "Prueba", address = null, verified = true,
        fingerprint = "", lastMessage = null, pending = false, ephemeralTtl = null,
        viaInvitation = null, usedTheirInvitation = false,
    )

    private fun texto(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Test
    fun laBurbujaPropiaSaleEnElMismoFotogramaQueSeVaciaElCampo() {
        var enviados = listOf<Triple<String, String?, String>>()
        val guardados = listOf(
            MessageUi(
                id = "b".repeat(32), outgoing = false, body = "anterior", attachment = null,
                state = MessageState.ACKED, attemptCount = 0, createdAt = 1.0, time = "00:00",
            ),
        )
        regla.mainClock.autoAdvance = false
        regla.setContent {
            MaterialTheme {
                ChatScreen(
                    contact = contacto,
                    messages = guardados,
                    // El motor: anota y no hace nada mas. Nunca publica la fila.
                    onSend = { t, c, id, _ -> enviados = enviados + Triple(t, c, id) },
                    onAttachFile = {}, onAttachGallery = {}, onAttachCamera = {}, onAttachVideo = {},
                    onSendVoiceNote = { _, _ -> }, cargarAdjunto = { null }, onOpenAttachment = {},
                    onOpenLink = {}, onBack = {}, onSetVerified = {}, onVerifyInPerson = {}, onRename = {},
                    onSetEphemeral = {}, onRetry = {}, onDelete = {},
                )
            }
        }
        regla.mainClock.advanceTimeByFrame()
        regla.onNode(hasSetTextAction()).performTextInput("hola al instante")
        regla.mainClock.advanceTimeByFrame()
        regla.onNodeWithText(texto(R.string.chat_send)).performClick()
        // UN fotograma: la burbuja ya esta y el campo ya esta vacio.
        regla.mainClock.advanceTimeByFrame()
        regla.onAllNodesWithText("hola al instante").assertCountEquals(1)
        regla.onNodeWithText(texto(R.string.chat_message_placeholder)).assertExists()
        // Y al motor le llego el texto con el id de la burbuja, que es el que
        // usara para guardar la fila (sin duplicado al reconciliar).
        assertEquals(1, enviados.size)
        assertEquals("hola al instante", enviados[0].first)
        assertEquals(32, enviados[0].third.length)
    }

    @Test
    fun laFilaGuardadaSustituyeALaProvisionalSinDuplicado() {
        var guardados by mutableStateOf(listOf<MessageUi>())
        var idEnviado = ""
        regla.setContent {
            MaterialTheme {
                ChatScreen(
                    contact = contacto,
                    messages = guardados,
                    onSend = { t, _, id, _ ->
                        idEnviado = id
                        guardados = guardados + MessageUi(
                            id = id, outgoing = true, body = t, attachment = null,
                            state = MessageState.SENT_UNCONFIRMED, attemptCount = 1, createdAt = 2.0, time = "00:01",
                        )
                    },
                    onAttachFile = {}, onAttachGallery = {}, onAttachCamera = {}, onAttachVideo = {},
                    onSendVoiceNote = { _, _ -> }, cargarAdjunto = { null }, onOpenAttachment = {},
                    onOpenLink = {}, onBack = {}, onSetVerified = {}, onVerifyInPerson = {}, onRename = {},
                    onSetEphemeral = {}, onRetry = {}, onDelete = {},
                )
            }
        }
        regla.onNode(hasSetTextAction()).performTextInput("una sola vez")
        regla.onNodeWithText(texto(R.string.chat_send)).performClick()
        regla.waitForIdle()
        regla.onAllNodesWithText("una sola vez").assertCountEquals(1)
        assertEquals(32, idEnviado.length)
    }

    @Test
    fun siElMotorLoRechazaLaProvisionalSeQuitaYElTextoVuelve() {
        regla.setContent {
            MaterialTheme {
                ChatScreen(
                    contact = contacto,
                    messages = emptyList(),
                    onSend = { _, _, _, alFallar -> alFallar() },
                    onAttachFile = {}, onAttachGallery = {}, onAttachCamera = {}, onAttachVideo = {},
                    onSendVoiceNote = { _, _ -> }, cargarAdjunto = { null }, onOpenAttachment = {},
                    onOpenLink = {}, onBack = {}, onSetVerified = {}, onVerifyInPerson = {}, onRename = {},
                    onSetEphemeral = {}, onRetry = {}, onDelete = {},
                )
            }
        }
        regla.onNode(hasSetTextAction()).performTextInput("no sale")
        regla.onNodeWithText(texto(R.string.chat_send)).performClick()
        regla.waitForIdle()
        // Solo queda en el campo: ninguna burbuja con ese texto.
        regla.onAllNodesWithText("no sale").assertCountEquals(1)
        regla.onNode(hasSetTextAction()).assertExists()
    }

    // ---- 2.24.0, lote 4 (docs/diagnostico-fluidez-calculadora.md §3.4 y §4.3) ----

    private fun contactoDe(letra: Char, nombre: String, sinLeer: Int = 0, propio: Boolean = false) = ContactUi(
        peerId = letra.toString().repeat(32), name = nombre, address = null, verified = true,
        fingerprint = "", lastMessage = null, pending = false, ephemeralTtl = null,
        viaInvitation = null, usedTheirInvitation = false, unread = sinLeer, esPropio = propio,
    )

    /** Un chat cuyo motor no contesta nunca, con un botón que hace el gesto de enviar un adjunto. */
    private fun chatConGesto(contacto: ContactUi, gesto: () -> Unit) {
        regla.setContent {
            MaterialTheme {
                Column {
                    Button(onClick = gesto) { Text("gesto") }
                    ChatScreen(
                        contact = contacto,
                        messages = emptyList(),
                        onSend = { _, _, _, _ -> },
                        onAttachFile = {}, onAttachGallery = {}, onAttachCamera = {}, onAttachVideo = {},
                        onSendVoiceNote = { _, _ -> }, cargarAdjunto = { null }, onOpenAttachment = {},
                        onOpenLink = {}, onBack = {}, onSetVerified = {}, onVerifyInPerson = {}, onRename = {},
                        onSetEphemeral = {}, onRetry = {}, onDelete = {},
                    )
                }
            }
        }
    }

    @Test
    fun cadaTipoDeEnvioSaleEnElMismoFotogramaDelGestoEnUnChatYEnMisNotas() {
        val casos = listOf(
            Triple(contactoDe('c', "Carla"), "IMG_1.jpg", EnviosProvisionales.Tipo.FOTO),
            Triple(contactoDe('d', "Dani"), "nota-1.m4a", EnviosProvisionales.Tipo.VOZ),
            Triple(contactoDe('e', "Eva"), "video-1.mp4", EnviosProvisionales.Tipo.VIDEO),
            Triple(contactoDe('f', "Fede"), "informe.pdf", EnviosProvisionales.Tipo.PDF),
            Triple(contactoDe('g', "", propio = true), "lista.txt", EnviosProvisionales.Tipo.ARCHIVO),
        )
        var caso by mutableStateOf(0)
        regla.mainClock.autoAdvance = false
        regla.setContent {
            val (contacto, nombre, tipo) = casos[caso]
            MaterialTheme {
                Column {
                    Button(onClick = {
                        // El motor no contesta: el bloque no llega a correr nunca.
                        EnviosProvisionales.enviar(contacto.peerId, tipo, nombre, 1_000, lanzar = { _, _ -> }, envio = {})
                    }) { Text("gesto") }
                    ChatScreen(
                        contact = contacto,
                        messages = emptyList(),
                        onSend = { _, _, _, _ -> },
                        onAttachFile = {}, onAttachGallery = {}, onAttachCamera = {}, onAttachVideo = {},
                        onSendVoiceNote = { _, _ -> }, cargarAdjunto = { null }, onOpenAttachment = {},
                        onOpenLink = {}, onBack = {}, onSetVerified = {}, onVerifyInPerson = {}, onRename = {},
                        onSetEphemeral = {}, onRetry = {}, onDelete = {},
                    )
                }
            }
        }
        for (i in casos.indices) {
            caso = i
            regla.mainClock.advanceTimeBy(500)
            regla.onNodeWithText("gesto").performClick()
            // UN fotograma después del gesto: la burbuja ya está, con su nombre y «Preparando…».
            regla.mainClock.advanceTimeByFrame()
            regla.onAllNodesWithText(casos[i].second).assertCountEquals(1)
            regla.onAllNodesWithText(texto(R.string.envio_preparando)).assertCountEquals(1)
        }
    }

    @Test
    fun unFalloDejaLaBurbujaNoEnviadaYReintentarUsaElMismoId() {
        val contacto = contactoDe('h', "Hugo")
        var intentos = 0
        val ids = mutableListOf<String>()
        var devuelto = ""
        chatConGesto(contacto) {
            devuelto = EnviosProvisionales.enviar(
                contacto.peerId, EnviosProvisionales.Tipo.FOTO, "IMG_2.jpg", 2_000,
                // La primera vez falla (como Fotos.NoDecodificable o SinSesion); la segunda corre.
                lanzar = { alFallar, bloque -> if (intentos++ == 0) alFallar() else bloque() },
                envio = { id -> ids += id },
            )
        }
        regla.onNodeWithText("gesto").performClick()
        regla.waitForIdle()
        regla.onNodeWithText(texto(R.string.envio_fallo_foto)).assertExists()
        regla.onNodeWithText(texto(R.string.envio_borrar)).assertExists()
        regla.onNodeWithText(texto(R.string.envio_reintentar)).performClick()
        regla.waitForIdle()
        assertEquals("«Reintentar» repite el envío con el id de la burbuja", listOf(devuelto), ids)
        regla.onAllNodesWithText(texto(R.string.envio_fallo_foto)).assertCountEquals(0)
    }

    @Test
    fun borrarUnaBurbujaFallidaLaQuitaDeLaPantalla() {
        val contacto = contactoDe('i', "Inés")
        chatConGesto(contacto) {
            EnviosProvisionales.enviar(
                contacto.peerId, EnviosProvisionales.Tipo.VIDEO, "video-2.mp4", 3_000,
                lanzar = { alFallar, _ -> alFallar() }, envio = {},
            )
        }
        regla.onNodeWithText("gesto").performClick()
        regla.waitForIdle()
        regla.onNodeWithText(texto(R.string.envio_fallo_video)).assertExists()
        regla.onNodeWithText(texto(R.string.envio_borrar)).performClick()
        regla.waitForIdle()
        regla.onAllNodesWithText("video-2.mp4").assertCountEquals(0)
    }

    @Test
    fun cambiarDePestanaPintaEnElMismoFotogramaConUnMotorQueNoContesta() {
        val conMensajes = contactoDe('j', "Julia", sinLeer = 2)
        val leido = contactoDe('k', "Kiko")
        var pedidas = listOf<String>()
        regla.mainClock.autoAdvance = false
        regla.setContent {
            MaterialTheme {
                ContactsScreen(
                    contacts = listOf(conMensajes, leido),
                    hasTestPeer = false, snackbarHostState = androidx.compose.material3.SnackbarHostState(), onOpenChat = {}, onAddContact = { _, _ -> }, onScanQr = {}, onCreateTestPeer = {}, onOpenIdentity = {},
                    pestanas = PestanasState(),
                    // El motor: anota y no publica nada nunca.
                    onSeleccionarPestana = { pedidas = pedidas + it },
                )
            }
        }
        regla.mainClock.advanceTimeByFrame()
        regla.onNodeWithText("Kiko").assertExists()
        regla.onNodeWithText(texto(R.string.pestana_no_leidos)).performClick()
        // UN fotograma: la lista ya está filtrada, sin esperar al motor.
        regla.mainClock.advanceTimeByFrame()
        regla.onAllNodesWithText("Kiko").assertCountEquals(0)
        regla.onNodeWithText("Julia").assertExists()
        assertEquals(listOf(PestanasState.NO_LEIDOS), pedidas)
    }

    @Test
    fun laListaYUnChatNoLeenElDiscoEnElHiloPrincipal() {
        val anterior = StrictMode.getThreadPolicy()
        val instr = InstrumentationRegistry.getInstrumentation()
        instr.runOnMainSync {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().penaltyDeath().build())
        }
        try {
            val notas = contactoDe('m', "", propio = true)
            var enChat by mutableStateOf(false)
            regla.setContent {
                MaterialTheme {
                    if (!enChat) {
                        ContactsScreen(
                            contacts = listOf(contactoDe('l', "Lola", sinLeer = 1)), notas = notas,
                            hasTestPeer = false, snackbarHostState = androidx.compose.material3.SnackbarHostState(), onOpenChat = {}, onAddContact = { _, _ -> }, onScanQr = {}, onCreateTestPeer = {}, onOpenIdentity = {},
                        )
                    } else {
                        ChatScreen(
                            contact = notas, messages = emptyList(), onSend = { _, _, _, _ -> },
                            onAttachFile = {}, onAttachGallery = {}, onAttachCamera = {}, onAttachVideo = {},
                            onSendVoiceNote = { _, _ -> }, cargarAdjunto = { null }, onOpenAttachment = {},
                            onOpenLink = {}, onBack = {}, onSetVerified = {}, onVerifyInPerson = {}, onRename = {},
                            onSetEphemeral = {}, onRetry = {}, onDelete = {},
                        )
                    }
                }
            }
            regla.onNodeWithText(texto(R.string.pestana_no_leidos)).performClick()
            regla.waitForIdle()
            enChat = true
            regla.waitForIdle()
        } finally {
            instr.runOnMainSync { StrictMode.setThreadPolicy(anterior) }
        }
    }
}
