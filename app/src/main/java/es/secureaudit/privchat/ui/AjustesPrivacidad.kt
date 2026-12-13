package es.secureaudit.privchat.ui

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
 * Ajustes → Privacidad: a quién llega mi foto de perfil, las historias, y el
 * aviso de versión nueva (solo en la copia directa: la de Play la actualiza
 * Play y aquí ni se enseña).
 */
@Composable
internal fun AjustesPrivacidad(
    perfilSoloVerificados: Boolean,
    onSetPerfilSoloVerificados: (Boolean) -> Unit,
    reelsSoloVerificados: Boolean,
    onSetReelsSoloVerificados: (Boolean) -> Unit,
    reelsSoloWifi: Boolean,
    onSetReelsSoloWifi: (Boolean) -> Unit,
    reelsFila: Boolean,
    onSetReelsFila: (Boolean) -> Unit,
    onAudienciaHistorias: () -> Unit,
    /** Los contactos cuyas historias he ocultado (fase 3 de docs/diseno-apariencia.md, P4 y O3). */
    historiasOcultas: List<es.secureaudit.privchat.chat.ContactUi> = emptyList(),
    onMostrarHistorias: (peerId: String) -> Unit = {},
) {
    // Llamadas (docs/diseno-videollamadas.md §15.5): apagado por defecto.
    Card { SeccionLlamadas() }
    // Las tarjetas iban pegadas (revisión 13-11, O64): el hueco de siempre.
    Spacer(Modifier.height(12.dp))
    Card {
        Text(stringResource(R.string.perfil_foto_titulo), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.ajustes_perfil_solo_verificados),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = perfilSoloVerificados, onCheckedChange = onSetPerfilSoloVerificados)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.ajustes_perfil_solo_verificados_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Spacer(Modifier.height(12.dp))

    // Historias (2.9.0, docs/diseno-reels.md §11): lo que se puede
    // elegir, y en dos frases lo que la funcion no hace ni promete.
    Card {
        Text(stringResource(R.string.historias_ajustes_titulo), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.historias_ajustes_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.historias_ajustes_verificados),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = reelsSoloVerificados, onCheckedChange = onSetReelsSoloVerificados)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.historias_ajustes_wifi),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = reelsSoloWifi, onCheckedChange = onSetReelsSoloWifi)
        }
        Text(
            text = stringResource(R.string.historias_ajustes_wifi_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.historias_ajustes_fila),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = reelsFila, onCheckedChange = onSetReelsFila)
        }
        Spacer(Modifier.height(4.dp))
        androidx.compose.material3.OutlinedButton(onClick = onAudienciaHistorias) {
            Text(stringResource(R.string.historias_ajustes_audiencia))
        }
        // Lo de quien mira: las historias que he ocultado desde el visor
        // («Ocultar sus historias»). Antes solo se podía deshacer en el PC.
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.historias_ocultas), style = MaterialTheme.typography.labelMedium)
        if (historiasOcultas.isEmpty()) {
            Text(
                text = stringResource(R.string.historias_ninguna_oculta),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            for (c in historiasOcultas) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PeerAvatar(c.peerId, c.name, foto = c.foto, size = 28.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        c.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onMostrarHistorias(c.peerId) }) {
                        Text(stringResource(R.string.historias_mostrar))
                    }
                }
            }
        }
    }
    // El aviso de version nueva (punto 4), solo en la copia directa.
    val contextoVersion = LocalContext.current
    val copiaDirecta = remember { es.secureaudit.privchat.chat.VersionNueva.esCopiaDirecta(contextoVersion) }
    if (copiaDirecta) {
        Spacer(Modifier.height(12.dp))
        Card {
            var avisarVersion by remember { mutableStateOf(Preferences.versionNuevaAvisar(contextoVersion)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.version_nueva_ajuste),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = avisarVersion,
                    onCheckedChange = {
                        avisarVersion = it
                        Preferences.setVersionNuevaAvisar(contextoVersion, it)
                        // Apagarlo retira la tarjeta en el acto; encenderlo la devuelve si habia algo.
                        es.secureaudit.privchat.chat.VersionNueva.refrescar(contextoVersion)
                    },
                )
            }
            Text(
                text = stringResource(R.string.version_nueva_ajuste_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
