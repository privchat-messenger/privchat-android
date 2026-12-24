package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import es.secureaudit.privchat.BuildConfig
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import es.secureaudit.privchat.chat.Bateria
import es.secureaudit.privchat.chat.PestanaUi
import es.secureaudit.privchat.chat.PestanasState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import es.secureaudit.privchat.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.secureaudit.privchat.chat.CanalPropioUi
import es.secureaudit.privchat.chat.ClipUi
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.HistoriasAutorUi
import es.secureaudit.privchat.chat.GrupoUi
import es.secureaudit.privchat.chat.SuscripcionUi
import es.secureaudit.p2pmsg.transport.TorStatus
import androidx.compose.foundation.text.selection.SelectionContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    contacts: List<ContactUi>,
    /** Mis notas (1.17.0): el chat con uno mismo, fila fija arriba; null = sin motor. */
    notas: ContactUi? = null,
    // Historias del perfil (2.9.0, docs/diseno-reels.md §11): la fila de
    // circulos encima de la lista. Todo local; ver HistoriasUi.kt.
    historias: List<HistoriasAutorUi> = emptyList(),
    misHistorias: List<ClipUi> = emptyList(),
    filaHistorias: Boolean = false,
    miPeerId: String = "",
    miNombre: String = "",
    miFoto: ByteArray? = null,
    onPublicarHistoria: () -> Unit = {},
    onVerMisHistorias: () -> Unit = {},
    onVerHistorias: (Int) -> Unit = {},
    hasTestPeer: Boolean,
    snackbarHostState: SnackbarHostState,
    onOpenChat: (String) -> Unit,
    onAddContact: (invitation: String, name: String) -> Unit,
    onScanQr: () -> Unit,
    onCreateTestPeer: () -> Unit,
    onOpenIdentity: () -> Unit,
    /**
     * Traer una identidad de otro teléfono (1.23.0). Solo se ofrece en el
     * estado vacío: importar reemplaza la identidad de este teléfono, y ahí
     * es donde no hay nada que perder.
     */
    onImportarMudanza: () -> Unit = {},
    /** Lista vacía (2.22.1): «Invitar con un enlace» abre las invitaciones con la nueva ya pedida. */
    onInvitarConEnlace: () -> Unit = {},
    /** Restaurado de una copia (docs/diseno-copia-periodica.md §5.1.7): la tarjeta, hasta cerrarla. */
    restauracion: es.secureaudit.privchat.chat.RestauracionUi? = null,
    copia: AccionesCopia? = null,
    /** Ajustes (1.12.0), separados de Mi identidad. */
    onOpenAjustes: () -> Unit = {},
    /** Conversaciones por peer, para la búsqueda global. Solo se lee aquí. */
    conversations: Map<String, List<es.secureaudit.privchat.chat.MessageUi>> = emptyMap(),
    /** Codigo recien escaneado: abre el dialogo con el puesto para nombrarlo. */
    invitacionEscaneada: String? = null,
    onDescartarEscaneo: () -> Unit = {},
    grupos: List<GrupoUi> = emptyList(),
    onOpenGroup: (String) -> Unit = {},
    onCreateGroup: (nombre: String, miembros: List<String>) -> Unit = { _, _ -> },
    // Acciones del menu contextual (pulsacion larga sobre una fila). Son las
    // mismas del menu «Más» de dentro del chat: la lista es donde uno esta
    // cuando quiere hacer limpieza, y entrar chat a chat para eso cansa.
    onRenameContact: (String, String) -> Unit = { _, _ -> },
    onSetContactEphemeral: (String, Int?) -> Unit = { _, _ -> },
    onVerifyContact: (String) -> Unit = {},
    onClearChat: (String) -> Unit = {},
    onDeleteContact: (String) -> Unit = {},
    onRenameGroup: (String, String) -> Unit = { _, _ -> },
    onSetGroupEphemeral: (String, Int?) -> Unit = { _, _ -> },
    onLeaveGroup: (String) -> Unit = {},
    onDeleteGroup: (String) -> Unit = {},
    // Canales: los propios (publicas) y los suscritos (lees).
    canalesPropios: List<CanalPropioUi> = emptyList(),
    suscripciones: List<SuscripcionUi> = emptyList(),
    onOpenCanal: (canalId: String, propio: Boolean) -> Unit = { _, _ -> },
    onCrearCanal: (nombre: String, descripcion: String) -> Unit = { _, _ -> },
    onSuscribirse: (String) -> Unit = {},
    onRenameCanal: (String, String) -> Unit = { _, _ -> },
    onSetCanalEphemeral: (String, Int?) -> Unit = { _, _ -> },
    onVaciarCanal: (String) -> Unit = {},
    onBorrarCanalPropio: (String) -> Unit = {},
    onBorrarSuscripcion: (String) -> Unit = {},
    /** Invitacion de canal recien escaneada: abre el dialogo de unirse. */
    canalEscaneado: String? = null,
    onDescartarCanalEscaneado: () -> Unit = {},
    // Pestañas de la lista (docs/diseno-pestanas.md).
    pestanas: PestanasState = PestanasState(),
    onSeleccionarPestana: (String) -> Unit = {},
    onCrearPestana: (String) -> Unit = {},
    onRenombrarPestana: (String, String) -> Unit = { _, _ -> },
    onBorrarPestana: (String) -> Unit = {},
    onToggleChatPestana: (pestanaId: String, chatId: String, dentro: Boolean) -> Unit = { _, _, _ -> },
    // Comodidad de la lista: silenciar, fijar, archivar y el borrador. Todo
    // local, nada de esto viaja ni se le notifica a nadie.
    estadoChats: Map<String, es.secureaudit.p2pmsg.storage.SecureStorage.EstadoChat> = emptyMap(),
    onSilenciarChat: (chatId: String, silenciado: Boolean) -> Unit = { _, _ -> },
    onFijarChat: (chatId: String, fijado: Boolean) -> Unit = { _, _ -> },
    onArchivarChat: (chatId: String, archivado: Boolean) -> Unit = { _, _ -> },
    /** O115 (§19.9): abrir el chat de un mensaje encontrado, buscando y en ese mensaje (hit, consulta). */
    onAbrirEnMensaje: (BusquedaLista.Hit, String) -> Unit = { _, _ -> },
) {
    var addingContact by remember { mutableStateOf(false) }
    // La tarjeta de version nueva del APK directo (lote de endurecimiento,
    // punto 4): VersionNueva decide si hay algo que decir; aqui solo se pinta,
    // y «Ir a descargas» pasa por el mismo aviso que un enlace de un mensaje.
    val avisoVersion by es.secureaudit.privchat.chat.VersionNueva.aviso.collectAsState()
    var enlaceVersion by remember { mutableStateOf<String?>(null) }
    var creandoGrupo by remember { mutableStateOf(false) }
    var creandoCanal by remember { mutableStateOf(false) }
    var uniendoseACanal by remember { mutableStateOf(false) }
    var buscando by remember { mutableStateOf(false) }
    var consulta by remember { mutableStateOf("") }

    // Objetivos de los dialogos del menu contextual; null = cerrado.
    var renombrandoContacto by remember { mutableStateOf<ContactUi?>(null) }
    var renombrandoGrupo by remember { mutableStateOf<GrupoUi?>(null) }
    var efimeroContacto by remember { mutableStateOf<ContactUi?>(null) }
    var efimeroGrupo by remember { mutableStateOf<GrupoUi?>(null) }
    /** (id, es un grupo) de la conversacion a vaciar. */
    var vaciando by remember { mutableStateOf<String?>(null) }
    var borrandoContacto by remember { mutableStateOf<ContactUi?>(null) }
    var saliendoDeGrupo by remember { mutableStateOf<GrupoUi?>(null) }
    var borrandoGrupo by remember { mutableStateOf<GrupoUi?>(null) }
    var renombrandoCanal by remember { mutableStateOf<SuscripcionUi?>(null) }
    var efimeroCanal by remember { mutableStateOf<SuscripcionUi?>(null) }
    var vaciandoCanal by remember { mutableStateOf<String?>(null) }
    /** (canal_id, es propio) del canal o suscripcion a borrar. */
    var borrandoCanal by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var creandoPestana by remember { mutableStateOf(false) }
    var renombrandoPestana by remember { mutableStateOf<PestanaUi?>(null) }
    var borrandoPestana by remember { mutableStateOf<PestanaUi?>(null) }
    /** chat_id cuya pertenencia a pestañas se esta editando. */
    var pestanasDeChat by remember { mutableStateOf<String?>(null) }

    // O115 (§19.9): buscando, los chats salen por su NOMBRE (sin mayúsculas ni
    // tildes, BusquedaTexto) y los mensajes que contienen la palabra van aparte,
    // debajo («Mensajes»). Todo local: recorre lo ya descifrado en este aparato.
    val resultados = remember(contacts, consulta) {
        contacts.filter { BusquedaLista.nombreCoincide(it.name, consulta) }
    }
    val gruposFiltrados = remember(grupos, consulta) {
        grupos.filter { BusquedaLista.nombreCoincide(it.nombre, consulta) }
    }
    val propiosFiltrados = remember(canalesPropios, consulta) {
        canalesPropios.filter { BusquedaLista.nombreCoincide(it.nombre, consulta) }
    }
    val suscripcionesFiltradas = remember(suscripciones, consulta) {
        suscripciones.filter { BusquedaLista.nombreCoincide(it.nombre, consulta) || BusquedaLista.nombreCoincide(it.nombreOficial, consulta) }
    }
    val mensajesEncontrados = remember(buscando, consulta, conversations, contacts, grupos, canalesPropios, suscripciones, notas) {
        if (!buscando || consulta.isBlank()) {
            emptyList()
        } else {
            val chats = buildList {
                notas?.let { add(BusquedaLista.Chat(it.peerId, 'c', it.name, conversations[it.peerId].orEmpty())) }
                contacts.forEach { add(BusquedaLista.Chat(it.peerId, 'c', it.name, conversations[it.peerId].orEmpty())) }
                grupos.forEach { add(BusquedaLista.Chat(it.groupId, 'g', it.nombre, conversations[it.groupId].orEmpty())) }
                canalesPropios.forEach { add(BusquedaLista.Chat(it.canalId, 'k', it.nombre, publicaciones = it.publicaciones, propio = true)) }
                suscripciones.forEach { add(BusquedaLista.Chat(it.canalId, 'k', it.nombre, publicaciones = it.posts)) }
            }
            BusquedaLista.mensajes(chats, consulta)
        }
    }

    // La pestaña elegida es estado LOCAL de la pantalla (2.24.0,
    // docs/diagnostico-fluidez-calculadora.md §3.4.1): el toque la cambia en
    // el mismo fotograma y el motor la guarda después. Sigue a la del motor
    // cuando esta cambia por su cuenta (al borrar la pestaña activa, al
    // recrearse la actividad), porque la clave del `remember` es la suya.
    var activaElegida by remember(pestanas.activa) { mutableStateOf(pestanas.activa) }
    val elegirPestana: (String) -> Unit = { id ->
        activaElegida = id
        onSeleccionarPestana(id)
    }
    // Filtro de pestaña, encima del de busqueda. Buscando, la pestaña se
    // ignora a proposito: buscar es encontrar, filtrar es pasear.
    val activa = if (buscando) PestanasState.TODO else activaElegida
    val chatsDeActiva = pestanas.personalizadas.firstOrNull { it.id == activa }?.chats
    fun estadoDe(id: String) = estadoChats[id] ?: EstadoChatVacio
    /**
     * Un chat archivado se cae de todas las pestañas menos la suya. Buscando
     * sí sale: archivar es dejar de verlo al pasear, no esconderlo de quien
     * lo busca por su nombre.
     */
    fun pasaPestana(id: String, unread: Int, tipo: Char): Boolean {
        val archivado = estadoDe(id).archivado
        if (activa == PestanasState.ARCHIVADOS) return archivado
        if (archivado && !buscando) return false
        return when (activa) {
            // Los miembros de grupos sin conversacion ('m') no salen en «Todo»
            // ni en «Contactos»: tienen su pestaña (2.15, §8). Buscando, si.
            PestanasState.TODO -> tipo != 'm' || buscando
            PestanasState.NO_LEIDOS -> unread > 0
            PestanasState.CONTACTOS -> tipo == 'c' || (tipo == 'm' && buscando)
            PestanasState.GRUPOS -> tipo == 'g'
            PestanasState.CANALES -> tipo == 'k'
            PestanasState.MIEMBROS -> tipo == 'm'
            else -> chatsDeActiva?.contains(id) == true
        }
    }
    /** Conocido por un grupo, sin conversacion privada ni nombre puesto por mi: un miembro suelto. */
    fun tipoDe(c: ContactUi): Char =
        if (c.viaGrupo != null && c.lastMessage == null && c.unread == 0 && c.nombreAutomatico) 'm' else 'c'
    val hayMiembrosSueltos = remember(resultados) { resultados.any { tipoDe(it) == 'm' } }
    // Los cuatro filtros solo se rehacen cuando cambia algo de lo que miran
    // (§3.4.1): un `ChatState` nuevo del motor que no toca la lista, o una
    // recomposición por otra causa, ya no los recorre enteros otra vez.
    val contactosVisibles = remember(resultados, activa, buscando, estadoChats, chatsDeActiva) {
        resultados.filter { pasaPestana(it.peerId, it.unread, tipoDe(it)) }
    }
    val gruposVisibles = remember(gruposFiltrados, activa, buscando, estadoChats, chatsDeActiva) {
        gruposFiltrados.filter { pasaPestana(it.groupId, it.unread, 'g') }
    }
    val propiosVisibles = remember(propiosFiltrados, activa, buscando, estadoChats, chatsDeActiva) {
        propiosFiltrados.filter { pasaPestana(it.canalId, 0, 'k') }
    }
    val suscripcionesVisibles = remember(suscripcionesFiltradas, activa, buscando, estadoChats, chatsDeActiva) {
        suscripcionesFiltradas.filter { pasaPestana(it.canalId, it.unread, 'k') }
    }
    val enTodo = activa == PestanasState.TODO

    // O118 (16-11): una sola lista, contactos, grupos, canales y Mis notas
    // mezclados y ordenados por la última actividad (lo más reciente arriba),
    // como WhatsApp y Telegram; las pestañas son las que separan. Mis notas se
    // mezcla en «Todo» (y buscando, si su nombre coincide); en «Contactos»
    // sigue fija arriba, como siempre. Las invitaciones de grupo pendientes de
    // aceptar van las primeras tras los fijados: son una pregunta que espera
    // respuesta y antes se veían arriba sin buscarlas (los grupos iban encima).
    val notasEnLista = notas != null && (
        if (buscando) consulta.isBlank() || BusquedaTexto.coincide(notas.name, consulta) else enTodo
        )
    val filas: List<FilaChat> = remember(
        contactosVisibles, gruposVisibles, propiosVisibles, suscripcionesVisibles, conversations, notas, notasEnLista,
    ) {
        val todas = buildList {
            if (notasEnLista && notas != null) add(FilaChat.Notas(notas, conversations[notas.peerId]?.lastOrNull()?.createdAt ?: 0.0))
            contactosVisibles.forEach { add(FilaChat.Contacto(it, conversations[it.peerId]?.lastOrNull()?.createdAt ?: 0.0)) }
            gruposVisibles.forEach { add(FilaChat.Grupo(it, conversations[it.groupId]?.lastOrNull()?.createdAt ?: 0.0)) }
            propiosVisibles.forEach { add(FilaChat.Propio(it, it.publicaciones.lastOrNull()?.fechaSegundos ?: it.creadoEn)) }
            suscripcionesVisibles.forEach { add(FilaChat.Suscrito(it, it.posts.lastOrNull()?.fechaSegundos ?: it.creadoEn)) }
        }
        BusquedaLista.porActividad(todas, { it.actividad }, { it is FilaChat.Grupo && it.grupo.pendienteAceptar })
    }
    // Los fijados suben a una seccion propia arriba del todo, como en las apps
    // de siempre, y se caen de la lista para no salir dos veces. Solo en «Todo»
    // y sin buscar: reordenar unos resultados de busqueda o una pestaña ya
    // filtrada confunde mas de lo que ayuda.
    val ordenar = enTodo && !buscando
    fun esFijado(id: String) = ordenar && estadoDe(id).fijado
    val fijadas = filas.filter { esFijado(it.id) }
    val hayFijados = fijadas.isNotEmpty()
    val sueltas = if (hayFijados) filas.filterNot { esFijado(it.id) } else filas
    /** Hay algo archivado en alguna parte: solo entonces sale su pestaña. */
    val hayArchivados = estadoChats.values.any { it.archivado }

    /** Una fila de la lista única (O118), con las mismas acciones que antes tenía cada sección. */
    @Composable
    fun FilaDeChat(fila: FilaChat) {
        when (fila) {
            is FilaChat.Notas -> ContactRow(
                fila.contacto,
                propio = true,
                onClick = { onOpenChat(fila.contacto.peerId) },
                hora = conversations[fila.contacto.peerId]?.lastOrNull()?.time.orEmpty(),
                onVaciar = { vaciando = fila.contacto.peerId },
                onPestanas = { pestanasDeChat = fila.contacto.peerId },
                estado = estadoDe(fila.contacto.peerId),
                onSilenciar = { onSilenciarChat(fila.contacto.peerId, it) },
                onFijar = { onFijarChat(fila.contacto.peerId, it) },
                onArchivar = { onArchivarChat(fila.contacto.peerId, it) },
            )
            is FilaChat.Contacto -> {
                val contact = fila.contacto
                ContactRow(
                    contact,
                    onClick = { onOpenChat(contact.peerId) },
                    hora = conversations[contact.peerId]?.lastOrNull()?.time.orEmpty(),
                    onRenombrar = { renombrandoContacto = contact },
                    onEfimero = { efimeroContacto = contact },
                    onVerificar = { onVerifyContact(contact.peerId) },
                    onVaciar = { vaciando = contact.peerId },
                    onBorrar = { borrandoContacto = contact },
                    onPestanas = { pestanasDeChat = contact.peerId },
                    estado = estadoDe(contact.peerId),
                    onSilenciar = { onSilenciarChat(contact.peerId, it) },
                    onFijar = { onFijarChat(contact.peerId, it) },
                    onArchivar = { onArchivarChat(contact.peerId, it) },
                )
            }
            is FilaChat.Grupo -> {
                val grupo = fila.grupo
                GrupoRow(
                    grupo,
                    onClick = { onOpenGroup(grupo.groupId) },
                    onRenombrar = { renombrandoGrupo = grupo },
                    onEfimero = { efimeroGrupo = grupo },
                    onVaciar = { vaciando = grupo.groupId },
                    onSalir = { saliendoDeGrupo = grupo },
                    onBorrar = { borrandoGrupo = grupo },
                    onPestanas = { pestanasDeChat = grupo.groupId },
                    estado = estadoDe(grupo.groupId),
                    onSilenciar = { onSilenciarChat(grupo.groupId, it) },
                    onFijar = { onFijarChat(grupo.groupId, it) },
                    onArchivar = { onArchivarChat(grupo.groupId, it) },
                )
            }
            is FilaChat.Propio -> {
                val canal = fila.canal
                CanalRow(
                    nombre = canal.nombre,
                    id = canal.canalId,
                    foto = canal.foto,
                    preview = textoDeListaDeCanal(canal.publicaciones) ?: canal.descripcion,
                    propio = true,
                    unread = 0,
                    onClick = { onOpenCanal(canal.canalId, true) },
                    onBorrar = { borrandoCanal = canal.canalId to true },
                    onPestanas = { pestanasDeChat = canal.canalId },
                    estado = estadoDe(canal.canalId),
                    onSilenciar = { onSilenciarChat(canal.canalId, it) },
                    onFijar = { onFijarChat(canal.canalId, it) },
                    onArchivar = { onArchivarChat(canal.canalId, it) },
                )
            }
            is FilaChat.Suscrito -> {
                val canal = fila.canal
                CanalRow(
                    nombre = canal.nombre,
                    id = canal.canalId,
                    foto = canal.foto,
                    preview = textoDeListaDeCanal(canal.posts) ?: canal.descripcion,
                    propio = false,
                    unread = canal.unread,
                    onClick = { onOpenCanal(canal.canalId, false) },
                    onRenombrar = { renombrandoCanal = canal },
                    onEfimero = { efimeroCanal = canal },
                    onVaciar = { vaciandoCanal = canal.canalId },
                    onBorrar = { borrandoCanal = canal.canalId to false },
                    onPestanas = { pestanasDeChat = canal.canalId },
                    estado = estadoDe(canal.canalId),
                    onSilenciar = { onSilenciarChat(canal.canalId, it) },
                    onFijar = { onFijarChat(canal.canalId, it) },
                    onArchivar = { onArchivarChat(canal.canalId, it) },
                )
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (buscando) {
                // O115 (§19.9): la píldora flotante de la búsqueda del chat.
                PildoraBusqueda(
                    consulta = consulta,
                    onConsulta = { consulta = it },
                    posicion = null,
                    puedeAnterior = false,
                    puedeSiguiente = false,
                    onAnterior = {},
                    onSiguiente = {},
                    onCalendario = null,
                    onCerrar = {
                        buscando = false
                        consulta = ""
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.SemiBold) },
                    actions = {
                        // Iconos y no texto (1.12.0): con Ajustes son tres
                        // acciones y en texto no caben; cada una lleva su
                        // descripcion para TalkBack. IconButton de 40dp, no
                        // TextButton: el area de toque la da el boton y el
                        // icono se queda a su tamaño (guia-iconos.md §3).
                        if (contacts.isNotEmpty()) {
                            IconButton(onClick = { buscando = true }, modifier = Modifier.size(40.dp)) {
                                IconoUi(R.drawable.ic_buscar, stringResource(R.string.chat_search))
                            }
                        }
                        IconButton(onClick = onOpenIdentity, modifier = Modifier.size(40.dp)) {
                            IconoUi(R.drawable.ic_identidad, stringResource(R.string.contacts_my_identity))
                        }
                        IconButton(onClick = onOpenAjustes, modifier = Modifier.size(40.dp)) {
                            IconoUi(R.drawable.ic_ajustes, stringResource(R.string.ajustes_titulo))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                )
            }
        },
        floatingActionButton = {
            // El unico punto de crear: contacto, grupo, canal o unirse. Los
            // botones de las cabeceras de seccion se fueron con las pestañas
            // (docs/diseno-pestanas.md).
            // En la lista vacía las acciones ya están en pantalla (2.22.1): sobra.
            if (contacts.isNotEmpty() || grupos.isNotEmpty() || canalesPropios.isNotEmpty() || suscripciones.isNotEmpty()) Box {
                var menuNuevo by remember { mutableStateOf(false) }
                ExtendedFloatingActionButton(
                    onClick = { menuNuevo = true },
                    text = { Text(stringResource(R.string.fab_nuevo)) },
                    icon = {},
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
                DropdownMenu(expanded = menuNuevo, onDismissRequest = { menuNuevo = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.fab_nuevo_contacto)) },
                        leadingIcon = { IconoDecorativo(R.drawable.ic_anadir_persona) },
                        onClick = { menuNuevo = false; addingContact = true },
                    )
                    // Un grupo sin contactos no se puede crear; el porque ya
                    // lo dice el dialogo de crear grupo cuando corresponde.
                    if (contacts.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.fab_nuevo_grupo)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_grupo) },
                            onClick = { menuNuevo = false; creandoGrupo = true },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.fab_nuevo_canal)) },
                        leadingIcon = { IconoDecorativo(R.drawable.ic_canal) },
                        onClick = { menuNuevo = false; creandoCanal = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.fab_unirse_canal)) },
                        leadingIcon = { IconoDecorativo(R.drawable.ic_unirse) },
                        onClick = { menuNuevo = false; uniendoseACanal = true },
                    )
                    // Un directo para contactos (docs/diseno-llamadas-grupo-y-directos.md §10): no es de
                    // ningún chat, así que se empieza desde aquí. A quién se puede avisar lo dice su diálogo.
                    if (contacts.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.directo_contactos)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_microfono) },
                            onClick = { menuNuevo = false; VistaSala.eligiendoDirecto = true },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(Modifier.padding(innerPadding).fillMaxSize()) {
        // Android limitando la app rompe la entrega en segundo plano sin
        // avisar (visto en hardware real). El aviso de Mi identidad exigia
        // ademas una autoprueba fallida, y nadie pasaba por alli: aqui, en
        // la pantalla que todo el mundo ve, hasta que el usuario lo arregle.
        // La línea del estado de Tor bajo la barra, como en el iPhone (O78 de
        // docs/diseno-apariencia.md): de los mismos flujos que Ajustes →
        // Conexión, y solo mientras no esté publicado y alcanzable. Se puede
        // apagar en Ajustes → Apariencia. La banda de batería va aparte.
        if (es.secureaudit.privchat.ui.theme.LocalApariencia.current.estadoTor) {
            val servicios = es.secureaudit.privchat.chat.AppServices.current()
            val tor = servicios?.torStatus?.collectAsState()?.value
            val torAlcanzable = servicios?.torAlcanzable?.collectAsState()?.value ?: false
            if (tor != null && (tor !is TorStatus.Online || !torAlcanzable)) {
                EstadoTorLista(tor, torAlcanzable)
                androidx.compose.material3.HorizontalDivider()
            }
        }
        val contexto = LocalContext.current
        val res = LocalResources.current
        var bateriaRestringida by remember { mutableStateOf(Bateria.restringida(contexto)) }
        val duenoCiclo = LocalLifecycleOwner.current
        DisposableEffect(duenoCiclo) {
            val obs = LifecycleEventObserver { _, evento ->
                if (evento == Lifecycle.Event.ON_RESUME) {
                    bateriaRestringida = Bateria.restringida(contexto)
                }
            }
            duenoCiclo.lifecycle.addObserver(obs)
            onDispose { duenoCiclo.lifecycle.removeObserver(obs) }
        }
        if (bateriaRestringida) {
            // El texto y el botón en una fila mientras quepan; si no (letra
            // grande, ruso), el botón baja debajo del texto en vez de dejarlo
            // en una columna de una letra por línea (2.22.1, visto al probar
            // la lista vacía con font_scale 1.3 a 360 dp). Mismo texto, mismo
            // botón, misma acción.
            androidx.compose.foundation.layout.FlowRow(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f))
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.End,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.battery_banner_lista),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f).widthIn(min = 160.dp).padding(vertical = 4.dp),
                )
                TextButton(onClick = { Bateria.abrirAjustes(contexto) }) {
                    Text(stringResource(R.string.battery_warning_action), textAlign = TextAlign.End)
                }
            }
        }
        // La fila de pestañas (docs/diseno-pestanas.md). Buscando se oculta:
        // la busqueda es global y los chips solo confundirian.
        if (!buscando) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val fijas = listOf(
                    PestanasState.TODO to stringResource(R.string.pestana_todo),
                    PestanasState.NO_LEIDOS to stringResource(R.string.pestana_no_leidos),
                    PestanasState.CONTACTOS to stringResource(R.string.pestana_contactos),
                    PestanasState.GRUPOS to stringResource(R.string.pestana_grupos),
                    PestanasState.CANALES to stringResource(R.string.pestana_canales),
                )
                for ((id, etiqueta) in fijas) {
                    ChipPestana(
                        etiqueta = etiqueta,
                        seleccionada = activaElegida == id,
                        onClick = { elegirPestana(id) },
                    )
                }
                // «Archivados» solo cuando hay algo dentro, o cuando ya estas
                // en ella: si no, seria un chip que nunca lleva a nada.
                if (hayArchivados || activaElegida == PestanasState.ARCHIVADOS) {
                    ChipPestana(
                        etiqueta = stringResource(R.string.pestana_archivados),
                        seleccionada = activaElegida == PestanasState.ARCHIVADOS,
                        onClick = { elegirPestana(PestanasState.ARCHIVADOS) },
                    )
                }
                // «Miembros de grupos» (2.15, §8): igual, solo si hay alguno.
                if (hayMiembrosSueltos || activaElegida == PestanasState.MIEMBROS) {
                    ChipPestana(
                        etiqueta = stringResource(R.string.pestana_miembros),
                        seleccionada = activaElegida == PestanasState.MIEMBROS,
                        onClick = { elegirPestana(PestanasState.MIEMBROS) },
                    )
                }
                for (p in pestanas.personalizadas) {
                    ChipPestana(
                        etiqueta = p.nombre,
                        seleccionada = activaElegida == p.id,
                        onClick = { elegirPestana(p.id) },
                        onRenombrar = { renombrandoPestana = p },
                        onBorrar = { borrandoPestana = p },
                    )
                }
                ChipPestana(
                    etiqueta = "+",
                    seleccionada = false,
                    onClick = { creandoPestana = true },
                )
            }
        }
        // Los canales cuentan para el estado vacio: son independientes de
        // los contactos, y quien solo lee un canal no tiene por que ver
        // "aun no tienes contactos" tapandole lo suyo.
        if (contacts.isEmpty() && grupos.isEmpty() && canalesPropios.isEmpty() && suscripciones.isEmpty()) {
            // La tarjeta de version nueva tambien sin contactos: quien acaba de
            // instalar el APK directo es justo quien mas tarde se enteraria.
            avisoVersion?.let { aviso ->
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    TarjetaVersionNueva(
                        nombre = aviso.second,
                        onVer = { enlaceVersion = res.getString(R.string.version_nueva_url) },
                        onOcultar = { es.secureaudit.privchat.chat.VersionNueva.ocultar(contexto) },
                    )
                }
            }
            // Restaurado de una copia sin contactos (o con todos borrados): la
            // tarjeta tambien aqui, que la lista vacia no la pinta.
            if (restauracion != null) TarjetaRestauracion(restauracion, onCerrar = { copia?.cerrarTarjetaRestauracion() })
            EmptyContacts(
                hasTestPeer = hasTestPeer,
                onImportarMudanza = onImportarMudanza,
                onScanQr = onScanQr,
                onCreateTestPeer = onCreateTestPeer,
                onAddContact = { addingContact = true },
                onCrearCanal = { creandoCanal = true },
                onUnirseCanal = { uniendoseACanal = true },
                onInvitarConEnlace = onInvitarConEnlace,
                modifier = Modifier.weight(1f),
            )
        } else if (buscando && consulta.isNotBlank() && filas.isEmpty() && mensajesEncontrados.isEmpty()) {
            Box(
                Modifier.weight(1f).fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.contacts_search_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (!buscando && !enTodo && filas.isEmpty()) {
            // La pestaña activa no tiene nada que enseñar.
            Box(
                Modifier.weight(1f).fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(
                        if (activa == PestanasState.NO_LEIDOS) R.string.pestana_sin_leer_vacia else R.string.pestana_vacia,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(es.secureaudit.privchat.ui.theme.LocalApariencia.current.densidad.separacionLista.dp),
            ) {
                // Grupos encima de los contactos: son pocos y una invitacion
                // pendiente tiene que verse sin buscarla. Las cabeceras solo
                // en «Todo»: en una pestaña filtrada sobran, y sus botones de
                // crear se fueron al FAB (diseno-pestanas.md).
                // Los fijados, arriba del todo y mezclando tipos: es donde la
                // gente los busca. Dentro siguen agrupados por clase, que es
                // el idioma del resto de la pantalla.
                // Mis notas (1.17.0): fila fija arriba en «Todo» y en
                // «Contactos», fuera de la busqueda; ya esta arriba, asi que
                // tampoco entra en los fijados.
                // Historias (2.9.0): la fila de circulos, solo en «Todo» y sin
                // busqueda; no ocupa sitio si nadie tiene nada y no se pidio.
                if (restauracion != null && consulta.isBlank() && enTodo) {
                    item(key = "restauracion") { TarjetaRestauracion(restauracion, onCerrar = { copia?.cerrarTarjetaRestauracion() }) }
                }
                avisoVersion?.let { aviso ->
                    if (consulta.isBlank() && enTodo) {
                        item(key = "version-nueva") {
                            TarjetaVersionNueva(
                                nombre = aviso.second,
                                onVer = { enlaceVersion = res.getString(R.string.version_nueva_url) },
                                onOcultar = { es.secureaudit.privchat.chat.VersionNueva.ocultar(contexto) },
                            )
                        }
                    }
                }
                if (consulta.isBlank() && enTodo && (filaHistorias || historias.isNotEmpty() || misHistorias.isNotEmpty())) {
                    item(key = "historias-fila") {
                        FilaHistorias(
                            historias, misHistorias, miPeerId, miNombre, miFoto,
                            onPublicar = onPublicarHistoria, onVerMias = onVerMisHistorias, onVer = onVerHistorias,
                        )
                    }
                }
                // En «Contactos», Mis notas sigue fija arriba (en «Todo» va mezclada).
                if (notas != null && !buscando && activa == PestanasState.CONTACTOS) {
                    item(key = "notas-propias") { FilaDeChat(FilaChat.Notas(notas, 0.0)) }
                }
                if (hayFijados) {
                    item(key = "cabecera-fijados") {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                            SectionLabel(stringResource(R.string.seccion_fijados))
                        }
                    }
                    items(fijadas, key = { "f-" + it.clave }) { FilaDeChat(it) }
                    if (sueltas.isNotEmpty()) {
                        item(key = "cabecera-chats") {
                            Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                                SectionLabel(stringResource(R.string.busqueda_lista_chats))
                            }
                        }
                    }
                }
                // Buscando con texto: «Chats» (por su nombre) y «Mensajes» (O115).
                val conConsulta = buscando && consulta.isNotBlank()
                if (conConsulta && sueltas.isNotEmpty()) {
                    item(key = "cabecera-busqueda-chats") {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                            SectionLabel(stringResource(R.string.busqueda_lista_chats))
                        }
                    }
                }
                items(sueltas, key = { it.clave }) { FilaDeChat(it) }
                if (conConsulta && mensajesEncontrados.isNotEmpty()) {
                    item(key = "cabecera-mensajes") {
                        Box(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 2.dp)) {
                            SectionLabel(stringResource(R.string.busqueda_lista_mensajes, mensajesEncontrados.size))
                        }
                    }
                    items(mensajesEncontrados, key = { "m-" + it.chatId + "-" + it.mensajeId + "-" + it.seq }) { hit ->
                        MensajeEncontradoRow(
                            hit = hit,
                            consulta = consulta,
                            foto = when (hit.tipo) {
                                'g' -> grupos.firstOrNull { it.groupId == hit.chatId }?.foto
                                'k' -> canalesPropios.firstOrNull { it.canalId == hit.chatId }?.foto
                                    ?: suscripciones.firstOrNull { it.canalId == hit.chatId }?.foto
                                else -> (contacts.firstOrNull { it.peerId == hit.chatId } ?: notas?.takeIf { it.peerId == hit.chatId })?.foto
                            },
                            onClick = { onAbrirEnMensaje(hit, consulta) },
                        )
                    }
                }
                if (enTodo && !buscando && BuildConfig.DEBUG && !hasTestPeer && !es.secureaudit.privchat.chat.ScreenshotMode.on) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
                            TextButton(onClick = onCreateTestPeer) { Text(stringResource(R.string.contacts_create_test_peer)) }
                        }
                    }
                }
            }
        }
        }
    }

    enlaceVersion?.let { url ->
        val contextoEnlace = LocalContext.current
        AvisoEnlaceDialog(
            url = url,
            onAbrir = {
                enlaceVersion = null
                runCatching {
                    contextoEnlace.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)),
                    )
                }
            },
            onCopiar = {
                enlaceVersion = null
                copiarSensible(contextoEnlace, url)
            },
            onDismiss = { enlaceVersion = null },
        )
    }

    if (addingContact || invitacionEscaneada != null) {
        AddContactDialog(
            invitacionInicial = invitacionEscaneada.orEmpty(),
            onScanQr = {
                addingContact = false
                onScanQr()
            },
            onDismiss = {
                addingContact = false
                onDescartarEscaneo()
            },
            onConfirm = { invitation, name ->
                addingContact = false
                onAddContact(invitation, name)
            },
        )
    }

    if (creandoGrupo) {
        CrearGrupoDialog(
            contactos = contacts,
            onDismiss = { creandoGrupo = false },
            onConfirm = { nombre, miembros ->
                creandoGrupo = false
                onCreateGroup(nombre, miembros)
            },
        )
    }

    if (creandoCanal) {
        CrearCanalDialog(
            onDismiss = { creandoCanal = false },
            onConfirm = { nombre, desc ->
                creandoCanal = false
                onCrearCanal(nombre, desc)
            },
        )
    }

    if (uniendoseACanal || canalEscaneado != null) {
        UnirseACanalDialog(
            inicial = canalEscaneado.orEmpty(),
            onScanQr = {
                uniendoseACanal = false
                onScanQr()
            },
            onDismiss = {
                uniendoseACanal = false
                onDescartarCanalEscaneado()
            },
            onConfirm = { texto ->
                uniendoseACanal = false
                onDescartarCanalEscaneado()
                onSuscribirse(texto)
            },
        )
    }

    // ---------------- Dialogos del menu contextual ----------------

    renombrandoContacto?.let { c ->
        RenombrarDialog(
            actual = c.name,
            explicacion = stringResource(R.string.chat_rename_explanation),
            onDismiss = { renombrandoContacto = null },
            onConfirm = { nuevo ->
                renombrandoContacto = null
                onRenameContact(c.peerId, nuevo)
            },
        )
    }
    renombrandoGrupo?.let { g ->
        RenombrarDialog(
            actual = g.nombre,
            explicacion = stringResource(R.string.group_rename_explanation, g.nombreOficial),
            onDismiss = { renombrandoGrupo = null },
            onConfirm = { nuevo ->
                renombrandoGrupo = null
                onRenameGroup(g.groupId, nuevo)
            },
        )
    }
    efimeroContacto?.let { c ->
        EfimeroDialog(
            actual = c.ephemeralTtl,
            explicacion = stringResource(R.string.ephemeral_explanation),
            onDismiss = { efimeroContacto = null },
            onPick = { ttl ->
                efimeroContacto = null
                onSetContactEphemeral(c.peerId, ttl)
            },
        )
    }
    efimeroGrupo?.let { g ->
        EfimeroDialog(
            actual = g.ephemeralTtl,
            explicacion = stringResource(R.string.group_ephemeral_explanation),
            onDismiss = { efimeroGrupo = null },
            onPick = { ttl ->
                efimeroGrupo = null
                onSetGroupEphemeral(g.groupId, ttl)
            },
        )
    }
    vaciando?.let { id ->
        ConfirmarDialog(
            titulo = stringResource(R.string.chat_clear_title),
            cuerpo = stringResource(R.string.chat_clear_text),
            boton = stringResource(R.string.chat_clear_confirm),
            onConfirm = {
                vaciando = null
                onClearChat(id)
            },
            onDismiss = { vaciando = null },
        )
    }
    borrandoContacto?.let { c ->
        ConfirmarDialog(
            titulo = stringResource(R.string.chat_delete_title, c.name),
            cuerpo = stringResource(R.string.chat_delete_explanation),
            boton = stringResource(R.string.chat_delete_confirm),
            onConfirm = {
                borrandoContacto = null
                onDeleteContact(c.peerId)
            },
            onDismiss = { borrandoContacto = null },
        )
    }
    saliendoDeGrupo?.let { g ->
        ConfirmarDialog(
            titulo = stringResource(R.string.group_menu_leave),
            cuerpo = stringResource(R.string.group_leave_confirm),
            boton = stringResource(R.string.group_menu_leave),
            onConfirm = {
                saliendoDeGrupo = null
                onLeaveGroup(g.groupId)
            },
            onDismiss = { saliendoDeGrupo = null },
        )
    }
    borrandoGrupo?.let { g ->
        ConfirmarDialog(
            titulo = stringResource(R.string.group_menu_delete),
            cuerpo = stringResource(
                if (g.soyAdmin && g.estado == "activo") {
                    R.string.group_delete_admin_confirm
                } else {
                    R.string.group_delete_confirm
                },
            ),
            boton = stringResource(R.string.group_menu_delete),
            onConfirm = {
                borrandoGrupo = null
                onDeleteGroup(g.groupId)
            },
            onDismiss = { borrandoGrupo = null },
        )
    }
    renombrandoCanal?.let { s ->
        RenombrarDialog(
            actual = s.nombre,
            explicacion = stringResource(R.string.group_rename_explanation, s.nombreOficial),
            onDismiss = { renombrandoCanal = null },
            onConfirm = { nuevo ->
                renombrandoCanal = null
                onRenameCanal(s.canalId, nuevo)
            },
        )
    }
    efimeroCanal?.let { s ->
        EfimeroDialog(
            actual = s.ephemeralTtl,
            explicacion = stringResource(R.string.canal_ephemeral_explicacion),
            onDismiss = { efimeroCanal = null },
            onPick = { ttl ->
                efimeroCanal = null
                onSetCanalEphemeral(s.canalId, ttl)
            },
        )
    }
    vaciandoCanal?.let { id ->
        ConfirmarDialog(
            titulo = stringResource(R.string.chat_clear_title),
            cuerpo = stringResource(R.string.canal_vaciar_texto),
            boton = stringResource(R.string.chat_clear_confirm),
            onConfirm = {
                vaciandoCanal = null
                onVaciarCanal(id)
            },
            onDismiss = { vaciandoCanal = null },
        )
    }
    if (creandoPestana) {
        PestanaNombreDialog(
            titulo = stringResource(R.string.pestana_nueva),
            onDismiss = { creandoPestana = false },
            onConfirm = { nombre ->
                creandoPestana = false
                onCrearPestana(nombre)
            },
        )
    }
    renombrandoPestana?.let { p ->
        PestanaNombreDialog(
            titulo = stringResource(R.string.chat_rename_title),
            inicial = p.nombre,
            onDismiss = { renombrandoPestana = null },
            onConfirm = { nombre ->
                renombrandoPestana = null
                onRenombrarPestana(p.id, nombre)
            },
        )
    }
    borrandoPestana?.let { p ->
        ConfirmarDialog(
            titulo = stringResource(R.string.pestana_borrar),
            cuerpo = stringResource(R.string.pestana_borrar_texto),
            boton = stringResource(R.string.pestana_borrar),
            onConfirm = {
                borrandoPestana = null
                onBorrarPestana(p.id)
            },
            onDismiss = { borrandoPestana = null },
        )
    }
    pestanasDeChat?.let { chatId ->
        AlertDialog(
            onDismissRequest = { pestanasDeChat = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.pestana_menu)) },
            text = {
                Column {
                    if (pestanas.personalizadas.isEmpty()) {
                        Text(
                            stringResource(R.string.pestana_menu_vacio),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    for (p in pestanas.personalizadas) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = chatId in p.chats,
                                onCheckedChange = { dentro -> onToggleChatPestana(p.id, chatId, dentro) },
                            )
                            Text(p.nombre, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    TextButton(onClick = { creandoPestana = true }) {
                        Text(stringResource(R.string.pestana_nueva))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pestanasDeChat = null }) { Text(stringResource(R.string.chat_close)) }
            },
        )
    }

    borrandoCanal?.let { (id, esPropio) ->
        ConfirmarDialog(
            titulo = stringResource(if (esPropio) R.string.canal_borrar else R.string.canal_borrar_suscripcion),
            cuerpo = stringResource(
                if (esPropio) R.string.canal_borrar_texto else R.string.canal_borrar_suscripcion_texto,
            ),
            boton = stringResource(if (esPropio) R.string.canal_borrar else R.string.canal_borrar_suscripcion),
            onConfirm = {
                borrandoCanal = null
                if (esPropio) onBorrarCanalPropio(id) else onBorrarSuscripcion(id)
            },
            onDismiss = { borrandoCanal = null },
        )
    }
}

