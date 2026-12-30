package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import es.secureaudit.p2pmsg.protocol.TextPayload
import es.secureaudit.privchat.R
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import es.secureaudit.p2pmsg.protocol.Grupo
import es.secureaudit.privchat.chat.mensajeAdjuntoProvisional
import es.secureaudit.privchat.chat.CosteNotaVoz
import es.secureaudit.privchat.Multimedia
import es.secureaudit.privchat.GrabadoraVoz
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.GrupoUi
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.chat.MiembroGrupoUi
import es.secureaudit.privchat.chat.fusionarOptimistas
import es.secureaudit.privchat.chat.mensajePropioProvisional
import es.secureaudit.privchat.chat.nuevoIdDeMensaje
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * El chat de un grupo. Texto y, desde la fase 1 de las llamadas en grupo
 * (docs/diseno-llamadas-grupo-y-directos.md §8), **notas de voz**, que son
 * también la voz a pulsar. El resto de adjuntos sigue saliendo por la
 * conversación privada (docs/diseno-grupos.md §5): así el coste del abanico
 * no se multiplica con el multimedia.
 *
 * Lo que esta pantalla enseña y el 1:1 no: el autor sobre cada burbuja
 * entrante (nombre local, nunca uno que viaje por el cable) y el
 * «entregado a n/m» de las propias — estado local calculado con los ACK de
 * siempre, no un recibo de lectura.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GrupoChatScreen(
    grupo: GrupoUi,
    messages: List<MessageUi>,
    /** La traduccion de los chats (docs/diseno-traduccion-chats.md §7); null = no se ofrece. */
    traduccion: es.secureaudit.p2pmsg.traduccion.ServicioTraduccion? = null,
    snackbarHostState: SnackbarHostState,
    /**
     * Texto, cita, las menciones detectadas en el texto (1.19.0), el id con el
     * que ya se pinto la burbuja provisional y que hacer si el motor no lo
     * acepta (fallo 114).
     */
    onSend: (String, String?, List<TextPayload.Mencion>, String, () -> Unit) -> Unit,
    onBack: () -> Unit,
    onAceptar: () -> Unit,
    onRechazar: () -> Unit,
    onSalir: () -> Unit,
    onBorrarGrupo: () -> Unit,
    onRenombrar: (String) -> Unit,
    onSetEphemeral: (Int?) -> Unit,
    onExpulsar: (String) -> Unit,
    onAnadirMiembros: (List<String>) -> Unit,
    /** La foto del grupo (1.13.0), solo para el admin. */
    onFotoGrupoGaleria: () -> Unit = {},
    onFotoGrupoCamara: () -> Unit = {},
    onQuitarFotoGrupo: () -> Unit = {},
    /** Contactos que aún no están en el grupo, para añadir (solo admin). */
    contactosElegibles: List<ContactUi>,
    onDeleteMessage: (MessageUi) -> Unit,
    onClearConversation: () -> Unit,
    onReenviarCopia: (parentId: String, peerId: String) -> Unit,
    /** Los contactos, para reenviar un mensaje del grupo a un chat 1:1. */
    otherContacts: List<ContactUi> = emptyList(),
    /** Reenvia un mensaje (texto) al contacto elegido, como en el 1:1. */
    onForward: (MessageUi, String) -> Unit = { _, _ -> },
    onOpenLink: (String) -> Unit,
    /** Cambia el fondo de ESTE chat (token de FondosChat, o null = ninguno). */
    onSetFondo: (String?) -> Unit = {},
    /** Lo que quedo a medio escribir la ultima vez, o cadena vacia. */
    borradorInicial: String = "",
    /** Guarda el borrador al salir. Local: no viaja nada. */
    onGuardarBorrador: (String) -> Unit = {},
    /** Reacciona a un mensaje del grupo. Cuesta lo mismo que un mensaje. */
    onReaccionar: (msgId: String, emoji: String) -> Unit = { _, _ -> },
    /** Responder en privado (1.14.0): al 1:1 con el autor del mensaje. */
    onResponderEnPrivado: (MessageUi) -> Unit = {},
    /** Lote B (1.15.0): editar, eliminar para todos, encuestas y solo lectura. */
    onEditar: (MessageUi, String, List<TextPayload.Mencion>) -> Unit = { _, _, _ -> },
    onEliminarParaTodos: (MessageUi) -> Unit = {},
    onCrearEncuesta: (pregunta: String, opciones: List<String>, multiple: Boolean) -> Unit = { _, _, _ -> },
    onVotar: (encuestaId: String, indices: List<Int>) -> Unit = { _, _ -> },
    onSoloLectura: (peerId: String, soloLectura: Boolean) -> Unit = { _, _ -> },
    /** 1.19.0 (docs/diseno-grupos-moderacion.md): moderadores, sus peticiones al admin y los permisos. */
    onModerador: (peerId: String, esModerador: Boolean) -> Unit = { _, _ -> },
    onPedirExpulsion: (peerId: String) -> Unit = {},
    onPedirSoloLectura: (peerId: String, soloLectura: Boolean) -> Unit = { _, _ -> },
    onPermisos: (Int) -> Unit = {},
    /** 1.21.0: cerrar una encuesta y proponer miembros siendo moderador. */
    onCerrarEncuesta: (String) -> Unit = {},
    onProponerMiembros: (List<String>) -> Unit = {},
    /** Lote A (1.14.0), local: fijar, pendiente, recordatorio y la nota privada. */
    onFijarMensaje: (MessageUi, Boolean) -> Unit = { _, _ -> },
    onPendiente: (MessageUi, Boolean) -> Unit = { _, _ -> },
    onRecordar: (MessageUi, Double?) -> Unit = { _, _ -> },
    nota: String = "",
    onNota: (String) -> Unit = {},
    /** O115 (§19.9): (consulta, id del mensaje): abrir buscando, en ese mensaje. */
    busquedaAlEntrar: Pair<String, String>? = null,
    /** O113 (§19.7): abrir el perfil de un miembro que es contacto mío; null = no se ofrece. */
    onAbrirPerfilMiembro: ((String) -> Unit)? = null,
    /** Los peer_id de mis contactos, para saber qué miembros tienen perfil que abrir. */
    contactosIds: Set<String> = emptySet(),
    /**
     * La nota de voz de grupo (docs/diseno-llamadas-grupo-y-directos.md §8 y
     * §14.9): nombre, datos, duración en ms y el id de la burbuja provisional
     * que ya está pintada. null = no se ofrece el micrófono.
     */
    onSendVoiceNote: ((nombre: String, datos: ByteArray, duracionMs: Int, id: String) -> Unit)? = null,
    /** Lo que costaría mandar una nota de esos bytes. Toca la base: se llama fuera del hilo que pinta. */
    costeNotaVoz: (bytes: Int) -> CosteNotaVoz? = { null },
    /** Descifra un adjunto a memoria, para oír las notas del grupo. */
    cargarAdjunto: suspend (String) -> ByteArray? = { null },
    /** El interruptor «Voz distorsionada» de este grupo (local). */
    onVozDistorsionada: (Boolean) -> Unit = {},
    /**
     * Las llamadas de grupo (docs/diseno-llamadas-grupo-y-directos.md §14): el
     * teléfono de la cabecera, la tarjeta de la lista y el interruptor del
     * perfil, que están en SalaScreen.kt. null = no se ofrecen.
     */
    servicios: es.secureaudit.privchat.chat.PrivChatServices? = null,
) {
    // «Empezar» y «Unirse» piden antes el micrófono. Se recuerda aquí arriba y
    // no en cada tarjeta: una fila que sale de la lista perdería la respuesta.
    val entrarEnSala = rememberEntrarEnSala()
    // Fallo 114: la burbuja propia en el mismo fotograma que el gesto, como en el 1:1.
    val optimistas = remember(grupo.groupId) { mutableStateListOf<MessageUi>() }
    // Las provisionales de las notas de voz viven en [EnviosProvisionales],
    // como en el 1:1: llevan su «Reintentar» y su «Borrar» si el envío falla.
    val provisionalesVoz = remember(grupo.groupId) { EnviosProvisionales.de(grupo.groupId) }
    val guardados = messages
    @Suppress("NAME_SHADOWING")
    val messages: List<MessageUi> = remember(guardados, optimistas.toList(), provisionalesVoz.toList()) {
        fusionarOptimistas(guardados, optimistas + provisionalesVoz)
    }
    LaunchedEffect(guardados) {
        if (optimistas.isNotEmpty() || provisionalesVoz.isNotEmpty()) {
            val ids = guardados.mapTo(HashSet()) { it.id }
            optimistas.removeAll { it.id in ids }
            EnviosProvisionales.confirmadas(grupo.groupId, ids)
        }
    }
    // Las notas de voz del grupo se oyen aquí, y las seguidas suenan una
    // detrás de otra (§14.9), como en el 1:1: al acabar una, si el mensaje
    // siguiente también es audio, suena solo; cualquier otro corta la cadena.
    val cacheMiniaturas = remember { CacheMiniaturas() }
    val reproductor = remember { ReproductorVoz() }
    val mensajesParaCadena by rememberUpdatedState(messages)
    val cargarActual by rememberUpdatedState(cargarAdjunto)
    val scopeCadena = rememberCoroutineScope()
    DisposableEffect(reproductor) {
        reproductor.alTerminar = { id ->
            val lista = mensajesParaCadena
            val i = lista.indexOfFirst { it.attachment?.id == id }
            val siguiente = lista.getOrNull(i + 1)?.attachment?.takeIf { it.preparando == null && Multimedia.esAudio(it.name) }
            if (i >= 0 && siguiente != null) {
                scopeCadena.launch {
                    val bytes = cargarActual(siguiente.id)
                    if (bytes != null && bytes.isNotEmpty()) reproductor.alternar(siguiente.id, bytes)
                }
            }
        }
        onDispose {
            reproductor.alTerminar = null
            reproductor.liberar()
        }
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Traduccion (docs/diseno-traduccion-chats.md §7.3): por grupo. Los nombres
    // de los miembros y el del grupo no se traducen (§8.3).
    val estadoTraduccion = rememberEstadoTraduccion(
        traduccion,
        grupo.groupId,
        remember(grupo.miembros, grupo.nombre) { grupo.miembros.mapNotNull { it.nombre } + grupo.nombre },
        // Un mensaje ajeno editado pierde su traduccion: se vuelve a leer lo guardado.
        version = remember(messages) { messages.sumOf { if (it.editado && !it.outgoing) it.body.hashCode() else 0 } },
    )
    AnfitrionTraduccion(estadoTraduccion)
    // El borrador sobrevive a salir del grupo, como en el 1:1.
    // Desde la 2.22.1 (§4.125), el borrador por [GuardarBorrador], como en el 1:1.
    val borradores = LocalBorradores.current
    val inicial = remember(grupo.groupId) { borradores?.inicial(grupo.groupId) ?: borradorInicial }
    var texto by remember(grupo.groupId) { mutableStateOf(inicial) }
    // El campo lleva su propio valor con cursor: cuando `texto` cambia desde
    // fuera (elegir una mencion, editar, vaciar) el cursor va al final; si
    // no, lo tecleado despues entraria en medio (visto al probar la 1.19.0).
    var campo by remember(grupo.groupId) {
        mutableStateOf(TextFieldValue(inicial, TextRange(inicial.length)))
    }
    LaunchedEffect(texto) {
        if (campo.text != texto) campo = TextFieldValue(texto, TextRange(texto.length))
    }
    if (borradores != null) {
        GuardarBorrador(grupo.groupId, texto)
    } else {
        val textoActual = rememberUpdatedState(texto)
        DisposableEffect(grupo.groupId) {
            onDispose { onGuardarBorrador(textoActual.value) }
        }
    }

    /** Cuantos habia sin leer al abrir; se congela porque onMarkRead los borra. */
    val noLeidosAlEntrar = remember(grupo.groupId) { grupo.unread }
    val primerNoLeido = remember(messages, noLeidosAlEntrar) {
        if (noLeidosAlEntrar <= 0) {
            -1
        } else {
            val entrantes = messages.withIndex().filter { !it.value.outgoing }
            entrantes.getOrNull(entrantes.size - noLeidosAlEntrar)?.index ?: -1
        }
    }
    var citando by remember { mutableStateOf<MessageUi?>(null) }
    /** Mensajes marcados en el modo de seleccion multiple; vacio = apagado. Como en el 1:1. */
    var seleccionados by remember(grupo.groupId) { mutableStateOf<Set<String>>(emptySet()) }
    var borrandoSeleccion by remember { mutableStateOf(false) }
    /** Mensajes a reenviar (uno desde el menu, varios desde la seleccion), o null. */
    var reenviando by remember { mutableStateOf<List<MessageUi>?>(null) }
    var menuAbierto by remember { mutableStateOf(false) }
    var eligiendoFondo by remember { mutableStateOf(false) }
    // «Lugar» (decision propia del 25-10-2026): un lugar es un texto, asi
    // que mandarlo desde un grupo no reabre la v1 de «solo texto». El mismo
    // selector que el 1:1 (docs/diseno-lugar-en-mapa.md §6).
    var eligiendoLugar by remember { mutableStateOf(false) }
    var eligiendoFotoGrupo by remember { mutableStateOf(false) }
    var viendoFotoGrupo by remember { mutableStateOf(false) }
    var editandoNota by remember { mutableStateOf(false) }
    var recordandoPara by remember { mutableStateOf<MessageUi?>(null) }
    var recordandoConFecha by remember { mutableStateOf<MessageUi?>(null) }
    var editando by remember { mutableStateOf<MessageUi?>(null) }
    var eliminandoParaTodos by remember { mutableStateOf<MessageUi?>(null) }
    var creandoEncuesta by remember { mutableStateOf(false) }
    var eligiendoPermisos by remember { mutableStateOf(false) }
    var cerrandoEncuesta by remember { mutableStateOf<MessageUi?>(null) }
    val palabraTodos = stringResource(R.string.mencion_todos)
    eliminandoParaTodos?.let { m ->
        EliminarParaTodosDialog(onConfirmar = { onEliminarParaTodos(m) }, onDismiss = { eliminandoParaTodos = null })
    }
    if (creandoEncuesta) {
        EncuestaDialog(onCrear = onCrearEncuesta, onDismiss = { creandoEncuesta = false })
    }
    if (editandoNota) {
        NotaDialog(nota, onGuardar = onNota, onDismiss = { editandoNota = false })
    }
    recordandoPara?.let { m ->
        OpcionesTiempoDialog(
            titulo = stringResource(R.string.recordatorio_titulo),
            conQuitar = m.recordatorio != null,
            onElegir = { onRecordar(m, it) },
            onQuitar = { onRecordar(m, null) },
            // Con fecha libre, como en el 1:1 (docs/diseno-calendario-notas.md §8.1).
            onFechaLibre = { recordandoConFecha = m },
            onDismiss = { recordandoPara = null },
        )
    }
    recordandoConFecha?.let { m ->
        MomentoDialog(
            titulo = stringResource(R.string.recordatorio_titulo),
            onElegir = { onRecordar(m, it) },
            onDismiss = { recordandoConFecha = null },
        )
    }
    if (viendoFotoGrupo) {
        grupo.foto?.let { VisorFotoPerfil(it, grupo.nombre) { viendoFotoGrupo = false } }
    }
    if (eligiendoFotoGrupo) {
        FotoOrigenDialog(
            titulo = stringResource(R.string.grupo_foto_menu),
            tieneFoto = grupo.foto != null,
            onGaleria = onFotoGrupoGaleria,
            onCamara = onFotoGrupoCamara,
            onQuitar = onQuitarFotoGrupo,
            onDismiss = { eligiendoFotoGrupo = false },
            onVer = grupo.foto?.let { { viendoFotoGrupo = true } },
        )
    }

    // Busqueda local, calcada del 1:1: recorre lo ya descifrado aqui, nada
    // sale por el cable. Que el grupo no la tuviera era una asimetria sin
    // motivo — lo señalo el usuario en su primer uso real.
    var buscando by remember { mutableStateOf(busquedaAlEntrar != null) }
    var consulta by remember { mutableStateOf(busquedaAlEntrar?.first.orEmpty()) }
    var matchActual by remember { mutableIntStateOf(0) }
    /** O115: el mensaje de la lista al que hay que llegar al abrir; null cuando ya se llegó. */
    var objetivoAlEntrar by remember { mutableStateOf(busquedaAlEntrar?.second) }
    val sinSaltoFinalInicial = remember { booleanArrayOf(busquedaAlEntrar != null) }
    /** Mensaje resaltado un instante tras saltar a el (cita o busqueda). */
    var resaltadoId by remember { mutableStateOf<String?>(null) }

    val coincidencias = remember(messages, consulta) {
        if (consulta.isBlank()) {
            emptyList()
        } else {
            // O106 (15-11): sin mayúsculas ni tildes (BusquedaTexto).
            messages.withIndex()
                .filter { BusquedaTexto.mensajeCoincide(it.value, consulta) }
                .map { it.index }
        }
    }
    /** «Ir a una fecha» (O106): el selector abierto. */
    var eligiendoFecha by remember { mutableStateOf(false) }
    /** O113 (§19.7): el perfil del grupo, encima del chat. */
    var viendoPerfil by remember(grupo.groupId) { mutableStateOf(false) }
    var anadiendo by remember { mutableStateOf(false) }
    var renombrando by remember { mutableStateOf(false) }
    var eligiendoEfimero by remember { mutableStateOf(false) }
    var confirmandoSalir by remember { mutableStateOf(false) }
    var denunciando by remember { mutableStateOf(false) }
    if (denunciando) {
        // El admin no puede salir (sin el la lista se congela): a el solo se
        // le ofrece el correo; expulsar ya lo tiene en la lista de miembros.
        if (!grupo.soyAdmin && grupo.estado == "activo") {
            DialogoDenunciar(
                QueSeDenuncia.GRUPO,
                onCerrar = { denunciando = false },
                cortar = stringResource(R.string.group_menu_leave),
                onCortar = { confirmandoSalir = true },
            )
        } else {
            DialogoDenunciar(QueSeDenuncia.GRUPO, onCerrar = { denunciando = false })
        }
    }
    var confirmandoBorrar by remember { mutableStateOf(false) }
    var confirmandoVaciar by remember { mutableStateOf(false) }
    var confirmandoVoz by remember { mutableStateOf(false) }
    var borrandoMensaje by remember { mutableStateOf<MessageUi?>(null) }
    var reenviandoCopia by remember { mutableStateOf<MessageUi?>(null) }
    var expulsando by remember { mutableStateOf<MiembroGrupoUi?>(null) }
    var seleccionando by remember { mutableStateOf<String?>(null) }
    var enlacePendiente by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (sinSaltoFinalInicial[0]) {
            sinSaltoFinalInicial[0] = false
        } else if (messages.isNotEmpty()) {
            listState.scrollToItem(messages.size - 1)
        }
    }

    /** Fallo 114: provisional, salto al final y despues el motor; si lo rechaza, se deshace. */
    fun enviarPropio(cuerpo: String, cita: MessageUi?, menciones: List<TextPayload.Mencion>) {
        if (cuerpo.isBlank()) return
        val id = nuevoIdDeMensaje()
        val indice = messages.size
        optimistas.add(mensajePropioProvisional(id, cuerpo, cita, System.currentTimeMillis() / 1000.0))
        listState.requestScrollToItem(indice)
        onSend(cuerpo, cita?.id, menciones, id) {
            optimistas.removeAll { it.id == id }
            if (texto.isEmpty()) texto = cuerpo
        }
    }

    // ---------------- Nota de voz (docs/diseno-llamadas-grupo-y-directos.md §8 y §14.9) ----------------
    // El gesto de siempre: mantener graba, soltar envía, deslizar cancela y
    // tocar deja las manos libres. Lo que cambia en un grupo es el tope (dos
    // minutos hasta 16 miembros, ocho segundos en los mayores) y el aviso de
    // coste antes de enviar una que pase de 1 MB entre todas sus copias.
    val recursos = androidx.compose.ui.platform.LocalResources.current
    val topeVozMs = Grupo.vozTopeMs(grupo.miembrosActivos)
    val topeVozActual by rememberUpdatedState(topeVozMs)
    val miembrosActuales by rememberUpdatedState(grupo.miembrosActivos)
    val distorsionActual by rememberUpdatedState(grupo.vozDistorsionada)
    val enviarNotaActual by rememberUpdatedState(onSendVoiceNote)
    val costeActual by rememberUpdatedState(costeNotaVoz)
    var avisoVoz by remember { mutableStateOf<String?>(null) }
    var notaPorConfirmar by remember(grupo.groupId) { mutableStateOf<NotaGrupoPendiente?>(null) }
    /** La grabación de manos libres en curso, o null. */
    var grabadoraLibre by remember { mutableStateOf<GrabadoraVoz?>(null) }
    /** true si el permiso se pidió desde una pulsación larga: al concederlo no arranca una nota. */
    var permisoDesdePulsar by remember { mutableStateOf(false) }
    LaunchedEffect(avisoVoz) {
        if (avisoVoz != null) {
            delay(4000)
            avisoVoz = null
        }
    }

    /**
     * Al soltar: la burbuja provisional en este mismo fotograma, antes de que
     * el códec termine. Devuelve con qué rematar: los datos de la nota, o
     * null si no vale (demasiado corta, o el micro falló).
     */
    fun vozSoltada(): (ByteArray?) -> Unit {
        val id = nuevoIdDeMensaje()
        val nombre = GrabadoraVoz.nombreNota()
        val indice = messages.size
        provisionalesVoz.add(mensajeAdjuntoProvisional(id, nombre, 0, "", System.currentTimeMillis() / 1000.0, preparando = -1f))
        listState.requestScrollToItem(indice)
        return { datos ->
            if (datos == null) {
                EnviosProvisionales.descartar(grupo.groupId, id)
            } else {
                scope.launch {
                    val coste = withContext(Dispatchers.IO) { runCatching { costeActual(datos.size) }.getOrNull() }
                    val nota = NotaGrupoPendiente(id, nombre, datos, GrabadoraVoz.duracionMs(datos), coste)
                    // §14.9: la que cueste más de 1 MB espera a que la persona lo vea.
                    if (coste?.hayQueAvisar == true) notaPorConfirmar = nota else enviarNotaActual?.invoke(nombre, datos, nota.duracionMs, id)
                }
            }
        }
    }
    val vozSoltadaActual by rememberUpdatedState(::vozSoltada)
    val controlNota = remember(grupo.groupId) {
        ControlNotaVoz(
            scope,
            { _, bytes -> vozSoltadaActual().invoke(bytes) },
            { avisoVoz = recursos.getString(it) },
            distorsion = { distorsionActual },
            alSoltar = { vozSoltadaActual() },
            topeMs = { topeVozActual },
            encadenar = { CosteNotaVoz.cabeEncadenar(miembrosActuales) },
        )
    }
    // Si se sale del grupo con una grabación abierta, el micrófono no se queda encendido.
    DisposableEffect(grupo.groupId) {
        onDispose {
            grabadoraLibre?.cancel()
            controlNota.cancelar()
        }
    }
    fun permisoMicroConcedido() = androidx.core.content.ContextCompat.checkSelfPermission(
        context,
        android.Manifest.permission.RECORD_AUDIO,
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun empezarGrabacionLibre() {
        // Una sola grabación a la vez: ni dos barras, ni barra y botón.
        if (grabadoraLibre != null || controlNota.grabando) return
        val g = GrabadoraVoz(distorsion = grupo.vozDistorsionada)
        runCatching { g.start() }
            .onSuccess { grabadoraLibre = g }
            .onFailure { avisoVoz = recursos.getString(R.string.voice_failed) }
    }
    val permisoMicro = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { concedido ->
        if (concedido) {
            if (!permisoDesdePulsar) empezarGrabacionLibre()
        } else {
            avisoVoz = recursos.getString(R.string.voice_needs_permission)
        }
        permisoDesdePulsar = false
    }

    /** «Enviar» de la barra de manos libres, o su tope. La segunda pulsación ya no encuentra grabadora. */
    fun terminarGrabacionLibre() {
        val g = grabadoraLibre ?: return
        grabadoraLibre = null
        val terminar = vozSoltada()
        scope.launch {
            // stop() espera a que el códec drene; fuera del hilo principal.
            val datos = withContext(Dispatchers.IO) { g.stop() }
            when {
                datos == null || datos.isEmpty() -> {
                    terminar(null)
                    avisoVoz = recursos.getString(R.string.voice_failed)
                }
                GrabadoraVoz.duracionMs(datos) < GrabadoraVoz.MIN_MS -> {
                    terminar(null)
                    avisoVoz = recursos.getString(R.string.voice_too_short)
                }
                else -> terminar(datos)
            }
        }
    }

    /** Ajustes → Apariencia: sin animaciones si se han reducido (o lo pide el sistema). */
    val reducidas = animacionesReducidas()
    /** Salta a un mensaje por indice y lo resalta un momento. */
    val saltarA: (Int) -> Unit = { indice ->
        if (indice in messages.indices) {
            resaltadoId = messages[indice].id
            scope.launch { listState.irA(indice, reducidas) }
        }
    }
    // El resalte se apaga solo: es una flecha, no un estado.
    LaunchedEffect(resaltadoId) {
        if (resaltadoId != null) {
            delay(1600)
            resaltadoId = null
        }
    }
    // Al teclear, saltar a la coincidencia mas reciente; al entrar desde la
    // búsqueda de la lista (O115), a la que se tocó allí.
    LaunchedEffect(consulta) {
        if (consulta.isNotBlank() && coincidencias.isNotEmpty()) {
            val objetivo = objetivoAlEntrar?.let { id -> coincidencias.indexOfFirst { messages[it].id == id } }?.takeIf { it >= 0 }
            objetivoAlEntrar = null
            matchActual = objetivo ?: (coincidencias.size - 1)
            saltarA(coincidencias[matchActual])
        }
    }

    Scaffold(
        // imePadding: sin esto el teclado tapa el compositor y se escribe a
        // ciegas — paso en el primer uso en hardware real. Mismo arreglo que
        // ya llevaba ChatScreen.
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (buscando) {
                // O106 (15-11): la píldora flotante, como en el 1:1 (BusquedaChat.kt).
                PildoraBusqueda(
                    consulta = consulta,
                    onConsulta = { consulta = it },
                    posicion = if (consulta.isBlank()) {
                        null
                    } else if (coincidencias.isEmpty()) {
                        stringResource(R.string.chat_search_none)
                    } else {
                        stringResource(R.string.chat_search_hits, coincidencias.size - matchActual, coincidencias.size)
                    },
                    puedeAnterior = coincidencias.isNotEmpty() && matchActual > 0,
                    puedeSiguiente = coincidencias.isNotEmpty() && matchActual < coincidencias.size - 1,
                    onAnterior = {
                        if (matchActual > 0) {
                            matchActual -= 1
                            saltarA(coincidencias[matchActual])
                        }
                    },
                    onSiguiente = {
                        if (matchActual < coincidencias.size - 1) {
                            matchActual += 1
                            saltarA(coincidencias[matchActual])
                        }
                    },
                    onCalendario = { eligiendoFecha = true },
                    onCerrar = {
                        buscando = false
                        consulta = ""
                    },
                )
            } else if (seleccionados.isNotEmpty()) {
                // Barra del modo seleccion, la misma del 1:1: reenviar todos
                // a un contacto, en orden, o borrarlos aqui.
                TopAppBar(
                    title = { Text(pluralStringResource(R.plurals.chat_seleccionados, seleccionados.size, seleccionados.size)) },
                    navigationIcon = {
                        TextButton(onClick = { seleccionados = emptySet() }) { Text(stringResource(R.string.cancel)) }
                    },
                    actions = {
                        TextButton(onClick = { reenviando = messages.filter { it.id in seleccionados } }) {
                            Text(stringResource(R.string.msg_forward))
                        }
                        TextButton(onClick = { borrandoSeleccion = true }) {
                            Text(stringResource(R.string.msg_delete), color = MaterialTheme.colorScheme.error)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                )
            } else {
            TopAppBar(
                navigationIcon = {
                    // El mismo "Atrás" del 1:1: dos chats de la misma app no
                    // pueden volver de dos maneras distintas.
                    BotonAtras(onBack)
                },
                title = {
                    // O113 (§19.7): tocar la cabecera (foto o nombre) abre el
                    // perfil del grupo; la foto grande se ve desde allí.
                    Row(
                        Modifier.clickable { viendoPerfil = true },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PeerAvatar(
                            grupo.groupId, grupo.nombre, size = 34.dp, foto = grupo.foto,
                            onClick = { viendoPerfil = true },
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                grupo.nombre,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            // 2.15 (§5): mientras falte sesion con alguno, se dice;
                            // la fragmentacion deja de ser invisible.
                            Text(
                                if (grupo.estado == "activo" && grupo.conectados < grupo.companeros) {
                                    stringResource(R.string.group_conectados, grupo.conectados, grupo.companeros)
                                } else {
                                    stringResource(R.string.group_members_count, grupo.miembrosActivos)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    // La llamada de grupo (§14.2): solo para quien está dentro del grupo.
                    if (servicios != null && grupo.puedoEscribir && !grupo.caducado) {
                        BotonSalaDeGrupo(servicios, grupo, messages, entrarEnSala)
                    }
                    BotonMas { menuAbierto = true }
                    // O113 (§19.7): el ⋮ se queda con lo diario; lo demás
                    // (miembros, añadir, foto, permisos, renombrar, nota,
                    // encuesta, denunciar, salir, borrar) está en el perfil.
                    DropdownMenu(expanded = menuAbierto, onDismissRequest = { menuAbierto = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.perfil_grupo_ver)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_grupo) },
                            onClick = { menuAbierto = false; viendoPerfil = true },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_search)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_buscar) },
                            onClick = { menuAbierto = false; buscando = true },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_ephemeral_menu)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
                            onClick = { menuAbierto = false; eligiendoEfimero = true },
                        )
                        // «Traducir siempre este grupo» (§7.3): al pintarse, nunca al llegar.
                        ElementoMenuTraducirSiempre(estadoTraduccion, R.string.traduccion_siempre_grupo) { menuAbierto = false }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.fondo_menu)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_fondo) },
                            onClick = { menuAbierto = false; eligiendoFondo = true },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_clear)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_escoba) },
                            onClick = { menuAbierto = false; confirmandoVaciar = true },
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
            }
        },
    ) { innerPadding ->
        Column(Modifier.padding(innerPadding).fillMaxSize()) {
            when {
                // Grupo de la identidad de 1.x (2.0): se lee y nada mas.
                grupo.caducado -> BannerTexto(
                    stringResource(R.string.group_caducado_banner),
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
                grupo.pendienteAceptar -> BannerInvitacion(
                    miembros = grupo.miembrosActivos,
                    admin = grupo.adminNombre ?: "?",
                    onAceptar = onAceptar,
                    onRechazar = onRechazar,
                )
                grupo.estado == "salido" -> BannerTexto(
                    stringResource(R.string.group_left_banner),
                    MaterialTheme.colorScheme.error,
                )
                grupo.estado == "activo" && !grupo.enLista -> BannerTexto(
                    stringResource(R.string.group_waiting_admin),
                    MaterialTheme.colorScheme.secondary,
                )
                grupo.ephemeralTtl != null -> BannerTexto(
                    stringResource(R.string.chat_ephemeral_banner),
                    MaterialTheme.colorScheme.secondary,
                )
            }
            // La nota privada y los mensajes fijados (1.14.0), como en el 1:1.
            if (nota.isNotBlank()) {
                Row(
                    Modifier.fillMaxWidth().clickable { editandoNota = true }
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconoDecorativo(R.drawable.ic_texto, tam = 16.dp, tinte = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(nota, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            val fijados = messages.filter { it.fijado }
            if (fijados.isNotEmpty()) {
                var cual by remember(fijados.size) { mutableStateOf(fijados.size - 1) }
                val f = fijados[cual.coerceIn(0, fijados.size - 1)]
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            saltarA(messages.indexOfFirst { it.id == f.id })
                            cual = (cual + 1) % fijados.size
                        }
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconoDecorativo(R.drawable.ic_fijado, tam = 16.dp, tinte = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        if (fijados.size > 1) {
                            Text(stringResource(R.string.fijados_barra, cual + 1, fijados.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(f.preview(), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // O97: el fondo va bajo la lista Y la barra de escribir, que flota.
            Column(Modifier.weight(1f).fillMaxWidth().fondoDeChatConDefecto(grupo.fondo)) {
            if (messages.isEmpty()) {
                Box(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    // En tarjeta desde la 1.16.0; el texto es el de siempre.
                    TarjetaVacia(R.drawable.ic_grupo, stringResource(R.string.group_empty))
                }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(es.secureaudit.privchat.ui.theme.LocalApariencia.current.densidad.separacion.dp),
                ) {
                    itemsIndexed(messages, key = { _, m -> m.id }) { indice, mensaje ->
                        Column(Modifier.fillMaxWidth()) {
                        val anterior = messages.getOrNull(indice - 1)
                        if (anterior == null ||
                            diaLocalDe(anterior.createdAt) != diaLocalDe(mensaje.createdAt)
                        ) {
                            SeparadorDiaGrupo(mensaje.createdAt)
                        }
                        if (indice == primerNoLeido) SeparadorNuevosGrupo()
                        // 2.15 (§3.4): al llegar faltaba el anterior de este autor.
                        if (mensaje.hueco) SeparadorHuecoGrupo(mensaje.remitenteNombre ?: "?")
                        // La tarjeta de una llamada de grupo (§14.3) es una línea de sistema, no una burbuja.
                        if (mensaje.sala != null) TarjetaSala(mensaje, grupo, servicios, entrarEnSala) else
                        BurbujaGrupo(
                            traduccion = estadoTraduccion,
                            mensaje = mensaje,
                            onReply = { citando = it },
                            onEnlace = { enlacePendiente = it },
                            onSeleccionar = { seleccionando = it },
                            onPedirBorrado = { borrandoMensaje = it },
                            onPedirReenvioCopia = { reenviandoCopia = it },
                            onPedirReenvio = { reenviando = listOf(it) },
                            seleccionActiva = seleccionados.isNotEmpty(),
                            seleccionado = mensaje.id in seleccionados,
                            onAlternarSeleccion = {
                                seleccionados = if (mensaje.id in seleccionados) {
                                    seleccionados - mensaje.id
                                } else {
                                    seleccionados + mensaje.id
                                }
                            },
                            onEmpezarSeleccion = { seleccionados = setOf(mensaje.id) },
                            onResponderEnPrivado = onResponderEnPrivado,
                            onEditar = { editando = it; citando = null; texto = it.body },
                            onEliminarParaTodos = { eliminandoParaTodos = it },
                            onVotar = { indices -> onVotar(mensaje.id, indices) },
                            // Un contacto: su perfil, el mismo que se abre desde su chat. Quien no lo es: se dice, y nada más
                            // (de él no hay nada guardado, y no se pide nada por la red).
                            onAutor = { pid, nombre ->
                                if (onAbrirPerfilMiembro != null && pid in contactosIds) {
                                    onAbrirPerfilMiembro(pid)
                                } else {
                                    scope.launch { snackbarHostState.showSnackbar(recursos.getString(R.string.miembro_sin_perfil, nombre)) }
                                }
                            },
                            onFijar = onFijarMensaje,
                            onPendiente = onPendiente,
                            onRecordar = { recordandoPara = it },
                            resaltado = mensaje.id == resaltadoId,
                            busqueda = if (buscando) consulta else "",
                            coincidenciaActual = buscando && coincidencias.getOrNull(matchActual) == indice,
                            onIrACita = { idCitado ->
                                saltarA(messages.indexOfFirst { it.id == idCitado })
                            },
                            onReaccionar = { emoji -> onReaccionar(mensaje.id, emoji) },
                            onCerrarEncuesta = { cerrandoEncuesta = mensaje },
                            palabraTodos = palabraTodos,
                            puedoReaccionar = grupo.puedoReaccionar,
                            puedoEditar = grupo.puedoEditar,
                            soyPrivilegiado = grupo.soyPrivilegiado,
                            reproductor = reproductor,
                            cargarAdjunto = cargarAdjunto,
                            cacheMiniaturas = cacheMiniaturas,
                        )
                        }
                    }
                }

                // Bajar al final, igual que en el 1:1.
                androidx.compose.animation.AnimatedVisibility(
                    visible = listState.canScrollForward,
                    enter = if (reducidas) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.fadeIn(),
                    exit = if (reducidas) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.fadeOut(),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(20.dp),
                        shadowElevation = 3.dp,
                        modifier = Modifier.clickable {
                            scope.launch { listState.irA(messages.size - 1, reducidas) }
                        },
                    ) {
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            IconoUi(R.drawable.ic_bajar, stringResource(R.string.cd_bajar_al_final))
                        }
                    }
                }
                }
            }

            if (grupo.puedoEscribir && !grupo.caducado) {
                citando?.let { cita ->
                    Row(
                        Modifier
                            .tarjetaSobrePildora()
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (cita.outgoing) {
                                    stringResource(R.string.chat_reply_you)
                                } else {
                                    cita.remitenteNombre ?: "?"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                if (cita.attachment != null) stringResource(R.string.voice_note) else cita.body,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { citando = null }) {
                            Text(stringResource(R.string.chat_reply_cancel))
                        }
                    }
                }
                // El mismo compositor del 1:1 (campo redondeado, padding y
                // sin navigationBarsPadding: el innerPadding del Scaffold ya
                // cubre la barra; sumar los dos dejaba la franja vacia que el
                // usuario vio). Dos chats de la misma app, una sola forma.
                editando?.let { e ->
                    Row(
                        Modifier.tarjetaSobrePildora().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconoDecorativo(R.drawable.ic_renombrar, tam = 16.dp, tinte = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.editando_etiqueta), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(stringResource(R.string.editar_aviso), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { editando = null; texto = "" }) { Text(stringResource(R.string.cancel)) }
                    }
                }
                if (grupo.soloLectura) BannerTexto(
                    stringResource(R.string.grupo_solo_lectura_banner),
                    MaterialTheme.colorScheme.secondary,
                ) else if (grupo.escribirCerrado) BannerTexto(
                    stringResource(R.string.grupo_escribir_cerrado_banner),
                    MaterialTheme.colorScheme.secondary,
                ) else Column {
                // Menciones (1.19.0): al teclear «@», los miembros que
                // empiezan por lo escrito; tocar uno lo inserta.
                SugerenciasMencion(texto, grupo.miembros, palabraTodos) { texto = it }
                avisoVoz?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                val grabacionLibre = grabadoraLibre
                // O97: la barra flotante (píldora + botón redondo), como en el 1:1.
                BarraFlotante(
                    pildora = {
                    if (grabacionLibre != null) {
                        // Manos libres: la barra ocupa la píldora y no hay botón redondo.
                        Box(Modifier.weight(1f)) {
                            BarraGrabacion(
                                grabadora = grabacionLibre,
                                onCancelar = {
                                    grabadoraLibre = null
                                    scope.launch { withContext(Dispatchers.IO) { grabacionLibre.cancel() } }
                                },
                                onEnviar = ::terminarGrabacionLibre,
                                distorsionada = grupo.vozDistorsionada,
                                topeMs = topeVozMs,
                            )
                        }
                    } else if (controlNota.grabando) {
                        // Mientras se mantiene el micro, el campo cede el sitio al
                        // contador y a la pista de deslizar para cancelar.
                        IndicadorGrabando(
                            controlNota.milisegundos,
                            controlNota.cancelando,
                            Modifier.weight(1f).padding(start = 14.dp, end = 8.dp),
                            distorsionada = grupo.vozDistorsionada,
                            topeMs = controlNota.topeEnCursoMs,
                        )
                    } else {
                    if (editando == null) {
                        IconButton(onClick = { eligiendoLugar = true }) {
                            IconoUi(R.drawable.ic_lugar, stringResource(R.string.lugar_adjuntar), tinte = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Spacer(Modifier.width(10.dp))
                    }
                    androidx.compose.material3.TextField(
                        value = campo,
                        onValueChange = { campo = it; texto = it.text },
                        placeholder = { Text(stringResource(R.string.chat_message_placeholder)) },
                        modifier = Modifier.weight(1f),
                        maxLines = 5,
                        colors = coloresCampoPildora(),
                    )
                    }
                    },
                    boton = if (grabacionLibre != null) null else ({
                    if (onSendVoiceNote != null && texto.isBlank() && editando == null) {
                        // Con el campo vacío el botón es el micrófono, con los
                        // gestos del 1:1: MANTENER graba y soltar envía (deslizar
                        // a la izquierda cancela); TOCAR abre la barra de manos libres.
                        val fondoBoton = if (controlNota.grabando) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        val sobreBoton = if (controlNota.grabando) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                        BotonMicrofono(
                            control = controlNota,
                            tienePermiso = ::permisoMicroConcedido,
                            pedirPermiso = {
                                permisoDesdePulsar = true
                                permisoMicro.launch(android.Manifest.permission.RECORD_AUDIO)
                            },
                            onTap = {
                                if (permisoMicroConcedido()) empezarGrabacionLibre() else permisoMicro.launch(android.Manifest.permission.RECORD_AUDIO)
                            },
                            modifier = Modifier
                                .size(52.dp)
                                .shadow(3.dp, CircleShape)
                                .clip(CircleShape)
                                .background(fondoBoton),
                        ) { _ ->
                            IconoUi(
                                if (grupo.vozDistorsionada) R.drawable.ic_microfono_distorsion else R.drawable.ic_microfono,
                                stringResource(if (grupo.vozDistorsionada) R.string.cd_microfono_distorsion else R.string.cd_hold_record),
                                tinte = sobreBoton,
                            )
                        }
                    } else
                    BotonRedondo(
                        icono = R.drawable.ic_enviar,
                        descripcion = stringResource(R.string.chat_send),
                        habilitado = texto.isNotBlank(),
                        alPulsar = {
                            val cuerpo = texto.trim()
                            if (cuerpo.isNotEmpty()) {
                                val e = editando
                                // Las menciones salen del texto tal como quedo
                                // (elegidas de la lista o escritas a mano).
                                val menciones = detectarMenciones(cuerpo, grupo.miembros, palabraTodos)
                                // El campo se vacia ANTES de enviar (un rechazo en el
                                // acto devuelve el texto y nada lo vuelve a borrar).
                                val cita = citando
                                texto = ""
                                citando = null
                                if (e != null) {
                                    onEditar(e, cuerpo, menciones)
                                    editando = null
                                } else {
                                    enviarPropio(cuerpo, cita, menciones)
                                }
                            }
                        },
                    )
                    }),
                )
                }
            }
            }
        }
    }

    // ---------------- Diálogos ----------------

    // O106: «Ir a una fecha», como en el 1:1.
    if (eligiendoFecha) SelectorFechaChat(
        onElegir = { dia ->
            val i = BusquedaTexto.indiceDesdeDia(messages, dia)
            saltarA(if (i >= 0) i else messages.lastIndex)
        },
        onCerrar = { eligiendoFecha = false },
    )

    // El lugar sale como un texto del grupo, con su cita si la habia (§6.2).
    if (eligiendoLugar) SelectorLugarPantalla(
        onEnviar = { lugar ->
            eligiendoLugar = false
            enviarPropio(lugar, citando, emptyList())
            citando = null
        },
        onDismiss = { eligiendoLugar = false },
    )

    if (eligiendoFondo) {
        FondoDialog(
            actual = grupo.fondo,
            onDismiss = { eligiendoFondo = false },
            onPick = {
                eligiendoFondo = false
                onSetFondo(it)
            },
        )
    }

    // O113 (§19.7): el perfil del grupo. Sus filas son las entradas que antes
    // tenía el ⋮ y el diálogo de miembros; lo que abren sale encima.
    if (viendoPerfil) {
        val activo = grupo.estado == "activo"
        PerfilGrupo(
            grupo = grupo,
            nota = nota,
            acciones = AccionesPerfilGrupo(
                onFoto = when {
                    grupo.soyAdmin && activo -> ({ eligiendoFotoGrupo = true })
                    grupo.foto != null -> ({ viendoFotoGrupo = true })
                    else -> null
                },
                onRenombrar = { renombrando = true },
                onBuscar = { viendoPerfil = false; buscando = true },
                onAnadir = if (activo && (grupo.soyAdmin || grupo.soyModerador)) ({ anadiendo = true }) else null,
                onEncuesta = if (grupo.puedoEncuestar) ({ creandoEncuesta = true }) else null,
                onEfimero = { eligiendoEfimero = true },
                onFondo = { eligiendoFondo = true },
                onNota = { editandoNota = true },
                // Mis notas de voz a este grupo, con la voz cambiada (§8.3): local.
                voz = if (activo) {
                    grupo.vozDistorsionada to { if (grupo.vozDistorsionada) onVozDistorsionada(false) else confirmandoVoz = true }
                } else {
                    null
                },
                // «Llamadas en este grupo» (§14.1): encender pasa por el aviso de riesgos; apagar no pregunta.
                llamadas = if (activo && servicios != null) {
                    grupo.llamadasActivas to { alternarLlamadasDeGrupo(servicios, grupo) }
                } else {
                    null
                },
                onPermisos = if (grupo.soyAdmin && activo) ({ eligiendoPermisos = true }) else null,
                onVaciar = { confirmandoVaciar = true },
                onDenunciar = { denunciando = true },
                // El admin no puede salir: sin el la lista se congela.
                onSalir = if (!grupo.soyAdmin && activo) ({ confirmandoSalir = true }) else null,
                onBorrar = if (!activo || grupo.soyAdmin) ({ confirmandoBorrar = true }) else null,
                onAbrirMiembro = onAbrirPerfilMiembro?.let { abrir -> { pid: String -> viendoPerfil = false; abrir(pid) } },
                esContacto = { it in contactosIds },
                onExpulsar = { expulsando = it },
                onSoloLectura = onSoloLectura,
                onModerador = onModerador,
                onPedirSoloLectura = onPedirSoloLectura,
            ),
            onCerrar = { viendoPerfil = false },
        )
    }

    if (confirmandoVoz) {
        AlertDialog(
            onDismissRequest = { confirmandoVoz = false },
            title = { Text(stringResource(R.string.voz_distorsion_titulo)) },
            text = { Text(stringResource(R.string.voz_distorsion_texto, grupo.nombre)) },
            confirmButton = {
                TextButton(onClick = { confirmandoVoz = false; onVozDistorsionada(true) }) {
                    Text(stringResource(R.string.voz_distorsion_activar))
                }
            },
            dismissButton = { TextButton(onClick = { confirmandoVoz = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    notaPorConfirmar?.let { n ->
        // §14.9: «Esta nota se envía a N personas: X de tus datos.» El botón
        // no se repite: la primera pulsación se lleva la nota de aquí.
        fun descartar() {
            if (notaPorConfirmar === n) {
                notaPorConfirmar = null
                EnviosProvisionales.descartar(grupo.groupId, n.id)
            }
        }
        AlertDialog(
            onDismissRequest = ::descartar,
            text = {
                Text(
                    stringResource(
                        R.string.nota_grupo_coste,
                        n.coste?.personas ?: 0,
                        es.secureaudit.privchat.Attachments.tamanoLegible(n.coste?.bytes ?: 0L),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (notaPorConfirmar === n) {
                        notaPorConfirmar = null
                        onSendVoiceNote?.invoke(n.nombre, n.datos, n.duracionMs, n.id)
                    }
                }) { Text(stringResource(R.string.chat_send)) }
            },
            dismissButton = { TextButton(onClick = ::descartar) { Text(stringResource(R.string.cancel)) } },
        )
    }

    cerrandoEncuesta?.let { m ->
        ConfirmacionSimple(
            titulo = stringResource(R.string.encuesta_cerrar),
            cuerpo = stringResource(R.string.encuesta_cerrar_confirm, m.body),
            confirmar = stringResource(R.string.encuesta_cerrar),
            onConfirm = { cerrandoEncuesta = null; onCerrarEncuesta(m.id) },
            onDismiss = { cerrandoEncuesta = null },
        )
    }

    if (eligiendoPermisos) {
        PermisosDialog(
            actual = grupo.permisos,
            onGuardar = onPermisos,
            onDismiss = { eligiendoPermisos = false },
        )
    }

    if (anadiendo) {
        ElegirContactosDialog(
            titulo = stringResource(if (grupo.soyAdmin) R.string.group_menu_add else R.string.group_menu_propose),
            // Un moderador propone; quien firma la lista sigue siendo el
            // admin, y conviene decirlo antes de elegir (1.21.0).
            extra = {
                if (!grupo.soyAdmin) {
                    Text(
                        stringResource(R.string.group_propose_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 2.15 (§3.1): si el grupo aun es pequeño, cruzar de 16 pide
                // que todos lean el regimen grande; se avisa antes.
                if (!grupo.grande) {
                    Text(
                        stringResource(R.string.group_grande_nota),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            },
            contactos = contactosElegibles,
            maximo = es.secureaudit.p2pmsg.protocol.Grupo.MAX_MIEMBROS_PRODUCTO -
                grupo.miembros.count { it.estado != "salido" },
            confirmar = stringResource(R.string.group_add_confirm),
            onDismiss = { anadiendo = false },
            onConfirm = { elegidos ->
                anadiendo = false
                if (grupo.soyAdmin) onAnadirMiembros(elegidos) else onProponerMiembros(elegidos)
            },
        )
    }

    if (renombrando) {
        AlertDialog(
            onDismissRequest = { renombrando = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.chat_rename_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.group_rename_explanation, grupo.nombreOficial),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    var nombre by remember { mutableStateOf(grupo.nombre) }
                    OutlinedTextField(
                        value = nombre,
                        onValueChange = { nombre = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = {
                        renombrando = false
                        onRenombrar(nombre)
                    }, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.chat_save))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { renombrando = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (eligiendoEfimero) {
        val opciones = listOf(
            R.string.ephemeral_off to null,
            R.string.ephemeral_1h to 60 * 60,
            R.string.ephemeral_24h to 24 * 60 * 60,
            R.string.ephemeral_7d to 7 * 24 * 60 * 60,
        )
        AlertDialog(
            onDismissRequest = { eligiendoEfimero = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.chat_ephemeral_menu)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.group_ephemeral_explanation),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    opciones.forEach { (etiqueta, segundos) ->
                        val activa = grupo.ephemeralTtl == segundos
                        TextButton(onClick = {
                            eligiendoEfimero = false
                            onSetEphemeral(segundos)
                        }) {
                            Text(
                                stringResource(etiqueta) + if (activa) "  ✓" else "",
                                fontWeight = if (activa) FontWeight.Bold else null,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { eligiendoEfimero = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (confirmandoSalir) {
        ConfirmacionSimple(
            titulo = stringResource(R.string.group_menu_leave),
            cuerpo = stringResource(R.string.group_leave_confirm),
            confirmar = stringResource(R.string.group_menu_leave),
            onConfirm = { confirmandoSalir = false; onSalir() },
            onDismiss = { confirmandoSalir = false },
        )
    }

    if (confirmandoBorrar) {
        ConfirmacionSimple(
            titulo = stringResource(R.string.group_menu_delete),
            cuerpo = stringResource(
                if (grupo.soyAdmin && grupo.estado == "activo") {
                    R.string.group_delete_admin_confirm
                } else {
                    R.string.group_delete_confirm
                },
            ),
            confirmar = stringResource(R.string.group_menu_delete),
            onConfirm = { confirmandoBorrar = false; onBorrarGrupo() },
            onDismiss = { confirmandoBorrar = false },
        )
    }

    if (confirmandoVaciar) {
        ConfirmacionSimple(
            titulo = stringResource(R.string.chat_clear_title),
            cuerpo = stringResource(R.string.chat_clear_text),
            confirmar = stringResource(R.string.chat_clear_confirm),
            onConfirm = { confirmandoVaciar = false; onClearConversation() },
            onDismiss = { confirmandoVaciar = false },
        )
    }

    borrandoMensaje?.let { mensaje ->
        ConfirmacionSimple(
            titulo = stringResource(R.string.delete_msg_title),
            cuerpo = stringResource(R.string.delete_msg_text),
            confirmar = stringResource(R.string.msg_delete),
            onConfirm = {
                borrandoMensaje = null
                onDeleteMessage(mensaje)
            },
            onDismiss = { borrandoMensaje = null },
        )
    }

    // El borrado de una seleccion dice lo mismo que el de uno: se borra aqui
    // y nada mas; no hay «borrar para todos» y la app no lo insinua.
    if (borrandoSeleccion) {
        ConfirmacionSimple(
            titulo = stringResource(R.string.delete_msg_title),
            cuerpo = stringResource(R.string.delete_msg_text),
            confirmar = stringResource(R.string.msg_delete),
            onConfirm = {
                borrandoSeleccion = false
                // Copia antes de vaciar: onDeleteMessage refresca y la lista
                // se recompone mientras se recorre.
                val marcados = messages.filter { it.id in seleccionados }
                seleccionados = emptySet()
                marcados.forEach { onDeleteMessage(it) }
            },
            onDismiss = { borrandoSeleccion = false },
        )
    }

    // Reenviar a un contacto, uno o varios en orden, como en el 1:1. Por el
    // cable sale un texto normal en la sesion del destino: nada dice que es
    // un reenvio ni de que grupo salio.
    reenviando?.let { mensajes ->
        AlertDialog(
            onDismissRequest = { reenviando = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.forward_title)) },
            text = {
                if (otherContacts.isEmpty()) {
                    Text(
                        stringResource(R.string.forward_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    // O117 (§19.9): la píldora con el filtro sin tildes de la búsqueda.
                    var filtro by remember { mutableStateOf("") }
                    val visibles = otherContacts.filtrarPorNombre(filtro) { it.name }
                    Column {
                        PildoraFiltro(filtro, { filtro = it })
                        if (visibles.isEmpty()) SinCoincidencias()
                        LazyColumn(Modifier.heightIn(max = 360.dp)) {
                            items(visibles.size, key = { visibles[it].peerId }) { i ->
                                val destino = visibles[i]
                                TextButton(onClick = {
                                    reenviando = null
                                    seleccionados = emptySet()
                                    mensajes.forEach { onForward(it, destino.peerId) }
                                }) {
                                    PeerAvatar(destino.peerId, destino.name, size = 26.dp, foto = destino.foto)
                                    Spacer(Modifier.width(10.dp))
                                    Text(destino.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { reenviando = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    expulsando?.let { miembro ->
        ConfirmacionSimple(
            titulo = stringResource(R.string.group_expel),
            cuerpo = stringResource(R.string.group_expel_confirm, miembro.nombre ?: "?"),
            confirmar = stringResource(R.string.group_expel),
            onConfirm = {
                expulsando = null
                // El admin expulsa; un moderador se lo pide al admin (1.19.0).
                if (grupo.soyAdmin) onExpulsar(miembro.peerId) else onPedirExpulsion(miembro.peerId)
            },
            onDismiss = { expulsando = null },
        )
    }

    reenviandoCopia?.let { mensaje ->
        AlertDialog(
            onDismissRequest = { reenviandoCopia = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.group_resend_to)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.group_resend_explain),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    // O117: la misma píldora de filtro.
                    var filtro by remember { mutableStateOf("") }
                    val visibles = grupo.miembros
                        .filter { it.estado == "activo" && it.nombre != null }
                        .filtrarPorNombre(filtro) { it.nombre.orEmpty() }
                    PildoraFiltro(filtro, { filtro = it })
                    if (visibles.isEmpty()) SinCoincidencias()
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(visibles.size, key = { visibles[it].peerId }) { i ->
                            val miembro = visibles[i]
                            TextButton(onClick = {
                                reenviandoCopia = null
                                onReenviarCopia(mensaje.id, miembro.peerId)
                            }) { Text(miembro.nombre ?: "?", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { reenviandoCopia = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    seleccionando?.let { textoSel ->
        SeleccionTextoDialog(texto = textoSel, onDismiss = { seleccionando = null })
    }

    enlacePendiente?.let { url ->
        AvisoEnlaceOLugar(
            url = url,
            onAbrir = {
                enlacePendiente = null
                onOpenLink(url)
            },
            onCopiar = {
                enlacePendiente = null
                copiarSensible(context, url)
            },
            onDismiss = { enlacePendiente = null },
        )
    }
}

// ---------------- Piezas ----------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BurbujaGrupo(
    mensaje: MessageUi,
    /** La traduccion de este grupo (docs/diseno-traduccion-chats.md §7.2); null = no se ofrece. */
    traduccion: EstadoTraduccion? = null,
    onReply: (MessageUi) -> Unit,
    onEnlace: (String) -> Unit,
    onSeleccionar: (String) -> Unit,
    onPedirBorrado: (MessageUi) -> Unit,
    onPedirReenvioCopia: (MessageUi) -> Unit,
    /** Reenviar este mensaje a un contacto (el menu). */
    onPedirReenvio: (MessageUi) -> Unit = {},
    onResponderEnPrivado: (MessageUi) -> Unit = {},
    onEditar: (MessageUi) -> Unit = {},
    onEliminarParaTodos: (MessageUi) -> Unit = {},
    onVotar: (List<Int>) -> Unit = {},
    /** Se ha pulsado el nombre de quien escribe (su `peer_id` y el nombre con que sale): abre su perfil. */
    onAutor: ((peerId: String, nombre: String) -> Unit)? = null,
    /** Modo seleccion multiple, como en el 1:1: tocar marca, la barra de arriba actua. */
    seleccionActiva: Boolean = false,
    seleccionado: Boolean = false,
    onAlternarSeleccion: () -> Unit = {},
    onEmpezarSeleccion: () -> Unit = {},
    /** Lote A (1.14.0). */
    onFijar: (MessageUi, Boolean) -> Unit = { _, _ -> },
    onPendiente: (MessageUi, Boolean) -> Unit = { _, _ -> },
    onRecordar: (MessageUi) -> Unit = {},
    /** O106: lo que se está buscando (vacío = nada) y si esta es la coincidencia actual. */
    busqueda: String = "",
    coincidenciaActual: Boolean = false,
    /** true un instante tras saltar aqui desde una cita o la busqueda. */
    resaltado: Boolean = false,
    /** El toque en la cita, con el id del mensaje citado. */
    onIrACita: (String) -> Unit = {},
    /** Reacciona con este emoji; el mismo otra vez quita la tuya. */
    onReaccionar: (String) -> Unit = {},
    /** 1.21.0: cerrar la encuesta de esta burbuja, y la palabra de «@todos». */
    onCerrarEncuesta: () -> Unit = {},
    palabraTodos: String = "",
    /** 1.19.0: lo que los permisos me dejan, y si soy admin o moderador (eliminar lo de otros). */
    puedoReaccionar: Boolean = true,
    puedoEditar: Boolean = true,
    soyPrivilegiado: Boolean = false,
    /** Las notas de voz del grupo (docs/diseno-llamadas-grupo-y-directos.md §8): quién las hace sonar y de dónde salen. */
    reproductor: ReproductorVoz? = null,
    cargarAdjunto: suspend (String) -> ByteArray? = { null },
    cacheMiniaturas: CacheMiniaturas? = null,
    // Ajustes → Apariencia: en las mías, el color elegido (ver ConColorPropio).
) = ConColorPropio(mensaje.outgoing) {
    val context = LocalContext.current
    var menuMensaje by remember { mutableStateOf(false) }
    val outgoing = mensaje.outgoing
    // Lo que se puede traducir de este mensaje: su texto, si es de otro (en un grupo no viajan pies).
    val traducible = remember(mensaje) { mensaje.traducible()?.takeIf { it.first == es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.TIPO_TEXTO } }
    // La forma y el relleno de Ajustes → Apariencia (por defecto, 18/4 y 14/10).
    val shape = formaBurbuja(outgoing)
    val densidad = es.secureaudit.privchat.ui.theme.LocalApariencia.current.densidad
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start,
    ) {
    Box(
        contentAlignment = if (outgoing) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            color = when {
                // El destello del salto (cita o busqueda) manda sobre la direccion.
                resaltado -> MaterialTheme.colorScheme.tertiaryContainer
                // Me mencionan (1.19.0): la burbuja se distingue de un vistazo.
                mensaje.meMenciona && !outgoing -> MaterialTheme.colorScheme.secondaryContainer
                outgoing -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            },
            shape = shape,
            // Marcada: borde vivo, como en el 1:1.
            border = if (seleccionado) {
                androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            },
            modifier = Modifier
                .widthIn(max = 300.dp)
                .combinedClickable(
                    onClick = { if (seleccionActiva) onAlternarSeleccion() },
                    onLongClick = { if (seleccionActiva) onAlternarSeleccion() else menuMensaje = true },
                )
                // Deslizar responde, el mismo gesto que en el 1:1; solo fuera
                // del modo seleccion, donde arrastrar significaria otra cosa.
                .pointerInput(mensaje.id, seleccionActiva) {
                    if (seleccionActiva) return@pointerInput
                    var recorrido = 0f
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (kotlin.math.abs(recorrido) > 64.dp.toPx()) onReply(mensaje)
                            recorrido = 0f
                        },
                        onDragCancel = { recorrido = 0f },
                    ) { _, delta -> recorrido += delta }
                },
        ) {
            Column(Modifier.padding(horizontal = densidad.burbujaH.dp, vertical = densidad.burbujaV.dp)) {
                // El autor, solo en lo entrante. El color sale del peer_id —
                // igual que el avatar—: dos "Miembro xxxx" se distinguen a
                // simple vista aunque nadie los haya renombrado aun.
                if (!outgoing && mensaje.remitenteNombre != null) {
                    val autor = mensaje.remitente
                    Text(
                        text = mensaje.remitenteNombre!!,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colorDeRemitente(mensaje.remitente.orEmpty()),
                        // Pulsar el nombre abre su perfil (con una selección en marcha, no: ahí pulsar marca).
                        modifier = Modifier.clickable(enabled = onAutor != null && autor != null && !seleccionActiva) {
                            if (autor != null) onAutor?.invoke(autor, mensaje.remitenteNombre!!)
                        },
                    )
                    Spacer(Modifier.height(2.dp))
                }
                if (mensaje.replyTo != null) {
                    val cita = mensaje.cita
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            // Tocar la cita lleva al original, como en el 1:1.
                            .clickable { mensaje.replyTo?.let(onIrACita) },
                    ) {
                        Row(Modifier.height(IntrinsicSize.Min)) {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                if (cita != null) {
                                    Text(
                                        text = cita.texto,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.chat_reply_gone),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontStyle = FontStyle.Italic,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                val colorEnlace = MaterialTheme.colorScheme.primary
                val encuesta = mensaje.encuesta
                val adjunto = mensaje.attachment
                if (mensaje.borradoRemoto) {
                    Text(
                        stringResource(
                            when {
                                outgoing && mensaje.borradoPorOtro -> R.string.lapida_moderador
                                outgoing -> R.string.lapida_propia
                                else -> R.string.lapida_ajena
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (adjunto != null) {
                    // La nota de voz de grupo (§8): la provisional mientras se
                    // envía, y después la burbuja de audio del 1:1.
                    when {
                        adjunto.preparando != null -> BurbujaProvisional(mensaje, adjunto)
                        reproductor != null && Multimedia.esAudio(adjunto.name) && adjunto.enApp() -> {
                            BurbujaAudio(attachment = adjunto, reproductor = reproductor, cargar = cargarAdjunto, cache = cacheMiniaturas)
                            // «Transcribir» (§9): solo la nota recibida en Ogg Opus.
                            if (!outgoing && adjunto.name.endsWith(".opus", ignoreCase = true)) {
                                TranscripcionNota(traduccion, mensaje.id, remitente = mensaje.remitente) { cargarAdjunto(adjunto.id) }
                            }
                        }
                        // En un grupo no viaja otro adjunto: si llegara, su nombre.
                        else -> Text(adjunto.name, style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (encuesta != null) {
                    // La encuesta de otro se puede traducir: pregunta y opciones (§7.2).
                    EncuestaBurbuja(encuesta, onVotar, traduccion.takeIf { !outgoing }, mensaje.remitente)
                } else ConTraduccion(
                    // Si esta traducido (§7.2): original, raya, traduccion y su etiqueta.
                    traduccion.takeIf { !outgoing }, mensaje.id, es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.TIPO_TEXTO, mensaje.body, onEnlace = onEnlace,
                ) {
                if (mensaje.menciones.isNotEmpty()) {
                    // Menciones (1.19.0): «@» + el nombre local, en color; los
                    // enlaces del resto del texto siguen siendo tocables.
                    val tu = stringResource(R.string.group_you)
                    val colorMencion = MaterialTheme.colorScheme.primary
                    val cuerpo = remember(mensaje.body, mensaje.menciones, colorEnlace, colorMencion, tu, palabraTodos) {
                        textoConMenciones(mensaje.body, mensaje.menciones, tu, palabraTodos, colorMencion, colorEnlace, onEnlace)
                    }
                    Text(resaltarBusqueda(cuerpo, busqueda, fondoResaltado(coincidenciaActual)), style = MaterialTheme.typography.bodyMedium)
                } else if (lugarDe(mensaje.body) != null) {
                    TarjetaLugar(lugarDe(mensaje.body)!!)
                } else if (tieneEnlaces(mensaje.body)) {
                    val cuerpo = remember(mensaje.body, colorEnlace) {
                        textoConEnlaces(mensaje.body, colorEnlace, onEnlace)
                    }
                    Text(resaltarBusqueda(cuerpo, busqueda, fondoResaltado(coincidenciaActual)), style = MaterialTheme.typography.bodyMedium)
                } else if (busqueda.isNotBlank()) {
                    Text(
                        resaltarBusqueda(androidx.compose.ui.text.AnnotatedString(mensaje.body), busqueda, fondoResaltado(coincidenciaActual)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text(mensaje.body, style = MaterialTheme.typography.bodyMedium)
                }
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = mensaje.time,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MarcasMensaje(mensaje)
                    if (mensaje.editado) {
                        Text("  ·  " + stringResource(R.string.editado_marca), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (outgoing) {
                        // "Entregado a n/m", no el estado plano del 1:1: en un
                        // grupo la entrega es por miembro y por partes.
                        val entrega = mensaje.entrega
                        val etiqueta = when {
                            // No había nadie más en el grupo al enviarlo: no salió hacia nadie y no saldrá.
                            mensaje.sinDestinatarios -> stringResource(R.string.group_sin_nadie)
                            entrega == null -> stringResource(R.string.chat_state_queued)
                            entrega.first >= entrega.second ->
                                stringResource(R.string.chat_state_acked)
                            else -> stringResource(R.string.group_delivered, entrega.first, entrega.second)
                        }
                        Text(
                            text = "  ·  $etiqueta",
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                mensaje.state == MessageState.ACKED -> colorVerificado
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }

        DropdownMenu(expanded = menuMensaje, onDismissRequest = { menuMensaje = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.msg_reply)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_responder) },
                onClick = { menuMensaje = false; onReply(mensaje) },
            )
            // Responder en privado (1.14.0): solo a lo que dijo otro miembro.
            if (!outgoing && mensaje.remitente != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.group_reply_private)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_identidad) },
                    onClick = { menuMensaje = false; onResponderEnPrivado(mensaje) },
                )
            }
            // El cuerpo de una nota de voz es el nombre de su fichero: no es texto que copiar.
            if (mensaje.body.isNotBlank() && mensaje.attachment == null) {
                DropdownMenuItem(
                    // Con traduccion a la vista, «Copiar» se llama «Copiar original»: sigue copiando el original (§8.1).
                    text = { Text(stringResource(if (traducible != null && traduccion?.hechas?.containsKey(mensaje.id to traducible.first) == true) R.string.traduccion_copiar_original else R.string.msg_copy)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_copiar) },
                    onClick = {
                        menuMensaje = false
                        copiarSensible(context, mensaje.body)
                    },
                )
                if (traducible != null) {
                    ElementosMenuTraduccion(traduccion, mensaje.id, traducible.first, traducible.second, conOriginal = false) { menuMensaje = false }
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_select_text)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_texto) },
                    onClick = { menuMensaje = false; onSeleccionar(mensaje.body) },
                )
            }
            // Reenviar y seleccionar varios, como en el 1:1 (pedido del
            // usuario, 05-09-2026): al grupo le faltaban.
            DropdownMenuItem(
                text = { Text(stringResource(R.string.msg_forward)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_reenviar) },
                onClick = { menuMensaje = false; onPedirReenvio(mensaje) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.msg_seleccionar)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_seleccion) },
                onClick = { menuMensaje = false; onEmpezarSeleccion() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(if (mensaje.fijado) R.string.msg_desfijar else R.string.msg_fijar)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_fijado) },
                onClick = { menuMensaje = false; onFijar(mensaje, !mensaje.fijado) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(if (mensaje.pendiente) R.string.msg_quitar_pendiente else R.string.msg_pendiente)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_marca) },
                onClick = { menuMensaje = false; onPendiente(mensaje, !mensaje.pendiente) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.msg_recordar)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
                onClick = { menuMensaje = false; onRecordar(mensaje) },
            )
            if (outgoing) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.group_resend_to)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_reenviar) },
                    onClick = { menuMensaje = false; onPedirReenvioCopia(mensaje) },
                )
            }
            // Eliminar para todos lo de OTRO: admin y moderadores (1.19.0).
            if (!outgoing && soyPrivilegiado && !mensaje.borradoRemoto && mensaje.encuesta == null && mensaje.remitente != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_eliminar_todos), color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_borrar) },
                    onClick = { menuMensaje = false; onEliminarParaTodos(mensaje) },
                )
            }
            if (outgoing && !mensaje.borradoRemoto && mensaje.encuesta == null && puedoEditar) {
                // Una nota de voz no se edita; eliminarla para todos, sí.
                if (mensaje.attachment == null) DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_editar)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_renombrar) },
                    onClick = { menuMensaje = false; onEditar(mensaje) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_eliminar_todos), color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_borrar) },
                    onClick = { menuMensaje = false; onEliminarParaTodos(mensaje) },
                )
            }
            if (mensaje.encuesta?.puedoCerrar == true) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.encuesta_cerrar)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_seleccion) },
                    onClick = { menuMensaje = false; onCerrarEncuesta() },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.msg_delete), color = MaterialTheme.colorScheme.error) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_borrar) },
                onClick = { menuMensaje = false; onPedirBorrado(mensaje) },
            )
            // La fila de emojis, como en el 1:1. En grupo cuesta lo mismo que
            // un mensaje: una copia por miembro, medido en
            // ReaccionesGrupoJvmTest.
            if (puedoReaccionar) Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                for (e in EMOJIS_REACCION_GRUPO) {
                    Text(
                        text = e,
                        fontSize = 22.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { menuMensaje = false; onReaccionar(e) }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
    // «Traducir del ruso» (§7.2), bajo la burbuja; el remitente es el miembro, para recordar su idioma.
    if (traducible != null && lugarDe(traducible.second) == null) {
        ChipTraduccion(traduccion, mensaje.id, traducible.first, traducible.second, remitente = mensaje.remitente)
    }
    // Las fichas: aqui la cuenta importa mas que en el 1:1, porque son varias
    // personas. La de cada uno se suma; nadie borra la de nadie.
    if (mensaje.reacciones.isNotEmpty()) {
        Row(
            Modifier.padding(top = 2.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (r in mensaje.reacciones) {
                Surface(
                    color = if (r.mia) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.clickable { onReaccionar(r.emoji) },
                ) {
                    Row(
                        Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(r.emoji, fontSize = 13.sp)
                        if (r.cuantas > 1) {
                            Spacer(Modifier.width(3.dp))
                            Text(
                                r.cuantas.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

/** Los mismos seis del 1:1. */
private val EMOJIS_REACCION_GRUPO = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

/** Mismo tinte que PeerAvatar: derivado del peer_id, no del nombre. */
@Composable
private fun colorDeRemitente(peerId: String): Color {
    val hue = (peerId.take(6).toIntOrNull(16) ?: 0) % 360
    return Color.hsv(hue.toFloat(), 0.55f, 0.65f)
}

@Composable
private fun BannerInvitacion(miembros: Int, admin: String, onAceptar: () -> Unit, onRechazar: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(12.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .padding(16.dp),
    ) {
        Text(
            stringResource(R.string.group_invite_banner, admin),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.group_privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // 2.15 (§8): el coste con los numeros de ESTE grupo, antes de entrar.
        // Un sobre de texto son 1201 B; los que ya estan dentro, mas yo.
        if (miembros > 1) {
            val copias = miembros
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.group_join_cost, miembros + 1, copias, (copias * 1201 + 1023) / 1024),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row {
            Button(onClick = onAceptar) { Text(stringResource(R.string.group_accept)) }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onRechazar) { Text(stringResource(R.string.group_decline)) }
        }
    }
}

@Composable
private fun BannerTexto(texto: String, tint: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(texto, style = MaterialTheme.typography.bodySmall, color = tint)
    }
}

/** Selector de contactos con tope, compartido por crear grupo y añadir. */
@Composable
fun ElegirContactosDialog(
    titulo: String,
    contactos: List<ContactUi>,
    maximo: Int,
    confirmar: String,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    extra: @Composable () -> Unit = {},
) {
    var elegidos by remember { mutableStateOf(setOf<String>()) }
    // O117 (§19.9): la píldora con el filtro sin tildes; lo elegido se queda
    // elegido aunque el filtro lo esconda.
    var filtro by remember { mutableStateOf("") }
    val visibles = contactos.filtrarPorNombre(filtro) { it.name }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(titulo) },
        text = {
            Column {
                extra()
                if (contactos.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    PildoraFiltro(filtro, { filtro = it })
                    if (visibles.isEmpty()) SinCoincidencias()
                }
                if (contactos.isEmpty()) {
                    Text(
                        stringResource(R.string.group_no_eligible),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(visibles, key = { it.peerId }) { contacto ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        elegidos = if (contacto.peerId in elegidos) {
                                            elegidos - contacto.peerId
                                        } else if (elegidos.size < maximo) {
                                            elegidos + contacto.peerId
                                        } else {
                                            elegidos
                                        }
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = contacto.peerId in elegidos,
                                    onCheckedChange = null,
                                    enabled = contacto.peerId in elegidos || elegidos.size < maximo,
                                )
                                Text(
                                    contacto.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(elegidos.toList()) },
                enabled = elegidos.isNotEmpty(),
            ) { Text(confirmar) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun ConfirmacionSimple(
    titulo: String,
    cuerpo: String,
    confirmar: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(titulo) },
        text = { Text(cuerpo, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmar, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** La cabecera de dia del grupo. Misma pieza que en el 1:1, mismo criterio. */
@Composable
private fun SeparadorDiaGrupo(createdAt: Double) {
    val hoy = diaLocalDe(System.currentTimeMillis() / 1000.0)
    val dia = diaLocalDe(createdAt)
    val etiqueta = when (dia) {
        hoy -> stringResource(R.string.fecha_hoy)
        hoy - 1 -> stringResource(R.string.fecha_ayer)
        else -> remember(dia) {
            java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.getDefault())
                .format(java.util.Date((createdAt * 1000).toLong()))
        }
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(
            text = etiqueta,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

/** 2.15 (docs/diseno-grupos-200.md §3.4): puede faltar algo de este autor; se va solo cuando llega. */
@Composable
private fun SeparadorHuecoGrupo(autor: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.HorizontalDivider(
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Text(
            text = stringResource(R.string.group_hueco, autor),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        androidx.compose.material3.HorizontalDivider(
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

/** «Mensajes nuevos» en el grupo: donde te quedaste. */
@Composable
private fun SeparadorNuevosGrupo() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.HorizontalDivider(
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = stringResource(R.string.chat_mensajes_nuevos),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        androidx.compose.material3.HorizontalDivider(
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Una nota de voz de grupo ya grabada y con su burbuja provisional, a la espera de que se confirme su coste (§14.9). */
private class NotaGrupoPendiente(
    val id: String,
    val nombre: String,
    val datos: ByteArray,
    val duracionMs: Int,
    val coste: CosteNotaVoz?,
)
