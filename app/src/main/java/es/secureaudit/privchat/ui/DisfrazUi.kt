package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.AppLock
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.disfraz.Calculadora
import es.secureaudit.privchat.disfraz.Disfraz
import es.secureaudit.privchat.disfraz.PuertaSecreta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ajustes → Seguridad → «Disfraz de calculadora» (docs/diseno-calculadora.md
 * §6.7 y §4.5). Junto al PIN y al PIN de pánico, como una opción de seguridad
 * más. Solo con PIN; ponerlo no debilita nada, quitarlo sí (pide el PIN, como
 * todo lo que baja una defensa).
 *
 * Se basta sola —comprueba el PIN con los servicios abiertos de
 * [AppServices]— para no añadir nada a `ReadyApp`, que está al límite de
 * tamaño de método.
 *
 * Desde la 2.24.0 (docs/diagnostico-fluidez-calculadora.md §2.2, §2.4 y
 * §7.10): al ponerlo sale el diálogo «Disfraz puesto», con «Probarlo ahora»
 * (el bloqueo en caliente de siempre, sin tocar el alias del lanzador) y
 * «Entendido»; y mientras está puesto la tarjeta dice cuántos intentos
 * fallidos lleva la calculadora y hasta qué hora deja de comprobar (P4).
 *
 * @param comprobarPin cómo se comprueba el PIN tecleado en la hoja; se
 *   sustituye en las pruebas de interfaz, que no tienen servicios abiertos.
 * @param onProbar «Probarlo ahora»: por defecto, [AppLock.bloquearYaDesdeLaInterfaz].
 */
@Composable
internal fun TarjetaDisfraz(
    pinEnabled: Boolean,
    panicPinEnabled: Boolean,
    screenSecurity: Boolean,
    onSetPanicPin: () -> Unit,
    onSetScreenSecurity: (Boolean) -> Unit,
    comprobarPin: (String) -> Boolean = { AppServices.current()?.checkPin(it) == true },
    onProbar: (Context) -> Unit = { AppLock.bloquearYaDesdeLaInterfaz(it) },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val puesto = Disfraz.puestoUi.value
    var activando by remember { mutableStateOf(false) }
    var reciénPuesto by remember { mutableStateOf(false) }
    var quitando by remember { mutableStateOf(false) }
    var errorQuitar by remember { mutableStateOf<String?>(null) }
    var comprobandoQuitar by remember { mutableStateOf(false) }
    val textoPinMal = stringResource(R.string.pin_wrong)

    Card {
        SectionLabel(stringResource(R.string.disfraz_titulo))
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(if (puesto && pinEnabled) R.string.enabled else R.string.disabled),
                style = MaterialTheme.typography.bodyMedium,
                color = if (puesto && pinEnabled) colorVerificado else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = puesto && pinEnabled,
                onCheckedChange = { encender -> if (encender) activando = true else quitando = true },
                enabled = pinEnabled,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(if (pinEnabled) R.string.disfraz_tarjeta else R.string.disfraz_necesita_pin),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (puesto && pinEnabled) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.disfraz_puesto_nota),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            EstadoDelRetardo(Disfraz.puerta(context))
        }
    }

    if (activando) {
        HojaDisfraz(
            panicPinEnabled = panicPinEnabled,
            screenSecurity = screenSecurity,
            onSetPanicPin = onSetPanicPin,
            onSetScreenSecurity = onSetScreenSecurity,
            comprobarPin = comprobarPin,
            onDismiss = { activando = false },
            onPuesto = {
                activando = false
                (context as? Activity)?.let { Disfraz.aplicarTarea(it) }
                reciénPuesto = true
            },
        )
    }

    if (reciénPuesto) {
        DialogoDisfrazPuesto(
            ofrecerProbar = ofreceProbarAhora(Disfraz.puerta(context)),
            onProbar = {
                reciénPuesto = false
                onProbar(context)
            },
            onEntendido = { reciénPuesto = false },
        )
    }

    if (quitando) {
        ConfirmarConPinDialog(
            mensaje = stringResource(R.string.disfraz_quitar_confirmar),
            error = errorQuitar,
            comprobando = comprobandoQuitar,
            onDismiss = {
                quitando = false
                errorQuitar = null
            },
            onConfirm = { tecleado ->
                comprobandoQuitar = true
                errorQuitar = null
                scope.launch {
                    val correcto = withContext(Dispatchers.IO) {
                        runCatching { comprobarPin(tecleado) }.getOrDefault(false)
                    }
                    if (correcto) {
                        withContext(Dispatchers.IO) { Disfraz.quitar(context) }
                        (context as? Activity)?.let { Disfraz.aplicarTarea(it) }
                        quitando = false
                    } else {
                        errorQuitar = textoPinMal
                    }
                    comprobandoQuitar = false
                }
            },
        )
    }
}

