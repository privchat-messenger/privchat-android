package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import es.secureaudit.privchat.R
import es.secureaudit.privchat.cerca.EnPersona

/**
 * «Hablar en persona» a pantalla completa (petición del usuario, 28-09-2026):
 * antes era una hoja con un botón y, una vez encendido, había que ir al icono
 * a ver qué pasaba. Ahora una sola pantalla dice qué tiene este teléfono
 * —Wi-Fi, Bluetooth—, deja elegir por dónde buscar al contacto y, cuando os
 * encontráis, por dónde vais. Internet no sale: esto es para cuando no lo hay.
 */
@Composable
fun PantallaEnPersona(
    nombre: String,
    /** Hasta cuándo está encendido con este contacto; null = apagado. */
    hastaMs: Long?,
    via: EnPersona.Via,
    /** El medio del enlace vivo («red-local», «bluetooth-le») o null si aún no os habéis encontrado. */
    enlazadoPor: String?,
    /** Lo que hay delante es el Buzón del contacto, no el contacto (docs/diseno-buzon.md §5). */
    esSuBuzon: Boolean = false,
    wifi: Boolean,
    bluetooth: Boolean,
    permisoBluetooth: Boolean,
    redAqui: Pair<String, String>?,
    redAquiPosible: Boolean,
    redAquiFallo: Boolean,
    sinMedio: Boolean,
    onVia: (EnPersona.Via) -> Unit,
    onEncender: (EnPersona.Duracion) -> Unit,
    onApagar: () -> Unit,
    onCrearRedAqui: () -> Unit,
    onEncenderBluetooth: () -> Unit,
    onPermisoBluetooth: () -> Unit,
    onCerrar: () -> Unit,
) {
    val contexto = androidx.compose.ui.platform.LocalContext.current
    var duracion by remember {
        mutableStateOf(EnPersona.Duracion.de(es.secureaudit.privchat.chat.Preferences.enPersonaMinutos(contexto)))
    }
    val encendido = hastaMs != null && hastaMs > System.currentTimeMillis()
    val porWifi = enlazadoPor == EnPersona.MEDIO_RED
    val porBluetooth = enlazadoPor == EnPersona.MEDIO_BLE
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
                    Radar(buscando = encendido && enlazadoPor == null, enlazado = enlazadoPor != null)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        stringResource(R.string.en_persona_titulo, nombre),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            !encendido -> stringResource(R.string.en_persona_pantalla_off)
                            esSuBuzon && enlazadoPor != null -> stringResource(R.string.en_persona_por_buzon, nombre)
                            porWifi -> stringResource(R.string.en_persona_por_wifi)
                            porBluetooth -> stringResource(R.string.en_persona_por_bt)
                            else -> stringResource(R.string.en_persona_buscando, nombre)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enlazadoPor != null) colorVerificado else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (encendido) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.en_persona_activo, tiempoRestante(hastaMs!!)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (encendido && sinMedio && enlazadoPor == null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.en_persona_sin_medio),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                    }

                    // ---- Por dónde ----
                    Spacer(Modifier.height(20.dp))
                    Text(
                        stringResource(R.string.en_persona_via_titulo),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (v in EnPersona.Via.entries) {
                            FilterChip(
                                selected = via == v,
                                onClick = { onVia(v) },
                                label = {
                                    Text(
                                        stringResource(
                                            when (v) {
                                                EnPersona.Via.AUTOMATICA -> R.string.en_persona_via_auto
                                                EnPersona.Via.WIFI -> R.string.en_persona_via_wifi
                                                EnPersona.Via.BLUETOOTH -> R.string.en_persona_via_bt
                                            },
                                        ),
                                    )
                                },
                            )
                        }
                    }
                    Text(
                        if (via == EnPersona.Via.AUTOMATICA) stringResource(R.string.en_persona_via_auto_texto)
                        else stringResource(R.string.en_persona_via_uno_texto, nombre),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // ---- Wi-Fi ----
                    Spacer(Modifier.height(12.dp))
                    TarjetaVia(
                        icono = R.drawable.ic_wifi,
                        titulo = stringResource(R.string.en_persona_via_wifi),
                        enUso = porWifi,
                        apagada = via == EnPersona.Via.BLUETOOTH,
                    ) {
                        when {
                            redAqui != null -> {
                                Text(stringResource(R.string.en_persona_red_aqui_texto), style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    stringResource(R.string.en_persona_red_aqui_datos, redAqui.first, redAqui.second),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            wifi -> Text(stringResource(R.string.en_persona_wifi_si, nombre), style = MaterialTheme.typography.bodyMedium)
                            else -> {
                                Text(stringResource(R.string.en_persona_wifi_no), style = MaterialTheme.typography.bodyMedium)
                                if (redAquiPosible) {
                                    TextButton(onClick = onCrearRedAqui) { Text(stringResource(R.string.en_persona_red_aqui)) }
                                }
                            }
                        }
                        if (redAquiFallo && redAqui == null) {
                            Text(
                                stringResource(R.string.en_persona_red_aqui_fallo),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.en_persona_wifi_nota),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // ---- Bluetooth ----
                    Spacer(Modifier.height(10.dp))
                    TarjetaVia(
                        icono = R.drawable.ic_bluetooth,
                        titulo = stringResource(R.string.en_persona_via_bt),
                        enUso = porBluetooth,
                        apagada = via == EnPersona.Via.WIFI,
                    ) {
                        when {
                            !permisoBluetooth -> {
                                Text(stringResource(R.string.en_persona_bt_permiso), style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = onPermisoBluetooth) { Text(stringResource(R.string.en_persona_bt_dar_permiso)) }
                            }
                            !bluetooth -> {
                                Text(stringResource(R.string.en_persona_bt_no), style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = onEncenderBluetooth) { Text(stringResource(R.string.en_persona_bt_encender)) }
                            }
                            else -> Text(stringResource(R.string.en_persona_bt_si), style = MaterialTheme.typography.bodyMedium)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.en_persona_bt_nota),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (encendido && enlazadoPor == null) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.en_persona_no_aparece, nombre),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (!encendido) {
                        // ---- Cuánto ----
                        Spacer(Modifier.height(16.dp))
                        Text(
                            stringResource(R.string.en_persona_duracion),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        for (d in EnPersona.Duracion.entries) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { duracion = d }.padding(vertical = 2.dp),
                            ) {
                                RadioButton(selected = duracion == d, onClick = { duracion = d })
                                Text(
                                    stringResource(
                                        when (d) {
                                            EnPersona.Duracion.CUARTO -> R.string.en_persona_15
                                            EnPersona.Duracion.HORA -> R.string.en_persona_60
                                            EnPersona.Duracion.CUATRO_HORAS -> R.string.en_persona_240
                                        },
                                    ),
                                )
                            }
                        }
                        // La nota honesta: qué se ve mientras está encendido.
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.en_persona_texto),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                    if (encendido) {
                        OutlinedButton(onClick = onApagar, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.en_persona_apagar))
                        }
                    } else {
                        Button(onClick = { onEncender(duracion) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(painterResource(R.drawable.ic_en_persona), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.en_persona_encender))
                        }
                    }
                }
            }
        }
    }
}

