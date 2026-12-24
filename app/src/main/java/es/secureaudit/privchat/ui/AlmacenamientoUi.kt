package es.secureaudit.privchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import es.secureaudit.privchat.Attachments
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.Almacenamiento
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.ArchivoChat
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.ClaseArchivo
import es.secureaudit.privchat.chat.DirectoGuardado
import es.secureaudit.privchat.chat.MedidaAlmacen
import es.secureaudit.privchat.chat.ParteAlmacen
import es.secureaudit.privchat.chat.UsoArchivos
import es.secureaudit.privchat.chat.UsoChat
import es.secureaudit.privchat.chat.carpetasAlmacen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Ajustes → Almacenamiento (19-11-2026): qué ocupa PrivChat en este aparato
 * y cómo liberar sitio. La medida y el borrado son comunes
 * (`Almacenamiento` en :nucleo); aquí solo se pinta. Pantalla entera con la
 * misma forma que Monedero y Mapas: «Cerrar» arriba, el icono en su círculo,
 * el título y las tarjetas (resumen con la barra por partes, archivos por
 * chat y los más grandes). Pulsar un chat abre su detalle en la misma
 * pantalla, con «atrás» que vuelve a la lista.
 *
 * Todo lo que lee el disco o borra va fuera del hilo que pinta, y después de
 * borrar o vaciar se vuelve a medir. Lo borrado es solo de este aparato,
 * como «Eliminar para mí»; los archivos con fecha en la agenda no entran en
 * «Seleccionar todo».
 */

/** El color fijo de cada parte: no sale del tema para que se distingan siempre; ninguno rojo. */
private fun colorDeParteAlmacen(p: ParteAlmacen): Color = when (p) {
    ParteAlmacen.MENSAJES -> Color(0xFF7CC4FF)
    ParteAlmacen.ARCHIVOS -> Color(0xFF5EE3A1)
    ParteAlmacen.HISTORIAS -> Color(0xFFFF8CC6)
    ParteAlmacen.CANALES -> Color(0xFFB9A2FF)
    ParteAlmacen.DIRECTOS -> Color(0xFF4FD1C5)
    ParteAlmacen.MAPAS -> Color(0xFFFFC857)
    ParteAlmacen.MONEDERO -> Color(0xFFFFA36B)
    ParteAlmacen.RED_TOR -> Color(0xFF9AA4AE)
    ParteAlmacen.TEMPORALES -> Color(0xFF6B7785)
}

/** El icono de una clase de archivo, el mismo emoji que en la lista de chats. */
private fun emojiDeClaseAlmacen(c: ClaseArchivo): String = when (c) {
    ClaseArchivo.FOTO -> "📷"
    ClaseArchivo.VIDEO -> "🎬"
    ClaseArchivo.VOZ -> "🎤"
    ClaseArchivo.AUDIO -> "🎵"
    ClaseArchivo.DOCUMENTO -> "📄"
    ClaseArchivo.OTRO, ClaseArchivo.HISTORIA -> "📎"
}

/** Nombre y explicación de cada parte. */
@Composable
private fun nombreDeParteAlmacen(p: ParteAlmacen): Pair<String, String> = when (p) {
    ParteAlmacen.MENSAJES -> stringResource(R.string.almacen_parte_mensajes) to stringResource(R.string.almacen_parte_mensajes_hint)
    ParteAlmacen.ARCHIVOS -> stringResource(R.string.almacen_parte_archivos) to stringResource(R.string.almacen_parte_archivos_hint)
    ParteAlmacen.HISTORIAS -> stringResource(R.string.almacen_parte_historias) to stringResource(R.string.almacen_parte_historias_hint)
    ParteAlmacen.CANALES -> stringResource(R.string.almacen_parte_canales) to stringResource(R.string.almacen_parte_canales_hint)
    ParteAlmacen.DIRECTOS -> stringResource(R.string.almacen_parte_directos) to stringResource(R.string.almacen_parte_directos_hint)
    ParteAlmacen.MAPAS -> stringResource(R.string.almacen_parte_mapas) to stringResource(R.string.almacen_parte_mapas_hint)
    ParteAlmacen.MONEDERO -> stringResource(R.string.almacen_parte_monedero) to stringResource(R.string.almacen_parte_monedero_hint)
    ParteAlmacen.RED_TOR -> stringResource(R.string.almacen_parte_tor) to stringResource(R.string.almacen_parte_tor_hint)
    ParteAlmacen.TEMPORALES -> stringResource(R.string.almacen_parte_temporales) to stringResource(R.string.almacen_parte_temporales_hint)
}

