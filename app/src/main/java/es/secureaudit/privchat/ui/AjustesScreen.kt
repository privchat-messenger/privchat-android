package es.secureaudit.privchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import es.secureaudit.p2pmsg.transport.TorStatus
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.Bateria
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.chat.Puentes
import es.secureaudit.p2pmsg.transport.PuentesTexto

/**
 * Ajustes (1.12.0). Hasta la 1.11.3 todo esto vivía en «Mi identidad», que
 * había crecido hasta mezclar la huella con el relleno de tráfico y el tema
 * de colores. El usuario lo señaló: la identidad es una cosa y los ajustes
 * otra.
 *
 * Desde la 2.22.0 la pantalla principal es una **lista de grupos** (Seguridad,
 * Privacidad, Copia de seguridad, Avisos, Apariencia, Conexión, Sin internet,
 * Mapas, Soporte y PrivChat) y cada uno abre su propia pantalla, como los
 * Ajustes del sistema: el bloque «Red» de antes mezclaba de todo y no se
 * encontraba nada. Las tarjetas son las mismas, movidas tal cual a un fichero
 * por grupo (AjustesSeguridad.kt, AjustesConexion.kt…); lo que pide PIN sigue
 * pidiéndolo porque esas decisiones viven en MainActivity, no aquí.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AjustesScreen(
    serviceRunning: Boolean,
    /** «Idioma y traducción» (docs/diseno-traduccion-chats.md §7.1); null = el grupo dice «No disponible». */
    traduccion: es.secureaudit.p2pmsg.traduccion.ServicioTraduccion? = null,
    /** Abre «Mi Buzón» (docs/diseno-buzon.md). */
    onMiBuzon: () -> Unit = {},
    onMalla: () -> Unit = {},
    /** Lo que el usuario ha pedido, que no siempre es lo que consigue. */
    serviceWanted: Boolean,
    onSetServiceWanted: (Boolean) -> Unit,
    screenSecurity: Boolean,
    onSetScreenSecurity: (Boolean) -> Unit,
    /** «Mi foto solo a contactos verificados» (docs/diseno-foto-perfil.md §5). */
    perfilSoloVerificados: Boolean = false,
    onSetPerfilSoloVerificados: (Boolean) -> Unit = {},
    // Historias (2.9.0): solo a verificados, solo con Wi-Fi, la fila y la audiencia.
    reelsSoloVerificados: Boolean = false,
    onSetReelsSoloVerificados: (Boolean) -> Unit = {},
    reelsSoloWifi: Boolean = false,
    onSetReelsSoloWifi: (Boolean) -> Unit = {},
    reelsFila: Boolean = false,
    onSetReelsFila: (Boolean) -> Unit = {},
    onAudienciaHistorias: () -> Unit = {},
    /** Volver a ver las historias de un contacto ocultado (Privacidad → Historias). */
    onMostrarHistorias: (peerId: String) -> Unit = {},
    /** Aspecto (Preferences.TEMA_*): se elige aquí y se aplica al instante. */
    tema: String,
    onSetTema: (String) -> Unit,
    appLock: Boolean,
    onSetAppLock: (Boolean) -> Unit,
    /** «Bloquear al cabo de», en segundos (Preferences.PLAZOS_BLOQUEO). Alargarlo pide el PIN en MainActivity. */
    appLockDelay: Int = 60,
    onSetAppLockDelay: (Int) -> Unit = {},
    wipeOnFailed: Boolean,
    onSetWipeOnFailed: (Boolean) -> Unit,
    panicPinEnabled: Boolean,
    onSetPanicPin: () -> Unit,
    onClearPanicPin: () -> Unit,
    /**
     * «Avisar a contactos» (docs/diseno-panico-y-voz.md §7.1): las acciones
     * ([AccionesPanico]: el texto guardado y cómo guardarlo) y los contactos,
     * de los que se sacan los marcados en «Más» → «Avisar si uso el PIN de pánico».
     */
    panico: AccionesPanico? = null,
    contactos: List<es.secureaudit.privchat.chat.ContactUi> = emptyList(),
    notifSender: Boolean,
    onSetNotifSender: (Boolean) -> Unit,
    notifText: Boolean,
    onSetNotifText: (Boolean) -> Unit,
    sonidoDentro: Boolean,
    onSetSonidoDentro: (Boolean) -> Unit,
    torStatus: TorStatus,
    /** Si la ultima autoprueba volvio; con `Online` y esto a false, «publicado, comprobando» (fallo 80). */
    torAlcanzable: Boolean,
    onionTestResult: String?,
    /** null si aún no se ha probado. */
    onionTestOk: Boolean?,
    onTestOnion: () -> Unit,
    /** Líneas de puente guardadas; vacío = entrada directa a Tor. */
    bridges: String,
    /** Los que arti aceptó. Puede ser menos que las líneas guardadas. */
    bridgesInUse: Int,
    /** Los que trae la app, para saber si el usuario ha elegido esos. */
    bridgesBuiltIn: String,
    bridgesResult: String?,
    bridgesBusy: Boolean,
    /** true mientras se piden puentes a moat. */
    bridgesFetching: Boolean,
    /** Conjunto ampliado que devuelve el fetch de moat; null hasta que llega. */
    bridgesSuggestion: String?,
    onSaveBridges: (String) -> Unit,
    onFetchBridges: (String) -> Unit,
    onCloseBridges: () -> Unit,
    dummiesSent: Int,
    dummiesReceived: Int,
    coverTraffic: Boolean,
    onSetCoverTraffic: (Boolean) -> Unit,
    pinEnabled: Boolean,
    onSetPin: () -> Unit,
    onRemovePin: () -> Unit,
    onShare: () -> Unit,
    /** Volver a ver la presentacion de bienvenida (1.18.0). */
    onVerPresentacion: () -> Unit = {},
    onRate: () -> Unit,
    onDonate: () -> Unit,
    onBack: () -> Unit,
    /** La copia periódica, para el acceso directo del grupo «Copia de seguridad». */
    copia: AccionesCopia? = null,
) {
    var editandoPuentes by remember { mutableStateOf(false) }
    // El grupo abierto (2.22.0): null es la lista. Sobrevive a girar la pantalla.
    var grupo by rememberSaveable { mutableStateOf<String?>(null) }
    var mapasAbierta by remember { mutableStateOf(false) }
    var monederoAbierto by remember { mutableStateOf(false) }
    var almacenAbierto by remember { mutableStateOf(false) }
    BackHandler(enabled = grupo != null) { grupo = null }

    if (editandoPuentes) {
        BridgesDialog(
            inicial = bridges,
            incorporados = bridgesBuiltIn,
            resultado = bridgesResult,
            ocupado = bridgesBusy,
            onAplicar = onSaveBridges,
            onCerrar = { editandoPuentes = false; onCloseBridges() },
            onBuscarMas = onFetchBridges,
            buscando = bridgesFetching,
            sugerencia = bridgesSuggestion,
        )
    }
    // Mapas no tiene página de grupo: abre su pantalla, como Mi Buzón y la Malla.
    if (mapasAbierta) MapasAjustesPantalla { mapasAbierta = false }
    // El monedero, igual: su propia pantalla (docs/diseno-monedero-monero.md §6).
    if (monederoAbierto) MonederoPantalla { monederoAbierto = false }
    // Almacenamiento (19-11-2026), igual: su pantalla; «Gestionar» de los mapas abre Mapas.
    if (almacenAbierto) AlmacenamientoPantalla(onDismiss = { almacenAbierto = false }, onAbrirMapas = { almacenAbierto = false; mapasAbierta = true })

    val abierto = GrupoDeAjustes.entries.firstOrNull { it.name == grupo }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(abierto?.titulo ?: R.string.ajustes_titulo),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = { BotonAtras(if (abierto == null) onBack else ({ grupo = null })) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
    ) { innerPadding ->
        // En Apariencia la muestra se queda fija arriba y solo se desplazan
        // las opciones: si bajara con ellas, al cambiar algo no se vería (O35).
        Column(Modifier.padding(innerPadding).fillMaxSize()) {
        if (abierto == GrupoDeAjustes.APARIENCIA) {
            Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) { MuestraApariencia() }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            when (abierto) {
                null -> ListaGruposAjustes { g ->
                    when (g) {
                        GrupoDeAjustes.MAPAS -> mapasAbierta = true
                        GrupoDeAjustes.MONEDERO -> monederoAbierto = true
                        GrupoDeAjustes.ALMACENAMIENTO -> almacenAbierto = true
                        else -> grupo = g.name
                    }
                }
                GrupoDeAjustes.SEGURIDAD -> AjustesSeguridad(
                    pinEnabled = pinEnabled,
                    onSetPin = onSetPin,
                    onRemovePin = onRemovePin,
                    appLock = appLock,
                    onSetAppLock = onSetAppLock,
                    appLockDelay = appLockDelay,
                    onSetAppLockDelay = onSetAppLockDelay,
                    wipeOnFailed = wipeOnFailed,
                    onSetWipeOnFailed = onSetWipeOnFailed,
                    panicPinEnabled = panicPinEnabled,
                    onSetPanicPin = onSetPanicPin,
                    onClearPanicPin = onClearPanicPin,
                    panico = panico,
                    contactos = contactos,
                    screenSecurity = screenSecurity,
                    onSetScreenSecurity = onSetScreenSecurity,
                )
                GrupoDeAjustes.PRIVACIDAD -> AjustesPrivacidad(
                    perfilSoloVerificados = perfilSoloVerificados,
                    onSetPerfilSoloVerificados = onSetPerfilSoloVerificados,
                    reelsSoloVerificados = reelsSoloVerificados,
                    onSetReelsSoloVerificados = onSetReelsSoloVerificados,
                    reelsSoloWifi = reelsSoloWifi,
                    onSetReelsSoloWifi = onSetReelsSoloWifi,
                    reelsFila = reelsFila,
                    onSetReelsFila = onSetReelsFila,
                    onAudienciaHistorias = onAudienciaHistorias,
                    historiasOcultas = contactos.filter { it.reelsOcultos },
                    onMostrarHistorias = onMostrarHistorias,
                )
                GrupoDeAjustes.COPIA -> AjustesCopia(copia, hayPin = pinEnabled, onPonerPin = onSetPin)
                GrupoDeAjustes.AVISOS -> AjustesAvisos(
                    notifSender = notifSender,
                    onSetNotifSender = onSetNotifSender,
                    notifText = notifText,
                    onSetNotifText = onSetNotifText,
                    sonidoDentro = sonidoDentro,
                    onSetSonidoDentro = onSetSonidoDentro,
                )
                GrupoDeAjustes.APARIENCIA -> AjustesApariencia(tema, onSetTema)
                GrupoDeAjustes.TRADUCCION -> AjustesTraduccion(traduccion)
                GrupoDeAjustes.CONEXION -> AjustesConexion(
                    serviceRunning = serviceRunning,
                    serviceWanted = serviceWanted,
                    onSetServiceWanted = onSetServiceWanted,
                    torStatus = torStatus,
                    torAlcanzable = torAlcanzable,
                    onionTestResult = onionTestResult,
                    onionTestOk = onionTestOk,
                    onTestOnion = onTestOnion,
                    bridges = bridges,
                    bridgesInUse = bridgesInUse,
                    bridgesBuiltIn = bridgesBuiltIn,
                    onEditarPuentes = { editandoPuentes = true },
                    dummiesSent = dummiesSent,
                    dummiesReceived = dummiesReceived,
                    coverTraffic = coverTraffic,
                    onSetCoverTraffic = onSetCoverTraffic,
                )
                GrupoDeAjustes.SIN_INTERNET -> AjustesSinInternet(onMiBuzon, onMalla)
                GrupoDeAjustes.MAPAS -> {}
                GrupoDeAjustes.MONEDERO -> {}
                GrupoDeAjustes.ALMACENAMIENTO -> {}
                GrupoDeAjustes.SOPORTE -> AjustesSoporte()
                GrupoDeAjustes.PRIVCHAT -> AjustesPrivChat(onShare, onRate, onDonate, onVerPresentacion)
            }
            Spacer(Modifier.height(24.dp))
        }
        }
    }
}

