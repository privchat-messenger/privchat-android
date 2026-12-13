package es.secureaudit.privchat.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.GrupoUi
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.chat.MiembroGrupoUi
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.chat.TextosMotor
import es.secureaudit.privchat.llamada.ClaseSala
import es.secureaudit.privchat.llamada.CamaraSala
import es.secureaudit.privchat.llamada.DisponibilidadLlamada
import es.secureaudit.privchat.llamada.EntrarSala
import es.secureaudit.privchat.llamada.EstadoEnlace
import es.secureaudit.privchat.llamada.EstadoSala
import es.secureaudit.privchat.llamada.EventoSala
import es.secureaudit.privchat.llamada.FinSala
import es.secureaudit.privchat.llamada.GestorSala
import es.secureaudit.privchat.llamada.ParticipanteSala
import es.secureaudit.privchat.llamada.PedirPalabra
import es.secureaudit.privchat.service.AvisoLlamada
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

// La «sala de voz»: la llamada de grupo y, desde la fase 3, sus oyentes,
// «pedir la palabra» y el directo para un grupo o para contactos
// (docs/diseno-llamadas-grupo-y-directos.md §10 y §14.1–§14.6). Solo voz: el
// vídeo en sala es de otra fase.
//
// Aquí está toda su interfaz en Android: la capa a pantalla completa
// ([CapaSala], montada junto a la de la llamada 1:1), el timbre dentro de la
// app, el aviso de riesgos, y las piezas que el chat del grupo engancha (el
// teléfono de la cabecera, la tarjeta de la lista y el interruptor del perfil).
// El gestor ([GestorSala]) ya ignora las repeticiones; lo de aquí cuida que la
// pantalla no apile diálogos ni avisos.

/** Un timbre de sala a la espera de respuesta: quién llama, y a qué sala de qué grupo. */
internal class TimbreSala(val groupId: String, val idSala: String, val de: String, val conVideo: Boolean = false)

/** El aviso de riesgos de §14.1 pedido para un grupo y, si lo había, lo que se quería hacer al pedirlo. */
internal class PeticionActivarSala(val groupId: String, val despues: (() -> Unit)? = null)

/**
 * Lo que la interfaz tiene apuntado de la sala, fuera de cualquier pantalla.
 *
 * Vive aquí, y no en un `remember`, por dos motivos: el gestor solo admite UN
 * oyente (`alCambiar`), y lo necesitan a la vez la capa de la sala y el chat
 * del grupo (para no ofrecer «Unirse» a la sala en la que ya estoy); y el
 * timbre tiene que quedar apuntado aunque la pantalla no esté delante, para
 * enseñar su diálogo en cuanto se abra la app. Es estado de Compose: quien lo
 * lee al pintar se repinta cuando cambia, se escriba desde el hilo que sea.
 */
internal object VistaSala {
    /** Lo que suena el timbre de una sala antes de darlo por no contestado (§6.2). */
    private const val TIMBRE_MS = 45_000L

    /** Con esto se retira el plazo del timbre anterior sin tocar nada más del hilo principal. */
    private val FICHA_TIMBRE = Any()

    /** Un evento más viejo que esto es de una sala anterior (o llega tarde): ya no se dice. */
    const val EVENTO_VIEJO_MS = 6_000L

    /** El último estado que publicó el gestor. Lo escribe [CapaSala]. */
    var estado: EstadoSala by mutableStateOf<EstadoSala>(EstadoSala.Libre)

    /** Un «Empezar» o un «Unirse» está en marcha: sus botones se apagan mientras tanto. */
    var entrando: Boolean by mutableStateOf(false)

    /** El timbre que está sonando, o null. */
    var timbre: TimbreSala? by mutableStateOf<TimbreSala?>(null)
        private set

    /** El aviso de riesgos que hay que enseñar, o null. Uno a la vez. */
    var consentimiento: PeticionActivarSala? by mutableStateOf<PeticionActivarSala?>(null)

    /** Hay que decir que las llamadas están apagadas en Ajustes. */
    var apagadas: Boolean by mutableStateOf(false)

    /** Se está eligiendo a quién avisar de un directo para contactos (§14.5). */
    var eligiendoDirecto: Boolean by mutableStateOf(false)

    /**
     * La sala sigue, pero su pantalla está **recogida en una barra** arriba ([ConBarraDeSala]), para escribir en el
     * chat sin colgar. Se despliega con la barra. No pasa de una sala a otra.
     */
    var minimizada: Boolean by mutableStateOf(false)

    /**
     * La sala en la que ya se vio el aviso de compartir pantalla (O333): una vez por llamada, aunque la sala se recoja
     * en la barra y se vuelva a desplegar (un `remember` se perdería al recogerla).
     */
    var avisoPantallaVistoEn: String? = null

    /** El chat que hay que abrir debajo de la barra: el del grupo, o el 1:1 con quien emite un directo. Lo recoge MainActivity. */
    var chatPedido: String? by mutableStateOf<String?>(null)

    /** [chatPedido] se pide con el perfil de esa persona abierto («Ver perfil» en un participante de la sala). */
    var perfilPedido: Boolean = false

    /**
     * Lo que pasa en la sala y se dice una vez, con la hora a la que pasó. Una
     * cola corta y no un estado: «no hay micrófono» y «se ha unido» llegan
     * juntos al conectar el primer enlace, y con un estado el segundo taparía
     * al primero.
     */
    val eventos = Channel<Pair<Long, EventoSala>>(16, BufferOverflow.DROP_OLDEST)

    private val principal by lazy { Handler(Looper.getMainLooper()) }

    /** El último aviso breve: el siguiente lo sustituye en vez de ponerse a la cola. */
    private var aviso: Toast? = null

    fun evento(ev: EventoSala) {
        eventos.trySend(System.currentTimeMillis() to ev)
    }

    /**
     * Suena el timbre de una sala (lo llama el gestor, fuera del hilo
     * principal): el aviso del sistema, sin nombres, y el diálogo de dentro de
     * la app en cuanto haya pantalla. Un timbre nuevo sustituye al anterior.
     * A los 45 s sin respuesta se retira solo.
     */
    fun suena(context: Context, groupId: String, idSala: String, de: String, conVideo: Boolean = false) {
        val t = TimbreSala(groupId, idSala, de, conVideo)
        timbre = t
        runCatching { AvisoLlamada.timbreDeSala(context, conVideo) }
        runCatching {
            principal.removeCallbacksAndMessages(FICHA_TIMBRE)
            principal.postDelayed(Runnable { if (timbre === t) callar(context) }, FICHA_TIMBRE, TIMBRE_MS)
        }
    }

    /** Se contestó, se dijo «Ahora no» o caducó: fuera el diálogo y el aviso del sistema. */
    fun callar(context: Context) {
        timbre = null
        runCatching { principal.removeCallbacksAndMessages(FICHA_TIMBRE) }
        runCatching { AvisoLlamada.quitarTimbreDeSala(context) }
    }

    /** Un aviso breve, desde cualquier hilo. Solo uno a la vez: la persona impaciente no los apila. */
    fun avisar(context: Context, texto: String) {
        val app = context.applicationContext
        runCatching {
            principal.post {
                aviso?.cancel()
                val nuevo = Toast.makeText(app, texto, Toast.LENGTH_LONG)
                nuevo.show()
                aviso = nuevo
            }
        }
    }

    /** Lo que contestó el gestor a «Empezar» o a «Unirse» (§14.3): cada motivo con su texto, ninguno genérico. */
    fun alResultado(context: Context, recursos: Resources, groupId: String, r: EntrarSala) {
        when (r) {
            // Nada que decir: la pantalla de la sala se abre sola con el estado nuevo.
            EntrarSala.HECHO, EntrarSala.YA_DENTRO -> {}
            EntrarSala.EN_OTRA_LLAMADA -> avisar(context, recursos.getString(R.string.sala_cuelga_primero))
            EntrarSala.SIN_ACTIVAR -> {
                // Con las llamadas apagadas en Ajustes el aviso de riesgos no
                // arreglaría nada (y volvería a salir): se dice lo que pasa.
                if (!Preferences.recibirLlamadas(context)) {
                    apagadas = true
                } else if (consentimiento == null) {
                    consentimiento = PeticionActivarSala(groupId)
                }
            }
            EntrarSala.SOLO_LECTURA -> avisar(context, recursos.getString(R.string.sala_error_solo_lectura))
            EntrarSala.FUERA_DEL_GRUPO -> avisar(context, recursos.getString(R.string.sala_error_fuera))
            EntrarSala.SIN_PERMISO -> avisar(context, recursos.getString(R.string.sala_error_sin_permiso))
            EntrarSala.SIN_MICRO -> avisar(context, recursos.getString(R.string.directo_sin_micro))
            EntrarSala.SIN_CONTACTOS -> avisar(context, recursos.getString(R.string.directo_contactos_ninguno))
            EntrarSala.SIN_LLAMADAS -> avisar(context, recursos.getString(R.string.directo_sin_llamadas))
        }
    }
}

private val VerdeVoz = Color(0xFF6EE7A0)

/** Cuánto se queda a la vista la línea de «se ha unido», «ha salido»… */
private const val EVENTO_VISIBLE_MS = 2_500L

/** «12:34», como la duración de una llamada del historial. */
private fun duracionSala(segundos: Long): String = "${segundos / 60}:${(segundos % 60).toString().padStart(2, '0')}"

/**
 * El nombre de alguien de un grupo, como en su chat: el nombre local del
 * contacto o el «Miembro xxxx» que ya trae la lista del grupo. Ningún nombre
 * viaja por el cable.
 */
private fun nombreEnGrupo(grupo: GrupoUi?, contactos: List<ContactUi>, peerId: String): String =
    grupo?.miembros?.firstOrNull { it.peerId == peerId }?.nombre
        ?: contactos.firstOrNull { it.peerId == peerId }?.name
        ?: TextosMotor.nombreParaPintar(TextosMotor.marcaMiembro(peerId), peerId)

/** Por qué se acabó la sala para mí (§14.3 y §14.4). Haber salido yo no se anuncia. Un directo no es «la llamada»: sus finales, con su texto. */
private fun textoDeFin(recursos: Resources, e: EstadoSala.Terminada): String? {
    val directo = e.clase != ClaseSala.LLAMADA
    val tope = if (e.tope > 0) e.tope else GestorSala.MAX_PERSONAS
    return when (e.motivo) {
        FinSala.SALIDA -> null
        FinSala.TERMINADA -> recursos.getString(if (directo) R.string.directo_ha_terminado else R.string.sala_ya_terminada)
        FinSala.LLENA -> recursos.getString(if (directo) R.string.directo_lleno else R.string.sala_llena, tope)
        FinSala.EXPULSADO -> recursos.getString(if (directo) R.string.directo_quitado else R.string.sala_error_quitado)
        FinSala.FUERA_DEL_GRUPO -> recursos.getString(R.string.sala_error_fuera)
        FinSala.SOLO_LECTURA -> recursos.getString(R.string.sala_error_solo_lectura)
        FinSala.SIN_TOR -> recursos.getString(R.string.sala_error_preparar)
        FinSala.CORTADA -> recursos.getString(if (directo) R.string.directo_cortado else R.string.sala_error_cortada)
        FinSala.SOLO -> recursos.getString(R.string.sala_solo)
    }
}

/** Lo que se dice una vez de cada cosa que pasa en la sala; null = no se dice aquí (tiene su sitio en la pantalla). */
@Composable
private fun textoDeEvento(ev: EventoSala, nombreEmisor: String, nombre: (String) -> String): String? = when (ev) {
    is EventoSala.Entro -> stringResource(R.string.sala_se_ha_unido, nombre(ev.peerId))
    is EventoSala.Salio -> stringResource(R.string.sala_ha_salido, nombre(ev.peerId))
    is EventoSala.SinConectar -> stringResource(R.string.sala_error_conectar, nombre(ev.peerId))
    EventoSala.SinMicro -> stringResource(R.string.sala_error_sin_micro)
    EventoSala.SinSitio -> stringResource(R.string.sala_sin_sitio, GestorSala.MAX_HABLANTES)
    EventoSala.HaySitio -> stringResource(R.string.sala_hay_sitio)
    is EventoSala.PidePalabra -> null
    EventoSala.TienesPalabra -> stringResource(R.string.sala_tienes_palabra, nombreEmisor)
    EventoSala.SinPalabra -> stringResource(R.string.sala_sin_palabra, nombreEmisor)
    EventoSala.AhoraNo -> stringResource(R.string.sala_ahora_no_dicho, nombreEmisor)
    EventoSala.SoloLectura -> stringResource(R.string.sala_solo_escuchas)
    EventoSala.CamarasCompletas -> stringResource(R.string.sala_camaras_completas, GestorSala.MAX_CAMARAS)
    EventoSala.SinCamara -> stringResource(R.string.sala_sin_camara)
    // En Android no se comparte pantalla (bloque 6): esto no llega nunca aquí.
    EventoSala.SinPantalla -> null
    is EventoSala.Pantalla -> stringResource(if (ev.comparte) R.string.sala_pantalla_comparte else R.string.sala_pantalla_deja, nombre(ev.peerId))
}

/**
 * «Empezar», «Unirse» y «Entrar». Devuelve a qué llamar con el grupo y lo que
 * hay que pedirle al gestor; lo que el gestor conteste se dice con
 * [VistaSala.alResultado].
 *
 * Con [pedirMicro] (empezar una llamada o unirse a ella) se pide antes el
 * micrófono, igual que una llamada 1:1. **Si no se concede, se entra igual:**
 * a escuchar (§13.3; lo decide el gestor, que mira el permiso). Sin
 * [pedirMicro] (entrar a escuchar un directo) no se pide nada: quien escucha
 * no abre el micrófono.
 *
 * La persona impaciente: mientras una entrada está en marcha, las demás
 * pulsaciones no hacen nada, y los botones que lo usan se apagan
 * ([VistaSala.entrando]).
 */
