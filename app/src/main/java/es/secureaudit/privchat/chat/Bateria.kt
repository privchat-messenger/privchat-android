package es.secureaudit.privchat.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * Si Android esta estrangulando la app por ahorro de energia.
 *
 * ## Por que existe
 *
 * Salio de un fallo real, y de los caros de diagnosticar. Un telefono se quedo
 * al 3 % de bateria, Android mato el proceso, y al volver a abrir la app el
 * servicio onion figuraba como **publicado** —lo estaba, llevaba dias— pero los
 * mensajes no llegaban y la autoprueba del circuito no volvia. El ajuste de
 * consumo estaba en "Modo inteligente", que basta para estrangular el servicio
 * en segundo plano sin que nada lo anuncie.
 *
 * Desde fuera eso se ve como "la app no funciona". Nadie va a sospechar de un
 * ajuste del sistema enterrado en la ficha de la aplicacion.
 *
 * ## Que se comprueba exactamente
 *
 * `isIgnoringBatteryOptimizations` devuelve **true** solo con "Permitir
 * actividad en segundo plano" (sin restricciones). Con "Modo inteligente"
 * —que es el valor por defecto en la mayoria de los telefonos— devuelve
 * **false**, que es justo el caso que rompio la entrega.
 *
 * ## Por que no se pide con el dialogo del sistema
 *
 * Existe `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, que resuelve esto en un
 * toque, pero exige el permiso `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` y **Google
 * Play restringe su uso**: hay que justificar que la funcion principal lo
 * necesita, y arriesgarse a un rechazo. Se lleva al usuario a la ficha de la
 * aplicacion, que es donde estan esos controles, y se explica que buscar.
 */
object Bateria {

    /** true si el sistema puede estar frenando el servicio en segundo plano. */
    fun restringida(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return !pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Abre la ficha de la aplicacion en los ajustes, que es de donde cuelgan
     * los controles de consumo.
     */
    fun abrirAjustes(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /**
     * La bateria esta baja (menos del 15 %) y no cargando: lo que
     * `requiresBatteryNotLow` significa para un trabajo de WorkManager, leido
     * del intent pegajoso de la bateria para poder decidirlo desde el tick del
     * servicio tambien (docs/diseno-copia-periodica.md §4.2).
     */
    fun baja(context: Context): Boolean {
        val estado = context.applicationContext.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)) ?: return false
        val nivel = estado.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
        val escala = estado.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
        val cargando = estado.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0
        if (cargando || nivel < 0) return false
        return nivel * 100 / escala.coerceAtLeast(1) < 15
    }
}
