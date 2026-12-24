package es.secureaudit.privchat.disfraz

import android.app.Activity
import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import es.secureaudit.privchat.R
import es.secureaudit.privchat.apariencia.Acento

/**
 * El disfraz de calculadora (docs/diseno-calculadora.md, Android, variante A).
 *
 * Es **interfaz y manifiesto**, nada más: el PIN sigue siendo la llave, el
 * almacén sigue cifrado igual y el cable no cambia ni un byte. Lo único nuevo
 * es qué nombre e icono enseña el lanzador (dos `activity-alias`, §6.1) y
 * qué pantalla recibe el PIN (la calculadora, `ui/CalculadoraScreen.kt`).
 *
 * ## Un fichero aparte, que el borrado no toca (Apéndice D.3)
 *
 * Las preferencias del disfraz no van en `privchat_ui` sino en su propio
 * fichero, y ni `factoryReset` ni el PIN de pánico lo tocan: un disfraz que
 * desaparece justo después del pánico delata. Tras el PIN de pánico el
 * lanzador se queda en «Calculadora» y la pantalla es una calculadora que
 * calcula y **no abre nada** ([soloCalculadora]): no hay PIN ni identidad
 * detrás, no es un señuelo. Para volver a usar PrivChat hay que desinstalar
 * y reinstalar, y se dice al activarlo.
 *
 * Va en claro, como el contador de intentos de AppLock: hay que leerlo antes
 * de abrir el almacén, para saber qué pantalla se compone con él cerrado. No
 * dice nada que el estado del componente del lanzador (del sistema) no diga.
 * No viaja en la copia ni en la mudanza (no está en `CLAVES_QUE_VIAJAN`).
 */
object Disfraz {

    private const val FICHERO = "privchat_disfraz"
    private const val K_PUESTO = "puesto"
    private const val K_SOLO = "solo_calculadora"
    private const val K_FALLOS = "fallos"
    private const val K_PARED = "fallo_pared_ms"
    private const val K_MONO = "fallo_mono_ms"
    /** La app abrió otra pantalla y aún no ha vuelto delante; sobrevive a la muerte del proceso. */
    private const val K_ABRIO_OTRA = "abrio_otra"

    /** Los dos alias del manifiesto. `.MainActivity` es el nombre de siempre (§6.1). */
    private const val ALIAS_PRIVCHAT = "es.secureaudit.privchat.MainActivity"
    private const val ALIAS_CALCULADORA = "es.secureaudit.privchat.Calculadora"