@Composable
internal fun rememberEntrarEnSala(pedirMicro: Boolean = true): (String, () -> EntrarSala) -> Unit {
    val context = LocalContext.current
    val recursos by rememberUpdatedState(LocalResources.current)
    // Lo que toca hacer se deja aquí: dos pulsaciones seguidas, y la segunda no encuentra nada.
    val pendiente = remember { AtomicReference<Pair<String, () -> EntrarSala>?>(null) }
    val ejecutar: () -> Unit = {
        // Fuera del hilo de la pantalla.
        CoroutineScope(Dispatchers.IO).launch {
            val pedido = pendiente.getAndSet(null)
            if (pedido != null) {
                VistaSala.entrando = true
                try {
                    runCatching { VistaSala.alResultado(context, recursos, pedido.first, pedido.second()) }
                } finally {
                    VistaSala.entrando = false
                }
            }
        }
    }
    // Concedido o no, se sigue: sin micrófono se entra a escuchar.
    val lanzar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ejecutar() }
    return { groupId, accion ->
        if (!VistaSala.entrando) {
            pendiente.set(groupId to accion)
            if (!pedirMicro || ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                ejecutar()
            } else {
                lanzar.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
}

/**
 * Antes de entrar en una sala de [grupo]: las llamadas encendidas en Ajustes
 * y activadas en este grupo. Si falta algo, el aviso que toca (§14.1); tras
 * activarlas, se sigue con [accion], que es lo que la persona había pedido.
 */
private fun conLlamadasActivas(context: Context, grupo: GrupoUi, accion: () -> Unit) {
    when {
        !Preferences.recibirLlamadas(context) -> {
            VistaSala.apagadas = true
        }
        !grupo.llamadasActivas -> {
            if (VistaSala.consentimiento == null) VistaSala.consentimiento = PeticionActivarSala(grupo.groupId, accion)
        }
        else -> accion()
    }
}

/**
 * El interruptor «Llamadas en este grupo» del perfil del grupo (§14.1):
 * encenderlo enseña antes el aviso de riesgos; apagarlo no pregunta.
 */
internal fun alternarLlamadasDeGrupo(services: PrivChatServices, grupo: GrupoUi) {
    if (grupo.llamadasActivas) {
        enIo { services.engine.activarLlamadasGrupo(grupo.groupId, false) }
    } else if (VistaSala.consentimiento == null) {
        VistaSala.consentimiento = PeticionActivarSala(grupo.groupId)
    }
}

// ---------------- La capa: pantalla de la sala, timbre y avisos ----------------

/**
 * La llamada de grupo, encima de todo, mientras se está en la sala (§14.4);
 * y, con ella, lo que tiene que poder salir desde cualquier pantalla: el
 * timbre («%1$s te llama en «%2$s»»), el aviso de riesgos y el de las llamadas
 * apagadas. Como la llamada 1:1, la sala no se cierra con «atrás»: solo se
 * acaba saliendo.
 *
 * Es también quien escucha al gestor (`alCambiar` y `alEvento`;
 * `alCambiarSistema` es del servicio y `alTimbre` se engancha con los
 * servicios, que viven aunque esto no esté compuesto).
 */
@Composable
fun CapaSala(services: PrivChatServices) {
    val context = LocalContext.current
    val recursos by rememberUpdatedState(LocalResources.current)
    DisposableEffect(services) {
        val g = services.salas
        g.alCambiar = { e ->
            // Fuera de la sala no queda nada recogido: la siguiente empieza a pantalla entera.
            if (e !is EstadoSala.Activa) VistaSala.minimizada = false
            VistaSala.estado = e
            // «Terminada» dura un instante (el gestor publica «Libre» justo
            // detrás): su motivo se dice aquí, no al repintar, o se perdería.
            if (e is EstadoSala.Terminada) textoDeFin(recursos, e)?.let { VistaSala.avisar(context, it) }
        }
        g.alEvento = { ev -> VistaSala.evento(ev) }
        // Después de enganchar: lo que hubiera cambiado entre medias ya no se pierde.
        VistaSala.estado = g.estado
        onDispose {
            g.alCambiar = null
            g.alEvento = null
        }
    }
    val st by services.engine.state.collectAsState()
    val scope = rememberCoroutineScope()
    val entrar = rememberEntrarEnSala()
    // A escuchar un directo se entra sin pedir el micrófono.
    val escuchar = rememberEntrarEnSala(pedirMicro = false)
    val estado = VistaSala.estado

    if (VistaSala.apagadas) {
        // El mismo aviso que el chat 1:1 («Tienes las llamadas apagadas en Ajustes.» [Encender]).
        DialogoLlamadasChat(
            nombre = "",
            disponibilidad = DisponibilidadLlamada.APAGADAS,
            onCerrar = { VistaSala.apagadas = false },
            onActivar = {},
            onEncender = {
                VistaSala.apagadas = false
                enIo { services.recibirLlamadas(true) }
            },
        )
    }

    VistaSala.consentimiento?.let { p ->
        DialogoActivarSala(
            nombreGrupo = st.grupos.firstOrNull { it.groupId == p.groupId }?.nombre.orEmpty(),
            onCancelar = { VistaSala.consentimiento = null },
            onActivar = {
                // La primera pulsación se lleva la petición: la segunda ya no la encuentra.
                if (VistaSala.consentimiento === p) {
                    VistaSala.consentimiento = null
                    scope.launch {
                        val hecho = withContext(Dispatchers.IO) {
                            runCatching { services.engine.activarLlamadasGrupo(p.groupId, true) }.isSuccess
                        }
                        if (hecho) p.despues?.invoke()
                    }
                }
            },
        )
    }

    VistaSala.timbre?.let { t ->
        if (estado is EstadoSala.Activa) {
            // Ya estoy en una sala (entré por la tarjeta del chat): el timbre sobra.
            LaunchedEffect(t) { VistaSala.callar(context) }
        } else {
            val grupo = st.grupos.firstOrNull { it.groupId == t.groupId }
            // Si es un directo lo dice su tarjeta, que el timbre deja puesta en el chat.
            val tarjetaDelTimbre = st.messages(t.groupId).firstOrNull { it.sala?.idSala.equals(t.idSala, ignoreCase = true) }?.sala
            val esDirecto = tarjetaDelTimbre?.directo == true
            val conVideo = t.conVideo || tarjetaDelTimbre?.conVideo == true
            AlertDialog(
                // Tocar fuera es «Ahora no».
                onDismissRequest = { VistaSala.callar(context) },
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                title = { Text(stringResource(if (conVideo && !esDirecto) R.string.sala_timbre_video_entrante else R.string.sala_timbre_entrante)) },
                text = {
                    Text(
                        stringResource(
                            when {
                                esDirecto -> R.string.directo_timbre_dentro
                                conVideo -> R.string.sala_timbre_video_dentro
                                else -> R.string.sala_timbre_dentro
                            },
                            nombreEnGrupo(grupo, st.contacts, t.de), grupo?.nombre.orEmpty(),
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            // Callar cierra el diálogo: no hay segunda pulsación.
                            VistaSala.callar(context)
                            if (esDirecto) {
                                escuchar(t.groupId) { services.salas.unirse(t.groupId, t.idSala, listOf(t.de), t.de, conVideo = conVideo) }
                            } else {
                                entrar(t.groupId) { services.salas.unirse(t.groupId, t.idSala, listOf(t.de), conVideo = conVideo) }
                            }
                        },
                        enabled = !VistaSala.entrando,
                    ) { Text(stringResource(if (esDirecto) R.string.sala_entrar else R.string.sala_unirse)) }
                },
                dismissButton = {
                    TextButton(onClick = { VistaSala.callar(context) }) { Text(stringResource(R.string.sala_ahora_no)) }
                },
            )
        }
    }

    if (VistaSala.eligiendoDirecto) {
        DialogoDirectoContactos(
            services = services,
            contactos = st.contacts,
            onCerrar = { VistaSala.eligiendoDirecto = false },
            onEmpezar = { elegidos ->
                // El diálogo se cierra con la primera pulsación: no hay segunda.
                VistaSala.eligiendoDirecto = false
                entrar("") { services.salas.empezarDirecto(elegidos) }
            },
        )
    }

    if (estado !is EstadoSala.Activa) return
    // Recogida en su barra (la pinta [ConBarraDeSala], por encima de toda la app): la pantalla entera no sale.
    if (VistaSala.minimizada) return
    // La sala es una ventana aparte (un Dialog) que se crea antes de compartir: no hereda el FLAG_SECURE que la actividad
    // se pone al empezar a compartir (O333; visto el 03-12 en el emulador: la sala salía entera en lo compartido). Lo
    // pide ella misma mientras se comparte.
    val compartiendo by es.secureaudit.privchat.PantallaPropia.compartiendo.collectAsState()
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false,
            securePolicy = if (compartiendo) androidx.compose.ui.window.SecureFlagPolicy.SecureOn else androidx.compose.ui.window.SecureFlagPolicy.Inherit,
        ),
    ) {
        PantallaSala(services, estado, st.grupos.firstOrNull { it.groupId == estado.groupId }, st.contacts)
    }
}

