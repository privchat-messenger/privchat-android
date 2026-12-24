package es.secureaudit.privchat.chat

import android.content.Context

/**
 * Las pocas decisiones de la interfaz que tienen que sobrevivir a un reinicio.
 *
 * Va en `SharedPreferences`, en claro, y no en la base cifrada. No es un
 * descuido: aquí no hay nada del usuario —ni contactos, ni mensajes, ni
 * metadatos de con quién habla—, solo si quiere el servicio encendido. Meterlo
 * en la base cifrada tendría además un efecto feo: haría falta el PIN para
 * poder leer una preferencia que se necesita **antes** de desbloquear nada.
 */
object Preferences {

    private const val FILE = "privchat_ui"
    private const val KEY_BACKGROUND_SERVICE = "background_service_enabled"
    private const val KEY_PARADA = "servicio_parada"
    private const val KEY_EXPORTACION = "mudanza_exportada"
    private const val KEY_BLOQUEO = "servicio_bloqueado_avisado"
    private const val KEY_PARADA_MOTIVO = "servicio_parada_motivo"
    private const val KEY_ARRANQUE = "servicio_arranque"
    private const val KEY_SCREEN_SECURITY = "screen_security_enabled"
    private const val KEY_GUARDAR_DESDE_OTRAS = "guardar_desde_otras"
    private const val KEY_COVER_TRAFFIC = "cover_traffic_enabled"
    private const val KEY_SONIDO_DENTRO = "sonido_dentro_enabled"
    private const val KEY_RECIBIR_LLAMADAS = "recibir_llamadas"
    private const val KEY_LLAMADAS_GENERAL = "llamadas_general"
    private const val KEY_AVISO_DIRECTO_CANAL = "aviso_directo_canal_visto"
    private const val KEY_EN_PERSONA_MINUTOS = "en_persona_minutos"
    private const val KEY_PIN_OFFERED = "pin_offered"
    private const val KEY_APP_LOCK = "app_lock_enabled"
    private const val KEY_APP_LOCK_DELAY = "app_lock_delay_seconds"
    private const val KEY_WIPE_ON_FAILED = "wipe_on_failed_attempts"
    private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
    private const val KEY_NOTIF_SENDER = "notif_show_sender"
    private const val KEY_NOTIF_TEXT = "notif_show_text"
    private const val KEY_TEMA = "tema"
    /** Ajustes → Apariencia (fase 3): el texto de [es.secureaudit.privchat.apariencia.Apariencia]. */
    private const val KEY_APARIENCIA = es.secureaudit.privchat.apariencia.Apariencia.CLAVE
    private const val KEY_PRESENTACION_VISTA = "presentacion_vista"
    private const val KEY_CONDICIONES_ACEPTADAS = "condiciones_aceptadas"
    private const val KEY_MIGRACION2_CONFIRMADA = "migracion2_confirmada"
    private const val KEY_VERSION_AVISAR = "version_nueva_avisar"
    private const val KEY_VERSION_COMPROBADA = "version_nueva_comprobada"
    private const val KEY_VERSION_NUEVA_CODE = "version_nueva_code"
    private const val KEY_VERSION_NUEVA_NOMBRE = "version_nueva_nombre"
    private const val KEY_VERSION_OCULTADA = "version_nueva_ocultada"

    /**
     * Intentos antes de borrar, si el borrado esta activado.
     *
     * Diez y no tres. Tres es lo que uno gasta tecleando mal con el movil en el
     * bolsillo o dejandoselo a alguien un momento, y un borrado accidental de
     * la identidad no tiene vuelta atras. Diez sigue siendo inutil para
     * alguien que quiera probar combinaciones —el PIN pasa por Argon2id, cada
     * intento cuesta— y deja margen a los errores de verdad. Es el mismo numero
     * que usa iOS para lo mismo.
     */
    const val INTENTOS_MAXIMOS = 10

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /**
     * Los ajustes que van en una copia de seguridad (docs/diseno-copia-periodica.md
     * §1.4): los de la persona, no los de este aparato (intentos fallidos,
     * paradas del servicio, presentacion vista, mudanza exportada, la version
     * nueva comprobada...). Como JSON plano; vuelven con [importarJson].
     */
    private val CLAVES_QUE_VIAJAN = listOf(
        KEY_BACKGROUND_SERVICE, KEY_SCREEN_SECURITY, KEY_COVER_TRAFFIC, KEY_SONIDO_DENTRO, KEY_EN_PERSONA_MINUTOS,
        KEY_PIN_OFFERED, KEY_APP_LOCK, KEY_APP_LOCK_DELAY, KEY_WIPE_ON_FAILED, KEY_NOTIF_SENDER, KEY_NOTIF_TEXT,
        KEY_TEMA, KEY_APARIENCIA, KEY_CONDICIONES_ACEPTADAS, KEY_VERSION_AVISAR,
    )

