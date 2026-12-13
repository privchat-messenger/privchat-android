package es.secureaudit.privchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import es.secureaudit.privchat.R
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions

/**
 * Pantalla de desbloqueo.
 *
 * No hay contador de intentos ni bloqueo temporal a propósito: no servirían de
 * nada. Quien pueda atacar el PIN por fuerza bruta lo hará contra una copia del
 * fichero, no contra esta pantalla, y ahí lo que le frena es Argon2id más el
 * secreto no exportable del Keystore.
 */
@Composable
fun PinScreen(
    wrongPin: Boolean,
    busy: Boolean,
    onUnlock: (String) -> Unit,
    /**
     * Intentos que quedan antes de que se borre todo, o null si el borrado por
     * intentos esta apagado (que es lo normal).
     *
     * Se enseña porque una funcion que destruye la identidad **no puede
     * sorprender a nadie**. Quien la encendio hace meses tiene que ver la
     * cuenta atras antes del ultimo intento, no despues.
     */
    intentosRestantes: Int? = null,
    /**
     * «No recuerdo el PIN: empezar de cero» (09-10-2026). Sin el PIN no hay
     * entrada, pero tampoco puede haber encierro: la salida es la misma que
     * la del PIN de pánico, pedida y confirmada. Null = sin botón.
     */
    onEmpezarDeCero: (() -> Unit)? = null,
) {
    var pin by remember { mutableStateOf("") }
    var confirmando by remember { mutableStateOf(false) }

    if (confirmando) {
        AlertDialog(
            onDismissRequest = { confirmando = false },
            title = { Text(stringResource(R.string.empezar_cero_titulo)) },
            text = { Text(stringResource(R.string.empezar_cero_texto)) },
            confirmButton = {
                TextButton(onClick = { confirmando = false; onEmpezarDeCero?.invoke() }) {
                    Text(stringResource(R.string.empezar_cero_confirmar), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmando = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.pin_enter),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(24.dp))

            OutlinedTextField(
                value = pin,
                onValueChange = { pin = it },
                label = { Text("PIN") },
                singleLine = true,
                enabled = !busy,
                isError = wrongPin,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )

            if (wrongPin) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.pin_wrong),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (intentosRestantes != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.pin_attempts_left, intentosRestantes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(20.dp))

            if (busy) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.pin_deriving),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Button(
                    onClick = { onUnlock(pin) },
                    enabled = pin.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.pin_unlock)) }
                if (onEmpezarDeCero != null) {
                    Spacer(Modifier.height(16.dp))
                    TextButton(onClick = { confirmando = true }) { Text(stringResource(R.string.pin_olvide)) }
                }
            }
        }
    }
}

/**
 * Pide el PIN actual para quitarlo.
 *
 * Quitar el PIN no necesita descifrar nada —la app ya esta abierta— asi que
 * sin este paso bastaba con coger el movil desbloqueado para dejar la base, la
 * identidad y los adjuntos sin proteger, sin conocer el PIN.
 */
