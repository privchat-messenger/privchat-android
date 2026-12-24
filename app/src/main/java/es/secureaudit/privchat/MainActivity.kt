package es.secureaudit.privchat

import android.Manifest
import android.content.ClipData
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import es.secureaudit.p2pmsg.protocol.Invitation
import es.secureaudit.privchat.chat.clavesDe
import es.secureaudit.privchat.chat.admiteLlamadas
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.cerca.EnPersona
import es.secureaudit.privchat.chat.SinSesion
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import es.secureaudit.privchat.chat.AppLock
import es.secureaudit.p2pmsg.transport.TorStatus
import es.secureaudit.p2pmsg.storage.Mudanza
import es.secureaudit.privchat.chat.MudanzaApp
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.chat.Puentes
import es.secureaudit.privchat.chat.AttachmentUi
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.service.PrivChatService
import es.secureaudit.privchat.service.RetryWorker
import es.secureaudit.privchat.ui.ChatScreen
import es.secureaudit.privchat.ui.EnviosProvisionales
import es.secureaudit.privchat.ui.ContactsScreen
import es.secureaudit.privchat.ui.DonateScreen
import es.secureaudit.privchat.ui.IdentityScreen
import es.secureaudit.privchat.ui.DialogoAudienciaHistorias
import es.secureaudit.privchat.ui.DialogoPublicarHistoria
import es.secureaudit.privchat.ui.MisHistoriasScreen
import es.secureaudit.privchat.ui.VisorHistorias
import es.secureaudit.privchat.chat.HistoriasAutorUi
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.p2pmsg.protocol.Reels
import es.secureaudit.privchat.ui.InvitationsScreen
import es.secureaudit.privchat.ui.LoadingScreen
import es.secureaudit.privchat.ui.MigracionScreen
import es.secureaudit.privchat.ui.PinScreen
import es.secureaudit.privchat.ui.CanalScreen
import es.secureaudit.privchat.ui.CapturaFotoScreen
import es.secureaudit.privchat.ui.EscanerScreen
import es.secureaudit.privchat.ui.RecorteFotoScreen
import es.secureaudit.privchat.ui.GrabarVideoScreen
import es.secureaudit.privchat.ui.AjustesScreen
import es.secureaudit.privchat.ui.GrupoChatScreen
import es.secureaudit.privchat.ui.ScanQrScreen
import es.secureaudit.privchat.ui.UnavailableScreen
import es.secureaudit.privchat.ui.VerifyScreen
import es.secureaudit.privchat.ui.theme.PrivChatTheme
import es.secureaudit.privchat.ui.theme.temaOscuro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * La actividad de la app. Se llamaba `MainActivity`; desde el disfraz de
 * calculadora (2.23.0, docs/diseno-calculadora.md §6.1) ese nombre es el de un
 * `activity-alias` del manifiesto, para que los accesos directos que la gente
 * ya tenía en la pantalla de inicio sigan vivos. El fichero conserva el
 * nombre viejo para no romper las referencias de la documentación.
 */
