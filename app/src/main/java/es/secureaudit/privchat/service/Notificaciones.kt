package es.secureaudit.privchat.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import es.secureaudit.privchat.ActividadPrincipal
import es.secureaudit.privchat.R
import es.secureaudit.privchat.agenda.aLocal
import es.secureaudit.privchat.chat.Preferences

/**
 * Aviso de mensaje nuevo.
 *
 * ## Por que por defecto no dice nada
 *
 * Una notificacion local **no sale del telefono**: la pinta el propio Android y
 * no pasa por ningun servidor, asi que no es el riesgo que tienen las
 * notificaciones push, que viajan por la infraestructura de un tercero. Esta
 * app no usa push de ningun tipo, ni podria: no hay servidor que las envie.
 *
 * Pero local no es privado. Cualquier aplicacion con permiso de escucha de
 * notificaciones ve lo que se muestre, y en un Android con servicios de Google
 * ese permiso ya lo tienen de fabrica el lanzador y Android System
 * Intelligence. Comprobado en un dispositivo real:
 *
 * ```
 * enabled_notification_listeners =
 *   com.google.android.as/...AiAiNotificationListenerService
 *   com.google.android.apps.nexuslauncher/...NotificationListener
 * ```
 *
 * De modo que el texto de un mensaje puesto aqui se lo estarias entregando a
 * dos oyentes que ya estan escuchando. Por eso, por defecto, esto dice
 * **"Nuevo mensaje"** y nada mas: ni quien, ni que.
 *
 * Eso no revela nada que no se supiera ya — la notificacion permanente del
 * servicio delata desde el primer momento que PrivChat esta instalado y
 * corriendo. Lo unico que anade es *cuando* llega algo, y esa fuga es interior
 * al telefono: el trafico de relleno tapa el momento en la red, no en el
 * sistema de notificaciones.
 *
 * Quien tenga un telefono de confianza puede encender el nombre y el texto,
 * cada uno por separado, con su coste escrito al lado.
 */
object Notificaciones {

    private const val CANAL_MENSAJES = "privchat_mensajes"
    private const val ID_MENSAJE = 2
    private const val CANAL_CANALES = "privchat_canales"
    private const val ID_CANAL = 3
    private const val ID_RECORDATORIO = 4
    private const val ID_BLOQUEADO = 5
    private const val ID_RECORDATORIO_CERRADO = 6
    private const val ID_COPIA = 7
    private const val CANAL_RECORDATORIOS = "privchat_recordatorios"

    /** Los avisos de recordatorio van con etiqueta: su id sale del mensaje y no debe chocar con los fijos. */
    private const val ETIQUETA_RECORDATORIO = "recordatorio"

    /**
     * Con el disfraz de calculadora puesto (docs/diseno-calculadora.md §6.4):
     * «Nuevo mensaje» con la cabecera «PrivChat» seria el disfraz roto cada vez
     * que alguien escribe, asi que el aviso de mensaje (y el de novedades de
     * canales, que delata igual) no se pinta. Los recordatorios que la persona
     * se pone a si misma SI suenan, pero sin texto ni remitente.
     */
    private fun disfrazado(context: Context): Boolean = es.secureaudit.privchat.disfraz.Disfraz.puesto(context)

    /**
     * El texto y el nombre, solo si la persona lo permitió y **no** mientras comparte su pantalla en una llamada (O333,
     * docs/diseno-compartir-pantalla.md §8.2): lo que salga en la barra de avisos también lo verían los demás.
     */
    private fun mostrarTexto(context: Context): Boolean =
        Preferences.notifyShowText(context) && !es.secureaudit.privchat.PantallaPropia.compartiendo.value

    private fun mostrarRemitente(context: Context): Boolean =
        Preferences.notifyShowSender(context) && !es.secureaudit.privchat.PantallaPropia.compartiendo.value

