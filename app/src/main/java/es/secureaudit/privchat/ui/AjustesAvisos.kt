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

/** Ajustes → Avisos: qué enseña una notificación y el sonido dentro de la app. */
@Composable
internal fun AjustesAvisos(
    notifSender: Boolean,
    onSetNotifSender: (Boolean) -> Unit,
    notifText: Boolean,
    onSetNotifText: (Boolean) -> Unit,
    sonidoDentro: Boolean,
    onSetSonidoDentro: (Boolean) -> Unit,
) {
    Card {
        Text(
            text = stringResource(R.string.identity_notif_explanation),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.identity_notif_sender),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = notifSender, onCheckedChange = onSetNotifSender)
        }
        Text(
            text = if (notifSender) {
                stringResource(R.string.identity_notif_sender_on)
            } else {
                stringResource(R.string.identity_notif_sender_off)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.identity_notif_text),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = notifText, onCheckedChange = onSetNotifText)
        }
        Text(
            text = if (notifText) {
                stringResource(R.string.identity_notif_text_on)
            } else {
                stringResource(R.string.identity_notif_text_off)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.identity_sonido_dentro),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = sonidoDentro, onCheckedChange = onSetSonidoDentro)
        }
        Text(
            text = stringResource(R.string.identity_sonido_dentro_explanation),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.identity_notif_caveat),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