class ActividadPrincipal : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // El enlace de invitación con el que se arranca, si es el caso. Solo
        // se recoge aquí; lo atiende la pantalla principal cuando este lista
        // (y desbloqueada): docs/diseno-enlace-invitacion.md §3.2.
        recogerEnlace(intent)
        // Lo primero, antes incluso de pedir el PIN: al abrir un adjunto queda
        // una copia en claro en la cache para que el visor pueda leerla, y esa
        // copia no la protege el PIN. Se borra aqui y no al irse a segundo
        // plano porque abrir el adjunto *es* irse a segundo plano.
        lifecycleScope.launch(Dispatchers.IO) { Attachments.clearOutbox(applicationContext) }
        // Antes de pintar: si se aplicara despues de la primera composicion,
        // esa primera pantalla ya habria sido capturable, y con ella la
        // miniatura que Android guarda para la vista de recientes.
        aplicarSeguridadDePantalla(Preferences.screenSecurityEnabled(this))
        // Mientras este teléfono comparte su pantalla en una llamada (O333), PrivChat sale en negro en lo que se
        // captura, aunque el bloqueo de capturas esté apagado; al dejar de compartir, vuelve a lo que diga el ajuste.
        lifecycleScope.launch {
            PantallaPropia.compartiendo.collect { aplicarSeguridadDePantalla(seguridadPedida) }
        }
        // La miniatura de la vista de recientes, SIEMPRE vacia, con
        // independencia del bloqueo de capturas (lote de endurecimiento,
        // punto 2; idea de Molly §3.2). Hasta ahora las dos cosas iban atadas
        // a FLAG_SECURE: quien queria poder hacer una captura de su propia
        // pantalla tenia que aceptar que el ultimo chat abierto se viera al
        // cambiar de app. Desde Android 13 se separan: esto
        // solo le dice al sistema que no fotografie la tarea para recientes,
        // y no impide ninguna captura. Los sitios que ponen FLAG_SECURE
        // siempre (historias, foto de un solo uso) siguen igual.
        // `setRecentsScreenshotEnabled` existe desde Android 13 (API 33) y la
        // minSdk es 30: sin esta guarda la app se caia al abrir en Android 11 y
        // 12 (lint NewApi, corte de la 2.22.0, 25-10-2026). Ahi la miniatura
        // solo sale vacia con el bloqueo de capturas (FLAG_SECURE), como antes.
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        // El disfraz de calculadora (docs/diseno-calculadora.md): se lee antes
        // de componer nada, porque decide qué pantalla recibe el PIN; y la
        // etiqueta e icono de la tarea en recientes (D.4).
        es.secureaudit.privchat.disfraz.Disfraz.iniciar(this)
        es.secureaudit.privchat.disfraz.Disfraz.aplicarTarea(this)
        // 2.24.2: un lanzador que se quedó sin conmutar (el proceso murió con
        // la app delante) se corrige ya si apagarlo no cierra esta tarea.
        es.secureaudit.privchat.disfraz.Disfraz.aplicarLanzadorAlAbrir(applicationContext, intent?.component?.className, isTaskRoot)
        // Solo en debug: un version.json de prueba por adb, para ver la tarjeta
        // de version nueva (punto 4) sin publicar nada en la web:
        //   adb shell am start -n es.secureaudit.privchat/.ActividadPrincipal \
        //     --es version_nueva_prueba '{"android":{"version_code":99,"version":"9.9.9"}}'
        // Pasa por el mismo analizador que la respuesta real; en release no existe.
        if (BuildConfig.DEBUG) {
            intent?.getStringExtra("version_nueva_prueba")?.let {
                es.secureaudit.privchat.chat.VersionNueva.procesarRespuesta(this, it)
            }
        }
        bordeABorde()
        // La pantalla apagada cuenta como irse al fondo para el plazo del
        // bloqueo (punto 3). ACTION_SCREEN_OFF no se puede declarar en el
        // manifiesto: solo se recibe registrado en vivo, y se da de baja en
        // onDestroy.
        registerReceiver(pantallaApagada, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF))
        // El tema de arranque (themes.xml) pinta la ventana con el fondo del
        // sistema (claro u oscuro); si la persona ha forzado el otro tema, se
        // cambia el fondo de la ventana antes del primer fotograma de Compose,
        // o se ve un destello en cada apertura. Ink y Paper de ui/theme/Color.kt.
        window.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(
                when {
                    // «Negro» (fase 3 de docs/diseno-apariencia.md): #000000.
                    Preferences.apariencia(this).tema == es.secureaudit.privchat.apariencia.Tema.NEGRO -> 0xFF000000.toInt()
                    temaOscuroInicial() -> 0xFF0B0E11.toInt()
                    else -> 0xFFF5F7FA.toInt()
                },
            ),
        )
        setContent {
            // El tema vive aqui arriba porque envuelve tambien la pantalla del
            // PIN, que se pinta antes de abrir nada. Cambiarlo en Ajustes →
            // Apariencia repinta al instante y ajusta los iconos de las barras.
            // Desde la fase 3 viaja con el resto de la apariencia (letra,
            // burbujas, fondo...), que las pantallas leen de LocalApariencia.
            // La clave: tras un borrado (pánico, «Borrar todo») se relee del
            // fichero, que ha vuelto al aspecto de serie (Preferences.barrerApariencia).
            var apariencia by remember(Preferences.aparienciaReleida.intValue) { mutableStateOf(Preferences.apariencia(this)) }
            val tema = apariencia.tema.texto
            val oscuro = temaOscuro(tema)
            LaunchedEffect(oscuro) { aplicarBarras(oscuro) }
            val cambiar: (es.secureaudit.privchat.apariencia.Apariencia) -> Unit = { nueva ->
                apariencia = nueva
                Preferences.setApariencia(this, nueva)
            }
            PrivChatTheme(tema, apariencia) {
                androidx.compose.runtime.CompositionLocalProvider(
                    es.secureaudit.privchat.ui.theme.LocalCambiarApariencia provides cambiar,
                ) {
                    PrivChatRoot(
                        onAplicarSeguridadDePantalla = ::aplicarSeguridadDePantalla,
                        tema = tema,
                        onSetTema = { nuevo -> cambiar(apariencia.copy(tema = es.secureaudit.privchat.apariencia.Tema.de(nuevo))) },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        recogerEnlace(intent)
    }

    /** Ver [AppLock.alApagarPantalla]: la marca del plazo, tambien al apagarse la pantalla. */
    private val pantallaApagada = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            if (intent?.action == android.content.Intent.ACTION_SCREEN_OFF) AppLock.alApagarPantalla()
        }
    }

    override fun onStart() {
        super.onStart()
        es.secureaudit.privchat.disfraz.Disfraz.alVerse()
    }

    override fun onStop() {
        super.onStop()
        es.secureaudit.privchat.disfraz.Disfraz.alOcultarse(isChangingConfigurations)
        // El lanzador del disfraz se conmuta aquí, con la app ya fuera de la
        // vista: ver Disfraz.aplicarLanzador. El color del icono espera a que
        // la persona se haya ido de verdad (Disfraz.aplicarColor).
        if (!isChangingConfigurations) es.secureaudit.privchat.disfraz.Disfraz.alIrseAlFondo(applicationContext)
    }

    /**
     * Lo que la app abre con una intención desde la actividad pasa por aquí
     * (selectores de archivos, enlaces, compartir, Ajustes del sistema; los
     * diálogos de permisos no, y tampoco paran la actividad). Se apunta para
     * que el `onStop` que provoca no cuente como «la persona se ha ido»: el
     * color del icono no se conmuta entonces (Disfraz.alAbrirOtraPantalla).
     * Después de `super`: si no hay quien lo abra y lanza, no queda apuntado.
     */
    override fun startActivityForResult(intent: android.content.Intent, requestCode: Int, options: android.os.Bundle?) {
        super.startActivityForResult(intent, requestCode, options)
        es.secureaudit.privchat.disfraz.Disfraz.alAbrirOtraPantalla(applicationContext)
    }

    override fun onResume() {
        super.onResume()
        es.secureaudit.privchat.disfraz.Disfraz.alVolverAlFrente(applicationContext)
        // La ficha de recientes, al día: tras un borrado se forzó la del verde
        // y, si luego se vuelve a elegir el mismo color, sobra.
        es.secureaudit.privchat.disfraz.Disfraz.aplicarTarea(this)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pantallaApagada) }
        // Cerrar de verdad (no girar): la proxima vez se empieza por la lista.
        if (isFinishing && !isChangingConfigurations) PantallaViva.olvidar()
        super.onDestroy()
    }

    /** Un `VIEW` de `https://privchat.wiki/i#…`: se guarda en memoria y nada más. */
    private fun recogerEnlace(intent: android.content.Intent?) {
        if (intent?.action != android.content.Intent.ACTION_VIEW) return
        val url = intent.dataString ?: return
        es.secureaudit.privchat.chat.EnlaceEntrante.url.value = url
        // Que un «volver» no lo repita.
        intent.data = null
    }

    /**
     * Enciende o apaga `FLAG_SECURE` sobre la ventana.
     *
     * Tiene que vivir en la Activity porque es una propiedad de su ventana, no
     * del arbol de Compose: se aplica en `onCreate` con el valor guardado y
     * vuelve a llamarse cuando el usuario mueve el interruptor.
     */
    /**
     * Borde a borde sin `enableEdgeToEdge()` de androidx.activity.
     *
     * Play Console marcaba la app por usar `Window.setStatusBarColor` y
     * `Window.setNavigationBarColor`, obsoletos desde Android 15. No los
     * llamaba nuestro codigo: los llama `EdgeToEdgeApi29` dentro de la
     * biblioteca (la clase ofuscada `br0.a` del aviso). Se comprobo que subir
     * androidx.activity a la 1.13.0 NO lo arregla: su `EdgeToEdgeApi35`, la
     * que corre en Android 15 y 16, sigue llamando a los dos setters. Asi que
     * la unica salida limpia es no usar esa funcion: al quedar sin referencia,
     * R8 elimina la familia `EdgeToEdge*` entera y el paquete deja de contener
     * las llamadas (§4.35 de implementacion).
     *
     * Lo que hace, todo con APIs vigentes:
     * - El contenido se dibuja bajo las barras del sistema.
     * - Iconos de las barras segun el tema: claros sobre oscuro, oscuros
     *   sobre claro (1.11.2).
     * - Sin velo de contraste en las barras (API 29+, vigente).
     *
     * En Android 15+ las barras son transparentes por sistema, asi que no hay
     * nada mas que hacer. En Android 13 y 14 el color de las barras sale del
     * tema, que no lo fija: queda el negro de `Theme.Material`, sobre un fondo
     * que ya es casi negro. Se prefiere esa diferencia imperceptible a
     * reintroducir la API obsoleta.
     */
    private fun bordeABorde() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // El valor guardado, para el primer fotograma; «sistema» se lee del
        // uiMode, y la composicion vuelve a llamar a aplicarBarras si cambia.
        aplicarBarras(oscuro = temaOscuroInicial())
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
    }

    /**
     * El tema resuelto antes de componer nada: lo guardado, y con «sistema»
     * (el de por defecto desde la 2.14.0) lo que diga el modo nocturno del
     * aparato. Lo mismo que calcula [temaOscuro] dentro de la composicion.
     */
    private fun temaOscuroInicial(): Boolean = when (Preferences.tema(this)) {
        Preferences.TEMA_CLARO -> false
        Preferences.TEMA_SISTEMA ->
            (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        else -> true // oscuro y negro
    }

    /** Iconos de las barras del sistema: claros sobre tema oscuro, oscuros sobre claro. */
    private fun aplicarBarras(oscuro: Boolean) {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !oscuro
            isAppearanceLightNavigationBars = !oscuro
        }
    }

    /** Lo que dice el ajuste de bloquear capturas (lo último que se pidió). */
    private var seguridadPedida = false

    private fun aplicarSeguridadDePantalla(activo: Boolean) {
        seguridadPedida = activo
        if (activo || PantallaPropia.compartiendo.value) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE,
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

/**
 * La pantalla abierta, viva mientras viva el proceso y los mismos servicios
 * (2.22.1, §4.125): girar el telefono vuelve a crear la Activity y, con ella,
 * toda la composicion; sin esto se volvia a la lista de chats. Va en memoria
 * y no en el `Bundle` del estado guardado, que Android conserva fuera del
 * proceso: el id de un contacto no tiene por que salir de aqui. Si el
 * sistema mata el proceso, se empieza por la lista (y por el PIN si toca).
 * Al cerrar la app de verdad (atras desde la lista) se olvida.
 */
private object PantallaViva {
    @Volatile var servicios: PrivChatServices? = null
    @Volatile var pantalla: Screen? = null

    fun olvidar() {
        servicios = null
        pantalla = null
    }
}

/** Como `remember { mutableStateOf(Screen.Contacts) }`, pero sobrevive a girar el telefono. */
@Composable
private fun rememberPantalla(services: PrivChatServices): MutableState<Screen> = remember(services) {
    val previa = PantallaViva.pantalla.takeIf { PantallaViva.servicios === services }
    PantallaViva.servicios = services
    object : MutableState<Screen> {
        private val estado = mutableStateOf(previa ?: Screen.Contacts)
        override var value: Screen
            get() = estado.value
            set(v) {
                estado.value = v
                PantallaViva.pantalla = v
            }
        override fun component1(): Screen = value
        override fun component2(): (Screen) -> Unit = { value = it }
    }
}

/** Navegación mínima: la app tiene tres pantallas y ninguna necesita back stack propio. */
private sealed interface Screen {
    data object Contacts : Screen
    data object Identity : Screen
    /** Ajustes (1.12.0): lo que hasta la 1.11.3 vivia mezclado en Mi identidad. */
    data object Ajustes : Screen
    data object ScanQr : Screen
    /** [desdeLista]: desde la lista vacía (2.22.1), con la invitación nueva ya pedida y «Atrás» a la lista. */
    /** [tras] (Mi perfil, §19.1): "qr" enseña la invitación recién creada; "enlace" la comparte. */
    data class Invitations(val desdeLista: Boolean = false, val tras: String? = null) : Screen
    data object Donate : Screen
    /**
     * @param compararFingerprint abre el chat con el dialogo de comparacion
     *   manual ya desplegado. Hace falta porque ese dialogo vive dentro de
     *   ChatScreen y su estado es interno: "Comparar digitos a mano" en la
     *   pantalla de verificacion navegaba al chat y ahi se quedaba, sin abrir
     *   nada, que es justo el sitio donde el usuario esperaba el dialogo.
     */
    data class Chat(
        val peerId: String,
        val compararFingerprint: Boolean = false,
        /** Historias (2.9.0): abrir el chat para responder en privado a este clip. */
        val responderAHistoria: String? = null,
        /** O113 (§19.7): abrir directamente su perfil (desde los miembros de un grupo). */
        val abrirPerfil: Boolean = false,
        /** O115 (§19.9): (consulta, id del mensaje) para abrir el chat buscando, en ese mensaje. */
        val busqueda: Pair<String, String>? = null,
    ) : Screen
    /** El chat de un grupo, por su group_id; [busqueda] como en [Chat]. */
    data class GrupoChat(val groupId: String, val busqueda: Pair<String, String>? = null) : Screen
    /** Un canal, propio (publicar) o suscrito (leer); [busqueda] = (consulta, seq de la publicación). */
    data class CanalChat(val canalId: String, val propio: Boolean, val busqueda: Pair<String, Int>? = null) : Screen
    data class Verify(val peerId: String) : Screen
    data class ScanVerification(val peerId: String) : Screen
    /**
     * Cámara para una foto. [proposito] dice para qué: "chat" (al chat de
     * [peerId], con su pie), "perfil" (mi foto), "grupo" (la del grupo
     * [peerId] = group_id) o "canal" (la del canal [peerId] = canal_id).
     */
    data class CapturaFoto(val peerId: String, val proposito: String = "chat") : Screen
    /** Escanear documentos a PDF (docs/diseno-escaner-pdf.md), solo en chats 1:1. */
    data class Escaner(val peerId: String) : Screen

    /** Encuadre a mano de una foto de perfil/grupo/canal ya limpia, antes de aplicarla (1.13.1). */
    class RecorteFoto(val destino: CapturaFoto, val jpeg: ByteArray) : Screen

    /**
     * Cámara para grabar un videomensaje para [peerId]. [frontal] abre con la
     * cámara delantera: es «responder con vídeo» (diseno-videollamadas.md §7.5).
     */
    data class GrabarVideo(val peerId: String, val frontal: Boolean = false) : Screen

    /** Historias (2.9.0, docs/diseno-reels.md): grabar un clip con sus limites, y las mias. */
    data object GrabarHistoria : Screen
    data object MisHistorias : Screen
}

@Composable
private fun PrivChatRoot(
    onAplicarSeguridadDePantalla: (Boolean) -> Unit,
    tema: String,
    onSetTema: (String) -> Unit,
) {
    val context = LocalContext.current
    val res = LocalResources.current
    // Si los servicios ya estan abiertos (girar el telefono vuelve a crear la
    // Activity, no el proceso), se sigue donde se estaba: sin «Abriendo
    // identidad» ni volver a la lista (2.22.1, §4.125). Viven en AppServices,
    // fuera de la Activity, igual que la recepcion.
    var load by remember { mutableStateOf<AppLoad>(AppServices.current()?.let { AppLoad.Ready(it) } ?: AppLoad.Loading) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var serviceRunning by remember { mutableStateOf(false) }
    var serviceWanted by remember { mutableStateOf(Preferences.backgroundServiceEnabled(context)) }
    var screenSecurity by remember { mutableStateOf(Preferences.screenSecurityEnabled(context)) }
    var coverTraffic by remember { mutableStateOf(Preferences.coverTrafficEnabled(context)) }
    var appLock by remember { mutableStateOf(Preferences.appLockEnabled(context)) }
    var appLockDelay by remember { mutableIntStateOf(Preferences.appLockDelaySeconds(context)) }
    var wipeOnFailed by remember { mutableStateOf(Preferences.wipeOnFailedAttempts(context)) }
    var notifSender by remember { mutableStateOf(Preferences.notifyShowSender(context)) }
    var notifText by remember { mutableStateOf(Preferences.notifyShowText(context)) }
    var sonidoDentro by remember { mutableStateOf(Preferences.sonidoDentroEnabled(context)) }
    var pin by remember { mutableStateOf<String?>(null) }
    var unlocking by remember { mutableStateOf(false) }
    // Bloqueo de la interfaz al volver de segundo plano. Ver AppLock: el PIN
    // cifraba el almacen pero no cerraba la app, asi que quien cogia el movil
    // desbloqueado lo veia todo.
    var bloqueada by remember { mutableStateOf(AppLock.bloqueada()) }
    var pinFallido by remember { mutableStateOf(false) }
    var comprobandoPin by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Con el disfraz puesto, «atrás» en la lista de chats vuelve a la
    // calculadora en vez de salir (docs/diseno-calculadora.md §5.5): el
    // «alguien se acerca» en un gesto que ya se tiene en el pulgar. Va antes
    // que los de ReadyApp, que tienen prioridad cuando están encendidos.
    BackHandler(enabled = es.secureaudit.privchat.disfraz.Disfraz.puestoUi.value && load is AppLoad.Ready && !bloqueada) {
        AppLock.bloquearYa(context)
        bloqueada = AppLock.bloqueada()
    }
    // «Probarlo ahora» del disfraz (2.24.0): el mismo bloqueo en caliente,
    // pedido desde Ajustes sin subir un callback por ReadyApp.
    val bloqueoPedido = AppLock.bloqueoPedido.intValue
    LaunchedEffect(bloqueoPedido) {
        if (bloqueoPedido > 0) bloqueada = AppLock.bloqueada()
    }
    // Compartir la pantalla en una llamada (O333) se corta al bloquearse PrivChat con el PIN, como en el escritorio.
    LaunchedEffect(bloqueada) {
        val s = (load as? AppLoad.Ready)?.services
        if (bloqueada && s != null && PantallaPropia.compartiendo.value) {
            withContext(Dispatchers.IO) { runCatching { s.salas.pantalla(null) } }
        }
    }

    val duenoDelCiclo = LocalLifecycleOwner.current
    DisposableEffect(duenoDelCiclo) {
        val observador = LifecycleEventObserver { _, evento ->
            when (evento) {
                // Girar el telefono (o cualquier cambio de configuracion: letra,
                // modo oscuro, ventana dividida) para y vuelve a crear la
                // Activity sin que la app haya ido al fondo: no cuenta como
                // salir, o con «Bloquear al cabo de: al momento» girar pedia el
                // PIN (2.22.1, §4.125). Irse al fondo y apagar la pantalla, igual que antes.
                Lifecycle.Event.ON_STOP -> if ((context as? android.app.Activity)?.isChangingConfigurations != true) AppLock.alSalir()
                Lifecycle.Event.ON_START -> {
                    bloqueada = AppLock.alVolver(context)
                    es.secureaudit.privchat.service.Notificaciones.limpiar(context)
                }
                else -> Unit
            }
        }
        duenoDelCiclo.lifecycle.addObserver(observador)
        onDispose { duenoDelCiclo.lifecycle.removeObserver(observador) }
    }

    // La notificación persistente es requisito del foreground service. Si el
    // usuario la deniega, el servicio no puede correr y los reintentos solo
    // avanzan con la app abierta: se dice tal cual en la pantalla de identidad.
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            // El resultado importa: si el sistema no deja arrancarlo, la
            // pantalla de identidad tiene que decir que no está activo en vez
            // de afirmar que mantiene la cola cuando no la mantiene nadie.
            serviceRunning = PrivChatService.start(context)
        }
    }

    /**
     * Enciende o apaga el servicio y recuerda la decisión.
     *
     * Sin recordarla no sería una decisión: al siguiente arranque la app lo
     * volvería a levantar y el usuario no tendría forma de mantenerlo apagado.
     */
    fun setServiceWanted(wanted: Boolean) {
        serviceWanted = wanted
        Preferences.setBackgroundServiceEnabled(context, wanted)
        if (!wanted) {
            PrivChatService.stop(context)
            serviceRunning = false
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            serviceRunning = PrivChatService.start(context)
        } else {
            // Volver a activarlo es también la forma de pedir otra vez el
            // permiso que se denegó en su día. Si Android ya no muestra el
            // diálogo (denegado dos veces), no pasa nada: el texto de la
            // pantalla explica que hay que concederlo en los ajustes.
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /**
     * Comparte la app por el canal que elija el usuario.
     *
     * Texto fijo: no lleva nada suyo — ni su peer_id, ni su direccion onion, ni
     * ninguna invitacion. Compartir la app y compartir el acceso a uno mismo son
     * dos cosas distintas, y mezclarlas seria facil de hacer y dificil de
     * deshacer una vez enviado.
     */
    fun compartirApp() {
        val envio = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(
                android.content.Intent.EXTRA_TEXT,
                res.getString(R.string.share_text) + "\n\n" + FICHA_PLAY_WEB,
            )
        }
        runCatching {
            context.startActivity(
                android.content.Intent.createChooser(envio, res.getString(R.string.share_chooser)),
            )
        }
    }

    /**
     * Abre la ficha de Google Play.
     *
     * A proposito **no** se usa la API de valoracion dentro de la app: exige
     * `com.google.android.play:review`, una libreria de Google Play Services, y
     * con ella la app pasaria a comunicarse con servidores de Google. Eso
     * contradice lo que afirma su politica de privacidad —que ninguna
     * biblioteca de terceros transmite datos por su cuenta— y en una app cuyo
     * argumento entero es que no hay servidores, es un precio desproporcionado
     * por un dialogo.
     *
     * Se intenta primero el esquema `market://`, que abre la app de Play
     * directamente; si no hay ninguna app que lo atienda, se cae al enlace web.
     */
    fun valorarEnPlay() {
        val enPlay = android.content.Intent(
            android.content.Intent.ACTION_VIEW,
            Uri.parse("market://details?id=${context.packageName}"),
        )
        val enWeb = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(FICHA_PLAY_WEB))
        if (context.startActivitySafely(enPlay)) return
        context.startActivitySafely(enWeb)
    }

    /**
     * Trafico de relleno. El servicio lo comprueba en cada tick, asi que apagarlo
     * surte efecto sin reiniciar nada.
     */
    fun setCoverTraffic(enabled: Boolean) {
        coverTraffic = enabled
        Preferences.setCoverTrafficEnabled(context, enabled)
    }

    fun setNotifSender(enabled: Boolean) {
        notifSender = enabled
        Preferences.setNotifyShowSender(context, enabled)
    }

    fun setNotifText(enabled: Boolean) {
        notifText = enabled
        Preferences.setNotifyShowText(context, enabled)
    }

    fun setSonidoDentro(enabled: Boolean) {
        sonidoDentro = enabled
        Preferences.setSonidoDentroEnabled(context, enabled)
    }

    fun setAppLock(enabled: Boolean) {
        appLock = enabled
        Preferences.setAppLockEnabled(context, enabled)
    }

    /** «Bloquear al cabo de» (punto 3 del lote de endurecimiento). El PIN para alargarlo se pide en ReadyApp. */
    fun setAppLockDelay(seconds: Int) {
        appLockDelay = seconds
        Preferences.setAppLockDelaySeconds(context, seconds)
    }

    /**
     * Borrado tras PIN fallidos. Al apagarlo se pone la cuenta a cero: dejar
     * intentos gastados de una epoca en la que la funcion estaba encendida
     * significaria que volver a encenderla meses despues arranca a mitad de
     * camino, sin que nadie lo sepa.
     */
    fun setWipeOnFailed(enabled: Boolean) {
        wipeOnFailed = enabled
        Preferences.setWipeOnFailedAttempts(context, enabled)
        if (!enabled) Preferences.setIntentosFallidos(context, 0)
    }

    /** Bloqueo de capturas: se recuerda y se aplica a la ventana al instante. */
    fun setScreenSecurity(enabled: Boolean) {
        screenSecurity = enabled
        Preferences.setScreenSecurityEnabled(context, enabled)
        onAplicarSeguridadDePantalla(enabled)
    }

    // Keystore + disco + SQLCipher: fuera del hilo principal.
    LaunchedEffect(reloadTick) {
        // Tras el PIN de pánico con el disfraz: una calculadora y nada más
        // (D.3). No se abre ni se crea nada; la pantalla sigue en la calculadora.
        if (es.secureaudit.privchat.disfraz.Disfraz.soloCalculadora(context)) return@LaunchedEffect
        // Con los mismos servicios ya abiertos no hay nada que cargar: no se
        // enseña la pantalla de carga (que desmontaba el chat abierto).
        val abiertos = AppServices.current()
        if (abiertos == null || (load as? AppLoad.Ready)?.services !== abiertos) load = AppLoad.Loading
        val attempted = pin
        var resultado = withContext(Dispatchers.IO) { loadApp(context, attempted) }
        // PIN de pánico: si el PIN no abre pero es el de pánico, se destruye
        // todo aquí mismo y se arranca limpio, como el borrado por intentos.
        // Se comprueba solo cuando el PIN falla, así el desbloqueo normal no
        // paga un segundo Argon2id.
        if (resultado is AppLoad.Locked && (resultado as AppLoad.Locked).wrongPin &&
            attempted != null && withContext(Dispatchers.IO) { clavesDe(context).isPanicPin(attempted) }
        ) {
            withContext(Dispatchers.IO) {
                PrivChatService.stop(context)
                AppServices.factoryReset(context)
            }
            AppLock.olvidar(context)
            pin = null
            resultado = withContext(Dispatchers.IO) { loadApp(context, null) }
        }
        // Si un borrado barrió la apariencia, la raíz la relee ahora, con la
        // pantalla vieja ya desmontada (load era Loading).
        if (Preferences.releerAparienciaSiSeBarrio()) {
            // La tarea pudo quedar colgando del icono de color que se apagó.
            (context as? android.app.Activity)?.let { es.secureaudit.privchat.disfraz.Disfraz.aplicarTarea(it) }
        }
        load = resultado
        unlocking = false
        (resultado as? AppLoad.Ready)?.let { r ->
            withContext(Dispatchers.IO) { es.secureaudit.privchat.disfraz.Disfraz.alAbrirAlmacen(context, r.services.pinEnabled()) }
        }
        if (load is AppLoad.Ready) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            // Si el usuario lo apagó, se respeta y no se le vuelve a pedir
            // nada: es su decisión, no un estado que haya que restaurar.
            if (serviceWanted) {
                if (granted) {
                    serviceRunning = PrivChatService.start(context)
                } else {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            RetryWorker.schedule(context)
        }
    }

    // Con el disfraz, la calculadora en vez de PinScreen (y en vez de la
    // pantalla de carga, que dice de quién es); un solo sitio de llamada.
    if (es.secureaudit.privchat.ui.esPuertaCalculadora(load, bloqueada)) {
        es.secureaudit.privchat.ui.PuertaCalculadora(load) { abierto, cargado ->
            if (abierto != null) {
                pin = abierto
                // La puerta ya cargó con ese PIN (§2.5 del diagnóstico): se
                // adopta su resultado en el acto. Con la app abierta, el
                // efecto de abajo ve los mismos servicios y no pasa por
                // «cargando»; con otro resultado final (base ilegible,
                // identidad ilegible, migración pendiente) se pinta su
                // pantalla sin volver a derivar el PIN.
                when (cargado) {
                    is AppLoad.Ready -> { load = cargado; reloadTick++ }
                    null, is AppLoad.Loading, is AppLoad.Locked -> reloadTick++
                    else -> load = cargado
                }
            } else {
                bloqueada = false
                pinFallido = false
            }
        }
    } else when (val current = load) {
        is AppLoad.Loading -> if (unlocking) {
            PinScreen(wrongPin = false, busy = true, onUnlock = {})
        } else {
            LoadingScreen()
        }

        is AppLoad.Locked -> PinScreen(
            wrongPin = current.wrongPin,
            busy = false,
            onUnlock = { entered ->
                pin = entered
                unlocking = true
                reloadTick++
            },
            // «No recuerdo el PIN: empezar de cero» (09-10-2026): el mismo
            // borrado total que el PIN de pánico, pedido y confirmado.
            onEmpezarDeCero = {
                unlocking = true
                scope.launch {
                    withContext(Dispatchers.IO) {
                        PrivChatService.stop(context)
                        AppServices.factoryReset(context)
                    }
                    AppLock.olvidar(context)
                    pin = null
                    reloadTick++
                }
            },
        )

        // Una identidad de 1.x (2.0, docs/diseno-firmas-postcuanticas.md §7.1):
        // la pantalla de una vez. Al confirmar, la siguiente carga migra.
        is AppLoad.MigracionPendiente -> MigracionScreen(
            trabajando = false,
            onConfirmar = {
                Preferences.setMigracion2Confirmada(context, true)
                reloadTick++
            },
        )

        // La identidad abre y la base no (fallo 124): la pantalla dice la
        // verdad y conserva la identidad; «Borrar todo» solo en su menu.
        is AppLoad.BaseIlegible -> es.secureaudit.privchat.ui.EstadoRotoScreen(
            conPin = current.conPin,
            pin = pin,
            onRecargar = { reloadTick++ },
            onBorrarTodo = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        PrivChatService.stop(context)
                        AppServices.factoryReset(context)
                    }
                    AppLock.olvidar(context)
                    pin = null
                    reloadTick++
                }
            },
        )

        is AppLoad.Unavailable -> UnavailableScreen(
            reason = current.reason,
            onRetry = { reloadTick++ },
            onFactoryReset = {
                scope.launch {
                    withContext(Dispatchers.IO) { AppServices.factoryReset(context) }
                    reloadTick++
                }
            },
        )

        // Bloqueada: se pide el PIN **sin** cerrar los servicios. Cerrarlos
        // significaria dejar de recibir mensajes en segundo plano, que es media
        // razon de ser de la app; esto es un bloqueo de la interfaz y se dice
        // asi en su sitio. Ver AppLock.
        is AppLoad.Ready if bloqueada -> PinScreen(
            wrongPin = pinFallido,
            busy = comprobandoPin,
            intentosRestantes = if (Preferences.wipeOnFailedAttempts(context)) {
                AppLock.intentosRestantes(context)
            } else {
                null
            },
            onEmpezarDeCero = {
                comprobandoPin = true
                scope.launch {
                    withContext(Dispatchers.IO) {
                        PrivChatService.stop(context)
                        AppServices.factoryReset(context)
                    }
                    AppLock.olvidar(context)
                    // Loading ANTES de soltar el bloqueo: con los servicios ya
                    // destruidos, redibujar ReadyApp un solo fotograma leia
                    // db_key.bin, que ya no existe (visto el 24-10 al probar el
                    // PIN de panico en caliente; el mismo patron del fallo 110).
                    load = AppLoad.Loading
                    comprobandoPin = false
                    bloqueada = false
                    pin = null
                    reloadTick++
                }
            },
            onUnlock = { tecleado ->
                comprobandoPin = true
                scope.launch {
                    val abre = withContext(Dispatchers.IO) {
                        AppLock.desbloquear(context, current.services, tecleado)
                    }
                    if (abre) {
                        comprobandoPin = false
                        bloqueada = false
                        pinFallido = false
                    } else if (withContext(Dispatchers.IO) { clavesDe(context).isPanicPin(tecleado) }) {
                        // PIN de pánico con la app ya abierta: mismo borrado
                        // total que el de intentos, sin pasar por "PIN incorrecto".
                        // Antes, el aviso a los contactos de pánico
                        // (docs/diseno-panico-y-voz.md §3.2): con tope de 10 s,
                        // 0 sin vía viva, y se traga cualquier fallo. Nada de
                        // esto retrasa más que el tope ni impide el borrado.
                        withContext(Dispatchers.IO) {
                            runCatching {
                                current.services.engine.avisarPanico(
                                    es.secureaudit.privchat.chat.TOPE_PANICO_MS,
                                    res.getString(R.string.panico_texto_fabrica),
                                )
                            }
                            PrivChatService.stop(context)
                            AppServices.factoryReset(context)
                        }
                        AppLock.olvidar(context)
                        // Loading antes de soltar el bloqueo (ver «empezar de cero» arriba).
                        load = AppLoad.Loading
                        comprobandoPin = false
                        bloqueada = false
                        pin = null
                        reloadTick++
                    } else {
                        comprobandoPin = false
                        pinFallido = true
                        if (AppLock.intentoFallido(context)) {
                            // El usuario encendio el borrado por intentos y se
                            // han agotado. Se hace lo mismo que el boton de
                            // empezar de cero: destruir claves y sobrescribir.
                            withContext(Dispatchers.IO) {
                                PrivChatService.stop(context)
                                AppServices.factoryReset(context)
                            }
                            AppLock.olvidar(context)
                            load = AppLoad.Loading
                            bloqueada = false
                            pin = null
                            reloadTick++
                        }
                    }
                }
            },
        )

        // Las condiciones de uso van por fuera de ReadyApp: hasta aceptarlas
        // no se compone nada de dentro (ui/Condiciones.kt).
        is AppLoad.Ready -> es.secureaudit.privchat.ui.ConCondiciones { androidx.compose.runtime.CompositionLocalProvider(
            // Los borradores por chat (2.22.1, §4.125), fuera de ReadyApp por tamaño.
            es.secureaudit.privchat.ui.LocalBorradores provides remember(current.services) {
                es.secureaudit.privchat.ui.ControlBorradores(current.services.estadoChats)
            },
        // La barra de una llamada de grupo recogida (ui/SalaScreen.kt) va por fuera: ocupa su sitio arriba y la app baja.
        ) { es.secureaudit.privchat.ui.ConBarraDeSala(current.services) { ReadyApp(
            services = current.services,
            scope = scope,
            // La copia de seguridad periodica (docs/diseno-copia-periodica.md).
            // Restaurar en limpio sigue el camino de la mudanza: primero se
            // tiran los servicios y la identidad que este telefono se acaba
            // de crear solo, y solo despues se coloca la copia. Si falla,
            // CopiaApp deja el telefono sin identidad y el arranque crea otra.
            copia = remember(current.services) {
                es.secureaudit.privchat.ui.AccionesCopia(context, current.services, scope) { uri, frase, pinCopia, alTerminar ->
                    scope.launch {
                        val error = withContext(Dispatchers.IO) {
                            runCatching {
                                PrivChatService.stop(context)
                                RetryWorker.cancel(context)
                                AppServices.factoryReset(context, conservarApariencia = true)
                                es.secureaudit.privchat.chat.CopiaApp.restaurar(context, uri, frase, pinCopia)
                            }.exceptionOrNull()
                        }
                        if (error == null) {
                            pin = pinCopia
                            alTerminar(null)
                        } else {
                            Log.w("PrivChatUi", "Restaurar copia fallo", error)
                            alTerminar(
                                when (error) {
                                    is es.secureaudit.p2pmsg.storage.Copia.FraseIncorrecta -> res.getString(R.string.copia_frase_incorrecta)
                                    else -> res.getString(R.string.copia_restaurar_error, es.secureaudit.privchat.ui.textoDeErrorOGenerico(res, error))
                                },
                            )
                            pin = null
                        }
                        reloadTick++
                    }
                }
            },
            serviceRunning = serviceRunning,
            serviceWanted = serviceWanted,
            onSetServiceWanted = ::setServiceWanted,
            screenSecurity = screenSecurity,
            onSetScreenSecurity = ::setScreenSecurity,
            tema = tema,
            onSetTema = onSetTema,
            appLock = appLock,
            onSetAppLock = ::setAppLock,
            appLockDelay = appLockDelay,
            onSetAppLockDelay = ::setAppLockDelay,
            wipeOnFailed = wipeOnFailed,
            onSetWipeOnFailed = ::setWipeOnFailed,
            notifSender = notifSender,
            onSetNotifSender = ::setNotifSender,
            notifText = notifText,
            onSetNotifText = ::setNotifText,
            sonidoDentro = sonidoDentro,
            onSetSonidoDentro = ::setSonidoDentro,
            onShare = ::compartirApp,
            onRate = ::valorarEnPlay,
            coverTraffic = coverTraffic,
            onSetCoverTraffic = ::setCoverTraffic,
            onFactoryReset = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        PrivChatService.stop(context)
                        RetryWorker.cancel(context)
                        AppServices.factoryReset(context)
                    }
                    pin = null
                    reloadTick++
                }
            },
            // Traer una identidad de otro telefono (1.23.0). El orden importa:
            // primero se tiran los servicios y se borra la identidad que este
            // telefono se acaba de crear solo —nadie la conoce todavia—, y
            // solo despues se escribe la que llega. Si la importacion falla,
            // MudanzaApp deja el telefono sin identidad, que es como estaba, y
            // el arranque genera otra: nunca queda una a medias.
            onImportarMudanza = { uri, frase, pinMudanza, alTerminar ->
                scope.launch {
                    val error = withContext(Dispatchers.IO) {
                        runCatching {
                            PrivChatService.stop(context)
                            RetryWorker.cancel(context)
                            AppServices.factoryReset(context, conservarApariencia = true)
                            MudanzaApp.importar(context, uri, frase.toCharArray(), pinMudanza)
                        }.exceptionOrNull()
                    }
                    if (error == null) {
                        // El PIN que abre lo que acaba de llegar es el del
                        // telefono de origen: se lo damos ya montado para que
                        // no lo tenga que teclear otra vez.
                        pin = pinMudanza
                        alTerminar(null)
                        reloadTick++
                    } else {
                        Log.w("PrivChatUi", "Importar mudanza fallo", error)
                        alTerminar(
                            when (error) {
                                is Mudanza.FraseIncorrecta ->
                                    res.getString(R.string.mudanza_frase_incorrecta)
                                else -> res.getString(R.string.mudanza_error, es.secureaudit.privchat.ui.textoDeErrorOGenerico(res, error))
                            },
                        )
                        // La identidad se ha ido con el factoryReset: hay que
                        // volver a montar para que el arranque cree una nueva
                        // y la app no se quede en el limbo.
                        pin = null
                        reloadTick++
                    }
                }
            },
        ) } } }
    }
}

