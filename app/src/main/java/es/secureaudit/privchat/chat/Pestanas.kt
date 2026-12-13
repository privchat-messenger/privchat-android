package es.secureaudit.privchat.chat

import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.storage.SecureStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Las pestañas de la lista principal (docs/diseno-pestanas.md).
 *
 * Organizacion puramente local: nombres, pertenencia y la pestaña activa
 * viven en SQLCipher (la seleccion en `settings`, nunca en
 * SharedPreferences), no viajan jamas, y heredan PIN, borrado seguro y
 * borrado total como todo lo demas.
 *
 * Las fijas (todo / no leidos / contactos / grupos / canales) no estan en
 * la base: son de la interfaz. Aqui solo viven las personalizadas.
 */
class Pestanas(private val storage: SecureStorage) {

    private val _state = MutableStateFlow(PestanasState())
    val state: StateFlow<PestanasState> = _state.asStateFlow()

    fun crear(nombre: String): String {
        val limpio = nombre.trim()
        require(limpio.isNotEmpty()) { "La pestaña necesita un nombre" }
        val id = CryptoPrimitives.randomBytes(8).joinToString("") { "%02x".format(it) }
        storage.crearPestana(id, limpio)
        refresh()
        return id
    }

    fun renombrar(id: String, nombre: String) {
        val limpio = nombre.trim()
        if (limpio.isEmpty()) return
        storage.renombrarPestana(id, limpio)
        refresh()
    }

    fun borrar(id: String) {
        storage.borrarPestana(id)
        // Si era la activa, se vuelve a «todo»: una pestaña fantasma
        // seleccionada dejaria la lista vacia sin explicacion.
        if (storage.getSetting(AJUSTE_ACTIVA) == id) seleccionar(PestanasState.TODO)
        refresh()
    }

    fun setChatEnPestana(pestanaId: String, chatId: String, dentro: Boolean) {
        storage.setChatEnPestana(pestanaId, chatId, dentro)
        refresh()
    }

    /**
     * La pestaña activa se recuerda entre aperturas.
     *
     * 2.24.0 (docs/diagnostico-fluidez-calculadora.md §3.4.1): el estado se
     * publica PRIMERO, en memoria, y solo después se escribe el ajuste, sin
     * volver a leer todas las pestañas. Antes el toque esperaba a que la base
     * soltara el cerrojo (que un `refresh()` del motor puede tener cientos de
     * ms) y a releer las personalizadas: la pestaña tardaba en cambiar. La
     * lista ya se pinta en el acto con el estado local de `ContactsScreen`;
     * esto mantiene el del motor al día sin pasar por la base.
     */
    fun seleccionar(id: String) {
        elegir(id)
        guardarActiva()
    }

    /**
     * Solo en memoria, sin tocar la base: lo llama la interfaz en el mismo
     * manejador del toque, en el hilo principal, para que dos toques rápidos
     * no se publiquen en orden inverso (cada `run` va a su propia corrutina).
     */
    fun elegir(id: String) {
        val actual = _state.value
        val valida = id in PestanasState.FIJAS || actual.personalizadas.any { it.id == id }
        if (valida && actual.activa != id) _state.value = actual.copy(activa = id)
    }

    /**
     * Guarda la que está elegida AHORA, no la de quien llama: si dos
     * escrituras se cruzan, la última en llegar escribe igualmente la última
     * elegida.
     */
    fun guardarActiva() {
        storage.setSetting(AJUSTE_ACTIVA, _state.value.activa)
    }

    fun refresh() {
        val personalizadas = storage.listPestanas().map { p ->
            PestanaUi(p.id, p.nombre, storage.chatsDePestana(p.id))
        }
        val activa = storage.getSetting(AJUSTE_ACTIVA)?.ifBlank { null } ?: PestanasState.TODO
        // Una activa que ya no existe (borrada) degrada a «todo».
        val valida = activa in PestanasState.FIJAS || personalizadas.any { it.id == activa }
        _state.value = PestanasState(
            personalizadas = personalizadas,
            activa = if (valida) activa else PestanasState.TODO,
        )
    }

    private companion object {
        const val AJUSTE_ACTIVA = "pestana_activa"
    }
}

data class PestanasState(
    val personalizadas: List<PestanaUi> = emptyList(),
    val activa: String = TODO,
) {
    companion object {
        const val TODO = "todo"
        const val NO_LEIDOS = "noleidos"
        const val CONTACTOS = "contactos"
        const val GRUPOS = "grupos"
        const val CANALES = "canales"

        /**
         * Los archivados. Es una pestaña fija mas, pero su chip solo aparece
         * cuando hay algo archivado: una pestaña siempre vacia estorba.
         */
        const val ARCHIVADOS = "archivados"

        /**
         * 2.15 (docs/diseno-grupos-200.md §8): los contactos que se conocen
         * por un grupo y con los que no hay conversacion privada. Con 199 por
         * grupo, en «Contactos» y en «Todo» estorbarian; viven aqui hasta que
         * alguien les escriba o los renombre. El chip solo sale si hay alguno.
         */
        const val MIEMBROS = "miembros"
        val FIJAS = setOf(TODO, NO_LEIDOS, CONTACTOS, GRUPOS, CANALES, ARCHIVADOS, MIEMBROS)
    }
}

data class PestanaUi(
    val id: String,
    val nombre: String,
    val chats: Set<String>,
)