@Composable
private fun RenombrarDialog(
    actual: String,
    explicacion: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var nombre by remember { mutableStateOf(actual) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.chat_rename_title)) },
        text = {
            Column {
                Text(
                    explicacion,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = nombre,
                    onValueChange = { nombre = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(nombre) },
                enabled = nombre.isNotBlank(),
            ) { Text(stringResource(R.string.chat_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun EfimeroDialog(
    actual: Int?,
    explicacion: String,
    onDismiss: () -> Unit,
    onPick: (Int?) -> Unit,
) {
    val opciones = listOf(
        R.string.ephemeral_off to null,
        R.string.ephemeral_1h to 60 * 60,
        R.string.ephemeral_24h to 24 * 60 * 60,
        R.string.ephemeral_7d to 7 * 24 * 60 * 60,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.chat_ephemeral_menu)) },
        text = {
            Column {
                Text(
                    explicacion,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                opciones.forEach { (etiqueta, segundos) ->
                    val activa = actual == segundos
                    TextButton(onClick = { onPick(segundos) }) {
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
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun ConfirmarDialog(
    titulo: String,
    cuerpo: String,
    boton: String,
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
                Text(boton, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GrupoRow(
    grupo: GrupoUi,
    onClick: () -> Unit,
    previewOverride: String? = null,
    resaltar: String = "",
    onRenombrar: () -> Unit = {},
    onEfimero: () -> Unit = {},
    onVaciar: () -> Unit = {},
    onSalir: () -> Unit = {},
    onBorrar: () -> Unit = {},
    onPestanas: () -> Unit = {},
    estado: es.secureaudit.p2pmsg.storage.SecureStorage.EstadoChat = EstadoChatVacio,
    onSilenciar: (Boolean) -> Unit = {},
    onFijar: (Boolean) -> Unit = {},
    onArchivar: (Boolean) -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    Box {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = { menu = true })
            // El relleno de la densidad de Ajustes → Apariencia (cómoda: 14).
            .padding(es.secureaudit.privchat.ui.theme.LocalApariencia.current.densidad.rellenoFila.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PeerAvatar(grupo.groupId, grupo.nombre, foto = grupo.foto)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = grupo.nombre,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                when {
                    grupo.pendienteAceptar ->
                        Chip(stringResource(R.string.group_invited_chip), MaterialTheme.colorScheme.tertiary)
                    grupo.estado == "salido" ->
                        Chip(stringResource(R.string.group_left_chip), MaterialTheme.colorScheme.error)
                    grupo.soyAdmin ->
                        Chip(stringResource(R.string.group_admin_chip), MaterialTheme.colorScheme.primary)
                }
                if (grupo.ephemeralTtl != null) {
                    Spacer(Modifier.width(4.dp))
                    Chip(stringResource(R.string.chip_ephemeral), MaterialTheme.colorScheme.secondary)
                }
                if (grupo.pendientes > 0) {
                    Spacer(Modifier.width(4.dp))
                    Chip(stringResource(R.string.chip_pendientes, grupo.pendientes), MaterialTheme.colorScheme.tertiary)
                }
                // Me mencionan y no lo he leido (1.19.0).
                if (grupo.mencionesSinLeer > 0) {
                    Spacer(Modifier.width(4.dp))
                    Chip("@", MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(2.dp))
            val sinLeer = grupo.unread > 0 && previewOverride == null
            val hayBorrador = previewOverride == null && estado.borrador.isNotEmpty()
            val textoPreview = when {
                previewOverride != null -> previewOverride
                hayBorrador -> stringResource(R.string.lista_borrador, estado.borrador)
                else -> grupo.lastMessage
                    ?: stringResource(R.string.group_members_count, grupo.miembrosActivos)
            }
            // Ajustes → Apariencia → «Vista previa»: oculta también el borrador. Lo encontrado al buscar se ve siempre.
            if (previewOverride != null || es.secureaudit.privchat.ui.theme.LocalApariencia.current.vistaPrevia) {
                Text(
                    text = resaltarCoincidencia(textoPreview, resaltar),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (sinLeer) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontWeight = if (sinLeer) FontWeight.SemiBold else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        MarcasComodidad(estado)
        if (grupo.unread > 0) {
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (grupo.unread > 99) "99+" else grupo.unread.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }

    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        MenuComodidad(estado, onSilenciar, onFijar, onArchivar) { menu = false }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.pestana_menu)) },
            leadingIcon = { IconoDecorativo(R.drawable.ic_pestanas) },
            onClick = { menu = false; onPestanas() },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.group_menu_rename)) },
            leadingIcon = { IconoDecorativo(R.drawable.ic_renombrar) },
            onClick = { menu = false; onRenombrar() },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_ephemeral_menu)) },
            leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
            onClick = { menu = false; onEfimero() },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_clear)) },
            leadingIcon = { IconoDecorativo(R.drawable.ic_escoba) },
            onClick = { menu = false; onVaciar() },
        )
        // El admin no sale (sin el, la lista se congela); el que ya salio
        // tampoco. Mismo criterio que el menu de dentro del grupo.
        if (!grupo.soyAdmin && grupo.estado == "activo") {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(R.string.group_menu_leave),
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                leadingIcon = { IconoDecorativo(R.drawable.ic_salir) },
                onClick = { menu = false; onSalir() },
            )
        }
        if (grupo.soyAdmin || grupo.estado != "activo") {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(R.string.group_menu_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                leadingIcon = { IconoDecorativo(R.drawable.ic_borrar) },
                onClick = { menu = false; onBorrar() },
            )
        }
    }
    }
}