/**
 * Lee un dato del material de clave (si hay PIN, si hay PIN de pánico) cada
 * vez que termina una operación de claves, y **conserva el último valor
 * mientras hay una en marcha**.
 *
 * Fallo 128 (16-12-2026): se releía también al empezar. Al borrar la identidad
 * o traer una mudanza, la lectura coincidía con la destrucción de `db_key.bin`
 * y de la clave del Keystore, lanzaba en plena composición y la app moría a
 * mitad de la operación, sin que la mudanza llegara a entrar. El
 * `runCatching` cubre el hueco que queda: que la operación empiece justo
 * después de mirar [enCurso].
 */
@Composable
private fun leerEntreOperacionesDeClaves(
    enCurso: es.secureaudit.p2pmsg.storage.OperacionDeClaves.EnCurso?,
    leer: () -> Boolean,
): Boolean {
    val ultimo = remember { arrayOfNulls<Boolean>(1) }
    return remember(enCurso) {
        if (enCurso == null || ultimo[0] == null) {
            runCatching(leer)
                .onSuccess { ultimo[0] = it }
                .onFailure { Log.w("PrivChatUi", "Material de clave ilegible durante una operación: ${it.javaClass.simpleName}") }
        }
        ultimo[0] ?: false
    }
}

@Composable
private fun ReadyApp(
    services: PrivChatServices,
    scope: CoroutineScope,
    copia: es.secureaudit.privchat.ui.AccionesCopia,
    serviceRunning: Boolean,
    serviceWanted: Boolean,
    onSetServiceWanted: (Boolean) -> Unit,
    screenSecurity: Boolean,
    onSetScreenSecurity: (Boolean) -> Unit,
    tema: String,
    onSetTema: (String) -> Unit,
    appLock: Boolean,
    onSetAppLock: (Boolean) -> Unit,
    appLockDelay: Int,
    onSetAppLockDelay: (Int) -> Unit,
    wipeOnFailed: Boolean,
    onSetWipeOnFailed: (Boolean) -> Unit,
    notifSender: Boolean,
    onSetNotifSender: (Boolean) -> Unit,
    notifText: Boolean,
    sonidoDentro: Boolean,
    onSetNotifText: (Boolean) -> Unit,
    onSetSonidoDentro: (Boolean) -> Unit,
    onShare: () -> Unit,
    onRate: () -> Unit,
    coverTraffic: Boolean,
    onSetCoverTraffic: (Boolean) -> Unit,
    onFactoryReset: () -> Unit,
    /**
     * Traer una identidad de otro teléfono (1.23.0). Vive fuera porque hay
     * que **borrar** la identidad de este teléfono, escribir la que llega y
     * volver a montar los servicios, y eso no se puede hacer desde dentro de
     * los servicios que se están tirando.
     */
    onImportarMudanza: (uri: Uri, frase: String, pin: String, alTerminar: (String?) -> Unit) -> Unit =
        { _, _, _, _ -> },
) {
    val context = LocalContext.current
    val res = LocalResources.current
    val engine = services.engine
    val state by engine.state.collectAsState()
    // Al cambiar el reloj en Ajustes → Apariencia (24 h o a. m./p. m.) se rehacen
    // las horas ya pintadas, que viajan hechas en el estado del motor.
    val reloj = es.secureaudit.privchat.ui.theme.LocalApariencia.current.hora
    var relojPintado by remember { mutableStateOf(reloj) }
    LaunchedEffect(reloj) {
        if (reloj != relojPintado) {
            relojPintado = reloj
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { engine.refresh() } }
        }
    }
    // Pánico y voz (docs/diseno-panico-y-voz.md): un objeto, no lambdas, por el tamaño de este método.
    val accionesPanico = remember { es.secureaudit.privchat.ui.AccionesPanico(engine) }
    // Mis notas (1.17.0): el motor deja el nombre vacio; aqui va en el idioma
    // de la app. Es el mismo objeto para la lista, el chat y los reenvios.
    // Mis notas, con lo proximo de hoy o de mañana debajo de su nombre si lo
    // hay. Fuera de aqui: esta funcion roza el tamaño maximo de un metodo.
    val notasUi = es.secureaudit.privchat.ui.notasConLoProximo(state)
    val canalesState by services.canales.state.collectAsState()
    val pestanasState by services.pestanas.state.collectAsState()
    val estadoChatsState by services.estadoChats.state.collectAsState()
    val dummyTraffic by engine.dummyTraffic.collectAsState()
    val torStatus by services.torStatus.collectAsState()
    val torAlcanzable by services.torAlcanzable.collectAsState()
    // La comprobacion de version nueva del APK directo (punto 4), fuera de aqui por tamaño.
    es.secureaudit.privchat.ui.ComprobadorVersionNueva(torStatus, services)
    // La llamada en curso, encima de todo (docs/diseno-videollamadas.md §15.5).
    es.secureaudit.privchat.ui.CapaLlamada(services)
    // Y la llamada de grupo, con su timbre (docs/diseno-llamadas-grupo-y-directos.md §14.4).
    es.secureaudit.privchat.ui.CapaSala(services)
    val screenEstado = rememberPantalla(services)
    var screen by screenEstado
    // La presentacion de bienvenida (1.18.0): hasta que se marque «no volver
    // a mostrar»; tambien desde Ajustes.
    val mostrandoPresentacionEstado = remember { mutableStateOf(!Preferences.presentacionVista(context)) }
    var mostrandoPresentacion by mostrandoPresentacionEstado
    /** Invitacion de canal recien escaneada, a la espera de confirmar. */
    val canalEscaneadoEstado = remember { mutableStateOf<String?>(null) }
    var canalEscaneado by canalEscaneadoEstado
    // Sobrevive al salto a la camara y vuelta: es lo que se le ensena al
    // usuario cuando regresa de escanear.
    val verificacionEstado = remember { mutableStateOf<ChatEngine.VerificationResult?>(null) }
    var verificacion by verificacionEstado
    /** Codigo recien escaneado, a la espera de que el usuario le ponga nombre. */
    val invitacionEscaneadaEstado = remember { mutableStateOf<String?>(null) }
    var invitacionEscaneada by invitacionEscaneadaEstado
    val quitandoPinEstado = remember { mutableStateOf(false) }
    var quitandoPin by quitandoPinEstado
    val errorQuitarPinEstado = remember { mutableStateOf<String?>(null) }
    var errorQuitarPin by errorQuitarPinEstado
    val comprobandoPinEstado = remember { mutableStateOf(false) }
    var comprobandoPin by comprobandoPinEstado
    // El snackbar es el de la copia (CopiaUi.kt): un remember menos en un
    // metodo que esta en el limite de tamaño.
    val snackbarHostState = copia.snackbar
    es.secureaudit.privchat.ui.CopiaHost(copia)
    // La mudanza (1.23.0), fuera de este metodo por tamaño: ui/MudanzaHost.kt.
    val mudanza = es.secureaudit.privchat.ui.rememberControlMudanza(services, scope, snackbarHostState, copia, onSetServiceWanted, onImportarMudanza)
    mudanza.Dialogos()
    val clipboard = LocalClipboard.current
    // El enlace de invitación (docs/diseno-enlace-invitacion.md §3.2): esta
    // pantalla solo existe con el almacén abierto y sin PIN por medio, así que
    // atenderlo aquí es atenderlo «al desbloquear». Fuera de aquí: ReadyApp
    // roza el tamaño máximo de un método.
    es.secureaudit.privchat.ui.AtenderEnlaceEntrante(snackbarHostState) { invitacionEscaneada = it; screen = Screen.Contacts }
    // Lo compartido desde otra app que esperaba al PIN (diario, fase 2).
    AtenderCompartido(engine)
    // Atras durante un cambio de claves se ignora con una linea (fallo 124, §1.5.c).
    es.secureaudit.privchat.ui.BloqueoAtrasDuranteClaves(snackbarHostState)
    val attachTargetEstado = remember { mutableStateOf<String?>(null) }
    var attachTarget by attachTargetEstado
    // Los puentes y la prueba del onion (Ajustes → Red), fuera de este metodo
    // por tamaño desde la 2.22.0: ui/PuentesHost.kt, mismo comportamiento.
    val puentes = es.secureaudit.privchat.ui.rememberEstadoPuentes(services, scope, torStatus)
    // El estado del PIN y del panico se lee de los servicios cada vez que
    // termina una operacion de claves (fallo 124, §1.7 del diagnostico):
    // nada local que se quede desfasado tras quitar el PIN.
    val clavesEnCurso by services.estadoClaves.collectAsState()
    val pinEnabled = leerEntreOperacionesDeClaves(clavesEnCurso) { services.pinEnabled() }
    val settingPinEstado = remember { mutableStateOf(false) }
    var settingPin by settingPinEstado
    val panicPinEnabled = leerEntreOperacionesDeClaves(clavesEnCurso) { services.panicPinEnabled() }
    val settingPanicPinEstado = remember { mutableStateOf(false) }
    var settingPanicPin by settingPanicPinEstado
    val panicPinErrorEstado = remember { mutableStateOf<String?>(null) }
    var panicPinError by panicPinErrorEstado
    val settingPanicPinBusyEstado = remember { mutableStateOf(false) }
    var settingPanicPinBusy by settingPanicPinBusyEstado

    // Acción que espera a que el usuario confirme con su PIN antes de ejecutarse
    // (apagar una defensa del PIN). null = no hay ninguna pendiente.
    val accionConPinEstado = remember { mutableStateOf<(() -> Unit)?>(null) }
    var accionConPin by accionConPinEstado
    val mensajeConPinEstado = remember { mutableStateOf("") }
    var mensajeConPin by mensajeConPinEstado
    val errorConPinEstado = remember { mutableStateOf<String?>(null) }
    var errorConPin by errorConPinEstado
    val comprobandoConPinEstado = remember { mutableStateOf(false) }
    var comprobandoConPin by comprobandoConPinEstado
    fun pedirPin(mensaje: String, accion: () -> Unit) {
        mensajeConPin = mensaje
        errorConPin = null
        accionConPin = accion
    }
    // Se ofrece el PIN una sola vez, con la identidad recien creada. Ver
    // PinOfferDialog y Preferences.pinOffered.
    val ofreciendoPinEstado = remember {
        mutableStateOf(
            services.identityWasJustCreated &&
                !services.pinEnabled() &&
                !Preferences.pinOffered(context),
        )
    }
    var ofreciendoPin by ofreciendoPinEstado

    fun copy(label: String, value: String) {
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, value)))
            snackbarHostState.showSnackbar(res.getString(R.string.copied, label))
        }
    }

    /** Ejecuta trabajo del engine en IO y enseña el motivo si falla; [alFallar] deshace lo pintado de antemano. */
    fun run(alFallar: () -> Unit = {}, block: () -> Unit) {
        scope.launch {
            val error = withContext(Dispatchers.IO) { runCatching(block).exceptionOrNull() }
            if (error != null) {
                alFallar()
                Log.w("PrivChatUi", "Acción fallida", error)
                // Una invitacion invalida es lo unico que el usuario puede
                // arreglar, asi que se traduce su motivo. El resto son fallos
                // que no deberian ocurrir: se enseña el mensaje tal cual, que
                // sirve para reportarlos.
                val texto = (error as? Attachments.TooLarge)?.let {
                    res.getString(R.string.attachment_too_large, it.megasAdjunto, it.megasMaximo)
                } ?: (error as? Fotos.NoDecodificable)?.let {
                    res.getString(R.string.photo_process_failed)
                } ?: (error as? Invitation.InvalidInvitation)?.let {
                    res.getString(
                        when (it.motivo) {
                            Invitation.MotivoInvitacionInvalida.NO_ES_PRIVCHAT ->
                                R.string.invitation_error_not_privchat
                            Invitation.MotivoInvitacionInvalida.VERSION_NO_SOPORTADA ->
                                R.string.invitation_error_unsupported_version
                            Invitation.MotivoInvitacionInvalida.MAL_FORMADA ->
                                R.string.invitation_error_malformed
                            Invitation.MotivoInvitacionInvalida.INCOMPLETA ->
                                R.string.invitation_error_incomplete
                            Invitation.MotivoInvitacionInvalida.MANIPULADA ->
                                R.string.invitation_error_tampered
                            Invitation.MotivoInvitacionInvalida.ES_LA_TUYA ->
                                R.string.invitation_error_is_yours
                            Invitation.MotivoInvitacionInvalida.YA_EXISTE ->
                                R.string.invitation_error_already_exists
                            Invitation.MotivoInvitacionInvalida.DE_VERSION_ANTERIOR ->
                                R.string.invitation_error_previous_version
                            Invitation.MotivoInvitacionInvalida.CADUCADA ->
                                R.string.invitation_error_expired
                        },
                    )
                } ?: (error as? es.secureaudit.privchat.chat.SinCapacidadGrande)?.let { e ->
                    // 2.15 (docs/diseno-grupos-200.md §3.1): quienes tienen que actualizar, con su nombre.
                    val nombres = e.peerIds.map { pid -> engine.state.value.contact(pid)?.name ?: pid.take(8) }
                    res.getString(R.string.group_sin_capacidad, nombres.joinToString(", "))
                } ?: (error as? SinSesion)?.let {
                    // §8.24: en lenguaje de persona, no «No hay sesión con f0e3…».
                    res.getString(R.string.error_sin_sesion)
                } ?: (error as? es.secureaudit.privchat.chat.Bloqueado)?.let {
                    res.getString(R.string.error_bloqueado)
                } ?: (error as? es.secureaudit.privchat.chat.SoloLectura)?.let {
                    res.getString(R.string.error_solo_lectura)
                } ?: (error as? es.secureaudit.privchat.chat.SinPermiso)?.let {
                    res.getString(R.string.error_sin_permiso)
                } ?: (error as? es.secureaudit.privchat.chat.NotaVozDemasiadoLarga)?.let {
                    res.getString(R.string.error_nota_voz_larga, es.secureaudit.privchat.ui.tiempo(it.topeMs))
                } ?: (error as? es.secureaudit.privchat.chat.EncuestaCerrada)?.let {
                    res.getString(R.string.error_encuesta_cerrada)
                } ?: (error as? es.secureaudit.privchat.chat.SinSoporteGb)?.let {
                    res.getString(
                        R.string.error_sin_soporte_gb,
                        Attachments.tamanoLegible(it.topeBytes),
                    )
                } ?: (error as? es.secureaudit.privchat.chat.DemasiadoGrande)?.let {
                    res.getString(
                        R.string.error_demasiado_grande,
                        Attachments.tamanoLegible(it.techoBytes),
                    )
                } ?: (error as? es.secureaudit.privchat.chat.ChatEngine.OrigenPerdido)?.let {
                    res.getString(R.string.error_origen_perdido)
                } ?: es.secureaudit.privchat.ui.textoDeErrorOGenerico(res, error)
                snackbarHostState.showSnackbar(texto)
            }
        }
    }

    // Foto para un chat 1:1 esperando su pie (1.12.1): (peer, fotos ya limpias).
    // Vive aqui y no en ChatScreen porque llega desde selectores y desde la
    // camara, que son otra pantalla. O103 (15-11): de la galería pueden ser varias.
    val chatFotoPendienteEstado = remember { mutableStateOf<Pair<String, List<Attachments.Picked>>?>(null) }
    var chatFotoPendiente by chatFotoPendienteEstado
    // Un archivo por encima del umbral espera el «si» del dialogo (1.18.0).
    val archivoGrandeEstado = remember { mutableStateOf<ArchivoGrandePendiente?>(null) }
    var archivoGrande by archivoGrandeEstado


    // «En persona» y el paquete (docs/diseno-sin-internet.md §7, §11). El
    // estado del transporte cercano dice con quien esta encendido y con
    // quien hay enlace; la pantalla del chat lo pinta.
    val enPersona = services.enPersona
    val estadoCerca by enPersona.estado.collectAsState()
    // La pantalla de «Hablar en persona» (28-09): su estado, sus permisos y
    // sus lanzadores viven en ui/EnPersonaHost.kt, como el paquete.
    val controlEnPersona = es.secureaudit.privchat.ui.rememberControlEnPersona(enPersona, snackbarHostState)
    val controlMiBuzon = es.secureaudit.privchat.ui.rememberControlMiBuzon(services)
    val controlMalla = es.secureaudit.privchat.ui.rememberControlMalla(services)
    val controlMallaPropia = es.secureaudit.privchat.ui.rememberControlMallaPropia(services, snackbarHostState)
    // «Transportar mensajes» a pantalla completa (27-09) e «Importar paquete»:
    // su estado y sus lanzadores viven en ui/PaqueteHost.kt, porque aquí ya no
    // cabían (la función pasaba del tope de 64 KB de la JVM).
    val controlPaquete = es.secureaudit.privchat.ui.rememberControlPaquete(
        engine = engine,
        nombreDe = { id -> state.contacts.firstOrNull { it.peerId == id }?.name },
        snackbar = snackbarHostState,
    )
    // OpenDocument y no GetContent (1.20.0): es el unico que da un permiso
    // de lectura **persistente**, y sin el una transferencia larga no se
    // podria continuar despues de que Android mate el proceso.
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        val peerId = attachTarget
        attachTarget = null
        if (uri != null && peerId != null) {
            run {
                val info = Attachments.inspect(context, uri)
                // Regla unica: toda imagen se recomprime antes de salir, venga
                // del selector que venga. No es por tamaño sino por metadatos:
                // el EXIF de una foto lleva GPS y modelo de movil, y "elegi el
                // fichero en vez de la galeria" no puede ser la puerta por la
                // que eso se escape. Ver Fotos.procesarParaEnvio.
                if (Multimedia.esImagen(info.name) || info.size < 0) {
                    val picked = Attachments.read(context, uri)
                    if (Multimedia.esImagen(picked.name)) {
                        // Una foto espera su pie en el chat (1.12.1); lo demas sale tal cual.
                        // Un GIF animado sale animado y limpio (O99), no en JPEG.
                        chatFotoPendiente = peerId to listOf(Fotos.procesarEspecial(picked.content, delTeclado = false) ?: Fotos.procesarParaEnvio(picked.content))
                    } else {
                        engine.sendAttachment(peerId, picked.name, picked.content)
                    }
                } else {
                    // Todo lo demas va en flujo. Desde la 1.20.0 no hay tope
                    // de tamaño: el limite lo pone el protocolo y lo comprueba
                    // el motor. Lo que si se comprueba aqui es que el permiso
                    // sobre el documento sea persistente — sin eso, una
                    // transferencia de horas no sobrevive a un reinicio.
                    Attachments.retenerPermiso(context, uri)
                    if (info.size > Attachments.UMBRAL_AVISO) {
                        archivoGrande = ArchivoGrandePendiente(peerId, uri, info.name, info.size)
                    } else {
                        engine.sendAttachmentStream(peerId, info.name, info.size, uri.toString())
                    }
                }
            }
        }
    }

    // O103 (15-11): hasta 10 fotos de una vez, como en las apps grandes. Se
    // leen y recomprimen fuera del hilo de la interfaz (10 fotos de 12 Mpx son
    // segundos), y la que no se pueda procesar se salta y se dice.
    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(FOTOS_MAX_A_LA_VEZ),
    ) { uris: List<Uri> ->
        val peerId = attachTarget
        attachTarget = null
        if (uris.isNotEmpty() && peerId != null) {
            scope.launch {
                val fotos = withContext(Dispatchers.IO) {
                    uris.mapNotNull { uri ->
                        runCatching {
                            val picked = Attachments.read(context, uri)
                            // Un GIF animado sale animado y limpio (O99), no en JPEG.
                            Fotos.procesarEspecial(picked.content, delTeclado = false) ?: Fotos.procesarParaEnvio(picked.content)
                        }.onFailure { Log.w("PrivChatUi", "Foto de la galería descartada", it) }.getOrNull()
                    }
                }
                if (fotos.size < uris.size) snackbarHostState.showSnackbar(res.getString(R.string.photo_process_failed))
                if (fotos.isNotEmpty()) chatFotoPendiente = peerId to fotos
            }
        }
    }

    // Foto para un canal: mismo camino de seguridad (recomprimir, EXIF
    // fuera) mas el acotado al bucket; el pie se pide en el dialogo.
    val canalFotoTargetEstado = remember { mutableStateOf<String?>(null) }
    var canalFotoTarget by canalFotoTargetEstado
    val canalFotoPendienteEstado = remember { mutableStateOf<ByteArray?>(null) }
    var canalFotoPendiente by canalFotoPendienteEstado
    val canalFotoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        val canalId = canalFotoTarget
        canalFotoTarget = null
        if (uri != null && canalId != null) {
            scope.launch {
                val listo = withContext(Dispatchers.IO) {
                    runCatching {
                        val picked = Attachments.read(context, uri)
                        Fotos.acotarABytes(
                            Fotos.procesarParaEnvio(picked.content).content,
                            es.secureaudit.p2pmsg.protocol.Canal.MAX_MEDIA_BYTES,
                        )
                    }.getOrNull()
                }
                if (listo != null) {
                    canalFotoPendiente = listo
                } else {
                    snackbarHostState.showSnackbar(res.getString(R.string.photo_process_failed))
                }
            }
        }
    }

    // Foto de perfil, de grupo y de canal (1.13.0, docs/diseno-foto-perfil.md):
    // mismo camino de seguridad (recomprimir, EXIF fuera) y luego el recorte
    // cuadrado de 256 px. El destino dice de quien es la foto.
    val miFotoEstado = remember { mutableStateOf(engine.miFoto()) }
    var miFoto by miFotoEstado
    // 2.15 (§7): mi nombre visible, como la foto.
    val miNombreEstado = remember { mutableStateOf(engine.miNombre()) }
    var miNombre by miNombreEstado
    val perfilSoloVerificadosEstado = remember { mutableStateOf(engine.perfilSoloVerificados()) }
    var perfilSoloVerificados by perfilSoloVerificadosEstado
    // Historias (2.9.0): el visor (indice del autor), el de las mias, el clip
    // recien grabado a la espera del dialogo de publicar, la audiencia y los
    // tres ajustes. Todo local.
    val viendoHistoriasEstado = remember { mutableStateOf<Int?>(null) }
    var viendoHistorias by viendoHistoriasEstado
    val viendoMisHistoriasEstado = remember { mutableStateOf<Int?>(null) }
    var viendoMisHistorias by viendoMisHistoriasEstado
    val historiaGrabadaEstado = remember { mutableStateOf<ByteArray?>(null) }
    var historiaGrabada by historiaGrabadaEstado
    val audienciaHistoriasEstado = remember { mutableStateOf(false) }
    var audienciaHistorias by audienciaHistoriasEstado
    val reelsSoloVerificadosEstado = remember { mutableStateOf(engine.reelsSoloVerificados()) }
    var reelsSoloVerificados by reelsSoloVerificadosEstado
    val reelsSoloWifiEstado = remember { mutableStateOf(engine.reelsSoloWifi()) }
    var reelsSoloWifi by reelsSoloWifiEstado
    val reelsFilaEstado = remember { mutableStateOf(engine.reelsFilaVisible()) }
    var reelsFila by reelsFilaEstado
    val fotoPerfilDestinoEstado = remember { mutableStateOf<Screen.CapturaFoto?>(null) }
    var fotoPerfilDestino by fotoPerfilDestinoEstado
    fun aplicarFotoPerfil(destino: Screen.CapturaFoto, foto: ByteArray?) {
        when (destino.proposito) {
            "perfil" -> { engine.ponerMiFoto(foto); miFoto = engine.miFoto() }
            "grupo" -> engine.setGroupFoto(destino.peerId, foto)
            "canal" -> services.canales.setFotoCanal(destino.peerId, foto)
        }
    }
    val fotoPerfilPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        val destino = fotoPerfilDestino
        fotoPerfilDestino = null
        if (uri != null && destino != null) {
            scope.launch {
                val listo = withContext(Dispatchers.IO) {
                    runCatching {
                        Fotos.procesarParaEnvio(Attachments.read(context, uri).content).content
                    }.getOrNull()
                }
                if (listo == null) {
                    snackbarHostState.showSnackbar(res.getString(R.string.photo_process_failed))
                } else {
                    // Al encuadre a mano; de ahi sale la foto de 256 px.
                    screen = Screen.RecorteFoto(destino, listo)
                }
            }
        }
    }
    val elegirFotoDeGaleria: (Screen.CapturaFoto) -> Unit = { destino ->
        fotoPerfilDestino = destino
        fotoPerfilPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    // Descifra un adjunto para las vistas en linea (miniatura, visor, nota de
    // voz). A diferencia de openAttachment, este camino no escribe nada en
    // claro: los bytes van del fichero cifrado a la memoria de la pantalla.
    val cargarAdjunto: suspend (String) -> ByteArray? = { id ->
        withContext(Dispatchers.IO) { runCatching { engine.readAttachment(id) }.getOrNull() }
    }

    fun openAttachment(attachment: AttachmentUi) {
        scope.launch {
            // En flujo (1.18.0): la copia de la cache se escribe trozo a trozo.
            val error = withContext(Dispatchers.IO) {
                runCatching { Attachments.open(context, attachment.name) { engine.copiarAdjuntoA(attachment.id, it) } }
            }.exceptionOrNull()
            if (error != null) {
                Log.w("PrivChatUi", "No se pudo abrir el adjunto", error)
                snackbarHostState.showSnackbar(res.getString(R.string.attachment_no_app))
            }
        }
    }

    // Guardar un adjunto FUERA de PrivChat: escribe una copia sin cifrar donde
    // el usuario elija con el selector del sistema (sin permisos de
    // almacenamiento). Es una salida deliberada, con su advertencia — a partir
    // de ahí ese fichero ya no lo protege la app.
    val guardarAvisoEstado = remember { mutableStateOf<AttachmentUi?>(null) }
    var guardarAviso by guardarAvisoEstado
    val guardarPendienteEstado = remember { mutableStateOf<AttachmentUi?>(null) }
    var guardarPendiente by guardarPendienteEstado
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*"),
    ) { uri: Uri? ->
        val adjunto = guardarPendiente
        guardarPendiente = null
        if (uri != null && adjunto != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { engine.copiarAdjuntoA(adjunto.id, it) }
                            ?: error("sin flujo de salida")
                    }.isSuccess
                }
                snackbarHostState.showSnackbar(
                    res.getString(if (ok) R.string.save_done else R.string.save_failed),
                )
            }
        }
    }

    val c = ReadyCtx(
        services = services,
        scope = scope,
        copia = copia,
        serviceRunning = serviceRunning,
        serviceWanted = serviceWanted,
        onSetServiceWanted = onSetServiceWanted,
        screenSecurity = screenSecurity,
        onSetScreenSecurity = onSetScreenSecurity,
        tema = tema,
        onSetTema = onSetTema,
        appLock = appLock,
        onSetAppLock = onSetAppLock,
        appLockDelay = appLockDelay,
        onSetAppLockDelay = onSetAppLockDelay,
        wipeOnFailed = wipeOnFailed,
        onSetWipeOnFailed = onSetWipeOnFailed,
        notifSender = notifSender,
        onSetNotifSender = onSetNotifSender,
        notifText = notifText,
        sonidoDentro = sonidoDentro,
        onSetNotifText = onSetNotifText,
        onSetSonidoDentro = onSetSonidoDentro,
        onShare = onShare,
        onRate = onRate,
        coverTraffic = coverTraffic,
        onSetCoverTraffic = onSetCoverTraffic,
        onFactoryReset = onFactoryReset,
        onImportarMudanza = onImportarMudanza,
        context = context,
        res = res,
        engine = engine,
        state = state,
        accionesPanico = accionesPanico,
        notasUi = notasUi,
        canalesState = canalesState,
        pestanasState = pestanasState,
        estadoChatsState = estadoChatsState,
        dummyTraffic = dummyTraffic,
        torStatus = torStatus,
        torAlcanzable = torAlcanzable,
        snackbarHostState = snackbarHostState,
        mudanza = mudanza,
        puentes = puentes,
        pinEnabled = pinEnabled,
        panicPinEnabled = panicPinEnabled,
        enPersona = enPersona,
        estadoCerca = estadoCerca,
        controlEnPersona = controlEnPersona,
        controlMiBuzon = controlMiBuzon,
        controlMalla = controlMalla,
        controlMallaPropia = controlMallaPropia,
        controlPaquete = controlPaquete,
        filePicker = filePicker,
        galleryPicker = galleryPicker,
        canalFotoPicker = canalFotoPicker,
        saveLauncher = saveLauncher,
        elegirFotoDeGaleria = elegirFotoDeGaleria,
        cargarAdjunto = cargarAdjunto,
        screen = screenEstado,
        mostrandoPresentacion = mostrandoPresentacionEstado,
        canalEscaneado = canalEscaneadoEstado,
        verificacion = verificacionEstado,
        invitacionEscaneada = invitacionEscaneadaEstado,
        quitandoPin = quitandoPinEstado,
        errorQuitarPin = errorQuitarPinEstado,
        comprobandoPin = comprobandoPinEstado,
        attachTarget = attachTargetEstado,
        settingPin = settingPinEstado,
        settingPanicPin = settingPanicPinEstado,
        panicPinError = panicPinErrorEstado,
        settingPanicPinBusy = settingPanicPinBusyEstado,
        accionConPin = accionConPinEstado,
        mensajeConPin = mensajeConPinEstado,
        errorConPin = errorConPinEstado,
        comprobandoConPin = comprobandoConPinEstado,
        ofreciendoPin = ofreciendoPinEstado,
        chatFotoPendiente = chatFotoPendienteEstado,
        archivoGrande = archivoGrandeEstado,
        canalFotoTarget = canalFotoTargetEstado,
        canalFotoPendiente = canalFotoPendienteEstado,
        miFoto = miFotoEstado,
        miNombre = miNombreEstado,
        perfilSoloVerificados = perfilSoloVerificadosEstado,
        viendoHistorias = viendoHistoriasEstado,
        viendoMisHistorias = viendoMisHistoriasEstado,
        historiaGrabada = historiaGrabadaEstado,
        audienciaHistorias = audienciaHistoriasEstado,
        reelsSoloVerificados = reelsSoloVerificadosEstado,
        reelsSoloWifi = reelsSoloWifiEstado,
        reelsFila = reelsFilaEstado,
        guardarAviso = guardarAvisoEstado,
        guardarPendiente = guardarPendienteEstado,
        run = ::run,
        copy = ::copy,
        pedirPin = ::pedirPin,
        aplicarFotoPerfil = ::aplicarFotoPerfil,
        openAttachment = ::openAttachment,
    )
    ReadyDialogos(c)

    if (mostrandoPresentacion) {
        es.secureaudit.privchat.ui.PresentacionScreen(
            onCerrar = { noVolver ->
                Preferences.setPresentacionVista(context, noVolver)
                mostrandoPresentacion = false
            },
        )
    } else when (val current = screen) {
        is Screen.Contacts -> ReadyContactos(c)

        is Screen.Donate -> DonateScreen(
            onCopy = ::copy,
            onBack = { screen = Screen.Ajustes },
        )

        // Fuera de aqui (ReadyApp roza el tamaño máximo de un método): ver PantallaInvitaciones.
        is Screen.Invitations -> PantallaInvitaciones(services, state.invitations, ::run, ::copy, current) {
            screen = if (current.desdeLista) Screen.Contacts else Screen.Identity
        }

        is Screen.ScanQr -> ScanQrScreen(
            onScanned = { invitation ->
                // El mismo escaner sirve para contactos y canales: se enruta
                // por la magia del codigo. Un canal abre el dialogo de unirse
                // con su aviso; un contacto, el de siempre con el nombre.
                if (es.secureaudit.p2pmsg.protocol.Canal.pareceInvitacion(invitation)) {
                    canalEscaneado = es.secureaudit.p2pmsg.protocol.Canal.asPastableText(invitation)
                } else {
                    // Normalizado a base64: lo escaneado son bytes crudos, y
                    // enseñarlos tal cual en un campo de texto se ve como
                    // basura y no se puede reenviar por otro canal.
                    invitacionEscaneada = Invitation.asPastableText(invitation)
                }
                screen = Screen.Contacts
            },
            onCancel = { screen = Screen.Contacts },
        )

        is Screen.Identity -> ReadyIdentidad(c)
        is Screen.Ajustes -> ReadyAjustes(c)

        is Screen.Verify -> ReadyVerificar(c, current)

        is Screen.ScanVerification -> ScanQrScreen(
            onScanned = { codigo ->
                // No se usa `run`: aqui hace falta el resultado, no solo
                // lanzar el trabajo. La comparacion toca la base cifrada, asi
                // que va en IO igualmente.
                val objetivo = current.peerId
                scope.launch {
                    val resultado = withContext(Dispatchers.IO) {
                        runCatching { engine.verifyWithScannedCode(objetivo, codigo) }
                    }
                    verificacion = resultado.getOrElse {
                        ChatEngine.VerificationResult.CodigoInvalido(it.message ?: it.toString())
                    }
                }
                screen = Screen.Verify(objetivo)
            },
            onCancel = { screen = Screen.Verify(current.peerId) },
            title = stringResource(R.string.verify_scan_title),
            hint = stringResource(R.string.verify_scan_hint),
        )

        is Screen.Chat -> ReadyChat(c, current)

        is Screen.GrupoChat -> ReadyGrupoChat(c, current)

        is Screen.CanalChat -> ReadyCanalChat(c, current)

        is Screen.CapturaFoto -> CapturaFotoScreen(
            onFoto = { bytes, rotacion ->
                screen = destinoTrasCaptura(current)
                run {
                    // La recompresion quita el EXIF que CameraX mete en el
                    // JPEG en memoria y aplica la rotacion pendiente.
                    val foto = Fotos.procesarParaEnvio(bytes, rotacion)
                    if (current.proposito == "chat") {
                        chatFotoPendiente = current.peerId to listOf(foto)
                    } else {
                        screen = Screen.RecorteFoto(current, foto.content)
                    }
                }
            },
            onCancel = { screen = destinoTrasCaptura(current) },
        )

        is Screen.RecorteFoto -> RecorteFotoScreen(
            jpeg = current.jpeg,
            onUsar = { bytes ->
                screen = destinoTrasCaptura(current.destino)
                run { aplicarFotoPerfil(current.destino, bytes) }
            },
            onCancel = { screen = destinoTrasCaptura(current.destino) },
        )

        // El PDF viaja como cualquier archivo: de una vez si es pequeño y en
        // flujo si no (OrigenesEscaner). La pantalla lo llama fuera del hilo
        // principal y se queda abierta con su aviso si no sale.
        is Screen.Escaner -> EscanerScreen(
            enviar = { nombre, doc ->
                es.secureaudit.p2pmsg.escaner.OrigenesEscaner.enviar(engine, current.peerId, nombre, doc)
            },
            enviarEnFondo = { nombre, preparar, cerrar ->
                EnviosProvisionales.enviarPdf(engine, current.peerId, nombre, preparar, cerrar, ::run)
            },
            onSalir = { screen = Screen.Chat(current.peerId) },
        )

        is Screen.GrabarVideo -> GrabarVideoScreen(
            frontalInicial = current.frontal,
            onVideo = { bytes ->
                screen = Screen.Chat(current.peerId)
                // Sin recompresion: el clip lo codifico esta app en memoria y
                // no lleva metadatos de ubicacion (nadie se los puso). El
                // limite de tamaño ya lo aplico la propia grabadora.
                EnviosProvisionales.enviarAdjunto(engine, current.peerId, Videos.nombre(), bytes, lanzar = ::run)
            },
            onCancel = { screen = Screen.Chat(current.peerId) },
        )

        // Historias (2.9.0): la misma grabadora con los limites de un clip
        // (15 s, 480 kbit/s, un fragmento); el clip espera al dialogo de
        // publicar, que dice el coste antes.
        is Screen.GrabarHistoria -> GrabarVideoScreen(
            frontalInicial = true,
            limiteMs = Reels.DURACION_MS,
            limiteBytes = Reels.LIMITE_BYTES,
            bitrate = Reels.BITRATE_VIDEO,
            titulo = R.string.historias_grabar_titulo,
            pista = R.string.historias_grabar_pista,
            textoParar = R.string.historias_parar,
            onVideo = { bytes ->
                historiaGrabada = bytes
                screen = Screen.Contacts
            },
            onCancel = { screen = Screen.Contacts },
        )

        is Screen.MisHistorias -> MisHistoriasScreen(
            clips = es.secureaudit.privchat.ui.HistoriasProvisionales.conLasMias(state.misHistorias),
            cargar = cargarAdjunto,
            onPublicar = { screen = Screen.GrabarHistoria },
            onVer = { viendoMisHistorias = it },
            onQuitar = { run { engine.quitarReel(it.id) } },
            // «Guardar fuera» es el gesto explicito de sacar algo de la app,
            // con su aviso de que sale en claro; el clip es del propio usuario.
            onGuardarFuera = { clip ->
                guardarAviso = AttachmentUi(id = clip.id, name = "historia-${clip.indice + 1}.mp4", sizeBytes = 0L)
            },
            onBack = { screen = Screen.Identity },
        )
    }
}

