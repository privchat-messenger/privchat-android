package es.secureaudit.privchat.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import es.secureaudit.p2pmsg.storage.ContentVault
import es.secureaudit.p2pmsg.storage.PinRequiredException
import es.secureaudit.p2pmsg.storage.SecureDelete
import es.secureaudit.privchat.agenda.Fecha
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.clavesDe
import java.io.File
import java.nio.ByteBuffer

/**
 * Que el aviso suene a su hora aunque el proceso este muerto
 * (docs/diseno-calendario-notas.md §3.2 y §3.3).
 *
 * Con el servicio vivo no hace falta nada de esto: su tick de 30 s avisa. Esto
 * es la red de debajo, para cuando Android ha matado el proceso, el telefono
 * se ha reiniciado o el almacen esta cerrado por PIN.
 *
 * ## Lo que sale de la base, y lo que no
 *
 * **Horas, y solo horas.** Al sistema se le da *una* alarma —la del aviso mas
 * proximo, no una por cita— y su `PendingIntent` va **sin extras**: ni el
 * identificador de la entrada, ni el texto, ni el tipo. Cuando salta, el texto
 * se lee de la base, si esta abierta; si no, el aviso es generico.
 *
 * Con PIN, ademas, los proximos [HORAS] instantes se guardan en
 * [FICHERO], sellados con una clave que sale del secreto de dispositivo y
 * **no** es la de la direccion: aquella sostiene su razonamiento en que solo
 * cifra la direccion y los puentes. Sin ese fichero, tras el primer aviso con
 * el almacen cerrado —o tras reiniciar el telefono— no habria forma de saber
 * cuando toca el siguiente. Sin PIN no se escribe: no hace falta.
 *
 * ## Inexacta, a proposito
 *
 * `setAndAllowWhileIdle` no pide permiso. La exacta pide
 * `SCHEDULE_EXACT_ALARM`, que Play vigila y el usuario tiene que conceder en
 * una pantalla del sistema; se decide con los retrasos medidos en telefono
 * real (§18, pregunta 2). `setAlarmClock` esta descartada: publica la proxima
 * hora al sistema y a la pantalla de bloqueo.
 */
object AvisosAgenda {

    private const val TAG = "AvisosAgenda"
    const val ACCION_ALARMA = "es.secureaudit.privchat.AVISO_AGENDA"
    const val ACCION_HECHO = "es.secureaudit.privchat.AVISO_HECHO"
    const val ACCION_POSPONER = "es.secureaudit.privchat.AVISO_POSPONER"
    const val EXTRA_MSG = "msg"
    const val EXTRA_OCURRENCIA = "ocurrencia"
    const val EXTRA_MINUTOS = "minutos"
    const val EXTRA_DE_AGENDA = "agenda"

    private const val FICHERO = "avisos_hora.bin"
    private const val PETICION = 7401

    /** Cuantas horas por delante se guardan con PIN (§3.3). */
    const val HORAS = 8

    /**
     * Pone la alarma en el aviso mas proximo y, con PIN, apunta las horas
     * siguientes. Se llama cada vez que cambia la agenda y al abrir el almacen.
     */
    fun reprogramar(context: Context, engine: ChatEngine) {
        val app = context.applicationContext
        runCatching {
            val horas = engine.agenda.proximosInstantes(HORAS, System.currentTimeMillis() / 1000.0)
            if (clavesDe(app).pinEnabled()) escribir(app, horas) else borrarFichero(app)
            programar(app, horas.firstOrNull())
        }.onFailure { Log.w(TAG, "No se pudo reprogramar el aviso", it) }
    }

    /**
     * Sin la base: tras reiniciar el telefono con PIN, o tras un aviso dado
     * con el almacen cerrado. Tira las horas que ya pasaron y pone la alarma
     * en la siguiente. Devuelve cuantas habian pasado.
     */
    fun reprogramarDesdeFichero(context: Context): Int {
        val app = context.applicationContext
        val ahora = System.currentTimeMillis() / 1000
        val horas = leer(app)
        val pasadas = horas.count { it <= ahora }
        val quedan = horas.filter { it > ahora }
        runCatching {
            if (quedan.size != horas.size) escribir(app, quedan)
            programar(app, quedan.firstOrNull())
        }.onFailure { Log.w(TAG, "No se pudo reprogramar desde el fichero", it) }
        return pasadas
    }

    /** El PIN de panico y el borrado total pasan por aqui: ni alarma, ni horas, ni avisos pintados. */
    fun borrarTodo(context: Context) {
        val app = context.applicationContext
        runCatching { programar(app, null) }
        borrarFichero(app)
        runCatching { Notificaciones.quitarRecordatorios(app) }
    }

    private fun programar(app: Context, cuando: Long?) {
        val alarmas = app.getSystemService(AlarmManager::class.java) ?: return
        // Sin extras, a proposito: lo unico que el sistema guarda es la hora.
        val intento = PendingIntent.getBroadcast(
            app,
            PETICION,
            Intent(app, AlarmaAgendaReceiver::class.java).setAction(ACCION_ALARMA),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (cuando == null) {
            alarmas.cancel(intento)
            return
        }
        // Nunca en el pasado: lo vencido toca ya, con un margen minimo.
        val en = maxOf(cuando * 1000, System.currentTimeMillis() + 1_000)
        alarmas.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, en, intento)
    }

