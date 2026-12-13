package es.secureaudit.privchat.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import es.secureaudit.p2pmsg.transport.Moat
import es.secureaudit.p2pmsg.transport.TorStatus
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.chat.Puentes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Los puentes y la prueba del circuito onion de Ajustes → Red, sacados de
 * `ReadyApp` (MainActivity) en la 2.22.0 **por tamaño**: ese método estaba a
 * unos cientos de bytes del tope de 64 KB de la JVM, y estos nueve estados,
 * sus dos efectos y sus cuatro lambdas con capturas eran de lo más pesado que
 * tenía dentro. El comportamiento es exactamente el de antes, línea por línea:
 * lo que cambia es dónde vive el código, no lo que hace.
 */
class EstadoPuentes(
    private val services: PrivChatServices,
    private val scope: CoroutineScope,
    private val context: Context,
) {
    var onionTestResult by mutableStateOf<String?>(null)
    var onionTestOk by mutableStateOf<Boolean?>(null)

    // Los puentes viven en la base cifrada, asi que leerlos es E/S: se cargan
    // al entrar y se mantienen aqui mientras dure la pantalla.
    var bridges by mutableStateOf("")
    var bridgesResult by mutableStateOf<String?>(null)
    var bridgesBusy by mutableStateOf(false)
    var bridgesInUse by mutableIntStateOf(0)
    var bridgesFetching by mutableStateOf(false)

    // Conjunto ampliado que devuelve el fetch de moat; null salvo justo despues
    // de un fetch con exito. El dialogo lo vuelca en el campo al verlo cambiar.
    var bridgesSuggestion by mutableStateOf<String?>(null)

    // Se lee del APK una sola vez: no cambia mientras la app vive.
    val bridgesBuiltIn: String = Puentes.incorporados(context)

    internal var autopruebaHecha = false

    val onTestOnion: () -> Unit = {
        onionTestResult = context.getString(R.string.onion_testing)
        scope.launch {
            val ok = withContext(Dispatchers.IO) { services.testOnionCircuit() }
            onionTestOk = ok
            onionTestResult = if (ok) {
                context.getString(R.string.onion_test_ok)
            } else {
                context.getString(R.string.onion_test_failed)
            }
        }
    }

    val onFetchBridges: (String) -> Unit = { base ->
        bridgesFetching = true
        bridgesSuggestion = null
        scope.launch {
            val res = withContext(Dispatchers.IO) { services.buscarMasPuentes(base) }
            bridgesFetching = false
            if (res == null) {
                bridgesResult = context.getString(R.string.bridges_fetch_failed)
            } else {
                val (ampliado, via) = res
                bridgesSuggestion = ampliado
                bridgesResult = context.getString(
                    if (via == Moat.Via.TOR) {
                        R.string.bridges_fetch_ok_tor
                    } else {
                        R.string.bridges_fetch_ok_direct
                    },
                )
            }
        }
    }

    val onSaveBridges: (String) -> Unit = { lineas ->
        bridgesBusy = true
        bridgesResult = context.getString(R.string.bridges_restarting)
        scope.launch {
            // Reiniciar Tor bloquea todo el bootstrap; de ahi el
            // estado de ocupado, que ademas impide cerrar el dialogo a
            // medias y dejar al usuario sin saber como acabo.
            val estado = withContext(Dispatchers.IO) { services.guardarPuentes(lineas) }
            // Lo mismo que quedo guardado: un puente por linea aunque
            // se pegara todo junto (fallo 16).
            bridges = Puentes.normaliza(lineas)
            // «Sigue arrancando» no es «no se pudo conectar», y
            // decirlo mal aqui seria lo de siempre: dejar a quien
            // esquiva censura creyendo algo que no es. Desde el arreglo
            // del fallo 71 esto pasa de verdad: si Tor estaba arrancando
            // con la configuracion anterior, ese arranque no se puede
            // cancelar, asi que los puentes nuevos quedan guardados y se
            // usan en cuanto ese intento acabe o se reabra la app.
            if (estado is TorStatus.Bootstrapping) {
                bridgesBusy = false
                bridgesResult = context.getString(R.string.bridges_restart_pending)
                return@launch
            }
            if (estado !is TorStatus.Online) {
                bridgesBusy = false
                bridgesResult = context.getString(R.string.bridges_restarted_failed)
                return@launch
            }
            // Que arti diga "online" **no** significa que se pueda pasar
            // por ahi. Comprobado con un puente en 198.51.100.42, que es
            // una direccion de documentacion y no existe: arti cargo el
            // directorio de su cache, dijo bootstrapped en tres segundos
            // y publico el servicio onion, mientras los circuitos
            // fallaban en bucle por detras. Anunciar exito con eso seria
            // dejar a alguien creyendo que ha esquivado la censura.
            //
            // La unica respuesta honesta es la que ya usa la pantalla de
            // identidad: mandarse un paquete a uno mismo por el circuito
            // onion y ver si vuelve.
            // Y antes de nada, cuantos puentes acepto arti de verdad.
            // Kotlin solo mira la forma de la linea; arti valida la
            // huella. Comprobado: una huella de 50 caracteres paso el
            // filtro de aqui, arti la rechazo y salio por Tor directo
            // mientras la pantalla decia "1 puente utilizable". Quien
            // configura un puente para esquivar censura no puede
            // enterarse de eso por un log.
            val enUso = withContext(Dispatchers.IO) { services.puentesEnUso() }
            bridgesInUse = enUso
            if (lineas.isNotBlank() && enUso == 0) {
                bridgesBusy = false
                bridgesResult = context.getString(R.string.bridges_none_applied)
                return@launch
            }
            bridgesResult = context.getString(R.string.bridges_checking)
            val vuelve = withContext(Dispatchers.IO) { services.testOnionCircuit() }
            bridgesBusy = false
            bridgesResult = context.getString(
                when {
                    !vuelve -> R.string.bridges_circuit_unknown
                    enUso > 0 -> R.string.bridges_circuit_ok
                    else -> R.string.bridges_circuit_ok_direct
                },
            )
        }
    }

    val onCloseBridges: () -> Unit = { bridgesResult = null; bridgesSuggestion = null }
}