/**
 * Lo que comparten [ReadyApp] y sus piezas (lote 4 bis, 2.24.0): ART no compila
 * un método de más de 10 000 unidades de código, y ReadyApp pasaba de 15 000,
 * así que corría interpretado en cada recomposición. El estado sigue viviendo
 * en ReadyApp (mismos `remember`, misma vida); aquí solo viajan las referencias.
 */
private class ReadyCtx(
    val services: PrivChatServices,
    val scope: CoroutineScope,
    val copia: es.secureaudit.privchat.ui.AccionesCopia,
    val serviceRunning: Boolean,
    val serviceWanted: Boolean,
    val onSetServiceWanted: (Boolean) -> Unit,
    val screenSecurity: Boolean,
    val onSetScreenSecurity: (Boolean) -> Unit,
    val tema: String,
    val onSetTema: (String) -> Unit,
    val appLock: Boolean,
    val onSetAppLock: (Boolean) -> Unit,
    val appLockDelay: Int,
    val onSetAppLockDelay: (Int) -> Unit,
    val wipeOnFailed: Boolean,
    val onSetWipeOnFailed: (Boolean) -> Unit,
    val notifSender: Boolean,
    val onSetNotifSender: (Boolean) -> Unit,
    val notifText: Boolean,
    val sonidoDentro: Boolean,
    val onSetNotifText: (Boolean) -> Unit,
    val onSetSonidoDentro: (Boolean) -> Unit,
    val onShare: () -> Unit,
    val onRate: () -> Unit,
    val coverTraffic: Boolean,
    val onSetCoverTraffic: (Boolean) -> Unit,
    val onFactoryReset: () -> Unit,
    val onImportarMudanza: (Uri, String, String, (String?) -> Unit) -> Unit,
    val context: android.content.Context,
    /** Para leer recursos: de LocalResources, que sí invalida al cambiar la configuración. */
    val res: android.content.res.Resources,
    val engine: ChatEngine,
    val state: es.secureaudit.privchat.chat.ChatState,
    val accionesPanico: es.secureaudit.privchat.ui.AccionesPanico,
    val notasUi: es.secureaudit.privchat.chat.ContactUi?,
    val canalesState: es.secureaudit.privchat.chat.CanalesState,
    val pestanasState: es.secureaudit.privchat.chat.PestanasState,
    val estadoChatsState: Map<String, es.secureaudit.p2pmsg.storage.SecureStorage.EstadoChat>,
    val dummyTraffic: es.secureaudit.privchat.chat.DummyTrafficStats,
    val torStatus: TorStatus,
    val torAlcanzable: Boolean,
    val snackbarHostState: androidx.compose.material3.SnackbarHostState,
    val mudanza: es.secureaudit.privchat.ui.ControlMudanza,
    val puentes: es.secureaudit.privchat.ui.EstadoPuentes,
    val pinEnabled: Boolean,
    val panicPinEnabled: Boolean,
    val enPersona: es.secureaudit.privchat.cerca.EnPersona,
    val estadoCerca: es.secureaudit.p2pmsg.transport.TransporteCerca.Estado,
    val controlEnPersona: es.secureaudit.privchat.ui.ControlEnPersona,
    val controlMiBuzon: es.secureaudit.privchat.ui.ControlMiBuzon,
    val controlMalla: es.secureaudit.privchat.ui.ControlMalla,
    val controlMallaPropia: es.secureaudit.privchat.ui.ControlMallaPropia,
    val controlPaquete: es.secureaudit.privchat.ui.ControlPaquete,
    val filePicker: androidx.activity.compose.ManagedActivityResultLauncher<Array<String>, Uri?>,
    val galleryPicker: androidx.activity.compose.ManagedActivityResultLauncher<PickVisualMediaRequest, List<Uri>>,
    val canalFotoPicker: androidx.activity.compose.ManagedActivityResultLauncher<PickVisualMediaRequest, Uri?>,
    val saveLauncher: androidx.activity.compose.ManagedActivityResultLauncher<String, Uri?>,
    val elegirFotoDeGaleria: (Screen.CapturaFoto) -> Unit,
    val cargarAdjunto: suspend (String) -> ByteArray?,
    val screen: androidx.compose.runtime.MutableState<Screen>,
    val mostrandoPresentacion: androidx.compose.runtime.MutableState<Boolean>,
    val canalEscaneado: androidx.compose.runtime.MutableState<String?>,
    val verificacion: androidx.compose.runtime.MutableState<ChatEngine.VerificationResult?>,
    val invitacionEscaneada: androidx.compose.runtime.MutableState<String?>,
    val quitandoPin: androidx.compose.runtime.MutableState<Boolean>,
    val errorQuitarPin: androidx.compose.runtime.MutableState<String?>,
    val comprobandoPin: androidx.compose.runtime.MutableState<Boolean>,
    val attachTarget: androidx.compose.runtime.MutableState<String?>,
    val settingPin: androidx.compose.runtime.MutableState<Boolean>,
    val settingPanicPin: androidx.compose.runtime.MutableState<Boolean>,
    val panicPinError: androidx.compose.runtime.MutableState<String?>,
    val settingPanicPinBusy: androidx.compose.runtime.MutableState<Boolean>,
    val accionConPin: androidx.compose.runtime.MutableState<(() -> Unit)?>,
    val mensajeConPin: androidx.compose.runtime.MutableState<String>,
    val errorConPin: androidx.compose.runtime.MutableState<String?>,
    val comprobandoConPin: androidx.compose.runtime.MutableState<Boolean>,
    val ofreciendoPin: androidx.compose.runtime.MutableState<Boolean>,
    val chatFotoPendiente: androidx.compose.runtime.MutableState<Pair<String, List<Attachments.Picked>>?>,
    val archivoGrande: androidx.compose.runtime.MutableState<ArchivoGrandePendiente?>,
    val canalFotoTarget: androidx.compose.runtime.MutableState<String?>,
    val canalFotoPendiente: androidx.compose.runtime.MutableState<ByteArray?>,
    val miFoto: androidx.compose.runtime.MutableState<ByteArray?>,
    val miNombre: androidx.compose.runtime.MutableState<String?>,
    val perfilSoloVerificados: androidx.compose.runtime.MutableState<Boolean>,
    val viendoHistorias: androidx.compose.runtime.MutableState<Int?>,
    val viendoMisHistorias: androidx.compose.runtime.MutableState<Int?>,
    val historiaGrabada: androidx.compose.runtime.MutableState<ByteArray?>,
    val audienciaHistorias: androidx.compose.runtime.MutableState<Boolean>,
    val reelsSoloVerificados: androidx.compose.runtime.MutableState<Boolean>,
    val reelsSoloWifi: androidx.compose.runtime.MutableState<Boolean>,
    val reelsFila: androidx.compose.runtime.MutableState<Boolean>,
    val guardarAviso: androidx.compose.runtime.MutableState<AttachmentUi?>,
    val guardarPendiente: androidx.compose.runtime.MutableState<AttachmentUi?>,
    val run: (() -> Unit, () -> Unit) -> Unit,
    val copy: (String, String) -> Unit,
    val pedirPin: (String, () -> Unit) -> Unit,
    val aplicarFotoPerfil: (Screen.CapturaFoto, ByteArray?) -> Unit,
    val openAttachment: (AttachmentUi) -> Unit,
)