@Composable
fun ConfirmRemovePinDialog(
    error: String?,
    comprobando: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.pin_remove_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.pin_remove_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Sin PIN no hay secuencia que teclear en la calculadora: el
                // disfraz se va con él (docs/diseno-calculadora.md §6.5).
                if (es.secureaudit.privchat.disfraz.Disfraz.puestoUi.value) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.disfraz_se_quita_con_pin),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.pin_current)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = error != null,
                )
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(pin) },
                enabled = pin.isNotEmpty() && !comprobando,
            ) {
                Text(
                    if (comprobando) {
                        stringResource(R.string.pin_checking)
                    } else {
                        stringResource(R.string.pin_remove)
                    },
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Pide el PIN antes de una acción que **debilita** la protección: apagar el
 * bloqueo de la app, apagar el borrado por intentos, quitar o cambiar el PIN
 * de pánico. El principio es que nada que baje la seguridad se pueda hacer con
 * el móvil desbloqueado en manos ajenas sin conocer el PIN — activar defensas
 * no lo necesita, retirarlas sí.
 *
 * @param mensaje qué se va a hacer, para que el usuario sepa qué confirma.
 * @param error null, o el motivo del último intento (PIN incorrecto).
 * @param comprobando true mientras se valida (Argon2id tarda medio segundo).
 */
@Composable
fun ConfirmarConPinDialog(
    mensaje: String,
    error: String?,
    comprobando: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.confirm_pin_title)) },
        text = {
            Column {
                Text(mensaje, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.pin_current)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = error != null,
                )
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(pin) },
                enabled = pin.isNotEmpty() && !comprobando,
            ) {
                Text(if (comprobando) stringResource(R.string.pin_checking) else stringResource(R.string.confirm_pin_ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Diálogo para activar el PIN: se pide dos veces para no quedarse fuera. */
@Composable
fun SetPinDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var acknowledged by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val mismatch = repeat.isNotEmpty() && pin != repeat
    // Fallo 124: el dialogo NO se cierra al confirmar. Mientras se pone el
    // PIN enseña «Poniendo el PIN…» con su avance y bloquea los botones;
    // se cierra solo cuando la operacion termina (bien o mal: el error lo
    // pinta la barra de quien lanzo la accion).
    val enCurso by es.secureaudit.p2pmsg.storage.OperacionDeClaves.estado.collectAsState()
    var lanzado by remember { mutableStateOf(false) }
    LaunchedEffect(enCurso) {
        if (lanzado && enCurso == null) onDismiss()
    }

    // El aviso va antes de que el usuario elija nada: si lo pusieramos junto a
    // los campos, la mitad de la gente ya estaria tecleando sin leerlo.
    if (!acknowledged) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.pin_before_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.pin_before_no_recovery),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.pin_before_only_way_out),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.pin_before_write_it_down),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { acknowledged = true }) {
                    Text(stringResource(R.string.pin_understood))
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            },
        )
        return
    }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = { if (!lanzado) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.pin_set_title)) },
        text = {
            Column {
                if (lanzado) {
                    ProgresoDeClaves(enCurso, R.string.claves_poniendo)
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    stringResource(R.string.pin_set_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pin,
                    // Solo cifras (2.23.0): los diálogos que lo confirman
                    // (quitarlo, apagar defensas) ya filtraban cifras, así que un
                    // PIN con letras no se habría podido confirmar nunca, y la
                    // calculadora del disfraz tampoco podría teclearlo (D.2).
                    onValueChange = { pin = it.filter(Char::isDigit) },
                    label = { Text("PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = repeat,
                    onValueChange = { repeat = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.pin_repeat)) },
                    singleLine = true,
                    isError = mismatch,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mismatch) {
                    Text(
                        stringResource(R.string.pin_mismatch),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                onClick = {
                    lanzado = true
                    onConfirm(pin)
                },
                enabled = !lanzado && pin.length >= 4 && pin == repeat,
            ) { Text(stringResource(R.string.pin_enable)) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss, enabled = !lanzado) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * «Poniendo el PIN… No cierres PrivChat.» con el indicador y «n de N»
 * (fallo 124, §1.5.c): lo mismo en el dialogo y en la tarjeta de Ajustes.
 */
@Composable
fun ProgresoDeClaves(enCurso: es.secureaudit.p2pmsg.storage.OperacionDeClaves.EnCurso?, texto: Int) {
    Column {
        Text(stringResource(texto), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        if (enCurso != null && enCurso.total > 0) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { enCurso.hechos.toFloat() / enCurso.total },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.claves_progreso, enCurso.hechos, enCurso.total),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (enCurso?.nota?.startsWith("transferencias:") == true) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.claves_esperando_transferencia),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Configura el PIN de pánico: el que borra todo en vez de abrir.
 *
 * @param error mensaje a mostrar (p. ej. "no puede ser igual al PIN normal"),
 *   que quien llama pone tras validar; null si no hay error.
 * @param busy true mientras se valida/guarda (Argon2id tarda medio segundo).
 */
@Composable
fun SetPanicPinDialog(
    error: String?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val mismatch = repeat.isNotEmpty() && pin != repeat

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.panic_pin_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.panic_pin_explain),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.panic_pin_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = repeat,
                    onValueChange = { repeat = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.pin_repeat)) },
                    singleLine = true,
                    isError = mismatch,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mismatch) {
                    Text(
                        stringResource(R.string.pin_mismatch),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (error != null) {
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (busy) {
                CircularProgressIndicator(Modifier.height(24.dp))
            } else {
                TextButton(
                    onClick = { onConfirm(pin) },
                    enabled = pin.length >= 4 && pin == repeat,
                ) { Text(stringResource(R.string.pin_enable)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