/** El aviso de riesgos de §14.1, entero y con scroll: es largo y hay que poder leerlo en un teléfono pequeño. */
@Composable
private fun DialogoActivarSala(nombreGrupo: String, onCancelar: () -> Unit, onActivar: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancelar,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.sala_activar_titulo, nombreGrupo)) },
        text = {
            Text(
                stringResource(R.string.sala_activar_texto),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = { TextButton(onClick = onActivar) { Text(stringResource(R.string.sala_activar_boton)) } },
        dismissButton = { TextButton(onClick = onCancelar) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * La pantalla de la sala (§14.4–§14.6): arriba de quién es (el grupo, o quién
 * emite el directo), el cifrado y el tiempo; en medio, una fila por persona
 * con su aro y su papel; abajo, lo que se ve desde fuera y los botones. Con el
 * fondo y los botones de la llamada 1:1.
 *
 * Quien habla tiene micrófono, distorsión y «Pasar a escuchar»; quien escucha
 * tiene «Pedir la palabra» donde se puede (su micrófono está cerrado de
 * verdad, y no se abre solo aunque le den la palabra: hay que pulsar).
 */
@Composable
private fun PantallaSala(services: PrivChatServices, e: EstadoSala.Activa, grupo: GrupoUi?, contactos: List<ContactUi>) {
    val g = services.salas
    val engine = services.engine
    val context = LocalContext.current
    val recursos by rememberUpdatedState(LocalResources.current)
    val scope = rememberCoroutineScope()
    val tu = stringResource(R.string.sala_tu)
    val directo = e.clase != ClaseSala.LLAMADA
    val paraContactos = e.clase == ClaseSala.DIRECTO_CONTACTOS
    // «Quitar de la llamada» es del admin y de los moderadores (lo dice el
    // motor: toca la base, fuera del hilo que pinta, y se vuelve a preguntar
    // si mi papel en el grupo cambia a mitad); en un directo para contactos,
    // de quien emite.
    val moderador by produceState(false, e.groupId, grupo?.soyPrivilegiado) {
        value = !paraContactos && withContext(Dispatchers.IO) {
            runCatching { engine.puedeModerarGrupo(e.groupId, engine.peerId) }.getOrDefault(false)
        }
    }
    val puedoQuitar = if (paraContactos) e.soyEmisor else moderador
    // «Salir» pulsado varias veces: la primera sale; las demás no hacen nada
    // y el botón se ve apagado mientras el gestor cierra los enlaces.
    var saliendo by remember(e.idSala) { mutableStateOf(false) }
    // Las dos preguntas de la pantalla, cada una con su hueco: pulsar cuatro veces no apila cuatro.
    var preguntaEscuchar by remember(e.idSala) { mutableStateOf(false) }
    var preguntaTerminar by remember(e.idSala) { mutableStateOf(false) }
    // Pedir, tomar o dejar la palabra está en marcha: su botón se apaga mientras tanto.
    var cambiandoPapel by remember(e.idSala) { mutableStateOf(false) }
    // «Marta se ha unido», «No hay micrófono…»: una línea que se va sola, de una en una.
    var linea by remember(e.idSala) { mutableStateOf<EventoSala?>(null) }
    LaunchedEffect(e.idSala) {
        for ((cuando, ev) in VistaSala.eventos) {
            if (System.currentTimeMillis() - cuando > VistaSala.EVENTO_VIEJO_MS) continue
            // Que alguien pide la palabra ya tiene su franja con botones.
            if (ev is EventoSala.PidePalabra) continue
            linea = ev
            delay(EVENTO_VISIBLE_MS)
            linea = null
        }
    }
    val nombreEmisor = e.emisor?.let { nombreEnGrupo(grupo, contactos, it) }.orEmpty()
    // Hablar pide el micrófono, como llamar: sin permiso, el micro no se abre y se dice.
    val tomarPalabra = rememberConMicro {
        // Ya fuera del hilo de la pantalla, con el micrófono concedido.
        try {
            when (g.pedirPalabra()) {
                PedirPalabra.SIN_SITIO -> VistaSala.evento(EventoSala.SinSitio)
                PedirPalabra.SIN_MICRO -> VistaSala.avisar(context, recursos.getString(R.string.sala_sin_micro_hablar))
                // Hablando o pedida: lo dice la propia pantalla. «No se puede» no llega: el botón no está.
                PedirPalabra.HABLANDO, PedirPalabra.PEDIDA, PedirPalabra.NO_SE_PUEDE -> {}
            }
        } finally {
            cambiandoPapel = false
        }
    }
    // --- La cámara (§7.1): es de quien habla, y como mucho cuatro a la vez ---
    var cambiandoCamara by remember(e.idSala) { mutableStateOf(false) }
    val encenderCamara: () -> Unit = {
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { g.camara(true) }.getOrNull() }
            when (r) {
                CamaraSala.COMPLETO -> VistaSala.avisar(context, recursos.getString(R.string.sala_camaras_completas, GestorSala.MAX_CAMARAS))
                CamaraSala.SIN_CAMARA, null -> VistaSala.avisar(context, recursos.getString(R.string.sala_sin_camara))
                else -> {}
            }
            cambiandoCamara = false
        }
    }
    val pedirCamara = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) {
            encenderCamara()
        } else {
            cambiandoCamara = false
            VistaSala.avisar(context, recursos.getString(R.string.sala_sin_camara))
        }
    }
    // --- Compartir la pantalla (O333, docs/diseno-compartir-pantalla.md §8.3): de quien habla y sin el disfraz ---
    val disfrazPuesto = remember { es.secureaudit.privchat.disfraz.Disfraz.puesto(context) }
    var cambiandoPantalla by remember(e.idSala) { mutableStateOf(false) }
    var avisoPantalla by remember(e.idSala) { mutableStateOf(false) }
    val app = context.applicationContext
    val gestorProyeccion = remember { context.getSystemService(android.media.projection.MediaProjectionManager::class.java) }
    val ventana = (context as? android.app.Activity)?.window
    // Si la proyección no llega a usarse: el FLAG_SECURE, como diga el ajuste, y el servicio sin el tipo.
    val deshacerPantalla: (android.media.projection.MediaProjection?) -> Unit = { proy ->
        runCatching { proy?.stop() }
        es.secureaudit.privchat.service.PrivChatService.proyectando(false)
        if (!es.secureaudit.privchat.PantallaPropia.compartiendo.value && !es.secureaudit.privchat.chat.Preferences.screenSecurityEnabled(app)) {
            ventana?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    val pedirProyeccion = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val datos = r.data
        if (r.resultCode != android.app.Activity.RESULT_OK || datos == null) {
            // Cancelado en el diálogo del sistema: no pasa nada y la sala sigue.
            cambiandoPantalla = false
        } else {
            // Tapado en el acto, antes de la primera imagen; mientras se comparta lo mantiene MainActivity.
            ventana?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            val proy = if (es.secureaudit.privchat.service.PrivChatService.proyectando(true)) {
                runCatching { gestorProyeccion.getMediaProjection(r.resultCode, datos) }.getOrNull()
            } else {
                null
            }
            if (proy == null) {
                deshacerPantalla(null)
                cambiandoPantalla = false
                VistaSala.avisar(context, recursos.getString(R.string.sala_pantalla_no_se_pudo))
            } else {
                scope.launch {
                    val res = withContext(Dispatchers.IO) { runCatching { g.pantalla(es.secureaudit.privchat.FuenteProyeccion(proy)) }.getOrNull() }
                    if (res == CamaraSala.ENCENDIDA) {
                        // Si la persona la corta desde el sistema, la sala deja de compartirla; si se cae sola, se dice.
                        (g.mediosVideoActivos() as? es.secureaudit.privchat.MediosVideoSalaAndroid)?.alPantallaCaida = { porLaPersona ->
                            runCatching { g.pantalla(null) }
                            if (!porLaPersona) VistaSala.avisar(app, app.getString(R.string.sala_pantalla_no_se_pudo))
                        }
                    } else {
                        deshacerPantalla(proy)
                        VistaSala.avisar(
                            context,
                            if (res == CamaraSala.COMPLETO) recursos.getString(R.string.sala_camaras_completas, GestorSala.MAX_CAMARAS)
                            else recursos.getString(R.string.sala_pantalla_no_se_pudo),
                        )
                    }
                    cambiandoPantalla = false
                }
            }
        }
    }
    val lanzarProyeccion: () -> Unit = {
        cambiandoPantalla = true
        val intent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Desde Android 14 la persona elige «una sola app» o «toda la pantalla».
            gestorProyeccion.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForUserChoice())
        } else {
            gestorProyeccion.createScreenCaptureIntent()
        }
        runCatching { pedirProyeccion.launch(intent) }.onFailure {
            cambiandoPantalla = false
            VistaSala.avisar(context, recursos.getString(R.string.sala_pantalla_no_se_pudo))
        }
    }
    // Una pantalla compartida sin cámara también es vídeo que pintar (opción B: van por separado).
    val hayVideo = e.camara || e.participantes.any { it.camara || it.pantalla }
    // La videollamada de grupo (como el escritorio, F-A/F-E): todos los que hablan en el mosaico; la lista, tras
    // «Personas»; la ayuda, tras «Ayuda y opciones». Los directos y las salas de voz siguen como estaban.
    val galeria = e.clase == ClaseSala.LLAMADA && (e.conVideo || hayVideo)
    var verPersonas by remember(e.idSala) { mutableStateOf(false) }
    var ayudaAbierta by remember(e.idSala) { mutableStateOf(false) }
    // «Vista» y la tesela ampliada (01-12-2026): en Android, pulsar el mosaico no hacía nada y no había «Vista».
    var vistaSala by remember(e.idSala) { mutableStateOf(VistaSalaAndroid.AUTOMATICA) }
    var fijada by remember(e.idSala) { mutableStateOf<String?>(null) }
    var menuVista by remember(e.idSala) { mutableStateOf(false) }
    var ultimoQueHabla by remember(e.idSala) { mutableStateOf<String?>(null) }
    val hablaAhora = e.participantes.firstOrNull { it.hablando && it.hablante }?.peerId
    LaunchedEffect(hablaAhora) { if (hablaAhora != null) ultimoQueHabla = hablaAhora }
    val darPalabra: (String) -> Unit = { peer ->
        scope.launch {
            val dada = withContext(Dispatchers.IO) { runCatching { g.darPalabra(peer) }.getOrDefault(false) }
            if (!dada) VistaSala.avisar(context, recursos.getString(R.string.sala_no_caben_mas, GestorSala.MAX_HABLANTES))
        }
    }
    val blanco = Color.White
    // F-E: en horizontal, si alguien comparte, lo compartido a toda la pantalla (hasta «Ver la llamada» o girar otra vez).
    val apaisado = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    var verLlamada by remember(e.idSala, apaisado) { mutableStateOf(false) }
    // «Pantalla completa» (02-12): lo compartido de quien se pidió, también en vertical, hasta «Ver la llamada».
    var pantallaCompleta by remember(e.idSala) { mutableStateOf<String?>(null) }
    val compartiendo = e.participantes.filter { it.pantalla }.map { "pantalla:" + it.peerId }.toSet()
    var compartiendoAntes by remember(e.idSala) { mutableStateOf(compartiendo) }
    LaunchedEffect(compartiendo) {
        // Alguien empieza a compartir: su pantalla va al escenario (lo tocado antes se suelta), salvo en «Mosaico».
        if (soltarFijadaAlCompartir(vistaSala, compartiendoAntes, compartiendo)) fijada = null
        compartiendoAntes = compartiendo
        if (pantallaCompleta != null && "pantalla:$pantallaCompleta" !in compartiendo) pantallaCompleta = null
    }
    val completaDe = pantallaCompleta?.takeIf { "pantalla:$it" in compartiendo }
    if ((apaisado && !verLlamada || completaDe != null) && e.participantes.any { it.pantalla }) {
        PantallaCompartidaApaisada(services, e, { nombreEnGrupo(grupo, contactos, it) }, de = completaDe) {
            verLlamada = true
            pantallaCompleta = null
        }
        return
    }
    // En horizontal con vídeo (F-E): cabecera en una línea y sin márgenes de más, para que el vídeo tenga alto.
    val horizontalConVideo = apaisado && hayVideo
    Box(Modifier.fillMaxSize().background(FondoLlamada).padding(horizontal = 12.dp, vertical = if (horizontalConVideo) 4.dp else 28.dp)) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            // Arriba, el rótulo de siempre y, a la derecha, «Chat»: recoge la sala en una barra y abre el chat debajo.
            // La cabecera (01-12-2026): con «Vista» ya no cabía siempre; como en el escritorio, nada se pisa: una fila si cabe y,
            // si no, dos o tres (CabeceraSala).
            val cifrado: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconoDecorativo(R.drawable.ic_candado, tam = 14.dp, tinte = Color.White.copy(alpha = 0.7f))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.llamada_cifrada), style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            CabeceraSala(
                Modifier.fillMaxWidth(),
                izquierdaAlCentro = !galeria && !horizontalConVideo,
                izquierda = {
                    if (horizontalConVideo) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (directo) stringResource(R.string.directo_titulo) else grupo?.nombre.orEmpty(),
                                style = MaterialTheme.typography.titleMedium, color = blanco, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Text("  ·  " + cronometro(e.desdeMs), style = MaterialTheme.typography.bodyMedium, color = VerdeVoz, maxLines = 1)
                        }
                    } else {
                        cifrado()
                    }
                },
                centro = { if (horizontalConVideo) cifrado() },
                derecha = {
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.End) {
                    if (galeria) {
                        // La lista de la sala (con sus menús), en una ventana encima.
                        TextButton(onClick = { verPersonas = true }) {
                            Text(stringResource(R.string.sala_personas, e.participantes.size + 1), color = blanco, maxLines = 1)
                        }
                        // «Vista» (01-12): como en el escritorio y el iPhone.
                        Box {
                            TextButton(onClick = { menuVista = true }) {
                                Text(stringResource(R.string.sala_vista) + "  ▾", color = blanco, maxLines = 1)
                            }
                            DropdownMenu(expanded = menuVista, onDismissRequest = { menuVista = false }) {
                                for ((v, r) in listOf(
                                    VistaSalaAndroid.AUTOMATICA to R.string.sala_vista_automatica,
                                    VistaSalaAndroid.MOSAICO to R.string.sala_vista_mosaico,
                                    VistaSalaAndroid.HABLA to R.string.sala_vista_habla,
                                )) {
                                    DropdownMenuItem(
                                        text = { Text((if (vistaSala == v) "✓  " else "     ") + stringResource(r)) },
                                        onClick = {
                                            vistaSala = v
                                            fijada = null
                                            menuVista = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                    TextButton(
                        onClick = {
                            VistaSala.perfilPedido = false
                            VistaSala.chatPedido = chatDeLaSala(e)
                            VistaSala.minimizada = true
                        },
                    ) {
                        androidx.compose.material3.Icon(
                            androidx.compose.ui.res.painterResource(R.drawable.ic_chat_burbuja), null,
                            tint = blanco, modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.sala_chat), color = blanco, maxLines = 1)
                    }
                }
                },
            )
            if (!horizontalConVideo) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                // El punto rojo de «en directo», dibujado (como en el iPhone y el PC, donde el emoji no siempre se pinta).
                if (directo) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(RojoColgar))
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    // Una llamada lleva el nombre del grupo; un directo, quién emite (§14.5, §14.6).
                    when {
                        !directo -> grupo?.nombre.orEmpty()
                        e.soyEmisor -> stringResource(R.string.directo_titulo)
                        else -> stringResource(R.string.sala_linea_directo, nombreEmisor)
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = blanco,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            if (e.clase == ClaseSala.DIRECTO_GRUPO) {
                Text(
                    grupo?.nombre.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = blanco.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(cronometro(e.desdeMs), style = MaterialTheme.typography.bodyMedium, color = VerdeVoz)
            Spacer(Modifier.height(6.dp))
            // Quienes ya se oyen (y yo, si hablo) y quienes escuchan (y yo, si escucho).
            val hablan = e.participantes.count { it.estado == EstadoEnlace.EN_CURSO && it.hablante } + (if (e.hablo) 1 else 0)
            val escuchan = e.participantes.count { !it.hablante && (it.estado == EstadoEnlace.EN_CURSO || it.estado == EstadoEnlace.ESCUCHA) } +
                (if (e.hablo) 0 else 1)
            val contador = when {
                // Quien escucha un directo para contactos no sabe cuántos más hay: no se le dice nada.
                paraContactos && !e.soyEmisor -> null
                directo && hablan <= 1 -> stringResource(R.string.directo_escuchando, escuchan)
                escuchan == 0 -> stringResource(R.string.sala_contador, hablan)
                else -> stringResource(R.string.sala_contador_oyentes, hablan, escuchan)
            }
            if (contador != null) {
                Text(contador, style = MaterialTheme.typography.labelMedium, color = blanco.copy(alpha = 0.75f))
            }
            // Mi pantalla compartida (O333): una marca que no se quita mientras dure, y «En pausa» si lo compartido no se ve.
            val miPantalla by es.secureaudit.privchat.PantallaPropia.compartiendo.collectAsState()
            val miPantallaOculta by es.secureaudit.privchat.PantallaPropia.oculta.collectAsState()
            if (miPantalla) {
                Text(
                    stringResource(if (miPantallaOculta) R.string.sala_pantalla_pausada_telefono else R.string.sala_pantalla_tuya),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFFF8A80),
                    textAlign = TextAlign.Center,
                )
            }
            }
            if (e.esperando) {
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(if (e.soyEmisor) R.string.directo_esperando else R.string.sala_esperando),
                    style = MaterialTheme.typography.bodyMedium,
                    color = blanco.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(R.string.sala_esperando_version),
                    style = MaterialTheme.typography.labelSmall,
                    color = blanco.copy(alpha = 0.55f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            Spacer(Modifier.height(if (horizontalConVideo) 4.dp else 12.dp))
            // Las cámaras encendidas (§7.1): la mía y las de los demás, hasta cuatro en total.
            if (hayVideo || galeria) {
                RejillaVideoSala(
                    services, e, tu, { nombreEnGrupo(grupo, contactos, it) },
                    // En la galería, todo el alto que dejan la cabecera y los botones; si no, como estaba (bloque 6).
                    Modifier.weight(if (galeria) 1f else if (e.participantes.any { it.pantalla }) 4f else 1.6f).fillMaxWidth(),
                    galeria = galeria,
                    foto = { id -> contactos.firstOrNull { it.peerId == id }?.foto },
                    vista = vistaSala,
                    fijada = fijada,
                    alFijar = { id -> fijada = if (fijada == id) null else id },
                    quienHabla = ultimoQueHabla,
                    // 01-12: tocar a quien tiene la cámara encendida y no la recibo la pide; pasar de página, las de esa página.
                    alVerCamara = { id -> enIo { g.verCamara(id) } },
                    alVerPagina = { ids -> enIo { g.camarasVisibles(ids) } },
                    alPantallaCompleta = { peer -> pantallaCompleta = peer },
                )
                Spacer(Modifier.height(8.dp))
            }
            // La lista de la sala: en medio (voz, directos) o, en la galería, en la ventana de «Personas».
            val filasSala: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
                item(key = "yo") {
                    FilaPropia(
                        engine.peerId, tu,
                        estado = when {
                            !e.hablo && e.pidoPalabra ->
                                stringResource(R.string.sala_estado_escuchando) + " · " + stringResource(R.string.sala_estado_pide_palabra)
                            // En solo lectura se escucha y no se puede pedir la palabra: se dice por qué.
                            !e.hablo && !e.puedoPedirPalabra && e.clase == ClaseSala.LLAMADA -> stringResource(R.string.sala_solo_puedes_escuchar)
                            !e.hablo -> stringResource(R.string.sala_estado_escuchando)
                            e.silenciado -> stringResource(R.string.sala_estado_micro_cerrado)
                            else -> null
                        },
                    )
                }
                items(e.participantes, key = { it.peerId }) { p ->
                    FilaParticipante(
                        p = p,
                        nombre = nombreEnGrupo(grupo, contactos, p.peerId),
                        foto = contactos.firstOrNull { it.peerId == p.peerId }?.foto,
                        puedoQuitar = puedoQuitar,
                        textoQuitar = if (paraContactos) R.string.directo_quitar else R.string.sala_quitar,
                        // Quien emite un directo para el grupo da y retira la palabra (§14.5).
                        doyLaPalabra = e.soyEmisor && e.clase == ClaseSala.DIRECTO_GRUPO,
                        alDarPalabra = darPalabra,
                        gestor = g,
                        // Su perfil, si es contacto mío: la sala se recoge en la barra y se abre su chat con el perfil.
                        verPerfil = if (contactos.any { it.peerId == p.peerId && !it.esPropio }) {
                            {
                                VistaSala.perfilPedido = true
                                VistaSala.chatPedido = p.peerId
                                VistaSala.minimizada = true
                            }
                        } else {
                            null
                        },
                    )
                }
            }
            // En horizontal con vídeo (F-E) no cabe la lista: el vídeo se queda con el alto (la lista sigue en vertical).
            if (!galeria) {
                LazyColumn(Modifier.then(if (apaisado && hayVideo) Modifier.height(0.dp) else Modifier.weight(1f)).fillMaxWidth(), content = filasSala)
            }
            if (galeria && verPersonas) {
                val compartiendo by es.secureaudit.privchat.PantallaPropia.compartiendo.collectAsState()
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = { verPersonas = false },
                    properties = DialogProperties(
                        securePolicy = if (compartiendo) androidx.compose.ui.window.SecureFlagPolicy.SecureOn else androidx.compose.ui.window.SecureFlagPolicy.Inherit,
                    ),
                ) {
                    Box(
                        Modifier.fillMaxWidth().heightIn(max = 520.dp).clip(RoundedCornerShape(18.dp))
                            .background(FondoLlamada).padding(12.dp),
                    ) { LazyColumn(Modifier.fillMaxWidth(), content = filasSala) }
                }
            }
            // A quien emite: alguien pide la palabra (§14.5). De uno en uno; el siguiente sale al contestar este.
            val pide = if (e.soyEmisor) e.participantes.firstOrNull { it.pidePalabra } else null
            if (pide != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(blanco.copy(alpha = 0.14f))
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.sala_pide_palabra, nombreEnGrupo(grupo, contactos, pide.peerId)),
                        style = MaterialTheme.typography.labelLarge,
                        color = blanco,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { enIo { g.ahoraNo(pide.peerId) } }) {
                        Text(stringResource(R.string.sala_ahora_no), color = blanco.copy(alpha = 0.8f))
                    }
                    TextButton(onClick = { darPalabra(pide.peerId) }) {
                        Text(stringResource(R.string.sala_dar_palabra), color = VerdeVoz)
                    }
                }
            }
            linea?.let { ev ->
                val texto = textoDeEvento(ev, nombreEmisor) { nombreEnGrupo(grupo, contactos, it) }
                if (texto != null) {
                    Text(
                        texto,
                        style = MaterialTheme.typography.bodySmall,
                        color = blanco,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .padding(top = 6.dp, bottom = 8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(blanco.copy(alpha = 0.14f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            // En la galería, «Pasar a escuchar» y el aviso de lo que ve la red, plegados tras «Ayuda y opciones».
            val ayudaVisible = !galeria || ayudaAbierta
            // «Pasar a escuchar» (§14.4): solo quien habla y puede dejar de hacerlo.
            if (e.hablo && e.puedoPasarAEscuchar && ayudaVisible) {
                TextButton(enabled = !cambiandoPapel, onClick = { preguntaEscuchar = true }) {
                    Text(stringResource(R.string.sala_pasar_a_escuchar), color = blanco.copy(alpha = 0.9f))
                }
            }
            // Con el tope de cámaras alcanzado, el botón de la mía está apagado, y se dice por qué (§14.4).
            if (e.hablo && e.videoDisponible && !e.camara && e.camaras >= e.topeCamaras) {
                Text(
                    stringResource(R.string.sala_camaras_completas, e.topeCamaras),
                    style = MaterialTheme.typography.labelMedium,
                    color = blanco.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
            }
            // Lo que ve la red durante la llamada, dicho donde se nota (como en la 1:1, con «cuántos sois»). En horizontal
            // con vídeo, en una línea (F-E: si no, no quedaba alto para el vídeo).
            if (ayudaVisible) {
                Text(
                    stringResource(R.string.sala_se_ve),
                    style = MaterialTheme.typography.labelSmall,
                    color = blanco.copy(alpha = 0.5f),
                    textAlign = TextAlign.Center,
                    maxLines = if (apaisado && hayVideo) 1 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            if (galeria) {
                TextButton(onClick = { ayudaAbierta = !ayudaAbierta }) {
                    Text(
                        stringResource(if (ayudaAbierta) R.string.sala_ayuda_ocultar else R.string.sala_ayuda_mostrar) + if (ayudaAbierta) "  ▴" else "  ▾",
                        color = blanco.copy(alpha = 0.85f),
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            // Quien escucha en una llamada (01-12): que lo sepa y sepa cómo pasar a hablar.
            if (!e.hablo && e.clase == ClaseSala.LLAMADA) {
                Text(
                    stringResource(if (e.puedoPedirPalabra) R.string.sala_oyente_como_hablar else R.string.sala_solo_puedes_escuchar),
                    style = MaterialTheme.typography.labelMedium, color = blanco.copy(alpha = 0.8f), textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
            // Quien habla tiene cinco botones (con la cámara): se reparten el ancho que hay (la pantalla menos los
            // 12 dp de margen de cada lado). Con 66 dp fijos «distorsionada» salía cortada (emulador, 27-11): hacen
            // falta unos 72; en un teléfono de 360 dp salen 67 y se corta la última letra (O de la fase 4).
            // Con «Compartir pantalla» (O333) son seis: cuatro arriba y dos abajo, como la videollamada 1:1.
            val conPantalla = e.hablo && !disfrazPuesto
            val porFila = if (conPantalla) 4 else 5
            val anchoBoton = if (e.hablo) ((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 24) / porFila).coerceIn(66, 84).dp else 84.dp
            val botonDistorsion: @Composable () -> Unit = {
                // La distorsión es de la voz que sale: quien escucha no tiene nada que distorsionar.
                if (e.hablo) {
                    BotonLlamada(R.drawable.ic_microfono_distorsion, stringResource(R.string.llamada_distorsion), activo = e.distorsion, ancho = anchoBoton) {
                        enIo { g.distorsion(!e.distorsion) }
                    }
                }
            }
            val botonSalir: @Composable () -> Unit = {
                BotonLlamada(
                    R.drawable.ic_telefono,
                    // Quien emite un directo no «sale»: lo termina, y para todos (§14.5).
                    stringResource(if (e.soyEmisor) R.string.directo_terminar else R.string.sala_salir),
                    color = if (saliendo) RojoColgar.copy(alpha = 0.45f) else RojoColgar, giro = 135f, ancho = anchoBoton,
                ) {
                    if (!saliendo) {
                        if (e.soyEmisor && !e.esperando) {
                            preguntaTerminar = true
                        } else {
                            saliendo = true
                            enIo { g.salir() }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
                if (e.hablo) {
                    BotonLlamada(
                        if (e.silenciado) R.drawable.ic_microfono_tachado else R.drawable.ic_microfono,
                        stringResource(R.string.llamada_silenciar), activo = e.silenciado, ancho = anchoBoton,
                    ) { enIo { g.silenciar(!e.silenciado) } }
                } else if (e.puedoPedirPalabra) {
                    // Quien escucha: su micro está cerrado de verdad. El botón pide la palabra, la toma si
                    // quien emite ya la ha dado (el micro no se abre solo), o retira la petición.
                    BotonLlamada(
                        R.drawable.ic_microfono,
                        stringResource(
                            when {
                                e.tengoPalabra -> R.string.sala_hablar
                                e.pidoPalabra -> R.string.sala_retirar_peticion
                                else -> R.string.sala_pedir_palabra
                            },
                        ),
                        activo = e.tengoPalabra || e.pidoPalabra,
                    ) {
                        // Mientras dura un «Ahora no» recién dicho no se puede volver a pedir (O202): es un momento.
                        if (!cambiandoPapel && !e.palabraNegada) {
                            if (e.pidoPalabra && !e.tengoPalabra) {
                                enIo { g.dejarDePedir() }
                            } else {
                                cambiandoPapel = true
                                tomarPalabra()
                                // Si se niega el permiso no hay vuelta que lo apague: se suelta solo.
                                scope.launch {
                                    delay(4_000)
                                    cambiandoPapel = false
                                }
                            }
                        }
                    }
                }
                BotonLlamada(R.drawable.ic_altavoz, stringResource(R.string.llamada_altavoz), activo = e.altavoz, ancho = anchoBoton) {
                    enIo { g.altavoz(!e.altavoz) }
                }
                // La cámara es de quien habla (§7.1). Con cuatro ya encendidas, la mía no se puede: apagado.
                if (e.hablo) {
                    val puede = e.camara || e.puedoEncenderCamara
                    BotonLlamada(
                        if (e.camara) R.drawable.ic_video else R.drawable.ic_video_tachado,
                        stringResource(R.string.llamada_camara), activo = e.camara,
                        color = if (puede) null else blanco.copy(alpha = 0.06f), ancho = anchoBoton,
                    ) {
                        // Apagado mientras arranca: pulsarlo cuatro veces no abre cuatro cámaras.
                        if (puede && !cambiandoCamara) {
                            cambiandoCamara = true
                            if (e.camara) {
                                scope.launch {
                                    withContext(Dispatchers.IO) { runCatching { g.camara(false) } }
                                    cambiandoCamara = false
                                }
                            } else if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                encenderCamara()
                            } else {
                                pedirCamara.launch(android.Manifest.permission.CAMERA)
                            }
                        }
                    }
                }
                if (conPantalla) {
                    val puedePantalla = e.pantalla || e.puedoCompartirPantalla
                    BotonLlamada(
                        R.drawable.ic_pantalla,
                        stringResource(if (e.pantalla) R.string.sala_pantalla_dejar else R.string.sala_pantalla_boton),
                        activo = e.pantalla,
                        color = if (puedePantalla) null else blanco.copy(alpha = 0.06f), ancho = anchoBoton,
                    ) {
                        if (puedePantalla && !cambiandoPantalla) {
                            when {
                                e.pantalla -> {
                                    cambiandoPantalla = true
                                    scope.launch {
                                        withContext(Dispatchers.IO) { runCatching { g.pantalla(null) } }
                                        cambiandoPantalla = false
                                    }
                                }
                                // El aviso de lo que se enseña, una vez por llamada; después, directo al diálogo del sistema.
                                VistaSala.avisoPantallaVistoEn == e.idSala -> lanzarProyeccion()
                                else -> avisoPantalla = true
                            }
                        }
                    }
                } else {
                    botonDistorsion()
                    botonSalir()
                }
            }
            if (conPantalla) {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
                    botonDistorsion()
                    botonSalir()
                }
            }
        }
    }

    if (avisoPantalla) {
        AlertDialog(
            onDismissRequest = { avisoPantalla = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.sala_pantalla_boton)) },
            text = { Text(stringResource(R.string.sala_pantalla_aviso_telefono)) },
            confirmButton = {
                TextButton(onClick = {
                    avisoPantalla = false
                    VistaSala.avisoPantallaVistoEn = e.idSala
                    lanzarProyeccion()
                }) { Text(stringResource(R.string.sala_pantalla_empezar)) }
            },
            dismissButton = { TextButton(onClick = { avisoPantalla = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (preguntaEscuchar) {
        AlertDialog(
            onDismissRequest = { preguntaEscuchar = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.sala_pasar_a_escuchar)) },
            text = { Text(stringResource(R.string.sala_pasar_a_escuchar_texto)) },
            confirmButton = {
                TextButton(onClick = {
                    // Se cierra con la primera pulsación: no hay segunda.
                    preguntaEscuchar = false
                    if (!cambiandoPapel) {
                        cambiandoPapel = true
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { g.pasarAEscuchar() } }
                            cambiandoPapel = false
                        }
                    }
                }) { Text(stringResource(R.string.sala_pasar_a_escuchar)) }
            },
            dismissButton = { TextButton(onClick = { preguntaEscuchar = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (preguntaTerminar) {
        AlertDialog(
            onDismissRequest = { preguntaTerminar = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.directo_titulo)) },
            text = { Text(stringResource(R.string.directo_terminar_pregunta)) },
            confirmButton = {
                TextButton(onClick = {
                    preguntaTerminar = false
                    if (!saliendo) {
                        saliendo = true
                        enIo { g.salir() }
                    }
                }) { Text(stringResource(R.string.directo_terminar)) }
            },
            dismissButton = { TextButton(onClick = { preguntaTerminar = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** El avatar con su aro: se ilumina mientras a esa persona se le oye (lo calcula el gestor con lo que suena). */
@Composable
private fun AroDeVoz(hablando: Boolean, avatar: @Composable () -> Unit) {
    Box(
        Modifier.size(56.dp).border(3.dp, if (hablando) VerdeVoz else Color.White.copy(alpha = 0.12f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { avatar() }
}

/** Mi fila: «Tú», y debajo mi papel («Escuchando», «Micrófono cerrado»…). Sin aro encendido: lo mío no vuelve por el altavoz. */
@Composable
private fun FilaPropia(miPeerId: String, tu: String, estado: String?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AroDeVoz(false) { PeerAvatar(miPeerId, tu, size = 44.dp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(tu, style = MaterialTheme.typography.bodyLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (estado != null) {
                Text(estado, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

/**
 * La fila de otra persona: avatar con aro, nombre y, al lado, cómo va su
 * enlace y su papel («Escuchando», «Pide la palabra»). Tocar la de alguien que
 * habla enseña u oculta su línea de calidad (la de una llamada 1:1, por
 * persona); mantenerla pulsada abre lo que se puede hacer con ella: «Silenciar
 * para mí», dar o retirar la palabra (quien emite un directo) y «Quitar»
 * (admin y moderadores, o quien emite un directo para contactos).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FilaParticipante(
    p: ParticipanteSala,
    nombre: String,
    foto: ByteArray?,
    puedoQuitar: Boolean,
    textoQuitar: Int,
    doyLaPalabra: Boolean,
    alDarPalabra: (String) -> Unit,
    gestor: GestorSala,
    /** «Ver perfil» (solo de quien es contacto); null = sin esa opción. */
    verPerfil: (() -> Unit)? = null,
) {
    var calidad by remember(p.peerId) { mutableStateOf(false) }
    var menu by remember(p.peerId) { mutableStateOf(false) }
    val tenue = Color.White.copy(alpha = 0.7f)
    // Con quien escucha como yo no hay enlace (§5.1): ni voz que silenciar ni calidad que medir.
    val enlazado = p.estado != EstadoEnlace.ESCUCHA
    val conVoz = p.hablante && enlazado
    val conPalabra = doyLaPalabra && p.estado == EstadoEnlace.EN_CURSO
    val hayMenu = conVoz || conPalabra || puedoQuitar || verPerfil != null
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .combinedClickable(onClick = { if (conVoz) calidad = !calidad }, onLongClick = { if (hayMenu) menu = true })
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AroDeVoz(p.hablando) { PeerAvatar(p.peerId, nombre, size = 44.dp, foto = foto) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(nombre, style = MaterialTheme.typography.bodyLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val estado = when (p.estado) {
                    EstadoEnlace.CONECTANDO -> stringResource(R.string.sala_estado_conectando)
                    EstadoEnlace.SIN_SESION -> stringResource(R.string.sala_estado_sin_sesion)
                    EstadoEnlace.RECONECTANDO -> stringResource(R.string.sala_estado_reconectando)
                    EstadoEnlace.ESCUCHA -> stringResource(R.string.sala_estado_escuchando)
                    EstadoEnlace.EN_CURSO -> if (p.hablante) null else stringResource(R.string.sala_estado_escuchando)
                }
                if (estado != null) Text(estado, style = MaterialTheme.typography.labelSmall, color = tenue)
                if (p.pidePalabra) {
                    Text(stringResource(R.string.sala_estado_pide_palabra), style = MaterialTheme.typography.labelSmall, color = VerdeVoz)
                }
                if (p.silenciadoParaMi) {
                    Text(stringResource(R.string.sala_silenciado_para_mi), style = MaterialTheme.typography.labelSmall, color = tenue)
                }
                if (calidad && conVoz) {
                    Text(
                        stringResource(R.string.llamada_calidad, p.bufferMs, (p.ocultadasPorMil + 5) / 10, p.caminos),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f),
                    )
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (conVoz) {
                // Local: nadie se entera de que le he silenciado.
                DropdownMenuItem(
                    text = { Text(stringResource(if (p.silenciadoParaMi) R.string.sala_oir_otra_vez else R.string.sala_silenciar_para_mi)) },
                    leadingIcon = { IconoDecorativo(if (p.silenciadoParaMi) R.drawable.ic_altavoz else R.drawable.ic_silenciado) },
                    onClick = {
                        menu = false
                        enIo { gestor.silenciarParaMi(p.peerId, !p.silenciadoParaMi) }
                    },
                )
            }
            if (verPerfil != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.perfil_ver)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_anadir_persona) },
                    onClick = {
                        menu = false
                        verPerfil()
                    },
                )
            }
            if (conPalabra) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (p.hablante) R.string.sala_quitar_palabra else R.string.sala_dar_palabra)) },
                    leadingIcon = { IconoDecorativo(if (p.hablante) R.drawable.ic_microfono_tachado else R.drawable.ic_microfono) },
                    onClick = {
                        // El menú se cierra con la primera pulsación: no hay segunda.
                        menu = false
                        if (p.hablante) enIo { gestor.quitarPalabra(p.peerId) } else alDarPalabra(p.peerId)
                    },
                )
            }
            if (puedoQuitar) {
                DropdownMenuItem(
                    text = { Text(stringResource(textoQuitar), color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_salir) },
                    onClick = {
                        // El menú se cierra con la primera pulsación: no hay segunda.
                        menu = false
                        enIo { gestor.quitar(p.peerId) }
                    },
                )
            }
        }
    }
}

// ---------------- Lo que engancha el chat del grupo ----------------

/**
 * El teléfono de la cabecera del chat de un grupo (§14.2). Por orden: las
 * llamadas apagadas en Ajustes → su aviso; sin activar en este grupo → el
 * aviso de riesgos; una llamada en marcha en el chat en la que no estoy →
 * unirse a ella; y si no, el diálogo «Empezar».
 */
@Composable
internal fun BotonSalaDeGrupo(
    services: PrivChatServices,
    grupo: GrupoUi,
    mensajes: List<MessageUi>,
    entrar: (String, () -> EntrarSala) -> Unit,
) {
    val context = LocalContext.current
    val etiqueta = stringResource(R.string.sala_empezar_titulo)
    val gid = grupo.groupId
    var empezando by remember(gid) { mutableStateOf(false) }
    // Se lee al pulsar (o al volver del aviso de riesgos), no al pintar.
    val mensajesActuales by rememberUpdatedState(mensajes)
    val seguir: () -> Unit = {
        val ahora = System.currentTimeMillis()
        val dentro = (VistaSala.estado as? EstadoSala.Activa)?.idSala
        // Una tarjeta mía (sin autor) solo vale si salí dejando a alguien
        // dentro: el gestor recuerda a quién preguntar. Si no, no hay a quién
        // y la daría por terminada en el acto. Y una a la que ya quise unirme
        // sin que nadie contestara tampoco (O213): su tarjeta sigue ofreciendo
        // «Unirse», pero este botón ofrece empezar otra.
        val tarjeta = mensajesActuales.lastOrNull { m ->
            m.sala?.let {
                (it.autor != null || (!it.directo && services.salas.puedoVolver(it.idSala))) && it.idSala != dentro && it.activa(ahora) &&
                    !services.salas.sinRespuesta(it.idSala)
            } == true
        }?.sala
        if (tarjeta != null) {
            // A un directo se entra a escuchar a quien lo emite.
            val directoDe = if (tarjeta.directo) tarjeta.autor else null
            entrar(gid) { services.salas.unirse(gid, tarjeta.idSala, listOfNotNull(tarjeta.autor), directoDe, conVideo = tarjeta.conVideo) }
        } else {
            empezando = true
        }
    }
    // «Videollamada» sin el permiso de cámara: a quién timbrar, mientras se pregunta.
    var videoPendiente by remember { mutableStateOf<List<String>?>(null) }
    val pedirCamaraAlEmpezar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val elegidos = videoPendiente
        videoPendiente = null
        if (elegidos != null) entrar(gid) { services.salas.empezar(gid, elegidos, false, conVideo = ok) }
    }
    val trabajando = VistaSala.entrando
    IconButton(
        onClick = { conLlamadasActivas(context, grupo, seguir) },
        enabled = !trabajando,
        modifier = Modifier.semantics { contentDescription = etiqueta },
    ) {
        // El mismo icono que el chat 1:1 (y que el iPhone y el PC).
        androidx.compose.material3.Icon(
            androidx.compose.ui.res.painterResource(R.drawable.ic_telefono), null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = if (trabajando) 0.4f else 1f),
        )
    }
    if (empezando) {
        DialogoEmpezarSala(
            services = services,
            grupo = grupo,
            onCerrar = { empezando = false },
            onEmpezar = { elegidos, directo, video ->
                // El diálogo se cierra con la primera pulsación: no hay segunda.
                empezando = false
                if (video && ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    // Una videollamada enciende mi cámara: se pide antes de empezar. Sin permiso, empieza como llamada de voz.
                    videoPendiente = elegidos
                    pedirCamaraAlEmpezar.launch(android.Manifest.permission.CAMERA)
                } else {
                    entrar(gid) { services.salas.empezar(gid, elegidos, directo, conVideo = video) }
                }
            },
        )
    }
}

/**
 * «Llamada de grupo» (§14.2): llamada de voz o directo («solo hablo yo»), y a
 * quién avisar con timbre. Solo se ofrecen los miembros que han dicho que
 * entienden las salas: a los demás el timbre no les llegaría.
 */
@Composable
private fun DialogoEmpezarSala(
    services: PrivChatServices,
    grupo: GrupoUi,
    onCerrar: () -> Unit,
    onEmpezar: (elegidos: List<String>, directo: Boolean, video: Boolean) -> Unit,
) {
    val tope = GestorSala.MAX_HABLANTES
    var directo by remember { mutableStateOf(false) }
    // «Videollamada» (§14.2): la misma llamada, anunciada como tal y con mi cámara encendida al entrar el primero.
    var video by remember { mutableStateOf(false) }
    // Lo dice la base (las capacidades de cada uno): fuera del hilo que pinta.
    val candidatos by produceState<List<MiembroGrupoUi>?>(null, grupo.groupId, grupo.miembros) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                grupo.miembros.filter { it.nombre != null && it.estado == "activo" && services.engine.entiendeSalas(it.peerId) }
            }.getOrDefault(emptyList())
        }
    }
    var elegidos by remember { mutableStateOf(setOf<String>()) }
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.sala_empezar_titulo)) },
        text = {
            Column {
                Row(Modifier.fillMaxWidth().clickable { directo = false; video = false }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = !directo && !video, onClick = null)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.sala_empezar_voz), style = MaterialTheme.typography.bodyLarge)
                }
                Row(Modifier.fillMaxWidth().clickable { directo = false; video = true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = video, onClick = null)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.sala_empezar_video, GestorSala.MAX_CAMARAS), style = MaterialTheme.typography.bodyLarge)
                }
                Row(Modifier.fillMaxWidth().clickable { directo = true; video = false }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = directo, onClick = null)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.sala_empezar_directo), style = MaterialTheme.typography.bodyLarge)
                }
                val lista = candidatos
                if (!lista.isNullOrEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text(stringResource(R.string.sala_timbre_titulo, tope), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(lista, key = { it.peerId }) { miembro ->
                            val marcado = miembro.peerId in elegidos
                            val cabe = marcado || elegidos.size < tope
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = cabe) {
                                        elegidos = if (marcado) elegidos - miembro.peerId else elegidos + miembro.peerId
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = marcado, onCheckedChange = null, enabled = cabe)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    miembro.nombre.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.sala_timbre_resto),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onEmpezar(elegidos.toList(), directo, video && !directo) }, enabled = !VistaSala.entrando) {
                Text(stringResource(R.string.sala_empezar))
            }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * La tarjeta de una llamada de grupo o de un directo en la lista del chat
 * (§14.3): una línea de sistema, centrada. En marcha y sin estar yo dentro,
 * con su «Unirse» (o «Entrar», a un directo); terminada, con lo que duró;
 * caducada (ni en marcha ni terminada), la línea sola.
 */
@Composable
internal fun TarjetaSala(
    mensaje: MessageUi,
    grupo: GrupoUi,
    servicios: PrivChatServices?,
    entrar: (String, () -> EntrarSala) -> Unit,
) {
    val sala = mensaje.sala ?: return
    val context = LocalContext.current
    // A escuchar un directo se entra sin pedir el micrófono.
    val escuchar = rememberEntrarEnSala(pedirMicro = false)
    val gid = grupo.groupId
    val autor = sala.autor
    val nombreAutor = if (autor == null) "" else grupo.miembros.firstOrNull { it.peerId == autor }?.nombre
        ?: mensaje.remitenteNombre
        ?: TextosMotor.nombreParaPintar(TextosMotor.marcaMiembro(autor), autor)
    val texto = if (sala.directo) {
        "🔴 " + when {
            sala.terminada -> stringResource(R.string.sala_linea_directo_terminado, duracionSala(sala.segundos))
            autor == null -> stringResource(R.string.sala_linea_directo_mia)
            else -> stringResource(R.string.sala_linea_directo, nombreAutor)
        }
    } else if (sala.conVideo) {
        "🎥 " + when {
            sala.terminada -> stringResource(R.string.sala_linea_video_terminada, duracionSala(sala.segundos))
            autor == null -> stringResource(R.string.sala_linea_video_mia)
            else -> stringResource(R.string.sala_linea_video_empezada, nombreAutor)
        }
    } else {
        "📞 " + when {
            sala.terminada -> stringResource(R.string.sala_linea_terminada, duracionSala(sala.segundos))
            autor == null -> stringResource(R.string.sala_linea_mia)
            else -> stringResource(R.string.sala_linea_empezada, nombreAutor)
        }
    }
    val dentro = (VistaSala.estado as? EstadoSala.Activa)?.idSala == sala.idSala
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = texto,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = 5.dp),
        )
        // Sin autor la empecé yo: se ofrece volver solo si salí dejando a
        // alguien dentro (el gestor recuerda a quién preguntar); si no, sería
        // un «Unirse» que no puede salir bien. A un directo mío no se vuelve:
        // al irme yo, se acabó.
        val unible = servicios != null && (autor != null || (!sala.directo && servicios.salas.puedoVolver(sala.idSala)))
        if (servicios != null && unible && !dentro && sala.activa(System.currentTimeMillis())) {
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = {
                    conLlamadasActivas(context, grupo) {
                        if (sala.directo) {
                            escuchar(gid) { servicios.salas.unirse(gid, sala.idSala, listOfNotNull(autor), autor, conVideo = sala.conVideo) }
                        } else {
                            entrar(gid) { servicios.salas.unirse(gid, sala.idSala, listOfNotNull(autor), conVideo = sala.conVideo) }
                        }
                    }
                },
                // Mientras se entra, apagado: pulsarlo cuatro veces no hace cuatro cosas.
                enabled = !VistaSala.entrando,
            ) { Text(stringResource(if (sala.directo) R.string.sala_entrar else R.string.sala_unirse)) }
        }
    }
}

/**
 * La tarjeta del directo de un contacto en su chat (§10): una línea de
 * sistema, centrada, con «Entrar» mientras dure. Si es mío, la línea sola: a
 * un directo propio no se vuelve. **No dice quién más escucha ni cuántos son.**
 */
@Composable
internal fun TarjetaDirectoContacto(mensaje: MessageUi, contacto: ContactUi) {
    val sala = mensaje.sala ?: return
    val servicios = es.secureaudit.privchat.chat.AppServices.current()
    // A escuchar se entra sin pedir el micrófono.
    val escuchar = rememberEntrarEnSala(pedirMicro = false)
    val autor = sala.autor
    val texto = "🔴 " + when {
        sala.terminada -> stringResource(R.string.sala_linea_directo_terminado, duracionSala(sala.segundos))
        autor == null -> stringResource(R.string.sala_linea_directo_mia)
        else -> stringResource(R.string.sala_linea_directo, contacto.name)
    }
    val dentro = (VistaSala.estado as? EstadoSala.Activa)?.idSala == sala.idSala
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = texto,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = 5.dp),
        )
        if (servicios != null && autor != null && !dentro && sala.activa(System.currentTimeMillis())) {
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { escuchar("") { servicios.salas.unirseADirecto(autor, sala.idSala) } },
                // Mientras se entra, apagado: pulsarlo cuatro veces no hace cuatro cosas.
                enabled = !VistaSala.entrando,
            ) { Text(stringResource(R.string.sala_entrar)) }
        }
    }
}