/** Los nombres de las clases, de una vez (se usan dentro de bucles y cálculos). */
@Composable
private fun nombresDeClaseAlmacen(): Map<ClaseArchivo, String> {
    val otro = stringResource(R.string.almacen_clase_otro)
    return mapOf(
        ClaseArchivo.FOTO to stringResource(R.string.almacen_clase_foto),
        ClaseArchivo.VIDEO to stringResource(R.string.almacen_clase_video),
        ClaseArchivo.VOZ to stringResource(R.string.almacen_clase_voz),
        ClaseArchivo.AUDIO to stringResource(R.string.almacen_clase_audio),
        ClaseArchivo.DOCUMENTO to stringResource(R.string.almacen_clase_documento),
        ClaseArchivo.OTRO to otro,
        ClaseArchivo.HISTORIA to otro,
    )
}

private fun tamanoAlmacen(bytes: Long): String = Attachments.tamanoLegible(bytes)

/** Día y hora de un directo, como en su tarjeta del canal. */
private fun fechaDeDirectoAlmacen(ms: Long?): String =
    if (ms == null) "" else java.text.SimpleDateFormat(es.secureaudit.p2pmsg.comun.FormatoDeHora.en("d MMM HH:mm"), java.util.Locale.getDefault()).format(java.util.Date(ms))

/** El nombre del fichero sin carpetas delante. */
private fun nombreVisibleArchivo(a: ArchivoChat): String = a.nombre.substringAfterLast('/')