    fun exportarJson(context: Context): String {
        val p = prefs(context)
        val o = org.json.JSONObject()
        for (k in CLAVES_QUE_VIAJAN) {
            val v = p.all[k] ?: continue
            o.put(k, v)
        }
        return o.toString()
    }

    /** Lo contrario, sin pisar lo que no venga. Un JSON ilegible no rompe nada. */
    fun importarJson(context: Context, json: String) {
        if (json.isBlank()) return
        val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return
        prefs(context).edit().apply {
            for (k in CLAVES_QUE_VIAJAN) {
                if (!o.has(k)) continue
                when (val v = o.get(k)) {
                    is Boolean -> putBoolean(k, v)
                    is Int -> putInt(k, v)
                    is Long -> putLong(k, v)
                    is String -> putString(k, v)
                }
            }
            // Una copia del PC (o del iPhone) trae la apariencia con la misma
            // clave, pero el tema allí tiene otra (`escritorio_tema`): sin la
            // clave vieja, el tema que manda es el del texto (§5 del diseño de
            // Apariencia: antes, una copia de otra plataforma perdía el tema).
            if (o.has(KEY_APARIENCIA) && !o.has(KEY_TEMA)) {
                putString(KEY_TEMA, es.secureaudit.privchat.apariencia.Apariencia.de(o.optString(KEY_APARIENCIA)).tema.texto)
            }
        }.apply()
    }