    private fun escribir(app: Context, horas: List<Long>) {
        val f = File(app.filesDir, FICHERO)
        if (horas.isEmpty()) {
            if (f.exists()) SecureDelete.wipe(f)
            return
        }
        val plano = ByteBuffer.allocate(horas.size * 8)
        horas.take(HORAS).forEach { plano.putLong(it - it % 60) }
        val tmp = File(app.filesDir, "$FICHERO.tmp")
        tmp.writeBytes(ContentVault.wrap(clavesDe(app).claveAvisos(), plano.array()))
        if (!tmp.renameTo(f)) {
            f.writeBytes(tmp.readBytes())
            tmp.delete()
        }
    }

    private fun leer(app: Context): List<Long> {
        val f = File(app.filesDir, FICHERO)
        if (!f.exists()) return emptyList()
        return runCatching {
            val bytes = f.readBytes()
            // Tiene que venir envuelto: `unwrap` devuelve tal cual lo que no
            // lleva la capa, y aqui no se acepta nada que no hayamos escrito.
            if (!ContentVault.isProtected(bytes)) return@runCatching emptyList()
            val plano = ByteBuffer.wrap(ContentVault.unwrap(clavesDe(app).claveAvisos(), bytes))
            if (plano.remaining() % 8 != 0 || plano.remaining() > HORAS * 8) return@runCatching emptyList()
            val horas = ArrayList<Long>()
            while (plano.remaining() >= 8) horas.add(plano.long)
            horas.filter { it > 0 }.sorted()
        }.getOrElse {
            Log.w(TAG, "El fichero de horas no se pudo leer", it)
            emptyList()
        }
    }

    private fun borrarFichero(app: Context) {
        runCatching {
            SecureDelete.wipe(File(app.filesDir, FICHERO))
            SecureDelete.wipe(File(app.filesDir, "$FICHERO.tmp"))
        }
    }

    /**
     * Ha saltado la alarma. Con el almacen abierto —o que se pueda abrir sin
     * PIN— el motor avisa con lo que los ajustes permitan decir y deja puesta
     * la siguiente. Con el almacen cerrado, el aviso es generico.
     */
    internal fun alSaltar(context: Context) {
        val app = context.applicationContext
        val servicios = try {
            AppServices.getOrCreate(app)
        } catch (e: PinRequiredException) {
            null
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo abrir el almacen para avisar", e)
            null
        }
        if (servicios != null) {
            runCatching { servicios.engine.dispararAvisos(System.currentTimeMillis() / 1000.0) }
                .onFailure { Log.w(TAG, "Avisos fallidos", it) }
            // Haya avisado o no, que quede puesta la siguiente.
            reprogramar(app, servicios.engine)
            return
        }
        val pasadas = reprogramarDesdeFichero(app)
        if (pasadas > 0) runCatching { Notificaciones.avisarRecordatorioCerrado(app) }
    }

    /** «Hecho» o «Posponer» desde la notificacion. Solo existen con el almacen abierto. */
    internal fun alPulsar(context: Context, intent: Intent) {
        val app = context.applicationContext
        val msgId = intent.getStringExtra(EXTRA_MSG) ?: return
        runCatching { Notificaciones.quitarRecordatorio(app, msgId) }
        val engine = AppServices.current()?.engine ?: return
        val ahora = System.currentTimeMillis() / 1000.0
        val deAgenda = intent.getBooleanExtra(EXTRA_DE_AGENDA, true)
        runCatching {
            when (intent.action) {
                ACCION_HECHO -> if (deAgenda) {
                    engine.marcarHecha(msgId, true, intent.getStringExtra(EXTRA_OCURRENCIA)?.let { Fecha.deTexto(it) })
                }
                ACCION_POSPONER -> {
                    val hasta = ahora + intent.getIntExtra(EXTRA_MINUTOS, 10).coerceIn(1, 24 * 60) * 60
                    // Un recordatorio del lote A no tiene entrada que posponer: se vuelve a poner.
                    if (deAgenda) engine.posponerAviso(msgId, hasta) else engine.setRecordatorio(msgId, hasta)
                }
            }
        }.onFailure { Log.w(TAG, "La accion del aviso fallo", it) }
    }
}

/**
 * La alarma de la agenda y los botones de sus avisos. No exportado: solo
 * lo alcanzan los `PendingIntent` de la propia app.
 */
class AlarmaAgendaReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendiente = goAsync()
        Thread {
            try {
                when (intent.action) {
                    AvisosAgenda.ACCION_ALARMA -> AvisosAgenda.alSaltar(context)
                    AvisosAgenda.ACCION_HECHO, AvisosAgenda.ACCION_POSPONER -> AvisosAgenda.alPulsar(context, intent)
                    // El usuario ha cambiado la hora o la zona del telefono: «a
                    // las 9» vuelve a ser a las 9 de donde este (§5.2).
                    Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED ->
                        AppServices.current()?.engine?.let {
                            runCatching { it.recalcularAgenda() }
                        } ?: AvisosAgenda.reprogramarDesdeFichero(context)
                }
            } catch (e: Exception) {
                Log.w("AvisosAgenda", "El receptor fallo", e)
            } finally {
                pendiente.finish()
            }
        }.start()
    }
}
