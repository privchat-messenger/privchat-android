package es.secureaudit.privchat.ui

import androidx.compose.foundation.layout.fillMaxSize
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
import es.secureaudit.privchat.BuildConfig
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.Bateria
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.chat.Puentes
import kotlinx.coroutines.launch

/** Ajustes → PrivChat: compartirla, valorarla, donar y volver a ver la presentación. */
@Composable
internal fun AjustesPrivChat(onShare: () -> Unit, onRate: () -> Unit, onDonate: () -> Unit, onVerPresentacion: () -> Unit) {
    var licencias by remember { mutableStateOf(false) }
    Card {
        Text(
            text = stringResource(R.string.identity_spread_explanation),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onShare) { Text(stringResource(R.string.identity_share)) }
        TextButton(onClick = onRate) { Text(stringResource(R.string.identity_rate)) }
        TextButton(onClick = onDonate) { Text(stringResource(R.string.identity_donate)) }
        TextButton(onClick = onVerPresentacion) { Text(stringResource(R.string.ajustes_ver_presentacion)) }
        // O9: las licencias de lo que PrivChat lleva de otros (herramientas/licencias/).
        TextButton(onClick = { licencias = true }) { Text(stringResource(R.string.ajustes_licencias)) }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.identity_rate_explanation),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.acerca_mundo),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        LineaVersion()
    }
    if (licencias) PantallaLicencias { licencias = false }
}

/**
 * «Licencias de terceros» (O9 de docs/diseno-apariencia.md): el fichero de
 * `assets/` que compone `herramientas/licencias/componer.py`, entero, línea a
 * línea en una lista perezosa (son unas 30 000) y leído fuera del hilo que pinta.
 */
@Composable
private fun PantallaLicencias(onCerrar: () -> Unit) {
    val context = LocalContext.current
    var lineas by remember { mutableStateOf<List<String>?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        lineas = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { context.assets.open("licencias-de-terceros.txt").bufferedReader().readLines() }.getOrDefault(emptyList())
        }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onCerrar,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.IconButton(onClick = onCerrar) {
                        androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_atras), contentDescription = stringResource(R.string.cancel))
                    }
                    Text(stringResource(R.string.ajustes_licencias), style = MaterialTheme.typography.titleMedium)
                }
                val l = lineas
                if (l == null) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.padding(24.dp))
                } else {
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.padding(horizontal = 16.dp)) {
                        items(l.size) { i ->
                            Text(l[i], style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }
}


/**
 * «Versión 2.22.2 (86) · Google Play» (docs/implementacion.md §4.126): la
 * página de soporte manda aquí a mirarla. Al tocarla se copia con el sistema
 * —«PrivChat 2.22.2 (86) · Google Play · Android 16 (API 36)»— para pegarla
 * al pedir ayuda. Ni el modelo del teléfono ni nada que identifique a nadie:
 * lo justo para saber qué versión falla y dónde.
 */
@Composable
private fun LineaVersion() {
    val context = LocalContext.current
    val canal = stringResource(
        when (es.secureaudit.privchat.chat.VersionNueva.canal(context)) {
            es.secureaudit.privchat.chat.VersionNueva.Canal.PLAY -> R.string.canal_play
            es.secureaudit.privchat.chat.VersionNueva.Canal.FDROID -> R.string.canal_fdroid
            es.secureaudit.privchat.chat.VersionNueva.Canal.DIRECTA -> R.string.canal_directa
        },
    )
    val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    val linea = stringResource(R.string.ajustes_version_linea, version, canal)
    val copiada = stringResource(R.string.ajustes_version_copiada)
    var aviso by remember { mutableStateOf(false) }
    TextButton(onClick = {
        val datos = "PrivChat $version · $canal · Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})"
        val portapapeles = context.getSystemService(android.content.ClipboardManager::class.java)
        portapapeles?.setPrimaryClip(android.content.ClipData.newPlainText("PrivChat", datos))
        aviso = true
    }) { Text(linea, fontFamily = FontFamily.Monospace) }
    Text(
        text = if (aviso) copiada else stringResource(R.string.ajustes_version_copiar),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
