package es.secureaudit.privchat.service

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.chat.clavesDe
import es.secureaudit.p2pmsg.storage.PinRequiredException
import java.util.concurrent.TimeUnit

/**
 * Red de seguridad de baja frecuencia (§10.1).
 *
 * El foreground service es el mecanismo principal; esto cubre el caso en que
 * el sistema lo haya matado igualmente (Doze, App Standby, usuario que cierra
 * la app desde recientes). WorkManager no garantiza puntualidad —el mínimo
 * real de un trabajo periódico son 15 minutos y Doze puede estirarlo— así que
 * sirve para que la cola no se quede congelada, no para entregar rápido.
 */
class RetryWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        return try {
            // Lo primero, y por eso este worker cambia en la 1.21.0: si el
            // servicio se cayo, levantarlo. Antes solo movia la cola, asi que
            // un telefono con el servicio muerto seguia sacando mensajes de la
            // cola y **sin publicar su servicio onion**: nadie podia
            // escribirle y nada lo decia (docs/diseno-servicio-vigilante.md).
            vigilarServicio()
            val services = AppServices.getOrCreate(applicationContext)
            services.engine.processRetryTick()
            services.engine.purgeEphemeral()
            // La copia periodica tambien aqui, como red de seguridad si el
            // servicio murio (docs/diseno-copia-periodica.md §4.2).
            runCatching { services.copiaSiToca() }.onFailure { Log.w("RetryWorker", "Copia periodica fallida", it) }
            services.testPeerEngine()?.processRetryTick()
            services.testPeerEngine()?.purgeEphemeral()
            // Los canales tambien: el borrado efimero de lecturas no puede
            // depender de que el servicio siga vivo, y el sondeo de fondo
            // (solo canales opt-in) con Tor caido devuelve al momento.
            services.canales.purgeEphemeral()
            // El mismo criterio que el servicio: un canal silenciado no avisa.
            val novedades = services.canales.sondearTodosDetallado(soloFondo = true)
            if (novedades.keys.any { !services.estadoChats.de(it).silenciado }) {
                Notificaciones.avisarCanales(applicationContext)
            }
            Result.success()
        } catch (e: PinRequiredException) {
            // Con PIN puesto no hay nada que hacer hasta que el usuario abra la
            // app: no es un fallo, no tiene sentido reintentar.
            Result.success()
        } catch (e: Exception) {
            Log.w("RetryWorker", "Tick de reintentos fallido", e)
            Result.retry()
        }
    }

    /**
     * Arranca el servicio si deberia estar y no esta. Con PIN no se intenta:
     * el almacen no se puede abrir sin el usuario, y arrancar para morir en el
     * primer suspiro solo deja ruido (mismo motivo que en BootReceiver).
     */
    private fun vigilarServicio() {
        val ctx = applicationContext
        if (!Preferences.backgroundServiceEnabled(ctx)) return
        if (PrivChatService.vivo) {
            Preferences.olvidarBloqueo(ctx)
            return
        }
        // Se arranca siempre. Con PIN, desde la 1.25.0 el servicio entra en
        // **modo buzon** en vez de detenerse: publica la direccion y guarda
        // los sobres sin abrirlos, asi que el telefono SI es alcanzable y no
        // hay nada que avisar — su notificacion permanente ya lo dice.
        Log.i("RetryWorker", "El servicio no esta vivo: se vuelve a arrancar")
        val arranco = PrivChatService.start(ctx)
        // El aviso queda para el unico caso en que el telefono de verdad no
        // recibe: que el sistema no deje arrancar el servicio. Antes salia en
        // cada muerte de proceso de un usuario con PIN y decia «tu telefono no
        // es alcanzable», que con el modo buzon es falso.
        if (!arranco && Preferences.marcarBloqueo(ctx)) {
            Log.w("RetryWorker", "El sistema no deja arrancar el servicio: se avisa")
            runCatching { Notificaciones.avisarBloqueado(ctx) }
        }
    }

    companion object {
        private const val WORK_NAME = "privchat-retry"
        private const val WORK_AHORA = "privchat-retry-ahora"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<RetryWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        /**
         * Una pasada del vigilante **ya**, sin esperar al cuarto de hora. Se
         * pide al salir de recientes y al caerse el servicio: WorkManager
         * guarda la peticion en su base, asi que sobrevive a que el proceso
         * muera justo despues.
         */
        fun ahora(context: Context) {
            val request = OneTimeWorkRequestBuilder<RetryWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_AHORA,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
            WorkManager.getInstance(context).cancelUniqueWork(WORK_AHORA)
        }
    }
}
