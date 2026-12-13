package es.secureaudit.privchat.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import es.secureaudit.privchat.chat.EstadoChats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Los borradores por chat (2.22.1, docs/implementacion.md §4.125): lo escrito
 * y no enviado en un 1:1, un grupo, un canal propio o Mis notas sigue en el
 * compositor al volver, aunque entre medias se haya girado el teléfono, se
 * haya ido la app al fondo o el sistema haya matado el proceso.
 *
 * Dónde vive: [EstadoChats], en la base cifrada (SQLCipher), nunca en claro ni
 * en las preferencias del sistema, y tampoco en el `Bundle` del estado
 * guardado de la Activity (que Android guarda fuera del proceso). No viaja:
 * la copia periódica lo purga y la mudanza lo borra antes de exportar.
 *
 * Cuándo se escribe en la base: **no a cada tecla**. En memoria sí, en el
 * acto (es lo que lee la pantalla al recomponerse tras girar); en la base,
 * un segundo y medio después de dejar de escribir, al irse la app al fondo y
 * al salir del chat. Al enviar, el compositor queda vacío y eso se guarda en
 * el acto: el borrador desaparece.
 */
class ControlBorradores(private val estado: EstadoChats) {

    fun inicial(chatId: String): String = estado.de(chatId).borrador

    fun poner(chatId: String, texto: String) = estado.ponerBorrador(chatId, texto)

    /** En memoria ya, y en la base en segundo plano. Sobrevive a que se destruya la pantalla que lo pide. */
    fun guardar(chatId: String, texto: String) {
        estado.ponerBorrador(chatId, texto)
        escritor.launch { runCatching { estado.guardarBorrador(chatId, texto) } }
    }

    private companion object {
        /**
         * Un ámbito del proceso, no de la pantalla: el guardado que sale de
         * un `onDispose` (girar el teléfono, salir del chat) no se puede
         * cancelar con la pantalla que lo pidió.
         */
        val escritor = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    }
}

/** El de la sesión abierta; null fuera de ella (las vistas previas y las pruebas). */
val LocalBorradores = staticCompositionLocalOf<ControlBorradores?> { null }

/** Retardo tras la última tecla antes de escribir el borrador en la base. */
private const val RETARDO_BORRADOR_MS = 1_500L

/**
 * Engancha el compositor de [chatId] a su borrador. [texto] es lo que hay
 * escrito ahora; la pantalla lo inicializa con [ControlBorradores.inicial].
 */
@Composable
fun GuardarBorrador(chatId: String, texto: String) {
    val control = LocalBorradores.current ?: return
    val actual by rememberUpdatedState(texto)
    // En memoria, en cada cambio: barato y lo primero que se lee al volver.
    SideEffect { control.poner(chatId, texto) }
    // En la base, al dejar de escribir; vacío (recién enviado), en el acto.
    LaunchedEffect(chatId, texto) {
        if (texto.isNotEmpty()) delay(RETARDO_BORRADOR_MS)
        control.guardar(chatId, texto)
    }
    val ciclo = LocalLifecycleOwner.current
    DisposableEffect(chatId, ciclo) {
        val observador = LifecycleEventObserver { _, evento ->
            // Al fondo: el sistema puede matar el proceso sin avisar.
            if (evento == Lifecycle.Event.ON_STOP) control.guardar(chatId, actual)
        }
        ciclo.lifecycle.addObserver(observador)
        onDispose {
            ciclo.lifecycle.removeObserver(observador)
            control.guardar(chatId, actual)
        }
    }
}
