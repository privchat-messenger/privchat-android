package es.secureaudit.privchat.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import es.secureaudit.p2pmsg.storage.Mudanza
import es.secureaudit.privchat.Attachments
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.MudanzaApp
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.service.PrivChatService
import es.secureaudit.privchat.service.RetryWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * La mudanza de telefono (1.23.0, docs/diseno-mudanza-identidad.md) en la
 * pantalla: su estado, sus dos selectores del sistema y sus dos dialogos.
 *
 * Vivia dentro de `ReadyApp` (MainActivity) y se saco tal cual el 24-10-2026
 * al implementar la copia periodica: `ReadyApp` supero el tamaño maximo de
 * metodo de la JVM y esto era el bloque mas autonomo que quedaba dentro,
 * como antes lo fueron el paquete (`PaqueteHost`) y «En persona». Nada de lo
 * que hace cambio.
 *
 * Desde la copia periodica el selector de importar acepta las dos cosas: si
 * lo elegido no empieza por `PCMV` es una copia y va por [AccionesCopia].
 */
class ControlMudanza internal constructor(
    private val context: Context,
    private val services: PrivChatServices,
    private val scope: CoroutineScope,
    private val snackbar: SnackbarHostState,
    private val copia: AccionesCopia,
    private val onSetServiceWanted: (Boolean) -> Unit,
    private val onImportarMudanza: (uri: Uri, frase: String, pin: String, alTerminar: (String?) -> Unit) -> Unit,
) {
    var exportando by mutableStateOf(false)
    var importando by mutableStateOf(false)
    private var uri by mutableStateOf<Uri?>(null)
    private var resumen by mutableStateOf<String?>(null)
    private var error by mutableStateOf<String?>(null)
    private var trabajando by mutableStateOf(false)
    private var pendiente by mutableStateOf<Triple<String, String, Boolean>?>(null)
    private var exportadaEn by mutableStateOf(Preferences.ultimaExportacion(context))

    internal lateinit var guardar: ManagedActivityResultLauncher<String, Uri?>
    internal lateinit var elegir: ManagedActivityResultLauncher<Array<String>, Uri?>

    fun exportar() { exportando = true }
    fun importar() { importando = true }

    /** Fecha legible de la ultima exportacion, o null. */
    fun exportadaEnTexto(): String? = exportadaEn?.let { fechaCorta(it) }

    /**
     * Cambiar de idea es legitimo, y tiene su precio dicho en la tarjeta: el
     * fichero que se hizo deja de servir, porque a partir de aqui este
     * telefono avanza y aquel estado no.
     */
    fun olvidarExportacion() {
        Preferences.olvidarExportacion(context)
        exportadaEn = null
        onSetServiceWanted(true)
    }

    // CreateDocument: el usuario elige donde se guarda. La app no manda el
    // fichero a ningun sitio, y por eso no hay aqui ningun camino de red.
    internal fun alGuardar(destino: Uri?) {
        val datos = pendiente
        pendiente = null
        if (destino == null || datos == null) return
        scope.launch {
            val (pin, frase, conMensajes) = datos
            val resultado = withContext(Dispatchers.IO) {
                runCatching {
                    MudanzaApp.exportar(context, pin, frase.toCharArray(), conMensajes, destino, services.engine.peerId.take(8)) {
                        services.estadoChats.borrarBorradores()
                        // El monedero viaja entero: cerrado, con su caché ya en disco.
                        kotlinx.coroutines.runBlocking { services.monedero.cerrar() }
                    }
                }
            }
            val fallo = resultado.exceptionOrNull()
            if (fallo == null) {
                // El telefono viejo SE PARA. Lo enseño la prueba por Tor
                // real: si sigue funcionando, su ratchet avanza y la copia
                // exportada se queda vieja, con lo que el telefono nuevo
                // importa un estado anterior al del contacto y **ningun
                // lado puede descifrar al otro**. Decirlo no basta: el
                // hueco se abre solo, entre exportar y encender el otro.
                withContext(Dispatchers.IO) {
                    PrivChatService.stop(context)
                    RetryWorker.cancel(context)
                }
                onSetServiceWanted(false)
                exportadaEn = Preferences.ultimaExportacion(context)
                snackbar.showSnackbar(context.getString(R.string.mudanza_hecha, Attachments.tamanoLegible(resultado.getOrDefault(0L))))
            } else {
                Log.w("PrivChatUi", "Mudanza fallida", fallo)
                snackbar.showSnackbar(context.getString(R.string.mudanza_error, textoDeErrorOGenerico(context, fallo)))
            }
        }
    }

    internal fun alElegir(elegido: Uri?) {
        // Una copia periodica no lleva magia (docs/diseno-copia-periodica.md
        // §3.3): si no es «PCMV», es una copia y va por su dialogo.
        if (elegido != null && copia.restaurarSiEsCopia(elegido)) {
            importando = false
        } else if (elegido != null) {
            uri = elegido
            resumen = null
            error = null
        }
    }

    @Composable
    fun Dialogos() {
        if (exportando) {
            ExportarMudanzaDialog(
                onCerrar = { exportando = false },
                onExportar = { pin, frase, conMensajes ->
                    exportando = false
                    pendiente = Triple(pin, frase, conMensajes)
                    guardar.launch("privchat-${services.engine.peerId.take(8)}.privchat-mudanza")
                },
            )
        }
        if (importando) {
            ImportarMudanzaDialog(
                resumen = resumen,
                error = error,
                trabajando = trabajando,
                ficheroElegido = uri != null,
                onCerrar = {
                    importando = false
                    uri = null
                    resumen = null
                    error = null
                },
                onElegirFichero = { elegir.launch(arrayOf("*/*")) },
                onMirar = { frase ->
                    val u = uri ?: return@ImportarMudanzaDialog
                    trabajando = true
                    error = null
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { MudanzaApp.mirar(context, u, frase.toCharArray()) } }
                        trabajando = false
                        val m = r.getOrNull()
                        if (m == null) {
                            error = when (r.exceptionOrNull()) {
                                is Mudanza.FraseIncorrecta -> context.getString(R.string.mudanza_frase_incorrecta)
                                is Mudanza.MudanzaDeVersionAnterior -> context.getString(R.string.mudanza_version_anterior)
                                else -> context.getString(R.string.mudanza_error, r.exceptionOrNull()?.let { textoDeErrorOGenerico(context, it) }.orEmpty())
                            }
                        } else {
                            resumen = context.getString(
                                R.string.mudanza_importar_resumen,
                                fechaCorta(m.fechaSegundos), m.versionApp, m.peerId, m.ficheros.size, Attachments.tamanoLegible(m.bytesTotales),
                            ) + " " + context.getString(if (m.conMensajes) R.string.mudanza_importar_con_mensajes else R.string.mudanza_importar_sin_mensajes)
                        }
                    }
                },
                onImportar = { frase, pin ->
                    val u = uri ?: return@ImportarMudanzaDialog
                    trabajando = true
                    error = null
                    onImportarMudanza(u, frase, pin) { fallo ->
                        trabajando = false
                        if (fallo == null) importando = false else error = fallo
                    }
                },
            )
        }
    }
}

@Composable
fun rememberControlMudanza(
    services: PrivChatServices,
    scope: CoroutineScope,
    snackbar: SnackbarHostState,
    copia: AccionesCopia,
    onSetServiceWanted: (Boolean) -> Unit,
    onImportarMudanza: (uri: Uri, frase: String, pin: String, alTerminar: (String?) -> Unit) -> Unit,
): ControlMudanza {
    val context = LocalContext.current
    val control = remember(services) { ControlMudanza(context, services, scope, snackbar, copia, onSetServiceWanted, onImportarMudanza) }
    control.guardar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { control.alGuardar(it) }
    // OpenDocument y no GetContent: es el unico que da un permiso de lectura
    // que sobrevive al proceso, como en el resto de la app.
    control.elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { control.alElegir(it) }
    return control
}