/**
 * Un chip de la fila de pestañas. Hecho a mano y no con FilterChip para
 * poder darle pulsacion larga (renombrar/eliminar) a las personalizadas
 * con el mismo aspecto que las fijas.
 */
@Composable
private fun ChipPestana(
    etiqueta: String,
    seleccionada: Boolean,
    onClick: () -> Unit,
    onRenombrar: (() -> Unit)? = null,
    onBorrar: (() -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Text(
            etiqueta,
            style = MaterialTheme.typography.labelLarge,
            color = if (seleccionada) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier
                .background(
                    if (seleccionada) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    RoundedCornerShape(10.dp),
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = if (onRenombrar != null || onBorrar != null) {
                        { menu = true }
                    } else {
                        null
                    },
                )
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (onRenombrar != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.chat_rename)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_renombrar) },
                    onClick = { menu = false; onRenombrar() },
                )
            }
            if (onBorrar != null) {
                DropdownMenuItem(
                    text = {
                        Text(stringResource(R.string.pestana_borrar), color = MaterialTheme.colorScheme.error)
                    },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_borrar) },
                    onClick = { menu = false; onBorrar() },
                )
            }
        }
    }
}

/** Nombre de una pestaña, para crear o renombrar. */
@Composable
private fun PestanaNombreDialog(
    titulo: String,
    inicial: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var nombre by remember { mutableStateOf(inicial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(titulo) },
        text = {
            OutlinedTextField(
                value = nombre,
                onValueChange = { nombre = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(nombre) },
                enabled = nombre.isNotBlank(),
            ) { Text(stringResource(R.string.chat_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Una fila de canal en la lista, propio o suscrito. La pulsacion larga
 * despliega las mismas acciones que el «Más» de dentro del canal, como en
 * contactos y grupos. */
@Composable
private fun CanalRow(
    nombre: String,
    id: String,
    preview: String,
    propio: Boolean,
    unread: Int,
    onClick: () -> Unit,
    /** La foto del canal, o null (la inicial). */
    foto: ByteArray? = null,
    onRenombrar: () -> Unit = {},
    onEfimero: () -> Unit = {},
    onVaciar: () -> Unit = {},
    onBorrar: () -> Unit = {},
    onPestanas: () -> Unit = {},
    estado: es.secureaudit.p2pmsg.storage.SecureStorage.EstadoChat = EstadoChatVacio,
    onSilenciar: (Boolean) -> Unit = {},
    onFijar: (Boolean) -> Unit = {},
    onArchivar: (Boolean) -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    Box {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = { menu = true })
            // El relleno de la densidad de Ajustes → Apariencia (cómoda: 14).
            .padding(es.secureaudit.privchat.ui.theme.LocalApariencia.current.densidad.rellenoFila.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PeerAvatar(id, nombre, foto = foto)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = nombre,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                if (propio) {
                    Chip(stringResource(R.string.canal_chip_propio), MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(2.dp))
            // Ajustes → Apariencia → «Vista previa»: oculta también el borrador.
            if (es.secureaudit.privchat.ui.theme.LocalApariencia.current.vistaPrevia) {
                Text(
                    text = if (estado.borrador.isNotEmpty()) {
                        stringResource(R.string.lista_borrador, estado.borrador)
                    } else preview.ifBlank {
                        stringResource(if (propio) R.string.canal_vacio_propio else R.string.canal_vacio_suscrito)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (unread > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (unread > 0) FontWeight.SemiBold else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        MarcasComodidad(estado)
        if (unread > 0) {
            Spacer(Modifier.width(10.dp))
            // TalkBack: el numero suelto no dice que es; la insignia entera
            // se anuncia como "N sin leer".
            val descInsignia = stringResource(R.string.badge_sin_leer, unread)
            Box(
                Modifier
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)
                    .padding(horizontal = 7.dp, vertical = 3.dp)
                    .clearAndSetSemantics { contentDescription = descInsignia },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (unread > 99) "99+" else unread.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }

    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        MenuComodidad(estado, onSilenciar, onFijar, onArchivar) { menu = false }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.pestana_menu)) },
            leadingIcon = { IconoDecorativo(R.drawable.ic_pestanas) },
            onClick = { menu = false; onPestanas() },
        )
        if (!propio) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.group_menu_rename)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_renombrar) },
                onClick = { menu = false; onRenombrar() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_ephemeral_menu)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
                onClick = { menu = false; onEfimero() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_clear)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_escoba) },
                onClick = { menu = false; onVaciar() },
            )
        }
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(if (propio) R.string.canal_borrar else R.string.canal_borrar_suscripcion),
                    color = MaterialTheme.colorScheme.error,
                )
            },
            leadingIcon = { IconoDecorativo(R.drawable.ic_borrar) },
            onClick = { menu = false; onBorrar() },
        )
    }
    }
}

