package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.PrivChatServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lo que Ajustes puede pedir del Buzón: abrir su pantalla. */
class ControlMiBuzon internal constructor(val abrir: () -> Unit)

/**
 * «Mi Buzón» (docs/diseno-buzon.md): emparejar el Buzón de casa, ver si está
 * al alcance y cuándo se sincronizó, elegir quién puede dejar mensajes y
 * desemparejarlo. Vive fuera de la actividad, como el paquete.
 */
@Composable
fun rememberControlMiBuzon(services: PrivChatServices): ControlMiBuzon {
    var abierta by remember { mutableStateOf(false) }
    if (abierta) PantallaMiBuzon(services) { abierta = false }
    return remember { ControlMiBuzon { abierta = true } }
}

@Composable
private fun PantallaMiBuzon(services: PrivChatServices, onCerrar: () -> Unit) {
    val scope = rememberCoroutineScope()
    val cliente = services.buzon
    val engine = services.engine
    val estadoCerca by services.cerca.estado.collectAsState()
    val chat by engine.state.collectAsState()
    var buzonPeer by remember { mutableStateOf(cliente.buzon()) }
    var texto by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var tic by remember { mutableIntStateOf(0) }
    // Lo que no avisa solo (la última sincronización): cada dos segundos con la pantalla abierta.
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            tic++
        }
    }
    val direccion = buzonPeer?.let { p -> chat.contacts.firstOrNull { it.peerId == p }?.address }
    val enCasa = direccion != null && direccion in estadoCerca.enlaces

    Dialog(
        onDismissRequest = onCerrar,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onCerrar) { Text(stringResource(R.string.en_persona_cerrar)) }
                }
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = if (enCasa) 0.26f else 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_paquete), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(stringResource(R.string.buzon_titulo), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.buzon_que_es),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))

                    if (buzonPeer == null) {
                        // ---- Sin Buzón: cómo se monta y emparejar ----
                        TarjetaBuzon(stringResource(R.string.buzon_como_titulo)) {
                            Text(stringResource(R.string.buzon_como), style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = texto,
                            onValueChange = { texto = it; error = false },
                            label = { Text(stringResource(R.string.buzon_pegar)) },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                        )
                        if (error) {
                            Text(stringResource(R.string.buzon_invitacion_mala), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        // ---- Emparejado ----
                        // 2.21.0: lo que el Buzón descartó por falta de espacio (docs/diseno-purga-buzon-y-reintentos-malla.md §1.5).
                        var descartados by remember(tic / 5) { mutableStateOf(cliente.descartados()) }
                        descartados?.let { (n, m, _) ->
                            TarjetaBuzon(stringResource(R.string.buzon_espacio_titulo)) {
                                Text(
                                    stringResource(R.string.buzon_descartados, n, m),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                TextButton(onClick = {
                                    descartados = null
                                    scope.launch(Dispatchers.IO) { cliente.descartadosVistos() }
                                }) { Text(stringResource(R.string.buzon_entendido)) }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                        TarjetaBuzon(stringResource(R.string.buzon_estado_titulo)) {
                            Text(
                                stringResource(if (enCasa) R.string.buzon_en_casa else R.string.buzon_fuera),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (enCasa) colorVerificado else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val ultima = cliente.ultimaSincronizacion + tic * 0L
                            if (ultima > 0) {
                                Text(
                                    stringResource(R.string.buzon_ultima, formatearHoraCorta(ultima), cliente.recogidos),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (enCasa) {
                                TextButton(onClick = { scope.launch(Dispatchers.IO) { cliente.sincronizar() } }) {
                                    Text(stringResource(R.string.buzon_sincronizar))
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        TarjetaBuzon(stringResource(R.string.buzon_internet_titulo)) {
                            var internet by remember { mutableStateOf(cliente.internet()) }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.buzon_internet_texto),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(checked = internet, onCheckedChange = { v ->
                                    internet = v
                                    scope.launch(Dispatchers.IO) { cliente.setInternet(v) }
                                })
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        TarjetaBuzon(stringResource(R.string.buzon_espacio_titulo)) {
                            Text(
                                stringResource(R.string.buzon_espacio_texto),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                            var tope by remember { mutableStateOf(cliente.tope()) }
                            val opciones = listOf(0L, 500L, 1024L, 2048L, 5120L, 10240L)
                            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (mb in opciones) {
                                    val bytes = mb * 1024 * 1024
                                    val texto = when {
                                        mb == 0L -> stringResource(R.string.buzon_espacio_auto)
                                        mb < 1024 -> "$mb MB"
                                        else -> "${mb / 1024} GB"
                                    }
                                    androidx.compose.material3.FilterChip(
                                        selected = tope == bytes,
                                        onClick = {
                                            tope = bytes
                                            scope.launch(Dispatchers.IO) { cliente.setTope(bytes) }
                                        },
                                        label = { Text(texto) },
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        TarjetaBuzon(stringResource(R.string.buzon_quien_titulo)) {
                            Text(
                                stringResource(R.string.buzon_quien),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                            val contactos = chat.contacts.filter { it.peerId != buzonPeer && !it.esPropio && !it.caducado }
                            for (c in contactos) {
                                var si by remember(c.peerId, tic / 5) { mutableStateOf(cliente.permitido(c.peerId)) }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(c.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    Switch(checked = si, onCheckedChange = { v ->
                                        si = v
                                        scope.launch(Dispatchers.IO) { cliente.setPermitido(c.peerId, v) }
                                    })
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                    if (buzonPeer == null) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val peer = withContext(Dispatchers.IO) { emparejar(services, texto.trim()) }
                                    if (peer == null) error = true else buzonPeer = peer
                                }
                            },
                            enabled = texto.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.buzon_emparejar)) }
                    } else {
                        OutlinedButton(
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    cliente.desemparejar()
                                    buzonPeer = null
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.buzon_desemparejar)) }
                    }
                }
            }
        }
    }
}

/**
 * Añade el Buzón como contacto con su invitación, lo marca como mío y
 * manda el primer sobre (con el apretón de sesión) por donde se pueda: por
 * Tor, o por el enlace de la invitación si estamos en su misma wifi sin
 * internet (docs/diseno-sin-internet.md §6.4). El tick repite hasta que el
 * Buzón conteste.
 */
private fun emparejar(services: PrivChatServices, texto: String): String? = runCatching {
    val engine = services.engine
    // Nuevo, o el mismo Buzón que se desemparejó (fallo 89): se reutiliza.
    val (peer, nuevo) = services.buzon.contactoDelBuzon(texto)
    if (nuevo) {
        val inviteId = es.secureaudit.p2pmsg.protocol.Invitation.decode(texto).inviteId
        services.engine.state.value.contacts.firstOrNull { it.peerId == peer }?.address?.let { dir ->
            services.enPersona.invitacionEscaneada(inviteId, dir)
        }
    }
    services.buzon.emparejar(peer)
    engine.sendDummy(peer, porEnlace = true)
    peer
}.getOrNull()

@Composable
private fun TarjetaBuzon(titulo: String, contenido: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
    ) {
        Text(titulo, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        contenido()
    }
}

private fun formatearHoraCorta(ms: Long): String =
    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(ms))
