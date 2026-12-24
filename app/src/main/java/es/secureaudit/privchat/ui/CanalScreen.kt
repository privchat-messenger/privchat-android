package es.secureaudit.privchat.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import es.secureaudit.privchat.Fotos
import es.secureaudit.privchat.GrabadoraVoz
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.CanalPropioUi
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.PostUi
import es.secureaudit.privchat.chat.SuscripcionUi
import androidx.compose.ui.unit.sp
import es.secureaudit.p2pmsg.protocol.Canal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * La pantalla de un canal, en sus dos papeles (docs/diseno-canales.md):
 *
 * - **Propio**: publicar (con compositor) y difundir la invitacion (QR +
 *   texto). El publicador ve su propio coste dicho al crear, no aqui.
 * - **Suscrito**: leer, actualizar a mano, y los ajustes del lector (sondeo
 *   de fondo opt-in, retencion local, renombrado). Sin compositor: un canal
 *   es de una sola direccion.
 *
 * No hay remitentes que pintar (todo lo publica el canal) ni acks ni estados
 * de entrega: el lector tira cuando quiere y nadie sabe quien es.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CanalScreen(
    propio: CanalPropioUi?,
    suscrito: SuscripcionUi?,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    /** La traduccion (docs/diseno-traduccion-chats.md §7); null = no se ofrece. En un canal propio no hay nada que traducir. */
    traduccion: es.secureaudit.p2pmsg.traduccion.ServicioTraduccion? = null,
    onSetFondo: (String?) -> Unit = {},
    // Propio
    onPublicar: (String) -> Unit = {},
    onElegirFoto: () -> Unit = {},
    /** La foto del canal (1.13.0), solo para el publicador. */
    onFotoCanalGaleria: () -> Unit = {},
    onFotoCanalCamara: () -> Unit = {},
    onQuitarFotoCanal: () -> Unit = {},
    /** Nota privada del canal (1.14.0), local. */
    nota: String = "",
    onNota: (String) -> Unit = {},
    /** JPEG ya limpio y acotado, esperando pie; null = nada pendiente. */
    fotoPendiente: ByteArray? = null,
    onPublicarFoto: (pie: String) -> Unit = {},
    onDescartarFoto: () -> Unit = {},
    onPublicarVoz: (adts: ByteArray, pie: String) -> Unit = { _, _ -> },
    onRecortar: (conservar: Int) -> Unit = {},
    // Rotacion de clave (1.22.0, docs/diseno-canales-rotacion.md).
    onEmpezarEtapa: () -> Unit = {},
    onCortarCanal: () -> Unit = {},
    onRenombrarCanal: (String, String) -> Unit = { _, _ -> },
    invitacionTexto: () -> String? = { null },
    invitacionQr: () -> String? = { null },
    onCopy: (String, String) -> Unit = { _, _ -> },
    contactos: List<ContactUi> = emptyList(),
    onEnviarInvitacion: (peerId: String) -> Unit = {},
    onBorrarCanal: () -> Unit = {},
    // Suscrito
    onActualizar: () -> Unit = {},
    /** Hay un sondeo de este canal en marcha (O291): «Actualizar» se apaga hasta que acabe. */
    actualizando: Boolean = false,
    onRenombrar: (String) -> Unit = {},
    onSondeoFondo: (Boolean) -> Unit = {},
    onSetEphemeral: (Int?) -> Unit = {},
    onVaciar: () -> Unit = {},
    onAceptarRecorte: () -> Unit = {},
    onBorrarSuscripcion: () -> Unit = {},
    /** O116 (§19.9): (consulta, seq de la publicación): abrir buscando, en esa publicación. */
    busquedaAlEntrar: Pair<String, Int>? = null,
    /** El directo de canal (fase 5, docs/diseno-llamadas-grupo-y-directos.md §9): emitir en uno mío, entrar en el de uno suscrito. */
    directos: es.secureaudit.privchat.chat.DirectosCanal? = null,
    /** Al abrirse en pantalla un canal que sigo (O301): quien lo coloca lo sondea. No se llama en uno propio. */
    alAbrir: (suspend () -> Unit)? = null,
) {
    val nombre = propio?.nombre ?: suscrito?.nombre ?: return
    val posts = propio?.publicaciones ?: suscrito?.posts.orEmpty()
    val esPropio = propio != null
    val fondo = propio?.fondo ?: suscrito?.fondo

    // El borrador de un canal propio (2.22.1, §4.125): como en un chat. En
    // uno suscrito no hay compositor.
    val borradores = LocalBorradores.current
    var texto by remember(propio?.canalId) { mutableStateOf(propio?.canalId?.let { borradores?.inicial(it) }.orEmpty()) }
    propio?.canalId?.let { GuardarBorrador(it, texto) }
    var menuAbierto by remember { mutableStateOf(false) }
    var emitiendoDirecto by remember(propio?.canalId) { mutableStateOf(false) }
    if (emitiendoDirecto && propio != null && directos != null) {
        DialogoEmitirDirecto(directos, propio, alCerrar = { emitiendoDirecto = false })
    }
    /** O114 (§19.8): el perfil del canal (lo que era el diálogo de detalles y medio ⋮). */
    var viendoPerfil by remember(propio?.canalId ?: suscrito?.canalId) { mutableStateOf(false) }
    var viendoInvitacion by remember { mutableStateOf(false) }
    var eligiendoContacto by remember { mutableStateOf(false) }
    var renombrando by remember { mutableStateOf(false) }
    var eligiendoFondo by remember { mutableStateOf(false) }
    var eligiendoFotoCanal by remember { mutableStateOf(false) }
    var viendoFotoCanal by remember { mutableStateOf(false) }
    var editandoNota by remember { mutableStateOf(false) }
    if (editandoNota) {
        NotaDialog(nota, onGuardar = onNota, onDismiss = { editandoNota = false })
    }
    val fotoCanal = propio?.foto ?: suscrito?.foto
    val idCanal = propio?.canalId ?: suscrito?.canalId ?: ""
    if (alAbrir != null && propio == null && suscrito != null) {
        androidx.compose.runtime.LaunchedEffect(idCanal) { alAbrir() }
    }
    if (viendoFotoCanal) {
        fotoCanal?.let { VisorFotoPerfil(it, nombre) { viendoFotoCanal = false } }
    }
    if (eligiendoFotoCanal) {
        FotoOrigenDialog(
            titulo = stringResource(R.string.canal_foto_menu),
            tieneFoto = propio?.foto != null,
            onGaleria = onFotoCanalGaleria,
            onCamara = onFotoCanalCamara,
            onQuitar = onQuitarFotoCanal,
            onDismiss = { eligiendoFotoCanal = false },
            onVer = fotoCanal?.let { { viendoFotoCanal = true } },
        )
    }
    var eligiendoEfimero by remember { mutableStateOf(false) }
    var eligiendoRecorte by remember { mutableStateOf(false) }
    var confirmandoEtapa by remember { mutableStateOf(false) }
    var confirmandoCorte by remember { mutableStateOf(false) }
    var renombrandoCanal by remember { mutableStateOf(false) }
    var confirmandoVaciar by remember { mutableStateOf(false) }
    var confirmandoBorrar by remember { mutableStateOf(false) }
    var denunciando by remember { mutableStateOf(false) }
    if (denunciando) {
        DialogoDenunciar(
            QueSeDenuncia.CANAL,
            onCerrar = { denunciando = false },
            cortar = stringResource(R.string.canal_borrar_suscripcion),
            onCortar = { confirmandoBorrar = true },
        )
    }

    // Nota de voz del canal: la misma grabadora en memoria del chat, con el
    // pie pedido al terminar. El microfono nunca queda abierto al salir.
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    // Traduccion (docs/diseno-traduccion-chats.md §7.3): por canal; las
    // publicaciones no cuelgan de `messages`, van por su clave `c:<canal>:<seq>`.
    // El nombre del canal no se traduce (§8.3).
    val estadoTraduccion = rememberEstadoTraduccion(
        traduccion.takeIf { !esPropio },
        idCanal,
        remember(nombre) { listOf(nombre) },
        prefijo = es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.prefijoCanal(idCanal),
        // Una publicacion corregida pierde su traduccion: se vuelve a leer lo guardado.
        version = remember(posts) { posts.sumOf { it.texto.hashCode() } },
    )
    AnfitrionTraduccion(estadoTraduccion)
    var grabadora by remember { mutableStateOf<GrabadoraVoz?>(null) }
    var vozPendiente by remember { mutableStateOf<ByteArray?>(null) }
    var avisoVoz by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { grabadora?.cancel() } }
    fun empezarGrabacion() {
        val g = GrabadoraVoz()
        runCatching { g.start() }
            .onSuccess { grabadora = g }
            .onFailure { avisoVoz = res.getString(R.string.voice_failed) }
    }
    val permisoMicro = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { concedido ->
        if (concedido) empezarGrabacion() else avisoVoz = res.getString(R.string.voice_needs_permission)
    }
    fun terminarGrabacion() {
        val g = grabadora ?: return
        grabadora = null
        scope.launch {
            val datos = withContext(Dispatchers.IO) { g.stop() }
            when {
                datos == null || datos.isEmpty() ->
                    avisoVoz = res.getString(R.string.voice_failed)
                GrabadoraVoz.duracionMs(datos) < GrabadoraVoz.MIN_MS ->
                    avisoVoz = res.getString(R.string.voice_too_short)
                // El bucket de 1 MB pone el techo del post (diseño lote 2).
                datos.size > Canal.MAX_MEDIA_BYTES ->
                    avisoVoz = res.getString(R.string.canal_voz_demasiado_larga)
                else -> vozPendiente = datos
            }
        }
    }
    LaunchedEffect(avisoVoz) {
        if (avisoVoz != null) {
            snackbarHostState.showSnackbar(avisoVoz!!)
            avisoVoz = null
        }
    }

    val reproductor = remember { ReproductorVoz() }
    DisposableEffect(Unit) { onDispose { reproductor.liberar() } }
    var fotoAmpliada by remember { mutableStateOf<ByteArray?>(null) }

    val listState = rememberLazyListState()
    /** O116: abriendo desde la lista, el «saltar al final» de la primera vez no pisa el salto. */
    val sinSaltoFinalInicial = remember { booleanArrayOf(busquedaAlEntrar != null) }
    LaunchedEffect(posts.size) {
        if (sinSaltoFinalInicial[0]) {
            sinSaltoFinalInicial[0] = false
        } else if (posts.isNotEmpty()) {
            listState.scrollToItem(posts.size - 1)
        }
    }

    // Busqueda local dentro del canal, calcada del chat: recorre lo ya
    // descifrado (texto y pies), nada sale por el cable. O116 (§19.9): la
    // píldora de §18.5, sin mayúsculas ni tildes (BusquedaTexto).
    var buscando by remember { mutableStateOf(busquedaAlEntrar != null) }
    var consulta by remember { mutableStateOf(busquedaAlEntrar?.first.orEmpty()) }
    var matchActual by remember { mutableIntStateOf(0) }
    var objetivoAlEntrar by remember { mutableStateOf(busquedaAlEntrar?.second) }
    var eligiendoFecha by remember { mutableStateOf(false) }
    var resaltadoSeq by remember { mutableStateOf<Int?>(null) }
    val coincidencias = remember(posts, consulta) {
        if (consulta.isBlank()) {
            emptyList()
        } else {
            posts.withIndex()
                .filter { BusquedaTexto.coincide(it.value.texto, consulta) }
                .map { it.index }
        }
    }
    /** Ajustes → Apariencia: sin animaciones si se han reducido (o lo pide el sistema). */
    val reducidas = animacionesReducidas()
    val saltarA: (Int) -> Unit = { indice ->
        if (indice in posts.indices) {
            resaltadoSeq = posts[indice].seq
            scope.launch { listState.irA(indice, reducidas) }
        }
    }
    LaunchedEffect(resaltadoSeq) {
        if (resaltadoSeq != null) {
            delay(1600)
            resaltadoSeq = null
        }
    }
    LaunchedEffect(consulta) {
        if (consulta.isNotBlank() && coincidencias.isNotEmpty()) {
            val objetivo = objetivoAlEntrar?.let { seq -> coincidencias.indexOfFirst { posts[it].seq == seq } }?.takeIf { it >= 0 }
            objetivoAlEntrar = null
            matchActual = objetivo ?: (coincidencias.size - 1)
            saltarA(coincidencias[matchActual])
        }
    }

    // El directo de este canal, ampliado por quien lo mira: sin cabecera, y la banda ocupa la pantalla.
    val directoAmpliado = directos != null && idCanal.isNotEmpty() && directoCanalAmpliado(directos, idCanal)
    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (directoAmpliado) {
                // Nada: el vídeo ocupa la pantalla.
            } else if (buscando) {
                // O116 (§19.9): la píldora flotante del chat (BusquedaChat.kt).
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
                navigationIcon = {
                    BotonAtras(onBack)
                },
                title = {
                    // O114 (§19.8): tocar la cabecera abre el perfil del canal.
                    Row(Modifier.clickable { viendoPerfil = true }, verticalAlignment = Alignment.CenterVertically) {
                        PeerAvatar(
                            idCanal, nombre, size = 34.dp, foto = fotoCanal,
                            onClick = { viendoPerfil = true },
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                nombre,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(
                                    if (esPropio) R.string.canal_subtitulo_propio else R.string.canal_subtitulo_suscrito,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (!esPropio) {
                        // Un icono como el resto de la barra (prueba final del 30-11), con su nombre para TalkBack.
                        androidx.compose.material3.IconButton(onClick = onActualizar, enabled = !actualizando) {
                            IconoUi(R.drawable.ic_actualizar, stringResource(R.string.canal_actualizar), tam = 24.dp)
                        }
                    }
                    BotonMas { menuAbierto = true }
                    // O114 (§19.8): el ⋮ se queda con lo diario; el resto, en el perfil.
                    DropdownMenu(expanded = menuAbierto, onDismissRequest = { menuAbierto = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.perfil_canal_ver)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_canal) },
                            onClick = { menuAbierto = false; viendoPerfil = true },
                        )
                        // «Traducir siempre este canal» (§7.3): al pintarse, nunca al llegar.
                        ElementoMenuTraducirSiempre(estadoTraduccion, R.string.traduccion_siempre_canal) { menuAbierto = false }
                        if (esPropio && directos != null) {
                            // «Emitir en directo» (fase 5, §14.7).
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.directo_canal_menu)) },
                                leadingIcon = { IconoDecorativo(R.drawable.ic_microfono) },
                                onClick = { menuAbierto = false; emitiendoDirecto = true },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_search)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_buscar) },
                            onClick = { menuAbierto = false; buscando = true },
                        )
                        if (!esPropio) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_ephemeral_menu)) },
                                leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
                                onClick = { menuAbierto = false; eligiendoEfimero = true },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.fondo_menu)) },
                            leadingIcon = { IconoDecorativo(R.drawable.ic_fondo) },
                            onClick = { menuAbierto = false; eligiendoFondo = true },
                        )
                        if (!esPropio) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_clear)) },
                                leadingIcon = { IconoDecorativo(R.drawable.ic_escoba) },
                                onClick = { menuAbierto = false; confirmandoVaciar = true },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
            }
        },
    ) { innerPadding ->
        // Ampliada, la banda del directo se queda con todo el alto: lo demás del canal sigue ahí, sin sitio (y
        // vuelve tal cual al reducir); el recorte es para que nada de eso asome por debajo.
        Column(Modifier.padding(innerPadding).fillMaxSize().then(if (directoAmpliado) Modifier.clipToBounds() else Modifier)) {
            // Un directo de este canal en marcha en este aparato (emitiendo o mirando), o cómo acabó el último.
            if (directos != null && idCanal.isNotEmpty()) BandaDirectoCanal(directos, idCanal, ampliado = directoAmpliado)
            // El interruptor del sondeo de fondo, a la vista y no enterrado:
            // es la decision de coste del lector (opt-in, §6 del diseño).
            if (!esPropio && suscrito != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.canal_sondeo_fondo),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            stringResource(R.string.canal_sondeo_fondo_detalle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = suscrito.sondeoFondo, onCheckedChange = onSondeoFondo)
                }
            }
            if (esPropio && propio != null && propio.onion == null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        stringResource(R.string.canal_sin_onion),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            // El «no responde desde…»: contabilidad local de sondeos.
            if (suscrito != null && suscrito.inalcanzable) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Text(
                        if (suscrito.ultimoOk != null) {
                            stringResource(R.string.canal_no_responde_desde, formatearFechaCanal(suscrito.ultimoOk!!))
                        } else {
                            stringResource(R.string.canal_no_responde_nunca)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // La cadena se detuvo en un hueco con historia verificada:
            // posible recorte del publicador. Reengancharse es un gesto del
            // usuario, con su coste dicho — nunca automatico.
            if (suscrito != null && suscrito.historiaRecortada) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f))
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.canal_recortado_aviso),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onAceptarRecorte) {
                        Text(stringResource(R.string.canal_recortado_aceptar))
                    }
                }
            }

            // El canal corto su clave: con esta invitacion ya no llega nada
            // nuevo. Se dice, y se dice que lo leido no se pierde.
            if (suscrito != null && suscrito.claveCaducada) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f))
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Text(
                        stringResource(
                            if (suscrito.versionAnterior) R.string.canal_version_anterior_aviso else R.string.canal_caducada_aviso,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }

            // O97: el fondo va bajo la lista Y la barra de publicar, que flota.
            Column(Modifier.weight(1f).fillMaxWidth().fondoDeChatConDefecto(fondo)) {
            if (posts.isEmpty()) {
                Box(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    // En tarjeta desde la 1.16.0; el texto es el de siempre.
                    TarjetaVacia(
                        R.drawable.ic_canal,
                        stringResource(if (esPropio) R.string.canal_vacio_propio else R.string.canal_vacio_suscrito),
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(es.secureaudit.privchat.ui.theme.LocalApariencia.current.densidad.separacion.dp),
                ) {
                    items(posts, key = { it.seq }) { post ->
                        BurbujaCanal(
                            post, reproductor,
                            traduccion = estadoTraduccion,
                            directos = directos, canalId = idCanal, esPropio = esPropio,
                            onAmpliarFoto = { fotoAmpliada = it },
                            resaltado = post.seq == resaltadoSeq,
                            busqueda = if (buscando) consulta else "",
                            coincidenciaActual = buscando && coincidencias.getOrNull(matchActual)?.let { posts[it].seq } == post.seq,
                        )
                    }
                }
            }

            if (esPropio) {
                val g = grabadora
                if (g != null) {
                    BarraGrabacion(
                        grabadora = g,
                        onCancelar = { grabadora?.cancel(); grabadora = null },
                        onEnviar = { terminarGrabacion() },
                    )
                } else {
                    // O97: la barra flotante (píldora + botón redondo), como en el 1:1.
                    BarraFlotante(pildora = {
                        // Los controles laterales van en IconButton y no en
                        // TextButton: un TextButton reserva ancho minimo de
                        // boton de texto, y con dos a la izquierda mas
                        // «Publicar» a la derecha el campo se quedaba en nada.
                        // Con la letra grande del sistema el placeholder salia
                        // partido en tres lineas. Se vio en un
                        // telefono; en el emulador, con letra normal, colaba.
                        //
                        // TalkBack: el emoji del boton se sustituye por una
                        // etiqueta de verdad, como los controles del chat.
                        val descFoto = stringResource(R.string.canal_publicar_foto)
                        IconButton(
                            onClick = onElegirFoto,
                            modifier = Modifier.size(40.dp).clearAndSetSemantics {
                                role = Role.Button
                                contentDescription = descFoto
                            },
                        ) { IconoUi(R.drawable.ic_camara, descFoto, tinte = MaterialTheme.colorScheme.onSurfaceVariant) }
                        androidx.compose.material3.TextField(
                            value = texto,
                            onValueChange = { texto = it },
                            placeholder = {
                                Text(
                                    stringResource(R.string.canal_publicar_placeholder),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier = Modifier.weight(1f),
                            maxLines = 6,
                            colors = coloresCampoPildora(),
                        )
                    }, boton = {
                        // El sitio de la derecha lo comparten el microfono y
                        // «Publicar»: vacio se graba, con una letra escrita se
                        // publica. Es lo que ya hacia el 1:1, y es mejor por
                        // tres razones — solo se ofrece lo que de verdad
                        // puedes hacer ahora, no hay dos botones compitiendo,
                        // y el campo se queda con todo el ancho para leer lo
                        // que escribes. Lo señalo el usuario comparando las
                        // dos pantallas.
                        if (texto.isBlank()) {
                            val descVoz = stringResource(R.string.canal_publicar_voz)
                            BotonRedondo(
                                icono = R.drawable.ic_microfono,
                                descripcion = descVoz,
                                alPulsar = {
                                    val concedido = ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.RECORD_AUDIO,
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (concedido) {
                                        empezarGrabacion()
                                    } else {
                                        permisoMicro.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                            )
                        } else {
                            BotonRedondo(
                                icono = R.drawable.ic_enviar,
                                descripcion = stringResource(R.string.canal_publicar),
                                alPulsar = {
                                    val cuerpo = texto.trim()
                                    if (cuerpo.isNotEmpty()) {
                                        onPublicar(cuerpo)
                                        texto = ""
                                    }
                                },
                            )
                        }
                    })
                }
            }
            }
        }
    }

    // ---------------- Dialogos ----------------

    // O116: «Ir a una fecha», como en el chat: la primera publicación de ese día o la siguiente.
    if (eligiendoFecha) SelectorFechaChat(
        onElegir = { dia ->
            val desde = java.time.Instant.ofEpochMilli(dia).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                .atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond().toDouble()
            val i = posts.indexOfFirst { it.fechaSegundos >= desde }
            saltarA(if (i >= 0) i else posts.lastIndex)
        },
        onCerrar = { eligiendoFecha = false },
    )

    // O114 (§19.8): el perfil del canal. Sus filas abren los mismos diálogos de antes, encima.
    if (viendoPerfil) {
        PerfilCanal(
            propio = propio,
            suscrito = suscrito,
            nota = nota,
            numPublicaciones = posts.size,
            acciones = AccionesPerfilCanal(
                onFoto = when {
                    esPropio -> ({ eligiendoFotoCanal = true })
                    fotoCanal != null -> ({ viendoFotoCanal = true })
                    else -> null
                },
                onRenombrar = { if (esPropio) renombrandoCanal = true else renombrando = true },
                onBuscar = { viendoPerfil = false; buscando = true },
                onInvitacion = if (esPropio) ({ viendoInvitacion = true }) else null,
                onPublicar = if (esPropio) ({ viendoPerfil = false }) else null,
                onEfimero = if (!esPropio) ({ eligiendoEfimero = true }) else null,
                onFondo = { eligiendoFondo = true },
                onNota = { editandoNota = true },
                onRecortar = if (esPropio) ({ eligiendoRecorte = true }) else null,
                onEtapa = if (esPropio) ({ confirmandoEtapa = true }) else null,
                onEnviarContacto = if (esPropio && contactos.isNotEmpty()) ({ eligiendoContacto = true }) else null,
                onVaciar = if (!esPropio) ({ confirmandoVaciar = true }) else null,
                onDenunciar = if (!esPropio) ({ denunciando = true }) else null,
                onCorte = if (esPropio) ({ confirmandoCorte = true }) else null,
                onBorrar = { confirmandoBorrar = true },
            ),
            onCerrar = { viendoPerfil = false },
        )
    }

    if (eligiendoFondo) {
        FondoDialog(
            actual = fondo,
            onDismiss = { eligiendoFondo = false },
            onPick = { eligiendoFondo = false; onSetFondo(it) },
        )
    }

    if (viendoInvitacion) {
        val textoInv = invitacionTexto()
        val qr = invitacionQr()
        AlertDialog(
            onDismissRequest = { viendoInvitacion = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.canal_invitacion)) },
            text = {
                Column {
                    if (textoInv == null || qr == null) {
                        Text(
                            stringResource(R.string.canal_sin_onion),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            stringResource(R.string.canal_invitacion_explicacion),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        QrCode(qr)
                        Spacer(Modifier.height(10.dp))
                        TextButton(onClick = {
                            onCopy("Canal", textoInv)
                        }) { Text(stringResource(R.string.invitations_copy_as_text)) }
                        // La forma mas privada de repartirla: por una sesion
                        // 1:1 ya existente (bajo PQXDH), sin pasar por nada.
                        if (contactos.isNotEmpty()) {
                            TextButton(onClick = {
                                viendoInvitacion = false
                                eligiendoContacto = true
                            }) { Text(stringResource(R.string.canal_enviar_contacto)) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viendoInvitacion = false }) { Text(stringResource(R.string.chat_close)) }
            },
        )
    }

    if (renombrando && suscrito != null) {
        var nuevo by remember { mutableStateOf(suscrito.nombre) }
        AlertDialog(
            onDismissRequest = { renombrando = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.chat_rename_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.group_rename_explanation, suscrito.nombreOficial),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = nuevo,
                        onValueChange = { nuevo = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        renombrando = false
                        onRenombrar(nuevo)
                    },
                    enabled = nuevo.isNotBlank(),
                ) { Text(stringResource(R.string.chat_save)) }
            },
            dismissButton = {
                TextButton(onClick = { renombrando = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (eligiendoEfimero && suscrito != null) {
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
                        stringResource(R.string.canal_ephemeral_explicacion),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    opciones.forEach { (etiqueta, segundos) ->
                        val activa = suscrito.ephemeralTtl == segundos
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

    if (confirmandoVaciar) {
        AlertDialog(
            onDismissRequest = { confirmandoVaciar = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.chat_clear_title)) },
            text = { Text(stringResource(R.string.canal_vaciar_texto), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = {
                    confirmandoVaciar = false
                    onVaciar()
                }) { Text(stringResource(R.string.chat_clear_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmandoVaciar = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // Pie de la foto pendiente: miniatura + campo, y de ahi a publicar.
    fotoPendiente?.let { jpeg ->
        var pie by remember(jpeg) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onDescartarFoto,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.canal_publicar_foto)) },
            text = {
                Column {
                    val miniatura = remember(jpeg) {
                        Fotos.decodificar(jpeg, Fotos.LADO_MINIATURA, paraMiniatura = true)
                    }
                    miniatura?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = stringResource(R.string.canal_foto_descripcion),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pie,
                        onValueChange = { pie = it },
                        placeholder = { Text(stringResource(R.string.canal_pie_placeholder)) },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { onPublicarFoto(pie) }) {
                    Text(stringResource(R.string.canal_publicar))
                }
            },
            dismissButton = {
                TextButton(onClick = onDescartarFoto) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // Pie de la nota de voz recien grabada.
    vozPendiente?.let { adts ->
        var pie by remember(adts) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { vozPendiente = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.canal_publicar_voz)) },
            text = {
                Column {
                    Text(
                        (GrabadoraVoz.duracionMs(adts) / 1000).let { s -> "%d:%02d".format(s / 60, s % 60) },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pie,
                        onValueChange = { pie = it },
                        placeholder = { Text(stringResource(R.string.canal_pie_placeholder)) },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onPublicarVoz(adts, pie)
                    vozPendiente = null
                }) { Text(stringResource(R.string.canal_publicar)) }
            },
            dismissButton = {
                TextButton(onClick = { vozPendiente = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // Visor de foto a pantalla completa (en memoria, como todo).
    fotoAmpliada?.let { jpeg ->
        AlertDialog(
            onDismissRequest = { fotoAmpliada = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            text = {
                val grande = remember(jpeg) { Fotos.decodificar(jpeg, Fotos.LADO_VISOR) }
                grande?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = stringResource(R.string.canal_foto_descripcion),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { fotoAmpliada = null }) { Text(stringResource(R.string.chat_close)) }
            },
        )
    }

    if (confirmandoEtapa && propio != null) {
        DialogoRotacion(
            titulo = stringResource(R.string.canal_etapa),
            explicacion = stringResource(R.string.canal_etapa_explicacion),
            confirmar = stringResource(R.string.canal_etapa),
            peligroso = false,
            onCerrar = { confirmandoEtapa = false },
            onConfirmar = { confirmandoEtapa = false; onEmpezarEtapa() },
        )
    }

    if (confirmandoCorte && propio != null) {
        DialogoRotacion(
            titulo = stringResource(R.string.canal_corte),
            explicacion = stringResource(R.string.canal_corte_explicacion),
            confirmar = stringResource(R.string.canal_corte),
            peligroso = true,
            onCerrar = { confirmandoCorte = false },
            onConfirmar = { confirmandoCorte = false; onCortarCanal() },
        )
    }

    if (renombrandoCanal && propio != null) {
        var nombre by remember { mutableStateOf(propio.nombre) }
        var descripcion by remember { mutableStateOf(propio.descripcion) }
        AlertDialog(
            onDismissRequest = { renombrandoCanal = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.canal_renombrar)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.canal_renombrar_explicacion),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = nombre,
                        onValueChange = { nombre = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.canal_nombre_label)) },
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = descripcion,
                        onValueChange = { descripcion = it },
                        label = { Text(stringResource(R.string.canal_desc_label)) },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = nombre.isNotBlank(),
                    onClick = {
                        renombrandoCanal = false
                        onRenombrarCanal(nombre.trim(), descripcion.trim())
                    },
                ) { Text(stringResource(R.string.canal_renombrar)) }
            },
            dismissButton = {
                TextButton(onClick = { renombrandoCanal = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (eligiendoRecorte && propio != null) {
        AlertDialog(
            onDismissRequest = { eligiendoRecorte = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.canal_recortar)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.canal_recortar_explicacion),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    for (n in listOf(10, 32, 100)) {
                        TextButton(onClick = {
                            eligiendoRecorte = false
                            onRecortar(n)
                        }) { Text(stringResource(R.string.canal_recortar_conservar, n)) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { eligiendoRecorte = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (eligiendoContacto) {
        AlertDialog(
            onDismissRequest = { eligiendoContacto = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.canal_enviar_contacto)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.canal_enviar_contacto_explicacion),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    // O117 (§19.9): la píldora con el filtro sin tildes.
                    var filtro by remember { mutableStateOf("") }
                    val visibles = contactos.filtrarPorNombre(filtro) { it.name }
                    PildoraFiltro(filtro, { filtro = it })
                    if (visibles.isEmpty()) SinCoincidencias()
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(visibles, key = { it.peerId }) { c ->
                            TextButton(onClick = {
                                eligiendoContacto = false
                                onEnviarInvitacion(c.peerId)
                            }) {
                                PeerAvatar(c.peerId, c.name, size = 26.dp, foto = c.foto)
                                Spacer(Modifier.width(10.dp))
                                Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { eligiendoContacto = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (confirmandoBorrar) {
        AlertDialog(
            onDismissRequest = { confirmandoBorrar = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = {
                Text(stringResource(if (esPropio) R.string.canal_borrar else R.string.canal_borrar_suscripcion))
            },
            text = {
                Text(
                    stringResource(
                        if (esPropio) R.string.canal_borrar_texto else R.string.canal_borrar_suscripcion_texto,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmandoBorrar = false
                    if (esPropio) onBorrarCanal() else onBorrarSuscripcion()
                }) {
                    Text(
                        stringResource(if (esPropio) R.string.canal_borrar else R.string.canal_borrar_suscripcion),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmandoBorrar = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** Una publicacion: sin remitente (todo lo publica el canal), con su fecha
 * del publicador — que aqui es contenido, no metadato. Texto plano, o media
 * (foto/nota de voz) con su pie debajo. */
@Composable
private fun BurbujaCanal(
    post: PostUi,
    reproductor: ReproductorVoz,
    onAmpliarFoto: (ByteArray) -> Unit,
    /** La traduccion de este canal (docs/diseno-traduccion-chats.md §7.2); null = no se ofrece. */
    traduccion: EstadoTraduccion? = null,
    /** Para la tarjeta de un directo (fase 5). */
    directos: es.secureaudit.privchat.chat.DirectosCanal? = null,
    canalId: String? = null,
    esPropio: Boolean = false,
    resaltado: Boolean = false,
    /** O116: la palabra buscada, resaltada en el texto (vacío = nada). */
    busqueda: String = "",
    coincidenciaActual: Boolean = false,
) {
    // La clave de la traduccion de esta publicacion: el texto, o el pie de su foto o su nota de voz.
    val claveTraduccion = canalId?.let { es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.claveCanal(it, post.seq.toLong()) }
    val tipoTraduccion = if (post.media != null) es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.TIPO_PIE else es.secureaudit.p2pmsg.traduccion.IndiceTraduccion.TIPO_TEXTO
    Column(Modifier.fillMaxWidth()) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Surface(
            // El destello del salto de la busqueda, como en el chat.
            color = if (resaltado) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            // La forma y el relleno de Ajustes → Apariencia (por defecto, 18/4 y 14/10).
            shape = formaBurbuja(saliente = false),
            modifier = Modifier.widthIn(max = 340.dp),
        ) {
            val densidad = es.secureaudit.privchat.ui.theme.LocalApariencia.current.densidad
            Column(Modifier.padding(horizontal = densidad.burbujaH.dp, vertical = densidad.burbujaV.dp)) {
                val media = post.media
                when {
                    post.tipoMedia == Canal.CUERPO_DIRECTO -> TarjetaDirectoCanal(directos, canalId, esPropio, post)
                    media != null && post.tipoMedia == Canal.CUERPO_FOTO -> {
                        // Miniatura decodificada en memoria; nada pisa disco.
                        val miniatura = remember(post.seq) {
                            Fotos.decodificar(media, Fotos.LADO_MINIATURA, paraMiniatura = true)
                        }
                        if (miniatura != null) {
                            Image(
                                bitmap = miniatura.asImageBitmap(),
                                contentDescription = stringResource(R.string.canal_foto_descripcion),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onAmpliarFoto(media) },
                            )
                        } else {
                            IconoUi(R.drawable.ic_aviso, stringResource(R.string.cd_foto_no_disponible))
                        }
                    }
                    media != null && post.tipoMedia == Canal.CUERPO_VOZ -> {
                        val id = "canal-voz-${post.seq}"
                        val esEsta = reproductor.enCurso == id
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val descPlay = stringResource(
                                if (esEsta && reproductor.sonando) R.string.voz_pausar else R.string.voz_reproducir,
                            )
                            TextButton(
                                onClick = { reproductor.alternar(id, media) },
                                modifier = Modifier.clearAndSetSemantics {
                                    role = Role.Button
                                    contentDescription = descPlay
                                },
                            ) {
                                Text(
                                    if (esEsta && reproductor.sonando) "⏸" else "▶",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            Text(
                                text = (GrabadoraVoz.duracionMs(media) / 1000).let { s -> "%d:%02d".format(s / 60, s % 60) },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // «Transcribir» (§9): la nota de un canal ajeno; ya está en memoria.
                        if (claveTraduccion != null && !esPropio) {
                            TranscripcionNota(traduccion, claveTraduccion, remitente = canalId) { media }
                        }
                    }
                }
                // El pie (o el texto del post): enlaces como texto plano a
                // proposito en v1 — un enlace tocable exige la advertencia
                // del chat, y un canal es el sitio perfecto para colar URLs
                // a una audiencia. Quien quiera abrir uno, lo copia.
                if (post.texto.isNotBlank()) {
                    if (post.media != null) Spacer(Modifier.height(6.dp))
                    // Un post que es solo un lugar se pinta como tarjeta
                    // (docs/diseno-lugar-en-mapa.md §10): «Ver en el mapa» lo
                    // decide quien lee; nada se pide al llegar.
                    val lugar = if (post.media == null) lugarDe(post.texto) else null
                    if (lugar != null) {
                        TarjetaLugar(lugar)
                    } else ConTraduccion(
                        // Si esta traducida (§7.2): original, raya, traduccion y su etiqueta. Enlaces en texto plano, como el original.
                        traduccion.takeIf { claveTraduccion != null }, claveTraduccion.orEmpty(), tipoTraduccion, post.texto,
                    ) {
                    if (busqueda.isNotBlank()) {
                        val fondoBusqueda = fondoResaltado(coincidenciaActual)
                        Text(
                            resaltarBusqueda(androidx.compose.ui.text.AnnotatedString(post.texto), busqueda, fondoBusqueda),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        Text(post.texto, style = MaterialTheme.typography.bodyMedium)
                    }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = formatearFechaCanal(post.fechaSegundos),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    // «Traducir del ruso» (§7.2), bajo la burbuja; el remitente es el canal, para recordar su idioma.
    if (claveTraduccion != null && post.tipoMedia != Canal.CUERPO_DIRECTO && lugarDe(post.texto) == null) {
        ChipTraduccion(traduccion, claveTraduccion, tipoTraduccion, post.texto, remitente = canalId)
    }
    }
}

private fun formatearFechaCanal(epochSegundos: Double): String {
    val formato = java.text.SimpleDateFormat(es.secureaudit.p2pmsg.comun.FormatoDeHora.en("d MMM HH:mm"), java.util.Locale.getDefault())
    return formato.format(java.util.Date((epochSegundos * 1000).toLong()))
}

/**
 * El dialogo de las dos rotaciones: la explicacion delante, el aviso de que
 * los clientes viejos se quedan fuera, y el boton en rojo solo cuando la
 * accion no se puede deshacer.
 */
@Composable
private fun DialogoRotacion(
    titulo: String,
    explicacion: String,
    confirmar: String,
    peligroso: Boolean,
    onCerrar: () -> Unit,
    onConfirmar: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(titulo) },
        text = {
            Column {
                Text(explicacion, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.canal_rotacion_aviso),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirmar) {
                Text(
                    confirmar,
                    color = if (peligroso) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onCerrar) { Text(stringResource(R.string.cancel)) }
        },
    )
}
