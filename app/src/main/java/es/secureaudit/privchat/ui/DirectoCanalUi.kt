package es.secureaudit.privchat.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.secureaudit.p2pmsg.protocol.DirectoCanal
import androidx.core.content.ContextCompat
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.CanalPropioUi
import es.secureaudit.privchat.chat.DirectosCanal
import es.secureaudit.privchat.chat.EmpezarDirectoCanal
import es.secureaudit.privchat.chat.EstadoDirectoCanal
import es.secureaudit.privchat.chat.FaseVerDirecto
import es.secureaudit.privchat.chat.FinDirectoCanal
import es.secureaudit.privchat.chat.PostUi
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.chat.VerDirectoCanal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.layout.fillMaxSize

/*
 * El directo de canal por segmentos en Android
 * (docs/diseno-llamadas-grupo-y-directos.md §9, §14.7 y §14.8; fase 5): la
 * tarjeta del muro, la banda de arriba mientras se emite o se mira, y los dos
 * diálogos (emitir, y el aviso de la primera vez que se entra). Desde la fase 6
 * (§9.6), en la banda van también las reacciones: cuatro botones con su cuenta
 * para quien mira, y las cuatro cuentas para quien emite. Desde la fase 7
 * (§9.9), el directo puede llevar la cámara de quien emite: se elige al
 * empezar («Solo voz» o «Voz y vídeo») y la imagen va bajo la banda, al paso
 * de la voz. Cámara y pantalla son las de las salas (`MediosVideoSalaAndroid`).
 */

private fun textoDe(r: EmpezarDirectoCanal): Int? = when (r) {
    EmpezarDirectoCanal.HECHO -> null
    EmpezarDirectoCanal.SIN_TOR -> R.string.directo_canal_sin_tor
    EmpezarDirectoCanal.SIN_MICRO -> R.string.directo_canal_sin_micro
    EmpezarDirectoCanal.OCUPADO -> R.string.directo_canal_ocupado
    EmpezarDirectoCanal.SIN_CANAL -> R.string.directo_canal_no_disponible
    EmpezarDirectoCanal.SIN_CAMARA -> R.string.sala_sin_camara
}

private fun textoDe(r: VerDirectoCanal): Int? = when (r) {
    VerDirectoCanal.HECHO -> null
    VerDirectoCanal.SIN_TOR -> R.string.directo_canal_sin_tor
    VerDirectoCanal.OCUPADO -> R.string.directo_canal_ocupado
    VerDirectoCanal.SIN_CLAVES -> R.string.directo_canal_sin_claves
    VerDirectoCanal.NO_DISPONIBLE -> R.string.directo_canal_no_disponible
}

private fun textoDe(f: FinDirectoCanal): Int? = when (f) {
    FinDirectoCanal.PROPIO -> null
    FinDirectoCanal.TERMINADO -> R.string.directo_canal_terminado
    FinDirectoCanal.CORTADO -> R.string.directo_canal_cortado
    FinDirectoCanal.SIN_TOR -> R.string.directo_canal_sin_tor
    FinDirectoCanal.SIN_MICRO -> R.string.directo_canal_micro_no_arranca
    FinDirectoCanal.SIN_CAMARA -> R.string.sala_sin_camara
    FinDirectoCanal.TOPE -> R.string.directo_canal_tope
    FinDirectoCanal.YA_NO_ESTA -> R.string.directo_canal_ya_no_esta
    FinDirectoCanal.SIN_RESPUESTA -> R.string.directo_canal_sin_respuesta
}

private fun reloj(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val m = s / 60
    return if (m >= 60) "%d:%02d:%02d".format(m / 60, m % 60, s % 60) else "%d:%02d".format(m, s % 60)
}

/**
 * Lo que la lista de chats pone debajo del nombre de un canal, o null si no
 * tiene nada publicado. **Mientras se emite un directo, eso** (con su icono,
 * el mismo texto que la línea de un directo de grupo: `TextoAviso.deDirecto`),
 * aunque después se haya publicado otra cosa; si no, lo último publicado: su
 * texto, o que el directo terminó (sin esto la fila diría que el canal está
 * vacío). Un directo deja de estar «en directo» con su registro de fin o, antes
 * de que el sondeo lo traiga, cuando su onion dice que ha terminado
 * ([DirectosCanal.terminados]).
 */
