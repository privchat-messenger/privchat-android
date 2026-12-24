package es.secureaudit.privchat.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.secureaudit.p2pmsg.storage.Copia
import es.secureaudit.privchat.Attachments
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.CopiaApp
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.chat.RestauracionUi
import es.secureaudit.privchat.copia.AjustesCopia
import es.secureaudit.privchat.copia.Completar
import es.secureaudit.privchat.copia.GestorCopia
import es.secureaudit.privchat.copia.Restaurador
import es.secureaudit.privchat.copia.ResultadoCopia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * La copia de seguridad periodica en la interfaz (docs/diseno-copia-periodica.md
 * §8): la tarjeta de «Mi identidad» con su flujo de configuracion, «Probar»,
 * «Triturar» y «Completar»; «Restaurar de una copia» en el arranque; la
 * tarjeta de restauracion en la lista; y la banda de cuarentena en el chat.
 *
 * Todo cuelga de [AccionesCopia], un objeto creado una vez en la raiz y
 * pasado tal cual: `ReadyApp` (MainActivity) esta en el limite de tamaño de
 * metodo y no admite lambdas nuevas (ver `PanicoUi.kt`).
 */
class AccionesCopia(
    private val context: Context,
    val services: PrivChatServices,
    private val scope: CoroutineScope,
    /** Restaurar en limpio: borrar todo, colocar la copia y recargar. Lo hace la raiz. */
    private val restaurarEnLimpio: (uri: Uri, frase: String, pin: String?, alTerminar: (String?) -> Unit) -> Unit,
) {
    val gestor: GestorCopia get() = services.copia
    val ajustes: AjustesCopia get() = gestor.ajustes

    /** Sube cada vez que algo cambia, para que la tarjeta relea los ajustes. */
    var version by mutableIntStateOf(0)
        private set

    /** El fichero elegido en el arranque para restaurar; null = sin dialogo. */
    var restaurarUri by mutableStateOf<Uri?>(null)

    /** El snackbar de la pantalla principal vive aqui: `ReadyApp` lo toma de aqui y no crea otro (tamaño de metodo). */
    val snackbar = androidx.compose.material3.SnackbarHostState()

    /** Algo corto para la persona, por el snackbar. */
    fun avisar(texto: String) { scope.launch { snackbar.showSnackbar(texto) } }

    /** El fichero elegido en el arranque: si no es una mudanza (`PCMV`), es una copia y va por su dialogo. true si se la quedo. */
    fun restaurarSiEsCopia(uri: Uri): Boolean {
        if (CopiaApp.esMudanza(context, uri)) return false
        restaurarUri = uri
        return true
    }

    fun cambio() { version++ }

    fun pedirRestaurar(uri: Uri) { restaurarUri = uri }

    fun comprobarPin(pin: String): Boolean = services.checkPin(pin)

    suspend fun generarFrase(): Pair<String, Copia.ClavePrivada> = withContext(Dispatchers.IO) {
        Copia.generar(Copia.medirParametros())
    }

    /** Activa la copia: guarda la mitad publica, la carpeta y los topes, y hace la primera. */
    suspend fun activar(privada: Copia.ClavePrivada, arbol: Uri, frecuenciaHoras: Int, conservar: Int, topeFichero: Long, topeTotal: Long): ResultadoCopia = withContext(Dispatchers.IO) {
        context.contentResolver.takePersistableUriPermission(arbol, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        // Primera vez o «Cambiar la frase»: las copias de la frase anterior
        // quedan aparte (la rotacion no las toca) y la tarjeta pregunta.
        gestor.cambiarFrase(privada.publica)
        privada.borrar()
        ajustes.carpeta = arbol.toString()
        ajustes.carpetaNombre = CopiaApp.nombreDeCarpeta(context, arbol)
        ajustes.frecuenciaHoras = frecuenciaHoras
        ajustes.conservar = conservar
        ajustes.topeFichero = topeFichero
        ajustes.topeTotal = topeTotal
        ajustes.configuradaEn = System.currentTimeMillis() / 1000
        val r = services.copiaSiToca(forzar = true) ?: ResultadoCopia.NoConfigurada
        cambio()
        r
    }

    suspend fun hacerAhora(): ResultadoCopia = withContext(Dispatchers.IO) {
        (services.copiaSiToca(forzar = true) ?: ResultadoCopia.NoConfigurada).also { cambio() }
    }

    suspend fun probar(frase: String): Result<GestorCopia.Comprobacion> = withContext(Dispatchers.IO) {
        runCatching {
            val destino = services.destinoCopia() ?: throw IllegalStateException("sin carpeta")
            gestor.probar(destino, frase)
        }.also { cambio() }
    }

    /** Tras cambiar la frase: tritura solo las copias hechas con la anterior. */
    suspend fun triturarAnteriores(): Int = withContext(Dispatchers.IO) {
        val destino = services.destinoCopia() ?: return@withContext 0
        gestor.triturarAnteriores(destino).also { cambio() }
    }

    suspend fun triturar(): Int = withContext(Dispatchers.IO) {
        val destino = services.destinoCopia() ?: return@withContext 0
        gestor.triturarCopias(destino).also { cambio() }
    }

    suspend fun cambiarCarpeta(arbol: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.takePersistableUriPermission(arbol, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        ajustes.olvidarAparato()
        ajustes.carpeta = arbol.toString()
        ajustes.carpetaNombre = CopiaApp.nombreDeCarpeta(context, arbol)
        cambio()
    }

    suspend fun guardarOpciones(frecuenciaHoras: Int, conservar: Int, topeFichero: Long, topeTotal: Long) = withContext(Dispatchers.IO) {
        ajustes.frecuenciaHoras = frecuenciaHoras
        ajustes.conservar = conservar
        ajustes.topeFichero = topeFichero
        ajustes.topeTotal = topeTotal
        cambio()
    }

    suspend fun desactivar() = withContext(Dispatchers.IO) {
        ajustes.olvidarTodo()
        cambio()
    }

    suspend fun mirar(uri: Uri, frase: String): Result<Restaurador.Vista> = withContext(Dispatchers.IO) {
        runCatching { CopiaApp.mirar(context, uri, frase) }
    }

    fun restaurar(uri: Uri, frase: String, pin: String?, alTerminar: (String?) -> Unit) = restaurarEnLimpio(uri, frase, pin, alTerminar)

    suspend fun completar(uri: Uri, frase: String, pin: String?): Result<Completar.Resumen> = withContext(Dispatchers.IO) {
        runCatching { CopiaApp.completar(context, services, uri, frase, pin) }.also { cambio() }
    }

    fun cerrarTarjetaRestauracion() {
        scope.launch { withContext(Dispatchers.IO) { runCatching { services.engine.cerrarTarjetaRestauracion() } } }
    }

    /** El texto de un resultado, para el snackbar. */
    fun describir(r: ResultadoCopia): String = when (r) {
        is ResultadoCopia.Hecha -> context.getString(R.string.copia_hecha, Attachments.tamanoLegible(r.bytes), ajustes.carpetaNombre ?: "") +
            if (r.excluidos > 0) " " + context.getString(R.string.copia_hecha_excluidos, r.excluidos, Attachments.tamanoLegible(r.bytesExcluidos)) else ""
        ResultadoCopia.SinCambios -> context.getString(R.string.copia_sin_cambios)
        ResultadoCopia.CarpetaAusente -> context.getString(R.string.copia_carpeta_ausente)
        ResultadoCopia.SinDireccionAun -> context.getString(R.string.copia_sin_direccion)
        ResultadoCopia.NoConfigurada -> context.getString(R.string.copia_no_configurada)
        is ResultadoCopia.Fallo -> context.getString(R.string.copia_fallo, textoDeErrorOGenerico(context, r.error))
    }

    fun errorDeFrase(e: Throwable?): String = when (e) {
        is Copia.FraseIncorrecta -> context.getString(R.string.copia_frase_incorrecta)
        is Copia.FraseMalFormada -> context.getString(R.string.copia_frase_mal_formada)
        is Completar.IdentidadDistinta -> context.getString(R.string.copia_otra_identidad)
        else -> context.getString(R.string.copia_fallo, e?.let { textoDeErrorOGenerico(context, it) }.orEmpty())
    }
}

internal fun fechaCorta(epochSegundos: Long): String =
    java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(epochSegundos * 1000))

private fun fechaYHora(epochSegundos: Long): String =
    java.text.SimpleDateFormat(es.secureaudit.p2pmsg.comun.FormatoDeHora.en("d MMM yyyy, HH:mm"), java.util.Locale.getDefault()).format(java.util.Date(epochSegundos * 1000))

private fun tope(bytes: Long, sinTope: String): String = if (bytes == 0L) sinTope else Attachments.tamanoLegible(bytes)

// ---------------- La tarjeta de «Mi identidad» (§8) ----------------

@Composable
fun TarjetaCopia(
    copia: AccionesCopia,
    hayPin: Boolean,
    onPonerPin: () -> Unit,
    /** En Mi perfil, el icono y el título en el color de la app, como las demás tarjetas (17-11). */
    icono: Int? = null,
) {
    // El resultado de cada gesto se pinta tambien dentro de la tarjeta: el
    // snackbar de la raiz vive en la lista y aqui no se veria («nada en silencio»).
    var aviso by remember { mutableStateOf<String?>(null) }
    val onMensaje: (String) -> Unit = { aviso = it; copia.avisar(it) }
    val scope = rememberCoroutineScope()
    val version = copia.version
    val ajustes = copia.ajustes
    val configurada = remember(version) { ajustes.configurada && ajustes.carpeta != null }
    // Restaurada de otra copia (o de otro aparato): la mitad publica vino con
    // la identidad y la frase sigue siendo la misma; lo que no viaja es la
    // carpeta, que es de este aparato. Se pide solo eso.
    val faltaCarpeta = remember(version) { ajustes.configurada && ajustes.carpeta == null }
    val elegirCarpeta = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) scope.launch {
            copia.cambiarCarpeta(uri)
            onMensaje(copia.describir(copia.hacerAhora()))
        }
    }
    var configurando by remember { mutableStateOf(false) }
    var probando by remember { mutableStateOf(false) }
    var triturando by remember { mutableStateOf(false) }
    var cambiando by remember { mutableStateOf(false) }
    var completando by remember { mutableStateOf(false) }
    var trabajando by remember { mutableStateOf(false) }
    var preguntarAnteriores by remember { mutableStateOf(false) }

    Card {
        if (icono != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconoDecorativo(icono, tam = 18.dp, tinte = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.copia_titulo), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }
        } else {
            Text(stringResource(R.string.copia_titulo), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(6.dp))
        if (faltaCarpeta) {
            Text(stringResource(R.string.copia_falta_carpeta, copia.ajustes.publica?.huella() ?: ""), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { elegirCarpeta.launch(null) }) { Text(stringResource(R.string.copia_carpeta_elegir)) }
            TextButton(onClick = { configurando = true }) { Text(stringResource(R.string.copia_frase_nueva)) }
        } else if (!configurada) {
            Text(stringResource(R.string.copia_no_configurada), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.copia_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            if (hayPin) {
                TextButton(onClick = { configurando = true }) { Text(stringResource(R.string.copia_configurar)) }
            } else {
                Text(stringResource(R.string.copia_necesita_pin), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onPonerPin) { Text(stringResource(R.string.mudanza_poner_pin)) }
            }
        } else {
            val ultima = remember(version) { ajustes.ultimaCopia }
            val carpeta = remember(version) { ajustes.carpetaNombre ?: "" }
            if (ultima > 0) {
                Text(stringResource(R.string.copia_ultima, fechaYHora(ultima), Attachments.tamanoLegible(ajustes.ultimaCopiaBytes), carpeta), style = MaterialTheme.typography.bodySmall)
            } else {
                Text(stringResource(R.string.copia_ninguna_aun, carpeta), style = MaterialTheme.typography.bodySmall)
            }
            val frecuencia = stringResource(if (ajustes.frecuenciaHoras >= 168) R.string.copia_frecuencia_semanal else R.string.copia_frecuencia_diaria).lowercase()
            Text(stringResource(R.string.copia_siguiente, frecuencia, ajustes.conservar), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val fallo = remember(version) { ajustes.falloDesde }
            if (fallo > 0) {
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.copia_sin_carpeta_desde, carpeta, fechaCorta(fallo)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            val error = remember(version) { ajustes.ultimoError }
            if (error != null && fallo == 0L) {
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.copia_ultimo_error, error), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            if (remember(version) { copia.gestor.sugerirProbar() }) {
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.copia_probar_sugerir), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            if (trabajando) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.copia_haciendo), style = MaterialTheme.typography.labelSmall)
                }
            } else {
                androidx.compose.foundation.layout.FlowRow {
                    TextButton(onClick = {
                        trabajando = true
                        scope.launch { val r = copia.hacerAhora(); trabajando = false; onMensaje(copia.describir(r)) }
                    }) { Text(stringResource(R.string.copia_hacer_ahora)) }
                    TextButton(onClick = { probando = true }, enabled = ultima > 0) { Text(stringResource(R.string.copia_probar)) }
                    TextButton(onClick = { cambiando = true }) { Text(stringResource(R.string.copia_cambiar)) }
                    TextButton(onClick = { triturando = true }, enabled = ultima > 0) { Text(stringResource(R.string.copia_triturar)) }
                    TextButton(onClick = { completando = true }) { Text(stringResource(R.string.copia_completar)) }
                }
            }
            Text(stringResource(R.string.copia_panico_nota), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val anteriores = remember(version) { ajustes.indiceAnterior.size }
            if (anteriores > 0) {
                Text(stringResource(R.string.copia_anteriores_quedan, anteriores), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        aviso?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }

    if (configurando) ConfigurarCopiaDialog(copia, onCerrar = { configurando = false }, onMensaje = onMensaje, onActivada = {
        if (copia.ajustes.indiceAnterior.isNotEmpty()) preguntarAnteriores = true
    })
    if (preguntarAnteriores) TriturarAnterioresDialog(copia, onCerrar = { preguntarAnteriores = false }, onMensaje = onMensaje)
    if (probando) ProbarCopiaDialog(copia, onCerrar = { probando = false }, onMensaje = onMensaje)
    if (triturando) TriturarCopiasDialog(copia, onCerrar = { triturando = false }, onMensaje = onMensaje)
    if (cambiando) CambiarCopiaDialog(copia, onCerrar = { cambiando = false }, onMensaje = onMensaje, onCambiarFrase = { cambiando = false; configurando = true })
    if (completando) CompletarCopiaDialog(copia, onCerrar = { completando = false }, onMensaje = onMensaje)
}

/** El flujo de §8: PIN → frase → tres palabras → carpeta → que va → primera copia. */
@Composable
private fun ConfigurarCopiaDialog(copia: AccionesCopia, onCerrar: () -> Unit, onMensaje: (String) -> Unit, onActivada: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var paso by remember { mutableIntStateOf(0) }
    var errorPin by remember { mutableStateOf<String?>(null) }
    var comprobandoPin by remember { mutableStateOf(false) }
    var frase by remember { mutableStateOf<String?>(null) }
    var privada by remember { mutableStateOf<Copia.ClavePrivada?>(null) }
    var generando by remember { mutableStateOf(false) }
    val posiciones = remember { (1..es.secureaudit.p2pmsg.storage.Frase.PALABRAS_PROPUESTAS).shuffled().take(3).sorted() }
    var respuestas by remember { mutableStateOf(listOf("", "", "")) }
    var intentos by remember { mutableIntStateOf(0) }
    var mal by remember { mutableStateOf(false) }
    var arbol by remember { mutableStateOf<Uri?>(null) }
    var frecuencia by remember { mutableIntStateOf(24) }
    var conservar by remember { mutableIntStateOf(3) }
    var topeFichero by remember { mutableStateOf(AjustesCopia.TOPE_FICHERO_POR_DEFECTO) }
    var topeTotal by remember { mutableStateOf(AjustesCopia.TOPE_TOTAL_POR_DEFECTO) }
    var haciendo by remember { mutableStateOf(false) }
    val pinMotivo = stringResource(R.string.copia_pin_motivo)
    val pinMal = stringResource(R.string.pin_wrong)

    val elegirCarpeta = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) { arbol = uri; paso = 4 }
    }

    fun generar() {
        generando = true
        scope.launch {
            val (f, p) = copia.generarFrase()
            privada?.borrar()
            frase = f
            privada = p
            generando = false
        }
    }

    when (paso) {
        0 -> ConfirmarConPinDialog(
            mensaje = pinMotivo, error = errorPin, comprobando = comprobandoPin,
            onDismiss = onCerrar,
            onConfirm = { pin ->
                comprobandoPin = true
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { copia.comprobarPin(pin) }
                    comprobandoPin = false
                    if (ok) { paso = 1; generar() } else errorPin = pinMal
                }
            },
        )
        1 -> AlertDialog(
            onDismissRequest = {},
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.copia_frase_titulo)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val f = frase
                    if (f == null || generando) {
                        CircularProgressIndicator()
                    } else {
                        SelectionContainer {
                            Column {
                                f.split(" ").forEachIndexed { i, palabra ->
                                    Text("${i + 1}. $palabra", style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.copia_frase_aviso), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton(enabled = frase != null && !generando, onClick = { paso = 2 }) { Text(stringResource(R.string.copia_frase_apuntada)) } },
            dismissButton = {
                Row {
                    TextButton(enabled = !generando, onClick = { generar() }) { Text(stringResource(R.string.copia_frase_otra)) }
                    TextButton(onClick = { privada?.borrar(); onCerrar() }) { Text(stringResource(R.string.cancel)) }
                }
            },
        )
        2 -> AlertDialog(
            onDismissRequest = {},
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.copia_comprobar_titulo)) },
            text = {
                Column {
                    Text(stringResource(R.string.copia_comprobar_cuerpo, posiciones[0], posiciones[1], posiciones[2]), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    for (i in 0..2) {
                        OutlinedTextField(
                            value = respuestas[i], singleLine = true,
                            onValueChange = { v -> respuestas = respuestas.toMutableList().also { it[i] = v } },
                            label = { Text(stringResource(R.string.copia_comprobar_palabra, posiciones[i])) },
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    if (mal) Text(stringResource(R.string.copia_comprobar_mal), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val palabras = frase!!.split(" ")
                    val bien = (0..2).all { es.secureaudit.p2pmsg.storage.Frase.palabrasDe(respuestas[it]).firstOrNull() == palabras[posiciones[it] - 1] }
                    if (bien) {
                        paso = 3
                    } else {
                        intentos++
                        mal = true
                        // Tres intentos; si no, se vuelve a enseñar la frase.
                        if (intentos >= 3) { intentos = 0; mal = false; respuestas = listOf("", "", ""); paso = 1 }
                    }
                }) { Text(stringResource(R.string.chat_save)) }
            },
            dismissButton = { TextButton(onClick = { privada?.borrar(); onCerrar() }) { Text(stringResource(R.string.cancel)) } },
        )
        3 -> AlertDialog(
            onDismissRequest = {},
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.copia_carpeta_titulo)) },
            text = { Text(stringResource(R.string.copia_carpeta_cuerpo), style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { elegirCarpeta.launch(null) }) { Text(stringResource(R.string.copia_carpeta_elegir)) } },
            dismissButton = { TextButton(onClick = { privada?.borrar(); onCerrar() }) { Text(stringResource(R.string.cancel)) } },
        )
        4 -> AlertDialog(
            onDismissRequest = {},
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.copia_que_titulo)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OpcionesCopia(frecuencia, conservar, topeFichero, topeTotal, { frecuencia = it }, { conservar = it }, { topeFichero = it }, { topeTotal = it })
                    if (haciendo) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.copia_haciendo), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !haciendo, onClick = {
                    haciendo = true
                    scope.launch {
                        val r = copia.activar(privada!!, arbol!!, frecuencia, conservar, topeFichero, topeTotal)
                        haciendo = false
                        onMensaje(copia.describir(r))
                        onCerrar()
                        onActivada()
                    }
                }) { Text(stringResource(R.string.copia_activar)) }
            },
            dismissButton = { TextButton(enabled = !haciendo, onClick = { privada?.borrar(); onCerrar() }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private val TOPES_FICHERO = listOf(10L shl 20, 25L shl 20, 100L shl 20, 0L)
private val TOPES_TOTAL = listOf(256L shl 20, 1L shl 30, 4L shl 30, 0L)

@Composable
private fun OpcionesCopia(
    frecuencia: Int, conservar: Int, topeFichero: Long, topeTotal: Long,
    onFrecuencia: (Int) -> Unit, onConservar: (Int) -> Unit, onTopeFichero: (Long) -> Unit, onTopeTotal: (Long) -> Unit,
) {
    val sinTope = stringResource(R.string.copia_sin_tope)
    Text(stringResource(R.string.copia_adjuntos_tope, tope(topeFichero, sinTope), tope(topeTotal, sinTope)), style = MaterialTheme.typography.bodySmall)
    androidx.compose.foundation.layout.FlowRow {
        for (t in TOPES_FICHERO) FilterChip(selected = topeFichero == t, onClick = { onTopeFichero(t) }, label = { Text(tope(t, sinTope)) }, modifier = Modifier.padding(end = 4.dp))
    }
    androidx.compose.foundation.layout.FlowRow {
        for (t in TOPES_TOTAL) FilterChip(selected = topeTotal == t, onClick = { onTopeTotal(t) }, label = { Text(tope(t, sinTope)) }, modifier = Modifier.padding(end = 4.dp))
    }
    Spacer(Modifier.height(6.dp))
    androidx.compose.foundation.layout.FlowRow {
        FilterChip(selected = frecuencia == 24, onClick = { onFrecuencia(24) }, label = { Text(stringResource(R.string.copia_frecuencia_diaria)) }, modifier = Modifier.padding(end = 4.dp))
        FilterChip(selected = frecuencia == 168, onClick = { onFrecuencia(168) }, label = { Text(stringResource(R.string.copia_frecuencia_semanal)) })
    }
    androidx.compose.foundation.layout.FlowRow {
        for (n in listOf(1, 3, 5, 10)) FilterChip(selected = conservar == n, onClick = { onConservar(n) }, label = { Text(stringResource(R.string.copia_conservar, n)) }, modifier = Modifier.padding(end = 4.dp))
    }
}

@Composable
private fun CambiarCopiaDialog(copia: AccionesCopia, onCerrar: () -> Unit, onMensaje: (String) -> Unit, onCambiarFrase: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val a = copia.ajustes
    var frecuencia by remember { mutableIntStateOf(a.frecuenciaHoras) }
    var conservar by remember { mutableIntStateOf(a.conservar) }
    var topeFichero by remember { mutableStateOf(a.topeFichero) }
    var topeTotal by remember { mutableStateOf(a.topeTotal) }
    var confirmarDesactivar by remember { mutableStateOf(false) }
    val elegirCarpeta = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) scope.launch { copia.cambiarCarpeta(uri); onCerrar() }
    }
    if (confirmarDesactivar) {
        AlertDialog(
            onDismissRequest = { confirmarDesactivar = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.copia_desactivar)) },
            text = { Text(stringResource(R.string.copia_desactivar_cuerpo), style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { scope.launch { copia.desactivar(); onCerrar() } }) { Text(stringResource(R.string.copia_desactivar), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmarDesactivar = false }) { Text(stringResource(R.string.cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.copia_cambiar)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OpcionesCopia(frecuencia, conservar, topeFichero, topeTotal, { frecuencia = it }, { conservar = it }, { topeFichero = it }, { topeTotal = it })
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { elegirCarpeta.launch(null) }) { Text(stringResource(R.string.copia_cambiar_carpeta)) }
                TextButton(onClick = onCambiarFrase) { Text(stringResource(R.string.copia_cambiar_frase)) }
                TextButton(onClick = { confirmarDesactivar = true }) { Text(stringResource(R.string.copia_desactivar), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { scope.launch { copia.guardarOpciones(frecuencia, conservar, topeFichero, topeTotal); onCerrar() } }) { Text(stringResource(R.string.chat_save)) } },
        dismissButton = { TextButton(onClick = onCerrar) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Un campo de frase de copia, con el error debajo. */
@Composable
private fun CampoFrase(frase: String, onCambio: (String) -> Unit, error: String?) {
    OutlinedTextField(
        value = frase, onValueChange = onCambio, minLines = 2,
        label = { Text(stringResource(R.string.copia_probar_frase)) },
        isError = error != null,
    )
    if (error != null) Text(error, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun ProbarCopiaDialog(copia: AccionesCopia, onCerrar: () -> Unit, onMensaje: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val res = LocalResources.current
    var frase by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.copia_probar)) },
        text = { Column { CampoFrase(frase, { frase = it }, error); if (trabajando) CircularProgressIndicator() } },
        confirmButton = {
            TextButton(enabled = !trabajando && frase.isNotBlank(), onClick = {
                trabajando = true
                scope.launch {
                    val r = copia.probar(frase)
                    trabajando = false
                    r.onSuccess {
                        onMensaje(res.getString(R.string.copia_probar_ok, fechaCorta(it.fechaSegundos), it.ficheros, Attachments.tamanoLegible(it.bytes)))
                        onCerrar()
                    }.onFailure { error = copia.errorDeFrase(it) }
                }
            }) { Text(stringResource(R.string.copia_probar)) }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Tras «Cambiar la frase»: ¿triturar las copias hechas con la anterior? Con
 * PIN, como «Triturar las copias». Si no, siguen abriendose con la frase vieja,
 * y se dice; la rotacion no las toca.
 */
@Composable
private fun TriturarAnterioresDialog(copia: AccionesCopia, onCerrar: () -> Unit, onMensaje: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val res = LocalResources.current
    val n = remember { copia.ajustes.indiceAnterior.size }
    var conPin by remember { mutableStateOf(false) }
    var errorPin by remember { mutableStateOf<String?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    val pinMal = stringResource(R.string.pin_wrong)
    if (conPin) {
        ConfirmarConPinDialog(
            mensaje = stringResource(R.string.copia_triturar_anteriores_cuerpo, n, copia.ajustes.carpetaNombre ?: ""),
            error = errorPin, comprobando = trabajando,
            onDismiss = { onMensaje(res.getString(R.string.copia_anteriores_quedan, n)); onCerrar() },
            onConfirm = { pin ->
                trabajando = true
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { copia.comprobarPin(pin) }
                    if (!ok) { trabajando = false; errorPin = pinMal; return@launch }
                    val borradas = copia.triturarAnteriores()
                    trabajando = false
                    onMensaje(res.getString(R.string.copia_triturar_hecho, borradas))
                    onCerrar()
                }
            },
        )
        return
    }
    AlertDialog(
        onDismissRequest = {},
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.copia_triturar_anteriores_titulo)) },
        text = { Text(stringResource(R.string.copia_triturar_anteriores_cuerpo, n, copia.ajustes.carpetaNombre ?: ""), style = MaterialTheme.typography.bodySmall) },
        confirmButton = { TextButton(onClick = { conPin = true }) { Text(stringResource(R.string.copia_triturar_anteriores_si), color = MaterialTheme.colorScheme.error) } },
        dismissButton = {
            TextButton(onClick = {
                onMensaje(res.getString(R.string.copia_anteriores_quedan, n))
                onCerrar()
            }) { Text(stringResource(R.string.copia_triturar_anteriores_no)) }
        },
    )
}

@Composable
private fun TriturarCopiasDialog(copia: AccionesCopia, onCerrar: () -> Unit, onMensaje: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val res = LocalResources.current
    var errorPin by remember { mutableStateOf<String?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    val pinMal = stringResource(R.string.pin_wrong)
    ConfirmarConPinDialog(
        mensaje = stringResource(R.string.copia_triturar_cuerpo, copia.ajustes.indice.size, copia.ajustes.carpetaNombre ?: ""),
        error = errorPin, comprobando = trabajando,
        onDismiss = onCerrar,
        onConfirm = { pin ->
            trabajando = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) { copia.comprobarPin(pin) }
                if (!ok) { trabajando = false; errorPin = pinMal; return@launch }
                val n = copia.triturar()
                trabajando = false
                onMensaje(res.getString(R.string.copia_triturar_hecho, n))
                onCerrar()
            }
        },
    )
}

/** «Completar desde una copia» (§5.2): fichero, frase y PIN; trae lo que falte sin tocar sesiones. */
@Composable
private fun CompletarCopiaDialog(copia: AccionesCopia, onCerrar: () -> Unit, onMensaje: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val res = LocalResources.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    var frase by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? -> if (u != null) uri = u }
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.copia_completar)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.copia_completar_cuerpo), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { elegir.launch(arrayOf("*/*")) }) { Text(if (uri == null) stringResource(R.string.copia_elegir_fichero) else uri!!.lastPathSegment ?: "") }
                CampoFrase(frase, { frase = it }, error)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = pin, onValueChange = { pin = it }, singleLine = true,
                    label = { Text(stringResource(R.string.mudanza_pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                if (trabajando) CircularProgressIndicator()
            }
        },
        confirmButton = {
            TextButton(enabled = !trabajando && uri != null && frase.isNotBlank() && pin.isNotBlank(), onClick = {
                trabajando = true
                error = null
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { copia.comprobarPin(pin) }
                    if (!ok) { trabajando = false; error = res.getString(R.string.pin_wrong); return@launch }
                    val r = copia.completar(uri!!, frase, pin)
                    trabajando = false
                    r.onSuccess {
                        var texto = res.getString(R.string.copia_completar_hecho, it.mensajes, it.adjuntos, it.agenda, it.contactos, it.fotos)
                        if (it.adjuntosNoTraidos > 0) texto += " " + res.getString(R.string.copia_completar_sin_clave, it.adjuntosNoTraidos)
                        onMensaje(texto)
                        onCerrar()
                    }.onFailure { error = copia.errorDeFrase(it) }
                }
            }) { Text(stringResource(R.string.copia_completar)) }
        },
        dismissButton = { TextButton(enabled = !trabajando, onClick = onCerrar) { Text(stringResource(R.string.cancel)) } },
    )
}