/** Los diálogos y el «atrás» de [ReadyApp], fuera de él por tamaño (lote 4 bis). */
@Composable
private fun ReadyDialogos(c: ReadyCtx) {
    val services = c.services
    val scope = c.scope
    val context = c.context
    val res = c.res
    val engine = c.engine
    val state = c.state
    val snackbarHostState = c.snackbarHostState
    val saveLauncher = c.saveLauncher
    val cargarAdjunto = c.cargarAdjunto
    var screen by c.screen
    // El chat que pide el botón «Chat» de una llamada de grupo (ui/SalaScreen.kt): el del grupo, o el 1:1 con quien
    // emite un directo. Aquí y no en ReadyApp, por tamaño.
    val chatPedido = es.secureaudit.privchat.ui.VistaSala.chatPedido
    LaunchedEffect(chatPedido) {
        val id = chatPedido ?: return@LaunchedEffect
        es.secureaudit.privchat.ui.VistaSala.chatPedido = null
        if (state.grupos.any { it.groupId == id }) {
            screen = Screen.GrupoChat(id)
        } else if (state.contacts.any { it.peerId == id }) {
            // «Ver perfil» en un participante de la sala lo pide con su perfil abierto.
            screen = Screen.Chat(id, abrirPerfil = es.secureaudit.privchat.ui.VistaSala.perfilPedido)
        }
        es.secureaudit.privchat.ui.VistaSala.perfilPedido = false
    }
    var mostrandoPresentacion by c.mostrandoPresentacion
    var quitandoPin by c.quitandoPin
    var errorQuitarPin by c.errorQuitarPin
    var comprobandoPin by c.comprobandoPin
    var settingPin by c.settingPin
    var settingPanicPin by c.settingPanicPin
    var panicPinError by c.panicPinError
    var settingPanicPinBusy by c.settingPanicPinBusy
    var accionConPin by c.accionConPin
    var mensajeConPin by c.mensajeConPin
    var errorConPin by c.errorConPin
    var comprobandoConPin by c.comprobandoConPin
    var ofreciendoPin by c.ofreciendoPin
    var archivoGrande by c.archivoGrande
    var miFoto by c.miFoto
    var viendoHistorias by c.viendoHistorias
    var viendoMisHistorias by c.viendoMisHistorias
    var historiaGrabada by c.historiaGrabada
    var audienciaHistorias by c.audienciaHistorias
    var reelsFila by c.reelsFila
    var guardarAviso by c.guardarAviso
    var guardarPendiente by c.guardarPendiente
    fun run(alFallar: () -> Unit = {}, block: () -> Unit) = c.run(alFallar, block)
    // El boton atras del sistema navega dentro de la app; solo sale cuando ya
    // se esta en la lista de contactos.
    BackHandler(enabled = screen != Screen.Contacts) {
        // Desde la verificacion se vuelve al chat, no a la lista: quien esta
        // verificando esta en medio de una conversacion, no navegando.
        screen = when (val actual = screen) {
            is Screen.Donate -> Screen.Ajustes
            is Screen.Verify -> Screen.Chat(actual.peerId)
            is Screen.ScanVerification -> Screen.Verify(actual.peerId)
            is Screen.CapturaFoto -> destinoTrasCaptura(actual)
            is Screen.RecorteFoto -> destinoTrasCaptura(actual.destino)
            is Screen.GrabarVideo -> Screen.Chat(actual.peerId)
            is Screen.Escaner -> Screen.Chat(actual.peerId)
            is Screen.MisHistorias -> Screen.Identity
            is Screen.Identity -> volverDeMiPerfil(engine.peerId)
            else -> Screen.Contacts
        }
    }

    if (ofreciendoPin && !mostrandoPresentacion) {
        es.secureaudit.privchat.ui.PinOfferDialog(
            onSetPin = {
                Preferences.setPinOffered(context)
                ofreciendoPin = false
                settingPin = true
            },
            onLater = {
                Preferences.setPinOffered(context)
                ofreciendoPin = false
            },
        )
    }

    if (settingPin) {
        // El dialogo se queda abierto mientras se pone el PIN («Poniendo el
        // PIN…», boton bloqueado) y se cierra solo al terminar (fallo 124).
        es.secureaudit.privchat.ui.SetPinDialog(
            onDismiss = { settingPin = false },
            onConfirm = { entered -> run { services.enablePin(entered) } },
        )
    }

    guardarAviso?.let { adjunto ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { guardarAviso = null },
            containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainer,
            title = { androidx.compose.material3.Text(res.getString(R.string.save_warning_title)) },
            text = { androidx.compose.material3.Text(res.getString(R.string.save_warning_body)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    guardarAviso = null
                    guardarPendiente = adjunto
                    saveLauncher.launch(adjunto.name)
                }) { androidx.compose.material3.Text(res.getString(R.string.save_continue)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { guardarAviso = null }) {
                    androidx.compose.material3.Text(res.getString(R.string.cancel))
                }
            },
        )
    }

    // Historias (2.9.0): el visor de las de los contactos, el de las mias,
    // el dialogo de publicar con el coste delante, y la audiencia.
    viendoHistorias?.let { inicial ->
        VisorHistorias(
            traduccion = services.traduccion,
            historias = state.historias,
            inicial = inicial,
            cargar = cargarAdjunto,
            onVisto = { id -> run { engine.marcarReelVisto(id) } },
            onResponder = { autor, clip ->
                viendoHistorias = null
                screen = Screen.Chat(autor.peerId, responderAHistoria = clip.id)
            },
            onReaccionar = { autor, clip, emoji -> run { engine.reaccionar(autor.peerId, clip.id, emoji) } },
            onOcultar = { autor ->
                viendoHistorias = null
                run { engine.setReelsOcultos(autor.peerId, true) }
            },
            onCerrar = { viendoHistorias = null },
        )
    }
    viendoMisHistorias?.let { inicial ->
        val mias = es.secureaudit.privchat.ui.HistoriasProvisionales.conLasMias(state.misHistorias)
        VisorHistorias(
            traduccion = services.traduccion,
            historias = if (mias.isEmpty()) {
                emptyList()
            } else {
                listOf(HistoriasAutorUi(engine.peerId, res.getString(R.string.identity_me), miFoto, mias, sinVer = false))
            },
            inicial = inicial.coerceAtMost(0),
            cargar = cargarAdjunto,
            onVisto = {},
            onResponder = { _, _ -> },
            onReaccionar = { _, _, _ -> },
            onOcultar = {},
            onCerrar = { viendoMisHistorias = null },
        )
    }
    historiaGrabada?.let { bytes ->
        DialogoPublicarHistoria(
            bytes = bytes,
            coste = remember(bytes) { engine.costeReel() },
            hayCadena = es.secureaudit.privchat.ui.HistoriasProvisionales.conLasMias(state.misHistorias).isNotEmpty(),
            onPublicar = { pie ->
                historiaGrabada = null
                // 2.24.1: el clip sale en el acto, con el id que tendrá su fila.
                val clipId = es.secureaudit.privchat.chat.nuevoIdDeMensaje()
                es.secureaudit.privchat.ui.HistoriasProvisionales.clips.add(
                    es.secureaudit.privchat.chat.clipProvisional(clipId, engine.peerId, pie, System.currentTimeMillis()),
                )
                scope.launch {
                    val error = withContext(Dispatchers.IO) {
                        runCatching { engine.publicarReel(Videos.nombreReel(), bytes, pie, clipId = clipId) }.exceptionOrNull()
                    }
                    // Publicado (su fila ya está en el estado) o rechazado: la provisional sobra.
                    es.secureaudit.privchat.ui.HistoriasProvisionales.quitar(clipId)
                    reelsFila = engine.reelsFilaVisible()
                    snackbarHostState.showSnackbar(
                        when (error) {
                            null -> res.getString(R.string.historias_publicada)
                            is ChatEngine.DemasiadosClips -> res.getString(R.string.historias_demasiados, error.maximo)
                            else -> es.secureaudit.privchat.ui.textoDeErrorOGenerico(res, error)
                        },
                    )
                }
            },
            onCancelar = { historiaGrabada = null },
        )
    }
    if (audienciaHistorias) {
        DialogoAudienciaHistorias(
            contactos = state.contacts,
            onExcluir = { id, excluido -> run { engine.setReelsExcluido(id, excluido) } },
            onCerrar = { audienciaHistorias = false },
        )
    }

    accionConPin?.let { accion ->
        es.secureaudit.privchat.ui.ConfirmarConPinDialog(
            mensaje = mensajeConPin,
            error = errorConPin,
            comprobando = comprobandoConPin,
            onDismiss = {
                accionConPin = null
                errorConPin = null
            },
            onConfirm = { tecleado ->
                comprobandoConPin = true
                errorConPin = null
                scope.launch {
                    val correcto = withContext(Dispatchers.IO) { services.checkPin(tecleado) }
                    comprobandoConPin = false
                    if (correcto) {
                        accionConPin = null
                        accion()
                    } else {
                        errorConPin = res.getString(R.string.pin_wrong)
                    }
                }
            },
        )
    }

    if (settingPanicPin) {
        es.secureaudit.privchat.ui.SetPanicPinDialog(
            error = panicPinError,
            busy = settingPanicPinBusy,
            onDismiss = {
                settingPanicPin = false
                panicPinError = null
            },
            onConfirm = { entered ->
                settingPanicPinBusy = true
                panicPinError = null
                scope.launch {
                    // El PIN de pánico NO puede ser el PIN normal: si lo fuera,
                    // teclearlo abriría la app en vez de borrarla. checkPin pasa
                    // por Argon2id, de ahí el estado de ocupado.
                    val esElNormal = withContext(Dispatchers.IO) { services.checkPin(entered) }
                    if (esElNormal) {
                        panicPinError = res.getString(R.string.panic_pin_same_as_normal)
                        settingPanicPinBusy = false
                    } else {
                        val fallo = withContext(Dispatchers.IO) { runCatching { services.setPanicPin(entered) }.exceptionOrNull() }
                        settingPanicPinBusy = false
                        if (fallo != null) {
                            Log.w("PrivChatUi", "Accion fallida", fallo)
                            panicPinError = es.secureaudit.privchat.ui.textoDeErrorOGenerico(res, fallo)
                        } else {
                            settingPanicPin = false
                        }
                    }
                }
            },
        )
    }

    if (quitandoPin) {
        es.secureaudit.privchat.ui.ConfirmRemovePinDialog(
            error = errorQuitarPin,
            comprobando = comprobandoPin,
            onDismiss = {
                quitandoPin = false
                errorQuitarPin = null
            },
            onConfirm = { entered ->
                comprobandoPin = true
                errorQuitarPin = null
                scope.launch {
                    // Argon2id: medio segundo, fuera del hilo principal.
                    val correcto = withContext(Dispatchers.IO) { services.checkPin(entered) }
                    if (correcto) {
                        val fallo = withContext(Dispatchers.IO) { runCatching { services.disablePin() }.exceptionOrNull() }
                        if (fallo != null) {
                            Log.w("PrivChatUi", "Accion fallida", fallo)
                            errorQuitarPin = es.secureaudit.privchat.ui.textoDeErrorOGenerico(res, fallo)
                        } else {
                            quitandoPin = false
                        }
                    } else {
                        errorQuitarPin = res.getString(R.string.pin_wrong)
                    }
                    comprobandoPin = false
                }
            },
        )
    }


    archivoGrande?.let { a ->
        es.secureaudit.privchat.ui.ArchivoGrandeDialog(
            nombre = a.nombre,
            bytes = a.bytes,
            onEnviar = {
                archivoGrande = null
                run { engine.sendAttachmentStream(a.peerId, a.nombre, a.bytes, a.uri.toString()) }
            },
            onCancel = { archivoGrande = null },
        )
    }
}

