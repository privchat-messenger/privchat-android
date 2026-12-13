package es.secureaudit.privchat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import es.secureaudit.p2pmsg.traduccion.GestorModelos
import es.secureaudit.p2pmsg.traduccion.ModelosConocidos
import es.secureaudit.p2pmsg.traduccion.ServicioTraduccion
import es.secureaudit.privchat.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ajustes → «Idioma y traducción» (docs/diseno-traduccion-chats.md §7.1): en
 * qué idioma se lee, si los chats nuevos se traducen solos, si se enseña el
 * original, los idiomas descargados y la nota honesta de qué ve quien los
 * sirve (§7.6).
 *
 * Donde no hay motor, la tarjeta dice «No disponible», apagada y sin motivos.
 * «Voz para notas de voz» no está: es de la fase 2.
 */
@Composable
internal fun AjustesTraduccion(servicio: ServicioTraduccion?) {
    if (servicio == null || !servicio.disponible) {
        val apagado = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        Card {
            Text(stringResource(R.string.traduccion_titulo), style = MaterialTheme.typography.bodyMedium, color = apagado)
            Text(stringResource(R.string.traduccion_no_disponible), style = MaterialTheme.typography.bodySmall, color = apagado)
        }
        return
    }
    val idiomaApp = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    remember(servicio, idiomaApp) { servicio.seguirIdiomaDeLaApp(idiomaApp); idiomaApp }
    // Mientras se mira esta pantalla, «solo con Wi-Fi» se cumple también si la red cambia.
    VigilarWifi(servicio)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ajustes by servicio.ajustes.collectAsState()
    val estados by servicio.modelos.estados.collectAsState()
    var eligiendoIdioma by remember { mutableStateOf(false) }
    var borrandoTodos by remember { mutableStateOf(false) }
    var viendoNota by remember { mutableStateOf(false) }
    // Los ajustes van a la base cifrada: fuera del hilo de pintar.
    fun cambiar(f: (ServicioTraduccion.Ajustes) -> ServicioTraduccion.Ajustes) {
        scope.launch(Dispatchers.IO) { runCatching { servicio.cambiar(f) } }
    }

    Card {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { eligiendoIdioma = true }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.traduccion_leer_en), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                nombreIdioma(ajustes.leerEn).replaceFirstChar { it.titlecase() },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.traduccion_automatica), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = ajustes.automatica, onCheckedChange = { v -> cambiar { it.copy(automatica = v) } })
        }
        Text(
            stringResource(R.string.traduccion_automatica_nota),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.traduccion_mostrar_original), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = ajustes.mostrarOriginal, onCheckedChange = { v -> cambiar { it.copy(mostrarOriginal = v) } })
        }
    }
    Spacer(Modifier.height(12.dp))
    Card {
        Text(stringResource(R.string.traduccion_idiomas_descargados), style = MaterialTheme.typography.bodyMedium)
        // El inglés no sale en la lista: va dentro de cada idioma. Se dice, para que no parezca que falta.
        Text(
            stringResource(R.string.traduccion_ingles_sin_descarga),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        // El inglés no se descarga aparte: va dentro de cada idioma (es el puente entre ellos).
        val descargables = servicio.idiomas.filter { it != ModelosConocidos.PIVOTE }
        descargables.forEachIndexed { n, idioma ->
            if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val estado = estados[ModelosConocidos.idTexto(idioma)] ?: GestorModelos.Estado.Ausente
            FilaIdioma(
                nombre = nombreIdioma(idioma).replaceFirstChar { it.titlecase() },
                estado = estado,
                esperaWifi = idioma in DescargasEnEspera.idiomas,
                onDescargar = { conDatos -> pedirDescarga(context, servicio, listOf(idioma), conDatos) },
                onCancelar = { cancelarDescarga(servicio, idioma) },
                onBorrar = {
                    DescargasEnEspera.idiomas.remove(idioma)
                    scope.launch { withContext(Dispatchers.IO) { runCatching { servicio.borrarIdioma(idioma) } } }
                },
            )
        }
        // El paquete de voz (§9): uno para todos los idiomas, para transcribir notas de voz.
        if (servicio.vozDisponible) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            FilaIdioma(
                nombre = stringResource(R.string.voz_paquete),
                estado = estados[ModelosConocidos.ID_VOZ] ?: GestorModelos.Estado.Ausente,
                esperaWifi = DescargasEnEspera.voz,
                onDescargar = { conDatos -> pedirDescargaVoz(context, servicio, conDatos) },
                onCancelar = { cancelarDescargaVoz(servicio) },
                onBorrar = {
                    DescargasEnEspera.voz = false
                    scope.launch { withContext(Dispatchers.IO) { runCatching { servicio.borrarVoz() } } }
                },
                mib = ServicioTraduccion.MIB_VOZ,
            )
        }
        // La voz sintética (F3, §4.3): para escuchar la traducción de una nota de voz.
        if (servicio.hablaConPaquete) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            FilaIdioma(
                nombre = stringResource(R.string.habla_paquete),
                estado = estados[ModelosConocidos.ID_HABLA] ?: GestorModelos.Estado.Ausente,
                esperaWifi = DescargasEnEspera.habla,
                onDescargar = { conDatos -> pedirDescargaHabla(context, servicio, conDatos) },
                onCancelar = { cancelarDescargaHabla(servicio) },
                onBorrar = {
                    DescargasEnEspera.habla = false
                    scope.launch { withContext(Dispatchers.IO) { runCatching { servicio.borrarHabla() } } }
                },
                mib = ServicioTraduccion.MIB_HABLA,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.traduccion_solo_wifi), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = ajustes.soloWifi, onCheckedChange = { v -> cambiar { it.copy(soloWifi = v) } })
        }
        TextButton(
            onClick = { borrandoTodos = true },
            enabled = estados.values.any { it !is GestorModelos.Estado.Ausente },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        ) {
            Text(stringResource(R.string.traduccion_borrar_todos), color = MaterialTheme.colorScheme.error)
        }
    }
    Spacer(Modifier.height(12.dp))
    Card {
        Text(
            stringResource(R.string.traduccion_que_ve),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { viendoNota = true }.padding(vertical = 6.dp),
        )
    }

    if (eligiendoIdioma) {
        AlertDialog(
            onDismissRequest = { eligiendoIdioma = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.traduccion_leer_en)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (idioma in servicio.idiomas) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.RadioButton) {
                                    cambiar { it.copy(leerEn = idioma) }
                                    eligiendoIdioma = false
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = idioma == ajustes.leerEn, onClick = null, modifier = Modifier.padding(10.dp))
                            Text(nombreIdioma(idioma).replaceFirstChar { it.titlecase() }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { eligiendoIdioma = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (borrandoTodos) {
        AlertDialog(
            onDismissRequest = { borrandoTodos = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.traduccion_borrar_todos_titulo)) },
            text = { Text(stringResource(R.string.traduccion_borrar_todos_texto)) },
            confirmButton = {
                TextButton(onClick = {
                    borrandoTodos = false
                    DescargasEnEspera.idiomas.clear()
                    DescargasEnEspera.conDatos.clear()
                    DescargasEnEspera.voz = false
                    DescargasEnEspera.habla = false
                    scope.launch { withContext(Dispatchers.IO) { runCatching { servicio.borrarTodos() } } }
                }) { Text(stringResource(R.string.traduccion_borrar_todos), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { borrandoTodos = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (viendoNota) {
        AlertDialog(
            onDismissRequest = { viendoNota = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.traduccion_que_ve)) },
            text = { Text(stringResource(R.string.traduccion_nota_honesta), modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { viendoNota = false }) { Text(stringResource(R.string.close)) } },
        )
    }
}

/** Un idioma de la lista: su nombre, en qué está y lo que se puede hacer con él. */
@Composable
private fun FilaIdioma(
    nombre: String,
    estado: GestorModelos.Estado,
    esperaWifi: Boolean,
    onDescargar: (conDatos: Boolean) -> Unit,
    onCancelar: () -> Unit,
    onBorrar: () -> Unit,
    mib: Int = ServicioTraduccion.MIB_POR_IDIOMA,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(nombre, style = MaterialTheme.typography.bodyMedium)
            Text(
                when {
                    estado is GestorModelos.Estado.Listo -> stringResource(R.string.traduccion_idioma_listo, mib)
                    estado is GestorModelos.Estado.Bajando && estado.esperando -> stringResource(R.string.traduccion_sin_conexion)
                    estado is GestorModelos.Estado.Bajando ->
                        stringResource(R.string.traduccion_idioma_bajando, if (estado.total > 0) estado.hechos * 100 / estado.total else 0)
                    esperaWifi -> stringResource(R.string.traduccion_espera_wifi)
                    estado is GestorModelos.Estado.Fallo && estado.motivo == GestorModelos.Motivo.SIN_ESPACIO ->
                        stringResource(R.string.traduccion_idioma_sin_espacio)
                    estado is GestorModelos.Estado.Fallo -> stringResource(R.string.traduccion_idioma_fallo)
                    else -> stringResource(R.string.traduccion_idioma_ausente)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (estado is GestorModelos.Estado.Bajando && !estado.esperando && estado.total > 0) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(progress = { estado.hechos.toFloat() / estado.total }, modifier = Modifier.fillMaxWidth())
            }
        }
        Spacer(Modifier.width(8.dp))
        when {
            estado is GestorModelos.Estado.Listo ->
                TextButton(onClick = onBorrar) { Text(stringResource(R.string.traduccion_idioma_borrar), color = MaterialTheme.colorScheme.error) }
            estado is GestorModelos.Estado.Bajando -> TextButton(onClick = onCancelar) { Text(stringResource(R.string.cancel)) }
            esperaWifi -> Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { onDescargar(true) }) { Text(stringResource(R.string.traduccion_con_datos)) }
                TextButton(onClick = onCancelar) { Text(stringResource(R.string.cancel)) }
            }
            estado is GestorModelos.Estado.Fallo -> TextButton(onClick = { onDescargar(false) }) { Text(stringResource(R.string.envio_reintentar)) }
            else -> TextButton(onClick = { onDescargar(false) }) { Text(stringResource(R.string.traduccion_descargar)) }
        }
    }
}