    fun crearCanal(context: Context) {
        val canal = NotificationChannel(
            CANAL_MENSAJES,
            context.getString(R.string.notif_channel_messages),
            // ALTA y no la del servicio: la del servicio es LOW a proposito
            // —una notificacion permanente que suena seria insufrible— y por
            // eso hace falta un canal aparte para lo que si debe sonar.
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notif_channel_messages_desc)
            // Sin insignia de contador: el numero de mensajes sin leer sobre el
            // icono del lanzador es visible para cualquiera que mire el
            // telefono de reojo, y no se puede tapar como el contenido.
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
        // Publicaciones de canal: canal de notificacion aparte y DEFAULT, no
        // HIGH — un canal es difusion, no una conversacion que interrumpir.
        val canales = NotificationChannel(
            CANAL_CANALES,
            context.getString(R.string.notif_channel_canales),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notif_channel_canales_desc)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(canales)
        // Recordatorios y agenda (docs/diseno-calendario-notas.md §9.2): canal
        // propio, para que su sonido y su prioridad se elijan desde el sistema
        // sin tocar el de los mensajes. ALTA: un aviso que uno mismo se ha
        // puesto tiene que interrumpir, que para eso se puso.
        val recordatorios = NotificationChannel(
            CANAL_RECORDATORIOS,
            context.getString(R.string.notif_channel_recordatorios),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notif_channel_recordatorios_desc)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(recordatorios)
    }