@Composable
internal fun textoDeListaDeCanal(posts: List<es.secureaudit.privchat.chat.PostUi>): String? {
    val directos = remember { runCatching { es.secureaudit.privchat.chat.AppServices.current()?.directosCanal }.getOrNull() }
    val ninguno = remember { kotlinx.coroutines.flow.MutableStateFlow<Map<String, Int>>(emptyMap()) }
    val terminados by (directos?.terminados ?: ninguno).collectAsState()
    val vivo = remember(posts, terminados) { DirectosCanal.enVivoEnMuro(posts, System.currentTimeMillis(), terminados) }
    if (vivo != null) return es.secureaudit.privchat.chat.TextoAviso.deDirecto()
    val p = posts.lastOrNull() ?: return null
    DirectosCanal.registroDe(p) ?: return p.texto
    return stringResource(R.string.directo_canal_tarjeta_terminado)
}

private fun fechaDeDirecto(ms: Long): String = SimpleDateFormat(es.secureaudit.p2pmsg.comun.FormatoDeHora.en("d MMM HH:mm"), Locale.getDefault()).format(Date(ms))

/**
 * La tarjeta de un directo en el muro del canal: una por directo (el registro
 * de fin tapa al de inicio). En vivo, «Entrar»; terminado y guardado, «Ver
 * desde el principio» mientras dure; terminado sin más, solo lo dice.
 */