/**
 * «Directo para contactos» (§10, §14.5): a quién se avisa. Solo se ofrecen los
 * contactos con las llamadas activadas en los dos lados que han dicho que
 * entienden las salas. Al abrirse, a los que aún no lo han dicho les sale mi
 * mapa de capacidades, y la lista se rellena sola según contestan.
 */
@Composable
private fun DialogoDirectoContactos(
    services: PrivChatServices,
    contactos: List<ContactUi>,
    onCerrar: () -> Unit,
    onEmpezar: (List<String>) -> Unit,
) {
    val tope = GestorSala.MAX_PERSONAS - 1
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { services.engine.prepararDirectos() } } }
    // Lo dice la base: fuera del hilo que pinta; y se vuelve a mirar con cada refresco del motor.
    val candidatos by produceState<List<ContactUi>?>(null, contactos) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val pueden = services.engine.contactosParaDirecto().toSet()
                contactos.filter { it.peerId in pueden }
            }.getOrDefault(emptyList())
        }
    }
    var elegidos by remember { mutableStateOf(setOf<String>()) }
    val lista = candidatos
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.directo_contactos)) },
        text = {
            Column {
                Text(stringResource(R.string.directo_contactos_aviso), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                if (lista != null && lista.isEmpty()) {
                    Text(
                        stringResource(R.string.directo_contactos_ninguno),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!lista.isNullOrEmpty()) {
                    LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        items(lista, key = { it.peerId }) { c ->
                            val marcado = c.peerId in elegidos
                            // Llegado al tope solo se puede desmarcar.
                            val cabe = marcado || elegidos.size < tope
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = cabe) { elegidos = if (marcado) elegidos - c.peerId else elegidos + c.peerId }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = marcado, onCheckedChange = null, enabled = cabe)
                                Spacer(Modifier.width(10.dp))
                                Text(c.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (lista.size > tope) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.directo_contactos_tope, tope),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            // Solo quien siga pudiendo: alguien pudo apagar las llamadas con el diálogo abierto.
            val quienes = elegidos.filter { id -> lista?.any { it.peerId == id } == true }
            TextButton(onClick = { onEmpezar(quienes) }, enabled = quienes.isNotEmpty() && !VistaSala.entrando) {
                Text(stringResource(R.string.sala_empezar))
            }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text(stringResource(R.string.cancel)) } },
    )
}

