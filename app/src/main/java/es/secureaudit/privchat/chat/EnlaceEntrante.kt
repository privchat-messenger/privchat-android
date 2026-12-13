package es.secureaudit.privchat.chat

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * El enlace de invitación con el que se abrió (o volvió a abrir) la app
 * (docs/diseno-enlace-invitacion.md §3.2). Vive solo en memoria: con PIN y
 * bloqueada se queda aquí hasta que la pantalla principal pueda atenderlo,
 * y si el usuario cierra sin desbloquear, se pierde (que lo pulse otra vez).
 * Nunca se escribe en disco.
 */
object EnlaceEntrante {
    val url = MutableStateFlow<String?>(null)
}
