package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.Attachments
import es.secureaudit.privchat.R
import es.secureaudit.privchat.cerca.EnPersona
import kotlinx.coroutines.delay

/** El icono de la cabecera mientras el modo está encendido con este contacto: con enlace, en el color primario. */
@Composable
fun IndicadorEnPersona(hastaMs: Long, enlazado: Boolean, onClick: () -> Unit) {
    // Repinta cada medio minuto para que el tiempo que queda no se quede viejo.
    var tic by remember { mutableStateOf(0) }
    LaunchedEffect(hastaMs) {
        while (true) {
            delay(30_000)
            tic++
        }
    }
    IconButton(onClick = onClick) {
        Icon(
            painter = painterResource(R.drawable.ic_en_persona),
            contentDescription = stringResource(R.string.en_persona_activo, tiempoRestante(hastaMs + tic * 0L)),
            tint = if (enlazado) colorVerificado else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** «42 min» o «3 h 10 min». */
@Composable
fun tiempoRestante(hastaMs: Long): String {
    val minutos = ((hastaMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0).toInt()
    return if (minutos >= 60) {
        stringResource(R.string.en_persona_tiempo_h_min, minutos / 60, minutos % 60)
    } else {
        stringResource(R.string.en_persona_tiempo_min, minutos)
    }
}

/**
 * La sección «En persona» de Ajustes (docs/diseno-sin-internet.md §7.1): qué
 * duración sale marcada al encender el modo. Se lee y se guarda aquí mismo,
 * como el aviso de batería: no hace falta pasearlo por la actividad.
 */
@Composable
fun AjusteEnPersona() {
    val contexto = androidx.compose.ui.platform.LocalContext.current
    var minutos by remember { mutableStateOf(es.secureaudit.privchat.chat.Preferences.enPersonaMinutos(contexto)) }
    // En su recuadro, como el resto de Ajustes: suelta quedaba distinta (visto por el usuario el 28-09).
    Card {
        SectionLabel(stringResource(R.string.en_persona_ajuste_titulo))
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.en_persona_ajuste_texto),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        for (d in EnPersona.Duracion.entries) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        minutos = d.minutos
                        es.secureaudit.privchat.chat.Preferences.setEnPersonaMinutos(contexto, d.minutos)
                    }
                    .padding(vertical = 2.dp),
            ) {
                RadioButton(
                    selected = minutos == d.minutos,
                    onClick = {
                        minutos = d.minutos
                        es.secureaudit.privchat.chat.Preferences.setEnPersonaMinutos(contexto, d.minutos)
                    },
                )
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
    }
}