// ---------------- Vídeo en la sala (docs/diseno-llamadas-grupo-y-directos.md §7) ----------------

private class TeselaVideoSala(
    val id: String,
    val nombre: String,
    val mia: Boolean,
    val noDisponible: Boolean,
    val pantalla: Boolean = false,
    /** Sin cámara (galería): su avatar, del tamaño de las demás teselas, con el aro si se le oye. */
    val avatar: Boolean = false,
    val hablando: Boolean = false,
    val foto: ByteArray? = null,
    /** «Escuchando», junto al nombre (01-12: quien escucha también tiene tesela). */
    val estado: String? = null,
    /** En vez de imagen, este texto en medio (la tesela «+N escuchando»). */
    val texto: String? = null,
    /** Tiene la cámara encendida pero no está entre las cuatro que recibo (01-12): «Toca para ver su cámara». */
    val sinRecibir: Boolean = false,
    /** No tiene la cámara encendida: el icono de cámara apagada en una esquina. */
    val sinCamara: Boolean = false,
)

/** Qué hace tocar una tesela (01-12-2026). */
internal enum class AlTocarTesela { NADA, VER_CAMARA, AMPLIAR }

/**
 * Tocar una tesela: si tiene la cámara encendida y no la recibo, pedirla (entra en mis cuatro; **nunca enciende la
 * cámara de nadie**); si no, llevarla al escenario o volver al mosaico. Una pantalla compartida también va al escenario
 * (02-12-2026: en la tira no se podía tocar y se veía un trocito); ya en el escenario, tocarla no hace nada (tiene su
 * pellizco y su «Pantalla completa»).
 */