/**
 * «Probarlo ahora» solo cuando la puerta comprueba (§7.10 del diagnóstico):
 * con un retardo en marcha dejaría a la persona ante una calculadora muda
 * hasta una hora con la app que acababa de tener abierta. Como [Disfraz.poner]
 * pone la cuenta a cero, en la práctica se ofrece siempre; la condición vive
 * aquí para que una prueba la sostenga.
 */
internal fun ofreceProbarAhora(puerta: PuertaSecreta): Boolean = puerta.restanteMs() == 0L

/**
 * P4: la línea de estado de la tarjeta, solo visible dentro de la app (que
 * ya está abierta): cuántos intentos fallidos lleva la calculadora y, con
 * un retardo en marcha, hasta qué hora deja de comprobar. Es lo que le
 * habría explicado el silencio al usuario del fallo 124. Se vuelve a leer
 * cada medio minuto mientras la tarjeta esté a la vista.
 */
@Composable
private fun EstadoDelRetardo(puerta: PuertaSecreta) {
    val context = LocalContext.current
    var tic by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            tic++
        }
    }
    @Suppress("UNUSED_VARIABLE") val t = tic
    val fallos = puerta.fallos()
    val hasta = puerta.comprobaraDesdeParedMs()
    Text(
        text = stringResource(R.string.disfraz_estado_intentos, fallos),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (hasta > 0) {
        val hora = remember(hasta) {
            android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(hasta))
        }
        Text(
            text = stringResource(R.string.disfraz_estado_hasta, hora),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/**
 * La confirmación inmediata (§2.2 del diagnóstico): un diálogo, no una barra
 * que desaparece. Dice qué va a pasar y cuándo (el icono cambia al salir), y
 * ofrece ver el disfraz en el acto.
 */
@Composable
private fun DialogoDisfrazPuesto(ofrecerProbar: Boolean, onProbar: () -> Unit, onEntendido: () -> Unit) {
    AlertDialog(
        onDismissRequest = onEntendido,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.disfraz_puesto_titulo)) },
        text = {
            Column {
                Parrafo(stringResource(R.string.disfraz_puesto_como))
                Spacer(Modifier.height(8.dp))
                Parrafo(stringResource(R.string.disfraz_puesto_icono))
            }
        },
        confirmButton = {
            if (ofrecerProbar) {
                TextButton(onClick = onProbar) { Text(stringResource(R.string.disfraz_probar_ahora)) }
            } else {
                TextButton(onClick = onEntendido) { Text(stringResource(R.string.disfraz_entendido)) }
            }
        },
        dismissButton = {
            if (ofrecerProbar) {
                TextButton(onClick = onEntendido) { Text(stringResource(R.string.disfraz_entendido)) }
            }
        },
    )
}

/**
 * La hoja de activación: el texto de §4.5, adaptado al Apéndice D (el
 * retardo en vez de «no cuenta», el disfraz que se queda tras el pánico, los
 * recordatorios) y sin ablandarlo: sin «seguro», sin «privado», sin «nadie».
 * Desde la 2.24.0 lleva el apartado «Si te equivocas de PIN» (§2.4 del
 * diagnóstico): qué cuenta como intento, cuánto calla y dónde se ve.
 *
 * Pide el PIN (D.2): es la única forma de saber que se puede teclear en la
 * calculadora —solo cifras, y no más de las que caben— y, de paso, de que
 * nadie se encierre con un PIN que no recuerda. Si no se puede teclear, no se
 * activa y se dice por qué.
 */