/**
 * El estado de los puentes con sus dos efectos de siempre, ligados a
 * [torStatus] como cuando vivían en `ReadyApp`.
 */
@Composable
fun rememberEstadoPuentes(services: PrivChatServices, scope: CoroutineScope, torStatus: TorStatus): EstadoPuentes {
    val context = LocalContext.current
    val res = LocalResources.current
    val e = remember(services) { EstadoPuentes(services, scope, context) }
    // Con clave en torStatus, no una sola vez: durante el bootstrap arti aun
    // no tiene handle y puentesEnUso devuelve 0, asi que una lectura unica
    // hecha en ese momento dejaba la tarjeta diciendo "configurado pero no
    // funciona" en rojo para siempre, aunque Tor terminara de arrancar con los
    // puentes en uso. Al pasar a Online se vuelve a preguntar y la tarjeta se
    // corrige sola.
    LaunchedEffect(torStatus) {
        withContext(Dispatchers.IO) {
            runCatching { services.puentes() }.getOrNull()?.let { e.bridges = it }
            e.bridgesInUse = runCatching { services.puentesEnUso() }.getOrDefault(0)
        }
    }
    // Autoprueba una sola vez por sesion, en cuanto el servicio se publica.
    //
    // No sustituye al boton: la prueba manual es la que destapo el caso real
    // —servicio publicado de verdad desde hacia dias, y aun asi ningun paquete
    // volvia porque Android estaba estrangulando el proceso— y forzarla sigue
    // siendo la unica forma de comprobarlo cuando a uno le da la sospecha.
    //
    // Lo que anade es que ese caso salte solo. "Publicado" y "alcanzable" son
    // dos cosas distintas y las dos pueden ser ciertas por separado; hasta
    // ahora la app solo enseñaba la primera.
    LaunchedEffect(torStatus) {
        if (torStatus is TorStatus.Online && !e.autopruebaHecha) {
            e.autopruebaHecha = true
            e.onionTestResult = res.getString(R.string.onion_testing)
            val ok = withContext(Dispatchers.IO) { services.testOnionCircuit() }
            e.onionTestOk = ok
            e.onionTestResult = res.getString(
                if (ok) R.string.onion_test_ok else R.string.onion_test_failed,
            )
        }
    }
    return e
}
