package es.secureaudit.privchat.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import es.secureaudit.p2pmsg.transport.TorStatus
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.chat.VersionNueva
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Dispara la comprobacion de version nueva del APK directo (lote de
 * endurecimiento, punto 4; [VersionNueva]) cuando Tor se publica: antes no
 * hay circuito y la peticion nunca va por la red directa. Fuera de
 * `ReadyApp` porque esa funcion roza el tamaño maximo de un metodo; la
 * tarjeta la pinta `ContactsScreen` leyendo [VersionNueva.aviso].
 */
@Composable
fun ComprobadorVersionNueva(torStatus: TorStatus, services: PrivChatServices) {
    val context = LocalContext.current
    // Lo que ya se sabia (de ayer, por ejemplo) se enseña sin esperar a Tor.
    LaunchedEffect(Unit) { VersionNueva.refrescar(context) }
    LaunchedEffect(torStatus) {
        if (torStatus is TorStatus.Online) {
            withContext(Dispatchers.IO) { runCatching { VersionNueva.comprobarSiToca(context, services) } }
        }
    }
}