    /**
     * El estado para la interfaz (Compose lo observa): la tarjeta de Ajustes,
     * la puerta de PrivChatRoot y la de la lista. Se carga en [iniciar].
     */
    val puestoUi = mutableStateOf(false)
    val soloCalculadoraUi = mutableStateOf(false)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FICHERO, Context.MODE_PRIVATE)

    /** Se llama al crear la actividad, antes de componer nada. */
    fun iniciar(context: Context) {
        puestoUi.value = puesto(context)
        soloCalculadoraUi.value = soloCalculadora(context)
    }

    /**
     * Si el disfraz está puesto: lo dice el fichero, no el lanzador (que se
     * conmuta más tarde, al irse al fondo: [aplicarLanzador]). Un fichero que
     * no se puede leer cuenta como puesto: un estado ilegible no desbloquea
     * (Apéndice D), y ante la duda la puerta es la calculadora.
     */
    fun puesto(context: Context): Boolean =
        runCatching { prefs(context).getBoolean(K_PUESTO, false) }.getOrDefault(true)

    /** Tras el PIN de pánico con el disfraz puesto: una calculadora y nada más (D.3). */
    fun soloCalculadora(context: Context): Boolean =
        runCatching { prefs(context).getBoolean(K_SOLO, false) }.getOrDefault(true)

    /**
     * Pone el disfraz. Quien llama ya ha comprobado el PIN (y con él, que se
     * puede teclear en la calculadora, D.2). La cuenta del retardo vuelve a
     * cero: la hoja acaba de comprobar el PIN bueno, que es exactamente lo
     * que pone la cuenta a cero en la calculadora, y así «Probarlo ahora»
     * nunca cae en un retardo heredado de un disfraz anterior
     * (docs/diagnostico-fluidez-calculadora.md §7.10).
     */
    fun poner(context: Context) {
        prefs(context).edit()
            .putBoolean(K_PUESTO, true)
            .remove(K_FALLOS).remove(K_PARED).remove(K_MONO)
            .commit()
        puestoUi.value = true
        es.secureaudit.privchat.service.PrivChatService.republicarAviso(context)
        // Con el disfraz, PrivChat no sale en la hoja de compartir (diario, §5.2).
        es.secureaudit.privchat.GuardarDesdeOtras.aplicar(context)
    }

    /** Quita el disfraz (con el PIN, o al quitar el PIN). La cuenta del retardo se va con él. */
    fun quitar(context: Context) {
        prefs(context).edit()
            .putBoolean(K_PUESTO, false)
            .remove(K_FALLOS).remove(K_PARED).remove(K_MONO)
            .commit()
        puestoUi.value = false
        es.secureaudit.privchat.service.PrivChatService.republicarAviso(context)
        // Sin disfraz, «Guardar desde otras apps» vuelve si estaba encendido.
        es.secureaudit.privchat.GuardarDesdeOtras.aplicar(context)
    }

    /**
     * El PIN de pánico con el disfraz puesto (D.3). Se marca ANTES del
     * borrado: si el proceso muere a mitad, lo que queda es una calculadora,
     * no un PrivChat de estreno detrás de un icono de calculadora.
     */
    fun marcarSoloCalculadora(context: Context) {
        prefs(context).edit().putBoolean(K_SOLO, true).putBoolean(K_PUESTO, true).commit()
        soloCalculadoraUi.value = true
        puestoUi.value = true
    }

    /**
     * Coherencia al abrir el almacén: disfraz puesto sin PIN (un borrado
     * hecho a propósito desde dentro, o una copia restaurada sin PIN) no
     * tiene secuencia que teclear, y se quita como al quitar el PIN. Tras el
     * pánico no se llega aquí: con [soloCalculadora] no se abre nada.
     */
    fun alAbrirAlmacen(context: Context, hayPin: Boolean) {
        if (!hayPin && !soloCalculadora(context) && puesto(context)) {
            Log.i(TAG, "Disfraz sin PIN: se quita")
            quitar(context)
        }
    }

    // ------------------------------------------------------------ el retardo

    /** La cuenta del retardo (Apéndice D.1), en el mismo fichero: el borrado no la toca. */
    private val almacenRetardo = object : PuertaSecreta.Almacen {
        @Volatile var contexto: Context? = null

        override fun leer(): PuertaSecreta.Estado {
            val c = contexto ?: return PuertaSecreta.Estado(PuertaSecreta.TOPE_FALLOS)
            return runCatching {
                val p = prefs(c)
                PuertaSecreta.Estado(p.getInt(K_FALLOS, 0), p.getLong(K_PARED, 0), p.getLong(K_MONO, 0))
            }.getOrDefault(PuertaSecreta.Estado(PuertaSecreta.TOPE_FALLOS))
        }

        override fun escribir(estado: PuertaSecreta.Estado) {
            val c = contexto ?: return
            prefs(c).edit()
                .putInt(K_FALLOS, estado.fallos)
                .putLong(K_PARED, estado.paredMs)
                .putLong(K_MONO, estado.monotonicoMs)
                .commit()
        }
    }

    /** Una sola puerta por proceso: «comprobando» tiene que ser el mismo para todas las pantallas. */
    fun puerta(context: Context): PuertaSecreta {
        almacenRetardo.contexto = context.applicationContext
        return puertaUnica
    }

    private val puertaUnica by lazy { PuertaSecreta(almacenRetardo) }

    // ------------------------------------------------------------ el lanzador

    /**
     * Pone el lanzador de acuerdo con el fichero. Se llama al irse la
     * actividad al fondo (`onStop`, por [alIrseAlFondo]) y desde el servicio
     * ([aplicarLanzadorSiNadieMira]), **no** al tocar el interruptor: visto en
     * el emulador (Android 16) el 26-10-2026, deshabilitar el alias con el
     * que se lanzó la tarea **cierra la tarea** aunque se use
     * `DONT_KILL_APP` (el proceso y el servicio siguen vivos). Hecho con la
     * app delante, la persona vería cerrarse PrivChat de golpe al pulsar
     * «Disfrazar». Al irse al fondo nadie lo ve: la próxima vez se abre desde
     * el icono nuevo. Mientras tanto la puerta ya es la calculadora, porque
     * [puesto] mira el fichero.
     *
     * Precisado el 21-11-2026: lo que cierra la tarea es el DISABLED
     * explícito de `.MainActivity`; un alias que vuelve a DEFAULT no la
     * cierra (ver «el color: cuándo se conmuta», más abajo). El disfraz
     * sigue como aquí se cuenta; el color del icono va por [aplicarColor].
     */
    fun aplicarLanzador(context: Context) {
        runCatching {
            val app = context.applicationContext
            val querido = aliasQuerido(app)
            if (calculadoraDePorMedio(app, querido)) {
                // El disfraz, como siempre: en cuanto la app deja de verse.
                if (!cuadra(app, querido)) conmutarLanzador(app, querido)
            } else {
                // Solo cambia el color: con más cuidado ([aplicarColor]).
                aplicarColor(app)
            }
        }.onFailure { Log.w(TAG, "No se pudo conmutar el lanzador", it) }
    }

    /**
     * Al irse la actividad al fondo (`onStop`, no en un giro). Apunta desde
     * cuándo y por qué dejó de verse, que es lo que mira [aplicarColor], y
     * pone el lanzador al día.
     */
    fun alIrseAlFondo(context: Context) {
        val app = context.applicationContext
        if (aLaVista.get() == 0) {
            val ahora = SystemClock.elapsedRealtime()
            ocultaDesdeMs = ahora
            sigueDentro = EsperaDelColor.sigueDentro(pantallaEnUso(app), abrioOtra)
        }
        aplicarLanzador(app)
    }

    /**
     * La app abre otra pantalla encima (un selector de archivos, un enlace,
     * compartir, Ajustes del sistema): el `onStop` que venga es por ella, la
     * persona no se ha ido. Lo llama la actividad en `startActivityForResult`
     * y se olvida al volver delante ([alVolverAlFrente]). Se guarda también
     * en el fichero: si el sistema mata el proceso mientras la persona está
     * en lo que abrió la app, el que arranque el servicio no debe conmutar.
     *
     * Límite conocido: si la persona se va desde lo que abrió la app (pulsa
     * Inicio en el navegador o con la hoja de compartir delante), el color
     * no cambia hasta que vuelva a la app y salga.
     */
    fun alAbrirOtraPantalla(context: Context) {
        abrioOtra = true
        runCatching { prefs(context).edit().putBoolean(K_ABRIO_OTRA, true).apply() }
    }

    /** `onResume`: la app vuelve a estar delante; lo que abrió ya se cerró (o no llegó a taparla). */
    fun alVolverAlFrente(context: Context) {
        abrioOtra = false
        runCatching {
            val p = prefs(context)
            if (p.getBoolean(K_ABRIO_OTRA, false)) p.edit().remove(K_ABRIO_OTRA).apply()
        }
    }

    private fun abrioOtraGuardada(context: Context): Boolean =
        runCatching { prefs(context).getBoolean(K_ABRIO_OTRA, false) }.getOrDefault(false)

    // 2.24.2: el lanzador también fuera de onStop. Visto en el teléfono ROOT
    // el 30-10-2026: tras quitar el PIN (y con él el disfraz) el icono seguía
    // siendo «Calculadora», porque el proceso murió con la app delante (un
    // ANR) y onStop no llegó nunca. Ahora se corrige además al abrir, si la
    // tarea NO se abrió con el icono que hay que apagar, y desde el servicio
    // cuando ninguna pantalla está a la vista.

    /** Pantallas a la vista (onStart/onStop); un giro no cuenta como salir. */
    private val aLaVista = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var cambiandoConfiguracion = false

    fun alVerse() {
        if (cambiandoConfiguracion) cambiandoConfiguracion = false else aLaVista.incrementAndGet()
        // Ha vuelto: el cambio de color que esperaba a que nadie mirase sigue esperando.
        sigueDentro = false
        principal.removeCallbacks(reintentoDelColor)
    }

    fun alOcultarse(porCambioDeConfiguracion: Boolean) {
        if (porCambioDeConfiguracion) {
            cambiandoConfiguracion = true
        } else {
            // Antes de bajar el contador: el tick del servicio que se cuele
            // entre esto y alIrseAlFondo tiene que ver la espera entera, no
            // la hora de la salida anterior.
            ocultaDesdeMs = SystemClock.elapsedRealtime()
            aLaVista.updateAndGet { maxOf(0, it - 1) }
        }
    }

    /** Lo que pide el fichero: la calculadora en el lanzador o no. */
    private fun quiereCalculadora(context: Context): Boolean =
        prefs(context).getBoolean(K_PUESTO, false) || prefs(context).getBoolean(K_SOLO, false)

    /**
     * Al crear la actividad. Si el lanzador no cuadra con el fichero (y con
     * el color del icono) y ninguno de los iconos que habría que apagar es el
     * que abrió esta tarea, se conmuta ya: apagar otro alias no cierra nada.
     * Si lo es, se deja para onStop, como siempre ([aplicarLanzador]).
     */
    fun aplicarLanzadorAlAbrir(context: Context, abiertaCon: String?, esRaiz: Boolean) {
        runCatching {
            if (!esRaiz) return
            val querido = aliasQuerido(context)
            if (cuadra(context, querido)) return
            val seApagarian = todosLosAlias().filter { it != querido && encendido(context, it) }
            if (abiertaCon == null || abiertaCon in seApagarian) return
            Log.i(TAG, "El lanzador no cuadraba al abrir: se corrige")
            conmutarLanzador(context, querido)
        }.onFailure { Log.w(TAG, "No se pudo conmutar el lanzador al abrir", it) }
    }

    /** Desde el servicio: solo si ninguna pantalla de la app está a la vista. */
    fun aplicarLanzadorSiNadieMira(context: Context) {
        if (aLaVista.get() == 0 && !cambiandoConfiguracion) aplicarLanzador(context)
    }

    /** Para las pruebas: el contador de pantallas a la vista a cero. */
    internal fun olvidarVistaParaPruebas() {
        aLaVista.set(0)
        cambiandoConfiguracion = false
        ocultaDesdeMs = 0L
        sigueDentro = false
        abrioOtra = false
        principal.removeCallbacks(reintentoDelColor)
    }

    // ------------------------------------- el color: cuándo se conmuta
    //
    // 21-11-2026 (docs/implementacion.md §4.147, «Arreglos en Android»). El
    // color del icono se conmutaba como el disfraz, en cuanto la actividad se
    // paraba. Visto en el emulador (Android 16): `onStop` también llega cuando
    // un selector de archivos tapa la app o se apaga la pantalla, y entonces
    // la tarea se cerraba delante de la persona (el selector desaparecía a los
    // 2 s; al encender la pantalla, el inicio). La causa, comprobada: apagar
    // `.MainActivity` es un DISABLED explícito, y el sistema quita las tareas
    // cuya intención base es un componente deshabilitado así; la intención
    // base de una tarea no se puede cambiar desde la app (lanzar otro alias
    // encima la deja igual). Un alias de color se apaga volviendo a DEFAULT:
    // el sistema NO quita su tarea, pero queda con una intención base apagada
    // (ficha de recientes sin nombre ni icono; tras reiniciar, «App isn't
    // available»).
    //
    // Por eso el color solo se conmuta cuando la persona se ha ido de verdad
    // de la app ([EsperaDelColor]), y entonces se quita también la tarea que
    // quedó colgando de un alias apagado: de verde a color y de color a color
    // pasa lo mismo.

    /** Reloj de arranque al quedarse la app sin pantallas a la vista; 0 = este proceso no ha tenido ninguna. */
    @Volatile private var ocultaDesdeMs = 0L

    /** Dejó de verse, pero la persona sigue en la app (pantalla apagada, o algo que abrió la propia app). */
    @Volatile private var sigueDentro = false

    /** La app abrió otra pantalla encima y aún no ha vuelto delante. */
    @Volatile private var abrioOtra = false

    /** El plazo y el tick del servicio no conmutan a la vez. */
    private val cerrojoColor = Any()

    @Volatile private var contextoApp: Context? = null
    private val principal by lazy { Handler(Looper.getMainLooper()) }

    /**
     * Para cuándo está citado [reintentoDelColor], en el reloj que sigue
     * contando con el teléfono dormido (el del Handler, no).
     */
    @Volatile private var citadoParaMs = 0L

    /**
     * Acabada la espera se mira otra vez, con la guarda de «nadie mira»
     * (mientras tanto pudo ponerse el disfraz con la app delante). Si llega
     * con retraso es que el proceso estuvo parado o el teléfono dormido, y lo
     * ha despertado, quizá, la propia persona al volver a la app: se da otro
     * segundo para que su `onStart` pase antes y lo cancele ([alVerse]).
     */
    private val reintentoDelColor = object : Runnable {
        override fun run() {
            val app = contextoApp ?: return
            if (SystemClock.elapsedRealtime() - citadoParaMs > 1_000L) {
                citar(1_000L)
                return
            }
            aplicarLanzadorSiNadieMira(app)
        }
    }

    private fun citar(dentroDeMs: Long) {
        principal.removeCallbacks(reintentoDelColor)
        citadoParaMs = SystemClock.elapsedRealtime() + dentroDeMs
        principal.postDelayed(reintentoDelColor, dentroDeMs)
    }

    /** Con la calculadora puesta, por poner o por quitar, manda el disfraz y nada de esto se aplica. */
    private fun calculadoraDePorMedio(context: Context, querido: String): Boolean =
        querido == ALIAS_CALCULADORA || encendido(context, ALIAS_CALCULADORA)

    private fun pantallaEnUso(context: Context): Boolean = runCatching {
        val energia = context.getSystemService(PowerManager::class.java)
        val bloqueo = context.getSystemService(KeyguardManager::class.java)
        energia.isInteractive && !bloqueo.isKeyguardLocked
    }.getOrDefault(true)

    /** Otra app (un selector de archivos, la cámara) está encima de una tarea nuestra: la persona sigue en ella. */
    private fun tareaTapada(context: Context): Boolean = runCatching {
        val gestor = context.getSystemService(ActivityManager::class.java)
        gestor.appTasks.any { tarea ->
            val encima = tarea.taskInfo?.topActivity
            encima != null && encima.packageName != context.packageName
        }
    }.getOrDefault(false)

    private fun esperaDelColor(context: Context): Long = EsperaDelColor.espera(
        vistas = aLaVista.get(),
        girando = cambiandoConfiguracion,
        ocultaDesdeMs = ocultaDesdeMs,
        ahoraMs = SystemClock.elapsedRealtime(),
        // En un proceso sin pantallas, lo que quedó apuntado antes de morir el anterior.
        sigueDentro = sigueDentro || (ocultaDesdeMs == 0L && abrioOtraGuardada(context)),
        pantallaEnUso = { pantallaEnUso(context) },
        tareaTapada = { tareaTapada(context) },
    )

    /**
     * El lanzador cuando solo cambia el color. Se llama al irse la app y en
     * cada vuelta del servicio; si aún no toca, no hace nada (o se cita a sí
     * mismo para cuando acabe la espera).
     */
    private fun aplicarColor(app: Context): Unit = synchronized(cerrojoColor) {
        // Dentro del cerrojo: un borrado pudo barrer la apariencia justo antes
        // ([alBarrerApariencia]) y no hay que volver a poner el color viejo.
        val querido = aliasQuerido(app)
        if (calculadoraDePorMedio(app, querido)) return
        val pendiente = !cuadra(app, querido)
        val espera = esperaDelColor(app)
        if (espera == EsperaDelColor.NO_AHORA) return
        if (espera > 0) {
            // También sin cambio pendiente: puede quedar una tarea que quitar.
            contextoApp = app
            citar(espera + 50)
            return
        }
        if (pendiente) {
            Log.i(TAG, "Color del icono: se conmuta el lanzador")
            conmutarLanzador(app, querido)
        }
        quitarTareasColgadas(app)
    }

    /**
     * Tras barrer la apariencia en un borrado (PIN de pánico, «Borrar todo»):
     * el icono vuelve al verde **ya**, con la app delante, para que al salir
     * el lanzador ya lo enseñe verde y no cambie de color a la vista. Se
     * puede: encender `.MainActivity` y dejar un color en DEFAULT no
     * deshabilita nada de forma explícita y no cierra ninguna tarea. La que
     * queda abierta, colgando del color apagado, se quita cuando la persona
     * se vaya ([aplicarColor]). Con la calculadora de por medio no se toca.
     */
    fun alBarrerApariencia(context: Context) {
        runCatching {
            val app = context.applicationContext
            val querido = aliasQuerido(app)
            if (querido != ALIAS_PRIVCHAT || calculadoraDePorMedio(app, querido)) return
            synchronized(cerrojoColor) {
                if (!cuadra(app, querido)) {
                    Log.i(TAG, "Apariencia barrida: el icono vuelve al verde")
                    conmutarLanzador(app, querido)
                }
            }
        }.onFailure { Log.w(TAG, "No se pudo devolver el icono al verde", it) }
    }

    /**
     * Acabado un borrado entero (claves, ficheros): se vuelve a mirar el
     * lanzador poco después. Si la persona se fue de la app durante el
     * pánico, su salida ya pasó con el color viejo y el servicio está parado:
     * sin esto nadie quitaría la tarea que quedó colgando del color apagado.
     * No es inmediato para no destruir la actividad antes de que su
     * corrutina acabe el borrado (AppLock.olvidar). Con la calculadora de
     * por medio no se toca: el disfraz va por su camino.
     */
    fun trasElBorrado(context: Context) {
        runCatching {
            val app = context.applicationContext
            if (calculadoraDePorMedio(app, aliasQuerido(app))) return
            contextoApp = app
            citar(LIMPIEZA_TRAS_BORRADO_MS)
        }.onFailure { Log.w(TAG, "No se pudo citar la limpieza tras el borrado", it) }
    }

    private const val LIMPIEZA_TRAS_BORRADO_MS = 1_500L

    /**
     * Quita las tareas de la app cuya intención base es un alias de color
     * apagado. La de `.MainActivity` la quita el sistema al deshabilitarlo;
     * las de un color (y la que quedó abierta al volver al verde tras un
     * borrado) no, y su ficha de recientes ya no se puede abrir bien. La de
     * la calculadora no se toca: es del disfraz.
     */
    private fun quitarTareasColgadas(app: Context) {
        runCatching {
            val alias = Acento.entries.map { aliasDeColor(it) }
            val gestor = app.getSystemService(ActivityManager::class.java)
            for (tarea in gestor.appTasks) {
                val base = tarea.taskInfo?.baseIntent?.component ?: continue
                if (base.packageName != app.packageName || base.className !in alias) continue
                if (encendido(app, base.className)) continue
                Log.i(TAG, "Se quita la tarea que colgaba de un icono apagado")
                tarea.finishAndRemoveTask()
            }
        }.onFailure { Log.w(TAG, "No se pudieron mirar las tareas", it) }
    }

    // ------------------------------------------------- el color del icono

    /**
     * El alias de PrivChat de cada color del icono (Ajustes → Apariencia →
     * «Color del icono», 19-11-2026). El verde es `.MainActivity`, el de
     * siempre: quien no toca nada no cambia de componente.
     */
    internal fun aliasDeColor(icono: Acento): String = when (icono) {
        Acento.VERDE -> ALIAS_PRIVCHAT
        Acento.AZUL -> "es.secureaudit.privchat.IconoAzul"
        Acento.VIOLETA -> "es.secureaudit.privchat.IconoVioleta"
        Acento.ROSA -> "es.secureaudit.privchat.IconoRosa"
        Acento.AMBAR -> "es.secureaudit.privchat.IconoAmbar"
    }

    private fun todosLosAlias(): List<String> = Acento.entries.map { aliasDeColor(it) } + ALIAS_CALCULADORA

    /**
     * El color guardado en Apariencia. La apariencia sí la barren el pánico
     * y el borrado (`AppServices.factoryReset`, desde el 21-11-2026; antes
     * este comentario lo decía y no era verdad): después vuelve el verde de
     * fábrica, como en una instalación nueva (el disfraz, en cambio, se queda).
     */
    private fun colorIcono(context: Context): Acento =
        runCatching { es.secureaudit.privchat.chat.Preferences.apariencia(context).icono }.getOrDefault(Acento.VERDE)

    /** El alias que tiene que estar encendido: la calculadora manda sobre el color. */
    private fun aliasQuerido(context: Context): String =
        if (quiereCalculadora(context)) ALIAS_CALCULADORA else aliasDeColor(colorIcono(context))

    /**
     * Si [alias] está encendido para el sistema. «Por defecto» es lo del
     * manifiesto: encendido solo `.MainActivity`; los colores y la
     * calculadora vienen apagados.
     */
    private fun encendido(context: Context, alias: String): Boolean = runCatching {
        when (context.packageManager.getComponentEnabledSetting(ComponentName(context.packageName, alias))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> alias == ALIAS_PRIVCHAT
            else -> false
        }
    }.getOrDefault(alias == ALIAS_PRIVCHAT)

    /** Encendido exactamente [querido] y ninguno más. */
    private fun cuadra(context: Context, querido: String): Boolean =
        todosLosAlias().all { encendido(context, it) == (it == querido) }

    /**
     * Primero se enciende el nuevo y luego se apagan los demás: nunca hay un
     * instante sin ningún icono, que es lo que descoloca a algunos
     * lanzadores. `DONT_KILL_APP` es obligatorio: sin él el sistema mata el
     * proceso y con él el servicio. El estado lo guarda el sistema y
     * sobrevive a reinicios y actualizaciones (§6.2).
     *
     * `.MainActivity` encendido es DEFAULT (el del manifiesto) y apagado,
     * DISABLED; los demás, al revés: ENABLED encendidos y DEFAULT apagados.
     * Así una instalación limpia y una que volvió al verde quedan iguales.
     */
    private fun conmutarLanzador(context: Context, querido: String) {
        val pm = context.packageManager
        fun poner(alias: String, encender: Boolean) {
            val estado = when {
                alias == ALIAS_PRIVCHAT && encender -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                alias == ALIAS_PRIVCHAT -> PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                encender -> PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            }
            pm.setComponentEnabledSetting(ComponentName(context.packageName, alias), estado, PackageManager.DONT_KILL_APP)
        }
        poner(querido, encender = true)
        for (alias in todosLosAlias()) if (alias != querido && encendido(context, alias)) poner(alias, encender = false)
    }

    // ------------------------------------------------------------ recientes

    /**
     * Etiqueta e icono de la tarea en la vista de recientes (D.4): con el
     * disfraz, los de la calculadora, aunque la app se lanzara como PrivChat
     * antes de disfrazarse. La miniatura ya va vacía para todos desde el lote
     * de endurecimiento (`setRecentsScreenshotEnabled(false)`, API 33+).
     */
    fun aplicarTarea(activity: Activity) {
        runCatching {
            if (!puesto(activity) && cuelgaDeUnColorApagado(activity)) {
                // Tras un borrado el icono vuelve al verde con la app delante
                // ([alBarrerApariencia]) y esta tarea queda colgando de un
                // alias apagado: sin esto, recientes la enseña sin nombre ni
                // icono hasta que se quita al salir.
                val etiqueta = activity.getString(R.string.app_name)
                if (Build.VERSION.SDK_INT >= 33) {
                    activity.setTaskDescription(
                        ActivityManager.TaskDescription.Builder().setLabel(etiqueta).setIcon(R.mipmap.ic_launcher).build(),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    activity.setTaskDescription(ActivityManager.TaskDescription(etiqueta, R.mipmap.ic_launcher))
                }
                return
            }
            if (!puesto(activity)) {
                // Sin disfraz: lo de siempre, la etiqueta y el icono del alias.
                if (Build.VERSION.SDK_INT >= 33) {
                    activity.setTaskDescription(ActivityManager.TaskDescription.Builder().build())
                } else {
                    @Suppress("DEPRECATION")
                    activity.setTaskDescription(ActivityManager.TaskDescription())
                }
                return
            }
            val etiqueta = activity.getString(R.string.disfraz_calculadora)
            if (Build.VERSION.SDK_INT >= 33) {
                activity.setTaskDescription(
                    ActivityManager.TaskDescription.Builder()
                        .setLabel(etiqueta)
                        .setIcon(R.drawable.ic_calculadora_tarea)
                        .build(),
                )
            } else {
                @Suppress("DEPRECATION")
                activity.setTaskDescription(ActivityManager.TaskDescription(etiqueta, R.drawable.ic_calculadora_tarea))
            }
        }.onFailure { Log.w(TAG, "No se pudo poner la etiqueta de la tarea", it) }
    }

    /** La actividad se abrió con un alias de color que ya no está encendido. */
    private fun cuelgaDeUnColorApagado(activity: Activity): Boolean {
        val alias = activity.intent?.component?.className ?: return false
        return alias != ALIAS_PRIVCHAT && alias in Acento.entries.map { aliasDeColor(it) } && !encendido(activity, alias)
    }

    private const val TAG = "Disfraz"
}
