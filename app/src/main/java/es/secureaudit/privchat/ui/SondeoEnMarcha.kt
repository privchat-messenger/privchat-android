package es.secureaudit.privchat.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import es.secureaudit.privchat.chat.Canales
import kotlinx.coroutines.delay

/**
 * Si hay un sondeo del canal [canalId] en marcha —el de «Actualizar» o el de segundo plano—, para apagar el botón
 * mientras dura (O291). Un sondeo que no suelta su turno no lo deja apagado para siempre: pasado el plazo en que el
 * motor lo da por colgado, vuelve a encenderse.
 */
@Composable
fun sondeoEnMarcha(canales: Canales, canalId: String): Boolean {
    val enMarcha by canales.sondeando.collectAsState()
    val desde = enMarcha[canalId]
    var colgado by remember(canalId, desde) { mutableStateOf(false) }
    LaunchedEffect(canalId, desde) {
        if (desde != null) {
            delay(canales.loQueLeQuedaAlSondeoMs(canalId))
            colgado = true
        }
    }
    return desde != null && !colgado
}
