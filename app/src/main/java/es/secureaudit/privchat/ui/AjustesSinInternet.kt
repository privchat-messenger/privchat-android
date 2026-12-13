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

/** Ajustes → Sin internet: «En persona», Mi Buzón y la malla LoRa. */
@Composable
internal fun AjustesSinInternet(onMiBuzon: () -> Unit, onMalla: () -> Unit) {
    // «En persona» (docs/diseno-sin-internet.md §7.1): la duración que sale
    // marcada al encender el modo con un contacto.
    AjusteEnPersona()
    Spacer(Modifier.height(12.dp))
    // Mi Buzón (docs/diseno-buzon.md): el aparato de casa que guarda y entrega lo mío.
    Card {
        SectionLabel(stringResource(R.string.buzon_titulo))
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.buzon_ajuste_texto),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onMiBuzon) { Text(stringResource(R.string.buzon_abrir)) }
    }
    Spacer(Modifier.height(12.dp))

    // La malla LoRa (docs/diseno-meshtastic.md): el interruptor y el nodo viven en su pantalla.
    Card {
        SectionLabel(stringResource(R.string.malla_titulo))
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.malla_ajuste_texto),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onMalla) { Text(stringResource(R.string.malla_abrir)) }
    }
}
