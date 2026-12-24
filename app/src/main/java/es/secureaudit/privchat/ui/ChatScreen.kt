package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import es.secureaudit.privchat.Fotos
import es.secureaudit.privchat.Attachments
import es.secureaudit.privchat.cerca.EnPersona
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import es.secureaudit.privchat.R
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.secureaudit.privchat.chat.AttachmentUi
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.MessageUi
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.content.ContextCompat
import es.secureaudit.privchat.GrabadoraVoz
import es.secureaudit.privchat.Multimedia
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import es.secureaudit.p2pmsg.protocol.RetryPolicy
import es.secureaudit.privchat.chat.entregaEnDuda
import es.secureaudit.privchat.chat.fusionarOptimistas
import es.secureaudit.privchat.chat.mensajeAdjuntoProvisional
import es.secureaudit.privchat.chat.mensajePropioProvisional
import es.secureaudit.privchat.chat.nuevoIdDeMensaje

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    contact: ContactUi,
    messages: List<MessageUi>,
    /** La traduccion de los chats (docs/diseno-traduccion-chats.md §7); null = no se ofrece. */
    traduccion: es.secureaudit.p2pmsg.traduccion.ServicioTraduccion? = null,
    /**
     * Texto, id del citado, el id con el que ya se pinto la burbuja
     * provisional (fallo 114) y que hacer si el motor no lo acepta.
     */
    onSend: (texto: String, citado: String?, id: String, alFallar: () -> Unit) -> Unit,
    onAttachFile: () -> Unit,
    onAttachGallery: () -> Unit,
    onAttachCamera: () -> Unit,
    onAttachVideo: () -> Unit,
    /** Escanear documento a PDF (docs/diseno-escaner-pdf.md); null donde no se ofrece. */
    onAttachScan: (() -> Unit)? = null,
    /** Nota de voz ya grabada: nombre generado y flujo AAC/ADTS. */
    onSendVoiceNote: (String, ByteArray) -> Unit,
    /**
     * 2.24.0: la nota de voz con el id de su burbuja provisional, que se pinta
     * al SOLTAR, antes de que el códec termine (diagnóstico §4.3). Si es null,
     * [onSendVoiceNote] como siempre.
     */
    onSendVoiceNoteId: ((nombre: String, datos: ByteArray, id: String) -> Unit)? = null,
    /** Nota de voz Codec2 por la malla (automático): true si el chat va por radio y el contacto la entiende. */
    vozMallaAuto: () -> Boolean = { false },
    /** Envía la nota Codec2 por la malla: (duración ms, tramas). */
    onSendVozMalla: (Int, ByteArray) -> Unit = { _, _ -> },
    /**
     * Fotos ya recomprimidas esperando su pie (1.12.1); vacía = nada pendiente.
     * O103 (15-11): pueden ser varias (hasta 10 de la galería); el pie va con
     * la primera y «un solo uso» vale para todas. Cada una sale como un mensaje.
     */
    fotosPendientes: List<Attachments.Picked> = emptyList(),
    onEnviarFoto: (pie: String, unaVez: Boolean) -> Unit = { _, _ -> },
    onDescartarFoto: () -> Unit = {},
    /** Quita una de las pendientes (la «×» de la tira); quitar la última es descartar. */
    onQuitarFoto: (Int) -> Unit = {},
    /** Foto de un solo uso (1.16.0): el visor se cerro y toca borrarla. */
    onVistaUnaVez: (AttachmentUi) -> Unit = {},
    /** «Responder con vídeo» desde un videomensaje recibido (§7.5). */
    onResponderVideo: () -> Unit = onAttachVideo,
    /**
     * Descifra un adjunto para pintarlo o reproducirlo dentro de la app. Ya
     * viene despachado a IO; null si el fichero no está o no se pudo abrir.
     */
    /** Lote A (1.14.0), todo local: fijar, pendiente, recordatorio, programar, bloquear, nota. */
    onFijarMensaje: (MessageUi, Boolean) -> Unit = { _, _ -> },
    onPendiente: (MessageUi, Boolean) -> Unit = { _, _ -> },
    onRecordar: (MessageUi, Double?) -> Unit = { _, _ -> },
    onProgramar: (texto: String, citado: String?, cuando: Double) -> Unit = { _, _, _ -> },
    onEnviarAhora: (MessageUi) -> Unit = {},
    onCancelarProgramado: (MessageUi) -> Unit = {},
    onBloquear: (Boolean) -> Unit = {},
    // Fallo 84: la conversación 1:1 no pintaba la barra de avisos, y todo lo
    // que la actividad decía desde aquí («paquete guardado», «ese fichero no
    // es un paquete», «no se pudo procesar la foto»…) no lo veía nadie.
    snackbarHostState: SnackbarHostState? = null,
    // «En persona» y el paquete (docs/diseno-sin-internet.md §7, §11).
    enPersonaHasta: Long? = null,
    enPersonaEnlazado: Boolean = false,
    /** Abre la pantalla de «Hablar en persona» (28-09): la pinta la actividad. */
    onAbrirEnPersona: () -> Unit = {},
    /** Mallas propias (docs/diseno-meshtastic.md §21): crear una con este contacto, y usar la que él manda. */
    onCrearMallaPropia: () -> Unit = {},
    onUsarMalla: (String) -> Unit = {},
    resumenPaquete: () -> Pair<Int, Long>? = { null },
    onCrearPaquete: () -> Unit = {},
    onImportarPaquete: () -> Unit = {},
    /**
     * T5 (2.24.0, docs/diseno-recuperacion-invisible.md §6): «Arreglar la
     * conversación». Bloquea (Tor, por C-3): la pantalla lo llama desde IO.
     * Sustituye a «Rehacer la sesión» y «Pedir que rehaga la sesión».
     */
    arreglarConversacion: () -> ResultadoArreglar = { ResultadoArreglar.SE_INTENTARA },
    /**
     * Contactos de pánico y voz distorsionada (docs/diseno-panico-y-voz.md):
     * las acciones en un objeto (ReadyApp está al límite de tamaño de método,
     * ver [AccionesPanico]). [tienePinPanico]: sin PIN de pánico la entrada
     * «Avisar…» no se enseña.
     */
    tienePinPanico: Boolean = false,
    panico: AccionesPanico? = null,
    /** Un contacto de la identidad de 1.x (2.0): volver a añadirle, por el escaner. */
    onAnadirDeNuevo: () -> Unit = {},
    /** Lote B (1.15.0): editar un texto propio y pedir la lapida a todos. */
    /** 1.20.0: retomar una transferencia grande que se rindió. */
    onContinuarTransferencia: (String) -> Unit = {},
    onEditar: (MessageUi, String) -> Unit = { _, _ -> },
    onEliminarParaTodos: (MessageUi) -> Unit = {},
    nota: String = "",
    onNota: (String) -> Unit = {},
    cargarAdjunto: suspend (String) -> ByteArray?,
    onOpenAttachment: (AttachmentUi) -> Unit,
    /** Guardar un adjunto fuera de PrivChat. Muestra su propia advertencia. */
    onGuardarAdjunto: (AttachmentUi) -> Unit = {},
    /**
     * Abre una URL en el navegador. Solo se llama DESPUÉS de que el usuario
     * confirme en la advertencia; ver AvisoEnlaceDialog en TextoMensaje.kt.
     */
    onOpenLink: (String) -> Unit,
    onBack: () -> Unit,
    onSetVerified: (Boolean) -> Unit,
    onVerifyInPerson: () -> Unit,
    onRename: (String) -> Unit,
    onSetEphemeral: (Int?) -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    /** El resto de contactos, para el dialogo de reenviar. */
    otherContacts: List<ContactUi> = emptyList(),
    /** Reenvia un mensaje (texto o adjunto) al peer elegido. */
    onForward: (MessageUi, String) -> Unit = { _, _ -> },
    /** Borra un mensaje SOLO en este dispositivo. */
    onDeleteMessage: (MessageUi) -> Unit = {},
    /** Un mensaje que es una invitacion de canal ofrece unirse (lote 2). */
    onUnirseCanal: (String) -> Unit = {},
    /** Vacia la conversacion sin tocar contacto ni sesion. */
    onClearConversation: () -> Unit = {},
    /** Marca leida la conversacion; se llama al entrar y al recibir estando dentro. */
    onMarkRead: () -> Unit = {},
    /**
     * Abre el chat con el dialogo de comparacion manual ya desplegado.
     *
     * Lo necesita "Comparar digitos a mano" de la pantalla de verificacion: el
     * dialogo vive aqui dentro y su estado es interno, asi que sin esto aquel
     * boton solo podia navegar al chat y dejarte mirando la conversacion.
     */
    compararFingerprintAlAbrir: Boolean = false,
    /** O113 (§19.7): abrir con el perfil del contacto ya delante (desde los miembros de un grupo). */
    abrirPerfilAlEntrar: Boolean = false,
    /** O115 (§19.9): (consulta, id del mensaje): abrir buscando, con ese mensaje como coincidencia actual. */
    busquedaAlEntrar: Pair<String, String>? = null,
    /** Historias (2.9.0): se abre el chat para responder en privado a un clip; la cita ya puesta. */
    citaInicial: MessageUi? = null,
    /** Cambia el fondo de ESTE chat (token de FondosChat, o null = ninguno). */
    onSetFondo: (String?) -> Unit = {},
    /** O99: una pegatina o un GIF que el teclado metió en el campo (bytes tal cual). */
    onContenidoTeclado: ((ByteArray) -> Unit)? = null,
    /** Lo que quedo a medio escribir la ultima vez, o cadena vacia. */
    borradorInicial: String = "",
    /** Guarda el borrador al salir del chat. Local: no viaja nada. */
    onGuardarBorrador: (String) -> Unit = {},
    /** Reacciona a un mensaje con un emoji; el mismo emoji quita la tuya. */
    onReaccionar: (msgId: String, emoji: String) -> Unit = { _, _ -> },
    /**
     * La agenda de Mis notas (docs/diseno-calendario-notas.md): con ella, el
     * chat con uno mismo gana la pestaña Agenda, el boton de fecha y las
     * casillas. Null en cualquier otro chat. Solo local.
     */
    agenda: AgendaDeNotas? = null,
    /** «Enviar Monero» en este chat (docs/diseno-monedero-monero.md §6.1): mi monedero encendido y el suyo anunciado. */
    moneroDisponible: Boolean = false,
    /** Llamar (docs/diseno-videollamadas.md, «Disponibilidad por chat»): el icono sale siempre en un chat 1:1. */
    onLlamar: (() -> Unit)? = null,
    /** Videollamada (§15.7), con la misma condición. */
    onVideollamar: (() -> Unit)? = null,
    /** Cómo están las llamadas en este chat; null mientras se lee. */
    disponibilidadLlamada: es.secureaudit.privchat.llamada.DisponibilidadLlamada? = null,
    /** Activa (o no) las llamadas en este chat y, ya guardado, hace lo que se le pasa. */
    onActivarLlamadas: (Boolean, () -> Unit) -> Unit = { _, _ -> },
    onOcultarInvitacionLlamadas: () -> Unit = {},
    onEncenderLlamadas: () -> Unit = {},
) {
    // Lo que se hará al activarlas si el otro ya las tiene: la llamada que se pedía.
    var dialogoLlamadas by remember(contact.peerId) { mutableStateOf<(() -> Unit)?>(null) }
    dialogoLlamadas?.let { accion ->
        DialogoLlamadasChat(
            nombre = contact.name,
            disponibilidad = disponibilidadLlamada,
            onCerrar = { dialogoLlamadas = null },
            onActivar = { si ->
                val otroLista = disponibilidadLlamada == es.secureaudit.privchat.llamada.DisponibilidadLlamada.INVITA
                dialogoLlamadas = null
                onActivarLlamadas(si) { if (si && otroLista) accion() }
            },
            onEncender = { dialogoLlamadas = null; onEncenderLlamadas() },
        )
    }
    // Fallo 114 (docs/implementacion.md §4.126): la burbuja propia se pinta en
    // el MISMO fotograma en que se pulsa «Enviar», antes de que el motor
    // cifre y escriba en la base. Vive aqui, provisional y con su id
    // definitivo, hasta que la fila guardada con ese id llega en [messages].
    // 2.24.0: la misma construcción para todo lo que se envía (diagnóstico
    // §4.3). La lista vive en [EnviosProvisionales], fuera de esta pantalla:
    // la foto de la cámara, el vídeo y el PDF vuelven aquí desde otra.
    val optimistas = remember(contact.peerId) { EnviosProvisionales.de(contact.peerId) }
    val guardados = messages
    // Todas, con las provisionales. Lo que la lista pinta es [messages], mas abajo: estas, o solo las de un dia del diario.
    val todas: List<MessageUi> = remember(guardados, optimistas.toList()) { fusionarOptimistas(guardados, optimistas) }
    val idsGuardados = remember(guardados) { guardados.mapTo(HashSet()) { it.id } }
    LaunchedEffect(guardados) {
        if (optimistas.isNotEmpty()) EnviosProvisionales.confirmadas(contact.peerId, idsGuardados)
    }
    /** Mis notas: la pestaña Agenda en vez del chat. La ultima que se uso. */
    var enAgenda by remember(contact.peerId) { mutableStateOf(agenda != null && UltimaPestana.agenda) }
    // El diario de Mis notas (docs/diseno-diario-notas.md §3.1): la pestaña de en medio.
    var enDiario by remember(contact.peerId) { mutableStateOf(agenda != null && !UltimaPestana.agenda && UltimaPestana.diario) }
    val estadoDiario = rememberEstadoDiario()
    val irAPestana: (Int) -> Unit = { p ->
        if (p == 1 && !enDiario) estadoDiario.alEntrar()
        enDiario = p == 1
        enAgenda = p == 2
        UltimaPestana.diario = p == 1
        UltimaPestana.agenda = p == 2
    }
    /**
     * La pagina del dia del diario (§3.2) es esta misma lista con las mismas
     * burbujas y la misma caja de escribir, pero solo con lo guardado ese dia.
     * null = no se esta en ella. [todas] es la lista entera, para la agenda,
     * el año y el mapa de actividad.
     */
    val diaDelDiario: es.secureaudit.privchat.agenda.Fecha? = if (agenda != null && enDiario && estadoDiario.vista == 0) estadoDiario.dia else null
    // Los cuadernos (docs/diseno-diario-notas.md §8.2): el filtro de Notas y de
    // la página del día. 0 = todas. Lo que se escribe con uno abierto entra en él.
    var cuaderno by remember(contact.peerId) { mutableStateOf(0) }
    var encuadernando by remember(contact.peerId) { mutableStateOf<MessageUi?>(null) }
    val cuadernos = remember(contact.peerId) { if (agenda != null) CuadernosDeNotas() else null }
    cuadernos?.let { c ->
        androidx.compose.runtime.SideEffect {
            c.nombres = agenda?.etiquetas.orEmpty()
            c.alElegir = { encuadernando = it }
        }
    }
    val hayCuadernos = agenda != null && (cuaderno != 0 || todas.any { it.etiqueta != 0 })
    val cuadernoVisto = if (agenda != null && !enAgenda && (!enDiario || estadoDiario.vista == 0)) cuaderno else 0
    if (agenda != null) {
        androidx.compose.runtime.DisposableEffect(contact.peerId, cuadernoVisto) {
            agenda.onCuadernoAbierto(cuadernoVisto)
            onDispose { agenda.onCuadernoAbierto(0) }
        }
    }
    @Suppress("NAME_SHADOWING")
    val messages: List<MessageUi> = remember(todas, diaDelDiario, agenda?.diario?.dias, cuadernoVisto) {
        val base = if (diaDelDiario == null) todas else notasDelDia(todas, diaDelDiario, agenda?.diario?.dias?.get(diaDelDiario)?.respuesta)
        if (cuadernoVisto == 0) base else base.filter { it.etiqueta == cuadernoVisto }
    }
    /** Una nota tocada en el diario: se va a su burbuja en la pestaña Notas en cuanto la lista vuelve a estar entera. */
    var saltoPendiente by remember { mutableStateOf<String?>(null) }
    val ultimoDiaPintado = remember { arrayOfNulls<es.secureaudit.privchat.agenda.Fecha>(1) }
    /** La hoja de fecha: sobre el borrador (nota nueva) o sobre una nota que ya existe. */
    var fechandoBorrador by remember { mutableStateOf(false) }
    var fechando by remember { mutableStateOf<MessageUi?>(null) }
    /** El recordatorio o el envio programado, con fecha libre. */
    var recordandoConFecha by remember { mutableStateOf<MessageUi?>(null) }
    var programandoConFecha by remember { mutableStateOf(false) }

    // El borrador se recupera de la base cifrada al entrar y se guarda al
    // salir: escribir medio mensaje, ir a mirar otra cosa y volver a
    // encontrarlo es lo que hace cualquier mensajeria.
    // Desde la 2.22.1 (§4.125) por [GuardarBorrador]: en memoria en el acto,
    // en la base al dejar de escribir, al irse al fondo y al salir, para que
    // sobreviva a girar el teléfono y a que el sistema mate el proceso.
    val borradores = LocalBorradores.current
    var draft by remember(contact.peerId) { mutableStateOf(borradores?.inicial(contact.peerId) ?: borradorInicial) }
    if (borradores != null) {
        GuardarBorrador(contact.peerId, draft)
    } else {
        val draftActual = rememberUpdatedState(draft)
        DisposableEffect(contact.peerId) {
            onDispose { onGuardarBorrador(draftActual.value) }
        }
    }

    /**
     * Cuantos habia sin leer al abrir. Se congela en la primera composicion
     * porque onMarkRead los pone a cero enseguida, y el corte de «mensajes
     * nuevos» tiene que sobrevivir a eso mientras miras la conversacion.
     */
    val noLeidosAlEntrar = remember(contact.peerId) { contact.unread }
    val primerNoLeido = remember(messages, noLeidosAlEntrar) {
        if (noLeidosAlEntrar <= 0) {
            -1
        } else {
            val entrantes = messages.withIndex().filter { !it.value.outgoing }
            entrantes.getOrNull(entrantes.size - noLeidosAlEntrar)?.index ?: -1
        }
    }

    /** Mensajes marcados en el modo de seleccion multiple. Vacio = modo apagado. */
    var seleccionados by remember(contact.peerId) { mutableStateOf<Set<String>>(emptySet()) }
    val alternarSeleccion: (String) -> Unit = { id ->
        seleccionados = if (id in seleccionados) seleccionados - id else seleccionados + id
    }
    /** true mientras se confirma el borrado de la seleccion. */
    var borrandoSeleccion by remember { mutableStateOf(false) }
    /** true mientras se mira la galeria de la conversacion. */
    var viendoGaleria by remember { mutableStateOf(false) }

    /** true mientras se elige el fondo del chat. */
    var eligiendoFondo by remember { mutableStateOf(false) }
    /** Mensaje que se esta citando, o null. */
    var citando by remember(citaInicial) { mutableStateOf<MessageUi?>(citaInicial) }
    // Con clave: al volver desde la pantalla de verificacion la bandera cambia,
    // y sin ella `remember` conservaria el false de la primera composicion.
    var verifying by remember(compararFingerprintAlAbrir) {
        mutableStateOf(compararFingerprintAlAbrir)
    }
    var deleting by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Traduccion (docs/diseno-traduccion-chats.md §7): lo ya traducido de este
    // chat y «Traducir siempre». En Mis notas no hay nada que traducir, pero
    // las notas de voz se pueden transcribir, al pulsar, para buscarlas
    // (docs/diseno-diario-notas.md §8.1). El nombre del contacto no se
    // traduce (§8.3: «Rosa» no sale «Pink»).
    val estadoTraduccion = rememberEstadoTraduccion(
        traduccion,
        contact.peerId,
        remember(contact.name) { listOf(contact.name) },
        // Un mensaje suyo editado pierde su traduccion: se vuelve a leer lo guardado.
        version = remember(messages) { messages.sumOf { if (it.editado && !it.outgoing) it.body.hashCode() else 0 } },
        soloVoz = contact.esPropio,
    )
    AnfitrionTraduccion(estadoTraduccion)

    /**
     * Fallo 114: la burbuja provisional y el salto al final, en el mismo
     * manejador que vacia el campo, para que los tres cambios salgan en el
     * mismo fotograma; despues, el motor. Si el motor lo rechaza (bloqueado,
     * sin sesion), la provisional se quita y el texto vuelve al campo.
     */
    fun enviarPropio(texto: String, cita: MessageUi?) {
        if (texto.isBlank()) return
        val id = nuevoIdDeMensaje()
        val indice = messages.size
        optimistas.add(mensajePropioProvisional(id, texto, cita, System.currentTimeMillis() / 1000.0))
        listState.requestScrollToItem(indice)
        onSend(texto, cita?.id, id) {
            optimistas.removeAll { it.id == id }
            if (draft.isEmpty()) draft = texto
        }
    }
    val cacheMiniaturas = remember { CacheMiniaturas() }
    val separacionBurbujas = es.secureaudit.privchat.ui.theme.LocalApariencia.current.densidad.separacion.dp
    // La miniatura y la duración de una provisional pasan a la caché antes de
    // pintar la burbuja de verdad con el mismo id: no se vuelve a descifrar.
    remember(idsGuardados) { EnviosProvisionales.sembrar(idsGuardados, cacheMiniaturas); 0 }
    val reproductor = remember { ReproductorVoz() }
    // Notas de voz consecutivas (pedido del usuario, 05-09-2026): al acabar
    // una, si el mensaje siguiente de la conversacion tambien es audio, suena
    // solo. Cualquier otro mensaje en medio —texto, foto, video— corta la
    // cadena. Nada viaja: es el reproductor local decidiendo que sigue.
    val mensajesParaCadena by rememberUpdatedState(messages)
    val scopeCadena = rememberCoroutineScope()
    DisposableEffect(reproductor) {
        reproductor.alTerminar = { id ->
            val lista = mensajesParaCadena
            val i = lista.indexOfFirst { it.attachment?.id == id }
            val siguiente = lista.getOrNull(i + 1)?.attachment?.takeIf { Multimedia.esAudio(it.name) }
            if (i >= 0 && siguiente != null) {
                scopeCadena.launch {
                    val bytes = cargarAdjunto(siguiente.id)
                    if (bytes != null && bytes.isNotEmpty()) reproductor.alternar(siguiente.id, bytes)
                }
            }
        }
        onDispose { reproductor.alTerminar = null }
    }
    /** Imagen abierta a pantalla completa, o null. */
    var viendoImagen by remember { mutableStateOf<AttachmentUi?>(null) }
    var viendoFotoPerfil by remember { mutableStateOf(false) }
    /** O102 (15-11): el perfil del contacto, encima del chat. */
    var viendoPerfil by remember(contact.peerId) { mutableStateOf(abrirPerfilAlEntrar) }
    var editandoNota by remember { mutableStateOf(false) }
    // T5: mientras el gesto trabaja, «Arreglando…» y sin repetición; su
    // resultado, una línea neutra unos segundos (T6 o «No hay nada…»).
    var arreglando by remember(contact.peerId) { mutableStateOf(false) }
    var resultadoArreglar by remember(contact.peerId) { mutableStateOf<String?>(null) }
    // T1: la última restauración de los últimos 7 días, para pintar la línea en su sitio.
    val restablecidaEn = contact.curacion?.restablecidaEn
    val textoNadaQueArreglar = stringResource(R.string.curacion_nada)
    val textoSeIntentara = stringResource(R.string.curacion_se_intentara, contact.name)
    val textoEnMarcha = stringResource(R.string.curacion_en_marcha, contact.name)
    /**
     * T5. Cuatro toques seguidos son un solo intento: mientras trabaja,
     * `arreglando` lo bloquea y la entrada dice «Arreglando…». Ningún error
     * acaba en «Algo falló»: lo que no se pudo hacer ahora se intenta solo, y
     * eso es lo que se dice (T6).
     */
    fun arreglar() {
        if (arreglando) return
        if (nadaQueArreglar(contact, messages, System.currentTimeMillis() / 1000.0)) {
            resultadoArreglar = textoNadaQueArreglar
            return
        }
        arreglando = true
        resultadoArreglar = null
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { arreglarConversacion() }
                    .onFailure { android.util.Log.w("PrivChatUi", "Arreglar la conversacion fallo", it) }
                    .getOrNull()
            }
            arreglando = false
            resultadoArreglar = if (r == ResultadoArreglar.EN_MARCHA) textoEnMarcha else textoSeIntentara
        }
    }
    LaunchedEffect(resultadoArreglar) {
        if (resultadoArreglar != null) {
            delay(6_000)
            resultadoArreglar = null
        }
    }
    var confirmandoBloqueo by remember { mutableStateOf(false) }
    var denunciando by remember { mutableStateOf(false) }
    // Pánico y voz (docs/diseno-panico-y-voz.md §7.2): el tope de cuatro y el
    // diálogo honesto de la primera vez que se enciende la voz.
    var topePanico by remember { mutableStateOf(false) }
    var confirmandoVoz by remember { mutableStateOf(false) }
    var recordandoPara by remember { mutableStateOf<MessageUi?>(null) }
    var programando by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf<MessageUi?>(null) }
    var eliminandoParaTodos by remember { mutableStateOf<MessageUi?>(null) }

    /** Video abierto a pantalla completa, o null. */
    var viendoVideo by remember { mutableStateOf<AttachmentUi?>(null) }
    var viendoUnaVez by remember { mutableStateOf<AttachmentUi?>(null) }

    /** Enlace tocado, a la espera de que el usuario decida en la advertencia. */
    var enlacePendiente by remember { mutableStateOf<String?>(null) }

    /** El selector de «Lugar» abierto (docs/diseno-lugar-en-mapa.md §6). */
    var eligiendoLugar by remember { mutableStateOf(false) }

    /** «Enviar Monero» abierto (docs/diseno-monedero-monero.md §6.1). */
    var enviandoMonero by remember { mutableStateOf(false) }

    /** Cuerpo del mensaje abierto en el diálogo de selección de texto. */
    var seleccionando by remember { mutableStateOf<String?>(null) }

    /** Mensaje pendiente de confirmar su borrado local, o null. */
    var borrandoMensaje by remember { mutableStateOf<MessageUi?>(null) }

    /** Mensaje en el dialogo de reenviar, o null. */
    /** Mensajes a reenviar (uno desde el menu, varios desde la seleccion), o null. */
    var reenviando by remember { mutableStateOf<List<MessageUi>?>(null) }

    /** true mientras se confirma el vaciado de la conversacion. */
    var vaciando by remember { mutableStateOf(false) }

    /** true mientras se elige la duracion de los mensajes efimeros. */
    var eligiendoEfimero by remember { mutableStateOf(false) }

    /** Mensaje resaltado un instante tras saltar a el (cita o busqueda). */
    var resaltadoId by remember { mutableStateOf<String?>(null) }

    /** Busqueda local: modo, consulta y coincidencia actual. */
    var buscando by remember { mutableStateOf(busquedaAlEntrar != null) }
    var consulta by remember { mutableStateOf(busquedaAlEntrar?.first.orEmpty()) }
    var matchActual by remember { mutableIntStateOf(0) }
    /** O115: el mensaje de la lista al que hay que llegar al abrir; null cuando ya se llegó. */
    var objetivoAlEntrar by remember { mutableStateOf(busquedaAlEntrar?.second) }
    /** Que el «saltar al final» de la primera vez no pise el salto a ese mensaje. */
    val sinSaltoFinalInicial = remember { booleanArrayOf(busquedaAlEntrar != null) }


    // Indices (en la lista de mensajes) cuyos cuerpos contienen la consulta.
    // El cuerpo de un adjunto es su nombre, asi que tambien se busca en el.
    // O106 (15-11): sin mayúsculas ni tildes, y también en pies de foto y
    // nombres de archivo (BusquedaTexto).
    // En Mis notas, lo transcrito de las notas de voz también se busca (docs/diseno-diario-notas.md §8.1).
    val vozDeNotas = estadoTraduccion?.takeIf { contact.esPropio }?.transcritas
    val coincidencias = remember(messages, consulta, vozDeNotas?.size) {
        if (consulta.isBlank()) {
            emptyList()
        } else {
            messages.withIndex()
                .filter { BusquedaTexto.mensajeCoincide(it.value, consulta) || BusquedaTexto.coincide(vozDeNotas?.get(it.value.id)?.texto, consulta) }
                .map { it.index }
        }
    }
    /** «Ir a una fecha» (O106): el selector abierto. */
    var eligiendoFecha by remember { mutableStateOf(false) }
    /**
     * O107 (15-11): qué mensajes se pintan juntos como álbum. Solo pintado:
     * la lista sigue teniendo un elemento por mensaje (los del álbum, vacíos),
     * así que los índices de la búsqueda, las citas y «nuevos» no cambian.
     */
    val papeles = remember(messages) { Albumes.agrupar(messages) }

    /** Ajustes → Apariencia: sin animaciones si se han reducido (o lo pide el sistema). */
    val reducidas = animacionesReducidas()
    /** Salta a un mensaje por indice y lo resalta un momento. */
    val saltarA: (Int) -> Unit = { indice ->
        if (indice in messages.indices) {
            resaltadoId = messages[indice].id
            // Una foto dentro de un álbum no pinta nada: se va a su álbum (O107).
            val destino = (papeles.getOrNull(indice) as? Albumes.Papel.Miembro)?.cabeza ?: indice
            scope.launch { listState.irA(destino, reducidas) }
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
    // Salir del chat corta la reproducción: una nota de voz sonando sobre la
    // lista de contactos sería sonido sin contexto visible.
    DisposableEffect(Unit) {
        onDispose { reproductor.liberar() }
    }

    LaunchedEffect(messages.size, diaDelDiario) {
        val cambioDeDia = ultimoDiaPintado[0] != diaDelDiario
        ultimoDiaPintado[0] = diaDelDiario
        // Lo propio salta al final sin animacion (fallo 114: antes se vaciaba el
        // campo y despues la lista se deslizaba); lo que llega, se desliza.
        if (sinSaltoFinalInicial[0]) {
            sinSaltoFinalInicial[0] = false
        } else if (cambioDeDia) {
            // Otra pagina del diario se lee desde arriba; de vuelta en Notas, lo ultimo o la nota que se toco.
            val pendiente = saltoPendiente
            if (diaDelDiario != null) {
                listState.scrollToItem(0)
            } else if (pendiente != null) {
                saltoPendiente = null
                saltarA(messages.indexOfFirst { it.id == pendiente })
            } else if (messages.isNotEmpty()) {
                listState.scrollToItem(messages.size - 1)
            }
        } else if (messages.isNotEmpty()) {
            if (messages.last().outgoing) listState.scrollToItem(messages.size - 1)
            else listState.irA(messages.size - 1, reducidas)
        }
        // Si llega un mensaje con el chat abierto, se cuenta leído sin salir.
        // onMarkRead solo refresca si había algo sin leer, así que no hay bucle.
        onMarkRead()
    }

    // T60: las fichas «Traducir del…» salen despues de colocarse la lista y la
    // dejaban sin llegar al final, con «Ir al final» tapando el ultimo mensaje.
    // Si la lista estaba abajo y solo ha crecido el contenido (ni el dedo ni el
    // teclado: mismo sitio, mismo alto), vuelve abajo un fotograma despues.
    val buscandoAhora by rememberUpdatedState(buscando)
    LaunchedEffect(listState) {
        var antes: SitioLista? = null
        androidx.compose.runtime.snapshotFlow {
            SitioLista(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.layoutInfo.viewportSize.height,
                listState.canScrollForward,
            )
        }.collect { ahora ->
            val a = antes
            antes = ahora
            if (a != null && !a.quedaAbajo && ahora.quedaAbajo && !buscandoAhora &&
                a.indice == ahora.indice && a.desplazamiento == ahora.desplazamiento && a.alto == ahora.alto
            ) {
                androidx.compose.runtime.withFrameNanos { }
                val total = listState.layoutInfo.totalItemsCount
                if (total > 0 && listState.canScrollForward &&
                    listState.firstVisibleItemIndex == ahora.indice &&
                    listState.firstVisibleItemScrollOffset == ahora.desplazamiento
                ) {
                    listState.scrollToItem(total - 1, Int.MAX_VALUE)
                }
            }
        }
    }

    // Los cuadernos, para el menú y el pie de cada burbuja (null fuera de Mis notas).
    androidx.compose.runtime.CompositionLocalProvider(LocalCuadernos provides cuadernos) {
    Scaffold(
        snackbarHost = { snackbarHostState?.let { SnackbarHost(it) } },
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (seleccionados.isNotEmpty()) {
                // Barra del modo seleccion: cuantos van marcados y que se
                // puede hacer con ellos: reenviarlos todos a un contacto, en
                // orden, o borrarlos aqui. (Hasta la 1.11.1 reenviar solo
                // salia con uno marcado; ahora vale para varios.)
                TopAppBar(
                    title = {
                        Text(
                            // Solo el número, como WhatsApp: «1 seleccionado» no cabía junto a
                            // Responder, Reenviar y Borrar y salía «1 seleccion…» (15-11).
                            seleccionados.size.toString(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        TextButton(onClick = { seleccionados = emptySet() }) {
                            Text(stringResource(R.string.cancel))
                        }
                    },
                    actions = {
                        // Con uno solo marcado, responderle (O107: así se responde a
                        // una foto concreta de un álbum, que no tiene su burbuja).
                        if (seleccionados.size == 1) IconButton(onClick = {
                            citando = messages.firstOrNull { it.id in seleccionados }
                            seleccionados = emptySet()
                        }) { IconoUi(R.drawable.ic_responder, stringResource(R.string.msg_reply)) }
                        TextButton(onClick = {
                            // En orden de conversacion: es como el otro lo va a leer.
                            // La foto de un solo uso no se reenvia (1.16.0).
                            reenviando = messages.filter { it.id in seleccionados && it.attachment?.unaVez != true && it.attachment?.enCurso != true }
                        }) { Text(stringResource(R.string.msg_forward)) }
                        TextButton(onClick = { borrandoSeleccion = true }) {
                            Text(
                                stringResource(R.string.msg_delete),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                )
            } else if (buscando) {
                // O106 (15-11): una píldora flotante, como en WhatsApp. La búsqueda
                // sigue siendo local. La más reciente es «1 de N»; ↑ va a la
                // anterior (más antigua) y ↓ a la siguiente.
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
            } else {
            TopAppBar(
                title = {
                    // O101 (15-11): compacta, como en las apps grandes. Foto, el
                    // nombre en UNA línea y debajo solo la confianza (1.14.0: lo que
                    // la app sabe de cómo llegó esta persona). Los grupos en común
                    // y la procedencia están en el perfil, que se abre tocando aquí;
                    // antes partían el nombre en varias líneas. En Mis notas abre «Mi perfil».
                    val abrirPerfil: (() -> Unit)? = if (contact.esPropio) agenda?.onMiPerfil else ({ viendoPerfil = true })
                    val etiquetaPerfil = stringResource(R.string.perfil_ver)
                    Row(
                        if (abrirPerfil != null) {
                            Modifier.clickable(onClickLabel = etiquetaPerfil, onClick = abrirPerfil)
                        } else {
                            Modifier
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PeerAvatar(
                            contact.peerId, contact.name, size = 40.dp, foto = contact.foto,
                            onClick = abrirPerfil ?: contact.foto?.let { { viendoFotoPerfil = true } },
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f, fill = false)) {
                            Text(
                                contact.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!contact.esPropio && contact.verified) {
                                    IconoDecorativo(R.drawable.ic_escudo, tam = 12.dp, tinte = colorVerificado)
                                    Spacer(Modifier.width(3.dp))
                                }
                                Text(
                                    text = if (contact.esPropio) {
                                        stringResource(R.string.notas_subtitulo)
                                    } else {
                                        stringResource(nivelConfianza(contact).etiqueta)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (contact.verified) {
                                        colorVerificado
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                },
                navigationIcon = { BotonAtras(onBack) },
                actions = {
                    val hasta = enPersonaHasta
                    if (hasta != null && hasta > System.currentTimeMillis()) {
                        IndicadorEnPersona(hasta, enPersonaEnlazado) { onAbrirEnPersona() }
                    }
                    if (onVideollamar != null) {
                        val video = rememberConCamaraYMicro(onVideollamar)
                        val etiquetaVideo = stringResource(R.string.llamada_video_boton)
                        androidx.compose.material3.IconButton(
                            onClick = {
                                if (disponibilidadLlamada == es.secureaudit.privchat.llamada.DisponibilidadLlamada.LISTA) video()
                                else { dialogoLlamadas = video }
                            },
                            modifier = Modifier.semantics { contentDescription = etiquetaVideo },
                        ) {
                            // El mismo icono que el iPhone y el PC (no un emoji, que cada sistema pinta a su manera).
                            androidx.compose.material3.Icon(
                                androidx.compose.ui.res.painterResource(R.drawable.ic_video), null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (onLlamar != null) {
                        val llamar = rememberConMicro(onLlamar)
                        val etiqueta = stringResource(R.string.llamada_boton)
                        androidx.compose.material3.IconButton(
                            onClick = {
                                if (disponibilidadLlamada == es.secureaudit.privchat.llamada.DisponibilidadLlamada.LISTA) llamar()
                                else { dialogoLlamadas = llamar }
                            },
                            modifier = Modifier.semantics { contentDescription = etiqueta },
                        ) {
                            androidx.compose.material3.Icon(
                                androidx.compose.ui.res.painterResource(R.drawable.ic_telefono), null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    BotonMas { menuOpen = true }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        // O102 (15-11): el ⋮ se queda con lo de diario, como en las
                        // apps grandes; todo lo demás (verificar, en persona, malla,
                        // arreglar, paquetes, nota, pánico, voz, llamadas, denunciar,
                        // bloquear, borrar) está en el perfil, con las mismas acciones.
                        if (!contact.esPropio) DropdownMenuItem(
                            text = { Text(stringResource(R.string.perfil_ver)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_anadir_persona) },
                            onClick = {
                                menuOpen = false
                                viendoPerfil = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_search)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_buscar) },
                            onClick = {
                                menuOpen = false
                                buscando = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_galeria)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_galeria) },
                            onClick = {
                                menuOpen = false
                                viendoGaleria = true
                            },
                        )
                        if (!contact.esPropio) DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_ephemeral_menu)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
                            onClick = {
                                menuOpen = false
                                eligiendoEfimero = true
                            },
                        )
                        // «Traducir siempre este chat» (§7.3): al pintarse, nunca al llegar.
                        ElementoMenuTraducirSiempre(estadoTraduccion, R.string.traduccion_siempre_chat) { menuOpen = false }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.fondo_menu)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_fondo) },
                            onClick = {
                                menuOpen = false
                                eligiendoFondo = true
                            },
                        )
                        // En Mis notas el ⋮ es todo lo que hay (no tiene perfil):
                        // «Arreglar» no se ofrece con uno mismo (ofreceArreglar).
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_clear)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_escoba) },
                            onClick = {
                                menuOpen = false
                                vaciando = true
                            },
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
        if (agenda != null && enDiario && estadoDiario.vista != 0) {
            Column(Modifier.padding(innerPadding).fillMaxSize()) {
                PestanasDeNotas(pestana = 1, onCambio = irAPestana)
                BarraDelDiario(estadoDiario, agenda.diario)
                VistasDelDiario(
                    estado = estadoDiario,
                    notas = todas,
                    sueltos = agenda.sueltos,
                    diario = agenda.diario,
                    onMesDeAgenda = { mes ->
                        UltimaPestana.mesDeAgenda = mes
                        irAPestana(2)
                    },
                )
            }
        } else if (agenda != null && enAgenda) {
            Column(Modifier.padding(innerPadding).fillMaxSize()) {
                PestanasDeNotas(pestana = 2, onCambio = irAPestana)
                PantallaAgenda(
                    notas = messages,
                    sueltos = agenda.sueltos,
                    etiquetas = agenda.etiquetas,
                    nombreDeChat = agenda.nombreDeChat,
                    conPin = agenda.conPin,
                    onEtiqueta = agenda.onEtiqueta,
                    acciones = AccionesAgenda(
                        onNueva = agenda.acciones.onNueva,
                        onFecha = agenda.acciones.onFecha,
                        onQuitarFecha = agenda.acciones.onQuitarFecha,
                        onHecha = agenda.acciones.onHecha,
                        onSaltar = agenda.acciones.onSaltar,
                        onPosponer = agenda.acciones.onPosponer,
                        onQuitarPendiente = agenda.acciones.onQuitarPendiente,
                        onQuitarRecordatorio = agenda.acciones.onQuitarRecordatorio,
                        onBorrar = agenda.acciones.onBorrar,
                        // Lo de Mis notas se enseña aqui mismo, en la otra
                        // pestaña; lo de otro chat lo abre la actividad.
                        onIrA = { chatId, msgId ->
                            if (chatId == null || chatId == contact.peerId) {
                                enAgenda = false
                                UltimaPestana.agenda = false
                                saltarA(messages.indexOfFirst { it.id == msgId })
                            } else {
                                agenda.acciones.onIrA(chatId, msgId)
                            }
                        },
                    ),
                )
            }
        } else
        Column(Modifier.padding(innerPadding).fillMaxSize()) {
            if (agenda != null) {
                PestanasDeNotas(pestana = if (enDiario) 1 else 0, onCambio = irAPestana)
                if (enDiario) BarraDelDiario(estadoDiario, agenda.diario)
                if (hayCuadernos && !enAgenda) FiltroDeCuadernos(cuaderno, agenda.etiquetas) { cuaderno = it }
                encuadernando?.let { nota ->
                    DialogoCuaderno(
                        actual = nota.etiqueta,
                        nombres = agenda.etiquetas,
                        onElegir = { e -> agenda.onCuaderno(nota.id, e) },
                        onDismiss = { encuadernando = null },
                    )
                }
            }
            // Una nota tocada en la pagina del dia: a su burbuja, en Notas.
            val irANotaDesdeElDiario: (String) -> Unit = { id ->
                saltoPendiente = id
                irAPestana(0)
            }
            // De dónde salió este contacto (procedencia): desde el 15-11 (O102)
            // está en el perfil, «Cómo os conocisteis» (textoProcedencia): en el
            // chat era otra franja bajo la cabecera.
            // Empujon a verificar la huella.
            //
            // Se aparta con "Luego" y no vuelve **en esta sesion**, pero si en
            // la siguiente mientras el contacto siga sin verificar: es la unica
            // proteccion contra que alguien interceptara la presentacion, y
            // callarse para siempre porque el usuario lo aparto una vez seria
            // rendirse en lo unico que la app no puede resolver sola.
            //
            // Desaparece del todo en cuanto se verifica, que es como debe ser:
            // el aviso que no se puede quitar cumpliendo es el que se ignora.
            // En un contacto caducado (identidad de 1.x) no hay nada que
            // verificar: esa identidad ya no existe y lo unico util es volver
            // a añadirle. El empujon a verificar se calla (2.0.1).
            var avisoVerificar by remember(contact.peerId) { mutableStateOf(true) }
            if (!contact.verified && !contact.caducado && avisoVerificar) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.chat_verify_nudge),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Row {
                        TextButton(onClick = { verifying = true }) {
                            Text(stringResource(R.string.chat_verify_now))
                        }
                        TextButton(onClick = { avisoVerificar = false }) {
                            Text(
                                stringResource(R.string.chat_verify_later),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (contact.ephemeralTtl != null) {
                Banner(
                    text = stringResource(R.string.chat_ephemeral_banner),
                    tint = MaterialTheme.colorScheme.secondary,
                )
            }
            // Un contacto de la identidad de 1.x (2.0, docs/diseno-firmas-postcuanticas.md
            // §7.2): se lee, no se escribe, y hay que volver a añadirle.
            if (contact.caducado) {
                Column(
                    Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        stringResource(R.string.chat_caducado_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onAnadirDeNuevo) { Text(stringResource(R.string.chat_caducado_anadir)) }
                }
            }
            // Un QR compacto recien escaneado (2.0, §4.2): las claves se estan
            // pidiendo a su onion. La huella ya se puede comparar.
            if (contact.pendienteClaves) {
                Banner(
                    text = stringResource(
                        if (contact.pendienteRechazada) R.string.chat_pendiente_rechazada else R.string.chat_pendiente_banner,
                        contact.name,
                    ),
                    tint = if (contact.pendienteRechazada) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                )
            }
            if (onLlamar != null && disponibilidadLlamada == es.secureaudit.privchat.llamada.DisponibilidadLlamada.INVITA) {
                BandaInvitacionLlamadas(
                    nombre = contact.name,
                    onActivar = { dialogoLlamadas = {} },
                    onCerrar = onOcultarInvitacionLlamadas,
                )
            }
            // Sin sesion (§8.24): todavia no ha aceptado la invitacion, o la
            // sesion se perdio. Se dice aqui, antes de que el envio falle.
            // En modo captura (solo depuración: las capturas de la web) el contacto de
            // ejemplo no tiene sesión real; la banda no se pinta para que la captura sea
            // la de un chat normal.
            if (!contact.tieneSesion && !contact.caducado && !contact.pendienteClaves && !es.secureaudit.privchat.chat.ScreenshotMode.on) {
                Banner(
                    text = stringResource(R.string.chat_sin_sesion_banner),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
            // Sesion rota (1.25.0, docs/diseno-recuperacion-sesion.md): sus
            // sobres llegan y ninguno descifra. Hasta la 1.24.0 esto era
            // silencio para siempre; ahora se dice, y si esta a nuestro
            // alcance se ofrece arreglarlo con un gesto.
            // Restaurado de una copia (docs/diseno-copia-periodica.md §8): la
            // sesion esta en cuarentena; se lee, no se escribe, hasta rehacerla.
            if (contact.cuarentena) BandaCuarentena(contact)
            // 2.24.0 (docs/diseno-recuperacion-invisible.md §6): la banda roja
            // «No se puede leer lo que te manda» desaparece. Mientras se cura,
            // nada; a las 24 h sin cura con el contacto vivo, una banda neutra
            // (T2, con T3) y, a la tercera restauración en una semana, T4.
            BandasCuracion(
                contact = contact,
                arreglando = arreglando,
                onArreglar = { arreglar() },
                // 2.23.1 (A): una invitación nueva suya, desde cualquiera de los dos lados.
                onAbrirInvitacion = onAnadirDeNuevo,
            )
            resultadoArreglar?.let { LineaResultadoArreglar(it) }
            // Usó su PIN de pánico (docs/diseno-panico-y-voz.md §7.4): su
            // PrivChat se borró. El compositor sigue (puede querer escribirse
            // lo que pasó), pero nada le llegará; «Ocultar» quita la banda.
            contact.panicoRecibido?.let { cuando ->
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconoDecorativo(R.drawable.ic_aviso, tinte = MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.panico_recibido_banda, contact.name, fechaCorta(cuando)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { scope.launch { panico?.ocultarRecibido(contact.peerId) } }) { Text(stringResource(R.string.panico_recibido_ocultar)) }
                }
            }
            // Bloqueado (1.14.0): se dice aqui y el compositor desaparece.
            if (contact.bloqueado) {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.chat_bloqueado_banner, contact.name),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onBloquear(false) }) { Text(stringResource(R.string.desbloquear)) }
                }
            }
            // La nota privada y los mensajes fijados (1.14.0), locales los dos.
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
            // 1.16.0: la banda solo pasada la ventana previsible (entregaEnDuda),
            // con el reloj de pantalla para que aparezca a su hora aunque el
            // motor no refresque entre medias; el boton «Ahora» sigue ahi.
            // Bloqueado (1.14.0): sus ACK se descartan con todo lo suyo, asi que
            // «sin confirmar» no dice nada mientras dure el bloqueo.
            val ahoraSegundos = rememberAhoraSegundos()
            val enDuda = remember(messages, ahoraSegundos) { messages.any { it.entregaEnDuda(ahoraSegundos) } }
            if (enDuda && !contact.bloqueado) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.chat_unconfirmed_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.chat_retry_now)) }
                }
            }

            // El fondo va bajo la lista Y la barra de escribir (O97, 14-11: la
            // barra flota sobre el fondo), no en el Scaffold: la barra de
            // arriba y los avisos quedan sobre superficie normal.
            Column(Modifier.weight(1f).fillMaxWidth().fondoDeChatConDefecto(contact.fondo)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
            ) {
                if (messages.isEmpty()) {
                    item {
                        if (diaDelDiario != null && agenda != null) {
                            CabeceraDelDia(estadoDiario, todas, agenda.sueltos, agenda.diario, hayNotas = false, onIrA = irANotaDesdeElDiario)
                        } else {
                            EmptyConversation(contact.esPropio)
                        }
                    }
                }
                itemsIndexed(messages, key = { _, m -> m.id }) { indice, message ->
                    // O107: una foto de un álbum la pinta la primera del álbum.
                    // Por eso la separación va a mano y no con spacedBy: los
                    // elementos vacíos sumarían huecos.
                    val papel = papeles.getOrNull(indice) ?: Albumes.Papel.Solo
                    if (papel is Albumes.Papel.Miembro) return@itemsIndexed
                    Column(Modifier.fillMaxWidth().padding(top = if (indice == 0) 0.dp else separacionBurbujas)) {
                    // Cabecera de dia en el primer mensaje de cada jornada, y
                    // el corte de «mensajes nuevos» donde lo dejaste. Los dos
                    // van DENTRO del item para no correr los indices.
                    val anterior = messages.getOrNull(indice - 1)
                    if (diaDelDiario != null && agenda != null) {
                        // La pagina del dia: su cabecera en vez del separador, tambien dentro del item.
                        if (indice == 0) {
                            CabeceraDelDia(estadoDiario, todas, agenda.sueltos, agenda.diario, hayNotas = true, onIrA = irANotaDesdeElDiario)
                        }
                    } else if (anterior == null || diaLocalDe(anterior.createdAt) != diaLocalDe(message.createdAt)) {
                        SeparadorDia(message.createdAt)
                    }
                    if (indice == primerNoLeido || (papel is Albumes.Papel.Cabeza && primerNoLeido in papel.miembros)) SeparadorNuevos()
                    // T1 en su sitio: entre el último mensaje anterior a la
                    // restauración y el primero posterior. Dentro del item, como
                    // la cabecera de día, para no correr los índices.
                    if (restablecidaEn != null && restablecidaEn <= message.createdAt &&
                        (anterior == null || restablecidaEn > anterior.createdAt)
                    ) {
                        LineaRestablecida()
                    }
                    // La tarjeta del directo de un contacto (docs/diseno-llamadas-grupo-y-directos.md §10)
                    // es una línea de sistema con su «Entrar», no una burbuja.
                    if (message.sala != null) TarjetaDirectoContacto(message, contact) else
                    if (papel is Albumes.Papel.Cabeza) {
                        val fotos = papel.miembros.map { messages[it] }
                        BurbujaAlbum(
                            fotos = fotos,
                            cache = cacheMiniaturas,
                            cargarAdjunto = cargarAdjunto,
                            esPropio = contact.esPropio,
                            ahoraSegundos = ahoraSegundos,
                            resaltado = fotos.any { it.id == resaltadoId },
                            busqueda = if (buscando) consulta else "",
                            coincidenciaActual = buscando && coincidencias.getOrNull(matchActual) in papel.miembros,
                            seleccionActiva = seleccionados.isNotEmpty(),
                            seleccionados = seleccionados,
                            onVerImagen = { viendoImagen = it },
                            onAlternarSeleccion = { alternarSeleccion(it) },
                            onEmpezarSeleccion = { seleccionados = setOf(it) },
                        )
                    } else MessageBubble(
                        onContinuarTransferencia = onContinuarTransferencia,
                        traduccion = estadoTraduccion,
                        message = message,
                        nombre = contact.name,
                        onOpenAttachment = onOpenAttachment,
                        onReply = { citando = it },
                        cacheMiniaturas = cacheMiniaturas,
                        reproductor = reproductor,
                        cargarAdjunto = cargarAdjunto,
                        onVerImagen = { viendoImagen = it },
                        onVerVideo = { viendoVideo = it },
                        onVerUnaVez = { viendoUnaVez = it },
                        esPropio = contact.esPropio,
                        ahoraSegundos = ahoraSegundos,
                        onEnlace = { enlacePendiente = it },
                        onSeleccionar = { seleccionando = it },
                        resaltado = message.id == resaltadoId,
                        busqueda = if (buscando) consulta else "",
                        coincidenciaActual = buscando && coincidencias.getOrNull(matchActual) == indice,
                        onIrACita = { idCitado ->
                            saltarA(messages.indexOfFirst { it.id == idCitado })
                        },
                        onPedirReenvio = { reenviando = listOf(it) },
                        onPedirBorrado = { borrandoMensaje = it },
                        onGuardarAdjunto = onGuardarAdjunto,
                        onUnirseCanal = onUnirseCanal,
                        onUsarMalla = onUsarMalla,
                        nombreContacto = contact.name,
                        onReaccionar = { emoji -> onReaccionar(message.id, emoji) },
                        seleccionActiva = seleccionados.isNotEmpty(),
                        seleccionado = message.id in seleccionados,
                        onAlternarSeleccion = { alternarSeleccion(message.id) },
                        onEmpezarSeleccion = { seleccionados = setOf(message.id) },
                        onFijar = onFijarMensaje,
                        onPendiente = onPendiente,
                        onRecordar = { recordandoPara = it },
                        onEnviarAhora = onEnviarAhora,
                        onCancelarProgramado = onCancelarProgramado,
                        onEditar = { editando = it; citando = null; draft = it.body },
                        onEliminarParaTodos = { eliminandoParaTodos = it },
                        // Mis notas con agenda: poner fecha, y las casillas.
                        onFecha = if (agenda != null) { { fechando = it } } else null,
                        onHecha = agenda?.acciones?.onHecha,
                        onCasilla = agenda?.onCasilla,
                    )
                    // T1 después de todo lo que hay: la restauración es lo último que pasó.
                    if (indice == messages.lastIndex && restablecidaEn != null && restablecidaEn > message.createdAt) {
                        LineaRestablecida()
                    }
                    }
                }
                // Detras de todo, asi no corre los indices de las burbujas.
                if (diaDelDiario != null && agenda != null) {
                    item(key = "diario-recuerdos") { RecuerdosDelDia(estadoDiario, todas, agenda.diario, onIrA = irANotaDesdeElDiario) }
                }
            }

            // Bajar al final: aparece solo cuando te has ido hacia arriba, que
            // es cuando hace falta. Sin el, subir a releer dejaba sin vuelta.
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

            // En el diario solo se escribe en la pagina de hoy: el dia de una nota es el dia en que se guardo (§3.2).
            val paginaPasada = diaDelDiario != null && diaDelDiario != FormatoAgenda.hoy()
            if (!contact.bloqueado && !contact.caducado && !contact.pendienteClaves && !paginaPasada) Composer(
                draft = draft,
                onDraftChange = { draft = it },
                citando = citando,
                nombreContacto = contact.name,
                onCancelarCita = { citando = null },
                onAttachFile = onAttachFile,
                onAttachGallery = onAttachGallery,
                onAttachCamera = onAttachCamera,
                onAttachVideo = onAttachVideo,
                onAttachScan = onAttachScan,
                onAttachLugar = { eligiendoLugar = true },
                onEnviarMonero = if (moneroDisponible) ({ enviandoMonero = true }) else null,
                onSendVoiceNote = onSendVoiceNote,
                onVozSoltada = onSendVoiceNoteId?.let { enviarConId ->
                    {
                        // Pintada al soltar, con el nombre que llevará; el
                        // códec termina después y entonces sale con este id.
                        val id = nuevoIdDeMensaje()
                        val nombre = GrabadoraVoz.nombreNota()
                        optimistas.add(
                            mensajeAdjuntoProvisional(id, nombre, 0, "", System.currentTimeMillis() / 1000.0, preparando = -1f),
                        )
                        listState.requestScrollToItem(messages.size)
                        val alTerminar: (ByteArray?) -> Unit = { datos ->
                            if (datos == null) EnviosProvisionales.descartar(contact.peerId, id)
                            else enviarConId(nombre, datos, id)
                        }
                        alTerminar
                    }
                },
                vozMallaAuto = vozMallaAuto,
                onSendVozMalla = onSendVozMalla,
                vozDistorsionada = contact.vozDistorsionada,
                onSend = {
                    MedidaPintado.marcarEnvio(draft)
                    // El campo se vacia ANTES de enviar: si el motor lo rechaza en
                    // el acto, [enviarPropio] puede devolver el texto sin que esta
                    // misma linea lo vuelva a borrar.
                    val e = editando
                    val escrito = draft
                    val cita = citando
                    draft = ""
                    citando = null
                    if (e != null) {
                        onEditar(e, escrito)
                        editando = null
                    } else {
                        enviarPropio(escrito, cita)
                    }
                },
                onProgramar = when {
                    editando != null -> null
                    // En Mis notas el reloj es un calendario: la nota nace con fecha.
                    contact.esPropio -> if (agenda != null) { { fechandoBorrador = true } } else null
                    else -> { { programando = true } }
                },
                programarEsFecha = contact.esPropio,
                onLista = if (agenda != null && editando == null) { { draft = es.secureaudit.privchat.agenda.Casillas.empezar(draft) } } else null,
                editando = editando,
                onCancelarEdicion = { editando = null; draft = "" },
                onContenidoTeclado = onContenidoTeclado,
            )
            }
        }
    }

    // La agenda de Mis notas: la hoja de fecha, sobre el borrador o sobre una nota.
    if (fechandoBorrador && agenda != null) {
        HojaFecha(
            inicial = null,
            textoInicial = draft,
            etiquetas = agenda.etiquetas,
            onGuardar = { _, datos ->
                agenda.acciones.onNueva(draft, datos)
                draft = ""
                citando = null
            },
            onDismiss = { fechandoBorrador = false },
        )
    }
    fechando?.let { m ->
        if (agenda != null) {
            HojaFecha(
                inicial = m.agenda,
                etiquetas = agenda.etiquetas,
                onGuardar = { _, datos -> agenda.acciones.onFecha(m.id, datos) },
                onQuitar = if (m.agenda != null) { { agenda.acciones.onQuitarFecha(m.id) } } else null,
                onDismiss = { fechando = null },
            )
        }
    }

    // Lote A (1.14.0): programar el envio, recordatorio, nota y bloqueo.
    if (programando) {
        OpcionesTiempoDialog(
            titulo = stringResource(R.string.programar_titulo),
            conQuitar = false,
            onElegir = { cuando ->
                onProgramar(draft, citando?.id, cuando)
                draft = ""
                citando = null
            },
            onFechaLibre = { programandoConFecha = true },
            onDismiss = { programando = false },
        )
    }
    if (programandoConFecha) {
        MomentoDialog(
            titulo = stringResource(R.string.programar_titulo),
            // Un texto sin cifrar por el ratchet no espera mas de un año (§11.2).
            maximoS = es.secureaudit.privchat.chat.PROGRAMADO_MAX_S - 24 * 3600,
            onElegir = { cuando ->
                onProgramar(draft, citando?.id, cuando)
                draft = ""
                citando = null
            },
            onDismiss = { programandoConFecha = false },
        )
    }
    recordandoPara?.let { m ->
        OpcionesTiempoDialog(
            titulo = stringResource(R.string.recordatorio_titulo),
            conQuitar = m.recordatorio != null,
            onElegir = { onRecordar(m, it) },
            onQuitar = { onRecordar(m, null) },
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

    if (editandoNota) {
        NotaDialog(nota, onGuardar = onNota, onDismiss = { editandoNota = false })
    }
    eliminandoParaTodos?.let { m ->
        EliminarParaTodosDialog(onConfirmar = { onEliminarParaTodos(m) }, onDismiss = { eliminandoParaTodos = null })
    }
    if (denunciando) {
        // A quien ya esta bloqueado no se le ofrece bloquear otra vez.
        if (contact.bloqueado) {
            DialogoDenunciar(QueSeDenuncia.CONTACTO, onCerrar = { denunciando = false })
        } else {
            DialogoDenunciar(
                QueSeDenuncia.CONTACTO,
                onCerrar = { denunciando = false },
                cortar = stringResource(R.string.bloquear),
                onCortar = { confirmandoBloqueo = true },
            )
        }
    }
    if (topePanico) {
        AlertDialog(
            onDismissRequest = { topePanico = false },
            title = { Text(stringResource(R.string.panico_contacto_menu)) },
            text = { Text(stringResource(R.string.panico_contacto_tope)) },
            confirmButton = { TextButton(onClick = { topePanico = false }) { Text(stringResource(R.string.close)) } },
        )
    }
    if (confirmandoVoz) {
        AlertDialog(
            onDismissRequest = { confirmandoVoz = false },
            title = { Text(stringResource(R.string.voz_distorsion_titulo)) },
            text = { Text(stringResource(R.string.voz_distorsion_texto, contact.name)) },
            confirmButton = {
                TextButton(onClick = { confirmandoVoz = false; scope.launch { panico?.voz(contact.peerId, true) } }) {
                    Text(stringResource(R.string.voz_distorsion_activar))
                }
            },
            dismissButton = { TextButton(onClick = { confirmandoVoz = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmandoBloqueo) {
        AlertDialog(
            onDismissRequest = { confirmandoBloqueo = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.bloquear_confirm_titulo, contact.name)) },
            text = { Text(stringResource(R.string.bloquear_confirm_texto)) },
            confirmButton = {
                TextButton(onClick = { confirmandoBloqueo = false; onBloquear(true) }) {
                    Text(stringResource(R.string.bloquear), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmandoBloqueo = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    // Pie de la foto pendiente: miniatura + campo, y de ahi a enviar. Es el
    // mismo dialogo que el de los canales; el pie viaja dentro del mismo
    // adjunto cifrado (AttachmentPayload v2) y solo se ofrece para fotos.
    fotosPendientes.takeIf { it.isNotEmpty() }?.let { fotos ->
        val foto = fotos.first()
        // El pie y el interruptor sobreviven a quitar una foto de la tira.
        var pie by remember(contact.peerId) { mutableStateOf("") }
        var unaVez by remember(contact.peerId) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = onDescartarFoto,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = {
                Text(
                    if (fotos.size == 1) stringResource(R.string.chat_enviar_foto)
                    else pluralStringResource(R.plurals.chat_enviar_fotos, fotos.size, fotos.size),
                )
            },
            text = {
                Column {
                    if (fotos.size == 1) {
                        val miniatura = remember(foto) {
                            Fotos.decodificar(foto.content, Fotos.LADO_MINIATURA, paraMiniatura = true)
                        }
                        miniatura?.let {
                            Image(
                                bitmap = it.asImageBitmap(),
                                contentDescription = foto.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    } else {
                        TiraFotosPendientes(fotos, onQuitar = onQuitarFoto)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pie,
                        onValueChange = { if (it.length <= PIE_MAX_CARACTERES) pie = it },
                        placeholder = {
                            Text(stringResource(if (fotos.size == 1) R.string.canal_pie_placeholder else R.string.fotos_pie_primera))
                        },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // Foto de un solo uso (1.16.0): solo si el contacto ha
                    // enseñado que sabe abrirla; si no, apagado y explicado.
                    // Contigo mismo (Mis notas) no tiene sentido, y no sale.
                    if (!contact.esPropio) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.una_vez_interruptor),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        androidx.compose.material3.Switch(
                            checked = unaVez && contact.soportaUnaVez,
                            onCheckedChange = { unaVez = it },
                            enabled = contact.soportaUnaVez,
                        )
                    }
                    Text(
                        if (contact.soportaUnaVez) {
                            stringResource(R.string.una_vez_explicacion)
                        } else {
                            stringResource(R.string.una_vez_no_soportado, contact.name)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onEnviarFoto(pie, unaVez && contact.soportaUnaVez) }) { Text(stringResource(R.string.chat_send)) }
            },
            dismissButton = {
                TextButton(onClick = onDescartarFoto) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // O102 (15-11): el perfil. Sus filas son las entradas que antes tenía el ⋮,
    // con las MISMAS condiciones y las mismas acciones; lo que abre un diálogo
    // sale encima del perfil, y lo que lleva a otra pantalla lo cierra antes.
    if (viendoPerfil && !contact.esPropio) {
        val lista = es.secureaudit.privchat.llamada.DisponibilidadLlamada.LISTA
        val llamarPerfil = onLlamar?.let { rememberConMicro(it) }
        val videoPerfil = onVideollamar?.let { rememberConCamaraYMicro(it) }
        val llamadasActivas = disponibilidadLlamada == lista ||
            disponibilidadLlamada == es.secureaudit.privchat.llamada.DisponibilidadLlamada.ESPERANDO
        val saliendo: (() -> Unit) -> () -> Unit = { accion -> { viendoPerfil = false; accion() } }
        val alternarPanico: () -> Unit = {
            val quiere = !contact.avisoPanico
            scope.launch { if (panico?.marcar(contact.peerId, quiere) == false) topePanico = true }
        }
        val alternarVoz: () -> Unit = {
            if (contact.vozDistorsionada) scope.launch { panico?.voz(contact.peerId, false) } else confirmandoVoz = true
        }
        val alternarLlamadas: () -> Unit = {
            if (llamadasActivas) onActivarLlamadas(false) {} else dialogoLlamadas = {}
        }
        val conClaves = !contact.caducado
        PerfilContacto(
            contact = contact,
            mensajes = messages,
            nota = nota,
            cache = cacheMiniaturas,
            cargarAdjunto = cargarAdjunto,
            acciones = AccionesPerfil(
                onVerFoto = contact.foto?.let { { viendoFotoPerfil = true } },
                onRenombrar = { renaming = true },
                onLlamar = llamarPerfil?.let { llamar ->
                    saliendo { if (disponibilidadLlamada == lista) llamar() else dialogoLlamadas = llamar }
                },
                onVideo = videoPerfil?.let { video ->
                    saliendo { if (disponibilidadLlamada == lista) video() else dialogoLlamadas = video }
                },
                onBuscar = saliendo { buscando = true },
                onMultimedia = { viendoGaleria = true },
                onVerImagen = { viendoImagen = it },
                onVerificar = if (conClaves) saliendo(onVerifyInPerson) else null,
                onArreglar = if (ofreceArreglar(contact)) ({ arreglar() }) else null,
                arreglando = arreglando,
                resultadoArreglar = resultadoArreglar,
                onEfimero = { eligiendoEfimero = true },
                onFondo = { eligiendoFondo = true },
                onNota = { editandoNota = true },
                panico = if (tienePinPanico && conClaves && contact.tieneSesion && !contact.bloqueado) contact.avisoPanico to alternarPanico else null,
                voz = if (conClaves) contact.vozDistorsionada to alternarVoz else null,
                llamadas = if (onLlamar != null) llamadasActivas to alternarLlamadas else null,
                onEnPersona = if (conClaves) saliendo(onAbrirEnPersona) else null,
                onMallaPropia = if (conClaves) saliendo(onCrearMallaPropia) else null,
                onCrearPaquete = if (conClaves) saliendo(onCrearPaquete) else null,
                onImportarPaquete = if (conClaves) saliendo(onImportarPaquete) else null,
                onVaciar = { vaciando = true },
                onBloquear = { if (contact.bloqueado) onBloquear(false) else confirmandoBloqueo = true },
                onDenunciar = { denunciando = true },
                onBorrar = { deleting = true },
            ),
            onCerrar = { viendoPerfil = false },
        )
    }

    if (viendoFotoPerfil) {
        contact.foto?.let { VisorFotoPerfil(it, contact.name) { viendoFotoPerfil = false } }
    }

    // O106: «Ir a una fecha». El primer mensaje de ese día, o el siguiente que
    // haya; si es después del último, el último. Con el mismo destello.
    if (eligiendoFecha) SelectorFechaChat(
        onElegir = { dia ->
            val i = BusquedaTexto.indiceDesdeDia(messages, dia)
            saltarA(if (i >= 0) i else messages.lastIndex)
        },
        onCerrar = { eligiendoFecha = false },
    )

    viendoImagen?.let { imagen ->
        // Todas las fotos de la conversacion, en orden: el visor pasa de una
        // a otra con el dedo (1.13.1) en vez de salir y volver a entrar.
        val fotos = remember(messages) {
            messages.mapNotNull { it.attachment }.filter { Multimedia.esImagen(it.name) && !it.unaVez && it.enApp() }
        }
        VisorImagenes(
            fotos = fotos.ifEmpty { listOf(imagen) },
            inicial = fotos.indexOfFirst { it.id == imagen.id }.coerceAtLeast(0),
            cargar = cargarAdjunto,
            onAbrirFuera = { onOpenAttachment(it) },
            // Cerrar el visor antes de guardar: la advertencia vive en la
            // pantalla de fondo y un visor a pantalla completa la taparía.
            onGuardar = {
                viendoImagen = null
                onGuardarAdjunto(it)
            },
            onCerrar = { viendoImagen = null },
        )
    }

    viendoUnaVez?.let { foto ->
        // Al cerrar se borra: el motor la deja como «vista» y sin fichero.
        VisorUnaVez(
            attachment = foto,
            cargar = cargarAdjunto,
            onCerrar = {
                viendoUnaVez = null
                onVistaUnaVez(foto)
            },
        )
    }

    viendoVideo?.let { video ->
        // Todos los videomensajes de la conversacion, en orden: se pasa de
        // uno a otro con el dedo (1.16.0), como con las fotos. «Responder
        // con video» solo sobre uno recibido (§7.5).
        val videos = remember(messages) {
            messages.mapNotNull { m -> m.attachment?.takeIf { Multimedia.esVideo(it.name) && it.enApp() } }
        }
        val propios = remember(messages) {
            messages.filter { it.outgoing }.mapNotNull { it.attachment?.id }.toSet()
        }
        VisorVideos(
            videos = videos.ifEmpty { listOf(video) },
            inicial = videos.indexOfFirst { it.id == video.id }.coerceAtLeast(0),
            propios = propios,
            cargar = cargarAdjunto,
            onAbrirFuera = { onOpenAttachment(it) },
            onGuardar = {
                viendoVideo = null
                onGuardarAdjunto(it)
            },
            onCerrar = { viendoVideo = null },
            onResponderVideo = {
                viendoVideo = null
                onResponderVideo()
            },
        )
    }

    enlacePendiente?.let { url ->
        val contextoEnlace = LocalContext.current
        AvisoEnlaceOLugar(
            url = url,
            onAbrir = {
                enlacePendiente = null
                onOpenLink(url)
            },
            onCopiar = {
                enlacePendiente = null
                copiarSensible(contextoEnlace, url)
            },
            onDismiss = { enlacePendiente = null },
        )
    }

    seleccionando?.let { texto ->
        SeleccionTextoDialog(texto = texto, onDismiss = { seleccionando = null })
    }

    // «Lugar»: lo que viaja es un texto normal, con su cita si la había (§6.2).
    if (eligiendoLugar) SelectorLugarPantalla(
        onEnviar = { texto ->
            eligiendoLugar = false
            enviarPropio(texto, citando)
            citando = null
        },
        onDismiss = { eligiendoLugar = false },
    )

    // Pedir la dirección, esperar a que su teléfono conteste y pagar (§6.1).
    if (enviandoMonero) EnviarMoneroAContacto(contact.peerId, contact.name) { enviandoMonero = false }

    borrandoMensaje?.let { mensaje ->
        AlertDialog(
            onDismissRequest = { borrandoMensaje = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(if (contact.esPropio) R.string.delete_note_title else R.string.delete_msg_title)) },
            // En Mis notas no hay «otro extremo»: la nota se borra y ya.
            text = { Text(stringResource(if (contact.esPropio) R.string.delete_note_text else R.string.delete_msg_text)) },
            confirmButton = {
                TextButton(onClick = {
                    borrandoMensaje = null
                    onDeleteMessage(mensaje)
                }) { Text(stringResource(R.string.msg_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { borrandoMensaje = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // El borrado de una seleccion dice lo mismo que el de uno solo: se borra
    // aqui y nada mas. No hay «borrar para todos» y la app no lo insinua.
    if (borrandoSeleccion) {
        AlertDialog(
            onDismissRequest = { borrandoSeleccion = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(if (contact.esPropio) R.string.delete_note_title else R.string.delete_msg_title)) },
            // En Mis notas no hay «otro extremo»: la nota se borra y ya.
            text = { Text(stringResource(if (contact.esPropio) R.string.delete_note_text else R.string.delete_msg_text)) },
            confirmButton = {
                TextButton(onClick = {
                    borrandoSeleccion = false
                    // Copia antes de vaciar: onDeleteMessage refresca el
                    // estado y la lista se recompone mientras se recorre.
                    val marcados = messages.filter { it.id in seleccionados }
                    seleccionados = emptySet()
                    marcados.forEach { onDeleteMessage(it) }
                }) { Text(stringResource(R.string.msg_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { borrandoSeleccion = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // La galeria de la conversacion: todo lo que se ha compartido aqui, de un
    // vistazo. Se descifra en memoria como en las burbujas, sin dejar nada en
    // claro en disco.
    if (viendoGaleria) {
        GaleriaChat(
            mensajes = messages,
            cache = cacheMiniaturas,
            reproductor = reproductor,
            cargarAdjunto = cargarAdjunto,
            onVerImagen = { viendoGaleria = false; viendoImagen = it },
            onVerVideo = { viendoGaleria = false; viendoVideo = it },
            onAbrir = onOpenAttachment,
            onCerrar = { viendoGaleria = false },
        )
    }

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
                        androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 360.dp)) {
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

    if (eligiendoFondo) {
        FondoDialog(
            actual = contact.fondo,
            onDismiss = { eligiendoFondo = false },
            onPick = {
                eligiendoFondo = false
                onSetFondo(it)
            },
        )
    }

    if (eligiendoEfimero) {
        // Las opciones: cada una es (etiqueta, segundos-o-null). null desactiva.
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
                        stringResource(R.string.ephemeral_explanation),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    for ((etiqueta, segundos) in opciones) {
                        val activa = contact.ephemeralTtl == segundos
                        TextButton(onClick = {
                            eligiendoEfimero = false
                            onSetEphemeral(segundos)
                        }) {
                            Text(
                                (if (activa) "✓  " else "") + stringResource(etiqueta),
                                color = if (activa) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { eligiendoEfimero = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // Mis notas con agenda (§10.1): vaciar pregunta, con los numeros delante,
    // y lo que viene marcado es lo que no se lleva las citas por venir.
    val porVenir = if (agenda != null) messages.count { it.agenda != null && it.agenda?.hecha == null } else 0
    if (vaciando && agenda != null && porVenir > 0) {
        var conservar by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { vaciando = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.chat_clear_title)) },
            text = {
                Column {
                    Text(pluralStringResource(R.plurals.agenda_vaciar_aviso, porVenir, porVenir))
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().clickable { conservar = true }, verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(selected = conservar, onClick = { conservar = true })
                        Text(stringResource(R.string.agenda_vaciar_notas))
                    }
                    Row(Modifier.fillMaxWidth().clickable { conservar = false }, verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(selected = !conservar, onClick = { conservar = false })
                        Text(stringResource(R.string.agenda_vaciar_todo))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vaciando = false
                    agenda.onVaciar(conservar)
                }) { Text(stringResource(R.string.chat_clear_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { vaciando = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    } else if (vaciando) {
        AlertDialog(
            onDismissRequest = { vaciando = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.chat_clear_title)) },
            text = { Text(stringResource(R.string.chat_clear_text)) },
            confirmButton = {
                TextButton(onClick = {
                    vaciando = false
                    // Vaciar el chat se lleva tambien lo que estaba a medio escribir.
                    draft = ""
                    onClearConversation()
                }) { Text(stringResource(R.string.chat_clear_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { vaciando = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (renaming) {
        RenameDialog(
            // El nombre guardado, no el pintado: este puede llevar «~» o el grupo.
            actual = contact.nombreLocal,
            onDismiss = { renaming = false },
            onConfirm = { nuevo ->
                renaming = false
                onRename(nuevo)
            },
        )
    }

    if (verifying) {
        VerifyDialog(
            contact = contact,
            onDismiss = { verifying = false },
            onResult = {
                verifying = false
                onSetVerified(it)
            },
        )
    }

    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.chat_delete_title, contact.name)) },
            text = {
                Text(
                    stringResource(R.string.chat_delete_explanation),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    draft = ""
                    onDelete()
                }) { Text(stringResource(R.string.chat_delete_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    }
}

@Composable
private fun MessageBubble(
    message: MessageUi,
    /** La traduccion de esta conversacion (docs/diseno-traduccion-chats.md §7.2); null = no se ofrece. */
    traduccion: EstadoTraduccion? = null,
    /** Nombre del contacto, para etiquetar sus mensajes citados. */
    nombre: String,
    onOpenAttachment: (AttachmentUi) -> Unit,
    /** 1.20.0: retomar una transferencia grande que se rindió. */
    onContinuarTransferencia: (String) -> Unit = {},
    onReply: (MessageUi) -> Unit = {},
    cacheMiniaturas: CacheMiniaturas,
    reproductor: ReproductorVoz,
    cargarAdjunto: suspend (String) -> ByteArray?,
    onVerImagen: (AttachmentUi) -> Unit,
    onVerVideo: (AttachmentUi) -> Unit,
    /** Foto de un solo uso (1.16.0): abrir la entrante. */
    onVerUnaVez: (AttachmentUi) -> Unit = {},
    /** Mis notas (1.17.0): sin etiqueta de estado ni «eliminar para todos». */
    esPropio: Boolean = false,
    /** Reloj de pantalla para «enviando…» / «sin confirmar» (1.16.0). */
    ahoraSegundos: Double = System.currentTimeMillis() / 1000.0,
    onEnlace: (String) -> Unit,
    onSeleccionar: (String) -> Unit,
    /** true un instante tras saltar aquí desde una cita o la búsqueda. */
    resaltado: Boolean = false,
    /** O106: lo que se está buscando (vacío = nada) y si esta es la coincidencia actual. */
    busqueda: String = "",
    coincidenciaActual: Boolean = false,
    /** El toque en la cita, con el id del mensaje citado. */
    onIrACita: (String) -> Unit = {},
    onPedirReenvio: (MessageUi) -> Unit = {},
    onPedirBorrado: (MessageUi) -> Unit = {},
    onGuardarAdjunto: (AttachmentUi) -> Unit = {},
    onUnirseCanal: (String) -> Unit = {},
    /** Un mensaje que trae el enlace de una malla propia (§21): usarla con este contacto. */
    onUsarMalla: (String) -> Unit = {},
    nombreContacto: String = "",
    /** Reacciona con este emoji; el mismo otra vez quita la tuya. */
    onReaccionar: (String) -> Unit = {},
    /** true si hay una seleccion multiple en marcha: el toque marca y desmarca. */
    seleccionActiva: Boolean = false,
    seleccionado: Boolean = false,
    onAlternarSeleccion: () -> Unit = {},
    onEmpezarSeleccion: () -> Unit = {},
    /** Lote A (1.14.0). */
    onFijar: (MessageUi, Boolean) -> Unit = { _, _ -> },
    onPendiente: (MessageUi, Boolean) -> Unit = { _, _ -> },
    onRecordar: (MessageUi) -> Unit = {},
    onEnviarAhora: (MessageUi) -> Unit = {},
    onCancelarProgramado: (MessageUi) -> Unit = {},
    /** Lote B. */
    onEditar: (MessageUi) -> Unit = {},
    onEliminarParaTodos: (MessageUi) -> Unit = {},
    /** Mis notas con agenda: poner o cambiar la fecha, dar por hecha y marcar casillas. Null en lo demas. */
    onFecha: ((MessageUi) -> Unit)? = null,
    onHecha: ((msgId: String, hecha: Boolean, ocurrencia: es.secureaudit.privchat.agenda.Fecha?) -> Unit)? = null,
    onCasilla: ((msgId: String, linea: Int) -> Unit)? = null,
    // Ajustes → Apariencia: en las mías, el color elegido (ver ConColorPropio).
) = ConColorPropio(message.outgoing) {
    val context = LocalContext.current
    /** Menú de acciones del mensaje, el de la pulsación larga. */
    var menuMensaje by remember { mutableStateOf(false) }
    val outgoing = message.outgoing
    // Lo que se puede traducir de este mensaje (su texto o su pie); null en los propios y en lo que no es texto.
    val traducible = remember(message) { message.traducible() }
    // La forma y el relleno de Ajustes → Apariencia (por defecto, 18/4 y 14/10).
    val shape = formaBurbuja(outgoing)
    val densidad = es.secureaudit.privchat.ui.theme.LocalApariencia.current.densidad
    // Un aviso de pánico recibido (docs/diseno-panico-y-voz.md §7.4) es una
    // tarjeta de aviso, no una burbuja: escudo, fondo de error y el pie.
    val tarjetaPanico = message.esPanico && !outgoing
    // O99: una pegatina va sin burbuja (fondo transparente), como en las apps grandes.
    val pegatina = message.attachment?.let {
        es.secureaudit.p2pmsg.comun.ImagenAnimada.esPegatina(it.name) && !it.unaVez && it.preparando == null && !it.enCurso
    } == true
    // O104 (15-11): una burbuja de foto se ajusta a la foto —sin el hueco vacío
    // al lado— y la rodea con un margen fino, como en las apps grandes. Vale
    // también para la provisional de lo que se está enviando (y el GIF de O100).
    val fondoBusqueda = fondoResaltado(coincidenciaActual)
    val fotoEnBurbuja = message.attachment?.let {
        !pegatina && Multimedia.esImagen(it.name) && !it.unaVez && !it.enCurso &&
            (it.enApp() || it.preparando != null) && message.pago == null && message.llamada == null && !message.borradoRemoto
    } == true
    val container = when {
        // El destello del salto (cita o busqueda) manda sobre la direccion.
        resaltado -> MaterialTheme.colorScheme.tertiaryContainer
        pegatina -> Color.Transparent
        tarjetaPanico -> MaterialTheme.colorScheme.errorContainer
        outgoing -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }

    Column(
        // Fallo 114: en depuración, cuándo se dibuja por primera vez la burbuja propia.
        Modifier.fillMaxWidth().medirPintado(message.body, outgoing),
        horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start,
    ) {
    Box(contentAlignment = if (outgoing) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            color = container,
            shape = shape,
            // Una burbuja marcada se rodea de un borde vivo. El tinte de fondo
            // no valia: en las salientes quedaba casi igual que el verde de
            // siempre y no se sabia que estaba elegido.
            border = if (seleccionado) {
                androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else null,
            modifier = Modifier
                .widthIn(max = 300.dp)
                // Pulsacion larga, como en cualquier app de mensajeria: es el
                // gesto que la gente ya prueba sin que nadie se lo explique.
                // Abre un menu y no cita directamente: citar, copiar y
                // seleccionar comparten el mismo gesto, y elegir a ciegas por
                // el usuario era lo que impedia copiar (se activaba la cita).
                .combinedClickable(
                    onClick = { if (seleccionActiva) onAlternarSeleccion() },
                    onLongClick = { if (seleccionActiva) onAlternarSeleccion() else menuMensaje = true },
                )
                // Deslizar la burbuja hacia el centro responde, que es el gesto
                // que la gente ya tiene en los dedos. Solo se activa fuera del
                // modo seleccion, donde el arrastre significaria otra cosa.
                .pointerInput(message.id, seleccionActiva) {
                    if (seleccionActiva) return@pointerInput
                    var recorrido = 0f
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            // El umbral se mide contra el ancho de la pantalla
                            // para que no dependa del tamaño de la burbuja.
                            if (kotlin.math.abs(recorrido) > 64.dp.toPx()) onReply(message)
                            recorrido = 0f
                        },
                        onDragCancel = { recorrido = 0f },
                    ) { _, delta -> recorrido += delta }
                },
        ) {
            Column(
                if (fotoEnBurbuja) {
                    // El ancho lo pone la foto (su ancho intrínseco es el exacto, O104).
                    Modifier.width(IntrinsicSize.Min).padding(5.dp)
                } else {
                    Modifier.padding(horizontal = densidad.burbujaH.dp, vertical = densidad.burbujaV.dp)
                },
            ) {
                val cita = message.cita
                if (message.replyTo != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            // Tocar la cita lleva al original, como en todas
                            // las mensajerias. Si el original ya no esta (la
                            // cita dice "ya no esta"), el salto no hace nada.
                            .clickable { message.replyTo?.let(onIrACita) },
                    ) {
                        Row(Modifier.height(IntrinsicSize.Min)) {
                            // La barra de color es lo que hace que se lea como
                            // cita de un vistazo, sin tener que interpretar nada.
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                if (cita != null) {
                                    Text(
                                        text = if (cita.mia) stringResource(R.string.chat_reply_you) else nombre,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        // Una cita a una historia (2.9.0): su pie, o «Historia».
                                        text = if (cita.historia) {
                                            "\uD83C\uDFAC " + cita.texto.ifBlank { stringResource(R.string.historias_cita) }
                                        } else {
                                            cita.texto
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                } else {
                                    // El original se borro por efimero, o nunca
                                    // llego. Se dice, en vez de fingir que no
                                    // habia cita.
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
                val attachment = message.attachment
                if (tarjetaPanico) {
                    IconoDecorativo(R.drawable.ic_aviso, tam = 20.dp, tinte = MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(Modifier.height(4.dp))
                }
                when {
                    // Un pago de Monero (docs/diseno-monedero-monero.md §6.1).
                    message.pago != null -> BurbujaPago(message.pago!!, outgoing)
                    // Una llamada del historial (docs/diseno-videollamadas.md §15.5).
                    message.llamada != null -> FilaLlamada(message.llamada!!)
                    // Lapida (lote B): el mensaje se pidio quitar; queda el hueco, en cursiva.
                    message.borradoRemoto -> Text(
                        stringResource(if (outgoing) R.string.lapida_propia else R.string.lapida_ajena),
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    attachment == null -> {
                        // Los enlaces se anotan una vez por cuerpo, no en cada
                        // recomposicion; el toque en uno entrega la URL a la
                        // advertencia, nunca al navegador directamente.
                        val colorEnlace = MaterialTheme.colorScheme.primary
                        if (onCasilla != null && es.secureaudit.privchat.agenda.Casillas.tiene(message.body)) {
                            // Una lista con casillas (Mis notas): texto plano
                            // por debajo, casillas por encima.
                            CuerpoConCasillas(message.body) { linea -> onCasilla(message.id, linea) }
                        } else if (onCasilla != null && busqueda.isBlank() && tarjetaEnlaceDe(message.body) != null) {
                            // Un enlace guardado en Mis notas (diario, §6): tarjeta
                            // con el dominio, hecha solo del texto; nada por la red.
                            TarjetaEnlaceNota(tarjetaEnlaceDe(message.body)!!, onEnlace)
                        } else if (lugarDe(message.body) != null) {
                            // Un mensaje que es solo un lugar (docs/diseno-lugar-en-mapa.md §5.2).
                            TarjetaLugar(lugarDe(message.body)!!)
                        } else ConTraduccion(
                            // Si esta traducido (§7.2): original, raya, traduccion y su etiqueta.
                            traduccion.takeIf { !outgoing }, message.id,
                            es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.TIPO_TEXTO, message.body, onEnlace = onEnlace,
                        ) {
                        if (tieneEnlaces(message.body)) {
                            val cuerpo = remember(message.body, colorEnlace) {
                                textoConEnlaces(message.body, colorEnlace, onEnlace)
                            }
                            Text(resaltarBusqueda(cuerpo, busqueda, fondoBusqueda), style = MaterialTheme.typography.bodyMedium)
                        } else if (busqueda.isNotBlank()) {
                            // O106: la palabra buscada, sobre fondo (fuerte en la actual).
                            Text(resaltarBusqueda(AnnotatedString(message.body), busqueda, fondoBusqueda), style = MaterialTheme.typography.bodyMedium)
                        } else {
                            Text(message.body, style = MaterialTheme.typography.bodyMedium)
                        }
                        }
                    }

                    // 2.24.0: un adjunto propio que aún no está en la base (la
                    // burbuja provisional): miniatura en memoria, «Preparando…»,
                    // o el fallo con «Reintentar» y «Borrar».
                    attachment.preparando != null -> BurbujaProvisional(message, attachment)

                    // Un adjunto a medio llegar (1.18.0): sin fichero aun; el
                    // avance, y el nombre en cuanto se sabe.
                    attachment.enCurso -> RecibiendoAdjunto(attachment)

                    // Foto de un solo uso (1.16.0): sin miniatura; la entrante se
                    // abre una vez desde aqui, la propia no se abre nunca.
                    attachment.unaVez -> BurbujaUnaVez(
                        attachment = attachment,
                        propia = outgoing,
                        onVer = { onVerUnaVez(attachment) },
                    )

                    // La imagen se pinta dentro, descifrando a memoria: ni la
                    // miniatura ni el visor dejan copia en claro en disco, al
                    // contrario que "abrir en otra app".
                    // Los visores de dentro cargan el adjunto entero: solo hasta
                    // Multimedia.LIMITE_EN_APP (1.18.0); por encima, la fila de archivo.
                    Multimedia.esImagen(attachment.name) && attachment.enApp() -> MiniaturaImagen(
                        attachment = attachment,
                        cache = cacheMiniaturas,
                        cargar = cargarAdjunto,
                        onVer = { onVerImagen(attachment) },
                        // Si no decodifica cae a la fila de archivo; en la burbuja
                        // ajustada a la foto (O104) necesita su propio ancho mínimo.
                        generico = { Box(Modifier.widthIn(min = 240.dp)) { FilaAdjunto(attachment, onOpenAttachment) } },
                    )

                    Multimedia.esAudio(attachment.name) && attachment.enApp() -> {
                        BurbujaAudio(
                            attachment = attachment,
                            reproductor = reproductor,
                            cargar = cargarAdjunto,
                            cache = cacheMiniaturas,
                        )
                        // «Transcribir» (§9): solo la nota recibida en Ogg Opus, y nunca la de ver una vez.
                        // En Mis notas (docs/diseno-diario-notas.md §8.1), también las propias: para buscarlas.
                        if ((!outgoing || traduccion?.soloVoz == true) && !attachment.unaVez && attachment.name.endsWith(".opus", ignoreCase = true)) {
                            TranscripcionNota(traduccion, message.id, remitente = traduccion?.chat) { cargarAdjunto(attachment.id) }
                        }
                    }

                    Multimedia.esVideo(attachment.name) && attachment.enApp() -> BurbujaVideo(
                        attachment = attachment,
                        cache = cacheMiniaturas,
                        cargar = cargarAdjunto,
                        onVer = { onVerVideo(attachment) },
                        generico = { FilaAdjunto(attachment, onOpenAttachment) },
                    )

                    else -> FilaAdjunto(attachment, onOpenAttachment)
                }

                if (tarjetaPanico) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.panico_recibido_pie, nombreContacto),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                // El pie de una foto (1.12.1), bajo la miniatura y con los
                // enlaces tratados igual que en un texto: aviso antes de abrir.
                attachment?.pie?.takeIf { it.isNotBlank() }?.let { pie ->
                    Spacer(Modifier.height(6.dp))
                    val colorEnlace = MaterialTheme.colorScheme.primary
                    val margenPie = Modifier.padding(horizontal = if (fotoEnBurbuja) 6.dp else 0.dp)
                    ConTraduccion(
                        traduccion.takeIf { !outgoing }, message.id,
                        es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.TIPO_PIE, pie, modifier = margenPie, onEnlace = onEnlace,
                    ) {
                    if (tieneEnlaces(pie)) {
                        val cuerpo = remember(pie, colorEnlace) { textoConEnlaces(pie, colorEnlace, onEnlace) }
                        Text(resaltarBusqueda(cuerpo, busqueda, fondoBusqueda), style = MaterialTheme.typography.bodyMedium, modifier = margenPie)
                    } else {
                        Text(resaltarBusqueda(AnnotatedString(pie), busqueda, fondoBusqueda), style = MaterialTheme.typography.bodyMedium, modifier = margenPie)
                    }
                    }
                }

                // Avance de subida de un adjunto propio en curso. Un adjunto
                // grande por Tor tarda minutos; sin esto la burbuja solo decia
                // "en cola" sin señal de que estaba avanzando. Solo en lo
                // propio: el entrante a medias ya pinta el suyo (1.18.0).
                attachment?.progreso?.takeIf { outgoing && !attachment.enCurso }?.let { (hechos, total) ->
                    // La barra pinta lo que ya salio del telefono; el texto dice
                    // ademas cuantas partes confirmo el otro. El ACK vuelve por
                    // el camino inverso de Tor y puede ir detras (1.18.0).
                    val salidas = maxOf(attachment.salidas, hechos)
                    Spacer(Modifier.height(6.dp))
                    BarraSinAnchoPropio {
                        LinearProgressIndicator(progress = { salidas.toFloat() / total }, modifier = it)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.attach_progress, salidas, total, hechos),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = if (fotoEnBurbuja) 6.dp else 0.dp),
                    )
                }
                // Transferencia rendida (1.20.0): no ha empezado de cero, y el
                // boton la retoma por donde iba.
                if (outgoing && attachment?.rendida == true) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.transferencia_rendida),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(
                        onClick = { onContinuarTransferencia(message.id) },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    ) {
                        Text(stringResource(R.string.transferencia_continuar))
                    }
                }

                // Una nota con fecha (Mis notas): cuando es, y si es una tarea,
                // su casilla. Marcarla aqui da por hecha la proxima sin hacer.
                message.agenda?.let { entrada ->
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (entrada.tipo == es.secureaudit.privchat.agenda.Entrada.Tipo.TAREA && onHecha != null) {
                            val proxima = remember(entrada) { entrada.siguienteOcurrencia(entrada.cuando?.fecha ?: FormatoAgenda.hoy()) }
                            val hecha = if (entrada.regla == null) entrada.hecha != null else proxima == null
                            androidx.compose.material3.Checkbox(
                                checked = hecha,
                                onCheckedChange = { marcada ->
                                    onHecha(message.id, marcada, if (marcada) proxima else entrada.hechaHasta)
                                },
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        LineaDeFecha(entrada)
                    }
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    // En la burbuja de foto el margen es fino (O104): la hora no va pegada al borde.
                    Modifier.padding(horizontal = if (fotoEnBurbuja) 6.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // La hora va en los dos sentidos, no solo en los propios:
                    // saber cuando llego algo es la mitad de una conversacion.
                    Text(
                        text = message.time,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MarcasMensaje(message)
                    if (message.editado) {
                        Text("  ·  " + stringResource(R.string.editado_marca), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (esPropio && message.etiqueta != 0) MarcaDeCuaderno(message.etiqueta, Modifier.padding(start = 8.dp))
                    if (outgoing && !esPropio) {
                        Text(
                            text = "  ·  " + message.state.etiqueta(message.attemptCount, message.programadoPara, message.createdAt, ahoraSegundos),
                            style = MaterialTheme.typography.labelSmall,
                            color = when (message.state) {
                                MessageState.FAILED, MessageState.PERDIDO -> MaterialTheme.colorScheme.error
                                MessageState.ACKED -> colorVerificado
                                MessageState.EN_PAQUETE, MessageState.EN_BUZON, MessageState.POR_RADIO -> MaterialTheme.colorScheme.tertiary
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
                onClick = {
                    menuMensaje = false
                    onReply(message)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.msg_seleccionar)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_seleccion) },
                onClick = {
                    menuMensaje = false
                    onEmpezarSeleccion()
                },
            )
            // Lote A (1.14.0): fijar, pendiente, recordatorio; y en un texto
            // programado, enviarlo ya o cancelarlo.
            if (message.state == MessageState.PROGRAMADO) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_enviar_ahora)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_reenviar) },
                    onClick = { menuMensaje = false; onEnviarAhora(message) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_cancelar_envio), color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_borrar) },
                    onClick = { menuMensaje = false; onCancelarProgramado(message) },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(if (message.fijado) R.string.msg_desfijar else R.string.msg_fijar)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_fijado) },
                onClick = { menuMensaje = false; onFijar(message, !message.fijado) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(if (message.pendiente) R.string.msg_quitar_pendiente else R.string.msg_pendiente)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_marca) },
                onClick = { menuMensaje = false; onPendiente(message, !message.pendiente) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.msg_recordar)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
                onClick = { menuMensaje = false; onRecordar(message) },
            )
            if (onFecha != null && !message.borradoRemoto) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (message.agenda == null) R.string.agenda_poner_fecha else R.string.agenda_cambiar_fecha)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_calendario) },
                    onClick = { menuMensaje = false; onFecha(message) },
                )
                // El cuaderno de la nota (docs/diseno-diario-notas.md §8.2).
                LocalCuadernos.current?.let { cuadernos ->
                    DropdownMenuItem(
                        text = { Text(stringResource(if (message.etiqueta == 0) R.string.cuaderno_poner else R.string.cuaderno_cambiar)) },
                        leadingIcon = {
                            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier.size(12.dp).clip(CircleShape)
                                        .background(COLORES_ETIQUETA.getOrNull(message.etiqueta - 1) ?: MaterialTheme.colorScheme.onSurfaceVariant),
                                )
                            }
                        },
                        onClick = { menuMensaje = false; cuadernos.alElegir(message) },
                    )
                }
            }
            // Lote B: editar (texto propio) y pedir la lapida a todos (propio).
            if (outgoing && !message.borradoRemoto && message.state != MessageState.PROGRAMADO) {
                if (message.attachment == null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.msg_editar)) },
                        leadingIcon = { IconoDecorativo(R.drawable.ic_renombrar) },
                        onClick = { menuMensaje = false; onEditar(message) },
                    )
                }
                if (!esPropio) DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_eliminar_todos), color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_borrar) },
                    onClick = { menuMensaje = false; onEliminarParaTodos(message) },
                )
            }
            // La fila de emojis, dentro del mismo menu donde ya viven
            // responder, copiar y reenviar.
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                for (e in EMOJIS_REACCION) {
                    Text(
                        text = e,
                        fontSize = 22.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                menuMensaje = false
                                onReaccionar(e)
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            // Copiar y seleccionar solo tienen sentido con texto; en un
            // adjunto el cuerpo es el nombre del fichero.
            if (message.attachment == null && message.body.isNotBlank()) {
                DropdownMenuItem(
                    // Con traduccion a la vista, «Copiar» se llama «Copiar original»: sigue copiando el original (§8.1).
                    text = { Text(stringResource(if (traducible != null && traduccion?.hechas?.containsKey(message.id to traducible.first) == true) R.string.traduccion_copiar_original else R.string.msg_copy)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_copiar) },
                    onClick = {
                        menuMensaje = false
                        // Marcado como sensible: sin vista previa del sistema
                        // ni sincronizacion a otros dispositivos.
                        copiarSensible(context, message.body)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_select_text)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_texto) },
                    onClick = {
                        menuMensaje = false
                        onSeleccionar(message.body)
                    },
                )
            }
            // «Copiar traduccion» (y «Copiar original» para un pie, que no tiene «Copiar»).
            if (traducible != null) {
                ElementosMenuTraduccion(
                    traduccion, message.id, traducible.first, traducible.second,
                    conOriginal = message.attachment != null,
                ) { menuMensaje = false }
            }
            val adjuntoMenu = message.attachment
            if (adjuntoMenu != null && !adjuntoMenu.unaVez && !adjuntoMenu.enCurso) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_save)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_guardar) },
                    onClick = {
                        menuMensaje = false
                        onGuardarAdjunto(adjuntoMenu)
                    },
                )
            }
            // Un mensaje que ES una invitacion de canal ofrece unirse desde
            // aqui: sin vista previa y sin accion automatica — el gesto es
            // del usuario, y el dialogo de unirse lleva su aviso de siempre.
            if (message.attachment == null &&
                es.secureaudit.p2pmsg.protocol.Canal.pareceInvitacion(message.body)
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.canal_unirse_desde_mensaje)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_unirse) },
                    onClick = {
                        menuMensaje = false
                        onUnirseCanal(message.body.trim())
                    },
                )
            }
            // Un mensaje del contacto con el enlace de una malla propia (§21):
            // usarla con él, desde aquí y con su diálogo; nada automático.
            if (message.attachment == null && !message.outgoing &&
                // El enlace puede venir tras texto en cualquier idioma (el chino usa «：»): se busca el prefijo, no «PrivChat: ».
                message.body.contains(es.secureaudit.privchat.malla.MallaPropia.PREFIJO)
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.malla_propia_usar_desde_mensaje, nombreContacto)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_red) },
                    onClick = {
                        menuMensaje = false
                        onUsarMalla(message.body)
                    },
                )
            }
            // La foto de un solo uso no se reenvia (1.16.0): no hay fichero
            // en la propia y en la ajena seria copiarla.
            if (message.attachment?.unaVez != true && message.attachment?.enCurso != true) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_forward)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_reenviar) },
                    onClick = {
                        menuMensaje = false
                        onPedirReenvio(message)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.msg_delete), color = MaterialTheme.colorScheme.error) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_borrar) },
                onClick = {
                    menuMensaje = false
                    onPedirBorrado(message)
                },
            )
        }
    }
    // «Traducir del ruso» (§7.2), bajo la burbuja; con «Traducir siempre», traduce al pintarse.
    if (traducible != null && lugarDe(traducible.second) == null) {
        ChipTraduccion(traduccion, message.id, traducible.first, traducible.second, remitente = traduccion?.chat)
    }
    // Las fichas de reaccion, colgando de la burbuja. Tocar la tuya la quita.
    if (message.reacciones.isNotEmpty()) {
        Row(
            Modifier.padding(top = 2.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (r in message.reacciones) {
                val desc = stringResource(R.string.cd_reaccion, r.emoji)
                Surface(
                    color = if (r.mia) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .clickable { onReaccionar(r.emoji) }
                        .semantics { contentDescription = desc },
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

/**
 * Los seis de siempre: pulgar, corazon, risa, sorpresa, pena y gracias. Sin
 * selector de emoji completo, que para esto es un menu infinito
 * (diseno-reacciones.md §5).
 */
private val EMOJIS_REACCION = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

/** El adjunto genérico de siempre: 📎, nombre y tamaño; se abre en otra app. */
@Composable
private fun FilaAdjunto(attachment: AttachmentUi, onOpenAttachment: (AttachmentUi) -> Unit) {
    Row(
        Modifier.clickable { onOpenAttachment(attachment) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("📎", fontSize = 18.sp)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                attachment.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                stringResource(R.string.chat_attachment_hint, attachment.humanSize()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * La etiqueta de estado de un mensaje propio. Desde la 1.16.0, dentro de la
 * ventana previsible (RetryPolicy.CALMA_SECONDS) un mensaje sin confirmar
 * dice «enviando…» o «enviado», sin mas: esta haciendo lo normal. Solo
 * pasada la ventana vuelve a «en cola · n intentos» / «enviado, sin
 * confirmar», que es cuando de verdad hay algo que mirar.
 */
@Composable
internal fun MessageState.etiqueta(
    attemptCount: Int,
    programadoPara: Double? = null,
    createdAt: Double = 0.0,
    ahoraSegundos: Double = Double.MAX_VALUE,
): String {
    val enCalma = ahoraSegundos - createdAt <= RetryPolicy.CALMA_SECONDS
    return when (this) {
        MessageState.PROGRAMADO -> stringResource(R.string.chat_state_programado, formatearMomento(programadoPara))
        MessageState.ACKED -> stringResource(R.string.chat_state_acked)
        MessageState.SENT_UNCONFIRMED -> stringResource(
            if (enCalma) R.string.chat_state_sent else R.string.chat_state_sent_unconfirmed,
        )
        MessageState.PENDING -> when {
            enCalma -> stringResource(R.string.chat_state_sending)
            attemptCount == 0 -> stringResource(R.string.chat_state_queued)
            else -> stringResource(R.string.chat_state_queued_attempts, attemptCount)
        }
        MessageState.FAILED -> stringResource(R.string.chat_state_failed)
        MessageState.PERDIDO -> stringResource(R.string.chat_state_perdido)
        MessageState.EN_PAQUETE -> stringResource(R.string.chat_state_en_paquete)
        MessageState.EN_BUZON -> stringResource(R.string.chat_state_en_buzon)
        MessageState.POR_RADIO -> stringResource(R.string.chat_state_por_radio)
    }
}

/**
 * Todo lo compartido en la conversacion, en una rejilla. Es lo que cualquier
 * mensajeria ofrece cuando buscas «aquella foto» y no quieres recorrer meses
 * de mensajes.
 *
 * Las imagenes se descifran en memoria, igual que en las burbujas, y reusan
 * la misma cache de miniaturas: no se escribe ni un byte en claro en disco.
 * Separada por tipos (pedido del usuario, 05-09-2026): fotos, videos, notas
 * de voz y archivos. Las fotos y los videos abren su visor; las notas se
 * escuchan aqui mismo con el reproductor de la conversacion y se encadenan
 * (aqui la lista es solo de notas, asi que suenan todas seguidas); los
 * archivos se abren fuera, como desde la burbuja.
 */
@Composable
private fun GaleriaChat(
    mensajes: List<MessageUi>,
    cache: CacheMiniaturas,
    reproductor: ReproductorVoz,
    cargarAdjunto: suspend (String) -> ByteArray?,
    onVerImagen: (AttachmentUi) -> Unit,
    onVerVideo: (AttachmentUi) -> Unit,
    onAbrir: (AttachmentUi) -> Unit,
    onCerrar: () -> Unit,
) {
    // Cronologico, como la conversacion: asi «la siguiente nota» es la que
    // vino despues y la cadena sigue el orden en que se dijeron las cosas.
    // La foto de un solo uso no entra en la galeria (1.16.0).
    val conAdjunto = remember(mensajes) { mensajes.filter { it.attachment?.unaVez == false && it.attachment?.enCurso == false } }
    // Solo lo que el visor de dentro puede abrir (1.18.0); lo grande va a «archivos».
    val fotos = remember(conAdjunto) { conAdjunto.filter { Multimedia.esImagen(it.attachment!!.name) && it.attachment!!.enApp() } }
    val videos = remember(conAdjunto) { conAdjunto.filter { Multimedia.esVideo(it.attachment!!.name) && it.attachment!!.enApp() } }
    val notas = remember(conAdjunto) { conAdjunto.filter { Multimedia.esAudio(it.attachment!!.name) && it.attachment!!.enApp() } }
    val archivos = remember(conAdjunto, fotos, videos, notas) {
        conAdjunto.filter { it !in fotos && it !in videos && it !in notas }
    }
    val pestanas = listOf(
        Triple(0, R.string.galeria_fotos, fotos.size),
        Triple(1, R.string.galeria_videos, videos.size),
        Triple(2, R.string.galeria_notas, notas.size),
        Triple(3, R.string.galeria_archivos, archivos.size),
    )
    // Se abre en la primera pestaña con algo dentro.
    var pestana by remember { mutableIntStateOf(pestanas.firstOrNull { it.third > 0 }?.first ?: 0) }

    // Dentro de la galeria las notas se encadenan entre si aunque en la
    // conversacion hubiera texto en medio: aqui la lista ES solo de notas.
    // Al cerrar se devuelve la regla de la conversacion.
    val scopeGaleria = rememberCoroutineScope()
    val notasActuales by rememberUpdatedState(notas)
    DisposableEffect(reproductor) {
        val anterior = reproductor.alTerminar
        reproductor.alTerminar = { id ->
            val lista = notasActuales
            val i = lista.indexOfFirst { it.attachment?.id == id }
            val siguiente = lista.getOrNull(i + 1)?.attachment
            if (i >= 0 && siguiente != null) {
                scopeGaleria.launch {
                    val bytes = cargarAdjunto(siguiente.id)
                    if (bytes != null && bytes.isNotEmpty()) reproductor.alternar(siguiente.id, bytes)
                }
            }
        }
        onDispose { reproductor.alTerminar = anterior }
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onCerrar,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.galeria_titulo),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(start = 8.dp).weight(1f),
                    )
                    TextButton(onClick = onCerrar) { Text(stringResource(R.string.close)) }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for ((indice, titulo, cuantos) in pestanas) {
                        FilterChip(
                            selected = pestana == indice,
                            onClick = { pestana = indice },
                            label = { Text("${stringResource(titulo)} · $cuantos") },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))

                val vacio: @Composable () -> Unit = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.galeria_vacia),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(32.dp),
                        )
                    }
                }
                when (pestana) {
                    0 -> if (fotos.isEmpty()) vacio() else LazyVerticalGrid(
                        columns = GridCells.Adaptive(110.dp),
                        contentPadding = PaddingValues(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(fotos.asReversed(), key = { it.id }) { m ->
                            val adj = m.attachment!!
                            MiniaturaImagen(
                                attachment = adj,
                                cache = cache,
                                cargar = cargarAdjunto,
                                onVer = { onVerImagen(adj) },
                                generico = { NombreAdjunto(adj) { onAbrir(adj) } },
                            )
                        }
                    }

                    1 -> if (videos.isEmpty()) vacio() else LazyVerticalGrid(
                        columns = GridCells.Adaptive(110.dp),
                        contentPadding = PaddingValues(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(videos.asReversed(), key = { it.id }) { m ->
                            val adj = m.attachment!!
                            BurbujaVideo(
                                attachment = adj,
                                cache = cache,
                                cargar = cargarAdjunto,
                                onVer = { onVerVideo(adj) },
                                generico = { NombreAdjunto(adj) { onAbrir(adj) } },
                                compacta = true,
                            )
                        }
                    }

                    2 -> if (notas.isEmpty()) vacio() else LazyColumn(contentPadding = PaddingValues(8.dp)) {
                        items(notas, key = { it.id }) { m ->
                            val adj = m.attachment!!
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    BurbujaAudio(
                                        attachment = adj,
                                        reproductor = reproductor,
                                        cargar = cargarAdjunto,
                                        cache = cache,
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        m.time,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    else -> if (archivos.isEmpty()) vacio() else LazyColumn(contentPadding = PaddingValues(8.dp)) {
                        items(archivos.asReversed(), key = { it.id }) { m ->
                            val adj = m.attachment!!
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            ) {
                                Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    FilaAdjunto(adj, onAbrir)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Lo que no decodifica en la galeria: su nombre en una caja del tamaño de una miniatura; tocar lo abre fuera. */
@Composable
private fun NombreAdjunto(adj: AttachmentUi, onAbrir: () -> Unit = {}) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(110.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { onAbrir() }
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            adj.name,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * El dia de un instante (segundos epoch) como numero de dia local, para
 * comparar dos mensajes sin construir formateadores por burbuja.
 */
internal fun diaLocalDe(createdAt: Double): Long {
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = (createdAt * 1000).toLong()
    // Año * 400 + dia del año: creciente y sin colisiones entre años.
    return cal.get(java.util.Calendar.YEAR).toLong() * 400L +
        cal.get(java.util.Calendar.DAY_OF_YEAR).toLong()
}

/**
 * La cabecera de dia que separa la conversacion, como en cualquier
 * mensajeria. Va dentro del item del primer mensaje del dia para no alterar
 * los indices de la lista: la busqueda y el salto a una cita cuentan
 * mensajes, y una fila extra los descuadraria.
 */
@Composable
private fun SeparadorDia(createdAt: Double) {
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

/** «Mensajes nuevos»: donde te quedaste la ultima vez que saliste. */
@Composable
private fun SeparadorNuevos() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
        Text(
            text = stringResource(R.string.chat_mensajes_nuevos),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun EmptyConversation(esPropio: Boolean = false) {
    // En tarjeta desde la 1.16.0; el texto es el de siempre. En Mis notas
    // (1.17.0), lo que es y como traer cosas.
    if (esPropio) {
        TarjetaVacia(R.drawable.ic_notas, stringResource(R.string.notas_vacio))
    } else {
        TarjetaVacia(R.drawable.ic_candado, stringResource(R.string.chat_empty))
    }
}

@Composable
private fun Banner(text: String, tint: androidx.compose.ui.graphics.Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = tint)
    }
}

/** Mis notas: las tres pestañas bajo la cabecera: el chat de siempre, el diario y la agenda. */
@Composable
private fun PestanasDeNotas(pestana: Int, onCambio: (Int) -> Unit) {
    androidx.compose.material3.TabRow(
        selectedTabIndex = pestana,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        for ((i, texto) in listOf(
            R.string.agenda_pestana_notas,
            R.string.diario_pestana,
            R.string.agenda_pestana_agenda,
        ).withIndex()) {
            androidx.compose.material3.Tab(
                selected = pestana == i,
                onClick = { onCambio(i) },
                text = { Text(stringResource(texto)) },
            )
        }
    }
}

/**
 * Una nota con casillas (docs/diseno-calendario-notas.md §4.4). Por debajo es
 * texto plano con `[ ]` y `[x]`; aqui cada una de esas lineas se pinta con su
 * casilla, y tocarla reescribe esa linea.
 */
@Composable
private fun CuerpoConCasillas(cuerpo: String, onCasilla: (linea: Int) -> Unit) {
    val lineas = remember(cuerpo) { es.secureaudit.privchat.agenda.Casillas.lineas(cuerpo) }
    Column {
        lineas.forEachIndexed { i, l ->
            if (l.casilla) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(
                        checked = l.hecha,
                        onCheckedChange = { onCasilla(i) },
                        modifier = Modifier.size(32.dp),
                    )
                    Text(
                        l.texto,
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = if (l.hecha) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                        color = if (l.hecha) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current,
                    )
                }
            } else if (l.texto.isNotEmpty() || i < lineas.lastIndex) {
                Text(l.texto, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Composer(
    draft: String,
    onDraftChange: (String) -> Unit,
    citando: MessageUi?,
    nombreContacto: String,
    onCancelarCita: () -> Unit,
    onAttachFile: () -> Unit,
    onAttachGallery: () -> Unit,
    onAttachCamera: () -> Unit,
    onAttachVideo: () -> Unit,
    /** Escanear documento a PDF (docs/diseno-escaner-pdf.md); null donde no se ofrece. */
    onAttachScan: (() -> Unit)? = null,
    /** Mandar un lugar elegido con el dedo (docs/diseno-lugar-en-mapa.md §6); null donde no se ofrece. */
    onAttachLugar: (() -> Unit)? = null,
    /** Enviar Monero a este contacto (docs/diseno-monedero-monero.md §6.1); null donde no se ofrece. */
    onEnviarMonero: (() -> Unit)? = null,
    onSendVoiceNote: (String, ByteArray) -> Unit,
    /**
     * 2.24.0: al soltar, pinta la burbuja provisional y devuelve con qué
     * terminar: los datos de la nota, o null si no vale (corta, fallida).
     */
    onVozSoltada: (() -> ((ByteArray?) -> Unit))? = null,
    /** Nota de voz Codec2 por la malla (automático): true si el chat va por radio y el contacto la entiende. */
    vozMallaAuto: () -> Boolean = { false },
    /** Envía la nota Codec2 por la malla: (duración ms, tramas). */
    onSendVozMalla: (Int, ByteArray) -> Unit = { _, _ -> },
    /** Voz distorsionada hacia este contacto (docs/diseno-panico-y-voz.md §4.6): icono, chip y filtro. */
    vozDistorsionada: Boolean = false,
    onSend: () -> Unit,
    /** Programar el envio (1.14.0): un reloj junto a «Enviar» cuando hay texto. */
    onProgramar: (() -> Unit)? = null,
    /** En Mis notas ese boton pone fecha a la nota: es un calendario, no un reloj. */
    programarEsFecha: Boolean = false,
    /** Mis notas: empezar una lista con casillas. */
    onLista: (() -> Unit)? = null,
    /** Modo edicion (lote B): el mensaje que se esta corrigiendo, o null. */
    editando: MessageUi? = null,
    onCancelarEdicion: () -> Unit = {},
    /**
     * Pegatinas y GIF del teclado (O99 de docs/diseno-apariencia.md): los
     * bytes de la imagen que el teclado mete en el campo. null = el campo no
     * los acepta y el teclado los apaga.
     */
    onContenidoTeclado: ((ByteArray) -> Unit)? = null,
) {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    var menuAdjuntar by remember { mutableStateOf(false) }
    // El campo va con TextFieldState: es el único que acepta contenido del
    // teclado (contentReceiver). El borrador sigue siendo del padre: se copia
    // en los dos sentidos sin bucles (solo si difiere).
    val estadoTexto = androidx.compose.foundation.text.input.rememberTextFieldState(draft)
    val cambiarBorrador by rememberUpdatedState(onDraftChange)
    LaunchedEffect(draft) {
        if (estadoTexto.text.toString() != draft) {
            estadoTexto.setTextAndPlaceCursorAtEnd(draft)
        }
    }
    LaunchedEffect(estadoTexto) {
        androidx.compose.runtime.snapshotFlow { estadoTexto.text.toString() }.collect { cambiarBorrador(it) }
    }
    val recibirTeclado by rememberUpdatedState(onContenidoTeclado)
    /** Grabación en curso, o null. */
    var grabadora by remember { mutableStateOf<GrabadoraVoz?>(null) }
    /** Aviso transitorio del micrófono (permiso denegado, nota corta...). */
    var aviso by remember { mutableStateOf<String?>(null) }
    /**
     * Mantener el micro graba lo que dure y soltar envia; deslizar a la
     * izquierda cancela (1.11.1: el gesto de las apps grandes). El control
     * lleva la grabadora. Tocar, en cambio, abre la barra de manos libres.
     */
    val enviarNota by rememberUpdatedState(onSendVoiceNote)
    val distorsionActual by rememberUpdatedState(vozDistorsionada)
    val vozSoltada by rememberUpdatedState(onVozSoltada)
    val controlNota = remember {
        ControlNotaVoz(
            scope,
            { nombre, bytes -> enviarNota(nombre, bytes) },
            { aviso = res.getString(it) },
            porMalla = { runCatching { vozMallaAuto() }.getOrDefault(false) },
            onNotaMalla = { dur, tramas -> onSendVozMalla(dur, tramas) },
            distorsion = { distorsionActual },
            // 2.24.0: la burbuja provisional al soltar, como la barra de manos libres.
            alSoltar = { vozSoltada?.invoke() },
        )
    }
    /** true si el permiso se pidio desde una pulsacion larga: al concederlo no arranca una nota. */
    var permisoDesdePulsar by remember { mutableStateOf(false) }

    LaunchedEffect(aviso) {
        if (aviso != null) {
            delay(4000)
            aviso = null
        }
    }
    // Si el composer se va (se sale del chat) con una grabación abierta, el
    // micrófono no puede quedarse encendido.
    DisposableEffect(Unit) {
        onDispose {
            grabadora?.cancel()
            controlNota.cancelar()
        }
    }

    fun empezarGrabacion() {
        val g = GrabadoraVoz(distorsion = vozDistorsionada)
        runCatching { g.start() }
            .onSuccess { grabadora = g }
            .onFailure { aviso = res.getString(R.string.voice_failed) }
    }

    val permisoMicro = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { concedido ->
        if (concedido) {
            if (!permisoDesdePulsar) empezarGrabacion()
        } else {
            aviso = res.getString(R.string.voice_needs_permission)
        }
        permisoDesdePulsar = false
    }

    fun terminarYEnviar() {
        val g = grabadora ?: return
        grabadora = null
        // 2.24.0: la burbuja sale al soltar, en este mismo fotograma.
        val terminar = onVozSoltada?.invoke()
        scope.launch {
            // stop() espera a que el codec drene; fuera del hilo principal.
            val datos = withContext(Dispatchers.IO) { g.stop() }
            when {
                datos == null || datos.isEmpty() -> {
                    terminar?.invoke(null)
                    aviso = res.getString(R.string.voice_failed)
                }
                GrabadoraVoz.duracionMs(datos) < GrabadoraVoz.MIN_MS -> {
                    terminar?.invoke(null)
                    aviso = res.getString(R.string.voice_too_short)
                }
                else -> if (terminar != null) terminar(datos) else onSendVoiceNote(GrabadoraVoz.nombreNota(), datos)
            }
        }
    }
    // O97 (14-11): la barra flota sobre el fondo del chat. Una píldora con el
    // campo, el clip y la cámara, y fuera un botón redondo con el color de la
    // app: el micrófono, o enviar cuando hay texto. Sin franja de borde a borde.
    // Sin navigationBarsPadding: el innerPadding del Scaffold ya cubre la
    // barra de navegacion (sumar los dos dejaba una franja vacia debajo).
    val formaPildora = RoundedCornerShape(26.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
    Surface(
        shape = formaPildora,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp,
        modifier = Modifier.weight(1f),
    ) {
    Column(Modifier.fillMaxWidth()) {
        // La cita en curso, encima del campo: se ve a que se responde antes de
        // escribir, y se puede quitar sin borrar lo escrito.
        editando?.let { e ->
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconoDecorativo(R.drawable.ic_renombrar, tam = 16.dp, tinte = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.editando_etiqueta), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.editar_aviso), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onCancelarEdicion) { IconoUi(R.drawable.ic_cerrar, stringResource(R.string.cd_close), tam = 18.dp) }
            }
        }
        if (citando != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 8.dp)
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary),
                )
                Column(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Text(
                        text = if (citando.outgoing) {
                            stringResource(R.string.chat_reply_you)
                        } else {
                            nombreContacto
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = citando.attachment?.let { it.pie.ifBlank { it.name } } ?: citando.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onCancelarCita) { IconoUi(R.drawable.ic_cerrar, stringResource(R.string.cd_close), tam = 18.dp) }
            }
        }

    if (aviso != null) {
        Text(
            aviso ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }

    val grabacion = grabadora
    if (grabacion != null) {
        BarraGrabacion(
            grabadora = grabacion,
            onCancelar = {
                grabadora = null
                scope.launch { withContext(Dispatchers.IO) { grabacion.cancel() } }
            },
            onEnviar = ::terminarYEnviar,
            distorsionada = vozDistorsionada,
        )
    } else {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(start = 18.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (controlNota.grabando) {
                // Mientras se mantiene el micro, el campo cede el sitio al
                // contador y a la pista de deslizar para cancelar.
                IndicadorGrabando(
                    controlNota.milisegundos,
                    controlNota.cancelando,
                    Modifier.weight(1f).padding(end = 8.dp),
                    distorsionada = vozDistorsionada,
                )
            } else {
                val estiloCampo = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
                androidx.compose.foundation.text.BasicTextField(
                    state = estadoTexto,
                    textStyle = estiloCampo,
                    lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 14.dp)
                        .medirVaciado(draft.isEmpty())
                        .then(
                            if (onContenidoTeclado != null) {
                                // O99: pegatinas y GIF del teclado. Se leen YA, en
                                // IO, sujetando el contenido para que el permiso
                                // de lectura no caduque antes de terminar.
                                Modifier.contentReceiverTeclado(
                                    scope,
                                    context.applicationContext,
                                    alFallar = { aviso = res.getString(R.string.photo_process_failed) },
                                ) { bytes -> recibirTeclado?.invoke(bytes) }
                            } else {
                                Modifier
                            },
                        ),
                    decorator = { campo ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (estadoTexto.text.isEmpty()) {
                                Text(
                                    stringResource(R.string.chat_message_placeholder),
                                    style = estiloCampo,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            campo()
                        }
                    },
                )
            }
            if (draft.isNotBlank()) {
                if (onLista != null) {
                    IconButton(onClick = onLista) {
                        IconoUi(R.drawable.ic_lista, stringResource(R.string.agenda_lista_cd))
                    }
                }
                if (onProgramar != null) {
                    IconButton(onClick = onProgramar) {
                        if (programarEsFecha) {
                            IconoUi(R.drawable.ic_calendario, stringResource(R.string.agenda_poner_fecha))
                        } else {
                            IconoUi(R.drawable.ic_temporizador, stringResource(R.string.programar_cd))
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { menuAdjuntar = true }) {
                    IconoUi(R.drawable.ic_adjuntar, stringResource(R.string.cd_attach), tinte = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menuAdjuntar, onDismissRequest = { menuAdjuntar = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.attach_file)) },
                        leadingIcon = { IconoDecorativo(R.drawable.ic_archivo) },
                        onClick = {
                            menuAdjuntar = false
                            onAttachFile()
                        },
                    )
                    // Escanear documento: un PDF que viaja como cualquier archivo.
                    if (onAttachScan != null) DropdownMenuItem(
                        text = { Text(stringResource(R.string.escaner_menu)) },
                        leadingIcon = { IconoDecorativo(R.drawable.ic_escanear) },
                        onClick = {
                            menuAdjuntar = false
                            onAttachScan()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.attach_gallery)) },
                        leadingIcon = { IconoDecorativo(R.drawable.ic_galeria) },
                        onClick = {
                            menuAdjuntar = false
                            onAttachGallery()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.attach_camera)) },
                        leadingIcon = { IconoDecorativo(R.drawable.ic_camara) },
                        onClick = {
                            menuAdjuntar = false
                            onAttachCamera()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.attach_video)) },
                        leadingIcon = { IconoDecorativo(R.drawable.ic_video) },
                        onClick = {
                            menuAdjuntar = false
                            onAttachVideo()
                        },
                    )
                    // Un lugar, elegido con el dedo: sin permiso de ubicación (§6).
                    if (onAttachLugar != null) DropdownMenuItem(
                        text = { Text(stringResource(R.string.lugar_adjuntar)) },
                        leadingIcon = { IconoDecorativo(R.drawable.ic_lugar) },
                        onClick = {
                            menuAdjuntar = false
                            onAttachLugar()
                        },
                    )
                    // Monero: solo si el monedero está encendido aquí y él lo anunció (§6.1).
                    if (onEnviarMonero != null) DropdownMenuItem(
                        text = { Text(stringResource(R.string.monedero_enviar_monero)) },
                        leadingIcon = { IconoDecorativo(R.drawable.ic_monedero) },
                        onClick = {
                            menuAdjuntar = false
                            onEnviarMonero()
                        },
                    )
                }
            }
            if (draft.isBlank() && !controlNota.grabando) {
                IconButton(onClick = onAttachCamera) {
                    IconoUi(R.drawable.ic_camara, stringResource(R.string.attach_camera), tinte = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    }
    }
    if (grabadora == null) {
        Spacer(Modifier.width(6.dp))
        val fondoBoton = if (controlNota.grabando) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        val sobreBoton = if (controlNota.grabando) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
        if (draft.isBlank()) {
            // Con el campo vacío el botón es el micrófono, como en cualquier app
            // de mensajería, y con sus gestos: MANTENER graba lo que dure y
            // soltar envía (deslizar a la izquierda cancela); TOCAR abre la
            // barra de manos libres para una nota larga sin sujetar el dedo.
            fun permisoMicroConcedido() = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            BotonMicrofono(
                control = controlNota,
                tienePermiso = ::permisoMicroConcedido,
                pedirPermiso = {
                    permisoDesdePulsar = true
                    permisoMicro.launch(Manifest.permission.RECORD_AUDIO)
                },
                onTap = {
                    if (permisoMicroConcedido()) empezarGrabacion() else permisoMicro.launch(Manifest.permission.RECORD_AUDIO)
                },
                modifier = Modifier
                    .size(52.dp)
                    .shadow(3.dp, CircleShape)
                    .clip(CircleShape)
                    .background(fondoBoton),
            ) { _ ->
                // Con la voz distorsionada el icono cambia: es la única
                // forma de saber con qué voz sale antes de soltar (§4.6).
                IconoUi(
                    if (vozDistorsionada) R.drawable.ic_microfono_distorsion else R.drawable.ic_microfono,
                    stringResource(if (vozDistorsionada) R.string.cd_microfono_distorsion else R.string.cd_hold_record),
                    tinte = sobreBoton,
                )
            }
        } else {
            Box(
                Modifier
                    .size(52.dp)
                    .shadow(3.dp, CircleShape)
                    .clip(CircleShape)
                    .background(fondoBoton)
                    .clickable(onClickLabel = stringResource(R.string.chat_send), onClick = onSend),
                contentAlignment = Alignment.Center,
            ) {
                IconoUi(R.drawable.ic_enviar, stringResource(R.string.chat_send), tinte = sobreBoton)
            }
        }
    }
    }
}

/**
 * O99: acepta imágenes del teclado (pegatinas y GIF de Gboard y demás) en el
 * campo y entrega sus bytes. Sin esto el teclado apaga esos botones.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.contentReceiverTeclado(
    scope: kotlinx.coroutines.CoroutineScope,
    contexto: android.content.Context,
    alFallar: () -> Unit,
    alRecibir: (ByteArray) -> Unit,
): Modifier = this.then(
    Modifier.contentReceiver { contenido ->
        if (!contenido.hasMediaType(androidx.compose.foundation.content.MediaType.Image)) return@contentReceiver contenido
        // SOLO la dirección del contenido (content://, la que el teclado deja
        // leer). NUNCA `linkUri`: es el enlace web del GIF o la pegatina (Tenor,
        // Google). Leerla fallaba en silencio y, de no fallar, saldría a internet
        // sin Tor. Fallo visto en un teléfono real el 14-11 con la 2.29.0.
        val uri = (0 until contenido.clipEntry.clipData.itemCount)
            .firstNotNullOfOrNull { contenido.clipEntry.clipData.getItemAt(it).uri?.takeIf { u -> u.scheme == "content" } }
            ?: return@contentReceiver contenido
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    // Se sujeta `contenido` hasta haber leído: lleva el permiso del teclado.
                    contexto.contentResolver.openInputStream(uri)?.use { it.readBytes() }.also { contenido.hashCode() }
                }.onFailure { android.util.Log.w("PrivChat", "No se pudo leer lo que mandó el teclado", it) }.getOrNull()
            }
            if (bytes != null && bytes.isNotEmpty()) alRecibir(bytes) else alFallar()
        }
        null
    },
)

/**
 * El nombre de un contacto lo pone quien lo tiene apuntado, no quien lo envia:
 * la invitacion no trae ninguno, porque nadie firma ese campo y cualquiera
 * podria decir que es quien quisiera.
 */
@Composable
private fun RenameDialog(actual: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var nombre by remember { mutableStateOf(actual) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.chat_rename_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.chat_rename_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = nombre,
                    onValueChange = { nombre = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.invitations_name)) },
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(nombre) }) { Text(stringResource(R.string.chat_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun VerifyDialog(contact: ContactUi, onDismiss: () -> Unit, onResult: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.verify_title, contact.name)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.chat_verify_dialog_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    contact.fingerprint,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 17.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onResult(true) }) { Text(stringResource(R.string.chat_it_matches)) } },
        dismissButton = { TextButton(onClick = { onResult(false) }) { Text(stringResource(R.string.chat_it_does_not_match)) } },
    )
}

/** Tope del pie de una foto en caracteres; el cable admite 4 096 bytes UTF-8. */
private const val PIE_MAX_CARACTERES = 1000

/** Las marcas locales de un mensaje (1.14.0): fijado, pendiente, recordatorio. */
@Composable
internal fun MarcasMensaje(message: MessageUi) {
    if (message.fijado) {
        Spacer(Modifier.width(4.dp))
        IconoDecorativo(R.drawable.ic_fijado, tam = 12.dp, tinte = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (message.pendiente) {
        Spacer(Modifier.width(4.dp))
        IconoDecorativo(R.drawable.ic_marca, tam = 12.dp, tinte = MaterialTheme.colorScheme.primary)
    }
    if (message.recordatorio != null) {
        Spacer(Modifier.width(4.dp))
        IconoDecorativo(R.drawable.ic_temporizador, tam = 12.dp, tinte = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** «d MMM HH:mm» de un epoch en segundos, para «programado · …». */
internal fun formatearMomento(epoch: Double?): String {
    if (epoch == null) return ""
    return java.text.SimpleDateFormat(es.secureaudit.p2pmsg.comun.FormatoDeHora.en("d MMM HH:mm"), java.util.Locale.getDefault()).format(java.util.Date((epoch * 1000).toLong()))
}

/** Los visores de dentro de la app cargan el adjunto entero en memoria: solo hasta aqui (1.18.0). */
internal fun AttachmentUi.enApp(): Boolean = sizeBytes <= Multimedia.LIMITE_EN_APP

/**
 * Un adjunto entrante a medio llegar (1.18.0): el nombre en cuanto llego el
 * primer fragmento, y «Recibiendo · n/m partes» con su barra. No se abre:
 * no hay fichero hasta que este entero.
 */
@Composable
private fun RecibiendoAdjunto(attachment: AttachmentUi) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconoDecorativo(R.drawable.ic_archivo, tam = 20.dp, tinte = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(
                attachment.name.ifBlank { stringResource(R.string.attach_archivo) },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
        }
        attachment.progreso?.let { (hechos, total) ->
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { if (total > 0) hechos.toFloat() / total else 0f },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                stringResource(R.string.attach_recibiendo, hechos, total),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** «d/M/yyyy» de un epoch en segundos, para la banda del aviso de pánico. */
private fun fechaCorta(epochSegundos: Double): String =
    java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT).format(java.util.Date((epochSegundos * 1000).toLong()))

/** T60: donde esta la lista del chat, para saber si solo ha crecido el contenido. */
private data class SitioLista(val indice: Int, val desplazamiento: Int, val alto: Int, val quedaAbajo: Boolean)
