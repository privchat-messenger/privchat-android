package es.secureaudit.privchat.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.R
import es.secureaudit.privchat.agenda.Entrada
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.diario.ExportarDiario
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Los cuadernos de Mis notas (docs/diseno-diario-notas.md §8.2): cualquier
 * nota puede llevar una de las cuatro etiquetas de la agenda, con sus mismos
 * nombres y colores. Lo que el menú de una nota y su burbuja necesitan, sin
 * pasarlo de mano en mano; null fuera de Mis notas.
 */
@Stable
internal class CuadernosDeNotas {
    /** Los nombres que la persona les puso en la agenda (vacío = el de fábrica). */
    var nombres: List<String> by mutableStateOf(emptyList())

    /** «Cuaderno» en el menú de la nota. */
    var alElegir: (MessageUi) -> Unit = {}
}

internal val LocalCuadernos = compositionLocalOf<CuadernosDeNotas?> { null }

/** El punto de color y el nombre del cuaderno, en el pie de la burbuja. */
@Composable
internal fun MarcaDeCuaderno(etiqueta: Int, modifier: Modifier = Modifier) {
    val cuadernos = LocalCuadernos.current ?: return
    if (etiqueta !in 1..COLORES_ETIQUETA.size) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(COLORES_ETIQUETA[etiqueta - 1]))
        Spacer(Modifier.width(4.dp))
        Text(
            nombreDeEtiqueta(etiqueta, cuadernos.nombres),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** El filtro por cuaderno, bajo las pestañas de Notas y de Diario. 0 = todas. */
@Composable
internal fun FiltroDeCuadernos(actual: Int, nombres: List<String>, alCambiar: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(selected = actual == 0, onClick = { alCambiar(0) }, label = { Text(stringResource(R.string.cuaderno_todas)) })
        for (i in 1..Entrada.ETIQUETAS) {
            FilterChip(
                selected = actual == i,
                onClick = { alCambiar(if (actual == i) 0 else i) },
                leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(COLORES_ETIQUETA[i - 1])) },
                label = { Text(nombreDeEtiqueta(i, nombres), maxLines = 1) },
            )
        }
    }
}

/** «Cuaderno»: en cuál va la nota, o en ninguno. */
@Composable
internal fun DialogoCuaderno(actual: Int, nombres: List<String>, onElegir: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cuaderno_titulo)) },
        text = {
            Column {
                for (i in 0..Entrada.ETIQUETAS) {
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.RadioButton) { onElegir(i); onDismiss() }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = actual == i, onClick = null, modifier = Modifier.padding(8.dp))
                        if (i > 0) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(COLORES_ETIQUETA[i - 1]))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (i == 0) stringResource(R.string.cuaderno_ninguno) else nombreDeEtiqueta(i, nombres))
                    }
                }
                Text(
                    stringResource(R.string.cuaderno_nota),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Escribe Mis notas, sin cifrar, en el documento que se le da. Bloquea: fuera del hilo de la interfaz. */
internal typealias ExportadorDeNotas = (destino: Uri, textos: ExportarDiario.Textos, avance: (Int, Int) -> Unit) -> ExportarDiario.Resultado

/**
 * «Exportar para leer» (docs/diseno-diario-notas.md §8.3), en los ajustes del
 * diario: un `.zip` sin cifrar con un texto por mes y los adjuntos. Antes de
 * nada, el aviso con todas las letras. [exportar] null = no disponible (con el
 * disfraz puesto).
 */
@Composable
internal fun FilaExportarNotas(exportar: ExportadorDeNotas?, nombres: List<String>) {
    // 0 nada · 1 el aviso · 2 exportando · 3 hecho · 4 fallo
    var paso by remember { mutableStateOf(0) }
    var avance by remember { mutableStateOf(0 to 0) }
    var resultado by remember { mutableStateOf<ExportarDiario.Resultado?>(null) }
    var trabajo by remember { mutableStateOf<Job?>(null) }
    val ambito = rememberCoroutineScope()
    val contexto = LocalContext.current.applicationContext
    val titulo = stringResource(R.string.exportar_titulo)
    val textos = ExportarDiario.Textos(
        titulo = stringResource(R.string.notas_titulo),
        adjunto = stringResource(R.string.exportar_adjunto),
        noDisponible = stringResource(R.string.exportar_no_disponible),
        cuaderno = stringResource(R.string.cuaderno_titulo),
        animo = stringResource(R.string.exportar_animo),
        transcripcion = stringResource(R.string.exportar_transcripcion),
        fecha = stringResource(R.string.exportar_fecha),
        cuadernos = (1..Entrada.ETIQUETAS).map { nombreDeEtiqueta(it, nombres) },
    )
    // CreateDocument: la persona elige dónde se guarda. La app no escribe en ningún sitio por su cuenta.
    val guardar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { destino: Uri? ->
        val hacer = exportar
        if (destino == null || hacer == null) return@rememberLauncherForActivityResult
        avance = 0 to 0
        paso = 2
        trabajo = ambito.launch(Dispatchers.IO) {
            // A medias no vale para nada, y va sin cifrar: fuera.
            fun quitar() = runCatching { DocumentsContract.deleteDocument(contexto.contentResolver, destino) }
            try {
                resultado = hacer(destino, textos) { hechas, total ->
                    if (!isActive) throw ExportarDiario.Cancelado()
                    avance = hechas to total
                }
                paso = 3
            } catch (_: ExportarDiario.Cancelado) {
                quitar()
                paso = 0
            } catch (e: Exception) {
                quitar()
                paso = if (isActive) 4 else 0
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(titulo, style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(if (exportar == null) R.string.diario_no_disponible else R.string.exportar_nota),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(enabled = exportar != null && paso == 0, onClick = { paso = 1 }) { Text(stringResource(R.string.exportar_boton)) }
    }
    if (exportar == null) return
    when (paso) {
        1 -> AlertDialog(
            onDismissRequest = { paso = 0 },
            title = { Text(titulo) },
            text = { Text(stringResource(R.string.exportar_aviso)) },
            dismissButton = { TextButton(onClick = { paso = 0 }) { Text(stringResource(R.string.cancel)) } },
            confirmButton = {
                TextButton(onClick = {
                    paso = 0
                    guardar.launch(ExportarDiario.nombreZip(FormatoAgenda.ahora(), ((System.currentTimeMillis() / 1000) % 60).toInt()))
                }) { Text(stringResource(R.string.exportar_aviso_si), color = MaterialTheme.colorScheme.error) }
            },
        )
        2 -> AlertDialog(
            onDismissRequest = {},
            title = { Text(titulo) },
            text = {
                Column {
                    Text(stringResource(R.string.exportar_progreso, avance.first, avance.second))
                    Spacer(Modifier.size(12.dp))
                    if (avance.second > 0) {
                        LinearProgressIndicator(progress = { avance.first.toFloat() / avance.second }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = { TextButton(onClick = { trabajo?.cancel() }) { Text(stringResource(R.string.cancel)) } },
        )
        3, 4 -> AlertDialog(
            onDismissRequest = { paso = 0 },
            title = { Text(titulo) },
            text = {
                val r = resultado
                if (paso == 4 || r == null) {
                    Text(stringResource(R.string.exportar_fallo))
                } else {
                    Column {
                        Text(stringResource(R.string.exportar_hecho, r.notas, r.adjuntos))
                        if (r.adjuntosPerdidos > 0) {
                            Text(stringResource(R.string.exportar_perdidos, r.adjuntosPerdidos), modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { paso = 0 }) { Text(stringResource(R.string.diario_listo)) } },
        )
    }
}
