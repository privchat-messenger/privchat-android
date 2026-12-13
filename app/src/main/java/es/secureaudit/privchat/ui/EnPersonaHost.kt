package es.secureaudit.privchat.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import es.secureaudit.privchat.R
import es.secureaudit.privchat.cerca.EnPersona
import es.secureaudit.privchat.chat.ContactUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lo que la conversación puede pedir de «En persona»: abrir su pantalla con un contacto. */
class ControlEnPersona internal constructor(val abrir: (ContactUi) -> Unit)

/**
 * La pantalla de «Hablar en persona» con todo lo que necesita: el estado del
 * transporte, la red creada aquí, los permisos de Bluetooth, encender el
 * Bluetooth y crear el punto de acceso. Vive aquí y no en la actividad, como
 * el paquete ([rememberControlPaquete]): la función de la actividad ya está
 * en el tope de tamaño de la JVM.
 */
@Composable
fun rememberControlEnPersona(enPersona: EnPersona, snackbar: SnackbarHostState): ControlEnPersona {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    var de by remember { mutableStateOf<ContactUi?>(null) }
    var via by remember { mutableStateOf(enPersona.via) }
    var wifi by remember { mutableStateOf(false) }
    var bluetooth by remember { mutableStateOf(false) }
    var permisoBle by remember { mutableStateOf(enPersona.tienePermisosBle()) }
    var redAquiFallo by remember { mutableStateOf(false) }
    var pendiente by remember { mutableStateOf<Pair<ContactUi, EnPersona.Duracion>?>(null) }
    val estado by enPersona.estado.collectAsState()
    val redAqui by enPersona.redAquiFlujo.collectAsState()

    fun encender(c: ContactUi, d: EnPersona.Duracion) {
        enPersona.elegirVia(via)
        if (!enPersona.encender(c.peerId, c.address, d)) {
            scope.launch { snackbar.showSnackbar(res.getString(R.string.en_persona_sin_claves, c.name)) }
        }
    }

    val permisosBle = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        permisoBle = enPersona.tienePermisosBle()
        // Con o sin Bluetooth: la red local va igual.
        pendiente?.let { (c, d) -> encender(c, d) }
        pendiente = null
        enPersona.refrescarMedios()
    }
    val encenderBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        bluetooth = enPersona.bluetoothEncendido()
        enPersona.refrescarMedios()
    }
    val crearRedAqui: () -> Unit = {
        redAquiFallo = false
        enPersona.crearRedAqui(alListo = { redAquiFallo = false }, alFallo = { redAquiFallo = true })
    }
    val permisoRedAqui = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { concedido ->
        // Sin el permiso no hay red: se dice en la pantalla, no se calla (fallo 83).
        if (concedido) crearRedAqui() else redAquiFallo = true
    }

    de?.let { c ->
        // Lo que no avisa por sí solo (la wifi, el Bluetooth): se mira cada segundo y medio mientras la pantalla está abierta.
        LaunchedEffect(c.peerId) {
            while (true) {
                wifi = enPersona.enUnaWifi()
                bluetooth = enPersona.bluetoothEncendido()
                permisoBle = enPersona.tienePermisosBle()
                delay(1_500)
            }
        }
        val hasta = estado.objetivos.firstOrNull { it.direccion == c.address && !it.invitacion }?.hastaMs
        PantallaEnPersona(
            nombre = c.name,
            hastaMs = hasta,
            via = via,
            enlazadoPor = c.address?.let { estado.viaDe[it] },
            esSuBuzon = c.address?.let { it in estado.buzones } == true,
            wifi = wifi,
            bluetooth = bluetooth,
            permisoBluetooth = permisoBle,
            redAqui = redAqui,
            redAquiPosible = enPersona.redAquiPosible,
            redAquiFallo = redAquiFallo,
            sinMedio = estado.sinMedio,
            onVia = { v ->
                via = v
                enPersona.elegirVia(v)
            },
            onEncender = { d ->
                if (via != EnPersona.Via.WIFI && !enPersona.tienePermisosBle()) {
                    pendiente = c to d
                    permisosBle.launch(EnPersona.PERMISOS_BLE)
                } else {
                    encender(c, d)
                }
            },
            onApagar = { c.address?.let { enPersona.apagar(it) } },
            onCrearRedAqui = {
                if (enPersona.tienePermisoRedAqui()) crearRedAqui()
                else permisoRedAqui.launch(android.Manifest.permission.NEARBY_WIFI_DEVICES)
            },
            onEncenderBluetooth = {
                runCatching { encenderBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
            },
            onPermisoBluetooth = { permisosBle.launch(EnPersona.PERMISOS_BLE) },
            onCerrar = { de = null },
        )
    }

    return remember { ControlEnPersona(abrir = { c -> de = c }) }
}
