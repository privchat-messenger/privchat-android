package es.secureaudit.privchat.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.annotation.RequiresApi
import es.secureaudit.privchat.ActividadPrincipal
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.DummyTrafficScheduler
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.p2pmsg.transport.TorStatus
import es.secureaudit.p2pmsg.transport.VigilanteOnion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import es.secureaudit.p2pmsg.storage.PinRequiredException
import es.secureaudit.p2pmsg.transport.TorTransport
import es.secureaudit.privchat.chat.Puentes
import java.io.File
import es.secureaudit.privchat.chat.AppLock

private const val TAG = "PrivChatService"
private const val CHANNEL_ID = "privchat_transport"

/**
 * El canal de la notificacion permanente con el disfraz de calculadora puesto
 * (docs/diseno-calculadora.md §6.3): importancia MIN, sin icono en la barra de
 * estado y plegada al final del panel, con texto neutro. Un canal nuevo y no
 * bajar el de siempre porque la importancia de un canal ya creado solo la
 * cambia el usuario. Lo que NO cambia, y se dice al activarlo: la cabecera
 * lleva el nombre de la aplicacion (lo pone el sistema) y «Aplicaciones
 * activas» sigue listando PrivChat.
 */
private const val CANAL_DISCRETO = "privchat_servicio_discreto"
private const val NOTIFICATION_ID = 1
private const val PAUSED_NOTIFICATION_ID = 2

/**
 * Foreground service que mantiene viva la capa de transporte (§10.1 del
 * documento de diseño).
 *
 * Sin esto, Android mata el proceso en cuanto la app deja de estar en
 * pantalla, y con él se van los reintentos, el tráfico de relleno y —el día
 * que exista— el circuito Tor. La notificación permanente no es decorativa:
 * es el precio que el sistema cobra por permitir trabajo continuo, y además
 * es honesta con el usuario sobre que la app está activa.
 *
 * Lo que corre aquí:
 *  - tick de la cola de reintentos (backoff de §8.1),
 *  - tráfico de relleno (§6.2),
 *  - purga de mensajes efímeros (§9.3).
 */
