package es.secureaudit.privchat.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import es.secureaudit.privchat.chat.clavesDe
import es.secureaudit.privchat.chat.Preferences

/**
 * Vuelve a levantar el servicio despues de reiniciar el telefono.
 *
 * Sin esto, tras un reinicio no llega nada hasta que alguien abre la app a
 * mano: el proceso no existe, no hay servicio, y el servicio onion no esta
 * publicado. Para una app de mensajeria eso es quedarse incomunicado sin
 * enterarse.
 *
 * ## Con PIN no puede funcionar, y no es un descuido
 *
 * `PrivChatService` abre el almacen con `AppServices.getOrCreate(context)`, sin
 * PIN. Con PIN puesto eso lanza `PinRequiredException` y el servicio se para
 * solo. **No hay forma de evitarlo**: la clave necesita el PIN, el PIN lo tiene
 * el usuario, y nadie va a teclearlo durante el arranque del telefono.
 *
 * Asi que aqui se comprueba antes y ni se intenta. Arrancar para morir en el
 * primer suspiro dejaria una notificacion parpadeando y un registro de errores
 * que no significan nada.
 *
 * ## El permiso ya estaba
 *
 * `RECEIVE_BOOT_COMPLETED` no se declara en el manifest fuente: lo añade
 * WorkManager al fusionar el suyo. Se aprovecha el que ya viene en vez de pedir
 * otro, y la politica de privacidad ya lo lista y explica.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // MY_PACKAGE_REPLACED (1.21.0): tras actualizar la app el proceso
        // muere y, sin esto, no vuelve hasta que alguien la abre. Para una app
        // de mensajeria eso son horas invisible despues de cada actualizacion.
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        // Antes que nada y pase lo que pase despues: no depende de que el
        // servicio en segundo plano este activado ni de que haya PIN.
        reponerAlarma(context)
        arrancarServicio(context)
    }

    private fun arrancarServicio(context: Context) {
        if (!Preferences.backgroundServiceEnabled(context)) {
            Log.i(TAG, "Servicio en segundo plano desactivado por el usuario: no se arranca")
            return
        }
        if (clavesDe(context).pinEnabled()) {
            // Ver el comentario de arriba: con PIN no hay nada que hacer aqui.
            Log.i(TAG, "Hay PIN: el almacen no se puede abrir sin el usuario")
            return
        }
        // Puede fallar: desde Android 15 hay restricciones para arrancar
        // servicios en primer plano desde el arranque segun su tipo, y un
        // `ForegroundServiceStartNotAllowedException` aqui tiraria el receiver.
        // Si no se puede, se queda como estaba: el usuario abre la app y listo.
        val arrancado = PrivChatService.start(context)
        Log.i(TAG, if (arrancado) "Servicio arrancado tras el reinicio" else "No se pudo arrancar")
    }

    /**
     * Un reinicio borra todas las alarmas del sistema. Con PIN la base esta
     * cerrada, pero las proximas horas de aviso si se pueden leer
     * (docs/diseno-calendario-notas.md §3.3): se vuelve a poner la alarma, y
     * si alguna paso con el telefono apagado, se dice. Sin PIN no hay fichero
     * y esto no hace nada: el servicio, al abrir el almacen, la pone el.
     */
    private fun reponerAlarma(context: Context) {
        runCatching {
            val pasadas = AvisosAgenda.reprogramarDesdeFichero(context)
            if (pasadas > 0) Notificaciones.avisarRecordatorioCerrado(context)
        }.onFailure { Log.w(TAG, "No se pudo reponer la alarma de la agenda", it) }
    }

    private companion object {
        const val TAG = "BootReceiver"
    }
}
