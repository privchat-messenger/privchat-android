package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import es.secureaudit.p2pmsg.mapa.AjustesMapas
import es.secureaudit.p2pmsg.mapa.GestorMapas
import es.secureaudit.p2pmsg.mapa.ImportarMapa
import es.secureaudit.p2pmsg.mapa.PlantillaTeselas
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.MapasApp
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Ajustes → Mapas (docs/diseno-lugar-en-mapa.md §7, §9.4): los paquetes
 * importados y los mapas en línea por Tor. Va en su propio fichero y en un
 * diálogo de pantalla entera que se abre desde el grupo «Mapas» de Ajustes,
 * sin tocar `ReadyApp` (al límite de tamaño de método).
 */

/** Una tarjeta de la pantalla de Mapas: la misma forma que las de «Mi Buzón». */
@Composable
private fun TarjetaMapas(titulo: String, contenido: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
    ) {
        Text(titulo, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        contenido()
    }
}

private sealed interface PasoImportar {
    data class Aviso(val origen: ImportarMapa.Origen, val cerrar: () -> Unit, val original: Uri?) : PasoImportar
    data class Progreso(val hechas: Long, val total: Long) : PasoImportar
    data class Mensaje(val texto: String, val original: Uri?) : PasoImportar
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MapasAjustesPantalla(onDismiss: () -> Unit) {
    val g: GestorMapas = runCatching { AppServices.current()?.mapas }.getOrNull() ?: return onDismiss()
    val context = LocalContext.current
    val ambito = rememberCoroutineScope()
    val cambios by g.cambios.collectAsState()
    val ajustes = remember(cambios) { g.ajustes() }
    val importados = remember(cambios) { g.importados() }
    var estadoCache by remember { mutableStateOf(g.estadoCache()) }
    var plantilla by remember { mutableStateOf(ajustes.plantilla) }
    var error by remember { mutableStateOf<String?>(null) }
    var avisoPublico by remember { mutableStateOf(false) }
    var paso by remember { mutableStateOf<PasoImportar?>(null) }
    var borrando by remember { mutableStateOf<es.secureaudit.p2pmsg.mapa.IndiceMapas.Fuente?>(null) }
    val cancelar = remember { AtomicBoolean(false) }

    val txtHttp = stringResource(R.string.mapas_servidor_http_rechazado)
    val txtMarcadores = stringResource(R.string.mapas_servidor_plantilla_invalida)
    val txtParam = stringResource(R.string.mapas_servidor_sin_parametros)
    val txtSub = stringResource(R.string.mapas_servidor_subdominios)
    val txtGuardado = stringResource(R.string.mapas_servidor_guardado)
    val txtInvalido = stringResource(R.string.mapas_importar_invalido)
    val txtVectorial = stringResource(R.string.mapas_importar_vectorial)
    val txtGrande = stringResource(R.string.mapas_importar_grande)
    val txtEspacio = stringResource(R.string.mapas_importar_sin_espacio)

    fun motivoTexto(m: ImportarMapa.Motivo): String = when (m) {
        ImportarMapa.Motivo.VECTORIAL -> txtVectorial
        ImportarMapa.Motivo.DEMASIADO_GRANDE -> txtGrande
        ImportarMapa.Motivo.SIN_ESPACIO -> txtEspacio
        else -> txtInvalido
    }

    fun preparar(abrir: () -> Pair<ImportarMapa.Origen, () -> Unit>, original: Uri?) {
        ambito.launch {
            val r = withContext(Dispatchers.IO) { runCatching { abrir() } }
            paso = r.fold(
                onSuccess = { (o, c) -> PasoImportar.Aviso(o, c, original) },
                onFailure = { e ->
                    android.util.Log.w("Mapas", "Importar: ${e.javaClass.simpleName} ${(e as? ImportarMapa.Invalido)?.motivo ?: ""}")
                    PasoImportar.Mensaje((e as? ImportarMapa.Invalido)?.motivo?.let(::motivoTexto) ?: txtInvalido, null) },
            )
        }
    }

    val elegirFichero = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) preparar({
            val a = MapasApp.abrirMbtiles(context, uri)
            try {
                ImportarMapa.mbtiles(a.almacen, MapasApp.nombreDe(context, uri)) to { a.close() }
            } catch (e: Throwable) {
                a.close(); throw e
            }
        }, uri)
    }
    val elegirCarpeta = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) preparar({ ImportarMapa.carpeta(MapasApp.carpeta(context, uri)) to {} }, null)
    }

    // Con la misma forma que «Mi Buzón» y «Malla» (pedido del usuario, 25-10-2026):
    // pantalla entera sobre el fondo, «Cerrar» arriba, el icono en su círculo,
    // el título y lo que es, y debajo las tarjetas.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.en_persona_cerrar)) }
                }
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = if (ajustes.enLinea || importados.isNotEmpty()) 0.26f else 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_lugar), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(stringResource(R.string.mapas_titulo), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.mapas_ajustes_resumen),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))

                    // ---- Importados ----
                    TarjetaMapas(stringResource(R.string.mapas_importados)) {
                        if (importados.isEmpty()) {
                            Text(stringResource(R.string.mapas_ninguno), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        for (f in importados) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.mapas_fila, f.nombre, f.minzoom, f.maxzoom, f.teselas.toInt(), tamanoLegible(f.bytes)) +
                                        (f.atribucion?.let { " · $it" } ?: ""),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { borrando = f }) { Text(stringResource(R.string.mapas_borrar)) }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(R.string.mapas_importar_formatos), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { elegirFichero.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.mapas_importar) + " (MBTiles)") }
                            OutlinedButton(onClick = { elegirCarpeta.launch(null) }) { Text(stringResource(R.string.mapas_importar) + " (z/x/y)") }
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    // ---- En línea por Tor ----
                    TarjetaMapas(stringResource(R.string.mapas_en_linea)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(if (ajustes.enLinea) R.string.enabled else R.string.disabled),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (ajustes.enLinea) colorVerificado else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            val etiquetaInterruptor = stringResource(R.string.mapas_en_linea)
                            Switch(
                                // Con nombre para el lector de pantalla (§12, accesibilidad).
                                modifier = Modifier.semantics { contentDescription = etiquetaInterruptor },
                                checked = ajustes.enLinea,
                                enabled = g.plantillaValida() != null || ajustes.enLinea,
                                onCheckedChange = { on ->
                                    if (on) {
                                        val p = g.plantillaValida()
                                        if (p != null && !p.esOnion && !g.avisoPublicoVisto) avisoPublico = true else g.ponerEnLinea(true)
                                    } else g.ponerEnLinea(false)
                                },
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = plantilla,
                            onValueChange = { plantilla = it.trim(); error = null },
                            label = { Text(stringResource(R.string.mapas_servidor)) },
                            placeholder = { Text(stringResource(R.string.mapas_servidor_pista), fontFamily = FontFamily.Monospace) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        TextButton(onClick = {
                            val r = g.guardarPlantilla(plantilla)
                            error = when (r) {
                                is PlantillaTeselas.Resultado.Valida -> txtGuardado
                                is PlantillaTeselas.Resultado.Invalida -> when (r.motivo) {
                                    PlantillaTeselas.Motivo.VACIA -> txtGuardado
                                    PlantillaTeselas.Motivo.HTTP_CLARO -> txtHttp
                                    PlantillaTeselas.Motivo.PARAMETROS, PlantillaTeselas.Motivo.USUARIO -> txtParam
                                    PlantillaTeselas.Motivo.SUBDOMINIOS -> txtSub
                                    else -> txtMarcadores
                                }
                            }
                            estadoCache = g.estadoCache()
                        }) { Text(stringResource(R.string.mapas_servidor_guardar)) }
                        Text(stringResource(R.string.mapas_servidor_nota), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.mapas_servidor_user_agent, g.userAgent), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(12.dp))

                    // ---- Caché ----
                    TarjetaMapas(stringResource(R.string.mapas_cache)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (mb in AjustesMapas.TOPES_MB) {
                                FilterChip(selected = ajustes.topeMb == mb, onClick = { g.ponerTope(mb); estadoCache = g.estadoCache() }, label = { Text("$mb MB") })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.mapas_cache_estado, estadoCache.first.toInt(), tamanoLegible(estadoCache.second)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            TextButton(onClick = { ambito.launch { withContext(Dispatchers.IO) { g.borrarCacheEnLinea() }; estadoCache = g.estadoCache(); error = null } }) {
                                Text(stringResource(R.string.mapas_cache_borrar))
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    if (avisoPublico) AlertDialog(
        onDismissRequest = { avisoPublico = false },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.mapas_aviso_publico_titulo)) },
        text = { Text(stringResource(R.string.mapas_servidor_nota)) },
        confirmButton = { TextButton(onClick = { avisoPublico = false; g.avisoPublicoVisto = true; g.ponerEnLinea(true) }) { Text(stringResource(R.string.mapas_aviso_entendido)) } },
        dismissButton = { TextButton(onClick = { avisoPublico = false }) { Text(stringResource(R.string.cancel)) } },
    )

    borrando?.let { f ->
        AlertDialog(
            onDismissRequest = { borrando = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            text = { Text(stringResource(R.string.mapas_borrar_confirmar, f.nombre)) },
            confirmButton = { TextButton(onClick = { borrando = null; ambito.launch { withContext(Dispatchers.IO) { g.borrarFuente(f.id) } } }) { Text(stringResource(R.string.mapas_borrar)) } },
            dismissButton = { TextButton(onClick = { borrando = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    val txtImportado = stringResource(R.string.mapas_importado)
    when (val p = paso) {
        is PasoImportar.Aviso -> AlertDialog(
            onDismissRequest = {},
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(p.origen.nombre) },
            text = { Text(stringResource(R.string.mapas_importar_aviso, p.origen.recuento.first.toInt(), tamanoLegible(p.origen.recuento.second))) },
            confirmButton = {
                TextButton(onClick = {
                    cancelar.set(false)
                    paso = PasoImportar.Progreso(0, p.origen.recuento.first)
                    ambito.launch {
                        val r = withContext(Dispatchers.IO) {
                            try {
                                g.importar(p.origen, progreso = { h, t -> ambito.launch { paso = PasoImportar.Progreso(h, t) } }, cancelado = { cancelar.get() })
                            } finally {
                                p.cerrar()
                            }
                        }
                        paso = when (r) {
                            is GestorMapas.ResultadoImportacion.Hecha -> PasoImportar.Mensaje(String.format(txtImportado, r.teselas.toInt(), r.descartadas.toInt()), p.original)
                            is GestorMapas.ResultadoImportacion.Rechazada -> PasoImportar.Mensaje(motivoTexto(r.motivo), null)
                            GestorMapas.ResultadoImportacion.Cancelada -> null
                        }
                    }
                }) { Text(stringResource(R.string.mapas_importar_continuar)) }
            },
            dismissButton = { TextButton(onClick = { p.cerrar(); paso = null }) { Text(stringResource(R.string.cancel)) } },
        )
        is PasoImportar.Progreso -> AlertDialog(
            onDismissRequest = {},
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            text = {
                Column {
                    Text(stringResource(R.string.mapas_importando, p.hechas.toInt(), p.total.toInt()))
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { if (p.total == 0L) 0f else p.hechas.toFloat() / p.total }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = { cancelar.set(true) }) { Text(stringResource(R.string.cancel)) } },
        )
        is PasoImportar.Mensaje -> AlertDialog(
            onDismissRequest = { paso = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            text = {
                Column {
                    Text(p.texto)
                    if (p.original != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.mapas_importar_borrar_original), fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.mapas_importar_borrar_original_ssd),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                if (p.original != null) {
                    TextButton(onClick = { MapasApp.borrarOriginal(context, p.original); paso = null }) { Text(stringResource(R.string.mapas_borrar)) }
                } else {
                    TextButton(onClick = { paso = null }) { Text(stringResource(R.string.close)) }
                }
            },
            dismissButton = { if (p.original != null) TextButton(onClick = { paso = null }) { Text(stringResource(R.string.close)) } },
        )
        null -> {}
    }
}