/** La pantalla `Screen.Contacts` de [ReadyApp], fuera de él por tamaño (lote 4 bis). */
@Composable
private fun ReadyContactos(c: ReadyCtx) {
    val services = c.services
    val scope = c.scope
    val copia = c.copia
    val onImportarMudanza = c.onImportarMudanza
    val context = c.context
    val res = c.res
    val engine = c.engine
    val state = c.state
    val notasUi = c.notasUi
    val canalesState = c.canalesState
    val pestanasState = c.pestanasState
    val estadoChatsState = c.estadoChatsState
    val snackbarHostState = c.snackbarHostState
    val mudanza = c.mudanza
    val enPersona = c.enPersona
    var screen by c.screen
    var canalEscaneado by c.canalEscaneado
    var verificacion by c.verificacion
    var invitacionEscaneada by c.invitacionEscaneada
    var miFoto by c.miFoto
    var miNombre by c.miNombre
    var viendoHistorias by c.viendoHistorias
    var viendoMisHistorias by c.viendoMisHistorias
    var reelsFila by c.reelsFila
    fun run(alFallar: () -> Unit = {}, block: () -> Unit) = c.run(alFallar, block)
    ContactsScreen(
        contacts = state.contacts,
        notas = notasUi,
        historias = state.historias,
        misHistorias = es.secureaudit.privchat.ui.HistoriasProvisionales.conLasMias(state.misHistorias),
        filaHistorias = reelsFila,
        miPeerId = engine.peerId,
        miNombre = stringResource(R.string.identity_me),
        miFoto = miFoto,
        onPublicarHistoria = { screen = Screen.GrabarHistoria },
        onVerMisHistorias = { viendoMisHistorias = 0 },
        onVerHistorias = { viendoHistorias = it },
        hasTestPeer = services.hasTestPeer(),
        onImportarMudanza = mudanza::importar,
        onInvitarConEnlace = { screen = Screen.Invitations(desdeLista = true) },
        restauracion = state.restauracion,
        copia = copia,
        snackbarHostState = snackbarHostState,
        onOpenChat = {
            // Al abrir, la conversación queda leída: apaga su indicador de
            // la lista. Local, no viaja nada al otro extremo.
            run { engine.markRead(it) }
            screen = Screen.Chat(it)
        },
        onAddContact = { invitation, name ->
            invitacionEscaneada = null
            run {
                // 2.23.1 (A): si ya era contacto con la misma identidad, su
                // invitacion nueva rehace la sesion en vez de dar «ya existe».
                when (val r = engine.anadirOReemparejar(invitation, name)) {
                    is ChatEngine.ResultadoAnadir.Nuevo -> {
                        // Si era un QR compacto y el que lo muestra esta a tiro sin
                        // internet, el resto llega por el enlace (§6.4).
                        engine.invitacionPendienteDe(r.peerId)?.let { (id, direccion) -> enPersona.invitacionEscaneada(id, direccion) }
                    }
                    is ChatEngine.ResultadoAnadir.Rehecha, is ChatEngine.ResultadoAnadir.Rehaciendo -> {
                        val texto = avisoReemparejo(res, engine, r)
                        scope.launch { snackbarHostState.showSnackbar(texto) }
                    }
                }
            }
        },
        invitacionEscaneada = invitacionEscaneada,
        onDescartarEscaneo = { invitacionEscaneada = null },
        onScanQr = { screen = Screen.ScanQr },
        onCreateTestPeer = { run { services.createTestPeer() } },
        onOpenIdentity = { screen = Screen.Identity },
        onOpenAjustes = { screen = Screen.Ajustes },
        conversations = state.conversations,
        grupos = state.grupos,
        onOpenGroup = {
            run { engine.markRead(it) }
            screen = Screen.GrupoChat(it)
        },
        // O115 (§19.9): un mensaje encontrado desde la lista abre su chat buscando, en él.
        onAbrirEnMensaje = { hit, consulta ->
            run { engine.markRead(hit.chatId) }
            screen = when (hit.tipo) {
                'g' -> Screen.GrupoChat(hit.chatId, busqueda = consulta to hit.mensajeId)
                'k' -> Screen.CanalChat(hit.chatId, hit.propio, busqueda = consulta to (hit.seq ?: 0))
                else -> Screen.Chat(hit.chatId, busqueda = consulta to hit.mensajeId)
            }
        },
        onCreateGroup = { nombre, miembros ->
            run { engine.createGroup(nombre, miembros) }
        },
        // El menu de la pulsacion larga: las mismas acciones del «Más» de
        // dentro del chat, sin tener que entrar.
        onRenameContact = { id, nombre -> run { engine.renameContact(id, nombre) } },
        onSetContactEphemeral = { id, ttl -> run { engine.setEphemeralTtl(id, ttl) } },
        onVerifyContact = {
            verificacion = null
            screen = Screen.Verify(it)
        },
        onClearChat = { run { engine.clearConversation(it) } },
        onDeleteContact = { run { engine.deleteContact(it); services.estadoChats.olvidar(it) } },
        onRenameGroup = { id, nombre -> run { engine.renameGroupLocal(id, nombre) } },
        onSetGroupEphemeral = { id, ttl -> run { engine.setGroupEphemeralTtl(id, ttl) } },
        onLeaveGroup = { run { engine.leaveGroup(it) } },
        onDeleteGroup = { run { engine.deleteGroupLocal(it); services.estadoChats.olvidar(it) } },
        canalesPropios = canalesState.propios,
        suscripciones = canalesState.suscritos,
        onOpenCanal = { id, propio ->
            // El refresh trae al dia lo que cambia sin tocar la UI (el
            // contador de sondeos crece mientras el servicio atiende).
            run { services.canales.refresh(); services.canales.marcarLeido(id) }
            screen = Screen.CanalChat(id, propio)
        },
        onCrearCanal = { nombre, desc -> run { services.canales.crearCanal(nombre, desc) } },
        onSuscribirse = { texto ->
            run {
                val id = services.canales.suscribirse(texto)
                services.canales.sondear(id)
            }
        },
        onRenameCanal = { id, nombre -> run { services.canales.renombrarLocal(id, nombre) } },
        onSetCanalEphemeral = { id, ttl -> run { services.canales.setEphemeralTtl(id, ttl) } },
        onVaciarCanal = { run { services.canales.vaciarLecturas(it) } },
        onBorrarCanalPropio = { run { services.canales.borrarCanal(it); services.estadoChats.olvidar(it) } },
        onBorrarSuscripcion = { run { services.canales.borrarSuscripcion(it); services.estadoChats.olvidar(it) } },
        canalEscaneado = canalEscaneado,
        onDescartarCanalEscaneado = { canalEscaneado = null },
        pestanas = pestanasState,
        onSeleccionarPestana = { services.pestanas.elegir(it); run { services.pestanas.guardarActiva() } },
        onCrearPestana = { nombre -> run { services.pestanas.crear(nombre) } },
        onRenombrarPestana = { id, nombre -> run { services.pestanas.renombrar(id, nombre) } },
        onBorrarPestana = { run { services.pestanas.borrar(it) } },
        onToggleChatPestana = { pestanaId, chatId, dentro ->
            run { services.pestanas.setChatEnPestana(pestanaId, chatId, dentro) }
        },
        estadoChats = estadoChatsState,
        onSilenciarChat = { id, v -> run { services.estadoChats.silenciar(id, v) } },
        onFijarChat = { id, v -> run { services.estadoChats.fijar(id, v) } },
        onArchivarChat = { id, v -> run { services.estadoChats.archivar(id, v) } },
    )
}

/** La pantalla `Screen.Identity` de [ReadyApp], fuera de él por tamaño (lote 4 bis). */
@Composable
private fun ReadyIdentidad(c: ReadyCtx) {
    val services = c.services
    val copia = c.copia
    val onFactoryReset = c.onFactoryReset
    val engine = c.engine
    val mudanza = c.mudanza
    val pinEnabled = c.pinEnabled
    val elegirFotoDeGaleria = c.elegirFotoDeGaleria
    var screen by c.screen
    var miFoto by c.miFoto
    var miNombre by c.miNombre
    var miEstado by remember { mutableStateOf(engine.miEstado()) }
    var miPortada by remember { mutableStateOf(engine.miPortada()) }
    var settingPin by c.settingPin
    // «Mi QR» (§19.1): la invitación de Mi perfil, enseñada aquí mismo.
    var qrDePerfil by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    fun run(alFallar: () -> Unit = {}, block: () -> Unit) = c.run(alFallar, block)
    fun copy(label: String, value: String) = c.copy(label, value)
    fun aplicarFotoPerfil(destino: Screen.CapturaFoto, foto: ByteArray?) = c.aplicarFotoPerfil(destino, foto)
    IdentityScreen(
        peerId = engine.peerId,
        fingerprint = engine.identity.publicBundle().fingerprint(),
        justCreated = services.identityWasJustCreated,
        // La huella es nueva desde la 2.0 (y se dice 30 dias); y lo que hizo
        // la migracion, mientras haya algo que repartir (fallo 110: una
        // sola lectura por sesion, nunca al redibujar).
        migracion2 = textoMigracion2(services),
        onOpenInvitations = { screen = Screen.Invitations() },
        onCopy = ::copy,
        onFactoryReset = onFactoryReset,
        hayPin = pinEnabled,
        exportadaEn = mudanza.exportadaEnTexto(),
        onExportarMudanza = mudanza::exportar,
        // El diálogo del PIN encima del perfil, no la lista de Ajustes (17-11).
        onPonerPin = { settingPin = true },
        onOlvidarExportacion = mudanza::olvidarExportacion,
        copia = copia,
        miFoto = miFoto,
        onFotoGaleria = { elegirFotoDeGaleria(Screen.CapturaFoto(engine.peerId, "perfil")) },
        onFotoCamara = { screen = Screen.CapturaFoto(engine.peerId, "perfil") },
        onQuitarFoto = { run { aplicarFotoPerfil(Screen.CapturaFoto(engine.peerId, "perfil"), null) } },
        onMisHistorias = { screen = Screen.MisHistorias },
        miNombre = miNombre,
        onPonerNombre = { nombre -> run { engine.ponerMiNombre(nombre); miNombre = engine.miNombre() } },
        // 2.30 (§19.2-19.3): la frase y la portada; el motor las manda a quien las lee.
        miEstado = miEstado,
        onPonerEstado = { frase -> run { engine.ponerMiEstado(frase); miEstado = engine.miEstado() } },
        miPortada = miPortada,
        onPonerPortada = { token -> run { engine.ponerMiPortada(token); miPortada = engine.miPortada() } },
        // Sin preguntar a quién (17-11): el QR sale aquí y el enlace va al
        // selector del sistema; quien la use entra con nombre automático.
        onMiQr = { run { qrDePerfil = engine.invitacionDePerfil(enlace = false) } },
        onCompartirEnlace = {
            c.scope.launch {
                val enlace = withContext(Dispatchers.IO) {
                    runCatching {
                        engine.invitationLink(engine.invitacionDePerfil(enlace = true), es.secureaudit.privchat.ui.idiomaDeLaApp(context))
                    }.getOrNull()
                } ?: return@launch
                es.secureaudit.privchat.ui.compartirEnlace(context, enlace)
            }
        },
        invitacionesSinUsar = c.state.invitations.count { !it.revoked && it.useCount == 0 },
        onBack = { screen = volverDeMiPerfil(engine.peerId) },
    )

    qrDePerfil?.let { id ->
        val invitacion = c.state.invitations.firstOrNull { it.inviteId == id }
        if (invitacion != null) {
            es.secureaudit.privchat.ui.InvitationDetailDialog(
                invitation = invitacion,
                qrText = remember(id) { engine.invitationText(id) },
                qrPayload = remember(id) {
                    // Como en Invitaciones: quien lo escanee a tiro pide el resto por el enlace cercano.
                    runCatching { services.enPersona.mostrandoInvitacion(id) }
                    engine.invitationQrPayload(id)
                },
                onCopy = ::copy,
                onShareLink = { es.secureaudit.privchat.ui.compartirEnlace(context, engine.invitationLink(id, es.secureaudit.privchat.ui.idiomaDeLaApp(context))) },
                caducidadDia = engine.caducidadInvitacion(),
                onRevoke = { qrDePerfil = null; run { engine.revokeInvitation(id) } },
                onDelete = { qrDePerfil = null; run { engine.deleteInvitation(id) } },
                onDismiss = { qrDePerfil = null },
            )
        }
    }

    // Los ajustes, con las mismas piezas que antes colgaban de Mi
    // identidad; solo cambia donde se encuentran (1.12.0).
}

/** La pantalla `Screen.Ajustes` de [ReadyApp], fuera de él por tamaño (lote 4 bis). */
@Composable
private fun ReadyAjustes(c: ReadyCtx) {
    val services = c.services
    val copia = c.copia
    val serviceRunning = c.serviceRunning
    val serviceWanted = c.serviceWanted
    val onSetServiceWanted = c.onSetServiceWanted
    val screenSecurity = c.screenSecurity
    val onSetScreenSecurity = c.onSetScreenSecurity
    val tema = c.tema
    val onSetTema = c.onSetTema
    val appLock = c.appLock
    val onSetAppLock = c.onSetAppLock
    val appLockDelay = c.appLockDelay
    val onSetAppLockDelay = c.onSetAppLockDelay
    val wipeOnFailed = c.wipeOnFailed
    val onSetWipeOnFailed = c.onSetWipeOnFailed
    val notifSender = c.notifSender
    val onSetNotifSender = c.onSetNotifSender
    val notifText = c.notifText
    val sonidoDentro = c.sonidoDentro
    val onSetNotifText = c.onSetNotifText
    val onSetSonidoDentro = c.onSetSonidoDentro
    val onShare = c.onShare
    val onRate = c.onRate
    val coverTraffic = c.coverTraffic
    val onSetCoverTraffic = c.onSetCoverTraffic
    val context = c.context
    val res = c.res
    val engine = c.engine
    val state = c.state
    val accionesPanico = c.accionesPanico
    val dummyTraffic = c.dummyTraffic
    val torStatus = c.torStatus
    val torAlcanzable = c.torAlcanzable
    val puentes = c.puentes
    val pinEnabled = c.pinEnabled
    val panicPinEnabled = c.panicPinEnabled
    val controlMiBuzon = c.controlMiBuzon
    val controlMalla = c.controlMalla
    var screen by c.screen
    var mostrandoPresentacion by c.mostrandoPresentacion
    var quitandoPin by c.quitandoPin
    var settingPin by c.settingPin
    var settingPanicPin by c.settingPanicPin
    var panicPinError by c.panicPinError
    var perfilSoloVerificados by c.perfilSoloVerificados
    var audienciaHistorias by c.audienciaHistorias
    var reelsSoloVerificados by c.reelsSoloVerificados
    var reelsSoloWifi by c.reelsSoloWifi
    var reelsFila by c.reelsFila
    fun run(alFallar: () -> Unit = {}, block: () -> Unit) = c.run(alFallar, block)
    fun pedirPin(mensaje: String, accion: () -> Unit) = c.pedirPin(mensaje, accion)
    AjustesScreen(
        traduccion = services.traduccion,
        serviceRunning = serviceRunning,
        onMiBuzon = controlMiBuzon.abrir,
        onMalla = controlMalla.abrir,
        serviceWanted = serviceWanted,
        onSetServiceWanted = onSetServiceWanted,
        screenSecurity = screenSecurity,
        onSetScreenSecurity = onSetScreenSecurity,
        perfilSoloVerificados = perfilSoloVerificados,
        onSetPerfilSoloVerificados = { solo ->
            run { engine.setPerfilSoloVerificados(solo) }
            perfilSoloVerificados = solo
        },
        reelsSoloVerificados = reelsSoloVerificados,
        onSetReelsSoloVerificados = { solo ->
            run { engine.setReelsSoloVerificados(solo) }
            reelsSoloVerificados = solo
        },
        reelsSoloWifi = reelsSoloWifi,
        onSetReelsSoloWifi = { solo ->
            run { engine.setReelsSoloWifi(solo) }
            reelsSoloWifi = solo
        },
        reelsFila = reelsFila,
        onSetReelsFila = { v ->
            run { engine.setReelsFilaVisible(v) }
            reelsFila = v
        },
        onAudienciaHistorias = { audienciaHistorias = true },
        onMostrarHistorias = { peerId -> run { engine.setReelsOcultos(peerId, false) } },
        tema = tema,
        onSetTema = onSetTema,
        appLock = appLock,
        // Activar una defensa es libre; apagarla exige el PIN. Sin esto,
        // quien tenga el móvil desbloqueado podría desarmar el bloqueo, el
        // borrado por intentos o el PIN de pánico sin conocer el PIN.
        onSetAppLock = { habilitar ->
            if (habilitar || !pinEnabled) {
                onSetAppLock(habilitar)
            } else {
                pedirPin(res.getString(R.string.confirm_disable_app_lock)) { onSetAppLock(false) }
            }
        },
        // Alargar el plazo del bloqueo es debilitarlo: pide el PIN igual.
        appLockDelay = appLockDelay,
        onSetAppLockDelay = { plazo ->
            if (plazo <= appLockDelay || !pinEnabled) {
                onSetAppLockDelay(plazo)
            } else {
                pedirPin(res.getString(R.string.confirm_app_lock_delay)) { onSetAppLockDelay(plazo) }
            }
        },
        wipeOnFailed = wipeOnFailed,
        onSetWipeOnFailed = { habilitar ->
            if (habilitar || !pinEnabled) {
                onSetWipeOnFailed(habilitar)
            } else {
                pedirPin(res.getString(R.string.confirm_disable_wipe)) { onSetWipeOnFailed(false) }
            }
        },
        panicPinEnabled = panicPinEnabled,
        onSetPanicPin = {
            // Configurar por primera vez no debilita nada; cambiar uno ya
            // puesto sí (lo reemplaza), así que ahí se pide el PIN antes.
            if (panicPinEnabled) {
                pedirPin(res.getString(R.string.confirm_change_panic)) {
                    panicPinError = null
                    settingPanicPin = true
                }
            } else {
                panicPinError = null
                settingPanicPin = true
            }
        },
        onClearPanicPin = {
            pedirPin(res.getString(R.string.confirm_remove_panic)) {
                run { services.clearPanicPin() }
            }
        },
        panico = accionesPanico,
        contactos = state.contacts,
        notifSender = notifSender,
        onSetNotifSender = onSetNotifSender,
        notifText = notifText,
        onSetNotifText = onSetNotifText,
        sonidoDentro = sonidoDentro,
        onSetSonidoDentro = onSetSonidoDentro,
        onShare = onShare,
        onVerPresentacion = { mostrandoPresentacion = true },
        onRate = onRate,
        onDonate = { screen = Screen.Donate },
        torStatus = torStatus,
        torAlcanzable = torAlcanzable,
        onionTestResult = puentes.onionTestResult,
        onionTestOk = puentes.onionTestOk,
        onTestOnion = puentes.onTestOnion,
        bridges = puentes.bridges,
        bridgesInUse = puentes.bridgesInUse,
        bridgesBuiltIn = puentes.bridgesBuiltIn,
        bridgesResult = puentes.bridgesResult,
        bridgesBusy = puentes.bridgesBusy,
        bridgesFetching = puentes.bridgesFetching,
        bridgesSuggestion = puentes.bridgesSuggestion,
        onFetchBridges = puentes.onFetchBridges,
        onSaveBridges = puentes.onSaveBridges,
        onCloseBridges = puentes.onCloseBridges,
        dummiesSent = dummyTraffic.sent,
        dummiesReceived = dummyTraffic.received,
        coverTraffic = coverTraffic,
        onSetCoverTraffic = onSetCoverTraffic,
        pinEnabled = pinEnabled,
        onSetPin = { settingPin = true },
        onRemovePin = { quitandoPin = true },
        copia = copia,
        onBack = { screen = Screen.Contacts },
    )
}

