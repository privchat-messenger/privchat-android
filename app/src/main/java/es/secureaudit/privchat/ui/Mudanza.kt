package es.secureaudit.privchat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import es.secureaudit.p2pmsg.storage.Mudanza
import es.secureaudit.privchat.R

/**
 * Los dos diálogos de la mudanza (docs/diseno-mudanza-identidad.md §4).
 *
 * El orden de lo que se enseña no es casual: primero lo que hay que saber
 * —que la frase no se recupera, que los adjuntos no viajan, que no se pueden
 * usar dos teléfonos a la vez— y solo después los campos. Quien lee esto
 * está a punto de mover lo único que no tiene copia.
 */

/** Pide el PIN, la frase de paso dos veces y si van las conversaciones. */
@Composable
fun ExportarMudanzaDialog(
    onCerrar: () -> Unit,
    onExportar: (pin: String, frase: String, conMensajes: Boolean) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var frase by remember { mutableStateOf("") }
    var repetida by remember { mutableStateOf("") }
    var conMensajes by remember { mutableStateOf(true) }

    val corta = frase.length < Mudanza.MIN_FRASE
    val distintas = frase.isNotEmpty() && repetida.isNotEmpty() && frase != repetida
    val listo = pin.isNotEmpty() && !corta && frase == repetida

    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.mudanza_titulo)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.mudanza_frase_aviso),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.mudanza_pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = frase,
                    onValueChange = { frase = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.mudanza_frase_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    isError = frase.isNotEmpty() && corta,
                )
                if (frase.isNotEmpty() && corta) {
                    Text(
                        stringResource(R.string.mudanza_frase_corta, Mudanza.MIN_FRASE),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = repetida,
                    onValueChange = { repetida = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.mudanza_frase_repetir)) },
                    visualTransformation = PasswordVisualTransformation(),
                    isError = distintas,
                )
                if (distintas) {
                    Text(
                        stringResource(R.string.mudanza_frases_no_coinciden),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = conMensajes, onCheckedChange = { conMensajes = it })
                    Text(
                        stringResource(R.string.mudanza_incluir_mensajes),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    stringResource(R.string.mudanza_sin_adjuntos),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Los mapas no viajan, como los adjuntos (docs/diseno-lugar-en-mapa.md §7.3).
                Text(
                    stringResource(R.string.mudanza_sin_mapas),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Desde la 2.4 el material de clave es v3 y una version
                // anterior lo rechaza a proposito (DatabaseKey): mas vale
                // decirlo aqui, antes de hacer el fichero, que dejar que el
                // otro telefono falle sin saber por que.
                Text(
                    stringResource(R.string.mudanza_version_destino),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = listo, onClick = { onExportar(pin, frase, conMensajes) }) {
                Text(stringResource(R.string.mudanza_exportar))
            }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Pide la frase y el PIN de origen. El resumen de lo que hay dentro llega de
 * fuera ([resumen]) porque para verlo hay que abrir el fichero, y eso es IO.
 */
@Composable
fun ImportarMudanzaDialog(
    resumen: String?,
    error: String?,
    trabajando: Boolean,
    onCerrar: () -> Unit,
    onElegirFichero: () -> Unit,
    onMirar: (frase: String) -> Unit,
    onImportar: (frase: String, pin: String) -> Unit,
    ficheroElegido: Boolean,
) {
    var frase by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!trabajando) onCerrar() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.mudanza_importar_titulo)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.mudanza_importar_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = onElegirFichero, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.mudanza_importar_elegir))
                }
                if (ficheroElegido) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = frase,
                        onValueChange = { frase = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.mudanza_frase_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
                // El resumen aparece cuando la frase ya ha abierto el sobre:
                // es lo que permite decir «esto es lo que vas a traer» antes
                // de escribir nada en este telefono.
                if (resumen != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(resumen, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.mudanza_pin_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    )
                }
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (trabajando) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.mudanza_importando),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            when {
                resumen != null -> TextButton(
                    enabled = !trabajando && pin.isNotEmpty(),
                    onClick = { onImportar(frase, pin) },
                ) { Text(stringResource(R.string.mudanza_importar_confirmar)) }
                ficheroElegido -> TextButton(
                    enabled = !trabajando && frase.length >= Mudanza.MIN_FRASE,
                    onClick = { onMirar(frase) },
                ) { Text(stringResource(R.string.transferencia_continuar)) }
                else -> {}
            }
        },
        dismissButton = {
            TextButton(enabled = !trabajando, onClick = onCerrar) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