/** El icono en un círculo: late mientras se busca, fijo y en color cuando os habéis encontrado. */
@Composable
private fun Radar(buscando: Boolean, enlazado: Boolean) {
    val pulso = rememberInfiniteTransition(label = "radar")
    val escala by pulso.animateFloat(
        initialValue = 1f,
        // Con animaciones reducidas (Ajustes → Apariencia o el sistema), quieto.
        targetValue = if (buscando && !animacionesReducidas()) 1.08f else 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "escala",
    )
    Box(
        Modifier
            .padding(top = 8.dp)
            .size(104.dp)
            .scale(escala)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (enlazado) 0.26f else 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_en_persona),
            contentDescription = null,
            tint = if (enlazado || buscando) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(52.dp),
        )
    }
}

/** Una vía (Wi-Fi o Bluetooth) con su estado; más tenue si la elección la deja fuera. */
@Composable
private fun TarjetaVia(
    icono: Int,
    titulo: String,
    enUso: Boolean,
    apagada: Boolean,
    contenido: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .alpha(if (apagada) 0.45f else 1f)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(icono),
                contentDescription = null,
                tint = if (enUso) colorVerificado else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(titulo, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (enUso) {
                Text(
                    stringResource(R.string.en_persona_en_uso),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colorVerificado)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        contenido()
    }
}