/**
 * Los grupos de Ajustes, en el orden en que se ven (2.22.0, pedido del
 * usuario: «que se encuentren las cosas»). Cada uno con su icono, su nombre y
 * una línea de lo que hay dentro; al pulsar, su propia pantalla, como los
 * Ajustes del sistema. Mapas abre directamente su pantalla.
 */
internal enum class GrupoDeAjustes(val icono: Int, val titulo: Int, val resumen: Int) {
    SEGURIDAD(R.drawable.ic_candado, R.string.ajustes_grupo_seguridad, R.string.ajustes_grupo_seguridad_resumen),
    PRIVACIDAD(R.drawable.ic_escudo, R.string.ajustes_grupo_privacidad, R.string.ajustes_grupo_privacidad_resumen),
    COPIA(R.drawable.ic_guardar, R.string.ajustes_grupo_copia, R.string.ajustes_grupo_copia_resumen),
    AVISOS(R.drawable.ic_campana, R.string.ajustes_grupo_avisos, R.string.ajustes_grupo_avisos_resumen),
    APARIENCIA(R.drawable.ic_paleta, R.string.ajustes_grupo_apariencia, R.string.ajustes_grupo_apariencia_resumen),
    // «Idioma y traducción» (docs/diseno-traduccion-chats.md §7.1). No había tarjeta «Idioma» en Android: va tras Apariencia.
    TRADUCCION(R.drawable.ic_texto, R.string.traduccion_titulo, R.string.traduccion_resumen),
    CONEXION(R.drawable.ic_red, R.string.ajustes_grupo_conexion, R.string.ajustes_grupo_conexion_resumen),
    SIN_INTERNET(R.drawable.ic_en_persona, R.string.ajustes_grupo_sin_internet, R.string.ajustes_grupo_sin_internet_resumen),
    MAPAS(R.drawable.ic_lugar, R.string.mapas_titulo, R.string.ajustes_grupo_mapas_resumen),
    MONEDERO(R.drawable.ic_monedero, R.string.monedero_titulo, R.string.monedero_ajustes_resumen),
    ALMACENAMIENTO(R.drawable.ic_almacenamiento, R.string.almacen_titulo, R.string.ajustes_grupo_almacen_resumen),
    SOPORTE(R.drawable.ic_aviso, R.string.ajustes_soporte, R.string.ajustes_grupo_soporte_resumen),
    PRIVCHAT(R.drawable.ic_info, R.string.identity_privchat_section, R.string.ajustes_grupo_privchat_resumen),
}

/** La pantalla principal de Ajustes: la lista de grupos, en una sola tarjeta. */
@Composable
private fun ListaGruposAjustes(onElegir: (GrupoDeAjustes) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        // La variante sin monedero (-PsinMonedero, implementacion.md §4.197) no
        // lleva la biblioteca, así que tampoco enseña su grupo.
        GrupoDeAjustes.entries
            .filter { it != GrupoDeAjustes.MONEDERO || es.secureaudit.privchat.BuildConfig.MONEDERO }
            .forEachIndexed { i, g ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onElegir(g) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconoDecorativo(g.icono, tam = 24.dp, tinte = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(g.titulo), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(g.resumen),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
