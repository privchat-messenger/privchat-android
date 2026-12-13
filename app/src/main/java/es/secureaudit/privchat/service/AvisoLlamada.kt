package es.secureaudit.privchat.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import es.secureaudit.privchat.ActividadPrincipal
import es.secureaudit.privchat.R
import es.secureaudit.privchat.llamada.EstadoLlamada
import es.secureaudit.privchat.llamada.EstadoSala

/**
 * Lo que una llamada hace fuera de la pantalla en Android
 * (docs/diseno-videollamadas.md §15.5):
 *
 * - **Entrante**: un aviso «Llamada entrante» **sin nombre** (ni en la
 *   pantalla de bloqueo ni fuera de ella), con el tono de llamada del sistema,
 *   que abre la app; contestar se hace dentro, con la app desbloqueada y el
 *   PIN si lo hay. Nada de pantalla completa sobre el bloqueo ni de Telecom:
 *   la llamada no queda en el registro del sistema. Con el disfraz de
 *   calculadora puesto no hay aviso (como con los mensajes, §6.4 de su diseño).
 * - **Durante la llamada** (marcando, conectando, hablando): el servicio en
 *   primer plano añade el tipo micrófono ([PrivChatService.enLlamada]).
 * - **Al acabar**: se quitan el aviso y el tipo micrófono.
 */
object AvisoLlamada {
    private const val CANAL = "llamadas"
    private const val ID = 4401

    /** El timbre de una sala lleva su propio aviso: quitarlo no puede llevarse el de una llamada 1:1 que entre a la vez. */
    private const val ID_SALA = 4402

    fun alCambiar(context: Context, e: EstadoLlamada) {
        when (e) {
            is EstadoLlamada.Entrante -> entrante(context)
            is EstadoLlamada.Saliente, is EstadoLlamada.Conectando, is EstadoLlamada.EnCurso -> {
                quitar(context)
                PrivChatService.enLlamada(true)
            }
            is EstadoLlamada.Terminada, EstadoLlamada.Libre -> {
                quitar(context)
                PrivChatService.enLlamada(false)
            }
        }
    }

    /**
     * Una llamada de grupo (docs/diseno-llamadas-grupo-y-directos.md §13.3):
     * mientras se **habla** en la sala, el servicio en primer plano lleva el
     * tipo micrófono, igual que en una llamada; al pasar a escuchar o al
     * salir se le quita (y se retira el aviso del timbre, si lo había).
     * Quien solo escucha no lo lleva: su micrófono no se abre, y pedir ese
     * tipo sin el permiso de micrófono haría fallar el servicio.
     *
     * El gestor publica su estado cada segundo: el servicio solo se toca
     * cuando cambia lo que hay que pedirle.
     */
    fun alCambiarSala(context: Context, e: EstadoSala) {
        val conMicro = when (e) {
            is EstadoSala.Activa -> {
                if (salaConMicro == null) quitar(context, ID_SALA)
                e.hablo
            }
            is EstadoSala.Terminada, EstadoSala.Libre -> null
        }
        if (conMicro == salaConMicro) return
        salaConMicro = conMicro
        PrivChatService.enLlamada(conMicro == true)
    }

    /** Lo último que la sala le pidió al servicio: true = con micrófono; false = dentro, escuchando; null = fuera. */
    @Volatile
    private var salaConMicro: Boolean? = null

    /**
     * Un directo de canal (fase 5 del mismo diseño): mientras **emito**, el
     * servicio pasa a tipo micrófono, igual que en una llamada (sin eso el
     * sistema corta el micro al salir de la app). Quien mira no abre el micro
     * y no necesita nada. No lleva aviso propio: es el del servicio.
     */
    fun alCambiarDirectoCanal(e: es.secureaudit.privchat.chat.EstadoDirectoCanal) {
        val conMicro = e is es.secureaudit.privchat.chat.EstadoDirectoCanal.Emitiendo
        if (conMicro == directoConMicro) return
        directoConMicro = conMicro
        PrivChatService.enLlamada(conMicro)
    }

    @Volatile
    private var directoConMicro = false

    /**
     * El timbre de una llamada de grupo (§6.2 del mismo diseño), solo a quien
     * se eligió: «Llamada de grupo entrante», **sin nombre de persona ni de
     * grupo**, con el tono de llamada, que abre la app. Contestar es pulsar
     * «Unirse» dentro. Con el disfraz de calculadora puesto no hay aviso.
     */
    fun timbreDeSala(context: Context, conVideo: Boolean = false) {
        if (es.secureaudit.privchat.disfraz.Disfraz.puesto(context)) return
        // Con vídeo se dice (O217): sigue sin nombre de persona ni de grupo.
        avisar(context, context.getString(if (conVideo) R.string.sala_timbre_video_entrante else R.string.sala_timbre_entrante), ID_SALA)
    }

    /** Retira el aviso del timbre de una sala (se contestó, se dijo «Ahora no» o caducó). */
    fun quitarTimbreDeSala(context: Context) = quitar(context, ID_SALA)

    private fun crearCanal(context: Context) {
        val canal = NotificationChannel(CANAL, context.getString(R.string.notif_channel_llamadas), NotificationManager.IMPORTANCE_HIGH).apply {
            description = context.getString(R.string.notif_channel_llamadas_desc)
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
    }

    private fun entrante(context: Context) {
        if (es.secureaudit.privchat.disfraz.Disfraz.puesto(context)) return
        avisar(context, context.getString(R.string.llamada_entrante))
    }

    private fun avisar(context: Context, titulo: String, id: Int = ID) {
        crearCanal(context)
        val abrir = PendingIntent.getActivity(
            context, id, Intent(context, ActividadPrincipal::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val aviso = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(titulo)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(abrir)
            .setOngoing(true)
            .setAutoCancel(true)
            .setTimeoutAfter(65_000)
            .build()
        // El tono se repite mientras el aviso esté (como una llamada).
        aviso.flags = aviso.flags or android.app.Notification.FLAG_INSISTENT
        runCatching { context.getSystemService(NotificationManager::class.java).notify(id, aviso) }
    }

    private fun quitar(context: Context, id: Int = ID) {
        runCatching { context.getSystemService(NotificationManager::class.java).cancel(id) }
    }
}
