package es.secureaudit.privchat.ui

import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.ContactUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Las acciones de «contactos de pánico» y «voz distorsionada»
 * (docs/diseno-panico-y-voz.md) que la conversación y los ajustes piden al
 * motor, reunidas en un objeto.
 *
 * Existe por una razón prosaica: `ReadyApp` (MainActivity) está en el límite
 * de tamaño de método de la JVM, y cada lambda que se le añade como parámetro
 * de pantalla cuesta decenas de bytes ahí. Un solo objeto creado una vez y
 * pasado tal cual cuesta una carga. Todo lo que hace va a IO; el motor hace
 * el `refresh()` y la pantalla se entera por el estado, como siempre.
 */
class AccionesPanico(private val engine: ChatEngine) {

    /** El texto del aviso guardado (vacío = el de fábrica del idioma). Lectura corta de la base. */
    fun texto(): String = runCatching { engine.textoPanico() }.getOrDefault("")

    suspend fun guardarTexto(texto: String) {
        withContext(Dispatchers.IO) { runCatching { engine.setTextoPanico(texto) } }
    }

    /** Marca o desmarca al contacto; false si ya hay cuatro (TopePanico) o no se pudo. */
    suspend fun marcar(peerId: String, avisar: Boolean): Boolean =
        withContext(Dispatchers.IO) { runCatching { engine.setAvisoPanico(peerId, avisar) }.isSuccess }

    suspend fun voz(peerId: String, activa: Boolean) {
        withContext(Dispatchers.IO) { runCatching { engine.setVozDistorsionada(peerId, activa) } }
    }

    suspend fun ocultarRecibido(peerId: String) {
        withContext(Dispatchers.IO) { runCatching { engine.ocultarPanicoRecibido(peerId) } }
    }

    /** Los nombres de los contactos marcados, para «Contactos marcados: Ana, Luis». */
    fun marcados(contactos: List<ContactUi>): List<String> = contactos.filter { it.avisoPanico }.map { it.nombreCorto }
}