internal fun alTocarTesela(pantalla: Boolean, sinRecibir: Boolean, enElEscenario: Boolean = false): AlTocarTesela = when {
    sinRecibir -> AlTocarTesela.VER_CAMARA
    pantalla && enElEscenario -> AlTocarTesela.NADA
    else -> AlTocarTesela.AMPLIAR
}

/**
 * Qué tesela va al escenario: la que se tocó (fijada); si no, en «Automática», lo compartido; en «Quien habla», lo
 * compartido, quien habla o el primero que no soy yo; en «Mosaico», ninguna. Lo compartido va por delante de cualquier
 * cámara, también de una apagada (02-12-2026).
 */
internal fun teselaDelEscenario(
    ids: List<String>, pantallas: Set<String>, fijada: String?, vista: VistaSalaAndroid, quienHabla: String?, yo: String,
): String? {
    val fijadaViva = fijada?.takeIf { it in ids }
    return when {
        fijadaViva != null -> fijadaViva
        vista == VistaSalaAndroid.MOSAICO -> null
        vista == VistaSalaAndroid.HABLA && ids.size > 1 -> ids.firstOrNull { it in pantallas }
            ?: ids.firstOrNull { it == quienHabla }
            ?: ids.firstOrNull { it != yo }
        else -> ids.firstOrNull { it in pantallas }
    }
}

/**
 * Alguien empieza a compartir su pantalla: lo fijado se suelta para que lo compartido vaya al escenario (02-12-2026: con
 * una cámara apagada tocada antes, la pantalla se quedaba en la tira). En «Mosaico», la pantalla va como una más.
 */
internal fun soltarFijadaAlCompartir(vista: VistaSalaAndroid, antes: Set<String>, ahora: Set<String>): Boolean =
    vista != VistaSalaAndroid.MOSAICO && (ahora - antes).isNotEmpty()

/** Cómo se ve la sala (01-12-2026, como el escritorio): automática, mosaico siempre o quien habla grande. */
internal enum class VistaSalaAndroid { AUTOMATICA, MOSAICO, HABLA }

/**
 * Páginas del mosaico (01-12-2026, el usuario: «si son muchos, como por ejemplo en los teléfonos, se puede pasar en
 * carrusel»): de 2×2, que se pasan con el dedo; con puntos de página. Todas las personas salen.
 */
internal const val TESELAS_POR_PAGINA = 4

internal fun <T> paginasDelMosaicoSala(teselas: List<T>, porPagina: Int = TESELAS_POR_PAGINA): List<List<T>> =
    if (teselas.size <= porPagina) listOf(teselas) else teselas.chunked(porPagina)

/** Lo menos que mide de alto una tesela de la tira de al lado (o debajo) de la grande; con más, la tira se desplaza. */
private const val ALTO_MINIMO_TIRA = 66f

/** Cómo se colocan las tres partes de la cabecera (01-12-2026, el mismo cálculo que el escritorio). */
internal enum class FilasCabeceraSala { UNA, LADOS_Y_CENTRO, CADA_UNA }

internal fun filasCabeceraSala(izquierda: Int, centro: Int, derecha: Int, ancho: Int, hueco: Int): FilasCabeceraSala {
    val lados = izquierda + (if (derecha > 0) hueco + derecha else 0)
    return when {
        lados + (if (centro > 0) hueco + centro else 0) <= ancho -> FilasCabeceraSala.UNA
        lados <= ancho -> FilasCabeceraSala.LADOS_Y_CENTRO
        else -> FilasCabeceraSala.CADA_UNA
    }
}

/**
 * La cabecera de la sala sin que nada se pise: una fila si caben las tres partes; si no, arriba los lados y debajo el
 * centro; si ni los lados caben juntos, cada una en su fila. Con [izquierdaAlCentro] y sin centro, la izquierda centrada.
 */
@Composable
private fun CabeceraSala(
    modifier: Modifier,
    izquierda: @Composable () -> Unit,
    centro: @Composable () -> Unit,
    derecha: @Composable () -> Unit,
    izquierdaAlCentro: Boolean = false,
) {
    androidx.compose.ui.layout.Layout(
        contents = listOf({ Box { izquierda() } }, { Box { centro() } }, { Box { derecha() } }),
        modifier = modifier,
    ) { (mi, mc, md), restricciones ->
        val ancho = restricciones.maxWidth
        val hueco = 12.dp.roundToPx()
        val entreFilas = 4.dp.roundToPx()
        val inf = androidx.compose.ui.unit.Constraints.Infinity
        val wi = mi.firstOrNull()?.maxIntrinsicWidth(inf) ?: 0
        val wc = mc.firstOrNull()?.maxIntrinsicWidth(inf) ?: 0
        val wd = md.firstOrNull()?.maxIntrinsicWidth(inf) ?: 0
        val filas = filasCabeceraSala(wi, wc, wd, ancho, hueco)
        fun medir(m: List<androidx.compose.ui.layout.Measurable>, w: Int) =
            m.firstOrNull()?.measure(androidx.compose.ui.unit.Constraints(maxWidth = w.coerceIn(0, ancho)))
        val pi: androidx.compose.ui.layout.Placeable?
        val pc: androidx.compose.ui.layout.Placeable?
        val pd: androidx.compose.ui.layout.Placeable?
        when (filas) {
            FilasCabeceraSala.UNA -> { pi = medir(mi, wi); pd = medir(md, wd); pc = medir(mc, ancho - wi - wd - 2 * hueco) }
            FilasCabeceraSala.LADOS_Y_CENTRO -> { pd = medir(md, wd); pi = medir(mi, ancho - (pd?.width ?: 0) - hueco); pc = medir(mc, ancho) }
            FilasCabeceraSala.CADA_UNA -> { pi = medir(mi, ancho); pd = medir(md, ancho); pc = medir(mc, ancho) }
        }
        val hi = pi?.height ?: 0
        val hc = if (wc > 0) pc?.height ?: 0 else 0
        val hd = if (wd > 0) pd?.height ?: 0 else 0
        val altoTotal = when (filas) {
            FilasCabeceraSala.UNA -> maxOf(hi, hc, hd)
            FilasCabeceraSala.LADOS_Y_CENTRO -> maxOf(hi, hd) + (if (hc > 0) entreFilas + hc else 0)
            FilasCabeceraSala.CADA_UNA -> hi + (if (hd > 0) entreFilas + hd else 0) + (if (hc > 0) entreFilas + hc else 0)
        }
        layout(ancho, altoTotal) {
            when (filas) {
                FilasCabeceraSala.UNA -> {
                    val anchoI = pi?.width ?: 0
                    val anchoD = pd?.width ?: 0
                    val xi = if (izquierdaAlCentro && wc == 0) ((ancho - anchoI) / 2).coerceAtMost(ancho - anchoD - hueco - anchoI).coerceAtLeast(0) else 0
                    pi?.placeRelative(xi, (altoTotal - hi) / 2)
                    pd?.placeRelative(ancho - anchoD, (altoTotal - hd) / 2)
                    if (pc != null && wc > 0) {
                        val min = anchoI + hueco
                        val max = ancho - anchoD - hueco - pc.width
                        pc.placeRelative(((ancho - pc.width) / 2).coerceIn(min, maxOf(min, max)), (altoTotal - hc) / 2)
                    }
                }
                FilasCabeceraSala.LADOS_Y_CENTRO -> {
                    val fila = maxOf(hi, hd)
                    pi?.placeRelative(0, (fila - hi) / 2)
                    pd?.placeRelative(ancho - pd.width, (fila - hd) / 2)
                    if (pc != null && hc > 0) pc.placeRelative((ancho - pc.width) / 2, fila + entreFilas)
                }
                FilasCabeceraSala.CADA_UNA -> {
                    pi?.placeRelative(0, 0)
                    var y = hi
                    if (pd != null && hd > 0) {
                        pd.placeRelative(ancho - pd.width, y + entreFilas)
                        y += entreFilas + hd
                    }
                    if (pc != null && hc > 0) pc.placeRelative((ancho - pc.width) / 2, y + entreFilas)
                }
            }
        }
    }
}

/**
 * Las cámaras encendidas de la sala: la mía y las de los demás, hasta cuatro
 * en total (§7.1). Una o dos, en una fila; más, en dos. Cada una llena su
 * tesela recortando la imagen, como la videollamada 1:1, con el nombre abajo.
 */