    /**
     * Si el usuario quiere el servicio en segundo plano. Por defecto sí: es lo
     * que hace que los mensajes lleguen con la app cerrada, y apagarlo tiene
     * que ser una decisión suya, no el estado inicial.
     */
    fun backgroundServiceEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BACKGROUND_SERVICE, true)

    fun setBackgroundServiceEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BACKGROUND_SERVICE, enabled).apply()
    }

    // ---- La ultima parada del servicio (1.21.0, docs/diseno-servicio-vigilante.md) ----
    //
    // Sin esto el usuario no puede distinguir «no me escriben» de «no me
    // llegaba»: la notificacion del servicio simplemente no esta y todo
    // parece normal. Es estado local y no viaja a ningun sitio.

    /** `recientes` | `sistema` | `actualizacion` | `usuario` | `tiempo`. */
    fun marcarParada(context: Context, motivo: String) {
        prefs(context).edit()
            .putLong(KEY_PARADA, System.currentTimeMillis() / 1000)
            .putString(KEY_PARADA_MOTIVO, motivo)
            .apply()
    }

    fun marcarArranque(context: Context) {
        prefs(context).edit().putLong(KEY_ARRANQUE, System.currentTimeMillis() / 1000).apply()
    }

    /** (segundos de la parada, motivo) de la ultima parada involuntaria, o null. */
    fun ultimaParada(context: Context): Pair<Long, String>? {
        val p = prefs(context)
        val cuando = p.getLong(KEY_PARADA, 0)
        val motivo = p.getString(KEY_PARADA_MOTIVO, null)
        if (cuando <= 0 || motivo == null || motivo == "usuario") return null
        return cuando to motivo
    }

    /** Cuanto estuvo parado antes del ultimo arranque, en segundos; 0 si no aplica. */
    fun duracionUltimaParada(context: Context): Long {
        val (cuando, _) = ultimaParada(context) ?: return 0
        val arranque = prefs(context).getLong(KEY_ARRANQUE, 0)
        if (arranque <= cuando) return 0
        return arranque - cuando
    }

    fun olvidarParada(context: Context) {
        prefs(context).edit().remove(KEY_PARADA).remove(KEY_PARADA_MOTIVO).apply()
    }

    /**
     * Si el usuario quiere bloquear capturas de pantalla (`FLAG_SECURE`).
     *
     * Por defecto **no**, y la elección no es obvia. Activado, Android impide
     * capturas y grabaciones, y sustituye la miniatura de la app en la vista de
     * recientes por una pantalla en blanco: sin él, el último chat que tuvieras
     * abierto se ve al cambiar de app, y cualquier grabación de pantalla se
     * lleva la conversación entera.
     *
     * Pero apagado por defecto porque bloquea también las capturas que el
     * usuario *quiere* hacer, y esta app no puede saber cuál de los dos casos
     * es el suyo. Encenderlo por su cuenta sería decidir por él en la dirección
     * que más molesta; el que lo necesita de verdad —y sabe por qué— lo
     * enciende una vez y se queda encendido.
     */
    fun screenSecurityEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SCREEN_SECURITY, false)

    fun setScreenSecurityEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SCREEN_SECURITY, enabled).apply()
    }

    /**
     * «Guardar desde otras apps» (fase 2 del diario, docs/diseno-diario-notas.md
     * §5.2): si PrivChat sale en la hoja de compartir del teléfono. Por
     * defecto **no**. Va aquí y no en la base porque el componente se enciende
     * y se apaga con el almacén cerrado (GuardarDesdeOtras.aplicar).
     */
    fun guardarDesdeOtras(context: Context): Boolean =
        prefs(context).getBoolean(KEY_GUARDAR_DESDE_OTRAS, false)

    fun setGuardarDesdeOtras(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_GUARDAR_DESDE_OTRAS, enabled).commit()
    }

    /**
     * Si el usuario quiere trafico de relleno. Por defecto **si**.
     *
     * Encendido por defecto porque es una funcion de privacidad, y una que solo
     * sirve si esta puesta antes de que haga falta: activarla el dia que tienes
     * algo que ocultar es justamente el patron que delata.
     *
     * Pero se puede apagar, y el motivo es honesto: el relleno cuesta del orden
     * de 1 GB al mes de datos moviles, por Tor. En una tarifa cara eso no es un
     * detalle, y obligar a pagarlo sin decirlo seria peor que dejar elegir.
     */
    fun coverTrafficEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_COVER_TRAFFIC, true)

    fun setCoverTrafficEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_COVER_TRAFFIC, enabled).apply()
    }

    /**
     * Si suena un aviso corto cuando entra un mensaje **con la app abierta**.
     *
     * Encendido por defecto: el caso que lo motivó es no enterarse de que ha
     * llegado algo, y un ajuste apagado de fábrica no arregla eso para nadie.
     * Ver [es.secureaudit.privchat.service.SonidoDentro].
     */
    fun sonidoDentroEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SONIDO_DENTRO, true)

    fun setSonidoDentroEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SONIDO_DENTRO, enabled).apply()
    }

    /**
     * «Permitir llamadas»: el ajuste general, que apaga todas. **Encendido por
     * defecto**, porque lo que da permiso es activarlas en cada chat
     * (docs/diseno-videollamadas.md, «Disponibilidad por chat»), y al estrenar
     * no hay ningún chat activado. Es una decisión de este aparato: no viaja en
     * la copia de ajustes.
     */
    fun recibirLlamadas(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LLAMADAS_GENERAL, true)

    /**
     * Si ya se ha leído el aviso de «Ver un directo» de un canal
     * (docs/diseno-llamadas-grupo-y-directos.md §14.8): se enseña antes de
     * entrar la primera vez, y no más. De este aparato; no viaja en la copia.
     */
    fun avisoDirectoCanalVisto(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AVISO_DIRECTO_CANAL, false)

    fun setAvisoDirectoCanalVisto(context: Context) {
        prefs(context).edit().putBoolean(KEY_AVISO_DIRECTO_CANAL, true).apply()
    }

    fun setRecibirLlamadas(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LLAMADAS_GENERAL, enabled).apply()
    }

    /** El «Recibir llamadas» de la 2.27: solo para saber qué contactos dejar activados al migrar. */
    fun recibirLlamadasAntes(context: Context): Boolean =
        prefs(context).getBoolean(KEY_RECIBIR_LLAMADAS, false)

    /** El oyente vivo de [vigilarRecibirLlamadas] (SharedPreferences solo guarda referencias débiles). */
    private var oyenteLlamadas: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null

    /**
     * Avisa cuando cambia «Recibir llamadas»: el motor pone o quita
     * `FLAG_LLAMADAS` sin que Ajustes tenga que conocer los servicios.
     */
    fun vigilarRecibirLlamadas(context: Context, alCambiar: (Boolean) -> Unit) {
        val p = prefs(context)
        oyenteLlamadas?.let { p.unregisterOnSharedPreferenceChangeListener(it) }
        val o = android.content.SharedPreferences.OnSharedPreferenceChangeListener { sp, clave ->
            if (clave == KEY_LLAMADAS_GENERAL) alCambiar(sp.getBoolean(KEY_LLAMADAS_GENERAL, true))
        }
        oyenteLlamadas = o
        p.registerOnSharedPreferenceChangeListener(o)
    }

    /**
     * La duración que la hoja de «En persona» ofrece marcada (15, 60 o 240
     * minutos; docs/diseno-sin-internet.md §7.1). Una hora por defecto. No hay
     * «indefinido»: un modo que no caduca sería un radar (pregunta 3).
     */
    fun enPersonaMinutos(context: Context): Int =
        prefs(context).getInt(KEY_EN_PERSONA_MINUTOS, 60).takeIf { it in listOf(15, 60, 240) } ?: 60

    fun setEnPersonaMinutos(context: Context, minutos: Int) {
        prefs(context).edit().putInt(KEY_EN_PERSONA_MINUTOS, minutos).apply()
    }

    /**
     * Si ya se ofrecio poner un PIN al empezar.
     *
     * Se ofrece **una vez** y no se vuelve a insistir. Una app que repite la
     * misma peticion en cada arranque no consigue que la gente se lo piense:
     * consigue que aprenda a descartarla sin leerla, y con ella el resto de
     * avisos de la app.
     */
    fun pinOffered(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PIN_OFFERED, false)

    fun setPinOffered(context: Context) {
        prefs(context).edit().putBoolean(KEY_PIN_OFFERED, true).apply()
    }

    /** La presentacion de bienvenida (1.18.0) ya se vio y se marco «no volver a mostrar». */
    fun presentacionVista(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PRESENTACION_VISTA, false)

    /**
     * El usuario ha leido la pantalla de la 2.0 y ha pulsado «crear mi
     * identidad nueva» (docs/diseno-firmas-postcuanticas.md §7.1). Solo
     * entonces `PrivChatServices.create` migra; hasta entonces lanza
     * `MigracionPendienteException` y la app enseña la pantalla.
     */
    fun migracion2Confirmada(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MIGRACION2_CONFIRMADA, false)

    fun setMigracion2Confirmada(context: Context, confirmada: Boolean) {
        prefs(context).edit().putBoolean(KEY_MIGRACION2_CONFIRMADA, confirmada).apply()
    }

    fun setPresentacionVista(context: Context, vista: Boolean) {
        prefs(context).edit().putBoolean(KEY_PRESENTACION_VISTA, vista).apply()
    }

    /**
     * Las condiciones de uso estan aceptadas (2.13.0, pauta 1.2 de la App
     * Store llevada a todas las plataformas). Hasta entonces la app no pasa
     * de esa pantalla (`ui/Condiciones.kt`).
     */
    fun condicionesAceptadas(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CONDICIONES_ACEPTADAS, false)

    fun setCondicionesAceptadas(context: Context) {
        prefs(context).edit().putBoolean(KEY_CONDICIONES_ACEPTADAS, true).apply()
    }

    /**
     * Si hay que volver a pedir el PIN al recuperar la app. Por defecto **si**,
     * y solo tiene efecto si hay PIN puesto.
     *
     * Encendido por defecto porque es lo que cualquiera espera de un PIN, y
     * porque el hueco que tapa —alguien coge tu movil desbloqueado— es la
     * amenaza mas frecuente con diferencia. Ver [AppLock] para lo que este
     * bloqueo es y lo que no es.
     */
    fun appLockEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_APP_LOCK, true)

    fun setAppLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_APP_LOCK, enabled).apply()
    }

    /**
     * Los plazos que ofrece «Bloquear al cabo de» (lote de endurecimiento,
     * punto 3; idea de Molly §3.3): al instante, 30 s, 1 min y 5 min. Se
     * cuentan desde que la app se va al fondo o se apaga la pantalla, con el
     * reloj monotonico ([AppLock]), y se cancelan si la app vuelve antes.
     */
    val PLAZOS_BLOQUEO: List<Int> = listOf(0, 30, 60, 300)

    /**
     * Segundos en segundo plano antes de bloquear. Por defecto 60.
     *
     * No cero: cambiar a otra app un momento —el selector de archivos, mirar
     * una notificacion— dejaria la pantalla de PIN delante al volver, y una
     * proteccion que estorba cada dos minutos se acaba apagando. Hasta el
     * lote de endurecimiento este valor existia pero no tenia interfaz: era
     * un minuto para todos. Ahora lo elige la persona en Ajustes; «al
     * instante» esta entre las opciones y bajar la proteccion (alargar el
     * plazo) pide el PIN, como toda bajada (decision 26).
     *
     * Un valor guardado que no este en [PLAZOS_BLOQUEO] cae en el de por
     * defecto: nunca en un plazo que nadie eligio.
     */
    fun appLockDelaySeconds(context: Context): Int =
        prefs(context).getInt(KEY_APP_LOCK_DELAY, 60).takeIf { it in PLAZOS_BLOQUEO } ?: 60

    fun setAppLockDelaySeconds(context: Context, seconds: Int) {
        require(seconds in PLAZOS_BLOQUEO) { "Plazo de bloqueo fuera de las opciones: $seconds" }
        prefs(context).edit().putInt(KEY_APP_LOCK_DELAY, seconds).apply()
    }

    /**
     * Si tras [INTENTOS_MAXIMOS] PIN fallidos hay que destruirlo todo. Por
     * defecto **no**: es una funcion que se elige, no una que te encuentras.
     */
    fun wipeOnFailedAttempts(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WIPE_ON_FAILED, false)

    fun setWipeOnFailedAttempts(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_WIPE_ON_FAILED, enabled).apply()
    }

    /**
     * PIN fallidos seguidos. Persiste a proposito: si viviera solo en memoria,
     * bastaria con matar la app entre intentos para no gastar ninguno.
     */
    fun intentosFallidos(context: Context): Int =
        prefs(context).getInt(KEY_FAILED_ATTEMPTS, 0)

    fun setIntentosFallidos(context: Context, n: Int) {
        prefs(context).edit().putInt(KEY_FAILED_ATTEMPTS, n).apply()
    }

    /**
     * Si la notificacion de mensaje nuevo dice de quien es. Por defecto **no**.
     *
     * Y lo mismo para [notifyShowText]. El motivo esta en [Notificaciones]: una
     * notificacion local no sale del telefono, pero la leen las aplicaciones
     * con permiso de escucha, que en un Android con servicios de Google ya son
     * dos de fabrica. Por defecto no se les entrega nada nuevo.
     */
    fun notifyShowSender(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIF_SENDER, false)

    fun setNotifyShowSender(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIF_SENDER, enabled).apply()
    }

    fun notifyShowText(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIF_TEXT, false)

    fun setNotifyShowText(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTIF_TEXT, enabled).apply()
    }

    /**
     * Aspecto: [TEMA_SISTEMA] (por defecto desde la 2.14.0), [TEMA_CLARO] o
     * [TEMA_OSCURO].
     *
     * Hasta la 2.13.0 el de por defecto era el oscuro, a proposito (una
     * pantalla clara se lee desde tres asientos mas alla). El 03-10-2026 el
     * usuario decidio que por defecto se siga al sistema, como hacen las
     * demas mensajerias, y que solo cambie si la persona lo cambia: quien ya
     * eligio un tema lo conserva (esta guardado); quien nunca toco el ajuste
     * pasa a «sistema». El claro existe desde la 1.11.2; se elige en «Mi
     * identidad». Va en SharedPreferences como el resto: hace falta antes de
     * desbloquear nada, porque la pantalla del PIN tambien se pinta con el
     * tema.
     */
    const val TEMA_OSCURO = "oscuro"
    const val TEMA_CLARO = "claro"
    const val TEMA_SISTEMA = "sistema"

    fun tema(context: Context): String =
        prefs(context).getString(KEY_TEMA, TEMA_SISTEMA) ?: TEMA_SISTEMA

    fun setTema(context: Context, tema: String) {
        prefs(context).edit().putString(KEY_TEMA, tema).apply()
    }

    /**
     * Ajustes → Apariencia entero (fase 3 de docs/diseno-apariencia.md, §5).
     * Va en SharedPreferences como el tema, por lo mismo: la pantalla del PIN
     * se pinta con él. El tema sigue en su clave de siempre, que manda (ver
     * [es.secureaudit.privchat.apariencia.Apariencia.de]): una versión vieja,
     * o una copia vieja restaurada, lo siguen entendiendo.
     */
    fun apariencia(context: Context): es.secureaudit.privchat.apariencia.Apariencia {
        val p = prefs(context)
        return es.secureaudit.privchat.apariencia.Apariencia.de(p.getString(KEY_APARIENCIA, null), p.getString(KEY_TEMA, null))
            .also { aplicarReloj(context, it) }
    }

    /**
     * El reloj de la app (24 h o a. m./p. m.) sale de la apariencia: se le da
     * al núcleo, que es quien pinta las horas, cada vez que se lee o se guarda.
     * «El del sistema» es lo que diga el teléfono en ese momento.
     */
    private fun aplicarReloj(context: Context, a: es.secureaudit.privchat.apariencia.Apariencia) {
        es.secureaudit.p2pmsg.comun.FormatoDeHora.sistemaDoce = !android.text.format.DateFormat.is24HourFormat(context)
        es.secureaudit.p2pmsg.comun.FormatoDeHora.eleccion = a.hora
    }

    fun setApariencia(context: Context, apariencia: es.secureaudit.privchat.apariencia.Apariencia) {
        prefs(context).edit()
            .putString(KEY_APARIENCIA, apariencia.texto())
            .putString(KEY_TEMA, apariencia.tema.texto)
            .apply()
        aplicarReloj(context, apariencia)
    }

    // ---- La apariencia tras un borrado (21-11-2026, docs/implementacion.md §4.147) ----
    //
    // El PIN de pánico y «Borrar todo» dejan la apariencia como en una
    // instalación nueva: sin las claves, no con un texto por defecto. Con ella
    // se va el color del icono (Disfraz.alBarrerApariencia lo devuelve al
    // verde). El resto de `privchat_ui` no se toca aquí.

    /**
     * Sube cuando la raíz tiene que releer la apariencia del fichero: la
     * tiene copiada en memoria desde `onCreate` y nada más la relee. Estado
     * de Compose en un objeto, como `AppLock.bloqueoPedido`.
     */
    val aparienciaReleida = androidx.compose.runtime.mutableIntStateOf(0)

    @Volatile private var aparienciaBarrida = false

    /**
     * Quita la apariencia guardada. [conservarTema]: tras el pánico con el
     * disfraz queda una calculadora sola, que no debe cambiar de claro a
     * oscuro al teclear ese PIN. `commit()`: se llama fuera del hilo
     * principal y no debe perderse si el proceso muere justo después.
     */
    fun barrerApariencia(context: Context, conservarTema: Boolean = false) {
        val editor = prefs(context).edit().remove(KEY_APARIENCIA)
        if (!conservarTema) editor.remove(KEY_TEMA)
        editor.commit()
        aparienciaBarrida = true
    }

    /**
     * Con la carga nueva ya hecha, en el hilo principal: que la raíz relea,
     * solo si hubo barrido. Devuelve si lo hubo.
     */
    fun releerAparienciaSiSeBarrio(): Boolean {
        if (!aparienciaBarrida) return false
        aparienciaBarrida = false
        aparienciaReleida.intValue++
        return true
    }

    // ---- La ultima mudanza exportada (1.23.0, docs/diseno-mudanza-identidad.md §5) ----
    //
    // Con esto la pantalla puede recordar que hay una copia por ahi. No es
    // burocracia: dos telefonos con la misma identidad avanzan el mismo
    // ratchet por separado y le rompen la conversacion al contacto, que no
    // ha hecho nada. La app no puede impedirlo, asi que al menos lo dice.
    fun marcarExportacion(context: Context) {
        prefs(context).edit().putLong(KEY_EXPORTACION, System.currentTimeMillis() / 1000).apply()
    }

    /** Epoch en segundos de la ultima exportacion, o null si nunca. */
    fun ultimaExportacion(context: Context): Long? =
        prefs(context).getLong(KEY_EXPORTACION, 0L).takeIf { it > 0 }

    fun olvidarExportacion(context: Context) {
        prefs(context).edit().remove(KEY_EXPORTACION).apply()
    }

    // ---- El aviso de version nueva del APK directo (lote de endurecimiento, punto 4) ----
    //
    // Solo tiene sentido en la copia que NO viene de Google Play: esa la
    // actualiza Play. La comprobacion va por Tor, como mucho una vez al dia,
    // y aqui solo se guarda cuando se miro y que dijo. Nada de esto sale del
    // telefono (docs/implementacion.md §4.119).

    /** Si la persona quiere que se le avise de versiones nuevas. Encendido por defecto. */
    fun versionNuevaAvisar(context: Context): Boolean =
        prefs(context).getBoolean(KEY_VERSION_AVISAR, true)

    fun setVersionNuevaAvisar(context: Context, avisar: Boolean) {
        prefs(context).edit().putBoolean(KEY_VERSION_AVISAR, avisar).apply()
    }

    /** Epoch (ms) de la ultima comprobacion, 0 si nunca. Reloj de pared: para una cadencia diaria basta. */
    fun versionNuevaComprobada(context: Context): Long =
        prefs(context).getLong(KEY_VERSION_COMPROBADA, 0L)

    /** Lo que dijo la web la ultima vez: (versionCode, nombre) o null si no habia nada mas nuevo. */
    fun versionNueva(context: Context): Pair<Int, String>? {
        val p = prefs(context)
        val code = p.getInt(KEY_VERSION_NUEVA_CODE, 0)
        val nombre = p.getString(KEY_VERSION_NUEVA_NOMBRE, null)
        return if (code > 0 && !nombre.isNullOrBlank()) code to nombre else null
    }

    fun marcarVersionComprobada(context: Context, nueva: Pair<Int, String>?, ahoraMs: Long = System.currentTimeMillis()) {
        prefs(context).edit()
            .putLong(KEY_VERSION_COMPROBADA, ahoraMs)
            .putInt(KEY_VERSION_NUEVA_CODE, nueva?.first ?: 0)
            .putString(KEY_VERSION_NUEVA_NOMBRE, nueva?.second)
            .apply()
    }

    /** El versionCode que la persona ya vio y no quiere seguir viendo en la lista. */
    fun versionOcultada(context: Context): Int = prefs(context).getInt(KEY_VERSION_OCULTADA, 0)

    fun setVersionOcultada(context: Context, versionCode: Int) {
        prefs(context).edit().putInt(KEY_VERSION_OCULTADA, versionCode).apply()
    }

    // ---- El aviso de «hace falta el PIN para recibir» (1.24.0) ----
    //
    // Una sola vez por caida, no cada cuarto de hora: el usuario ya lo sabe
    // en cuanto lo lee, y repetirlo cada 15 minutos seria castigarle por algo
    // que no puede evitar.

    /** true si toca avisar (no se habia avisado de ESTA caida). */
    fun marcarBloqueo(context: Context): Boolean {
        val p = prefs(context)
        if (p.getBoolean(KEY_BLOQUEO, false)) return false
        p.edit().putBoolean(KEY_BLOQUEO, true).apply()
        return true
    }

    /** El servicio ha vuelto: la proxima caida vuelve a avisar. */
    fun olvidarBloqueo(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(KEY_BLOQUEO, false)) p.edit().remove(KEY_BLOQUEO).apply()
    }
}
