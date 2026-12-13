package es.secureaudit.privchat.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.Preferences

/**
 * El aviso de **mensaje nuevo mientras estás dentro de la aplicación**.
 *
 * Hasta ahora, con la app abierta no sonaba nada: la notificación solo salta
 * cuando la interfaz no está delante, y la idea era que sonar mientras miras la
 * conversación es ruido. En la práctica no lo es. Estando en la lista de chats
 * te entra un mensaje y no te enteras; y estando **dentro** de una conversación
 * —1:1, grupo o canal— puedes estar escribiendo y que llegue algo sin que nada
 * lo diga. Eso lo reportó el usuario el 2026-09-11 y tiene razón.
 *
 * Tres decisiones, y ninguna es de gusto:
 *
 * 1. **No suena como la notificación.** Si sonara igual, quien lo oye no sabría
 *    si mirar la barra de estado o la pantalla. Son dos avisos distintos y
 *    tienen que sonar distinto.
 * 2. **Es nuestro**, generado —dos notas cortas que suben, 190 ms— y no un
 *    sonido del sistema: así suena igual en todos los móviles y no arrastra
 *    licencias ajenas.
 * 3. **Con el teléfono en silencio no suena.** Poner el móvil en silencio es
 *    una orden, y saltársela desde dentro de la app delataría a alguien justo
 *    cuando ha pedido que no. Se mira el modo del timbre, no solo el volumen.
 *
 * Y el sonido **no dice nada**: ni quién escribe ni qué pone. Eso ya es
 * decisión vieja de la casa para las notificaciones, y aquí vale igual — con la
 * diferencia de que aquí no hay nada que ocultar, porque no se escribe nada.
 */
object SonidoDentro {

    @Volatile
    private var pool: SoundPool? = null

    @Volatile
    private var id = 0

    @Volatile
    private var listo = false

    /** Se pidió sonar antes de que la muestra estuviera cargada. */
    @Volatile
    private var pendiente = false

    /**
     * Suena, si procede. Se puede llamar desde cualquier hilo: `SoundPool`
     * reproduce en el suyo.
     */
    fun sonar(context: Context) {
        if (!Preferences.sonidoDentroEnabled(context)) return
        if (enSilencio(context)) return
        val app = context.applicationContext
        val p = pool ?: crear(app)
        if (listo) p.play(id, VOLUMEN, VOLUMEN, 1, 0, 1f) else pendiente = true
    }

    /**
     * El teléfono en silencio o en vibración manda.
     *
     * Se mira `ringerMode` y no solo el volumen: en vibración el volumen de
     * notificación puede no ser cero, y aun así la persona ha dicho que no
     * quiere que suene.
     */
    private fun enSilencio(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return true
        if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return true
        return am.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0
    }

    @Synchronized
    private fun crear(app: Context): SoundPool {
        pool?.let { return it }
        val atributos = AudioAttributes.Builder()
            // Es el aviso de un mensaje: va por el volumen de notificaciones,
            // que es el que la persona ya ha ajustado para esto.
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val p = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(atributos).build()
        p.setOnLoadCompleteListener { pila, _, estado ->
            listo = estado == 0
            if (listo && pendiente) {
                pendiente = false
                pila.play(id, VOLUMEN, VOLUMEN, 1, 0, 1f)
            }
        }
        id = p.load(app, R.raw.aviso_dentro, 1)
        pool = p
        return p
    }

    /** Bajo a propósito: avisa a quien ya está mirando, no llama la atención de la sala. */
    private const val VOLUMEN = 0.6f
}