// ---------------- Restaurar en el arranque (§5.1) ----------------

/** Vive una vez en `ReadyApp`: enseña el dialogo de restaurar cuando hay un fichero elegido. */
@Composable
fun CopiaHost(copia: AccionesCopia) {
    val uri = copia.restaurarUri ?: return
    RestaurarCopiaDialog(copia, uri, onCerrar = { copia.restaurarUri = null })
}

@Composable
private fun RestaurarCopiaDialog(copia: AccionesCopia, uri: Uri, onCerrar: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var frase by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    var vista by remember { mutableStateOf<Restaurador.Vista?>(null) }
    var confirmado by remember { mutableStateOf(false) }
    val sinTope = stringResource(R.string.copia_sin_tope)
    AlertDialog(
        onDismissRequest = { if (!trabajando) onCerrar() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.copia_restaurar_titulo)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val v = vista
                if (v == null) {
                    Text(stringResource(R.string.copia_restaurar_frase), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    CampoFrase(frase, { frase = it }, error)
                } else {
                    val m = v.manifiesto
                    val dias = ((System.currentTimeMillis() / 1000 - m.fechaSegundos) / 86_400).toInt().coerceAtLeast(0)
                    Text(stringResource(R.string.copia_dentro_titulo, fechaCorta(m.fechaSegundos), stringResource(R.string.copia_hace_dias, dias), m.versionApp, m.plataforma), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.copia_dentro_recuento, m.peerId.take(8), m.recuento.contactos, m.recuento.grupos, m.recuento.canalesPropios + m.recuento.canalesSuscritos, m.recuento.canalesPropios, m.recuento.mensajes, m.recuento.adjuntos),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (m.adjuntosExcluidos > 0) {
                        Text(stringResource(R.string.copia_dentro_excluidos, m.adjuntosExcluidos, Attachments.tamanoLegible(m.bytesExcluidos)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.copia_dentro_aviso, fechaCorta(m.fechaSegundos), m.recuento.canalesPropios), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = confirmado, onCheckedChange = { confirmado = it })
                        Text(stringResource(R.string.copia_dentro_confirmar), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(R.string.copia_dentro_confirmar_nota), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.copia_dos_aparatos), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (m.conPin) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = pin, onValueChange = { pin = it }, singleLine = true,
                            label = { Text(stringResource(R.string.copia_pin_origen)) },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        )
                    }
                    if (error != null) Text(error!!, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                if (trabajando) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (vista == null) R.string.copia_restaurar_abrir else R.string.copia_restaurando), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        confirmButton = {
            if (vista == null) {
                TextButton(enabled = !trabajando && frase.isNotBlank(), onClick = {
                    trabajando = true
                    error = null
                    scope.launch {
                        val r = copia.mirar(uri, frase)
                        trabajando = false
                        r.onSuccess { vista = it }.onFailure { error = copia.errorDeFrase(it) }
                    }
                }) { Text(stringResource(R.string.copia_restaurar_abrir)) }
            } else {
                TextButton(enabled = !trabajando && confirmado && (!vista!!.manifiesto.conPin || pin.isNotBlank()), onClick = {
                    trabajando = true
                    error = null
                    copia.restaurar(uri, frase, pin.takeIf { it.isNotBlank() }) { fallo ->
                        trabajando = false
                        if (fallo == null) onCerrar() else error = fallo
                    }
                }) { Text(stringResource(R.string.copia_restaurar_boton)) }
            }
        },
        dismissButton = { TextButton(enabled = !trabajando, onClick = onCerrar) { Text(stringResource(R.string.cancel)) } },
    )
}

// ---------------- La tarjeta de restauracion en la lista (§5.1.7) ----------------

@Composable
fun TarjetaRestauracion(ui: RestauracionUi, onCerrar: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Card {
            Text(stringResource(R.string.copia_rest_titulo, fechaCorta(ui.fechaCopiaSegundos)), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.copia_rest_sesiones, ui.rehechas, ui.total), style = MaterialTheme.typography.bodySmall)
            if (ui.enCurso) Text(stringResource(R.string.copia_rest_en_curso), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (ui.pendientesMias > 0) Text(stringResource(R.string.copia_rest_pendientes_mias, ui.pendientesMias), style = MaterialTheme.typography.bodySmall)
            if (ui.esperando.isNotEmpty()) {
                Text(stringResource(R.string.copia_rest_esperando, ui.esperando.size, ui.esperando.joinToString(", ")), style = MaterialTheme.typography.bodySmall)
            }
            if (ui.canalesCortados > 0) Text(stringResource(R.string.copia_rest_canales, ui.canalesCortados), style = MaterialTheme.typography.bodySmall)
            if (ui.invitacionesRevocadas > 0) Text(stringResource(R.string.copia_rest_invitaciones, ui.invitacionesRevocadas), style = MaterialTheme.typography.bodySmall)
            if (ui.adjuntosExcluidos > 0) Text(stringResource(R.string.copia_rest_adjuntos, ui.adjuntosExcluidos, Attachments.tamanoLegible(ui.bytesExcluidos)), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onCerrar) { Text(stringResource(R.string.copia_rest_cerrar)) }
        }
    }
}

// ---------------- La banda de cuarentena en el chat (§8) ----------------

@Composable
fun BandaCuarentena(contact: ContactUi) {
    val portapapeles = LocalClipboardManager.current
    val texto = stringResource(R.string.copia_cuarentena_texto)
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(stringResource(R.string.copia_cuarentena_titulo), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(if (contact.puedoRehacerSesion) R.string.copia_cuarentena_mia else R.string.copia_cuarentena_suya, contact.nombreCorto),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        if (!contact.puedoRehacerSesion) {
            // Android 13+ ya enseña «copiado» por su cuenta al tocar el portapapeles.
            TextButton(onClick = { portapapeles.setText(AnnotatedString(texto)) }) {
                Text(stringResource(R.string.copia_cuarentena_avisar), fontSize = 13.sp)
            }
        }
    }
}