@Composable
private fun HojaDisfraz(
    panicPinEnabled: Boolean,
    screenSecurity: Boolean,
    onSetPanicPin: () -> Unit,
    onSetScreenSecurity: (Boolean) -> Unit,
    comprobarPin: (String) -> Boolean,
    onDismiss: () -> Unit,
    onPuesto: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var comprobando by remember { mutableStateOf(false) }
    val textoPinMal = stringResource(R.string.pin_wrong)
    val textoNoCifras = stringResource(R.string.disfraz_pin_no_cifras, Calculadora.MAX_CIFRAS)

    AlertDialog(
        onDismissRequest = { if (!comprobando) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.disfraz_hoja_titulo)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Parrafo(stringResource(R.string.disfraz_hoja_que))
                Apartado(stringResource(R.string.disfraz_hoja_no_tapa_titulo))
                Parrafo(stringResource(R.string.disfraz_hoja_no_tapa))
                Apartado(stringResource(R.string.disfraz_hoja_mientras_titulo))
                Parrafo(stringResource(R.string.disfraz_hoja_mientras))
                Apartado(stringResource(R.string.disfraz_hoja_equivocas_titulo))
                Parrafo(stringResource(R.string.disfraz_hoja_equivocas))
                Apartado(stringResource(R.string.disfraz_hoja_panico_titulo))
                Parrafo(stringResource(R.string.disfraz_hoja_panico))
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.disfraz_hoja_olvido),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
                Parrafo(stringResource(R.string.disfraz_hoja_icono))
                if (!panicPinEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Parrafo(stringResource(R.string.disfraz_hoja_sin_panico))
                    TextButton(onClick = onSetPanicPin) { Text(stringResource(R.string.disfraz_poner_panico)) }
                }
                // Desde Android 13 la miniatura de recientes ya sale vacía
                // siempre (lote de endurecimiento); en 11 y 12 solo con el
                // bloqueo de capturas, y se ofrece.
                if (!screenSecurity && Build.VERSION.SDK_INT < 33) {
                    Spacer(Modifier.height(8.dp))
                    Parrafo(stringResource(R.string.disfraz_hoja_capturas))
                    TextButton(onClick = { onSetScreenSecurity(true) }) { Text(stringResource(R.string.disfraz_activar_capturas)) }
                }
                Spacer(Modifier.height(12.dp))
                Parrafo(stringResource(R.string.disfraz_hoja_pin))
                Spacer(Modifier.height(6.dp))
                // Sin filtrar cifras a propósito: si el PIN tuviera algo que
                // la calculadora no puede teclear, hay que poder escribirlo
                // aquí para decirlo (D.2).
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it; error = null },
                    label = { Text(stringResource(R.string.pin_current)) },
                    singleLine = true,
                    enabled = !comprobando,
                    isError = error != null,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (comprobando) {
                CircularProgressIndicator(Modifier.height(24.dp))
            } else {
                TextButton(
                    enabled = pin.isNotEmpty(),
                    onClick = {
                        val tecleado = pin
                        comprobando = true
                        error = null
                        scope.launch {
                            val correcto = withContext(Dispatchers.IO) {
                                runCatching { comprobarPin(tecleado) }.getOrDefault(false)
                            }
                            when {
                                !correcto -> error = textoPinMal
                                !sePuedeTeclear(tecleado) -> error = textoNoCifras
                                else -> {
                                    withContext(Dispatchers.IO) { Disfraz.poner(context) }
                                    onPuesto()
                                }
                            }
                            comprobando = false
                        }
                    },
                ) { Text(stringResource(R.string.disfraz_disfrazar)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !comprobando) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** D.2: solo cifras, y no más de las que la calculadora deja teclear. */
internal fun sePuedeTeclear(pin: String): Boolean =
    pin.length >= Calculadora.MIN_CIFRAS_SECRETA && pin.length <= Calculadora.MAX_CIFRAS && pin.all { it in '0'..'9' }

@Composable
private fun Apartado(texto: String) {
    Spacer(Modifier.height(10.dp))
    Text(texto, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(2.dp))
}

@Composable
private fun Parrafo(texto: String) {
    Text(texto, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
