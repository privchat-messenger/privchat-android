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
 * Ajustes → Conexión: el aviso de la última parada y el de la batería (solo
 * cuando hacen falta), el estado de Tor con la autoprueba, los puentes, el
 * relleno de tráfico y el servicio en segundo plano.
 */
@Composable
internal fun AjustesConexion(
    serviceRunning: Boolean,
    serviceWanted: Boolean,
    onSetServiceWanted: (Boolean) -> Unit,
    torStatus: TorStatus,
    torAlcanzable: Boolean,
    onionTestResult: String?,
    onionTestOk: Boolean?,
    onTestOnion: () -> Unit,
    bridges: String,
    bridgesInUse: Int,
    bridgesBuiltIn: String,
    onEditarPuentes: () -> Unit,
    dummiesSent: Int,
    dummiesReceived: Int,
    coverTraffic: Boolean,
    onSetCoverTraffic: (Boolean) -> Unit,
) {
    // Solo aparece si el sistema esta restringiendo de verdad. Un aviso
    // permanente que casi nadie necesita se aprende a ignorar, y con el
    // se ignoran los demas.
    val contexto = LocalContext.current
    var bateriaRestringida by remember { mutableStateOf(Bateria.restringida(contexto)) }
    // Se vuelve a mirar al recuperar la pantalla: el usuario sale a los
    // ajustes, lo cambia y vuelve, y el aviso tiene que desaparecer solo.
    val duenoCiclo = LocalLifecycleOwner.current
    DisposableEffect(duenoCiclo) {
        val obs = LifecycleEventObserver { _, evento ->
            if (evento == Lifecycle.Event.ON_RESUME) {
                bateriaRestringida = Bateria.restringida(contexto)
            }
        }
        duenoCiclo.lifecycle.addObserver(obs)
        onDispose { duenoCiclo.lifecycle.removeObserver(obs) }
    }

    // Estuvo parado (1.21.0, docs/diseno-servicio-vigilante.md §3).
    // Sin esto el usuario no puede distinguir «no me escriben» de «no
    // me llegaba»: la notificacion del servicio simplemente no estaba.
    var paradaSegundos by remember { mutableStateOf(Preferences.duracionUltimaParada(contexto)) }
    if (paradaSegundos > 10 * 60) {
        Card {
            Text(
                text = stringResource(R.string.parada_titulo),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.parada_cuerpo, duracionLegible(paradaSegundos)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = {
                Preferences.olvidarParada(contexto)
                paradaSegundos = 0
            }) {
                Text(stringResource(R.string.parada_entendido))
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    if (bateriaRestringida && onionTestOk == false) {
        Card {
            Text(
                text = stringResource(R.string.battery_warning_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.battery_warning_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.battery_warning_how),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { Bateria.abrirAjustes(contexto) }) {
                Text(stringResource(R.string.battery_warning_action))
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    Card {
        SectionLabel(stringResource(R.string.identity_network))
        Spacer(Modifier.height(6.dp))
        // «Publicado» no es «alcanzable» (fallo 80): arti dice Online
        // desde la cache sin abrir una conexion. El verde solo cuando
        // la autoprueba ha vuelto; si fallo, se dice, en rojo.
        Text(
            text = when (torStatus) {
                is TorStatus.Online -> when {
                    torAlcanzable -> stringResource(R.string.identity_tor_online)
                    onionTestOk == false -> stringResource(R.string.identity_tor_no_responde)
                    else -> stringResource(R.string.identity_tor_comprobando)
                }
                TorStatus.Bootstrapping -> stringResource(R.string.identity_tor_bootstrapping)
                TorStatus.Stopped -> stringResource(R.string.identity_tor_stopped)
                TorStatus.Unavailable -> stringResource(R.string.identity_tor_unavailable)
                is TorStatus.Failed -> stringResource(R.string.identity_tor_failed)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = when (torStatus) {
                is TorStatus.Online -> when {
                    torAlcanzable -> colorVerificado
                    onionTestOk == false -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                }
                is TorStatus.Failed -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = when (torStatus) {
                is TorStatus.Online -> torStatus.onionAddress
                TorStatus.Bootstrapping ->
                    stringResource(R.string.identity_tor_bootstrapping_explanation)
                TorStatus.Stopped ->
                    stringResource(R.string.identity_tor_stopped_explanation)
                TorStatus.Unavailable ->
                    stringResource(R.string.identity_tor_unavailable_explanation)
                is TorStatus.Failed -> torStatus.reason
            },
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (torStatus is TorStatus.Online) FontFamily.Monospace else null,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (torStatus is TorStatus.Online) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onTestOnion) { Text(stringResource(R.string.identity_test_onion)) }
            if (onionTestResult != null) {
                Text(
                    text = onionTestResult,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    Spacer(Modifier.height(12.dp))

    Card {
        SectionLabel(stringResource(R.string.bridges_title))
        Spacer(Modifier.height(6.dp))
        // Una linea de estado y otra de para que sirve. Antes habia
        // cuatro parrafos aqui: quien viene a mirar si esta conectado no
        // quiere una clase sobre censura, y quien quiere entenderlo lo
        // tiene en el dialogo y en la documentacion.
        val modoPuentes = Puentes.modoDe(bridges, bridgesBuiltIn)
        val roto = modoPuentes != PuentesTexto.Modo.DIRECTA && bridgesInUse == 0
        Text(
            text = when {
                roto -> AnnotatedString.fromHtml(stringResource(R.string.bridges_state_broken))
                modoPuentes == PuentesTexto.Modo.DIRECTA ->
                    AnnotatedString(stringResource(R.string.bridges_state_direct))
                modoPuentes == PuentesTexto.Modo.INCORPORADOS ->
                    AnnotatedString(stringResource(R.string.bridges_state_builtin))
                else -> AnnotatedString(
                    stringResource(R.string.bridges_state_own, bridgesInUse),
                )
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (roto) {
                MaterialTheme.colorScheme.error
            } else {
                colorVerificado
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.bridges_card_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onEditarPuentes) {
            Text(stringResource(R.string.bridges_configure))
        }
    }

    Spacer(Modifier.height(12.dp))

    Card {
        SectionLabel(stringResource(R.string.identity_cover_traffic))
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (coverTraffic) {
                    stringResource(R.string.enabled)
                } else {
                    stringResource(R.string.disabled)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (coverTraffic) {
                    colorVerificado
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.weight(1f),
            )
            Switch(checked = coverTraffic, onCheckedChange = onSetCoverTraffic)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.identity_cover_traffic_counts, dummiesSent, dummiesReceived),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (coverTraffic) {
                stringResource(R.string.identity_cover_traffic_on_explanation)
            } else {
                stringResource(R.string.identity_cover_traffic_off_explanation)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (coverTraffic) {
                stringResource(R.string.identity_cover_traffic_cost)
            } else {
                stringResource(R.string.identity_cover_traffic_off_warning)
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (coverTraffic) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            },
        )
    }

    Spacer(Modifier.height(12.dp))

    Card {
        SectionLabel(stringResource(R.string.identity_background_service))
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    serviceRunning -> stringResource(R.string.identity_service_running)
                    serviceWanted -> stringResource(R.string.identity_service_blocked)
                    else -> stringResource(R.string.identity_service_off)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (serviceRunning) {
                    colorVerificado
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f),
            )
            Switch(checked = serviceWanted, onCheckedChange = onSetServiceWanted)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                serviceRunning ->
                    stringResource(R.string.identity_service_running_explanation)
                serviceWanted ->
                    stringResource(R.string.identity_service_blocked_explanation)
                else ->
                    stringResource(R.string.identity_service_off_explanation)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** «2 h 40 min», «35 min»: lo que el usuario entiende de un vistazo. */
private fun duracionLegible(segundos: Long): String {
    val minutos = segundos / 60
    return if (minutos < 60) "$minutos min" else "${minutos / 60} h ${minutos % 60} min"
}