/** La pantalla `Screen.Verify` de [ReadyApp], fuera de él por tamaño (lote 4 bis). */
@Composable
private fun ReadyVerificar(c: ReadyCtx, current: Screen.Verify) {
    val scope = c.scope
    val engine = c.engine
    val state = c.state
    var screen by c.screen
    var verificacion by c.verificacion
    fun run(alFallar: () -> Unit = {}, block: () -> Unit) = c.run(alFallar, block)
    val contact = state.contact(current.peerId)
    if (contact == null) {
        LaunchedEffect(current.peerId) { screen = Screen.Contacts }
    } else {
        VerifyScreen(
            contact = contact,
            myCode = engine.myVerificationCode(),
            resultado = verificacion,
            // Se lee al entrar: es una foto del estado del ratchet,
            // que cambia con cada mensaje, y la pantalla se abre para
            // mirar, no para vigilar.
            curacionPq = remember(contact.peerId) { engine.curacionPq(contact.peerId) },
            onScan = {
                verificacion = null
                screen = Screen.ScanVerification(contact.peerId)
            },
            onPaste = { codigo ->
                // El mismo camino que el QR escaneado: la comparacion
                // toca la base cifrada y va en IO.
                val objetivo = contact.peerId
                scope.launch {
                    val resultado = withContext(Dispatchers.IO) {
                        runCatching { engine.verifyWithScannedCode(objetivo, codigo) }
                    }
                    verificacion = resultado.getOrElse {
                        ChatEngine.VerificationResult.CodigoInvalido(it.message ?: it.toString())
                    }
                }
            },
            onManual = { screen = Screen.Chat(contact.peerId, compararFingerprint = true) },
            onUnverify = {
                verificacion = null
                run { engine.setVerified(contact.peerId, false) }
            },
            onBack = {
                verificacion = null
                screen = Screen.Chat(contact.peerId)
            },
        )
    }
}

/** La pantalla `Screen.Chat` de [ReadyApp], fuera de él por tamaño (lote 4 bis). */
@Composable
private fun ReadyChat(c: ReadyCtx, current: Screen.Chat) {
    val services = c.services
    val scope = c.scope
    val context = c.context
    val res = c.res
    val engine = c.engine
    val state = c.state
    val accionesPanico = c.accionesPanico
    val notasUi = c.notasUi
    val estadoChatsState = c.estadoChatsState
    val snackbarHostState = c.snackbarHostState
    val panicPinEnabled = c.panicPinEnabled
    val estadoCerca = c.estadoCerca
    val controlEnPersona = c.controlEnPersona
    val controlMallaPropia = c.controlMallaPropia
    val controlPaquete = c.controlPaquete
    val filePicker = c.filePicker
    val galleryPicker = c.galleryPicker
    val cargarAdjunto = c.cargarAdjunto
    var screen by c.screen
    var canalEscaneado by c.canalEscaneado
    var verificacion by c.verificacion
    var attachTarget by c.attachTarget
    var chatFotoPendiente by c.chatFotoPendiente
    var guardarAviso by c.guardarAviso
    fun run(alFallar: () -> Unit = {}, block: () -> Unit) = c.run(alFallar, block)
    fun openAttachment(attachment: AttachmentUi) = c.openAttachment(attachment)
    val contact = state.contact(current.peerId)?.let { c -> if (c.esPropio) notasUi else c }
    // Monedero (docs/diseno-monedero-monero.md §6.1): «Enviar Monero» solo con el
    // mío encendido y si el último texto suyo traía FLAG_MONERO. Se mira en IO.
    val vistaMonedero by services.monedero.vista.collectAsState()
    val moneroDisponible by androidx.compose.runtime.produceState(false, current.peerId, state, vistaMonedero.encendido, vistaMonedero.existe, vistaMonedero.semillaPendiente) {
        value = vistaMonedero.encendido && vistaMonedero.existe && !vistaMonedero.semillaPendiente &&
            withContext(Dispatchers.IO) { runCatching { engine.soportaMonero(current.peerId) }.getOrDefault(false) }
    }
    // Llamar (docs/diseno-videollamadas.md, «Disponibilidad por chat»): la regla es del motor.
    val versionLlamadas by engine.versionLlamadas.collectAsState()
    val disponibilidadLlamada by androidx.compose.runtime.produceState<es.secureaudit.privchat.llamada.DisponibilidadLlamada?>(null, current.peerId, state, versionLlamadas) {
        value = withContext(Dispatchers.IO) { runCatching { engine.disponibilidadLlamada(current.peerId) }.getOrNull() }
    }
    if (contact == null) {
        // El contacto se ha borrado mientras estábamos dentro.
        LaunchedEffect(current.peerId) { screen = Screen.Contacts }
    } else {
        ChatScreen(
            traduccion = services.traduccion,
            compararFingerprintAlAbrir = current.compararFingerprint,
            abrirPerfilAlEntrar = current.abrirPerfil,
            busquedaAlEntrar = current.busqueda,
            moneroDisponible = moneroDisponible && !contact.esPropio,
            onLlamar = if (contact.admiteLlamadas()) ({ services.llamadas.llamar(contact.peerId) }) else null,
            onVideollamar = if (contact.admiteLlamadas()) ({ services.llamadas.llamar(contact.peerId, conVideo = true) }) else null,
            disponibilidadLlamada = disponibilidadLlamada,
            onActivarLlamadas = { si, despues ->
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { engine.activarLlamadas(contact.peerId, si) } }
                    despues()
                }
            },
            onOcultarInvitacionLlamadas = {
                scope.launch { withContext(Dispatchers.IO) { runCatching { engine.ocultarInvitacionLlamadas(contact.peerId) } } }
            },
            onEncenderLlamadas = { services.recibirLlamadas(true) },
            // Responder a una historia (2.9.0): la cita apunta al
            // clip, que no esta en la conversacion; se fabrica aqui.
            citaInicial = current.responderAHistoria?.let { id ->
                state.historias.firstOrNull { it.peerId == contact.peerId }
                    ?.clips?.firstOrNull { it.id == id }?.let { clip ->
                        MessageUi(
                            id = clip.id, outgoing = false,
                            body = clip.pie.ifBlank { res.getString(R.string.historias_cita) },
                            attachment = null, state = MessageState.ACKED, attemptCount = 0,
                            createdAt = clip.publicadoEn / 1000.0, time = clip.hora,
                        )
                    }
            },
            contact = contact,
            messages = state.messages(contact.peerId),
            onSend = { text, citado, id, alFallar ->
                run(alFallar) { engine.sendText(contact.peerId, text, citado, msgId = id) }
            },
            onAttachFile = {
                attachTarget = contact.peerId
                filePicker.launch(arrayOf("*/*"))
            },
            onAttachGallery = {
                attachTarget = contact.peerId
                galleryPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onAttachCamera = { screen = Screen.CapturaFoto(contact.peerId) },
            onAttachScan = { screen = Screen.Escaner(contact.peerId) },
            onAttachVideo = { screen = Screen.GrabarVideo(contact.peerId) },
            onResponderVideo = { screen = Screen.GrabarVideo(contact.peerId, frontal = true) },
            onSendVoiceNote = { nombre, datos ->
                run { engine.sendAttachment(contact.peerId, nombre, datos) }
            },
            // O99: una pegatina o un GIF del teclado sale ya, como en las apps
            // grandes, y limpio; una foto normal del teclado espera su pie,
            // como la de la galería.
            onContenidoTeclado = { bytes ->
                val especial = runCatching { Fotos.procesarEspecial(bytes, delTeclado = true) }.getOrNull()
                if (especial != null) {
                    run { engine.sendAttachment(contact.peerId, especial.name, especial.content) }
                } else {
                    val foto = runCatching { Fotos.procesarParaEnvio(bytes) }.getOrNull()
                    if (foto != null) {
                        chatFotoPendiente = contact.peerId to listOf(foto)
                    } else {
                        // Nada en silencio: si no se pudo, se dice.
                        scope.launch { snackbarHostState.showSnackbar(res.getString(R.string.photo_process_failed)) }
                    }
                }
            },
            onSendVoiceNoteId = { nombre, datos, id ->
                EnviosProvisionales.continuar(contact.peerId, id, EnviosProvisionales.Tipo.VOZ, ::run) {
                    engine.sendAttachment(contact.peerId, nombre, datos, msgId = it)
                }
            },
            // Automático: una nota de voz a un contacto que va por radio
            // y entiende Codec2 se graba y envía por la malla (§2).
            vozMallaAuto = { engine.notaDeVozPorMalla(contact.peerId) },
            onSendVozMalla = { dur, tramas ->
                run { engine.enviarVozMalla(contact.peerId, es.secureaudit.p2pmsg.protocol.VozMalla.MODO_1300, dur, tramas) }
            },
            fotosPendientes = chatFotoPendiente?.takeIf { it.first == contact.peerId }?.second.orEmpty(),
            onEnviarFoto = { pie, unaVez ->
                val fotos = chatFotoPendiente?.second.orEmpty()
                chatFotoPendiente = null
                // O103: una a una, en el orden elegido; el pie solo con la primera.
                fotos.forEachIndexed { i, foto ->
                    EnviosProvisionales.enviarAdjunto(engine, contact.peerId, foto.name, foto.content, if (i == 0) pie else "", unaVez, ::run)
                }
            },
            onDescartarFoto = { chatFotoPendiente = null },
            onQuitarFoto = { i ->
                val (peer, fotos) = chatFotoPendiente ?: (contact.peerId to emptyList())
                val quedan = fotos.filterIndexed { j, _ -> j != i }
                chatFotoPendiente = if (quedan.isEmpty()) null else peer to quedan
            },
            // Foto de un solo uso (1.16.0): al cerrar el visor se borra.
            onVistaUnaVez = { run { engine.marcarUnaVezVista(it.id) } },
            cargarAdjunto = cargarAdjunto,
            onOpenAttachment = ::openAttachment,
            onGuardarAdjunto = { guardarAviso = it },
            onOpenLink = { url ->
                // Solo llega aqui tras la advertencia de ChatScreen.
                val intent = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    Uri.parse(url),
                )
                if (!context.startActivitySafely(intent)) {
                    scope.launch {
                        snackbarHostState.showSnackbar(res.getString(R.string.attachment_no_app))
                    }
                }
            },
            onBack = { screen = Screen.Contacts },
            onSetVerified = { verified -> run { engine.setVerified(contact.peerId, verified) } },
            onVerifyInPerson = {
                verificacion = null
                screen = Screen.Verify(contact.peerId)
            },
            onRename = { nuevo -> run { engine.renameContact(contact.peerId, nuevo) } },
            onSetEphemeral = { ttl -> run { engine.setEphemeralTtl(contact.peerId, ttl) } },
            // El «Ahora» del usuario: tambien lo enviado sin confirmar.
            onRetry = { run { engine.retryNow(contact.peerId, todo = true) } },
            onDelete = {
                screen = Screen.Contacts
                run { engine.deleteContact(contact.peerId) }
            },
            // «Reenviar» → Mis notas es el «guardar para luego» (1.17.0).
            otherContacts = listOfNotNull(notasUi.takeIf { !contact.esPropio }) +
                state.contacts.filter { it.peerId != contact.peerId },
            onForward = { mensaje, destino ->
                run {
                    val adjunto = mensaje.attachment
                    if (adjunto != null) {
                        // Reenviar re-lee y re-cifra con la sesion del
                        // destino: por el cable no viaja nada que diga
                        // que es un reenvio ni de donde salio.
                        engine.reenviarAdjunto(adjunto.id, destino)
                    } else {
                        engine.sendText(destino, mensaje.body, null)
                    }
                }
            },
            onDeleteMessage = { mensaje ->
                run { engine.deleteMessage(mensaje.id) }
            },
            onUnirseCanal = { texto ->
                canalEscaneado = texto
                screen = Screen.Contacts
            },
            onClearConversation = {
                run { engine.clearConversation(contact.peerId) }
            },
            onMarkRead = { run { engine.markRead(contact.peerId) } },
            onSetFondo = { run { engine.setChatBackground(contact.peerId, it) } },
            onReaccionar = { msgId, emoji ->
                run { engine.reaccionar(contact.peerId, msgId, emoji) }
            },
            // La agenda de Mis notas (docs/diseno-calendario-notas.md): todo local.
            agenda = if (contact.esPropio) {
                es.secureaudit.privchat.ui.agendaDeNotas(
                    engine = engine,
                    state = state,
                    contact = contact,
                    conPin = remember { runCatching { services.pinEnabled() }.getOrDefault(false) },
                    enFondo = { bloque -> run { bloque() } },
                    onAbrirChat = { chatId ->
                        screen = if (state.grupo(chatId) != null) Screen.GrupoChat(chatId) else Screen.Chat(chatId)
                    },
                    onMiPerfil = { perfilDesdeNotas = true; screen = Screen.Identity },
                    traduccion = services.traduccion,
                )
            } else {
                null
            },
            // Lote A (1.14.0): todo local salvo el envio programado, que
            // es un texto de siempre que sale a su hora.
            onFijarMensaje = { m, v -> run { engine.setMensajeFijado(m.id, v) } },
            onPendiente = { m, v -> run { engine.setMensajePendiente(m.id, v) } },
            onRecordar = { m, cuando -> run { engine.setRecordatorio(m.id, cuando) } },
            onProgramar = { texto, citado, cuando -> run { engine.sendText(contact.peerId, texto, citado, cuando) } },
            onEnviarAhora = { m -> run { engine.enviarProgramadoAhora(m.id) } },
            onCancelarProgramado = { m -> run { engine.cancelarProgramado(m.id) } },
            onBloquear = { v -> run { engine.setBloqueado(contact.peerId, v) } },
            tienePinPanico = panicPinEnabled,
            panico = accionesPanico,
            snackbarHostState = snackbarHostState,
            // «En persona» (docs/diseno-sin-internet.md §7): con este contacto,
            // hasta cuando, y si ahora mismo hay enlace.
            enPersonaHasta = estadoCerca.objetivos.firstOrNull { it.direccion == contact.address && !it.invitacion }?.hastaMs,
            enPersonaEnlazado = contact.address?.let { it in estadoCerca.enlaces } == true,
            onAbrirEnPersona = { controlEnPersona.abrir(contact) },
            // Mallas propias (docs/diseno-meshtastic.md §21).
            onCrearMallaPropia = { controlMallaPropia.crear(contact) },
            onUsarMalla = { texto -> controlMallaPropia.usar(contact, texto) },
            // El paquete (§11): se crea en IO y el usuario elige donde guardarlo.
            resumenPaquete = { runCatching { engine.resumenPaquete(contact.peerId) }.getOrNull() },
            onCrearPaquete = { controlPaquete.abrir(contact) },
            onImportarPaquete = { controlPaquete.importar() },
            // Su invitación nueva (2.23.1, A): por el escáner, como un contacto nuevo.
            onAnadirDeNuevo = { screen = Screen.ScanQr },
            // T5 (2.24.0): «Arreglar la conversación» sustituye a rehacer
            // y a pedir que rehaga (docs/diseno-recuperacion-invisible.md §6).
            arreglarConversacion = { es.secureaudit.privchat.ui.arreglarConversacionCon(engine, contact.peerId) },
            onContinuarTransferencia = { id -> run { engine.continuarTransferencia(id) } },
            onEditar = { m, texto -> run { engine.editarMensaje(contact.peerId, m.id, texto) } },
            onEliminarParaTodos = { m -> run { engine.eliminarParaTodos(contact.peerId, m.id) } },
            nota = estadoChatsState[contact.peerId]?.nota.orEmpty(),
            onNota = { texto -> run { services.estadoChats.nota(contact.peerId, texto) } },
        )
    }
}