@Composable
private fun RejillaVideoSala(
    services: PrivChatServices,
    e: EstadoSala.Activa,
    tu: String,
    nombre: (String) -> String,
    modifier: Modifier = Modifier,
    /** La videollamada de grupo: también quien habla sin cámara, con su avatar (como el escritorio). */
    galeria: Boolean = false,
    foto: (String) -> ByteArray? = { null },
    /** 01-12-2026: la vista, la tesela ampliada al pulsarla y quien habla (o habló el último). */
    vista: VistaSalaAndroid = VistaSalaAndroid.AUTOMATICA,
    fijada: String? = null,
    alFijar: ((String) -> Unit)? = null,
    quienHabla: String? = null,
    /** Las teselas de la página que se ve: de ellas se querrá recibir el vídeo (dentro del tope de 4). */
    alVerPagina: ((List<String>) -> Unit)? = null,
    /** Tocar una tesela con la cámara encendida que no recibo: pedirla (01-12). */
    alVerCamara: ((String) -> Unit)? = null,
    /** «Pantalla completa» sobre lo compartido del escenario (02-12): el peer_id de quien comparte. */
    alPantallaCompleta: ((String) -> Unit)? = null,
) {
    // Se lee en cada repintado (es barato): guardarlo la primera vez dejaría un nulo para siempre. Sin medios de vídeo,
    // en la galería quedan los avatares.
    val mv = services.salas.mediosVideoActivos() as? es.secureaudit.privchat.MediosVideoSalaAndroid
    if (mv == null && !galeria) return
    // Cada pantalla nueva (alguien enciende su cámara y llega su primer fotograma) cambia esto.
    val version = mv?.version?.collectAsState()?.value ?: 0
    val escuchando = stringResource(R.string.sala_estado_escuchando)
    val teselas = buildList {
        if (e.camara && mv != null) add(TeselaVideoSala(services.engine.peerId, tu, mia = true, noDisponible = false))
        // Yo sin cámara: mi avatar; también si escucho (01-12).
        else if (galeria) add(TeselaVideoSala(services.engine.peerId, tu, mia = false, noDisponible = false, avatar = true, estado = if (e.hablo) null else escuchando))
        // Cámara y pantalla, cada una en su tesela (opción B: alguien puede llevar las dos).
        for (p in e.participantes) {
            val enMosaico = galeria && p.hablante && p.estado != EstadoEnlace.ESCUCHA
            if (p.camara && mv != null && p.camaraSinRecibir) {
                // Su cámara encendida pero fuera de mis cuatro (01-12): su avatar y «Toca para ver su cámara».
                add(TeselaVideoSala(p.peerId, nombre(p.peerId), mia = false, noDisponible = false, avatar = true, hablando = galeria && p.hablando, foto = foto(p.peerId), sinRecibir = true))
            } else if (p.camara && mv != null) {
                add(TeselaVideoSala(p.peerId, nombre(p.peerId), mia = false, noDisponible = p.videoNoDisponible, hablando = galeria && p.hablando, foto = foto(p.peerId)))
            } else if (enMosaico) {
                add(TeselaVideoSala(p.peerId, nombre(p.peerId), mia = false, noDisponible = false, avatar = true, hablando = p.hablando, foto = foto(p.peerId), sinCamara = !p.camara))
            }
            if (p.pantalla && mv != null) add(TeselaVideoSala("pantalla:" + p.peerId, textoPantallaDe(nombre(p.peerId)), mia = false, noDisponible = p.pantallaNoDisponible, pantalla = true))
        }
        // Quien escucha (01-12-2026): con cinco en la llamada y uno sin micrófono se veían cuatro. Detrás de quien habla,
        // con su avatar y «Escuchando». Si no caben, el mosaico va en páginas.
        if (galeria) {
            val oyentes = e.participantes.filter { !it.hablante && !it.camara && !it.pantalla && (it.estado == EstadoEnlace.EN_CURSO || it.estado == EstadoEnlace.ESCUCHA) }
            for (p in oyentes) add(TeselaVideoSala(p.peerId, nombre(p.peerId), mia = false, noDisponible = false, avatar = true, foto = foto(p.peerId), estado = escuchando))
        }
    }
    if (teselas.isEmpty()) return
    // Con una pantalla compartida (bloque 6): ella, grande y entera, arriba a todo el ancho; las cámaras, en una tira
    // debajo, cada una 4:3 (F-E, docs/diseno-vista-llamada.md §3.5). 01-12: también la tesela pulsada (fijada), y en
    // «Quien habla», quien habla; en «Mosaico», la pantalla va como una más.
    val fijadaViva = fijada?.takeIf { id -> teselas.any { it.id == id } }
    val grandeId = teselaDelEscenario(
        teselas.map { it.id }, teselas.filter { it.pantalla }.map { it.id }.toSet(), fijada, vista, quienHabla, services.engine.peerId,
    )
    val grande = teselas.firstOrNull { it.id == grandeId }
    // Pulsar una cámara, un avatar o una pantalla de la tira la lleva al escenario; pulsar la fijada vuelve al mosaico.
    // Una pantalla ya en el escenario, no: tiene su pellizco y «Pantalla completa» (02-12).
    fun pulsar(t: TeselaVideoSala): (() -> Unit)? = when (alTocarTesela(t.pantalla, t.sinRecibir, enElEscenario = t === grande)) {
        AlTocarTesela.NADA -> null
        AlTocarTesela.VER_CAMARA -> alVerCamara?.let { f -> { f(t.id) } }
        AlTocarTesela.AMPLIAR -> alFijar?.let { f -> { f(t.id) } }
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val hueco = 6f
        val anchoMax = maxWidth.value
        val altoMax = maxHeight.value
        if (grande != null) {
            val resto = teselas.filter { it !== grande }
            // Ancha y baja (el teléfono en horizontal): las cámaras al lado, en una columna, como en el escritorio.
            // La grande: lo compartido, entero con todo el sitio; una cámara o un avatar, 4:3 y centrada. Con ella ampliada
            // al pulsarla (01-12), encima, «Mosaico» para volver.
            val laGrande: @Composable (Modifier) -> Unit = { m ->
                Box(m, contentAlignment = Alignment.Center) {
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val tam = if (grande.pantalla) null else mosaicoSala(1, maxWidth.value, maxHeight.value)
                        androidx.compose.runtime.key(grande.id) {
                            TeselaDeVideo(mv, grande, version, if (tam == null) Modifier.fillMaxSize() else Modifier.size(tam.ancho.dp, tam.alto.dp), pulsar(grande))
                        }
                    }
                    // Encima, a la derecha: «Pantalla completa» con lo compartido (02-12, como el iPhone y el escritorio) y,
                    // con una tesela fijada, «Mosaico» para volver.
                    val completa = grande.pantalla && alPantallaCompleta != null
                    val mosaico = grande.id == fijadaViva && alFijar != null
                    if (completa || mosaico) {
                        Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (completa) {
                                Text(
                                    "⛶  " + stringResource(R.string.sala_pantalla_completa), style = MaterialTheme.typography.labelLarge, color = Color.White,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.6f))
                                        .clickable { alPantallaCompleta?.invoke(grande.id.removePrefix("pantalla:")) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp).testTag("pantalla-completa"),
                                )
                            }
                            if (mosaico) {
                                Text(
                                    "▦  " + stringResource(R.string.sala_vista_mosaico), style = MaterialTheme.typography.labelLarge, color = Color.White,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.6f))
                                        .clickable { alFijar?.invoke(grande.id) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp).testTag("volver-mosaico"),
                                )
                            }
                        }
                    }
                }
            }
            // Ancha y baja (el teléfono en horizontal): las demás al lado, en una columna, como en el escritorio. Con lo
            // compartido, como estaba (más del doble de ancho que de alto); con una cámara grande, ya desde 1,3.
            if (resto.isNotEmpty() && anchoMax > altoMax * (if (grande.pantalla) 2.2f else 1.3f)) {
                // Con muchas (todas las personas salen), cada una de un mínimo legible y la columna se desplaza (01-12).
                val alto = maxOf(minOf((altoMax - hueco * (resto.size - 1)) / resto.size, anchoMax * 0.25f * 3f / 4f), ALTO_MINIMO_TIRA)
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(hueco.dp)) {
                    laGrande(Modifier.weight(1f).fillMaxHeight())
                    Column(
                        Modifier.fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(hueco.dp, Alignment.CenterVertically),
                    ) {
                        resto.forEach { t -> androidx.compose.runtime.key(t.id) { TeselaDeVideo(mv, t, version, Modifier.size((alto * 4f / 3f).dp, alto.dp), pulsar(t)) } }
                    }
                }
                return@BoxWithConstraints
            }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(hueco.dp)) {
                laGrande(Modifier.weight(1f).fillMaxWidth())
                if (resto.isNotEmpty()) {
                    val tira = (altoMax * 0.25f).coerceIn(90f, 160f)
                    val ancho = maxOf(minOf(tira * 4f / 3f, (anchoMax - hueco * (resto.size - 1)) / resto.size), ALTO_MINIMO_TIRA * 4f / 3f)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(hueco.dp, Alignment.CenterHorizontally),
                    ) {
                        resto.forEach { t -> androidx.compose.runtime.key(t.id) { TeselaDeVideo(mv, t, version, Modifier.size(ancho.dp, (ancho * 3f / 4f).dp), pulsar(t)) } }
                    }
                }
            }
            return@BoxWithConstraints
        }
        // 1:1 (F-E, como §3.1): el otro, lo más grande que quepa en 4:3; yo, en un recuadro flotante en una esquina.
        val mia = teselas.firstOrNull { it.mia }
        if (vista != VistaSalaAndroid.MOSAICO && teselas.size == 2 && mia != null) {
            val otro = teselas.first { it !== mia }
            val m = mosaicoSala(1, maxWidth.value, maxHeight.value)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                androidx.compose.runtime.key(otro.id) { TeselaDeVideo(mv, otro, version, Modifier.size(m.ancho.dp, m.alto.dp), pulsar(otro)) }
            }
            RecuadroFlotante(maxWidth.value, maxHeight.value) { androidx.compose.runtime.key(mia.id) { TeselaDeVideo(mv, mia, version, Modifier.fillMaxSize()) } }
            return@BoxWithConstraints
        }
        // El mosaico (F-E, §3.1): las columnas que den la tesela más grande; cada una 4:3; la última fila, centrada. Con
        // más de cuatro (01-12), en páginas de 2×2 que se pasan con el dedo, con sus puntos; todas del mismo tamaño.
        val paginas = paginasDelMosaicoSala(teselas)
        val pintar: @Composable (List<TeselaVideoSala>, MosaicoSala) -> Unit = { pagina, m ->
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(hueco.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                pagina.chunked(m.columnas).forEach { fila ->
                    Row(horizontalArrangement = Arrangement.spacedBy(hueco.dp, Alignment.CenterHorizontally)) {
                        fila.forEach { t -> androidx.compose.runtime.key(t.id) { TeselaDeVideo(mv, t, version, Modifier.size(m.ancho.dp, m.alto.dp), pulsar(t)) } }
                    }
                }
            }
        }
        if (paginas.size == 1) {
            LaunchedEffect(teselas.map { it.id }) { alVerPagina?.invoke(teselas.map { it.id }) }
            pintar(teselas, mosaicoSala(teselas.size, maxWidth.value, maxHeight.value, hueco))
            return@BoxWithConstraints
        }
        val pager = androidx.compose.foundation.pager.rememberPagerState { paginas.size }
        val visible = paginas.getOrNull(pager.currentPage) ?: paginas.last()
        LaunchedEffect(visible.map { it.id }) { alVerPagina?.invoke(visible.map { it.id }) }
        val altoPuntos = 22f
        val m = mosaicoSala(TESELAS_POR_PAGINA, maxWidth.value, maxHeight.value - altoPuntos, hueco)
        Column(Modifier.fillMaxSize()) {
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().testTag("paginas-sala")) { p -> pintar(paginas[p], m) }
            Row(
                Modifier.fillMaxWidth().height(altoPuntos.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (i in paginas.indices) {
                    Box(Modifier.size(if (i == pager.currentPage) 9.dp else 7.dp).clip(CircleShape).background(Color.White.copy(alpha = if (i == pager.currentPage) 0.95f else 0.4f)))
                }
            }
        }
    }
}

/** El mosaico de §3.1 (el mismo cálculo que el escritorio): el número de columnas que da la tesela 4:3 más grande. */
internal class MosaicoSala(val columnas: Int, val ancho: Float, val alto: Float)

internal fun mosaicoSala(n: Int, ancho: Float, alto: Float, hueco: Float = 6f): MosaicoSala {
    var mejor = MosaicoSala(1, 0f, 0f)
    for (c in 1..maxOf(1, n)) {
        val f = (n + c - 1) / c
        val w = minOf((ancho - hueco * (c - 1)) / c, (alto - hueco * (f - 1)) / f * 4f / 3f)
        if (w > mejor.ancho) mejor = MosaicoSala(c, w, w * 3f / 4f)
    }
    return mejor
}

/** Mi tesela en un 1:1 (F-E): un 30 % del ancho (de 96 a 180 dp), 4:3, en una esquina; se arrastra a otra. */
@Composable
private fun RecuadroFlotante(anchoArea: Float, altoArea: Float, contenido: @Composable () -> Unit) {
    val ancho = (anchoArea * 0.3f).coerceIn(96f, 180f)
    val alto = ancho * 3f / 4f
    val margen = 10f
    var esquina by remember { mutableStateOf(3) }
    var arrastre by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val x = if (esquina % 2 == 0) margen else anchoArea - ancho - margen
    val y = if (esquina < 2) margen else altoArea - alto - margen
    Box(
        Modifier
            .offset { androidx.compose.ui.unit.IntOffset((x.dp.toPx() + arrastre.x).toInt(), (y.dp.toPx() + arrastre.y).toInt()) }
            .size(ancho.dp, alto.dp)
            .border(1.5.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .pointerInput(anchoArea, altoArea) {
                detectDragGestures(
                    onDragEnd = {
                        val cx = x.dp.toPx() + arrastre.x + ancho.dp.toPx() / 2
                        val cy = y.dp.toPx() + arrastre.y + alto.dp.toPx() / 2
                        esquina = (if (cy > altoArea.dp.toPx() / 2) 2 else 0) + (if (cx > anchoArea.dp.toPx() / 2) 1 else 0)
                        arrastre = androidx.compose.ui.geometry.Offset.Zero
                    },
                    onDragCancel = { arrastre = androidx.compose.ui.geometry.Offset.Zero },
                ) { cambio, d ->
                    cambio.consume()
                    arrastre += d
                }
            },
    ) { contenido() }
}

/**
 * En horizontal, con alguien compartiendo (F-E, §3.5): lo compartido a toda la pantalla, con pellizco; las cámaras,
 * ocultas hasta que se piden; «Ver la llamada» vuelve a la sala (hasta que se gire otra vez).
 */
@Composable
private fun PantallaCompartidaApaisada(services: PrivChatServices, e: EstadoSala.Activa, nombre: (String) -> String, de: String? = null, alVerLlamada: () -> Unit) {
    val mv = services.salas.mediosVideoActivos() as? es.secureaudit.privchat.MediosVideoSalaAndroid ?: return
    val version by mv.version.collectAsState()
    // La de quien se pidió con «Pantalla completa» (02-12); si no, la primera.
    val quien = e.participantes.firstOrNull { it.pantalla && it.peerId == de } ?: e.participantes.firstOrNull { it.pantalla } ?: return
    var camaras by remember(e.idSala) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        TeselaDeVideo(
            mv, TeselaVideoSala("pantalla:" + quien.peerId, textoPantallaDe(nombre(quien.peerId)), mia = false, noDisponible = quien.pantallaNoDisponible, pantalla = true),
            version, Modifier.fillMaxSize(),
        )
        if (camaras) {
            // Debajo de los botones de arriba, sin pisarlos; las que quepan (4:3).
            Column(Modifier.align(Alignment.BottomEnd).padding(top = 64.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (e.camara) TeselaDeVideo(mv, TeselaVideoSala(services.engine.peerId, stringResource(R.string.sala_tu), mia = true, noDisponible = false), version, Modifier.size(136.dp, 102.dp))
                e.participantes.filter { it.camara }.take(3).forEach { p ->
                    androidx.compose.runtime.key(p.peerId) { TeselaDeVideo(mv, TeselaVideoSala(p.peerId, nombre(p.peerId), mia = false, noDisponible = p.videoNoDisponible), version, Modifier.size(136.dp, 102.dp)) }
                }
            }
        }
        Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((texto, accion) in listOf(
                stringResource(if (camaras) R.string.sala_ocultar_camaras else R.string.sala_mostrar_camaras) to { camaras = !camaras },
                stringResource(R.string.sala_ver_llamada) to alVerLlamada,
            )) {
                Text(
                    texto, style = MaterialTheme.typography.labelLarge, color = Color.White,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.6f)).clickable { accion() }.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun TeselaDeVideo(
    mv: es.secureaudit.privchat.MediosVideoSalaAndroid?,
    t: TeselaVideoSala,
    version: Int,
    modifier: Modifier,
    /** Pulsarla (01-12): ampliarla o volver al mosaico. Va encima de todo, también de la vista previa de la cámara. */
    alPulsar: (() -> Unit)? = null,
) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.45f))
            .then(if (t.hablando) Modifier.border(3.dp, VerdeVoz, RoundedCornerShape(14.dp)) else Modifier)
            .testTag("tesela:" + t.id),
        contentAlignment = Alignment.Center,
    ) {
        when {
            // «+N escuchando» (01-12).
            t.texto != null -> Text(
                t.texto, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f),
                textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 10.dp),
            )
            // Sin cámara (galería): su avatar, a la medida de la tesela.
            // Por encima de la franja del nombre (01-12: en una tesela pequeña, «Toca para ver su cámara» pisaba el nombre).
            t.avatar -> androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = if (t.nombre.isNotEmpty()) 28.dp else 0.dp), contentAlignment = Alignment.Center) {
                val lado = minOf(maxWidth, maxHeight) * (if (t.sinRecibir) 0.35f else 0.45f)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PeerAvatar(t.id, t.nombre, size = lado, foto = t.foto)
                    // La tiene encendida y no la recibo (01-12): tocar la pide.
                    if (t.sinRecibir) {
                        Text(
                            stringResource(R.string.sala_toca_ver_camara), style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.9f), textAlign = TextAlign.Center, maxLines = 2,
                            modifier = Modifier.padding(top = 6.dp, start = 8.dp, end = 8.dp),
                        )
                    }
                }
                // Sin cámara: el icono de cámara apagada, arriba a la derecha (01-12).
                if (t.sinCamara) {
                    Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                        IconoDecorativo(R.drawable.ic_video_tachado, tam = 16.dp, tinte = Color.White.copy(alpha = 0.7f))
                    }
                }
            }
            mv == null -> {}
            t.mia -> {
                // Yo: la vista previa de la cámara, como en la videollamada 1:1.
                val mia = remember { arrayOfNulls<androidx.camera.core.Preview.SurfaceProvider>(1) }
                androidx.compose.ui.viewinterop.AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        androidx.camera.view.PreviewView(ctx).apply {
                            implementationMode = androidx.camera.view.PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = androidx.camera.view.PreviewView.ScaleType.FILL_CENTER
                            mia[0] = surfaceProvider
                            mv.camara.vistaPrevia = surfaceProvider
                        }
                    },
                )
                // Al cambiar de sitio (del recuadro del 1:1 al mosaico, F-E) la nueva se pone antes de que esta se vaya:
                // esta solo se quita si sigue siendo la puesta (si no, dejaba la nueva en negro).
                androidx.compose.runtime.DisposableEffect(mv) {
                    onDispose { runCatching { if (mv.camara.vistaPrevia === mia[0]) mv.camara.vistaPrevia = null } }
                }
            }
            // Este aparato no puede abrir otro descodificador: se dice, y la llamada sigue.
            t.noDisponible -> Text(
                stringResource(R.string.sala_camara_no_disponible),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.75f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 10.dp),
            )
            else -> {
                val pantalla = remember(version, t.id) { if (t.pantalla) mv.pantallaCompartida(t.id.removePrefix("pantalla:")) else mv.pantalla(t.id) }
                if (pantalla != null) {
                    androidx.compose.runtime.key(pantalla) {
                        if (pantalla.esPantalla) ImagenDePantallaCompartida(pantalla) else ImagenDeSala(pantalla) { EsperandoSuImagen(t) }
                    }
                } else if (!t.pantalla) {
                    // Aún no ha llegado nada suyo (02-12: la tesela salía en negro, sin nada).
                    EsperandoSuImagen(t)
                }
            }
        }
        if (t.nombre.isNotEmpty()) {
            Text(
                if (t.estado != null) "${t.nombre} · ${t.estado}" else t.nombre,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                    .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.5f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (alPulsar != null) Box(Modifier.matchParentSize().clickable { alPulsar() })
    }
}