/** Crear un canal: nombre, descripcion y EL COSTE del publicador dicho antes
 * de crear — pagas lectores × sondeos, y tu dispositivo tiene que estar
 * encendido para que el canal responda. */
@Composable
private fun CrearCanalDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var nombre by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.canal_crear_titulo)) },
        text = {
            Column {
                OutlinedTextField(
                    value = nombre,
                    onValueChange = { nombre = it },
                    label = { Text(stringResource(R.string.canal_nombre_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text(stringResource(R.string.canal_desc_label)) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.canal_coste_nota),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(nombre, desc) },
                enabled = nombre.isNotBlank(),
            ) { Text(stringResource(R.string.canal_crear_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Unirse a un canal pegando su invitacion, con el aviso del lector (§2 del
 * diseño): el publicador no sabra quien eres, pero si cuando su canal se lee. */
@Composable
private fun UnirseACanalDialog(
    inicial: String = "",
    onScanQr: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var texto by remember { mutableStateOf(inicial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.canal_unirse_titulo)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.canal_unirse_explicacion),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                // Como en añadir contacto: escanear es el camino normal; el
                // campo de texto queda para invitaciones pegadas.
                Button(onClick = onScanQr, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.contacts_scan_qr))
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = texto,
                    onValueChange = { texto = it },
                    label = { Text(stringResource(R.string.canal_invitacion_field)) },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(texto) },
                enabled = texto.isNotBlank(),
            ) { Text(stringResource(R.string.canal_unirse_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * Crear un grupo: nombre, miembros y el precio dicho ANTES de crear — cada
 * mensaje sale una vez por miembro, y los miembros podran conocer tu
 * direccion .onion. La app no decide por el usuario; le dice el coste donde
 * decide, que es el criterio de toda la casa.
 */
@Composable
private fun CrearGrupoDialog(
    contactos: List<ContactUi>,
    onDismiss: () -> Unit,
    onConfirm: (String, List<String>) -> Unit,
) {
    var nombre by remember { mutableStateOf("") }
    var elegidos by remember { mutableStateOf(setOf<String>()) }
    val maximo = es.secureaudit.p2pmsg.protocol.Grupo.MAX_MIEMBROS_PRODUCTO - 1
    // O117 (§19.9): la píldora con el filtro sin tildes; lo elegido sigue elegido aunque se esconda.
    var filtro by remember { mutableStateOf("") }
    val visibles = contactos.filtrarPorNombre(filtro) { it.name }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.group_create_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = nombre,
                    onValueChange = { nombre = it },
                    label = { Text(stringResource(R.string.group_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.group_pick_members, maximo),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                PildoraFiltro(filtro, { filtro = it })
                if (visibles.isEmpty()) SinCoincidencias()
                androidx.compose.foundation.lazy.LazyColumn(
                    modifier = Modifier.heightIn(max = 260.dp),
                ) {
                    items(visibles, key = { it.peerId }) { contacto ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    elegidos = when {
                                        contacto.peerId in elegidos -> elegidos - contacto.peerId
                                        elegidos.size < maximo -> elegidos + contacto.peerId
                                        else -> elegidos
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.Checkbox(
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
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.group_cost_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 2.15 (docs/diseno-grupos-200.md §3.1): pasar de 16 exige que
                // todos lean el regimen grande; se dice antes de intentarlo.
                if (elegidos.size + 1 > es.secureaudit.p2pmsg.protocol.Grupo.UMBRAL_GRANDE) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.group_grande_nota),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(nombre, elegidos.toList()) },
                enabled = nombre.isNotBlank() && elegidos.isNotEmpty(),
            ) { Text(stringResource(R.string.group_create_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * Pone en **negrita** las apariciones de [termino] dentro de [texto], sin
 * distinguir mayúsculas. Se usa para resaltar la coincidencia de la búsqueda
 * en el fragmento del mensaje. Con [termino] vacío devuelve el texto tal cual.
 */
private fun resaltarCoincidencia(texto: String, termino: String): AnnotatedString {
    if (termino.isBlank()) return AnnotatedString(texto)
    return buildAnnotatedString {
        var desde = 0
        while (true) {
            val i = texto.indexOf(termino, desde, ignoreCase = true)
            if (i < 0) {
                append(texto.substring(desde))
                break
            }
            append(texto.substring(desde, i))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                append(texto.substring(i, i + termino.length))
            }
            desde = i + termino.length
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
/** El estado por defecto: ni silenciado, ni fijado, ni archivado, sin borrador. */
private val EstadoChatVacio = es.secureaudit.p2pmsg.storage.SecureStorage.EstadoChat()

/**
 * Las tres entradas de comodidad del menu de una fila, iguales para
 * contactos, grupos y canales. Nada de esto viaja: son ajustes de esta
 * pantalla y de este telefono.
 */
@Composable
private fun MenuComodidad(
    estado: es.secureaudit.p2pmsg.storage.SecureStorage.EstadoChat,
    onSilenciar: (Boolean) -> Unit,
    onFijar: (Boolean) -> Unit,
    onArchivar: (Boolean) -> Unit,
    cerrar: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Text(stringResource(if (estado.fijado) R.string.chat_desfijar else R.string.chat_fijar))
        },
        leadingIcon = { IconoDecorativo(R.drawable.ic_fijado) },
        onClick = { cerrar(); onFijar(!estado.fijado) },
    )
    DropdownMenuItem(
        text = {
            Text(stringResource(if (estado.silenciado) R.string.chat_desilenciar else R.string.chat_silenciar))
        },
        leadingIcon = { IconoDecorativo(R.drawable.ic_silenciado) },
        onClick = { cerrar(); onSilenciar(!estado.silenciado) },
    )
    DropdownMenuItem(
        text = {
            Text(stringResource(if (estado.archivado) R.string.chat_desarchivar else R.string.chat_archivar))
        },
        leadingIcon = { IconoDecorativo(R.drawable.ic_archivar) },
        onClick = { cerrar(); onArchivar(!estado.archivado) },
    )
}

/**
 * Una línea con el punto y el estado de Tor; al tocarla se ve la dirección.
 * La misma que `EstadoTorTelefono` del iPhone (PantallaPrincipal.kt de la
 * común): fondo `surfaceContainer`, punto de 9 dp, `bodySmall` en el color
 * del texto secundario. Los textos son los de Ajustes → Conexión.
 */
@Composable
private fun EstadoTorLista(tor: TorStatus, alcanzable: Boolean) {
    var verDireccion by remember { mutableStateOf(false) }
    val texto = when (tor) {
        is TorStatus.Online -> when {
            verDireccion -> tor.onionAddress
            alcanzable -> stringResource(R.string.identity_tor_online)
            else -> stringResource(R.string.identity_tor_comprobando)
        }
        is TorStatus.Bootstrapping -> stringResource(R.string.identity_tor_bootstrapping)
        is TorStatus.Stopped -> stringResource(R.string.identity_tor_stopped)
        is TorStatus.Unavailable -> stringResource(R.string.identity_tor_unavailable)
        is TorStatus.Failed -> stringResource(R.string.identity_tor_failed)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable { if (tor is TorStatus.Online) verDireccion = !verDireccion }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(9.dp).background(
                when (tor) {
                    is TorStatus.Online -> if (alcanzable) colorVerificado else MaterialTheme.colorScheme.onSurfaceVariant
                    is TorStatus.Failed, is TorStatus.Unavailable -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                CircleShape,
            ),
        )
        Spacer(Modifier.width(10.dp))
        SelectionContainer {
            Text(
                texto,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

/**
 * Los marcadores de la fila: fijado y silenciado. Van juntos y pequeños, a
 * la derecha del nombre, para no competir con los chips de verificado y
 * efimero, que dicen cosas del cifrado y pesan mas.
 */
@Composable
private fun MarcasComodidad(estado: es.secureaudit.p2pmsg.storage.SecureStorage.EstadoChat) {
    // A la derecha de la fila y a 20 dp, no pegadas al nombre a 13: el
    // usuario no las distinguia en el movil (06-09-2026).
    val tinte = MaterialTheme.colorScheme.onSurfaceVariant
    if (estado.fijado) {
        Spacer(Modifier.width(10.dp))
        IconoUi(R.drawable.ic_fijado, stringResource(R.string.cd_fijado), tam = 20.dp, tinte = tinte)
    }
    if (estado.silenciado) {
        Spacer(Modifier.width(10.dp))
        IconoUi(R.drawable.ic_silenciado, stringResource(R.string.cd_silenciado), tam = 20.dp, tinte = tinte)
    }
}

@Composable
private fun ContactRow(
    contact: ContactUi,
    onClick: () -> Unit,
    previewOverride: String? = null,
    /** Mis notas (1.17.0): sin chapas y con el menu justo. */
    propio: Boolean = false,
    /** Término a resaltar en el preview; vacío = nada. */
    resaltar: String = "",
    /**
     * La hora del último mensaje («HH:mm» si es de hoy, con la fecha corta si
     * no), la misma `MessageUi.time` que pone la común; vacío = no se pinta
     * (O78 de docs/diseno-apariencia.md).
     */
    hora: String = "",
    onRenombrar: () -> Unit = {},
    onEfimero: () -> Unit = {},
    onVerificar: () -> Unit = {},
    onVaciar: () -> Unit = {},
    onBorrar: () -> Unit = {},
    onPestanas: () -> Unit = {},
    estado: es.secureaudit.p2pmsg.storage.SecureStorage.EstadoChat = EstadoChatVacio,
    onSilenciar: (Boolean) -> Unit = {},
    onFijar: (Boolean) -> Unit = {},
    onArchivar: (Boolean) -> Unit = {},
) {
    // Pulsacion larga = el menu «Más» del chat, sin entrar: la lista es donde
    // uno esta cuando quiere hacer limpieza. Se hizo tras el
    // primer uso en hardware real.
    var menu by remember { mutableStateOf(false) }
    Box {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = { menu = true })
            // El relleno de la densidad de Ajustes → Apariencia (cómoda: 14).
            .padding(es.secureaudit.privchat.ui.theme.LocalApariencia.current.densidad.rellenoFila.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PeerAvatar(contact.peerId, contact.name, foto = contact.foto)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = contact.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                if (contact.verified && !propio) Chip(stringResource(R.string.chip_verified), colorVerificado)
                if (contact.bloqueado) {
                    Spacer(Modifier.width(4.dp))
                    Chip(stringResource(R.string.chip_bloqueado), MaterialTheme.colorScheme.error)
                }
                if (contact.pendientes > 0) {
                    Spacer(Modifier.width(4.dp))
                    Chip(stringResource(R.string.chip_pendientes, contact.pendientes), MaterialTheme.colorScheme.tertiary)
                }
                if (contact.ephemeralTtl != null) {
                    Spacer(Modifier.width(4.dp))
                    Chip(stringResource(R.string.chip_ephemeral), MaterialTheme.colorScheme.secondary)
                }
            }
            Spacer(Modifier.height(2.dp))
            val sinLeer = contact.unread > 0 && previewOverride == null
            // El borrador manda sobre el ultimo mensaje: si dejaste algo a
            // medio escribir, eso es lo que quieres ver desde la lista.
            val hayBorrador = previewOverride == null && estado.borrador.isNotEmpty()
            val textoPreview = when {
                previewOverride != null -> previewOverride
                hayBorrador -> stringResource(R.string.lista_borrador, estado.borrador)
                else -> contact.lastMessage
                    ?: stringResource(if (propio) R.string.notas_subtitulo else R.string.contacts_no_messages)
            }
            // Ajustes → Apariencia → «Vista previa»: oculta también el borrador. Lo encontrado al buscar se ve siempre.
            if (previewOverride != null || es.secureaudit.privchat.ui.theme.LocalApariencia.current.vistaPrevia) {
                Text(
                    text = resaltarCoincidencia(textoPreview, resaltar),
                    style = MaterialTheme.typography.bodySmall,
                    // Con mensajes sin leer, el ultimo se resalta —color y negrita—
                    // para que la fila cante a simple vista, no solo por el numero.
                    color = if (sinLeer) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontWeight = if (sinLeer) FontWeight.SemiBold else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Bloqueado (1.14.0): sus ACK se descartan con todo lo suyo, asi que
            // «sin confirmar» no dice nada mientras dure el bloqueo.
            if (contact.pending && !contact.bloqueado) {
                Spacer(Modifier.height(4.dp))
                Chip(stringResource(R.string.chip_unconfirmed), MaterialTheme.colorScheme.error)
            }
            // 2.24.0: la sesión rota ya no se anuncia en la lista con un chip
            // rojo (docs/diseno-recuperacion-invisible.md §6: nada mientras se
            // cura). Si en un día no se cura con el contacto vivo, la banda
            // neutra T2 sale en su conversación.
            // 2.0: un contacto de la identidad de 1.x, o uno escaneado de un QR
            // compacto al que aun se le estan pidiendo las claves.
            if (contact.caducado) {
                Spacer(Modifier.height(4.dp))
                Chip(stringResource(R.string.chip_identidad_anterior), MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (contact.pendienteClaves) {
                Spacer(Modifier.height(4.dp))
                Chip(
                    stringResource(if (contact.pendienteRechazada) R.string.chip_pendiente_rechazada else R.string.chip_pendiente_claves),
                    if (contact.pendienteRechazada) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                )
            }
        }
        MarcasComodidad(estado)
        // A la derecha, la hora del último mensaje y debajo el contador de
        // sin leer, como en la común (O78): `labelSmall` en el color del
        // texto secundario.
        if (hora.isNotBlank() || contact.unread > 0) {
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                if (hora.isNotBlank()) {
                    Text(
                        text = hora,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Contador de mensajes sin leer: un circulo con el numero.
                if (contact.unread > 0) {
                    Box(
                        Modifier
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                            .defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (contact.unread > 99) "99+" else contact.unread.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }

    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        MenuComodidad(estado, onSilenciar, onFijar, onArchivar) { menu = false }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.pestana_menu)) },
            leadingIcon = { IconoDecorativo(R.drawable.ic_pestanas) },
            onClick = { menu = false; onPestanas() },
        )
        if (!propio) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_rename)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_renombrar) },
                onClick = { menu = false; onRenombrar() },
            )
            if (!contact.verified) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.chat_verify_in_person)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_verificar) },
                    onClick = { menu = false; onVerificar() },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_ephemeral_menu)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
                onClick = { menu = false; onEfimero() },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_clear)) },
            leadingIcon = { IconoDecorativo(R.drawable.ic_escoba) },
            onClick = { menu = false; onVaciar() },
        )
        if (!propio) {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(R.string.chat_delete_contact),
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                leadingIcon = { IconoDecorativo(R.drawable.ic_borrar) },
                onClick = { menu = false; onBorrar() },
            )
        }
    }
    }
}

@Composable
private fun EmptyContacts(
    hasTestPeer: Boolean,
    onImportarMudanza: () -> Unit,
    onScanQr: () -> Unit,
    onCreateTestPeer: () -> Unit,
    onAddContact: () -> Unit,
    onCrearCanal: () -> Unit,
    onUnirseCanal: () -> Unit,
    onInvitarConEnlace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // La lista vacía (2.22.1, rediseño, §4.125): una
    // cabecera que explica en dos líneas por qué hace falta una invitación, y
    // las acciones agrupadas por intención con el MISMO botón (ancho, alto e
    // icono iguales); solo «Escanear» va destacado. Con scroll, para la letra
    // grande. No cambia lo que hace cada acción, solo cómo se presenta.
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(width = 144.dp, height = 120.dp), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(
                painterResource(R.drawable.ilustracion_bienvenida_fondo), contentDescription = null,
                tint = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxSize(),
            )
            androidx.compose.material3.Icon(
                painterResource(R.drawable.ilustracion_bienvenida_trazo), contentDescription = null,
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.lista_vacia_titulo),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.lista_vacia_texto),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        GrupoBienvenida(R.drawable.ic_anadir_persona, stringResource(R.string.lista_vacia_grupo_anadir)) {
            AccionBienvenida(R.drawable.ic_invitacion, stringResource(R.string.lista_vacia_escanear), principal = true, onClick = onScanQr)
            AccionBienvenida(R.drawable.ic_copiar, stringResource(R.string.contacts_paste_invitation), onClick = onAddContact)
            AccionBienvenida(R.drawable.ic_compartir, stringResource(R.string.lista_vacia_enlace), onClick = onInvitarConEnlace)
            if (BuildConfig.DEBUG && !hasTestPeer && !es.secureaudit.privchat.chat.ScreenshotMode.on) {
                AccionBienvenida(R.drawable.ic_movil, stringResource(R.string.contacts_create_test_peer_long), onClick = onCreateTestPeer)
            }
        }
        // Los canales no necesitan contactos: el arranque también es suyo.
        GrupoBienvenida(R.drawable.ic_canal, stringResource(R.string.lista_vacia_grupo_canales)) {
            AccionBienvenida(R.drawable.ic_canal, stringResource(R.string.lista_vacia_crear_canal), onClick = onCrearCanal)
            AccionBienvenida(R.drawable.ic_unirse, stringResource(R.string.lista_vacia_unirse_canal), onClick = onUnirseCanal)
        }
        // Y aquí, y solo aquí, traer una identidad de otro teléfono: es el
        // único momento en que reemplazarla no le quita nada a nadie. Desde la
        // copia periódica acepta las dos: una mudanza o una copia.
        GrupoBienvenida(R.drawable.ic_movil, stringResource(R.string.lista_vacia_grupo_restaurar)) {
            AccionBienvenida(R.drawable.ic_guardar, stringResource(R.string.copia_restaurar), onClick = onImportarMudanza)
        }
    }
}

/** Un grupo de acciones de la bienvenida: título breve con icono y sus botones debajo. */
@Composable
private fun GrupoBienvenida(icono: Int, titulo: String, contenido: @Composable ColumnScope.() -> Unit) {
    Spacer(Modifier.height(24.dp))
    Column(Modifier.fillMaxWidth().widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconoDecorativo(icono, tam = 18.dp, tinte = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(titulo, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
        contenido()
    }
}

/**
 * Un botón de la bienvenida: a ancho completo, de al menos 52 dp, con su
 * icono a la izquierda. El principal relleno; los demás con borde. El texto
 * parte por palabras (nunca letra a letra) si la letra es grande.
 */
@Composable
private fun AccionBienvenida(icono: Int, texto: String, principal: Boolean = false, onClick: () -> Unit) {
    val forma = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    val relleno = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp)
    val dentro: @Composable RowScope.() -> Unit = {
        IconoDecorativo(icono, tam = 20.dp, tinte = androidx.compose.material3.LocalContentColor.current)
        Spacer(Modifier.width(12.dp))
        Text(texto, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
    }
    if (principal) {
        Button(onClick = onClick, modifier = forma, contentPadding = relleno, content = dentro)
    } else {
        androidx.compose.material3.OutlinedButton(onClick = onClick, modifier = forma, contentPadding = relleno, content = dentro)
    }
}

@Composable
private fun AddContactDialog(
    invitacionInicial: String = "",
    onScanQr: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var invitation by remember { mutableStateOf(invitacionInicial) }
    var name by remember { mutableStateOf("") }
    // La huella del invitador, si lo que hay en el campo se puede leer
    // (docs/diseno-enlace-invitacion.md §5.2): un enlace o un QR solo dicen
    // quién es por su huella, y aquí es donde se mira antes de añadir.
    val huella = remember(invitation) { es.secureaudit.p2pmsg.protocol.Invitation.huellaDe(invitation) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.contacts_add)) },
        text = {
            Column {
                if (huella != null) {
                    Text(
                        stringResource(R.string.contacts_link_fingerprint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        huella,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    )
                    Text(
                        stringResource(R.string.contacts_link_compare),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    stringResource(R.string.contacts_add_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                // Aviso general, no promesa (diseno-bots.md §10): una marca
                // "soy un bot" en el protocolo seria imposible de hacer
                // cumplir, y marcar solo los conocidos daria falsa confianza
                // en los no marcados. Lo honesto es decir que no se distingue.
                Text(
                    stringResource(R.string.contacts_add_bot_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = onScanQr, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.contacts_scan_qr)) }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = invitation,
                    onValueChange = { invitation = it },
                    label = { Text(stringResource(R.string.contacts_invitation_field)) },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    // Ya no es "opcional" de verdad: la invitacion no trae
                    // nombre, asi que dejarlo en blanco deja un "Peer 1a2b3c4d"
                    // que no le dice nada a nadie.
                    label = { Text(stringResource(R.string.contacts_who_is_it)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(invitation, name) },
                enabled = invitation.isNotBlank(),
            ) { Text(stringResource(R.string.contacts_add_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * «Hay una version nueva (x). Descargala de privchat.wiki», con «Ir a
 * descargas» y «Ocultar» (lote de endurecimiento, punto 4). Solo avisa: la
 * descarga y la instalacion siguen en manos de la persona.
 */
@Composable
private fun TarjetaVersionNueva(nombre: String, onVer: () -> Unit, onOcultar: () -> Unit) {
    androidx.compose.material3.Card(
        modifier = Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(stringResource(R.string.version_nueva_tarjeta, nombre), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onOcultar) { Text(stringResource(R.string.version_nueva_ocultar)) }
                TextButton(onClick = onVer) { Text(stringResource(R.string.version_nueva_ver)) }
            }
        }
    }
}

/** Una fila de la lista de chats (O118): cualquier clase de chat, con su última actividad (epoch s). */
private sealed class FilaChat(val id: String, val actividad: Double) {
    /** Clave única en la lista (un contacto y un canal no comparten id, pero por si acaso). */
    abstract val clave: String
    class Notas(val contacto: ContactUi, actividad: Double) : FilaChat(contacto.peerId, actividad) {
        override val clave get() = "n-$id"
    }
    class Contacto(val contacto: ContactUi, actividad: Double) : FilaChat(contacto.peerId, actividad) {
        override val clave get() = "c-$id"
    }
    class Grupo(val grupo: GrupoUi, actividad: Double) : FilaChat(grupo.groupId, actividad) {
        override val clave get() = "g-$id"
    }
    class Propio(val canal: CanalPropioUi, actividad: Double) : FilaChat(canal.canalId, actividad) {
        override val clave get() = "cp-$id"
    }
    class Suscrito(val canal: SuscripcionUi, actividad: Double) : FilaChat(canal.canalId, actividad) {
        override val clave get() = "cs-$id"
    }
}

/**
 * O115 (§19.9): un mensaje encontrado desde la lista. La foto del chat, su
 * nombre y la hora arriba; debajo, quién lo escribió y el trozo con la palabra
 * resaltada. Tocarlo abre el chat en ese mensaje, con la búsqueda puesta.
 */
@Composable
private fun MensajeEncontradoRow(hit: BusquedaLista.Hit, consulta: String, foto: ByteArray?, onClick: () -> Unit) {
    val fondo = fondoResaltado(actual = false)
    val tu = stringResource(R.string.group_you)
    val trozo = remember(hit, consulta) { BusquedaLista.fragmento(hit.texto, consulta) }
    val prefijo = when {
        hit.remitente == null -> "$tu: "
        hit.tipo == 'g' -> hit.remitente + ": "
        else -> ""
    }
    val texto = remember(trozo, prefijo, fondo, consulta) {
        val base = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(prefijo) }
            append(trozo)
        }
        resaltarBusqueda(base, consulta, fondo)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(es.secureaudit.privchat.ui.theme.LocalApariencia.current.densidad.rellenoFila.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PeerAvatar(hit.chatId, hit.chat, foto = foto)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    hit.chat,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    horaDeBusqueda(hit.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                texto,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** «HH:mm» si es de hoy; si no, la fecha corta («16 nov»; con el año si no es este). */
private fun horaDeBusqueda(epochSegundos: Double): String {
    val zona = java.time.ZoneId.systemDefault()
    val momento = java.time.Instant.ofEpochMilli((epochSegundos * 1000).toLong()).atZone(zona)
    val hoy = java.time.LocalDate.now(zona)
    val patron = when {
        momento.toLocalDate() == hoy -> es.secureaudit.p2pmsg.comun.FormatoDeHora.patron()
        momento.year == hoy.year -> "d MMM"
        else -> "d MMM yyyy"
    }
    return java.time.format.DateTimeFormatter.ofPattern(patron, java.util.Locale.getDefault()).format(momento)
}