/** El texto gris de debajo, como en Apariencia. */
@Composable
private fun ExplicacionAlmacen(texto: String) {
    Text(texto, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Lo medido, el espacio libre del aparato y los directos guardados de mis canales (con el nombre de cada canal), de una vez. */
private class LecturaAlmacen(
    val medida: MedidaAlmacen,
    val libre: Long,
    val directos: List<DirectoGuardado> = emptyList(),
    val nombresCanal: Map<String, String> = emptyMap(),
)

/** Mide todo. Lee el disco: solo desde [Dispatchers.IO]. */
private fun leerAlmacen(engine: ChatEngine, context: android.content.Context): LecturaAlmacen {
    val carpetas = carpetasAlmacen(context)
    val uso = runCatching { engine.usoDeArchivos() }
        .onFailure { android.util.Log.w("Almacenamiento", "No se pudieron leer los archivos: ${it.javaClass.simpleName}") }
        .getOrDefault(UsoArchivos(emptyList()))
    val medida = Almacenamiento.medir(carpetas, uso)
    val libre = runCatching { context.filesDir.usableSpace }.getOrDefault(0L)
    val servicios = runCatching { AppServices.current() }.getOrNull()
    val directos = runCatching { servicios?.directosCanal?.guardados() }.getOrNull().orEmpty()
    val nombresCanal = runCatching { servicios?.canales?.state?.value?.propios?.associate { it.canalId to it.nombre } }.getOrNull().orEmpty()
    return LecturaAlmacen(medida, libre, directos, nombresCanal)
}

@Composable
fun AlmacenamientoPantalla(onDismiss: () -> Unit, onAbrirMapas: () -> Unit) {
    val engine: ChatEngine = runCatching { AppServices.current()?.engine }.getOrNull() ?: return onDismiss()
    val context = LocalContext.current
    // Los avisos se componen fuera de la composición (tras borrar): con los recursos de Compose, no con el contexto (lint).
    val res = androidx.compose.ui.platform.LocalResources.current
    val ambito = rememberCoroutineScope()
    val avisos = remember { SnackbarHostState() }

    var lectura by remember { mutableStateOf<LecturaAlmacen?>(null) }
    var ocupado by remember { mutableStateOf(false) }
    var chatAbierto by rememberSaveable { mutableStateOf<String?>(null) }
    var borrandoUno by remember { mutableStateOf<ArchivoChat?>(null) }
    var borrandoDirecto by remember { mutableStateOf<DirectoGuardado?>(null) }
    var confirmarSeleccion by remember { mutableStateOf(false) }
    var seleccion by remember { mutableStateOf<Set<String>>(emptySet()) }
    var filtro by remember { mutableStateOf<ClaseArchivo?>(null) }

    // Los nombres de los chats, de la lista de chats: contactos, grupos y
    // Mis notas. Con derivedStateOf la pantalla solo se repinta si cambia
    // algún nombre, no con cada refresco del motor.
    val txtNotas = stringResource(R.string.notas_titulo)
    val txtSinNombre = stringResource(R.string.almacen_chat_sin_nombre)
    val estadoMotor = engine.state.collectAsState()
    val nombres by remember {
        derivedStateOf {
            val e = estadoMotor.value
            buildMap<String, String> {
                for (g in e.grupos) put(g.groupId, g.nombre)
                for (c in e.contacts) put(c.peerId, c.name)
                e.notas?.let { put(it.peerId, txtNotas) }
            }
        }
    }
    fun nombreChat(id: String): String = nombres[id]?.takeIf { it.isNotBlank() } ?: txtSinNombre

    val nombresClase = nombresDeClaseAlmacen()

    suspend fun medir() {
        lectura = withContext(Dispatchers.IO) { leerAlmacen(engine, context) }
    }

    LaunchedEffect(Unit) { medir() }
    // Otro chat, otra selección y sin filtro.
    LaunchedEffect(chatAbierto) {
        seleccion = emptySet()
        filtro = null
        confirmarSeleccion = false
    }

    fun aviso(texto: String) {
        ambito.launch { avisos.showSnackbar(texto) }
    }

    fun vaciarTemporales() {
        if (ocupado) return
        ocupado = true
        ambito.launch {
            try {
                val liberado = withContext(Dispatchers.IO) {
                    runCatching { Almacenamiento.vaciarTemporales(carpetasAlmacen(context)) }.getOrDefault(0L)
                }
                medir()
                aviso(
                    if (liberado > 0) res.getString(R.string.almacen_liberado, tamanoAlmacen(liberado))
                    else res.getString(R.string.almacen_nada_que_vaciar),
                )
            } finally {
                ocupado = false
            }
        }
    }

    fun borrar(archivos: List<ArchivoChat>) {
        if (ocupado || archivos.isEmpty()) return
        ocupado = true
        val bytes = archivos.sumOf { it.bytes }
        val ids = archivos.map { it.msgId }
        ambito.launch {
            try {
                withContext(Dispatchers.IO) {
                    runCatching { engine.borrarArchivos(ids) }
                        .onFailure { android.util.Log.w("Almacenamiento", "Borrar: ${it.javaClass.simpleName}") }
                }
                medir()
                seleccion = emptySet()
                aviso(res.getString(R.string.almacen_liberado, tamanoAlmacen(bytes)))
                val abierto = chatAbierto
                if (abierto != null && lectura?.medida?.archivos?.deChat(abierto).isNullOrEmpty()) chatAbierto = null
            } finally {
                ocupado = false
            }
        }
    }

    // Lo guardado de un directo: deja de servirse, su tarjeta deja de ofrecerlo y se borra de este aparato.
    fun borrarDirecto(d: DirectoGuardado) {
        if (ocupado) return
        ocupado = true
        ambito.launch {
            try {
                val borrado = withContext(Dispatchers.IO) {
                    runCatching { AppServices.current()?.directosCanal?.borrarGuardado(d.idHex) == true }
                        .onFailure { android.util.Log.w("Almacenamiento", "Borrar directo: ${it.javaClass.simpleName}") }
                        .getOrDefault(false)
                }
                medir()
                if (borrado) aviso(res.getString(R.string.almacen_liberado, tamanoAlmacen(d.bytes)))
            } finally {
                ocupado = false
            }
        }
    }

    Dialog(
        onDismissRequest = { if (chatAbierto != null) chatAbierto = null else onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BackHandler(enabled = chatAbierto != null) { chatAbierto = null }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize().systemBarsPadding()) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (chatAbierto != null) {
                            IconButton(onClick = { chatAbierto = null }) {
                                IconoUi(R.drawable.ic_atras, stringResource(R.string.back))
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.en_persona_cerrar)) }
                    }
                    val l = lectura
                    val abierto = chatAbierto
                    if (abierto != null && l != null) {
                        DetalleChatAlmacen(
                            nombreChat = nombreChat(abierto),
                            archivos = l.medida.archivos.deChat(abierto),
                            nombresClase = nombresClase,
                            filtro = filtro,
                            onFiltro = { filtro = it; seleccion = emptySet() },
                            seleccion = seleccion,
                            onSeleccion = { seleccion = it },
                            ocupado = ocupado,
                            onBorrar = { confirmarSeleccion = true },
                        )
                    } else {
                        Column(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.size(80.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(painterResource(R.drawable.ic_almacenamiento), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(stringResource(R.string.almacen_titulo), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(16.dp))
                            if (l == null) {
                                Spacer(Modifier.height(24.dp))
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text(stringResource(R.string.almacen_midiendo), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                ResumenAlmacen(
                                    lectura = l,
                                    ocupado = ocupado,
                                    onAbrirMapas = onAbrirMapas,
                                    onVaciarTemporales = ::vaciarTemporales,
                                )
                                if (l.directos.isNotEmpty()) {
                                    Spacer(Modifier.height(12.dp))
                                    DirectosAlmacen(
                                        directos = l.directos,
                                        nombresCanal = l.nombresCanal,
                                        ocupado = ocupado,
                                        onBorrar = { borrandoDirecto = it },
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                                PorChatAlmacen(
                                    porChat = l.medida.archivos.porChat,
                                    nombreChat = ::nombreChat,
                                    nombresClase = nombresClase,
                                    onAbrir = { chatAbierto = it },
                                )
                                val grandes = l.medida.archivos.masGrandes(10)
                                if (grandes.isNotEmpty()) {
                                    Spacer(Modifier.height(12.dp))
                                    MasGrandesAlmacen(
                                        archivos = grandes,
                                        nombreChat = ::nombreChat,
                                        nombresClase = nombresClase,
                                        ocupado = ocupado,
                                        onBorrar = { borrandoUno = it },
                                    )
                                }
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
                SnackbarHost(avisos, Modifier.align(Alignment.BottomCenter))
            }
        }
    }

    borrandoUno?.let { a ->
        AlertDialog(
            onDismissRequest = { borrandoUno = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.almacen_borrar_uno_titulo)) },
            text = { Text(stringResource(R.string.almacen_borrar_uno_texto, tamanoAlmacen(a.bytes))) },
            confirmButton = { TextButton(onClick = { borrandoUno = null; borrar(listOf(a)) }) { Text(stringResource(R.string.almacen_borrar)) } },
            dismissButton = { TextButton(onClick = { borrandoUno = null }) { Text(stringResource(R.string.almacen_cancelar)) } },
        )
    }

    borrandoDirecto?.let { d ->
        AlertDialog(
            onDismissRequest = { borrandoDirecto = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.almacen_directo_borrar_titulo)) },
            text = { Text(stringResource(R.string.almacen_directo_borrar_texto, tamanoAlmacen(d.bytes))) },
            confirmButton = { TextButton(onClick = { borrandoDirecto = null; borrarDirecto(d) }) { Text(stringResource(R.string.almacen_borrar)) } },
            dismissButton = { TextButton(onClick = { borrandoDirecto = null }) { Text(stringResource(R.string.almacen_cancelar)) } },
        )
    }

    if (confirmarSeleccion) {
        val abierto = chatAbierto
        val elegidos = if (abierto == null) emptyList()
        else lectura?.medida?.archivos?.deChat(abierto).orEmpty().filter { it.msgId in seleccion }
        // Sin nada elegido no hay nada que confirmar (el botón ya va apagado).
        if (elegidos.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { confirmarSeleccion = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                // Con uno solo, la frase en singular («Se borra…»): «1 archivos» no.
                title = { Text(stringResource(if (elegidos.size == 1) R.string.almacen_borrar_uno_titulo else R.string.almacen_borrar_titulo)) },
                text = {
                    val tam = tamanoAlmacen(elegidos.sumOf { it.bytes })
                    Text(
                        if (elegidos.size == 1) stringResource(R.string.almacen_borrar_uno_texto, tam)
                        else stringResource(R.string.almacen_borrar_texto, elegidos.size, tam),
                    )
                },
                confirmButton = { TextButton(onClick = { confirmarSeleccion = false; borrar(elegidos) }) { Text(stringResource(R.string.almacen_borrar)) } },
                dismissButton = { TextButton(onClick = { confirmarSeleccion = false }) { Text(stringResource(R.string.almacen_cancelar)) } },
            )
        }
    }
}

// ---------------- La lista ----------------

/** Total, libre, la barra por partes y su leyenda. */
@Composable
private fun ResumenAlmacen(
    lectura: LecturaAlmacen,
    ocupado: Boolean,
    onAbrirMapas: () -> Unit,
    onVaciarTemporales: () -> Unit,
) {
    val medida = lectura.medida
    val total = medida.total
    Card {
        if (ocupado) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
        }
        Text(
            stringResource(R.string.almacen_ocupa, tamanoAlmacen(total)),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(2.dp))
        ExplicacionAlmacen(stringResource(R.string.almacen_libre, tamanoAlmacen(lectura.libre)))
        Spacer(Modifier.height(12.dp))

        // La barra apilada: un trozo por parte con algo, proporcional.
        val conBytes = ParteAlmacen.entries.filter { (medida.partes[it] ?: 0L) > 0L }
        Row(
            Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (total > 0L) {
                for (p in conBytes) {
                    val fraccion = ((medida.partes[p] ?: 0L).toDouble() / total).toFloat().coerceAtLeast(0.0001f)
                    Box(Modifier.weight(fraccion).fillMaxHeight().background(colorDeParteAlmacen(p)))
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // La leyenda: Mensajes y Archivos siempre; las demás si tienen algo.
        val enLeyenda = ParteAlmacen.entries.filter {
            it == ParteAlmacen.MENSAJES || it == ParteAlmacen.ARCHIVOS || (medida.partes[it] ?: 0L) > 0L
        }
        enLeyenda.forEachIndexed { i, p ->
            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            val (nombre, explicacion) = nombreDeParteAlmacen(p)
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.padding(top = 5.dp).size(10.dp).clip(CircleShape).background(colorDeParteAlmacen(p)),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(nombre, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text(tamanoAlmacen(medida.partes[p] ?: 0L), style = MaterialTheme.typography.bodyMedium)
                    }
                    ExplicacionAlmacen(explicacion)
                    when (p) {
                        ParteAlmacen.MAPAS -> TextButton(onClick = onAbrirMapas) { Text(stringResource(R.string.almacen_gestionar)) }
                        ParteAlmacen.TEMPORALES -> TextButton(onClick = onVaciarTemporales, enabled = !ocupado) {
                            Text(stringResource(R.string.almacen_vaciar))
                        }
                        else -> {}
                    }
                }
            }
        }
    }
}

/** Una fila por chat con archivos, del que más ocupa al que menos. */
@Composable
private fun PorChatAlmacen(
    porChat: List<UsoChat>,
    nombreChat: (String) -> String,
    nombresClase: Map<ClaseArchivo, String>,
    onAbrir: (String) -> Unit,
) {
    Card {
        SectionLabel(stringResource(R.string.almacen_por_chat))
        Spacer(Modifier.height(8.dp))
        if (porChat.isEmpty()) ExplicacionAlmacen(stringResource(R.string.almacen_sin_archivos))
        val mayor = (porChat.maxOfOrNull { it.bytes } ?: 1L).coerceAtLeast(1L)
        porChat.forEachIndexed { i, u ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onAbrir(u.chatId) }.padding(vertical = 10.dp, horizontal = 4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        nombreChat(u.chatId),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.almacen_archivos_y_tamano, u.archivos, tamanoAlmacen(u.bytes)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Box(
                        Modifier.fillMaxWidth((u.bytes.toDouble() / mayor).toFloat().coerceIn(0.01f, 1f)).fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
                Spacer(Modifier.height(6.dp))
                val reparto = u.porClase.entries.sortedByDescending { it.value }
                    .joinToString(" · ") { (c, b) -> "${nombresClase[c].orEmpty()} ${tamanoAlmacen(b)}" }
                ExplicacionAlmacen(reparto)
            }
        }
    }
}

/**
 * Los directos guardados de mis canales, uno por fila: de qué canal, cuándo se emitió, lo que ocupa y hasta cuándo se
 * ofrece, con su papelera. El que se está emitiendo ahora sale (ocupa disco) pero no se puede borrar hasta terminarlo.
 */
@Composable
private fun DirectosAlmacen(
    directos: List<DirectoGuardado>,
    nombresCanal: Map<String, String>,
    ocupado: Boolean,
    onBorrar: (DirectoGuardado) -> Unit,
) {
    val txtBorrar = stringResource(R.string.almacen_borrar)
    val txtSinNombre = stringResource(R.string.almacen_chat_sin_nombre)
    Card {
        SectionLabel(stringResource(R.string.almacen_parte_directos))
        Spacer(Modifier.height(8.dp))
        directos.forEachIndexed { i, d ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                EmojiIcono(if (d.conVideo) "🎬" else "🎤", "", fontSize = MaterialTheme.typography.titleLarge.fontSize)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        nombresCanal[d.canalId]?.takeIf { it.isNotBlank() } ?: txtSinNombre,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        fechaDeDirectoAlmacen(d.empezoMs) + " · " + when {
                            d.emitiendose -> stringResource(R.string.almacen_directo_emitiendo)
                            d.hastaMs != null -> stringResource(R.string.directo_canal_guardado_hasta, fechaDeDirectoAlmacen(d.hastaMs))
                            else -> stringResource(R.string.directo_canal_tarjeta_terminado)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(tamanoAlmacen(d.bytes), style = MaterialTheme.typography.bodyMedium)
                IconButton(onClick = { onBorrar(d) }, enabled = !ocupado && !d.emitiendose) {
                    IconoUi(R.drawable.ic_borrar, txtBorrar)
                }
            }
        }
    }
}

/** Los más grandes de todos los chats, con su papelera. */
@Composable
private fun MasGrandesAlmacen(
    archivos: List<ArchivoChat>,
    nombreChat: (String) -> String,
    nombresClase: Map<ClaseArchivo, String>,
    ocupado: Boolean,
    onBorrar: (ArchivoChat) -> Unit,
) {
    val txtBorrar = stringResource(R.string.almacen_borrar)
    Card {
        SectionLabel(stringResource(R.string.almacen_mas_grandes))
        Spacer(Modifier.height(8.dp))
        archivos.forEachIndexed { i, a ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                EmojiIcono(emojiDeClaseAlmacen(a.clase), nombresClase[a.clase].orEmpty(), fontSize = MaterialTheme.typography.titleLarge.fontSize)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(nombreVisibleArchivo(a), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${nombreChat(a.chatId)} · ${fechaCorta(a.fecha.toLong())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(tamanoAlmacen(a.bytes), style = MaterialTheme.typography.bodyMedium)
                IconButton(onClick = { onBorrar(a) }, enabled = !ocupado) {
                    IconoUi(R.drawable.ic_borrar, txtBorrar)
                }
            }
        }
    }
}

// ---------------- El detalle de un chat ----------------

/**
 * Los archivos de un chat: filtro por clase, casillas y, abajo y fijos,
 * «Seleccionar todo» (sin los de la agenda) y «Borrar (n)».
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.DetalleChatAlmacen(
    nombreChat: String,
    archivos: List<ArchivoChat>,
    nombresClase: Map<ClaseArchivo, String>,
    filtro: ClaseArchivo?,
    onFiltro: (ClaseArchivo?) -> Unit,
    seleccion: Set<String>,
    onSeleccion: (Set<String>) -> Unit,
    ocupado: Boolean,
    onBorrar: () -> Unit,
) {
    val clases = remember(archivos) { archivos.map { it.clase }.distinct().sortedBy { it.ordinal } }
    val visibles = remember(archivos, filtro) { if (filtro == null) archivos else archivos.filter { it.clase == filtro } }
    val ids = remember(archivos) { archivos.mapTo(HashSet()) { it.msgId } }
    val elegidos = seleccion.filter { it in ids }
    val hayAgenda = archivos.any { it.conAgenda }
    val seleccionables = visibles.filter { !it.conAgenda }
    val todoElegido = seleccionables.isNotEmpty() && seleccionables.all { it.msgId in seleccion }

    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Text(nombreChat, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        ExplicacionAlmacen(stringResource(R.string.almacen_archivos_y_tamano, archivos.size, tamanoAlmacen(archivos.sumOf { it.bytes })))
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = filtro == null, onClick = { onFiltro(null) }, label = { Text(stringResource(R.string.almacen_todos)) })
            for (c in clases) {
                FilterChip(
                    selected = filtro == c,
                    onClick = { onFiltro(c) },
                    label = { Text("${emojiDeClaseAlmacen(c)} ${nombresClase[c].orEmpty()}") },
                )
            }
        }
        if (hayAgenda) {
            Spacer(Modifier.height(4.dp))
            ExplicacionAlmacen(stringResource(R.string.almacen_agenda_hint))
        }
        Spacer(Modifier.height(8.dp))
    }

    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
        items(visibles, key = { it.msgId }) { a ->
            val marcado = a.msgId in seleccion
            fun alternar() = onSeleccion(if (marcado) seleccion - a.msgId else seleccion + a.msgId)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !ocupado) { alternar() }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = marcado, onCheckedChange = { alternar() }, enabled = !ocupado)
                EmojiIcono(emojiDeClaseAlmacen(a.clase), nombresClase[a.clase].orEmpty(), fontSize = MaterialTheme.typography.titleLarge.fontSize)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(nombreVisibleArchivo(a), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fechaCorta(a.fecha.toLong()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (a.conAgenda) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(R.string.almacen_en_agenda),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(tamanoAlmacen(a.bytes), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(8.dp))
            }
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (todoElegido) {
            TextButton(onClick = { onSeleccion(emptySet()) }, enabled = !ocupado) { Text(stringResource(R.string.almacen_quitar_seleccion)) }
        } else {
            TextButton(
                onClick = { onSeleccion(seleccion + seleccionables.map { it.msgId }) },
                enabled = !ocupado && seleccionables.isNotEmpty(),
            ) { Text(stringResource(R.string.almacen_seleccionar_todo)) }
        }
        Spacer(Modifier.weight(1f))
        if (ocupado) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
        }
        Button(onClick = onBorrar, enabled = !ocupado && elegidos.isNotEmpty()) {
            Text(stringResource(R.string.almacen_borrar_n, elegidos.size))
        }
    }
}
