package es.secureaudit.privchat.ui

import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.chat.PostUi

/**
 * O115 y O118 (docs/diseno-apariencia.md §19.9 y la petición del 16-11): lo
 * puro de la lista de chats, probado sin interfaz.
 *
 * - **Buscar**: los chats por su nombre y, aparte, los mensajes que contienen
 *   la palabra (sin mayúsculas ni tildes, como dentro del chat:
 *   [BusquedaTexto]). Solo local: recorre lo ya descifrado en este aparato.
 * - **Ordenar**: «Todo» es una sola lista, lo de actividad más reciente arriba.
 */
object BusquedaLista {

    /** Un chat en el que buscar: contacto ('c'), grupo ('g') o canal ('k'). */
    class Chat(
        val id: String,
        val tipo: Char,
        val nombre: String,
        val mensajes: List<MessageUi> = emptyList(),
        val publicaciones: List<PostUi> = emptyList(),
        /** Solo canales: el propio (publico) o uno al que estoy suscrito. */
        val propio: Boolean = false,
    )

    /** Un mensaje (o publicación) encontrado, con lo que hace falta para pintarlo y abrirlo. */
    data class Hit(
        val chatId: String,
        val tipo: Char,
        val propio: Boolean,
        val chat: String,
        /** Quién lo escribió: null = yo; en un 1:1, el nombre del chat; en un canal, nadie (""). */
        val remitente: String?,
        /** El texto donde está la palabra (cuerpo, pie de foto o nombre de archivo). */
        val texto: String,
        val createdAt: Double,
        val mensajeId: String,
        val seq: Int? = null,
    )

    /** Tope de mensajes que se enseñan: más no se leen, y recorrerlos todos cuesta. */
    const val LIMITE = 200

    /** El nombre pasa el filtro (vacío = todos). */
    fun nombreCoincide(nombre: String, consulta: String): Boolean =
        consulta.isBlank() || BusquedaTexto.coincide(nombre, consulta)

    /** Los mensajes de todos los [chats] con la palabra, el más reciente primero. */
    fun mensajes(chats: List<Chat>, consulta: String, limite: Int = LIMITE): List<Hit> {
        if (consulta.isBlank()) return emptyList()
        val hits = ArrayList<Hit>()
        for (c in chats) {
            for (m in c.mensajes) {
                val texto = when {
                    BusquedaTexto.coincide(m.body, consulta) -> m.body
                    BusquedaTexto.coincide(m.attachment?.pie, consulta) -> m.attachment!!.pie
                    BusquedaTexto.coincide(m.attachment?.name, consulta) -> m.attachment!!.name
                    else -> continue
                }
                val remitente = when {
                    m.outgoing -> null
                    c.tipo == 'g' -> m.remitenteNombre ?: "?"
                    else -> c.nombre
                }
                hits.add(Hit(c.id, c.tipo, c.propio, c.nombre, remitente, texto, m.createdAt, m.id))
            }
            for (p in c.publicaciones) {
                if (!BusquedaTexto.coincide(p.texto, consulta)) continue
                hits.add(Hit(c.id, 'k', c.propio, c.nombre, "", p.texto, p.fechaSegundos, "", p.seq))
            }
        }
        return hits.sortedByDescending { it.createdAt }.take(limite)
    }

    /**
     * Un trozo de una línea alrededor de la primera aparición de [consulta]:
     * hasta [antes] caracteres por delante (cortando en un espacio si lo hay)
     * con «…» si se ha cortado. Sin la palabra, el principio del texto.
     */
    fun fragmento(texto: String, consulta: String, antes: Int = 24): String {
        val linea = texto.replace('\n', ' ').replace('\r', ' ')
        val inicio = BusquedaTexto.rangos(linea, consulta).firstOrNull()?.first ?: return linea
        if (inicio <= antes) return linea
        var desde = inicio - antes
        val espacio = linea.indexOf(' ', desde)
        if (espacio in desde until inicio) desde = espacio + 1
        // No partir un par sustituto (un emoji) por la mitad.
        if (desde > 0 && Character.isLowSurrogate(linea[desde])) desde--
        return "…" + linea.substring(desde)
    }

    /**
     * El orden de «Todo» (O118): lo [primero] arriba (las invitaciones de grupo
     * pendientes) y el resto por la última actividad, la más reciente primero.
     * Estable: a igual actividad se queda el orden de entrada.
     */
    fun <T> porActividad(items: List<T>, actividad: (T) -> Double, primero: (T) -> Boolean = { false }): List<T> =
        items.sortedWith(compareByDescending<T> { primero(it) }.thenByDescending { actividad(it) })
}