    /**
     * Los avisos vencidos de un tick: la agenda de Mis notas y los
     * recordatorios de cualquier chat (docs/diseno-calendario-notas.md §9).
     *
     * **Uno por entrada**, con su propio identificador: hasta la 2.11.0 todos
     * compartian uno y el segundo aviso sustituia al primero, que se perdia
     * sin rastro. Y si vencen mas de [es.secureaudit.privchat.agenda.AgendaMotor.RAFAGA_MAX]
     * a la vez —el telefono estuvo apagado—, uno solo que lo resume.
     *
     * Las mismas reglas que un mensaje: el texto y el nombre solo si el
     * usuario lo permitio, y nunca en la pantalla de bloqueo. Un recordatorio
     * no puede ser mas hablador que un mensaje.
     */
    fun avisarAgenda(
        context: Context,
        avisos: List<es.secureaudit.privchat.agenda.AvisoVencido>,
        nombreDe: (chatId: String) -> String?,
    ) {
        if (avisos.isEmpty()) return
        crearCanal(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        if (avisos.size > es.secureaudit.privchat.agenda.AgendaMotor.RAFAGA_MAX) {
            val resumen = NotificationCompat.Builder(context, CANAL_RECORDATORIOS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(context.getString(R.string.notif_recordatorio))
                .setContentText(
                    context.resources.getQuantityString(R.plurals.notif_recordatorios_atrasados, avisos.size, avisos.size),
                )
                .setContentIntent(abrirApp(context))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .build()
            nm.notify(ETIQUETA_RECORDATORIO, ID_RECORDATORIO, resumen)
            return
        }
        val generico = disfrazado(context)
        for (a in avisos.sortedBy { it.tocaba }) {
            val nombre = nombreDe(a.chatId)
            val cuerpo = when {
                generico -> null
                // La pregunta del diario (docs/diseno-diario-notas.md §7.4):
                // la del dia si el ajuste deja enseñar el texto; nunca lo escrito.
                a.deDiario -> if (mostrarTexto(context)) preguntaDelDia(context, a.tocaba) else null
                mostrarTexto(context) && mostrarRemitente(context) && !a.deAgenda ->
                    "${nombre ?: context.getString(R.string.notif_unknown_sender)}: ${a.texto}"
                mostrarTexto(context) -> a.texto
                mostrarRemitente(context) && !a.deAgenda ->
                    nombre ?: context.getString(R.string.notif_unknown_sender)
                else -> null
            }
            val aviso = NotificationCompat.Builder(context, CANAL_RECORDATORIOS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(context.getString(R.string.notif_recordatorio))
                .setContentIntent(abrirApp(context))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .apply { cuerpo?.let { setContentText(it) } }
                .apply {
                    // «Hecho» solo tiene sentido en una entrada de la agenda;
                    // posponer, en las dos. La pregunta del diario no lleva
                    // botones: se contesta dentro o no se contesta.
                    if (a.deDiario) return@apply
                    if (a.deAgenda) {
                        addAction(0, context.getString(R.string.aviso_hecho), accion(context, a, AvisosAgenda.ACCION_HECHO, 0))
                    }
                    addAction(0, context.getString(R.string.aviso_posponer_10), accion(context, a, AvisosAgenda.ACCION_POSPONER, 10))
                    addAction(0, context.getString(R.string.aviso_posponer_60), accion(context, a, AvisosAgenda.ACCION_POSPONER, 60))
                }
                .build()
            nm.notify(ETIQUETA_RECORDATORIO, idDe(a.msgId), aviso)
        }
    }

    /**
     * El aviso con el almacen cerrado por PIN (§3.3): se sabe que toca, no
     * que. No lleva texto ni botones —no podria cumplirlos—, y no dice mas
     * de lo que dice un recordatorio con los ajustes por defecto.
     */
    fun avisarRecordatorioCerrado(context: Context) {
        crearCanal(context)
        val aviso = NotificationCompat.Builder(context, CANAL_RECORDATORIOS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(context.getString(R.string.notif_recordatorio))
            .apply { if (!disfrazado(context)) setContentText(context.getString(R.string.notif_recordatorio_cerrado)) }
            .setContentIntent(abrirApp(context))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ETIQUETA_RECORDATORIO, ID_RECORDATORIO_CERRADO, aviso)
    }

    fun quitarRecordatorio(context: Context, msgId: String) {
        context.getSystemService(NotificationManager::class.java).cancel(ETIQUETA_RECORDATORIO, idDe(msgId))
    }

    /** Todos los avisos de recordatorio pintados: el borrado total no deja ninguno. */
    fun quitarRecordatorios(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        for (n in nm.activeNotifications) {
            if (n.tag == ETIQUETA_RECORDATORIO) nm.cancel(n.tag, n.id)
        }
        nm.cancel(ID_RECORDATORIO)
    }

    private fun idDe(msgId: String): Int = msgId.hashCode()

    /** La pregunta del diario del dia de [instante] (epoch s), en el idioma de la app. */
    private fun preguntaDelDia(context: Context, instante: Double): String {
        val locales = context.resources.configuration.locales
        val idioma = if (locales.isEmpty) java.util.Locale.getDefault().language else locales[0].language
        val dia = es.secureaudit.privchat.agenda.ZonasDelSistema.aLocal(instante.toLong()).fecha
        return es.secureaudit.privchat.diario.Preguntas.delDia(dia, idioma)
    }

    private fun abrirApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, ActividadPrincipal::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * El boton de un aviso. Lleva el identificador del mensaje —16 bytes al
     * azar, que no dicen nada— y solo existe mientras el aviso esta pintado,
     * que es con el almacen abierto.
     */
    private fun accion(
        context: Context,
        a: es.secureaudit.privchat.agenda.AvisoVencido,
        cual: String,
        minutos: Int,
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        // Una peticion distinta por aviso y por boton, o el sistema los funde.
        idDe(a.msgId) * 31 + cual.hashCode() + minutos,
        Intent(context, AlarmaAgendaReceiver::class.java)
            .setAction(cual)
            .putExtra(AvisosAgenda.EXTRA_MSG, a.msgId)
            .putExtra(AvisosAgenda.EXTRA_DE_AGENDA, a.deAgenda)
            .putExtra(AvisosAgenda.EXTRA_MINUTOS, minutos)
            .putExtra(AvisosAgenda.EXTRA_OCURRENCIA, a.ocurrencia?.aTexto()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Avisa de publicaciones nuevas en canales suscritos, encontradas por el
     * sondeo en segundo plano (que ya es opt-in por canal). La misma regla
     * que los mensajes: por defecto ni que canal ni cuantas — solo que hay
     * novedades. Nada de esto sale del telefono.
     */
    fun avisarCanales(context: Context) {
        if (disfrazado(context)) return
        val abrir = PendingIntent.getActivity(
            context,
            0,
            Intent(context, ActividadPrincipal::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val aviso = NotificationCompat.Builder(context, CANAL_CANALES)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(context.getString(R.string.notif_canal_novedades))
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_CANAL, aviso)
    }

    /**
     * Avisa de un mensaje entrante.
     *
     * @param nombre nombre local del contacto, o null si no se conoce.
     * @param texto el contenido; solo se usa si el usuario lo ha permitido.
     */
    fun avisar(context: Context, nombre: String?, texto: String) {
        if (disfrazado(context)) return
        val titulo = context.getString(R.string.notif_new_message)
        val cuerpo = when {
            mostrarTexto(context) && mostrarRemitente(context) ->
                "${nombre ?: context.getString(R.string.notif_unknown_sender)}: $texto"
            mostrarTexto(context) -> texto
            mostrarRemitente(context) ->
                nombre ?: context.getString(R.string.notif_unknown_sender)
            else -> null
        }

        val abrir = PendingIntent.getActivity(
            context,
            0,
            Intent(context, ActividadPrincipal::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val aviso = NotificationCompat.Builder(context, CANAL_MENSAJES)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(titulo)
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            // Aunque el usuario haya elegido enseñar el texto, en la pantalla
            // de bloqueo no se enseña: ahi lo lee cualquiera que pase al lado,
            // sin desbloquear nada.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .apply { cuerpo?.let { setContentText(it) } }
            .build()

        context.getSystemService(NotificationManager::class.java)
            .notify(ID_MENSAJE, aviso)
    }

    /**
     * Un recordatorio sobre un mensaje (1.14.0). Mismas reglas de privacidad
     * que un mensaje nuevo: el texto y el nombre solo si el usuario lo
     * permitio, y nunca en la pantalla de bloqueo.
     */
    /**
     * «Hace N dias que no se hace la copia» (docs/diseno-copia-periodica.md
     * §4.1): discreto, por el canal de los recordatorios, cada 7 dias.
     */
    fun avisarCopia(context: Context, dias: Int) {
        val abrir = PendingIntent.getActivity(
            context,
            0,
            Intent(context, ActividadPrincipal::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val aviso = NotificationCompat.Builder(context, CANAL_RECORDATORIOS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(context.getString(R.string.copia_notif_titulo))
            .setContentText(context.getString(R.string.copia_notif_texto, dias))
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_COPIA, aviso)
    }

    fun avisarRecordatorio(context: Context, nombre: String?, texto: String) {
        val cuerpo = when {
            disfrazado(context) -> null
            mostrarTexto(context) && mostrarRemitente(context) ->
                "${nombre ?: context.getString(R.string.notif_unknown_sender)}: $texto"
            mostrarTexto(context) -> texto
            mostrarRemitente(context) -> nombre ?: context.getString(R.string.notif_unknown_sender)
            else -> null
        }
        val abrir = PendingIntent.getActivity(
            context,
            0,
            Intent(context, ActividadPrincipal::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val aviso = NotificationCompat.Builder(context, CANAL_MENSAJES)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(context.getString(R.string.notif_recordatorio))
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .apply { cuerpo?.let { setContentText(it) } }
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_RECORDATORIO, aviso)
    }

    /**
     * «PrivChat no puede recibir: ábrelo y desbloquéalo.»
     *
     * Con PIN puesto, si Android mata el proceso el servicio vuelve a
     * arrancar y **se detiene**: la clave del almacén sale del PIN y solo
     * vivía en la memoria del proceso muerto. El teléfono queda sin publicar
     * su onion, o sea inalcanzable, y hasta ahora eso pasaba **en silencio**
     * — la app seguía apareciendo en el gestor de procesos y el usuario solo
     * notaba que no le llegaba nada.
     *
     * Esto no lo arregla, porque no se puede arreglar sin el PIN. Lo que hace
     * es convertir horas de silencio en un toque: es la diferencia entre «no
     * me escribe nadie» y «tengo que abrir la app».
     */
    fun avisarBloqueado(context: Context) {
        val abrir = PendingIntent.getActivity(
            context,
            0,
            Intent(context, ActividadPrincipal::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Con el disfraz, el mismo aviso sin el nombre de la app en el texto.
        val disfraz = disfrazado(context)
        val cuerpoBloqueado = context.getString(if (disfraz) R.string.disfraz_aviso_bloqueado else R.string.notif_bloqueado_cuerpo)
        val aviso = NotificationCompat.Builder(context, CANAL_MENSAJES)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(context.getString(if (disfraz) R.string.disfraz_aviso_bloqueado_titulo else R.string.notif_bloqueado_titulo))
            .setContentText(cuerpoBloqueado)
            .setStyle(NotificationCompat.BigTextStyle().bigText(cuerpoBloqueado))
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .setOngoing(false)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID_BLOQUEADO, aviso)
    }

    /** Solo el aviso de «hace falta el PIN»: los mensajes sin leer se quedan. */
    fun quitarAvisoBloqueado(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID_BLOQUEADO)
    }

    /** Se llama al volver a la app: lo pendiente ya se ha visto. */
    fun limpiar(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(ID_MENSAJE)
        nm.cancel(ID_CANAL)
        nm.cancel(ID_BLOQUEADO)
    }
}