class PrivChatService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dummyTraffic = mutableMapOf<ChatEngine, DummyTrafficScheduler>()

    /**
     * Wakelock parcial mientras el servicio vive. Sin él, Doze congela los
     * temporizadores del proceso aunque el servicio siga en primer plano:
     * los keepalives de los circuitos de arti dejan de salir, los circuitos
     * mueren en silencio y el dispositivo deja de ser alcanzable — visto en
     * hardware real (03-09-2026): los mensajes hacia un telefono en segundo
     * plano quedaban «sin confirmar» hasta que su dueño abria la app. Es la
     * misma practica de Orbot y de Briar, por el mismo motivo. El coste de
     * bateria es el precio de no tener servidores, y esta dicho en la guia.
     */
    private var wakeLock: PowerManager.WakeLock? = null

    /** El transporte del modo buzon: solo existe cuando falta el PIN. */
    @Volatile
    private var buzonTransporte: TorTransport? = null

    /** true cuando Tor ya arranco: antes, un reintento solo empuja el
     * backoff mas lejos (el aviso de onCreate). */
    @Volatile
    private var torListo = false

    private var redCallback: ConnectivityManager.NetworkCallback? = null
    private var salidaDeDoze: BroadcastReceiver? = null

    /** Adelanta toda la cola: volver a tener red (o salir de Doze) es
     * informacion nueva y el backoff tiene que enterarse. */
    private fun reintentarTodo(motivo: String) {
        if (!torListo) return
        scope.launch {
            runCatching {
                val s = AppServices.current() ?: return@launch
                Log.i(TAG, "Reintento de la cola: $motivo")
                s.engine.retryEverythingNow()
                s.testPeerEngine()?.retryEverythingNow()
            }.onFailure { Log.w(TAG, "Reintento por $motivo fallido", it) }
        }
    }

    /**
     * Arranca el relleno de cada peer local que todavía no lo tenga.
     *
     * Se comprueba en cada tick y no una sola vez al arrancar: el peer de
     * prueba puede crearse **después** del servicio, y entonces se quedaba sin
     * planificador hasta el siguiente reinicio. El resultado era relleno en un
     * solo sentido, que es exactamente el patrón que el relleno existe para
     * borrar: quien mira el tráfico ve quién de los dos habla primero.
     */
    /**
     * Arranca o para el relleno segun lo que haya elegido el usuario.
     *
     * Se comprueba en cada tick y no solo al arrancar: el interruptor esta en la
     * pantalla de identidad y tiene que surtir efecto sin reiniciar el servicio.
     */
    private fun ensureDummyTraffic(services: PrivChatServices) {
        val quiere = Preferences.coverTrafficEnabled(applicationContext)
        if (!quiere) {
            if (dummyTraffic.isNotEmpty()) {
                dummyTraffic.values.forEach { it.stop() }
                dummyTraffic.clear()
            }
            return
        }
        for (engine in listOfNotNull(services.engine, services.testPeerEngine())) {
            if (dummyTraffic.containsKey(engine)) continue
            dummyTraffic[engine] = DummyTrafficScheduler(engine).also { it.start(scope) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        vivo = true
        instancia = this
        paradaPedida = false
        Preferences.marcarArranque(applicationContext)
        // El servicio ha vuelto: si hubo un aviso de «hace falta el PIN», se
        // retira y la proxima caida vuelve a avisar. Aqui y no solo en el
        // vigilante, que pasa cada 15 minutos.
        Preferences.olvidarBloqueo(applicationContext)
        Notificaciones.quitarAvisoBloqueado(applicationContext)
        createChannel()
        startInForeground()

        // El wakelock del kdoc de arriba: se suelta en onDestroy.
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "privchat:transporte")
            ?.apply {
                setReferenceCounted(false)
                acquire()
            }

        // Volver a tener red adelanta la cola entera: el backoff de media
        // hora es correcto mientras NO hay red, y absurdo un segundo despues.
        val cm = getSystemService(ConnectivityManager::class.java)
        redCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                reintentarTodo("red disponible")
            }
        }
        runCatching { cm?.registerDefaultNetworkCallback(redCallback!!) }
            .onFailure { Log.w(TAG, "Sin callback de red", it) }

        // Y salir de Doze tambien: es el instante en que el usuario coge el
        // telefono, justo cuando quiere que lo pendiente salga ya.
        salidaDeDoze = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val pm = c.getSystemService(PowerManager::class.java) ?: return
                if (!pm.isDeviceIdleMode) reintentarTodo("salida de Doze")
            }
        }
        runCatching {
            registerReceiver(salidaDeDoze, IntentFilter(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED))
        }.onFailure { Log.w(TAG, "Sin receptor de Doze", it) }

        scope.launch {
            // Una calculadora y nada mas tras el panico con el disfraz (D.3):
            // si el sistema llegara a levantar el servicio, se va sin abrir
            // nada (ni el modo buzon, que publicaria una direccion).
            if (es.secureaudit.privchat.disfraz.Disfraz.soloCalculadora(applicationContext)) {
                stopSelf()
                return@launch
            }
            var services = try {
                AppServices.getOrCreate(applicationContext)
            } catch (e: PinRequiredException) {
                // Falta el PIN, que es el caso normal cuando Android mata el
                // proceso de un usuario que tiene PIN puesto. Hasta la 1.24.0
                // el servicio se detenia aqui y el telefono se quedaba sin
                // publicar su direccion: inalcanzable durante horas.
                //
                // Ahora arranca en MODO BUZON: publica la direccion y guarda
                // los sobres sin abrirlos (docs/diseno-buzon-bloqueado.md).
                arrancarBuzon()
                // Y se queda esperando al desbloqueo. Cuando llegue, hay que
                // SOLTAR arti antes de que la app levante el transporte de
                // verdad: dos TorTransport en el mismo proceso no se reparten
                // arti, se estorban, y no sale ni entra nada. Encontrado
                // probandolo el 08-09-2026.
                esperarDesbloqueo() ?: return@launch
            } catch (e: Exception) {
                // Identidad ilegible o base corrupta: la UI ya lo explica y
                // pide decisión al usuario. El servicio no tiene nada que hacer.
                Log.w(TAG, "No se pudo abrir el estado local; el servicio se detiene", e)
                stopSelf()
                return@launch
            }

            // Lo que hubiera llegado con el almacen cerrado entra ahora por el
            // mismo camino que un sobre recien llegado de la red. La migracion
            // de la semilla y el espejo de los puentes los hace
            // PrivChatServices.create, que es quien tiene las claves.
            val abiertos = services
            runCatching {
                RecepcionBloqueada.vaciar(applicationContext) { sobre -> abiertos.engine.onWire(sobre) }
            }.onFailure { Log.w(TAG, "No se pudo vaciar el buzon", it) }

            // El bootstrap de Tor bloquea decenas de segundos; por eso vive
            // aquí y no en la UI. Mientras tanto la app sigue usable con el
            // peer de prueba, que no necesita red.
            launch {
                val status = services.startTor()
                // Un `when` explicito y no el nombre de la clase: R8 la
                // renombra, y en release el log salia como "pn2". Un mensaje
                // que solo se entiende en debug no sirve para lo unico que
                // hace falta un log de release — entender un fallo que no
                // puedes reproducir.
                //
                // Y sin la direccion, que `status` lleva dentro: dejarla en
                // logcat deja constancia de que este dispositivo levanta ese
                // servicio onion, el vinculo que un servicio onion existe para
                // no tener. El usuario la ve en Mi identidad.
                Log.i(TAG, "Tor tras el arranque: " + resumenTor(status))
                if (status is TorStatus.Online) {
                    torListo = true
                    // La primera autoprueba, ya: «Online» sale de la cache y
                    // no demuestra nada (fallo 80). Hasta que esto vuelva la
                    // pantalla dice «publicado, comprobando», no «alcanzable».
                    // Repetida mientras no vuelva: al reabrir enseguida, la
                    // primera recibe el descriptor del arranque anterior y
                    // falla (PrimeraAutoprueba).
                    launch {
                        runCatching {
                            es.secureaudit.p2pmsg.transport.PrimeraAutoprueba.hastaQueVuelva(
                                sigue = { torListo },
                            ) { services.testOnionCircuit() }
                        }.onFailure { Log.w(TAG, "Autoprueba inicial fallida", it) }
                    }
                    // Y no antes: mientras el bootstrap no ha terminado, un
                    // reintento solo consigue fallar y empujar el backoff mas
                    // lejos todavia, que es lo contrario de lo que se busca.
                    services.engine.retryEverythingNow()
                    services.testPeerEngine()?.retryEverythingNow()
                    // Los canales propios se republican (misma semilla, mismo
                    // onion) y los suscritos se ponen al dia una vez.
                    runCatching { services.canales.arrancarServicios() }
                        .onFailure { Log.w(TAG, "Arranque de canales fallido", it) }
                    runCatching { services.canales.sondearTodos(soloFondo = false) }
                        .onFailure { Log.w(TAG, "Sondeo inicial de canales fallido", it) }
                }
            }

            // Vigilante de Tor (§2.3 del diseño): el servicio puede estar
            // vivo y el servicio onion caido —cambio de red, suspension
            // larga—, y entonces el telefono es inalcanzable sin que nada lo
            // diga. La autoprueba manda un paquete al propio onion; si no
            // vuelve dos veces seguidas, se reinicia arti, que es lo que
            // republica el descriptor.
            //
            // La escalera (fallo 80, `VigilanteOnion`): dos fallidas seguidas,
            // reinicio --que ya rehabilita a los guardianes que arti hubiera
            // deshabilitado para siempre--; y si tras el reinicio vuelven a
            // fallar dos, arranque de cero: sin guardianes ni cache de
            // directorio, lo que el usuario hacia a mano forzando «sin
            // puentes». El usuario ya no tiene que saber que eso existe.
            launch {
                val vigilante = VigilanteOnion()
                while (isActive) {
                    delay(VIGILANTE_TOR_MILLIS)
                    if (!torListo) continue
                    val ok = try {
                        services.testOnionCircuit()
                    } catch (e: Exception) {
                        Log.w(TAG, "Autoprueba onion fallida", e)
                        false
                    }
                    val accion = vigilante.tras(ok)
                    if (ok) continue
                    Log.w(TAG, "El servicio onion no responde (${vigilante.fallos} seguidas)")
                    if (accion == VigilanteOnion.Accion.NADA) continue
                    if (accion == VigilanteOnion.Accion.REINICIAR_DE_CERO) {
                        Log.w(TAG, "Reiniciando Tor DE CERO: el reinicio anterior no devolvio la autoprueba")
                        services.pedirTorDeCero()
                    } else {
                        Log.w(TAG, "Reiniciando Tor para volver a publicar el servicio onion")
                    }
                    val estado = runCatching {
                        services.stopTor()
                        services.startTor()
                    }.getOrElse {
                        Log.w(TAG, "No se pudo reiniciar Tor", it)
                        null
                    }
                    if (estado is TorStatus.Online) {
                        Log.i(TAG, "Tor de vuelta tras el reinicio del vigilante")
                        runCatching { services.canales.arrancarServicios() }
                        services.engine.retryEverythingNow()
                        // Que la pantalla no se quede en «comprobando» hasta
                        // la siguiente vuelta del vigilante: se prueba ya.
                        launch {
                            runCatching {
                                es.secureaudit.p2pmsg.transport.PrimeraAutoprueba.hastaQueVuelva(
                                    sigue = { torListo },
                                ) { services.testOnionCircuit() }
                            }
                        }
                    }
                }
            }

            while (isActive) {
                try {
                    ensureDummyTraffic(services)
                    services.engine.processRetryTick()
                    services.testPeerEngine()?.processRetryTick()
                    services.engine.purgeEphemeral()
                    services.testPeerEngine()?.purgeEphemeral()
                    // 2.24.2: el lanzador del disfraz, si se quedó sin conmutar
                    // (el proceso murió con la app delante) y nadie la mira.
                    runCatching { es.secureaudit.privchat.disfraz.Disfraz.aplicarLanzadorSiNadieMira(this@PrivChatService) }
                    // La copia de seguridad periodica (docs/diseno-copia-periodica.md
                    // §4.2): con el almacen abierto, si toca y algo cambio.
                    runCatching { services.copiaSiToca() }.onFailure { Log.w(TAG, "Copia periodica fallida", it) }
                    // Canales: el sondeo de fondo es opt-in por canal (§6 del
                    // diseño) y ocupa el hueco de este tick, no suma otro.
                    // Si trae novedades, se avisa — con la misma sordina que
                    // los mensajes: ni que canal ni cuantas.
                    // **De que canales** hubo novedades, no solo cuantas: con
                    // un total agregado no se puede respetar el silenciado, y
                    // «Silenciar» tiene que cumplir tambien aqui (fallo 75).
                    val novedades = services.canales.sondearTodosDetallado(soloFondo = true)
                    val audibles = novedades.keys.filter {
                        !services.estadoChats.de(it).silenciado
                    }
                    if (audibles.isNotEmpty()) {
                        // La notificacion sale **siempre**, como antes. Ponerla
                        // en un `else` hacia que con la app delante no quedara
                        // nada en la barra, y como el sondeo ya habia consumido
                        // el lote, no volvia al salir de la aplicacion.
                        Notificaciones.avisarCanales(this@PrivChatService)
                        // Y ademas el sonido, si estas dentro mirando. Con la
                        // pantalla de PIN delante no: diria «ha llegado algo» a
                        // quien tenga el telefono en la mano.
                        if (AppLock.enPrimerPlano() && !AppLock.bloqueada()) {
                            SonidoDentro.sonar(this@PrivChatService)
                        }
                    }
                    services.canales.purgeEphemeral()
                    // «En persona»: caducan los plazos, se cierran los enlaces
                    // mudos y se late por los que llevan un rato en silencio.
                    // Por EnPersona y no por el transporte: además caduca los
                    // plazos, cierra la red creada aquí cuando ya no hay nadie
                    // con quien hablar (fallo 86).
                    services.enPersona.mantenimiento()
                    // La malla LoRa (docs/diseno-meshtastic.md): pedir lo que
                    // falta, olvidar lo viejo y volver al nodo si se perdió.
                    services.malla.mantenimiento()
                    // Mi Buzón (docs/diseno-buzon.md §4): con él, «En persona» sin
                    // que el usuario lo encienda mientras el teléfono esté en una
                    // wifi (es su casa), y una sincronización de paso.
                    val buzon = services.buzon
                    if (buzon.buzon() != null) {
                        if (services.enPersona.enUnaWifi()) {
                            buzon.mantener(System.currentTimeMillis() + es.secureaudit.privchat.buzon.ClienteBuzon.MANTENER_MS)
                        }
                        // En casa por la red local; fuera, por Tor si tiene internet (§6).
                        buzon.sincronizarSiToca()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Fallo en el tick de mantenimiento", e)
                }
                delay(TICK_INTERVAL_MILLIS)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    /**
     * El usuario ha deslizado la app fuera de recientes.
     *
     * En AOSP esto no deberia matar un servicio en primer plano, pero varias
     * capas de fabricante lo hacen. Aqui **no** se para nada: se deja
     * constancia y se pide al vigilante que compruebe enseguida, para que si
     * el sistema mata el proceso a continuacion, vuelva solo
     * (docs/diseno-servicio-vigilante.md §2.1).
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.i(TAG, "La app sale de recientes; el servicio sigue y se programa el vigilante")
        // Aqui NO se marca una parada: el servicio no se ha parado. Si el
        // sistema lo mata a continuacion, `onDestroy` lo marcara con su
        // motivo real; decirle al usuario «estuvo parado» por deslizar la app
        // seria contarle algo que no ha pasado.
        RetryWorker.ahora(applicationContext)
        RetryWorker.schedule(applicationContext)
        super.onTaskRemoved(rootIntent)
    }

    /**
     * Android ha agotado la cuota de tiempo en primer plano de este tipo de
     * servicio y avisa de que hay que parar.
     *
     * Con `specialUse` esto no debería llegar a ocurrir —no tiene límite—,
     * pero se implementa igual porque el precio de no hacerlo es
     * desproporcionado: el sistema no se limita a parar el servicio, lanza
     * `RemoteServiceException` y **mata la app**. Si algún día hay que volver a
     * `dataSync`, o Google cambia de idea sobre `specialUse`, la diferencia
     * entre estas líneas y no tenerlas es un cierre limpio o un cierre
     * inexplicable a las 6 h.
     *
     * Hay pocos segundos para soltar el primer plano: aquí solo se pide la
     * parada, y el trabajo lento va fuera del hilo principal ([onDestroy]).
     */
    override fun onTimeout(startId: Int) = handleTimeout()

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    override fun onTimeout(startId: Int, fgsType: Int) = handleTimeout()

    private fun handleTimeout() {
        Log.w(TAG, "Android ha agotado el tiempo permitido en primer plano; el servicio se detiene")
        Preferences.marcarParada(applicationContext, "tiempo")
        // Sin servicio no hay servicio onion escuchando, así que el dispositivo
        // deja de ser alcanzable. Lo que sí sigue es la cola: WorkManager no
        // entrega rápido, pero evita que se quede congelada.
        RetryWorker.schedule(applicationContext)
        notifyPaused()
        stopSelf()
    }

    override fun onDestroy() {
        vivo = false
        instancia = null
        // Si la parada no la pidio el usuario, esto es una caida: se anota y
        // se deja pedido el arranque. WorkManager guarda la peticion en su
        // base, asi que sobrevive a que el proceso muera acto seguido.
        if (!paradaPedida) {
            Preferences.marcarParada(applicationContext, "sistema")
            runCatching {
                RetryWorker.ahora(applicationContext)
                RetryWorker.schedule(applicationContext)
            }.onFailure { Log.w(TAG, "No se pudo programar el vigilante", it) }
            Log.w(TAG, "El servicio se detiene sin que lo pidiera el usuario; vigilante programado")
        }
        runCatching { redCallback?.let { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) } }
        runCatching { salidaDeDoze?.let { unregisterReceiver(it) } }
        runCatching { wakeLock?.release() }
        dummyTraffic.values.forEach { it.stop() }
        // En modo buzon no hay `services`, asi que su Tor lo para aqui quien
        // lo levanto. En hilo suelto porque onDestroy corre en el principal y
        // parar Tor bloquea hasta que tokio termina.
        buzonTransporte?.let { t ->
            buzonTransporte = null
            Thread { runCatching { t.stop() } }.start()
        }
        // Parar Tor suelta el runtime de tokio, que **bloquea** hasta que sus
        // hilos terminan. onDestroy corre en el hilo principal y a veces con
        // pocos segundos de margen (ver onTimeout), así que va aparte. Es un
        // hilo suelto a propósito: si el proceso muere antes de que acabe, no
        // se pierde nada, porque la identidad del servicio onion no vive en
        // disco sino en la semilla cifrada que guarda la app.
        Thread {
            runCatching { AppServices.current()?.stopTor() }
                .onFailure { Log.w(TAG, "No se pudo parar Tor limpiamente", it) }
        }.start()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Avisa de que la app ha dejado de estar disponible. Sin esto el usuario no
     * tiene forma de enterarse: la notificación del servicio simplemente
     * desaparece y parece que todo sigue igual.
     */
    private fun notifyPaused() {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, ActividadPrincipal::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        // Con el disfraz, sin el nombre de la app en el texto (la cabecera ya
        // lo dice, y eso no se puede cambiar).
        val textoPausa = getString(
            if (es.secureaudit.privchat.disfraz.Disfraz.puesto(this)) R.string.disfraz_aviso_pausa else R.string.service_paused_text,
        )
        val notification = Notification.Builder(this, canalDelAviso(this))
            .setContentTitle(getString(R.string.service_paused_title))
            .setContentText(textoPausa)
            .setStyle(Notification.BigTextStyle().bigText(textoPausa))
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(PAUSED_NOTIFICATION_ID, notification)
    }

    private fun startInForeground() {
        val notification = avisoPermanente(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && (enLlamada || proyectando)) {
            // Durante una llamada (docs/diseno-videollamadas.md §15.5), también
            // micrófono: sin este tipo, Android corta el micro en cuanto la app
            // pasa a segundo plano. Se pide con la app delante (al marcar o al
            // contestar), que es lo que Android exige para este tipo.
            val tipos = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0) or
                (if (enLlamada) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0) or
                // Compartiendo la pantalla (O333, docs/diseno-compartir-pantalla.md §8.3): desde Android 14 la
                // proyección exige este tipo, puesto DESPUÉS de que la persona la conceda y ANTES de pedirla.
                (if (proyectando) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
            val r = runCatching { startForeground(NOTIFICATION_ID, notification, tipos) }
                .onFailure { Log.w(TAG, "Sin los tipos de la llamada ($tipos)", it) }
            if (proyectando && r.isFailure) throw r.exceptionOrNull()!!
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // El porqué de specialUse y no dataSync, en el manifiesto.
            // Y connectedDevice (docs/diseno-sin-internet.md §7.2): el tipo
            // previsto para Bluetooth, sin el tope de 6 h de dataSync. Sus
            // requisitos los cumple CHANGE_NETWORK_STATE, declarado en el manifiesto.
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.service_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        channel.description = getString(R.string.service_text)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /**
     * Modo buzón: Tor y la dirección, sin el almacén.
     *
     * Lo único que se puede hacer sin el PIN, y es exactamente lo que hacía
     * falta: que el teléfono siga siendo **alcanzable**. Los sobres que
     * lleguen se guardan tal como vienen —cifrados de punta a punta— y se
     * entregan al motor cuando el usuario desbloquee.
     */
    /**
     * Espera a que el usuario desbloquee, suelta el transporte del buzón y
     * devuelve los servicios ya abiertos. null = el servicio se está yendo.
     */
    private suspend fun esperarDesbloqueo(): PrivChatServices? {
        while (scope.isActive) {
            val abiertos = AppServices.current()
            if (abiertos != null) {
                Log.i(TAG, "Desbloqueado: el buzon suelta arti y arranca el transporte de verdad")
                pararBuzon()
                return abiertos
            }
            delay(2_000)
        }
        return null
    }

    /**
     * Suelta arti del modo buzon, porque lo siguiente que pasa es que otro
     * transporte lo levanta sobre el MISMO directorio de estado.
     *
     * Antes esto bloqueaba hasta que bajaba, y eso era el fallo 71: si el
     * arranque del buzon estaba en vuelo --lo normal cuando la red bloquea
     * Tor-- no volvia nunca y el desbloqueo no llegaba a completarse jamas.
     * Ahora vuelve siempre, y cuando no ha podido parar de verdad lo dice: un
     * `nativeStart` en curso no se puede cancelar desde aqui (arti no devuelve
     * el handle hasta que el bootstrap acaba), asi que el transporte nuevo
     * puede tardar en publicar y lo reintenta el vigilante. La solucion de
     * raiz es un plazo de bootstrap en la parte nativa; esta anotada en
     * `implementacion.md` §8.
     */
    private fun pararBuzon() {
        val t = buzonTransporte ?: return
        buzonTransporte = null
        val parado = runCatching { t.stop() }
            .onFailure { Log.w(TAG, "El buzon no solto arti limpiamente", it) }
            .getOrDefault(false)
        if (!parado) {
            Log.w(TAG, "El buzon tenia un arranque de Tor en vuelo y no se puede cancelar")
        }
    }

    private fun arrancarBuzon() {
        val ctx = applicationContext
        val transporte = try {
            TorTransport(
                stateDir = File(ctx.filesDir, PrivChatServices.TOR_STATE_DIR),
                cacheDir = File(ctx.cacheDir, PrivChatServices.TOR_CACHE_DIR),
                onionKeyVault = File(ctx.filesDir, PrivChatServices.TOR_HSID_FILE),
                // La clave de la direccion, no la de contenido: es lo que
                // permite abrir la semilla sin el PIN. Y es lo UNICO que se
                // abre con ella.
                contentKey = RecepcionBloqueada.clave(ctx),
                bridges = { RecepcionBloqueada.puentesEspejados(ctx) },
                ptBinary = Puentes.binarioTransportes(ctx),
            )
        } catch (e: Exception) {
            // Sin semilla legible no hay direccion que publicar, y entonces
            // este modo no aporta nada: mejor detenerse y que el vigilante
            // avise como en la 1.24.0.
            Log.w(TAG, "Modo buzon imposible: no se pudo preparar el transporte", e)
            stopSelf()
            return
        }
        buzonTransporte = transporte
        transporte.listen { sobre ->
            if (!RecepcionBloqueada.guardar(ctx, sobre)) Log.w(TAG, "Sobre descartado: buzon lleno")
        }
        scope.launch {
            val status = transporte.start()
            Log.i(TAG, "Modo buzon: Tor " + resumenTor(status))
            // La notificacion permanente lo dice: recibiendo, pendiente de
            // desbloquear. Sin esto el usuario no distingue este modo del de
            // siempre, y son cosas distintas: aqui no se lee ni se envia.
            runCatching { notificarBuzon() }
        }
    }

    /** Un `when` explicito y no el nombre de la clase: R8 la renombra, y en
     * release el log salia como "pn2". Y sin la direccion, que `status` lleva
     * dentro: dejarla en logcat deja constancia de que este dispositivo
     * levanta ese servicio onion, el vinculo que un servicio onion existe
     * para no tener. */
    private fun resumenTor(status: TorStatus): String = when (status) {
        is TorStatus.Online -> "online"
        is TorStatus.Bootstrapping -> "arrancando"
        is TorStatus.Stopped -> "parado"
        is TorStatus.Unavailable -> "sin libreria nativa para esta ABI"
        is TorStatus.Failed -> "fallo: ${status.reason}"
    }

    /** La notificacion permanente, con el texto del modo buzon. */
    private fun notificarBuzon() {
        val abrir = PendingIntent.getActivity(
            this, 0, Intent(this, ActividadPrincipal::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val disfraz = es.secureaudit.privchat.disfraz.Disfraz.puesto(this)
        val texto = getString(if (disfraz) R.string.disfraz_aviso_buzon else R.string.notif_buzon)
        val aviso: Notification = Notification.Builder(this, canalDelAviso(this))
            .setContentTitle(getString(if (disfraz) R.string.disfraz_aviso_buzon_titulo else R.string.notif_buzon_titulo))
            .setContentText(texto)
            .setStyle(Notification.BigTextStyle().bigText(texto))
            .setSmallIcon(if (disfraz) R.drawable.ic_aviso_discreto else android.R.drawable.ic_lock_lock)
            .setContentIntent(abrir)
            .setOngoing(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, aviso)
    }

    companion object {
        /** Hay una llamada en curso: el servicio añade el tipo micrófono (§15.5). */
        @Volatile
        private var enLlamada = false

        @Volatile
        private var instancia: PrivChatService? = null

        /**
         * Empieza o acaba una llamada: el servicio, si está corriendo, vuelve a
         * ponerse en primer plano con (o sin) el tipo micrófono. Sin servicio
         * (el usuario lo apagó), la llamada solo va con la app delante.
         */
        fun enLlamada(si: Boolean) {
            enLlamada = si
            instancia?.let { s -> runCatching { s.startInForeground() } }
        }

        /** Comparto la pantalla (O333): el servicio lleva además el tipo `mediaProjection`. */
        @Volatile
        private var proyectando = false

        /**
         * Empieza o acaba de compartir la pantalla. Al empezar, se llama con la proyección ya concedida y antes de
         * pedirla (`getMediaProjection`): false si no hay servicio o el sistema no deja el tipo, y entonces no se comparte.
         */
        fun proyectando(si: Boolean): Boolean {
            if (proyectando == si) return true
            proyectando = si
            val s = instancia ?: run { proyectando = false; return !si }
            return runCatching { s.startInForeground() }
                .onFailure { Log.w(TAG, "Sin el tipo mediaProjection", it); proyectando = false; runCatching { s.startInForeground() } }
                .isSuccess
        }

        /**
         * Cada 30 s, que es el primer escalón del backoff: un tick más lento
         * retrasaría el primer reintento sin ahorrar nada apreciable.
         */
        private const val TICK_INTERVAL_MILLIS = 30_000L

        /**
         * Cada cuanto se comprueba que el servicio onion sigue publicado. El
         * descriptor se republica cada ~2 h, asi que veinte minutos dan seis
         * oportunidades antes de que caduque y el telefono desaparezca.
         */
        private const val VIGILANTE_TOR_MILLIS = 20 * 60 * 1000L

        /**
         * @return false si el sistema no deja arrancarlo ahora mismo.
         *
         * Arrancar un servicio en primer plano puede fallar por cuota agotada
         * o por arrancar desde segundo plano, y no atraparlo significa que la
         * app se cierra sola justo cuando el sistema ya la estaba limitando.
         * La app funciona sin el servicio —peor, pero funciona—: la UI sigue,
         * y la cola la mueve WorkManager.
         */
        fun start(context: Context): Boolean {
            // Tras el PIN de panico con el disfraz puesto no hay nada que
            // levantar: una calculadora y nada mas (docs/diseno-calculadora.md,
            // Apendice D.3). Ni servicio, ni Tor, ni identidad nueva.
            if (es.secureaudit.privchat.disfraz.Disfraz.soloCalculadora(context)) return false
            val intent = Intent(context, PrivChatService::class.java)
            return try {
                context.startForegroundService(intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "El sistema no permite arrancar el servicio ahora", e)
                RetryWorker.schedule(context.applicationContext)
                false
            }
        }

        /**
         * La notificacion permanente: la de siempre, o la discreta con el
         * disfraz puesto (canal MIN, titulo neutro, sin texto, un punto por
         * icono).
         */
        fun avisoPermanente(context: Context): Notification {
            val abrir = PendingIntent.getActivity(
                context,
                0,
                Intent(context, ActividadPrincipal::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val disfraz = es.secureaudit.privchat.disfraz.Disfraz.puesto(context)
            return Notification.Builder(context, canalDelAviso(context))
                .setContentTitle(context.getString(if (disfraz) R.string.disfraz_aviso_servicio else R.string.service_title))
                .apply { if (!disfraz) setContentText(context.getString(R.string.service_text)) }
                .setSmallIcon(if (disfraz) R.drawable.ic_aviso_discreto else android.R.drawable.ic_lock_lock)
                .setContentIntent(abrir)
                .setOngoing(true)
                .build()
        }

        /** El canal que toca ahora; el discreto se crea la primera vez que hace falta. */
        fun canalDelAviso(context: Context): String {
            if (!es.secureaudit.privchat.disfraz.Disfraz.puesto(context)) return CHANNEL_ID
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CANAL_DISCRETO) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CANAL_DISCRETO,
                        context.getString(R.string.disfraz_canal_servicio),
                        NotificationManager.IMPORTANCE_MIN,
                    ).apply { setShowBadge(false) },
                )
            }
            return CANAL_DISCRETO
        }

        /**
         * Al poner o quitar el disfraz: la permanente cambia de canal y de
         * texto en el acto, sin esperar a que el servicio se reinicie.
         */
        fun republicarAviso(context: Context) {
            if (!vivo) return
            runCatching {
                context.getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, avisoPermanente(context.applicationContext))
            }.onFailure { Log.w(TAG, "No se pudo republicar la notificacion", it) }
        }

        fun stop(context: Context) {
            // Lo pide el usuario desde Ajustes: el vigilante no debe pelear
            // con el. `onDestroy` mira esta marca antes de reprogramar.
            paradaPedida = true
            Preferences.marcarParada(context.applicationContext, "usuario")
            context.stopService(Intent(context, PrivChatService::class.java))
        }

        /**
         * true mientras el servicio existe **en este proceso**. Si el proceso
         * murio, vale false por construccion, que es justo lo que el
         * vigilante necesita saber (§2.2 del diseño).
         */
        @Volatile
        var vivo: Boolean = false
            private set

        @Volatile
        private var paradaPedida: Boolean = false
    }
}
