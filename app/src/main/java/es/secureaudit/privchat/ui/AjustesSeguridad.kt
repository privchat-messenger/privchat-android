package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import es.secureaudit.p2pmsg.transport.PuentesTexto
import es.secureaudit.p2pmsg.transport.TorStatus
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.Bateria
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.chat.Puentes
import kotlinx.coroutines.launch

/**
 * Ajustes → Seguridad: el PIN, volver a pedirlo («Bloquear al cabo de»), el
 * borrado por intentos con el PIN de pánico y «Avisar a contactos», y el
 * bloqueo de capturas. Lo que apaga una defensa sigue pidiendo el PIN: eso lo
 * deciden las lambdas que llegan de MainActivity, no esta pantalla.
 */
@Composable
internal fun AjustesSeguridad(
    pinEnabled: Boolean,
    onSetPin: () -> Unit,
    onRemovePin: () -> Unit,
    appLock: Boolean,
    onSetAppLock: (Boolean) -> Unit,
    appLockDelay: Int,
    onSetAppLockDelay: (Int) -> Unit,
    wipeOnFailed: Boolean,
    onSetWipeOnFailed: (Boolean) -> Unit,
    panicPinEnabled: Boolean,
    onSetPanicPin: () -> Unit,
    onClearPanicPin: () -> Unit,
    panico: AccionesPanico?,
    contactos: List<es.secureaudit.privchat.chat.ContactUi>,
    screenSecurity: Boolean,
    onSetScreenSecurity: (Boolean) -> Unit,
) {
    // Lo que hay en marcha con las claves (fallo 124, §1.5.c): la tarjeta lo
    // dice y bloquea sus botones, tambien tras girar la pantalla.
    val enCurso by es.secureaudit.p2pmsg.storage.OperacionDeClaves.estado.collectAsState()
    val cambiandoPin = enCurso?.tipo == es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.PONER_PIN ||
        enCurso?.tipo == es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.QUITAR_PIN
    Card {
        SectionLabel(stringResource(R.string.identity_pin_lock))
        Spacer(Modifier.height(6.dp))
        if (cambiandoPin) {
            ProgresoDeClaves(
                enCurso,
                if (enCurso?.tipo == es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.PONER_PIN) R.string.claves_poniendo else R.string.claves_quitando,
            )
        } else {
            Text(
                text = if (pinEnabled) {
                    stringResource(R.string.enabled)
                } else {
                    stringResource(R.string.disabled)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (pinEnabled) {
                    colorVerificado
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (pinEnabled) {
                stringResource(R.string.identity_pin_on_explanation)
            } else {
                stringResource(R.string.identity_pin_off_explanation)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // El precio del PIN que nadie espera: tras reiniciar el
        // telefono la app no puede levantarse sola. Verificado en
        // Android 15 — el receptor de arranque lo comprueba y ni lo
        // intenta, porque el servicio moriria al abrir el almacen.
        if (pinEnabled) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.identity_pin_boot_caveat),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        if (pinEnabled) {
            TextButton(onClick = onRemovePin, enabled = enCurso == null) { Text(stringResource(R.string.pin_remove_title)) }
        } else {
            TextButton(onClick = onSetPin, enabled = enCurso == null) { Text(stringResource(R.string.pin_set_title)) }
        }
    }

    Spacer(Modifier.height(12.dp))

    // Con el disfraz de calculadora, el bloqueo va siempre encendido (AppLock):
    // el interruptor lo enseña así y no se deja apagar mientras esté puesto.
    val disfrazado = es.secureaudit.privchat.disfraz.Disfraz.puestoUi.value && pinEnabled
    val bloqueo = appLock || disfrazado
    Card {
        SectionLabel(stringResource(R.string.identity_app_lock))
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    !pinEnabled -> stringResource(R.string.disabled)
                    bloqueo -> stringResource(R.string.enabled)
                    else -> stringResource(R.string.disabled)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (bloqueo && pinEnabled) {
                    colorVerificado
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f),
            )
            // Sin PIN el interruptor se ve pero no se puede tocar: la
            // funcion existe y se explica, y queda claro que le falta
            // algo en vez de desaparecer sin decir nada.
            Switch(
                checked = bloqueo && pinEnabled,
                onCheckedChange = onSetAppLock,
                enabled = pinEnabled && !disfrazado,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                !pinEnabled -> stringResource(R.string.identity_app_lock_needs_pin)
                disfrazado -> stringResource(R.string.disfraz_bloqueo_forzado)
                appLock -> stringResource(R.string.identity_app_lock_on)
                else -> stringResource(R.string.identity_app_lock_off)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.identity_app_lock_caveat),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // «Bloquear al cabo de» (lote de endurecimiento, punto 3): solo
        // tiene sentido con el bloqueo encendido. Cuenta desde que la
        // app se va al fondo o se apaga la pantalla; alargarlo pide el
        // PIN (quien llama lo decide), acortarlo no.
        if (bloqueo && pinEnabled) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.app_lock_delay_title),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(2.dp))
            PlazosBloqueo(appLockDelay, onSetAppLockDelay)
            Text(
                text = stringResource(R.string.app_lock_delay_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (pinEnabled) {
        Spacer(Modifier.height(12.dp))

        Card {
            SectionLabel(stringResource(R.string.identity_panic))
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (wipeOnFailed) stringResource(R.string.enabled) else stringResource(R.string.disabled),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (wipeOnFailed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = wipeOnFailed, onCheckedChange = onSetWipeOnFailed)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (wipeOnFailed) {
                    stringResource(R.string.identity_panic_on)
                } else {
                    stringResource(R.string.identity_panic_off)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.identity_panic_caveat),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
            // Con el disfraz la calculadora no cuenta para el borrado: un
            // niño con el teléfono no puede borrar una identidad. En su lugar,
            // el retardo creciente (Apéndice D.1). Se dice aquí, donde se
            // enciende el borrado.
            if (es.secureaudit.privchat.disfraz.Disfraz.puestoUi.value) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.disfraz_borrado_no_cuenta),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // PIN de pánico: un segundo PIN que, tecleado en el
            // desbloqueo, borra todo al instante en vez de abrir.
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.identity_panic_pin),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (panicPinEnabled) stringResource(R.string.enabled) else stringResource(R.string.disabled),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (panicPinEnabled) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.identity_panic_pin_explain),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Row {
                TextButton(onClick = onSetPanicPin, enabled = enCurso == null) {
                    Text(
                        stringResource(
                            if (panicPinEnabled) R.string.identity_panic_pin_change else R.string.identity_panic_pin_set,
                        ),
                    )
                }
                if (panicPinEnabled) {
                    TextButton(onClick = onClearPanicPin, enabled = enCurso == null) {
                        Text(
                            stringResource(R.string.identity_panic_pin_remove),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            // Contactos de pánico (docs/diseno-panico-y-voz.md §7.1):
            // solo con PIN de pánico puesto; sin él no tendría sentido.
            if (panicPinEnabled && panico != null) {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                SeccionAvisarContactos(panico, panico.marcados(contactos))
            }
        }
    }

    // El disfraz de calculadora (docs/diseno-calculadora.md): junto al PIN y
    // al PIN de pánico; gris y explicado sin PIN, como el bloqueo.
    Spacer(Modifier.height(12.dp))
    TarjetaDisfraz(
        pinEnabled = pinEnabled,
        panicPinEnabled = panicPinEnabled,
        screenSecurity = screenSecurity,
        onSetPanicPin = onSetPanicPin,
        onSetScreenSecurity = onSetScreenSecurity,
    )

    Spacer(Modifier.height(12.dp))

    Card {
        SectionLabel(stringResource(R.string.identity_screen_lock))
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (screenSecurity) {
                    stringResource(R.string.enabled)
                } else {
                    stringResource(R.string.disabled)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (screenSecurity) {
                    colorVerificado
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f),
            )
            Switch(checked = screenSecurity, onCheckedChange = onSetScreenSecurity)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (screenSecurity) {
                stringResource(R.string.identity_screen_lock_on)
            } else {
                stringResource(R.string.identity_screen_lock_off)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.identity_screen_lock_caveat),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Las cuatro opciones de «Bloquear al cabo de» (Preferences.PLAZOS_BLOQUEO),
 * como chips en una fila que se parte si no caben: con la letra grande
 * del sistema cuatro botones de radio con texto no entraban en la tarjeta.
 */
@Composable
private fun PlazosBloqueo(actual: Int, onElegir: (Int) -> Unit) {
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (plazo in es.secureaudit.privchat.chat.Preferences.PLAZOS_BLOQUEO) {
            androidx.compose.material3.FilterChip(
                selected = plazo == actual,
                onClick = { if (plazo != actual) onElegir(plazo) },
                label = { Text(etiquetaPlazo(plazo)) },
            )
        }
    }
}

@Composable
private fun etiquetaPlazo(segundos: Int): String = when (segundos) {
    0 -> stringResource(R.string.app_lock_delay_instant)
    30 -> stringResource(R.string.app_lock_delay_30s)
    60 -> stringResource(R.string.app_lock_delay_1m)
    else -> stringResource(R.string.app_lock_delay_5m)
}

/**
 * «Avisar a contactos» dentro de la tarjeta del PIN de pánico
 * (docs/diseno-panico-y-voz.md §7.1): el texto único para todos (vacío = el
 * de fábrica del idioma), los marcados y la nota honesta de cuándo sale y
 * cuándo no. Cambiar el texto no pide el PIN (no baja ninguna defensa).
 */
@Composable
private fun SeccionAvisarContactos(
    panico: AccionesPanico,
    contactosPanico: List<String>,
) {
    val guardado = remember { panico.texto() }
    var texto by remember { mutableStateOf(guardado) }
    var ultimoGuardado by remember { mutableStateOf(guardado) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    SectionLabel(stringResource(R.string.panico_avisar_seccion))
    Spacer(Modifier.height(6.dp))
    Text(
        text = stringResource(R.string.panico_avisar_texto),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    androidx.compose.material3.OutlinedTextField(
        value = texto,
        onValueChange = { if (it.length <= es.secureaudit.privchat.chat.MAX_TEXTO_PANICO) texto = it },
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(R.string.panico_texto_fabrica)) },
        supportingText = { Text(stringResource(R.string.panico_texto_pista)) },
        minLines = 2,
        maxLines = 5,
    )
    if (texto.trim() != ultimoGuardado) {
        TextButton(onClick = {
            val t = texto
            scope.launch { panico.guardarTexto(t) }
            ultimoGuardado = t.trim()
        }) { Text(stringResource(R.string.panico_texto_guardar)) }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        text = if (contactosPanico.isEmpty()) {
            stringResource(R.string.panico_marcados_ninguno)
        } else {
            stringResource(R.string.panico_marcados, contactosPanico.joinToString(", "))
        },
        style = MaterialTheme.typography.bodyMedium,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = stringResource(R.string.panico_avisar_nota),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