/** La imagen de alguien, enderezada según el giro de su cámara y recortada para llenar la tesela. */
@Composable
private fun ImagenDeSala(p: es.secureaudit.privchat.PantallaVideoSala, mientrasNoHayImagen: @Composable () -> Unit = {}) {
    var giro by remember(p) { mutableStateOf(p.giro) }
    // Hasta que la superficie nueva pinta su primer fotograma (al entrar, o tras girar, que la rehace) (02-12).
    var conImagen by remember(p) { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(p) {
        p.alGiro = { giro = it }
        onDispose { p.alGiro = null }
    }
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize().then(Modifier.clip(androidx.compose.ui.graphics.RectangleShape)), contentAlignment = Alignment.Center,
    ) {
        // Llega en 4:3 y de lado según el giro: se le da el tamaño que, ya girada, cubre la tesela.
        val girada = giro % 180 != 0
        val anchoCubrir = if (girada) maxHeight else maxWidth
        val altoCubrir = if (girada) maxWidth else maxHeight
        val ancho = maxOf(anchoCubrir, altoCubrir * 4f / 3f)
        val alto = ancho * 3f / 4f
        androidx.compose.ui.viewinterop.AndroidView(
            modifier = Modifier.requiredSize(ancho, alto).then(Modifier.rotate(giro.toFloat())),
            factory = { ctx ->
                android.view.TextureView(ctx).apply {
                    surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                            p.superficie(android.view.Surface(st))
                        }
                        override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                            p.superficie(null)
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {
                            if (!conImagen) conImagen = true
                        }
                    }
                }
            },
        )
    }
    if (!conImagen) mientrasNoHayImagen()
}

/** Una cámara que recibo y de la que aún no hay imagen (02-12): su avatar y «Esperando su imagen…», sin pisar el nombre. */
@Composable
private fun EsperandoSuImagen(t: TeselaVideoSala) {
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize().background(Color(0xFF12183A)).padding(bottom = if (t.nombre.isNotEmpty()) 28.dp else 0.dp).testTag("llegando:" + t.id),
        contentAlignment = Alignment.Center,
    ) {
        val lado = minOf(maxWidth, maxHeight) * 0.35f
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PeerAvatar(t.id, t.nombre, size = lado, foto = t.foto)
            Text(
                stringResource(R.string.sala_camara_llegando), style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, maxLines = 2,
                modifier = Modifier.padding(top = 6.dp, start = 8.dp, end = 8.dp),
            )
        }
    }
}
/** «Pantalla de Ana» (bloque 6). */
@Composable
private fun textoPantallaDe(nombre: String): String = stringResource(R.string.sala_pantalla_de, nombre)

/**
 * Una pantalla compartida (bloque 6): **entera**, con bandas si hace falta (nunca recortada a 4:3: se perderían los
 * lados), y con dos dedos se acerca y se mueve.
 */
@Composable
private fun ImagenDePantallaCompartida(p: es.secureaudit.privchat.PantallaVideoSala) {
    val tam by p.tamano.collectAsState()
    // 04-12 (negro al ampliar): hasta que la superficie nueva pinta, la última imagen que se vio de esta pantalla.
    var conImagen by remember(p) { mutableStateOf(false) }
    val previa = remember(p) { p.ultimaImagen }
    var escala by remember(p) { mutableStateOf(1f) }
    var desplazado by remember(p) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val gesto = androidx.compose.foundation.gestures.rememberTransformableState { zoom, mover, _ ->
        escala = (escala * zoom).coerceIn(1f, 5f)
        desplazado = if (escala == 1f) androidx.compose.ui.geometry.Offset.Zero else desplazado + mover
    }
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize().clip(androidx.compose.ui.graphics.RectangleShape).transformable(gesto),
        contentAlignment = Alignment.Center,
    ) {
        // Hasta que el descodificador diga su tamaño, 16:9 (lo normal de una pantalla).
        val (w, h) = tam ?: (16 to 9)
        val proporcion = w.toFloat() / h.toFloat()
        val ancho = if (maxWidth / maxHeight > proporcion) maxHeight * proporcion else maxWidth
        val alto = ancho / proporcion
        androidx.compose.ui.viewinterop.AndroidView(
            modifier = Modifier.requiredSize(ancho, alto).then(
                Modifier.graphicsLayer {
                    scaleX = escala
                    scaleY = escala
                    translationX = desplazado.x
                    translationY = desplazado.y
                },
            ),
            factory = { ctx ->
                android.view.TextureView(ctx).apply {
                    // Al ampliar o volver, el descodificador pasa de la superficie vieja a esta sin rehacerse (04-12).
                    var mia: android.view.Surface? = null
                    var guardadaEn = 0L
                    surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                            p.superficiePantalla(android.view.Surface(st).also { mia = it })
                        }
                        override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                            val s = mia ?: return true
                            mia = null
                            return p.quitarSuperficiePantalla(st, s)
                        }
                        override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {
                            if (!conImagen) conImagen = true
                            // Lo que se ve, guardado (como mucho cinco veces por segundo) para la tesela siguiente.
                            val ahora = android.os.SystemClock.uptimeMillis()
                            if (ahora - guardadaEn >= 200L) {
                                guardadaEn = ahora
                                p.guardarImagen(this@apply)
                            }
                        }
                    }
                }
            },
        )
        if (!conImagen && previa != null) {
            androidx.compose.foundation.Image(
                previa.asImageBitmap(), null,
                Modifier.requiredSize(ancho, alto).then(
                    Modifier.graphicsLayer {
                        scaleX = escala
                        scaleY = escala
                        translationX = desplazado.x
                        translationY = desplazado.y
                    },
                ),
                contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
            )
        }
    }
}

// ---------------- Escribir en el chat sin salir de la llamada (29-11-2026) ----------------

/**
 * El chat en el que se escribe durante la sala [e]: el del grupo; en un directo para contactos, el 1:1 con quien emite
 * (no hay grupo). Quien emite un directo para contactos no tiene uno solo: null (se recoge la sala y elige él).
 */
internal fun chatDeLaSala(e: EstadoSala.Activa): String? = when {
    e.clase != ClaseSala.DIRECTO_CONTACTOS -> e.groupId.takeIf { it.isNotEmpty() }
    e.soyEmisor -> null
    else -> e.emisor
}

/**
 * Toda la app, con la barra de la sala recogida encima cuando la hay: la barra ocupa su sitio y la app baja (no la
 * tapa). Va por fuera de `ReadyApp`. Con la app bloqueada nada de esto se compone (está la pantalla del PIN): ni barra
 * ni nombres.
 */
@Composable
fun ConBarraDeSala(services: PrivChatServices, contenido: @Composable () -> Unit) {
    val e = VistaSala.estado as? EstadoSala.Activa
    // También la llamada 1:1 recogida para escribir en su chat (01-12, VistaLlamada en LlamadaUi.kt).
    val llamada = (VistaLlamada.estado as? es.secureaudit.privchat.llamada.EstadoLlamada.EnCurso)?.takeIf { VistaLlamada.minimizada }
    val barra = (e != null && VistaSala.minimizada) || llamada != null
    // La barra es oscura con cualquier tema: mientras está, los iconos de la barra de estado van en claro (con el tema
    // claro salían oscuros sobre oscuro). Al quitarla vuelven a como estaban.
    val vista = androidx.compose.ui.platform.LocalView.current
    if (barra) {
        DisposableEffect(vista) {
            var c: Context? = vista.context
            while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
            val control = (c as? android.app.Activity)?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, vista) }
            val antes = control?.isAppearanceLightStatusBars
            control?.isAppearanceLightStatusBars = false
            onDispose { if (antes != null) control.isAppearanceLightStatusBars = antes }
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (llamada != null) BarraLlamada(services, llamada)
        else if (barra && e != null) BarraSala(services, e)
        Box(
            Modifier.fillMaxWidth().then(Modifier.weight(1f)).then(
                // El margen de la barra de estado ya lo ha puesto la barra de la sala.
                if (barra) Modifier.consumeWindowInsets(androidx.compose.foundation.layout.WindowInsets.statusBars) else Modifier,
            ),
        ) { contenido() }
    }
}

/**
 * La sala recogida: de qué llamada es y cuántos hay, el micrófono, colgar y «Volver» (también se vuelve tocándola). El
 * vídeo no se ve aquí; la cámara propia sigue como estuviera, y si está encendida lo dice su icono.
 */
@Composable
private fun BarraSala(services: PrivChatServices, e: EstadoSala.Activa) {
    val g = services.salas
    val st by services.engine.state.collectAsState()
    val scope = rememberCoroutineScope()
    val grupo = st.grupos.firstOrNull { it.groupId == e.groupId }
    // «Colgar» pulsado: se apaga hasta que la sala se cierre (cuatro pulsaciones, una salida).
    var saliendo by remember(e.idSala) { mutableStateOf(false) }
    val volver = { VistaSala.minimizada = false }
    val titulo = when {
        e.clase == ClaseSala.LLAMADA -> stringResource(R.string.sala_barra_llamada, grupo?.nombre.orEmpty())
        e.soyEmisor -> stringResource(R.string.directo_titulo)
        else -> stringResource(R.string.sala_linea_directo, e.emisor?.let { nombreEnGrupo(grupo, st.contacts, it) }.orEmpty())
    }
    val dentro = 1 + e.participantes.count { it.estado == EstadoEnlace.EN_CURSO || it.estado == EstadoEnlace.ESCUCHA }
    val blanco = Color.White
    Row(
        Modifier.fillMaxWidth()
            .background(FondoLlamada)
            .clickable(onClick = volver)
            .then(Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars))
            .height(56.dp)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (e.clase == ClaseSala.LLAMADA) VerdeVoz else RojoColgar))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(titulo, style = MaterialTheme.typography.bodyMedium, color = blanco, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.sala_contador, dentro) + " · " + cronometro(e.desdeMs),
                style = MaterialTheme.typography.labelSmall, color = blanco.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        // Mi cámara sigue encendida con la llamada recogida (se sigue mandando vídeo): la barra lo dice.
        if (e.camara) {
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(R.drawable.ic_video),
                contentDescription = stringResource(R.string.llamada_camara), tint = blanco.copy(alpha = 0.85f),
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        if (e.hablo) {
            IconButton(onClick = { scope.launch(Dispatchers.IO) { runCatching { g.silenciar(!e.silenciado) } } }) {
                androidx.compose.material3.Icon(
                    androidx.compose.ui.res.painterResource(if (e.silenciado) R.drawable.ic_microfono_tachado else R.drawable.ic_microfono),
                    contentDescription = stringResource(R.string.llamada_silenciar), tint = blanco, modifier = Modifier.size(22.dp),
                )
            }
        }
        IconButton(
            enabled = !saliendo,
            onClick = {
                // Quien emite un directo lo termina para todos: eso se pregunta, y la pregunta está en su pantalla.
                if (e.soyEmisor && !e.esperando) {
                    volver()
                } else if (!saliendo) {
                    saliendo = true
                    scope.launch(Dispatchers.IO) { runCatching { g.salir() } }
                }
            },
        ) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(RojoColgar), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(
                    androidx.compose.ui.res.painterResource(R.drawable.ic_telefono),
                    contentDescription = stringResource(if (e.soyEmisor) R.string.directo_terminar else R.string.sala_salir),
                    tint = blanco, modifier = Modifier.size(18.dp).rotate(135f),
                )
            }
        }
        TextButton(onClick = volver) { Text(stringResource(R.string.sala_volver), color = blanco, maxLines = 1) }
    }
}
