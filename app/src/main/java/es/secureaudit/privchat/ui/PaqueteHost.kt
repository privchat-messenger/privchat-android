package es.secureaudit.privchat.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.content.FileProvider
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.ContactUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Lo que la conversación puede pedir del paquete: abrir la pantalla con un contacto, o importar uno. */
class ControlPaquete internal constructor(
    val abrir: (ContactUi) -> Unit,
    val importar: () -> Unit,
)

/**
 * «Transportar mensajes» e «Importar paquete» (docs/diseno-sin-internet.md
 * §11), con sus lanzadores del sistema, su estado y sus pantallas. Vive aquí
 * y no en la actividad porque su función de composición ya pasaba del tope de
 * 64 KB de la JVM.
 *
 * El paquete se **sella** al elegir guardar o compartir, no al abrir la
 * pantalla: mirar lo que se llevaría no congela nada. Si se cierra sellado y
 * sin haberlo entregado a nadie, se anula y lo suyo vuelve a la cola de
 * internet.
 */
@Composable
fun rememberControlPaquete(
    engine: ChatEngine,
    nombreDe: (String) -> String?,
    snackbar: SnackbarHostState,
): ControlPaquete {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    var de by remember { mutableStateOf<ContactUi?>(null) }
    var resumen by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var creado by remember { mutableStateOf<ChatEngine.PaqueteCreado?>(null) }
    var fase by remember { mutableStateOf(FasePaquete.PREPARADO) }
    var ocupado by remember { mutableStateOf(false) }
    var recibido by remember { mutableStateOf<Triple<String?, Int, Int>?>(null) }
    val carpeta = remember { File(context.cacheDir, "paquetes") }

    suspend fun sellado(c: ContactUi): ChatEngine.PaqueteCreado? {
        creado?.let { return it }
        val nuevo = withContext(Dispatchers.IO) { runCatching { engine.crearPaquete(c.peerId) }.getOrNull() } ?: return null
        creado = nuevo
        if (fase == FasePaquete.PREPARADO) fase = FasePaquete.SELLADO
        return nuevo
    }

    fun anular() {
        val p = creado ?: return
        scope.launch { withContext(Dispatchers.IO) { runCatching { engine.anularPaquete(p.id) } } }
    }

    // CreateDocument: el usuario elige dónde (un USB, una carpeta). Si cancela,
    // el paquete sigue sellado y la pantalla abierta.
    val guardar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val p = creado
        if (uri == null || p == null) return@rememberLauncherForActivityResult
        scope.launch {
            ocupado = true
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(p.fichero) } != null }.getOrDefault(false)
            }
            ocupado = false
            if (ok) fase = FasePaquete.EN_CAMINO else snackbar.showSnackbar(res.getString(R.string.paquete_error_guardar))
        }
    }

    val importar = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { engine.importarPaquete(it) } }.getOrNull()
            }
            recibido = if (r == null) Triple(null, 0, 0) else Triple(nombreDe(r.peerId) ?: r.peerId.take(8), r.abiertos, r.nSobres)
        }
    }

    de?.let { c ->
        PaqueteScreen(
            nombre = c.name,
            resumen = resumen,
            fase = fase,
            ocupado = ocupado,
            onGuardar = {
                scope.launch {
                    if (sellado(c) == null) snackbar.showSnackbar(res.getString(R.string.paquete_nada, c.name))
                    else guardar.launch(res.getString(R.string.paquete_nombre))
                }
            },
            onCompartir = {
                scope.launch {
                    val p = sellado(c) ?: return@launch
                    val uri = withContext(Dispatchers.IO) {
                        runCatching {
                            carpeta.mkdirs()
                            val f = File(carpeta, res.getString(R.string.paquete_nombre))
                            f.writeBytes(p.fichero)
                            FileProvider.getUriForFile(context, "${context.packageName}.attachments", f)
                        }.getOrNull()
                    }
                    if (uri == null) {
                        snackbar.showSnackbar(res.getString(R.string.paquete_error_guardar))
                        return@launch
                    }
                    val envio = Intent(Intent.ACTION_SEND).apply {
                        type = "application/octet-stream"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(envio, res.getString(R.string.paquete_elegir_canal)))
                        fase = FasePaquete.EN_CAMINO
                    }
                }
            },
            onNoLlego = {
                anular()
                de = null
                creado = null
            },
            onCerrar = {
                // Sellado pero no entregado a nadie: lo suyo vuelve a la cola de internet.
                if (fase == FasePaquete.SELLADO) anular()
                de = null
                creado = null
            },
        )
    }
    recibido?.let { (nombre, abiertos, total) ->
        PaqueteRecibidoDialog(nombre, abiertos, total) { recibido = null }
    }

    return remember {
        ControlPaquete(
            abrir = { c ->
                runCatching { carpeta.deleteRecursively() }
                de = c
                creado = null
                fase = FasePaquete.PREPARADO
                resumen = null
                ocupado = true
                scope.launch {
                    resumen = withContext(Dispatchers.IO) { runCatching { engine.resumenPaquete(c.peerId) }.getOrNull() }
                    ocupado = false
                }
            },
            importar = { importar.launch(arrayOf("*/*")) },
        )
    }
}
