package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import es.secureaudit.privchat.malla.ClienteMeshCore
import es.secureaudit.privchat.malla.MallasPropias
import es.secureaudit.privchat.malla.Malla
import es.secureaudit.privchat.malla.Meshtastic
import kotlinx.coroutines.delay

/** Lo que Ajustes puede pedir de la malla: abrir su pantalla. */
class ControlMalla internal constructor(val abrir: () -> Unit)

/**
 * «Malla» (docs/diseno-meshtastic.md §7, §8): el interruptor «Usar la
 * malla», emparejar el nodo por Bluetooth, ver cómo está y lo que la app
 * propone cambiarle (región, posición, nombre), cada cosa con su botón.
 * Vive fuera de la actividad, como el Buzón.
 */
@Composable
fun rememberControlMalla(services: PrivChatServices): ControlMalla {
    var abierta by remember { mutableStateOf(false) }
    if (abierta) PantallaMalla(services.malla) { abierta = false }
    return remember { ControlMalla { abierta = true } }
}

@Composable
private fun PantallaMalla(malla: Malla, onCerrar: () -> Unit) {
    val estado by malla.estado.collectAsState()
    var permisos by remember { mutableStateOf(malla.tienePermisos()) }
    var bluetooth by remember { mutableStateOf(malla.bluetoothEncendido()) }
    var buscado by remember { mutableStateOf(false) }
    var mensaje by remember { mutableStateOf<Int?>(null) }
    var tic by remember { mutableIntStateOf(0) }

    val pedirPermisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permisos = malla.tienePermisos()
        if (permisos) malla.mantenimiento()
    }
    val encenderBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        bluetooth = malla.bluetoothEncendido()
        if (bluetooth) malla.mantenimiento()
    }

    // Con la pantalla abierta se mantiene la conexión con el nodo aunque el interruptor esté apagado.
    DisposableEffect(Unit) {
        malla.pantallaAbierta = true
        malla.mantenimiento()
        onDispose {
            malla.pantallaAbierta = false
            malla.pararBusqueda()
            if (!malla.estado.value.encendido) malla.desconectar()
        }
    }
    // Lo que no avisa solo (el aire usado, la batería): cada dos segundos.
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            tic++
            bluetooth = malla.bluetoothEncendido()
        }
    }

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
                    val listo = estado.conexion == Malla.Conexion.LISTO
                    Box(
                        Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = if (listo) 0.26f else 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_red), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(stringResource(R.string.malla_titulo), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.malla_que_es),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))

                    // ---- El interruptor (decisión 2) ----
                    Card {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.malla_usar), style = MaterialTheme.typography.titleSmall)
                                Text(stringResource(R.string.malla_usar_texto), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = estado.encendido, onCheckedChange = { malla.encender(it) })
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.malla_que_ve), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(12.dp))

                    // ---- El nodo (§8) ----
                    Card {
                        SectionLabel(stringResource(R.string.malla_nodo_titulo))
                        Spacer(Modifier.height(6.dp))
                        when {
                            !permisos -> {
                                Text(stringResource(R.string.malla_permiso_bt), style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { pedirPermisos.launch(Malla.PERMISOS) }) { Text(stringResource(R.string.en_persona_bt_dar_permiso)) }
                            }
                            !bluetooth -> {
                                Text(stringResource(R.string.en_persona_bt_no), style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { runCatching { encenderBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } }) {
                                    Text(stringResource(R.string.en_persona_bt_encender))
                                }
                            }
                            estado.nodo == null -> {
                                Text(stringResource(R.string.malla_sin_nodo), style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.height(6.dp))
                                if (estado.buscando) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Text(stringResource(R.string.malla_buscando), style = MaterialTheme.typography.bodySmall)
                                    }
                                } else {
                                    Button(onClick = { buscado = true; malla.buscar() }) { Text(stringResource(R.string.malla_buscar)) }
                                }
                                for (n in estado.encontrados) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().clickable { malla.emparejar(n) }.padding(vertical = 8.dp),
                                    ) {
                                        Icon(painterResource(R.drawable.ic_bluetooth), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(n.nombre, style = MaterialTheme.typography.bodyMedium)
                                            Text(n.direccion, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                if (buscado && !estado.buscando && estado.encontrados.isEmpty()) {
                                    Text(stringResource(R.string.malla_ninguno), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(stringResource(R.string.malla_pin_nota), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            else -> {
                                Text(estado.nombreNodo ?: estado.nodo!!, style = MaterialTheme.typography.titleSmall)
                                Text(estado.nodo!!, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(4.dp))
                                val conectado = estado.conexion == Malla.Conexion.CONECTADO || listo
                                Text(
                                    when (estado.conexion) {
                                        Malla.Conexion.CONECTANDO -> stringResource(R.string.malla_conectando)
                                        Malla.Conexion.CONECTADO, Malla.Conexion.LISTO -> stringResource(R.string.malla_conectado)
                                        else -> stringResource(R.string.malla_desconectado)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (conectado) colorVerificado else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                estado.fallo?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                                if (listo) {
                                    // MeshCore o Meshtastic: cada red enseña lo suyo (docs/diseno-meshcore.md).
                                    val mc = malla.nodoMeshCore
                                    if (mc != null) DetallesMeshCore(malla, mc, estado.cambio + tic) else DetallesDelNodo(malla, estado.cambio + tic) { mensaje = it }
                                }
                                mensaje?.let {
                                    Spacer(Modifier.height(6.dp))
                                    Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                                Spacer(Modifier.height(6.dp))
                                TextButton(onClick = { malla.olvidar(); buscado = false; mensaje = null }) { Text(stringResource(R.string.malla_olvidar)) }
                            }
                        }
                    }

                    // ---- Con quién (fallo 105): solo a estos contactos salen textos por radio ----
                    Spacer(Modifier.height(12.dp))
                    Card {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(stringResource(R.string.malla_contactos_titulo).uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            Text(stringResource(R.string.malla_contactos_texto), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val contactos = remember(estado.cambio) { malla.contactosParaRadio() }
                            if (contactos.isEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(stringResource(R.string.malla_contactos_ninguno), style = MaterialTheme.typography.bodyMedium)
                            }
                            for ((peerId, nombre) in contactos) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.weight(1f)) {
                                        Text(nombre, style = MaterialTheme.typography.bodyMedium)
                                        // Por qué malla va: la de todos o una propia (§21).
                                        val canal = remember(estado.cambio, peerId) { malla.propias.canalAsignado(peerId) }
                                        if (canal != 0) malla.propias.de(canal)?.let { Text(it.nombre, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                                    }
                                    Switch(checked = malla.porRadioCon(peerId), onCheckedChange = { malla.ponerPorRadioCon(peerId, it) })
                                }
                            }
                        }
                    }

                    // ---- Las mallas propias (§21.5): verlas, copiar su enlace, quitarlas ----
                    Spacer(Modifier.height(12.dp))
                    Card {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(stringResource(R.string.malla_propias_titulo).uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            Text(stringResource(R.string.malla_propias_texto), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            // Cada medio minuto también: el aviso de «no contesta por ella» depende del reloj.
                            val propias = remember(estado.cambio, tic / 15) { malla.mallasPropias() }
                            val portapapeles = androidx.compose.ui.platform.LocalClipboardManager.current
                            if (propias.isEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(stringResource(R.string.malla_propias_ninguna), style = MaterialTheme.typography.bodyMedium)
                            }
                            for (p in propias) {
                                Spacer(Modifier.height(10.dp))
                                Text(p.malla.nombre, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    if (p.malla.aparte) stringResource(R.string.malla_propia_aparte_canal) else stringResource(R.string.malla_propia_privada_canal, p.indice),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (p.contactos.isEmpty()) {
                                    Text(stringResource(R.string.malla_propia_sin_contactos), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                for (c in p.contactos) UsoMallaPropia(c)
                                Row {
                                    TextButton(onClick = {
                                        portapapeles.setText(androidx.compose.ui.text.AnnotatedString(p.malla.enlace()))
                                        mensaje = R.string.malla_propia_copiado
                                    }) { Text(stringResource(R.string.malla_propia_copiar)) }
                                    TextButton(onClick = { malla.quitarMallaPropia(p.indice) { mensaje = if (it) R.string.malla_cambio_enviado else R.string.malla_propia_nodo_pendiente } }) {
                                        Text(stringResource(R.string.malla_propia_quitar), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

/** Si un contacto ya usa su malla propia, o el aviso de que no contesta por ella (§21.5). */
@Composable
internal fun UsoMallaPropia(c: Malla.ContactoEnPropia) {
    val (texto, aviso) = when (c.uso) {
        MallasPropias.Uso.LA_USA -> stringResource(R.string.malla_propia_la_usa, c.nombre) to false
        MallasPropias.Uso.SIN_NOTICIAS -> stringResource(R.string.malla_propia_sin_noticias, c.nombre) to false
        MallasPropias.Uso.SIN_RESPUESTA -> stringResource(R.string.malla_propia_sin_respuesta, c.nombre) to true
        MallasPropias.Uso.POR_LA_DE_TODOS -> stringResource(R.string.malla_propia_por_todos, c.nombre) to true
    }
    Text(
        texto,
        style = MaterialTheme.typography.bodySmall,
        color = when {
            aviso -> MaterialTheme.colorScheme.error
            c.uso == MallasPropias.Uso.LA_USA -> colorVerificado
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}

/** Un nodo MeshCore: su radio, el aire y lo último oído. No hay región ni nombre que proponer: los pone su dueño. */
@Composable
private fun DetallesMeshCore(malla: Malla, c: ClienteMeshCore, cambio: Int) {
    @Suppress("UNUSED_VARIABLE") val repintar = cambio
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.malla_meshcore_nodo, c.modelo.ifBlank { c.nombre }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    Text(
        stringResource(R.string.malla_meshcore_radio, "%.3f".format(c.frecuenciaMhz), "%.1f".format(c.anchoKhz), c.factorDispersion, c.potenciaDbm),
        style = MaterialTheme.typography.bodySmall,
    )
    if (c.firmware.isNotBlank()) Text(stringResource(R.string.malla_firmware, c.firmware), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
    Text(stringResource(R.string.malla_meshcore_texto), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val (usado, tope) = malla.transporte.aire()
    Text(stringResource(R.string.malla_aire, (usado / 1000).toInt(), (tope / 1000).toInt()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    malla.transporte.ultimoOido?.let { (peer, _, snr) ->
        Text(stringResource(R.string.malla_ultimo_oido_meshcore, peer.take(8), "%.1f".format(snr)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Lo que el nodo cuenta de sí y lo que se le propone cambiar, cada cosa con su botón (§8). */
@Composable
private fun DetallesDelNodo(malla: Malla, cambio: Int, alMensaje: (Int) -> Unit) {
    val c = malla.cliente ?: return
    @Suppress("UNUSED_VARIABLE") val repintar = cambio
    val lora = c.lora
    val region = lora?.region ?: 0
    var eligiendoRegion by remember { mutableStateOf(false) }
    Spacer(Modifier.height(8.dp))

    // Modo radioaficionado: nada sale.
    if (c.licenciado) {
        Text(stringResource(R.string.malla_licenciado), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(6.dp))
    }

    // Región: sin ella el nodo no emite; se propone la del país y se confirma con un botón.
    if (region == Meshtastic.REGION_SIN_PONER) {
        Text(stringResource(R.string.malla_region_sin_poner), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Text(stringResource(R.string.malla_region_aviso), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        Text(stringResource(R.string.malla_region, Meshtastic.nombreDeRegion(region)), style = MaterialTheme.typography.bodySmall)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val propuesta = remember { malla.regionPropuesta() }
        if (region == Meshtastic.REGION_SIN_PONER && propuesta != null) {
            Button(onClick = {
                malla.cambiarRegion(propuesta) { ok -> alMensaje(if (ok) R.string.malla_region_enviada else R.string.malla_cambio_fallo) }
            }) { Text(stringResource(R.string.malla_region_proponer, Meshtastic.nombreDeRegion(propuesta))) }
            Spacer(Modifier.width(8.dp))
        }
        Box {
            OutlinedButton(onClick = { eligiendoRegion = true }) { Text(stringResource(R.string.malla_region_elegir)) }
            DropdownMenu(expanded = eligiendoRegion, onDismissRequest = { eligiendoRegion = false }) {
                for ((codigo, nombre) in Meshtastic.REGIONES) {
                    DropdownMenuItem(
                        text = { Text(nombre) },
                        onClick = {
                            eligiendoRegion = false
                            malla.cambiarRegion(codigo) { ok -> alMensaje(if (ok) R.string.malla_region_enviada else R.string.malla_cambio_fallo) }
                        },
                    )
                }
            }
        }
    }

    // Posición: si el GPS está encendido, el nodo anuncia dónde está.
    if (c.posicion?.gps == Meshtastic.GPS_ENCENDIDO) {
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.malla_posicion_aviso), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = {
            malla.apagarPosicion { ok -> alMensaje(if (ok) R.string.malla_cambio_enviado else R.string.malla_cambio_fallo) }
        }) { Text(stringResource(R.string.malla_posicion_apagar)) }
    }

    // Nombre: el que anuncia a toda la malla; se ofrece uno neutro.
    Spacer(Modifier.height(6.dp))
    Text(stringResource(R.string.malla_nombre, c.nombreLargo, c.nombreCorto), style = MaterialTheme.typography.bodySmall)
    val (neutroLargo, _) = malla.nombreNeutro()
    if (c.nombreLargo != neutroLargo) {
        OutlinedButton(onClick = {
            malla.ponerNombreNeutro { ok -> alMensaje(if (ok) R.string.malla_cambio_enviado else R.string.malla_cambio_fallo) }
        }) { Text(stringResource(R.string.malla_nombre_neutro)) }
    }

    // Batería, firmware, aire y lo último oído.
    Spacer(Modifier.height(6.dp))
    c.bateria?.let { b ->
        Text(
            if (b > 100) stringResource(R.string.malla_enchufado) else stringResource(R.string.malla_bateria, b),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (c.firmware.isNotBlank()) Text(stringResource(R.string.malla_firmware, c.firmware), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val (usado, tope) = malla.transporte.aire()
    Text(stringResource(R.string.malla_aire, (usado / 1000).toInt(), (tope / 1000).toInt()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    malla.transporte.ultimoOido?.let { (peer, nodo, snr) ->
        Text(
            stringResource(R.string.malla_ultimo_oido, peer.take(8), "!" + nodo.toString(16), "%.1f".format(snr)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