@Composable
internal fun TarjetaDirectoCanal(directos: DirectosCanal?, canalId: String?, esPropio: Boolean, post: PostUi) {
    val r = remember(post.seq, post.media) { DirectosCanal.registroDe(post) }
    if (r == null || directos == null || canalId == null) {
        Text("⚠", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val contexto = LocalContext.current
    val estado by directos.estado.collectAsState()
    var aviso by remember { mutableStateOf<Int?>(null) }
    var preguntando by remember { mutableStateOf(false) }
    // La hora se mira al pintar y cada medio minuto: un directo caduca solo con el reloj.
    var ahora by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(r.idHex) {
        while (true) {
            delay(30_000)
            ahora = System.currentTimeMillis()
        }
    }
    // Lo que su onion ya ha dicho de este directo (que terminó, y con cuántos segmentos) vale antes de que el sondeo
    // del canal traiga el registro de fin: la tarjeta deja de ofrecer «Entrar» en ese momento.
    val terminados by directos.terminados.collectAsState()
    val enVivo = DirectosCanal.enVivo(r, ahora, terminados)
    val hasta = DirectosCanal.guardadoHasta(r, post.fechaSegundos, terminados)?.takeIf { it > ahora }
    val viendoEste = (estado as? EstadoDirectoCanal.Viendo)?.idHex == r.idHex
    // He pulsado «Entrar» y su onion aún no ha contestado: se dice aquí, en la tarjeta (la banda de «mirando» no sale
    // hasta que conteste; si lo primero que dice es que ha terminado, no llega a salir).
    val entrandoEste = (estado as? EstadoDirectoCanal.Viendo)?.let { it.idHex == r.idHex && it.entrando } == true
    val emitiendoEste = (estado as? EstadoDirectoCanal.Emitiendo)?.idHex == r.idHex
    // Mientras hay algo en marcha en este aparato (este directo u otro), los botones no se repiten.
    val libre = estado is EstadoDirectoCanal.Libre

    fun ver(guardado: Boolean) {
        val res = if (guardado) directos.verGuardado(canalId, r) else directos.entrar(canalId, r)
        aviso = textoDe(res)
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(if (enVivo) R.string.directo_canal_en_directo else R.string.directo_canal_tarjeta_terminado),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (enVivo) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        when {
            esPropio && emitiendoEste ->
                Text(stringResource(R.string.directo_canal_tarjeta_emitiendo), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            !esPropio && enVivo && !viendoEste ->
                Button(enabled = libre, onClick = {
                    // El aviso de §14.8, antes de entrar la primera vez.
                    if (Preferences.avisoDirectoCanalVisto(contexto)) ver(false) else preguntando = true
                }) { Text(stringResource(R.string.directo_canal_entrar), maxLines = 1) }
            !esPropio && entrandoEste ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.directo_canal_cargando),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(12.dp))
                    OutlinedButton(onClick = { directos.salir() }) { Text(stringResource(R.string.directo_canal_salir), maxLines = 1) }
                }
        }
        if (hasta != null) {
            Text(
                stringResource(R.string.directo_canal_guardado_hasta, fechaDeDirecto(hasta)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!esPropio && !viendoEste) {
                OutlinedButton(enabled = libre, onClick = { ver(true) }) { Text(stringResource(R.string.directo_canal_ver_guardado), maxLines = 1) }
            }
            // Quien lo emitió ve lo que le ocupa en este aparato: no tiene tope, y se borra solo cuando caduca.
            // Se pregunta fuera del hilo de la pantalla (el motor tiene su cerrojo) y cada vez que cambia la hora.
            if (esPropio) {
                var ocupa by remember(r.idHex) { mutableStateOf<Long?>(null) }
                LaunchedEffect(r.idHex, ahora) {
                    ocupa = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { directos.ocupaGuardado(r.idHex) }.getOrNull() }
                }
                ocupa?.let {
                    Text(
                        stringResource(R.string.directo_canal_guardado_ocupa, es.secureaudit.privchat.Attachments.tamanoLegible(it)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        // Con vídeo, lo que gasta quien mira (también quien lo oye en un aparato que no puede pintarlo: baja lo mismo).
        if (!esPropio && r.conVideo && (enVivo || hasta != null)) {
            Text(stringResource(R.string.directo_canal_video_datos), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        aviso?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
    if (preguntando) {
        AlertDialog(
            onDismissRequest = { preguntando = false },
            title = { Text(stringResource(R.string.directo_canal_ver_titulo)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.directo_canal_ver_texto), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.directo_canal_ver_texto2), style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                Button(onClick = {
                    preguntando = false
                    Preferences.setAvisoDirectoCanalVisto(contexto)
                    ver(false)
                }) { Text(stringResource(R.string.directo_canal_entrar)) }
            },
            dismissButton = { TextButton(onClick = { preguntando = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * «Emitir en directo» (§14.7): lo que cuesta, lo que se ve, si se guarda, y si va con vídeo. Pide los permisos que
 * falten: el del micrófono siempre, el de la cámara solo si se elige «Voz y vídeo».
 */
@Composable
internal fun DialogoEmitirDirecto(directos: DirectosCanal, canal: CanalPropioUi, alCerrar: () -> Unit) {
    val contexto = LocalContext.current
    var guardar by remember { mutableStateOf(true) }
    var conVideo by remember { mutableStateOf(false) }
    var aviso by remember { mutableStateOf<Int?>(null) }
    var empezando by remember { mutableStateOf(false) }
    val textoAviso = stringResource(R.string.directo_canal_aviso_antiguos)
    // Empezar abre el micrófono y pregunta al almacén: fuera del hilo que pinta. El botón no se repite mientras tanto.
    LaunchedEffect(empezando) {
        if (!empezando) return@LaunchedEffect
        val r = withContext(Dispatchers.IO) {
            runCatching { directos.empezar(canal.canalId, guardar, textoAviso, conVideo) }.getOrDefault(EmpezarDirectoCanal.SIN_TOR)
        }
        empezando = false
        if (r == EmpezarDirectoCanal.HECHO) alCerrar() else aviso = textoDe(r)
    }
    fun tiene(permiso: String) = ContextCompat.checkSelfPermission(contexto, permiso) == PackageManager.PERMISSION_GRANTED
    val pedirPermisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Cada cosa con su nombre: sin micrófono no hay directo; sin cámara, no hay directo con vídeo (se puede elegir «Solo voz»).
        when {
            !tiene(Manifest.permission.RECORD_AUDIO) -> aviso = R.string.directo_canal_sin_micro
            conVideo && !tiene(Manifest.permission.CAMERA) -> aviso = R.string.sala_sin_camara
            else -> empezando = true
        }
    }
    AlertDialog(
        onDismissRequest = { if (!empezando) alCerrar() },
        title = { Text(stringResource(R.string.directo_canal_emitir_titulo, canal.nombre)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // El párrafo es el de lo que está marcado: con vídeo son otro retraso, otro gasto por persona y, con el aforo
                // lleno, lo que sube la conexión de quien emite (hay que saberlo antes de pulsar «Empezar»).
                Text(
                    if (conVideo) {
                        stringResource(R.string.directo_canal_emitir_texto_video, DirectosCanal.AFORO_VIDEO, DirectosCanal.GB_HORA_VIDEO_LLENO)
                    } else {
                        stringResource(R.string.directo_canal_emitir_texto, DirectosCanal.AFORO_VOZ)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(stringResource(R.string.directo_canal_emitir_cuantos), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !empezando) { guardar = !guardar },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = guardar, onCheckedChange = { guardar = it }, enabled = !empezando)
                    Text(stringResource(R.string.directo_canal_guardar), style = MaterialTheme.typography.bodyMedium)
                }
                // Solo voz o voz y vídeo: se elige aquí y no cambia a mitad (el segmento y el aforo son otros).
                Column {
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !empezando) { conVideo = false },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = !conVideo, onClick = { conVideo = false }, enabled = !empezando)
                        Text(stringResource(R.string.directo_canal_solo_voz), style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !empezando) { conVideo = true },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = conVideo, onClick = { conVideo = true }, enabled = !empezando)
                        Text(stringResource(R.string.directo_canal_voz_y_video), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                aviso?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !empezando, onClick = {
                aviso = null
                val faltan = buildList {
                    if (!tiene(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
                    if (conVideo && !tiene(Manifest.permission.CAMERA)) add(Manifest.permission.CAMERA)
                }
                if (faltan.isEmpty()) empezando = true else pedirPermisos.launch(faltan.toTypedArray())
            }) {
                Text(stringResource(if (empezando) R.string.directo_canal_preparando else R.string.directo_canal_empezar), maxLines = 1)
            }
        },
        dismissButton = { TextButton(enabled = !empezando, onClick = alCerrar) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * El fondo de todo lo que es un directo en marcha: oscuro con el tema claro y con el oscuro, como la pantalla de una
 * llamada. El vídeo manda (prueba real, 28-11-2026): nada de bandas de color con la imagen pequeña en medio.
 */
private val FondoDirecto = Color(0xFF12141A)
private val TintaDirecto = Color.White

/**
 * La banda de arriba del canal mientras en este aparato se emite o se mira un
 * directo **de este canal**, y un momento después para decir cómo acabó.
 */
@Composable
internal fun BandaDirectoCanal(directos: DirectosCanal, canalId: String, ampliado: Boolean = false) {
    val estado by directos.estado.collectAsState()
    val e = estado
    when {
        e is EstadoDirectoCanal.Emitiendo && e.canalId == canalId -> BandaEmitiendo(directos, e)
        // Mientras se entra (su onion aún no ha contestado) no hay banda: lo dice la tarjeta.
        e is EstadoDirectoCanal.Viendo && e.canalId == canalId && !e.entrando -> BandaMirando(directos, e, ampliado)
        e is EstadoDirectoCanal.Libre && e.canalId == canalId -> {
            val texto = e.fin?.let { textoDe(it) } ?: return
            // Se dice y se quita solo a los ocho segundos (o al tocarlo).
            LaunchedEffect(e) {
                delay(8_000)
                directos.olvidarFin()
            }
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { directos.olvidarFin() }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(texto), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** Si quien mira ha pedido ver el directo ampliado, a pantalla entera, como en el escritorio y el iPhone. */
internal object DirectoCanalAmpliado {
    var activo by mutableStateOf(false)
}

/**
 * Si el directo de [canalId] que se mira en este aparato está ampliado: la pantalla del canal quita entonces su
 * cabecera y la banda la ocupa entera. Solo con vídeo que se esté viendo; acabado el directo (o al salir), la próxima
 * vez se empieza en pequeño.
 */
@Composable
internal fun directoCanalAmpliado(directos: DirectosCanal, canalId: String): Boolean {
    val estado by directos.estado.collectAsState()
    val e = estado as? EstadoDirectoCanal.Viendo
    val sePuede = e != null && e.canalId == canalId && !e.entrando && e.conVideo && e.fase != FaseVerDirecto.LLENO
    LaunchedEffect(sePuede) { if (!sePuede) DirectoCanalAmpliado.activo = false }
    return sePuede && DirectoCanalAmpliado.activo
}

/**
 * Los subtítulos de lo que miro (docs/diseno-traduccion-chats.md §10, F4): la línea que toca con lo que suena, su
 * etiqueta fija («automáticos, pueden contener errores») y el botón que los pone y los quita. Se hacen en este
 * aparato con la voz que ya llega; nunca se ponen solos. Lo que no se puede, se dice con sus palabras.
 */
@Composable
private fun SubtitulosDirecto(e: EstadoDirectoCanal.Viendo, alCambiar: (Boolean) -> Unit) {
    if (e.fase == FaseVerDirecto.LLENO) return
    val activos = e.subtitulos == es.secureaudit.privchat.chat.SubtitulosVer.ACTIVOS
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (activos && e.subtitulo.isNotEmpty()) {
            Text(
                e.subtitulo,
                style = MaterialTheme.typography.titleMedium,
                color = TintaDirecto,
                maxLines = 4,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val aviso = when (e.subtitulos) {
                es.secureaudit.privchat.chat.SubtitulosVer.ACTIVOS -> R.string.directo_subtitulos_etiqueta
                es.secureaudit.privchat.chat.SubtitulosVer.FALTA_PAQUETE -> R.string.directo_subtitulos_falta
                es.secureaudit.privchat.chat.SubtitulosVer.NO_DISPONIBLE -> R.string.directo_subtitulos_no_disponible
                es.secureaudit.privchat.chat.SubtitulosVer.ATRASADO -> R.string.directo_subtitulos_atrasado
                es.secureaudit.privchat.chat.SubtitulosVer.APAGADOS -> null
            }
            Text(
                aviso?.let { stringResource(it) }.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = TintaDirecto.copy(alpha = 0.8f),
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.TextButton(onClick = { alCambiar(!activos) }, enabled = e.subtitulos != es.secureaudit.privchat.chat.SubtitulosVer.NO_DISPONIBLE) {
                Text(
                    stringResource(if (activos) R.string.directo_subtitulos_quitar else R.string.directo_subtitulos_poner),
                    color = if (e.subtitulos != es.secureaudit.privchat.chat.SubtitulosVer.NO_DISPONIBLE) TintaDirecto else TintaDirecto.copy(alpha = 0.5f),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Quien mira. El vídeo arriba, a todo el ancho; debajo, sobre el mismo fondo oscuro y **sin taparlo**, el estado,
 * «Salir» y las reacciones. Sin vídeo (un directo de voz) son solo las dos líneas de abajo.
 *
 * [ampliado]: la banda ocupa todo el alto y el vídeo, lo que dejan los controles. Es **la misma vista** del vídeo, que
 * crece en su sitio: si se hiciera otra, el descodificador tendría que esperar al fotograma clave del segmento
 * siguiente (hasta diez segundos en negro).
 */
@Composable
private fun BandaMirando(directos: DirectosCanal, e: EstadoDirectoCanal.Viendo, ampliado: Boolean = false) {
    // Reaccionar es de quien mira en vivo: en lo guardado no hay, y con el aforo lleno aún no se ha entrado.
    val conReacciones = !e.guardado && e.fase != FaseVerDirecto.LLENO
    val conVideo = e.conVideo && e.fase != FaseVerDirecto.LLENO
    // Ampliado, «atrás» vuelve a pequeño; no sale del canal.
    BackHandler(enabled = ampliado) { DirectoCanalAmpliado.activo = false }
    // Ampliada va por encima de lo demás del canal, que se queda sin sitio debajo: sin esto asomaba medio interruptor
    // de «Sondeo en segundo plano» (se pinta centrado en su línea, aunque la línea mida cero).
    Column(Modifier.fillMaxWidth().then(if (ampliado) Modifier.fillMaxHeight().zIndex(1f) else Modifier).background(FondoDirecto)) {
        if (conVideo) VideoEspectador(directos, e, if (ampliado) Modifier.weight(1f) else Modifier, llenar = ampliado)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(
                    when {
                        e.fase == FaseVerDirecto.LLENO -> R.string.directo_canal_lleno
                        e.fase == FaseVerDirecto.CARGANDO -> R.string.directo_canal_cargando
                        e.guardado -> R.string.directo_canal_viendo_guardado
                        // Con vídeo el margen del búfer es de segmento y medio: 25 s de retraso, no 20.
                        e.conVideo -> R.string.directo_canal_viendo_video
                        else -> R.string.directo_canal_viendo
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = TintaDirecto,
                modifier = Modifier.weight(1f),
            )
            if (conVideo) {
                // Ampliar y volver: el mismo botón, con su nombre para quien no ve el icono.
                val nombre = stringResource(if (ampliado) R.string.directo_canal_reducir else R.string.directo_canal_ampliar)
                IconButton(onClick = { DirectoCanalAmpliado.activo = !ampliado }) {
                    Icon(
                        painterResource(if (ampliado) R.drawable.ic_reducir else R.drawable.ic_ampliar),
                        contentDescription = nombre, tint = TintaDirecto, modifier = Modifier.requiredSize(22.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Button(onClick = { directos.salir() }) { Text(stringResource(R.string.directo_canal_salir), maxLines = 1) }
        }
        SubtitulosDirecto(e, alCambiar = { directos.subtitulos(it) })
        if (conReacciones) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                FilaReacciones(e.reacciones, e.pendiente, TintaDirecto) { directos.reaccionar(it) }
            }
        }
    }
}

/**
 * Quien emite. Con vídeo, la vista previa de su cámara en el escenario (para encuadrarse); debajo el estado y **los
 * controles, redondos y con su estado a la vista**, como en una llamada: el micrófono (tachado y en blanco si está
 * silenciado), la cámara (tachada si está apagada; se apaga y se enciende sin terminar el directo, y quien mira sigue
 * oyendo), girar la cámara y terminar, en rojo. Al final, las cuatro cuentas de reacciones: cuántas, nunca de quién.
 */
@Composable
private fun BandaEmitiendo(directos: DirectosCanal, e: EstadoDirectoCanal.Emitiendo) {
    val contexto = LocalContext.current
    // El cronómetro: una vuelta por segundo mientras la banda está a la vista.
    var ahora by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(e.idHex) {
        while (true) {
            delay(1_000)
            ahora = System.currentTimeMillis()
        }
    }
    // Se lee en cada repintado (es barato): guardarlo la primera vez dejaría un nulo para siempre.
    val mv = if (e.conVideo) directos.mediosVideoActivos() as? es.secureaudit.privchat.MediosVideoSalaAndroid else null
    // Encender o apagar la cámara tarda: mientras cambia, el botón no se repite.
    var quiero by remember(e.idHex) { mutableStateOf<Boolean?>(null) }
    var noArranca by remember(e.idHex) { mutableStateOf(false) }
    LaunchedEffect(quiero) {
        val q = quiero ?: return@LaunchedEffect
        val bien = withContext(Dispatchers.IO) { runCatching { directos.camara(q) }.getOrDefault(false) }
        noArranca = q && !bien
        quiero = null
    }
    val pedirCamara = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) quiero = true else noArranca = true
    }
    var terminando by remember(e.idHex) { mutableStateOf(false) }
    LaunchedEffect(terminando) {
        if (terminando) withContext(Dispatchers.IO) { runCatching { directos.terminar() } }
    }
    Column(Modifier.fillMaxWidth().background(FondoDirecto)) {
        if (e.conVideo && !e.preparando) VideoEmisor(e, mv)
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                if (e.preparando) stringResource(R.string.directo_canal_preparando)
                else stringResource(R.string.directo_canal_emitiendo, reloj(ahora - e.desdeMs), e.mirando),
                style = MaterialTheme.typography.bodyMedium,
                color = TintaDirecto,
            )
            val nota = TintaDirecto.copy(alpha = 0.75f)
            if (e.mirando >= e.aforo) {
                Text(stringResource(R.string.directo_canal_lleno_emisor, e.aforo), style = MaterialTheme.typography.bodySmall, color = nota)
            }
            if (e.seGuarda && e.guardadoBytes > 0) {
                // Lo guardado no tiene tope: se dice cuánto ocupa ya, y que se borra solo.
                Text(
                    stringResource(R.string.directo_canal_guardando, es.secureaudit.privchat.Attachments.tamanoLegible(e.guardadoBytes)),
                    style = MaterialTheme.typography.bodySmall, color = nota,
                )
            }
            if (e.guardadoLleno) {
                // Al disco le queda poco (o falló una escritura): el directo sigue, deja de guardarse, y se dice.
                Text(stringResource(R.string.directo_canal_ya_no_se_guarda), style = MaterialTheme.typography.bodySmall, color = nota)
            }
            if (noArranca) {
                Text(stringResource(R.string.sala_sin_camara), style = MaterialTheme.typography.bodySmall, color = nota)
            }
        }
        // Cuatro botones como mucho: en un teléfono estrecho caben a lo ancho.
        val ancho = (ventanaDp().width / 4).coerceAtMost(88.dp)
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Top) {
            if (!e.preparando) {
                BotonLlamada(
                    if (e.silenciado) R.drawable.ic_microfono_tachado else R.drawable.ic_microfono,
                    stringResource(if (e.silenciado) R.string.directo_canal_micro_silenciado else R.string.llamada_microfono),
                    activo = e.silenciado, tam = 52.dp, ancho = ancho,
                ) { directos.silenciar(!e.silenciado) }
                if (e.conVideo) {
                    BotonLlamada(
                        if (e.camara) R.drawable.ic_video else R.drawable.ic_video_tachado,
                        stringResource(if (e.camara) R.string.llamada_camara else R.string.directo_canal_camara_apagada),
                        activo = !e.camara, tam = 52.dp, ancho = ancho,
                    ) {
                        // Mientras cambia, pulsar otra vez no hace nada.
                        if (quiero == null) {
                            noArranca = false
                            when {
                                e.camara -> quiero = false
                                ContextCompat.checkSelfPermission(contexto, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> quiero = true
                                else -> pedirCamara.launch(Manifest.permission.CAMERA)
                            }
                        }
                    }
                    if (e.camara && mv != null) {
                        BotonLlamada(R.drawable.ic_cambiar_camara, stringResource(R.string.llamada_cambiar_camara), tam = 52.dp, ancho = ancho) {
                            runCatching { mv.camara.cambiarCamara() }
                        }
                    }
                }
            }
            BotonLlamada(R.drawable.ic_detener, stringResource(R.string.directo_canal_terminar), color = RojoColgar, tam = 52.dp, ancho = ancho) {
                if (!terminando) terminando = true
            }
        }
        if (!e.preparando) {
            // Las cuatro cuentas: cuántas, nunca de quién.
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)) {
                FilaReacciones(e.reacciones, DirectoCanal.SIN_REACCION, TintaDirecto, null)
            }
        }
    }
}

/** Los cuatro del §9.6, en el orden del cable (1..4): corazón, pulgar arriba, sorpresa y aplauso. */
private val EMOJIS_REACCION = listOf("\u2764\uFE0F", "\uD83D\uDC4D", "\uD83D\uDE2E", "\uD83D\uDC4F")
private val NOMBRES_REACCION = listOf(
    R.string.directo_canal_reaccion_1, R.string.directo_canal_reaccion_2,
    R.string.directo_canal_reaccion_3, R.string.directo_canal_reaccion_4,
)

/** Una cuenta, corta: hasta 9 999 tal cual; después, en miles; en el tope del cable (65 535), «65k+». */
internal fun cuentaCorta(n: Int): String = when {
    n >= DirectoCanal.MAX_CONTADOR -> "65k+"
    n >= 10_000 -> "${n / 1000}k"
    else -> n.toString()
}

/**
 * Las cuatro reacciones con su cuenta. Con [alPulsar], son botones (quien
 * mira); sin él, solo se leen (quien emite). [pendiente]: la que se ha pulsado
 * y aún no ha salido, resaltada. Las cuatro se reparten el ancho a partes
 * iguales: en un teléfono estrecho no se corta ninguna.
 */
@Composable
private fun FilaReacciones(cuentas: List<Int>, pendiente: Int, tinta: Color, alPulsar: ((Int) -> Unit)?) {
    // En un teléfono ocupan el ancho; en una ventana ancha no se estiran más allá de lo que piden cuatro botones.
    Row(Modifier.widthIn(max = 440.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in 0 until DirectoCanal.REACCIONES) {
            val cual = i + 1
            val nombre = stringResource(NOMBRES_REACCION[i])
            val cuenta = cuentas.getOrElse(i) { 0 }
            val suCuenta = stringResource(R.string.directo_canal_reaccion_cuenta, nombre, cuenta)
            val leyenda = if (alPulsar != null) stringResource(R.string.directo_canal_reaccionar, nombre) + ". " + suCuenta else suCuenta
            Row(
                // 48 dp de alto como mínimo (el mínimo de Android para lo que se pulsa); con la letra grande del sistema, crece.
                Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(50))
                    .background(if (pendiente == cual) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.14f))
                    .then(if (alPulsar != null) Modifier.clickable(role = Role.Button) { alPulsar(cual) } else Modifier)
                    .semantics(mergeDescendants = true) { contentDescription = leyenda }
                    .padding(horizontal = 6.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(EMOJIS_REACCION[i], fontSize = 16.sp, maxLines = 1)
                Spacer(Modifier.width(5.dp))
                Text(cuentaCorta(cuenta), style = MaterialTheme.typography.labelLarge, color = tinta, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** El tamaño de la ventana de la app, en dp (no el de la pantalla: en ventana partida es menor). */
@Composable
private fun ventanaDp(): androidx.compose.ui.unit.DpSize = with(androidx.compose.ui.platform.LocalDensity.current) {
    val t = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    androidx.compose.ui.unit.DpSize(t.width.toDp(), t.height.toDp())
}

/**
 * El escenario: negro y a todo el ancho, con un hueco de [proporcion] **tan grande como quepa** —todo el ancho, o hasta
 * [fraccionAlto] del alto de la pantalla—. Dentro va la imagen; a los lados, si sobra, negro. Con [llenar] (el directo
 * ampliado) el alto lo pone quien lo coloca con [modifier], y el hueco es todo lo que quepa en él.
 */
@Composable
private fun EscenarioDirecto(
    proporcion: Float, fraccionAlto: Float, modifier: Modifier = Modifier, llenar: Boolean = false,
    contenido: @Composable (ancho: androidx.compose.ui.unit.Dp, alto: androidx.compose.ui.unit.Dp) -> Unit,
) {
    val deLaVentana = ventanaDp().height * fraccionAlto
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) {
        val tope = if (llenar && constraints.hasBoundedHeight) maxHeight else deLaVentana
        val ancho = if (maxWidth < tope * proporcion) maxWidth else tope * proporcion
        val alto = ancho / proporcion
        androidx.compose.foundation.layout.Box(Modifier.width(ancho).then(Modifier.height(alto)), contentAlignment = Alignment.Center) { contenido(ancho, alto) }
    }
}

/** Lo que se dice en el sitio de la imagen cuando no la hay («Cámara apagada», «No disponible»). */
@Composable
private fun TextoDeEscenario(texto: Int?) {
    if (texto != null) {
        Text(
            stringResource(texto),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.75f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

/**
 * Quien emite con vídeo: la vista previa de su cámara en el escenario, de pie como la da el teléfono. Con la cámara
 * apagada, se dice en su sitio y con el mismo tamaño.
 */
@Composable
private fun VideoEmisor(e: EstadoDirectoCanal.Emitiendo, mv: es.secureaudit.privchat.MediosVideoSalaAndroid?) {
    EscenarioDirecto(proporcion = 3f / 4f, fraccionAlto = 0.36f) { _, _ ->
        if (e.camara && mv != null) {
            // La vista previa de la cámara, como en la videollamada 1:1. Al volver a encenderla, una vista nueva.
            androidx.compose.ui.viewinterop.AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    androidx.camera.view.PreviewView(ctx).apply {
                        implementationMode = androidx.camera.view.PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = androidx.camera.view.PreviewView.ScaleType.FILL_CENTER
                        mv.camara.vistaPrevia = surfaceProvider
                    }
                },
            )
            androidx.compose.runtime.DisposableEffect(mv) { onDispose { runCatching { mv.camara.vistaPrevia = null } } }
        } else {
            TextoDeEscenario(R.string.directo_canal_camara_apagada)
        }
    }
}

/**
 * Quien mira un directo con vídeo: la imagen de quien emite, que el motor
 * entrega al paso de la voz, a todo el ancho. Si este aparato no puede abrir el
 * descodificador, «No disponible», y sigue oyendo; si quien emite apagó la
 * cámara, se dice.
 */
@Composable
private fun VideoEspectador(directos: DirectosCanal, e: EstadoDirectoCanal.Viendo, modifier: Modifier = Modifier, llenar: Boolean = false) {
    val mv = directos.mediosVideoActivos() as? es.secureaudit.privchat.MediosVideoSalaAndroid
    // La pantalla aparece con el primer fotograma: entonces cambia la versión y se vuelve a preguntar por ella.
    val version = mv?.version?.collectAsState()?.value ?: 0
    val pantalla = remember(mv, version) { mv?.pantalla(DirectosCanal.ID_PANTALLA) }
    val texto = when {
        e.videoNoDisponible -> R.string.directo_canal_no_disponible
        e.camaraApagada -> R.string.directo_canal_camara_apagada
        else -> null
    }
    if (texto != null || pantalla == null) {
        EscenarioDirecto(proporcion = 4f / 3f, fraccionAlto = 0.5f, modifier = modifier, llenar = llenar) { _, _ -> TextoDeEscenario(texto) }
    } else {
        androidx.compose.runtime.key(pantalla) { ImagenDeDirecto(pantalla, modifier, llenar) }
    }
}

/**
 * La imagen, entera y enderezada según el giro de la cámara de quien emite
 * (un teléfono de pie la manda tumbada): el hueco del escenario es apaisado o
 * de pie según venga, a todo el ancho o hasta media pantalla de alto. Es el
 * `TextureView` con su `MediaCodec` de las salas
 * ([es.secureaudit.privchat.PantallaVideoSala]).
 */
@Composable
private fun ImagenDeDirecto(p: es.secureaudit.privchat.PantallaVideoSala, modifier: Modifier = Modifier, llenar: Boolean = false) {
    var giro by remember(p) { mutableStateOf(p.giro) }
    androidx.compose.runtime.DisposableEffect(p) {
        p.alGiro = { giro = it }
        onDispose { p.alGiro = null }
    }
    val girada = giro % 180 != 0
    EscenarioDirecto(proporcion = if (girada) 3f / 4f else 4f / 3f, fraccionAlto = 0.5f, modifier = modifier, llenar = llenar) { anchoHueco, altoHueco ->
        // El descodificador pinta 4:3 apaisado; si viene girada, la vista se hace del tamaño del hueco tumbado y se gira.
        val ancho = if (girada) altoHueco else anchoHueco
        val alto = if (girada) anchoHueco else altoHueco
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
                        override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
                    }
                }
            },
        )
    }
}
