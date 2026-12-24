package es.secureaudit.privchat.chat

import android.content.Context

/**
 * Único punto de construcción de [PrivChatServices] en el proceso.
 *
 * Hace falta un singleton real porque ahora hay dos consumidores: la UI y el
 * foreground service. Si cada uno construyese lo suyo habría dos conexiones
 * SQLCipher a la misma base y, peor, dos copias en memoria del mismo ratchet
 * avanzando por separado.
 */
object AppServices {

    private val lock = Any()

    @Volatile
    private var services: PrivChatServices? = null

    /**
     * @param pin solo hace falta la primera vez, si el almacén está protegido.
     *   Una vez abierto, el resto del proceso reutiliza la instancia.
     */
    fun getOrCreate(context: Context, pin: String? = null, alConfirmarPin: (() -> Unit)? = null): PrivChatServices {
        services?.let { return it }
        synchronized(lock) {
            services?.let { return it }
            // Tras el PIN de panico con el disfraz de calculadora puesto no se
            // abre ni se crea nada (docs/diseno-calculadora.md, Apendice D.3):
            // sin esto, el primer trabajo de fondo que pasara crearia una
            // identidad nueva detras del icono de calculadora, que es justo el
            // señuelo vacio descartado. Para todos los que llaman, es «hace
            // falta el PIN»: no hay nada que hacer y no es un fallo.
            if (es.secureaudit.privchat.disfraz.Disfraz.soloCalculadora(context)) {
                throw es.secureaudit.p2pmsg.storage.PinRequiredException()
            }
            return PrivChatServices.create(context, pin, alConfirmarPin).also { services = it }
        }
    }

    fun current(): PrivChatServices? = services

    /**
     * Cierra y borra todo el estado local. Deja el singleton vacío.
     *
     * Con él se va la apariencia (21-11-2026): tras el PIN de pánico o
     * «Borrar todo» la app queda con el aspecto y el icono de una instalación
     * nueva. Va justo DESPUÉS de destruir las claves, que es lo que corre
     * prisa, y antes del triturado de ficheros, que puede tardar.
     * [conservarApariencia]: restaurar una copia o importar una mudanza
     * también pasan por aquí y son este mismo teléfono con sus ajustes.
     */
    fun factoryReset(context: Context, conservarApariencia: Boolean = false) {
        // Una operacion de claves mas (fallo 124, regla §4.1): no se borra
        // nada mientras un cambio de PIN esta a medias.
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.ejecutarEsperando(es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.BORRAR_TODO) { _ ->
            synchronized(lock) {
                services?.close()
                services = null
                PrivChatServices.factoryReset(context) {
                    if (!conservarApariencia) {
                        // Como una instalación nueva: fuera de la hoja de compartir.
                        runCatching { es.secureaudit.privchat.GuardarDesdeOtras.poner(context, false) }
                        runCatching {
                            // Tras el pánico con el disfraz queda una calculadora
                            // sola: conserva su claro u oscuro (Apéndice D.3).
                            Preferences.barrerApariencia(
                                context,
                                conservarTema = es.secureaudit.privchat.disfraz.Disfraz.soloCalculadora(context),
                            )
                            es.secureaudit.privchat.disfraz.Disfraz.alBarrerApariencia(context)
                        }.onFailure { android.util.Log.w("AppServices", "No se pudo barrer la apariencia", it) }
                    }
                }
                // Si la persona se fue durante el borrado, la tarea que colgaba
                // del color apagado se quita ahora, no a la próxima salida.
                if (!conservarApariencia) es.secureaudit.privchat.disfraz.Disfraz.trasElBorrado(context)
            }
        }
    }
}