/** La pantalla `Screen.GrupoChat` de [ReadyApp], fuera de él por tamaño (lote 4 bis). */
@Composable
private fun ReadyGrupoChat(c: ReadyCtx, current: Screen.GrupoChat) {
    val services = c.services
    val scope = c.scope
    val context = c.context
    val res = c.res
    val engine = c.engine
    val state = c.state
    val notasUi = c.notasUi
    val estadoChatsState = c.estadoChatsState
    val snackbarHostState = c.snackbarHostState
    val elegirFotoDeGaleria = c.elegirFotoDeGaleria
    var screen by c.screen
    fun run(alFallar: () -> Unit = {}, block: () -> Unit) = c.run(alFallar, block)
    val grupo = state.grupo(current.groupId)
    if (grupo == null) {
        // El grupo se ha borrado mientras estabamos dentro.
        LaunchedEffect(current.groupId) { screen = Screen.Contacts }
    } else {
        GrupoChatScreen(
            traduccion = services.traduccion,
            grupo = grupo,
            messages = state.messages(grupo.groupId),
            snackbarHostState = snackbarHostState,
            busquedaAlEntrar = current.busqueda,
            // O113 (§19.7): un miembro que es contacto abre su perfil.
            onAbrirPerfilMiembro = { pid ->
                run { engine.markRead(pid) }
                screen = Screen.Chat(pid, abrirPerfil = true)
            },
            contactosIds = remember(state.contacts) { state.contacts.mapTo(HashSet()) { it.peerId } },
            onSend = { text, citado, menciones, id, alFallar ->
                run(alFallar) { engine.sendGroupText(grupo.groupId, text, citado, menciones, msgId = id) }
            },
            onBack = { screen = Screen.Contacts },
            onAceptar = { run { engine.acceptGroupInvitation(grupo.groupId) } },
            onFotoGrupoGaleria = { elegirFotoDeGaleria(Screen.CapturaFoto(grupo.groupId, "grupo")) },
            onFotoGrupoCamara = { screen = Screen.CapturaFoto(grupo.groupId, "grupo") },
            onQuitarFotoGrupo = { run { engine.setGroupFoto(grupo.groupId, null) } },
            onRechazar = {
                screen = Screen.Contacts
                run { engine.declineGroupInvitation(grupo.groupId) }
            },
            onSalir = { run { engine.leaveGroup(grupo.groupId) } },
            onBorrarGrupo = {
                screen = Screen.Contacts
                run {
                    // Un admin activo primero deja el grupo parado y
                    // luego lo borra; para el resto es solo local.
                    engine.deleteGroupLocal(grupo.groupId)
                }
            },
            onRenombrar = { nuevo -> run { engine.renameGroupLocal(grupo.groupId, nuevo) } },
            onSetEphemeral = { ttl -> run { engine.setGroupEphemeralTtl(grupo.groupId, ttl) } },
            onExpulsar = { pid -> run { engine.expelMember(grupo.groupId, pid) } },
            onAnadirMiembros = { nuevos -> run { engine.addMembersToGroup(grupo.groupId, nuevos) } },
            contactosElegibles = state.contacts.filter { c ->
                grupo.miembros.none { it.peerId == c.peerId && it.estado != "salido" }
            },
            onDeleteMessage = { mensaje -> run { engine.deleteMessage(mensaje.id) } },
            onClearConversation = { run { engine.clearConversation(grupo.groupId) } },
            onReenviarCopia = { parentId, pid ->
                run { engine.resendGroupCopy(parentId, pid) }
            },
            otherContacts = listOfNotNull(notasUi) + state.contacts,
            onForward = { mensaje, destino ->
                // Un mensaje de grupo reenviado a un 1:1 es un texto normal
                // en esa sesion; una nota de voz del grupo, un adjunto.
                run {
                    if (mensaje.attachment != null) engine.reenviarAdjunto(mensaje.id, destino) else engine.sendText(destino, mensaje.body, null)
                }
            },
            // La nota de voz de grupo (docs/diseno-llamadas-grupo-y-directos.md §8):
            // la burbuja provisional ya está pintada con ese id.
            onSendVoiceNote = { nombre, datos, duracionMs, id ->
                EnviosProvisionales.continuar(grupo.groupId, id, EnviosProvisionales.Tipo.VOZ, ::run) {
                    engine.enviarNotaVozGrupo(grupo.groupId, nombre, datos, duracionMs, msgId = it)
                }
            },
            costeNotaVoz = { bytes -> engine.costeNotaVozGrupo(grupo.groupId, bytes) },
            cargarAdjunto = c.cargarAdjunto,
            onVozDistorsionada = { activa -> run { engine.setVozDistorsionada(grupo.groupId, activa) } },
            // Las llamadas de grupo (el teléfono, la tarjeta y el interruptor): ui/SalaScreen.kt.
            servicios = services,
            onSetFondo = { run { engine.setChatBackground(grupo.groupId, it) } },
            onOpenLink = { url ->
                val intent = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    Uri.parse(url),
                )
                if (!context.startActivitySafely(intent)) {
                    scope.launch {
                        snackbarHostState.showSnackbar(res.getString(R.string.attachment_no_app))
                    }
                }
            },
            onReaccionar = { msgId, emoji ->
                run { engine.reaccionarEnGrupo(grupo.groupId, msgId, emoji) }
            },
            // Responder en privado: al 1:1 con el autor, con lo que dijo como
            // borrador. Es texto tuyo, editable antes de enviar: la cita por
            // id no cruza conversaciones y el otro tiene que saber de que va.
            onResponderEnPrivado = { m ->
                val autor = m.remitente
                if (autor != null && state.contact(autor) != null) {
                    // El borrador se pone ANTES de navegar (en memoria, en el
                    // acto) y el chat lo lee al componerse; la base, detras.
                    val previo = services.estadoChats.de(autor).borrador
                    val cita = res.getString(R.string.group_reply_private_draft, grupo.nombre, m.body)
                    val nuevo = if (previo.isBlank()) cita else cita + " " + previo
                    services.estadoChats.ponerBorrador(autor, nuevo)
                    run { services.estadoChats.guardarBorrador(autor, nuevo) }
                    screen = Screen.Chat(autor)
                }
            },
            onFijarMensaje = { m, v -> run { engine.setMensajeFijado(m.id, v) } },
            onPendiente = { m, v -> run { engine.setMensajePendiente(m.id, v) } },
            onRecordar = { m, cuando -> run { engine.setRecordatorio(m.id, cuando) } },
            onEditar = { m, texto, menciones -> run { engine.editarMensaje(grupo.groupId, m.id, texto, menciones) } },
            onEliminarParaTodos = { m -> run { engine.eliminarParaTodos(grupo.groupId, m.id) } },
            onCrearEncuesta = { p, ops, mult -> run { engine.crearEncuesta(grupo.groupId, p, ops, mult) } },
            onVotar = { id, indices -> run { engine.votar(grupo.groupId, id, indices) } },
            onSoloLectura = { peer, v -> run { engine.setSoloLectura(grupo.groupId, peer, v) } },
            // 1.19.0: moderadores (peticiones al admin) y permisos.
            onModerador = { peer, v -> run { engine.setModerador(grupo.groupId, peer, v) } },
            onPedirExpulsion = { peer ->
                run { engine.pedirExpulsion(grupo.groupId, peer) }
                scope.launch { snackbarHostState.showSnackbar(res.getString(R.string.peticion_enviada)) }
            },
            onPedirSoloLectura = { peer, v ->
                run { engine.pedirSoloLectura(grupo.groupId, peer, v) }
                scope.launch { snackbarHostState.showSnackbar(res.getString(R.string.peticion_enviada)) }
            },
            onPermisos = { flags -> run { engine.setPermisosGrupo(grupo.groupId, flags) } },
            // 1.21.0: cerrar encuestas y proponer miembros como moderador.
            onCerrarEncuesta = { id -> run { engine.cerrarEncuesta(grupo.groupId, id) } },
            onProponerMiembros = { nuevos ->
                run { for (p in nuevos) engine.proponerMiembro(grupo.groupId, p) }
                scope.launch { snackbarHostState.showSnackbar(res.getString(R.string.propuesta_enviada)) }
            },
            nota = estadoChatsState[grupo.groupId]?.nota.orEmpty(),
            onNota = { texto -> run { services.estadoChats.nota(grupo.groupId, texto) } },
        )
    }
}

/** La pantalla `Screen.CanalChat` de [ReadyApp], fuera de él por tamaño (lote 4 bis). */
@Composable
private fun ReadyCanalChat(c: ReadyCtx, current: Screen.CanalChat) {
    val services = c.services
    val scope = c.scope
    val context = c.context
    val res = c.res
    val engine = c.engine
    val state = c.state
    val canalesState = c.canalesState
    val estadoChatsState = c.estadoChatsState
    val snackbarHostState = c.snackbarHostState
    val canalFotoPicker = c.canalFotoPicker
    val elegirFotoDeGaleria = c.elegirFotoDeGaleria
    var screen by c.screen
    var canalFotoTarget by c.canalFotoTarget
    var canalFotoPendiente by c.canalFotoPendiente
    fun run(alFallar: () -> Unit = {}, block: () -> Unit) = c.run(alFallar, block)
    fun copy(label: String, value: String) = c.copy(label, value)
    val propio = if (current.propio) canalesState.propio(current.canalId) else null
    val suscrito = if (!current.propio) canalesState.suscrito(current.canalId) else null
    if (propio == null && suscrito == null) {
        LaunchedEffect(current.canalId) { screen = Screen.Contacts }
    } else {
        CanalScreen(
            traduccion = services.traduccion,
            propio = propio,
            suscrito = suscrito,
            snackbarHostState = snackbarHostState,
            busquedaAlEntrar = current.busqueda,
            directos = services.directosCanal,
            onBack = { screen = Screen.Contacts },
            onSetFondo = { run { services.canales.setFondo(current.canalId, it) } },
            nota = estadoChatsState[current.canalId]?.nota.orEmpty(),
            onNota = { texto -> run { services.estadoChats.nota(current.canalId, texto) } },
            onFotoCanalGaleria = { elegirFotoDeGaleria(Screen.CapturaFoto(current.canalId, "canal")) },
            onFotoCanalCamara = { screen = Screen.CapturaFoto(current.canalId, "canal") },
            onQuitarFotoCanal = { run { services.canales.setFotoCanal(current.canalId, null) } },
            onPublicar = { texto -> run { services.canales.publicar(current.canalId, texto) } },
            onElegirFoto = {
                canalFotoTarget = current.canalId
                canalFotoPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            fotoPendiente = canalFotoPendiente,
            onPublicarFoto = { pie ->
                val bytes = canalFotoPendiente
                canalFotoPendiente = null
                if (bytes != null) {
                    run { services.canales.publicarFoto(current.canalId, bytes, pie) }
                }
            },
            onDescartarFoto = { canalFotoPendiente = null },
            onPublicarVoz = { adts, pie ->
                run { services.canales.publicarVoz(current.canalId, adts, pie) }
            },
            onRecortar = { n -> run { services.canales.recortarHistoria(current.canalId, n) } },
            // Rotacion de clave (1.22.0, docs/diseno-canales-rotacion.md).
            // Las dos rotan y las dos republican la cabecera: firmar
            // y cifrar bloquea, asi que van a IO como todo lo demas.
            onEmpezarEtapa = {
                scope.launch {
                    val hecho = withContext(Dispatchers.IO) {
                        runCatching { services.canales.empezarEtapa(current.canalId) }.getOrDefault(false)
                    }
                    if (hecho) snackbarHostState.showSnackbar(res.getString(R.string.canal_etapa_hecha))
                }
            },
            onCortarCanal = {
                scope.launch {
                    val hecho = withContext(Dispatchers.IO) {
                        runCatching { services.canales.cortarCanal(current.canalId) }.getOrDefault(false)
                    }
                    if (hecho) snackbarHostState.showSnackbar(res.getString(R.string.canal_corte_hecho))
                }
            },
            onRenombrarCanal = { nombre, descripcion ->
                run { services.canales.renombrarCanal(current.canalId, nombre, descripcion) }
            },
            contactos = state.contacts,
            onEnviarInvitacion = { peerId ->
                run {
                    val inv = services.canales.invitacionDe(current.canalId)
                    if (inv != null) {
                        engine.sendText(
                            peerId,
                            es.secureaudit.p2pmsg.protocol.Canal.encodeInvitacion(inv),
                        )
                    }
                }
            },
            onAceptarRecorte = {
                run {
                    services.canales.aceptarRecorte(current.canalId)
                    services.canales.sondear(current.canalId)
                }
            },
            invitacionTexto = {
                services.canales.invitacionDe(current.canalId)
                    ?.let { es.secureaudit.p2pmsg.protocol.Canal.encodeInvitacion(it) }
            },
            invitacionQr = {
                services.canales.invitacionDe(current.canalId)?.let {
                    String(
                        es.secureaudit.p2pmsg.protocol.Canal.encodeInvitacionBytes(it),
                        Charsets.ISO_8859_1,
                    )
                }
            },
            onCopy = ::copy,
            onBorrarCanal = {
                screen = Screen.Contacts
                run { services.canales.borrarCanal(current.canalId) }
            },
            actualizando = es.secureaudit.privchat.ui.sondeoEnMarcha(services.canales, current.canalId),
            // Abrir un canal que sigo lo sondea (O301), sin decir nada: lo nuevo aparece. No más de una vez por minuto
            // y canal (`Canales.sondearAlAbrir`): entrar y salir no repite.
            alAbrir = {
                withContext(Dispatchers.IO) { runCatching { services.canales.sondearAlAbrir(current.canalId) } }
            },
            onActualizar = {
                scope.launch {
                    val nuevos = withContext(Dispatchers.IO) {
                        runCatching { services.canales.sondear(current.canalId) }.getOrDefault(-1)
                    }
                    // Ya había un sondeo de este canal en marcha (O291): lo nuevo lo trae ese, y no hay nada que decir.
                    if (nuevos == es.secureaudit.privchat.chat.SONDEO_EN_MARCHA) return@launch
                    snackbarHostState.showSnackbar(
                        when {
                            nuevos < 0 -> res.getString(R.string.canal_no_responde)
                            nuevos == 0 -> res.getString(R.string.canal_sin_novedades)
                            else -> res.getString(R.string.canal_novedades, nuevos)
                        },
                    )
                    services.canales.marcarLeido(current.canalId)
                }
            },
            onRenombrar = { nombre -> run { services.canales.renombrarLocal(current.canalId, nombre) } },
            onSondeoFondo = { activo -> run { services.canales.setSondeoFondo(current.canalId, activo) } },
            onSetEphemeral = { ttl -> run { services.canales.setEphemeralTtl(current.canalId, ttl) } },
            onVaciar = { run { services.canales.vaciarLecturas(current.canalId) } },
            onBorrarSuscripcion = {
                screen = Screen.Contacts
                run { services.canales.borrarSuscripcion(current.canalId) }
            },
        )
    }
}


/** Ficha publica de la app; se usa al compartir y como respaldo al valorar. */
/** O103 (15-11): cuántas fotos se pueden elegir de la galería de una vez. */
private const val FOTOS_MAX_A_LA_VEZ = 10

private const val FICHA_PLAY_WEB =
    "https://play.google.com/store/apps/details?id=es.secureaudit.privchat"

/**
 * Lanza el intent y dice si habia alguien que lo atendiera.
 *
 * Sin esto, un dispositivo sin la app de Play —los hay, y bastantes en las
 * regiones donde una app asi mas falta hace— se lleva un ActivityNotFound y la
 * pantalla se queda muerta sin explicacion.
 */
private fun android.content.Context.startActivitySafely(intent: android.content.Intent): Boolean =
    runCatching { startActivity(intent) }.isSuccess

/** A donde se vuelve desde la camara segun para que era la foto. */
/** «Mi perfil» se abrio tocando la cabecera de Mis notas: al volver se vuelve alli, como en un chat. Solo en memoria. */
private var perfilDesdeNotas = false

private fun volverDeMiPerfil(notas: String): Screen =
    if (perfilDesdeNotas) {
        perfilDesdeNotas = false
        Screen.Chat(notas)
    } else {
        Screen.Contacts
    }

private fun destinoTrasCaptura(captura: Screen.CapturaFoto): Screen = when (captura.proposito) {
    "perfil" -> Screen.Identity
    "grupo" -> Screen.GrupoChat(captura.peerId)
    "canal" -> Screen.CanalChat(captura.peerId, propio = true)
    else -> Screen.Chat(captura.peerId)
}

/** Un archivo por encima del umbral, a la espera del dialogo (1.18.0). */
private data class ArchivoGrandePendiente(val peerId: String, val uri: Uri, val nombre: String, val bytes: Long)

/**
 * Lo que hizo la migracion a 2.0, para la pantalla de identidad, o null si no
 * hay nada que contar. **Fallo 110**: antes se consultaba la base en cada
 * redibujado de la pantalla, y «empezar de cero» (que cierra motor y base en
 * segundo plano con la pantalla aun montada) provocaba un redibujado al parar
 * Tor que leia de una base ya cerrada: `IllegalStateException` en SQLCipher
 * (Android vitals, 2.20.1). El resumen no cambia durante la sesion, asi que
 * se lee una vez por instancia de servicios; y si la base ya esta cerrada,
 * [PrivChatServices.migracion2Resumen] devuelve null en vez de lanzar.
 */
@Composable
private fun textoMigracion2(services: PrivChatServices): String? {
    val context = LocalContext.current
    val res = LocalResources.current
    return remember(services) {
        services.migracion2Resumen()?.let { (fecha, despedidas, canales) ->
            val hace = System.currentTimeMillis() / 1000 - fecha
            if (hace < 30L * 24 * 3600) {
                res.getString(R.string.migracion2_resumen, fechaDeMudanza(fecha), despedidas, canales)
            } else {
                null
            }
        }
    }
}

/** «8 sep 2026»: la fecha de una mudanza, corta y en el idioma del sistema. */
private fun fechaDeMudanza(epochSegundos: Long): String =
    java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault())
        .format(java.util.Date(epochSegundos * 1000))

/**
 * La pantalla de invitaciones, sacada de [ReadyApp] porque esa función roza
 * el tamaño máximo de un método de la JVM (el enlace de invitación la
 * desbordó). Mismos enganches de siempre más el enlace
 * (docs/diseno-enlace-invitacion.md §5.1).
 */
@Composable
private fun PantallaInvitaciones(
    services: PrivChatServices,
    invitations: List<es.secureaudit.privchat.chat.InvitationUi>,
    run: (() -> Unit) -> Unit,
    copy: (String, String) -> Unit,
    pantalla: Screen.Invitations,
    onBack: () -> Unit,
) {
    val crearAlAbrir = pantalla.desdeLista || pantalla.tras != null
    val engine = services.engine
    val enPersona = services.enPersona
    val context = LocalContext.current
    InvitationsScreen(
        invitations = invitations,
        qrTextOf = { engine.invitationText(it) },
        qrPayloadOf = { id ->
            // Mientras se muestra el QR, quien lo escanee a tiro puede
            // pedir el resto por el enlace cercano (docs/diseno-sin-internet.md §6.4).
            runCatching { enPersona.mostrandoInvitacion(id) }
            engine.invitationQrPayload(id)
        },
        onCreate = { label -> run { engine.createInvitation(label) } },
        onRevoke = { id -> run { engine.revokeInvitation(id) } },
        onDelete = { id -> run { engine.deleteInvitation(id) } },
        onCopy = copy,
        // El enlace: el selector del sistema con una frase y el enlace, en el idioma
        // de la app de quien invita (la página /i de la web en su idioma); nada más viaja.
        onShareLink = { id -> es.secureaudit.privchat.ui.compartirEnlace(context, engine.invitationLink(id, es.secureaudit.privchat.ui.idiomaDeLaApp(context))) },
        caducidadDia = engine.caducidadInvitacion(),
        crearAlAbrir = crearAlAbrir,
        trasCrear = pantalla.tras,
        onBack = onBack,
    )
}

/**
 * 2.23.1 (A): lo que se dice cuando una invitacion nueva de un contacto que ya
 * lo era rehace la sesion (o la esta rehaciendo). Fuera de [ReadyApp], que esta
 * al limite de tamaño de metodo.
 */
private fun avisoReemparejo(res: android.content.res.Resources, engine: ChatEngine, r: ChatEngine.ResultadoAnadir): String {
    val quien = engine.state.value.contact(r.peerId)?.name ?: r.peerId.take(8)
    return res.getString(
        if (r is ChatEngine.ResultadoAnadir.Rehecha) R.string.sesion_rehecha_invitacion else R.string.sesion_rehaciendo_invitacion,
        quien,
    )
}
