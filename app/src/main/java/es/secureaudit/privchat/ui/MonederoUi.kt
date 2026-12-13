package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import es.secureaudit.p2pmsg.monero.MoneroExcepcion
import es.secureaudit.p2pmsg.monero.MovimientoMonero
import es.secureaudit.p2pmsg.monero.RedMonero
import es.secureaudit.p2pmsg.monero.ServicioMonedero
import es.secureaudit.p2pmsg.protocol.PagoPayload
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.AppServices
import java.math.BigDecimal
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * El monedero de Monero en Android (docs/diseno-monedero-monero.md §6): una
 * pantalla entera con la forma de «Mapas» y «Mi Buzón». Lo que hace la pantalla
 * lo decide `ServicioMonedero` (nucleo); aquí solo se pinta y se pregunta.
 *
 * Toda ventana del monedero lleva FLAG_SECURE (no solo la semilla: el saldo y
 * las direcciones también son de la persona), con `SecureFlagPolicy.SecureOn`
 * de Compose: la ventana de un Dialog no es la de la Activity y el ajuste
 * global no la cubre. Buscar la ventana a mano (el patrón de `VisorUnaVez`) no
 * la protegía: lo enseñó `dumpsys window` en el AVD.
 * Abrir la pantalla abre el monedero y lo sincroniza; salir lo cierra (D6).
 */

// ---------------- importes ----------------

private val ATOMICAS = BigDecimal(RedMonero.ATOMICAS_POR_XMR)

/** 1 500 000 000 000 → «1.5»; sin ceros de más, con punto, como lo escribe Monero. */
internal fun formatoXmr(atomicas: Long): String =
    BigDecimal(atomicas).divide(ATOMICAS).stripTrailingZeros().toPlainString()

/** «0,5» o «0.5» → atómicas; null si no es un importe válido (más de 12 decimales, negativo, cero). */
internal fun leerXmr(texto: String): Long? = runCatching {
    val t = texto.trim().replace(',', '.')
    if (t.isEmpty() || t.count { it == '.' } > 1 || t.any { !it.isDigit() && it != '.' }) return null
    val v = BigDecimal(t).multiply(ATOMICAS)
    if (v.signum() <= 0 || v.stripTrailingZeros().scale() > 0) return null
    v.longValueExact()
}.getOrNull()

/** Lo que trae un QR de cobro: `monero:<dirección>?tx_amount=0.5` o la dirección sola. */
internal fun leerQrMonero(texto: String): Pair<String, Long?> {
    val sin = texto.trim().removePrefix("monero:")
    val direccion = sin.substringBefore('?')
    val importe = sin.substringAfter('?', "").split('&')
        .firstOrNull { it.startsWith("tx_amount=") }?.substringAfter('=')?.let(::leerXmr)
    return direccion to importe
}

// ---------------- piezas ----------------

@Composable
private fun TarjetaMonedero(titulo: String? = null, contenido: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
    ) {
        if (titulo != null) {
            Text(titulo, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
        }
        contenido()
    }
}

/** La pantalla entera: «Cerrar» arriba, el icono, el título y debajo [contenido]. */
@Composable
private fun PantallaMonederoBase(titulo: String, subtitulo: String?, onCerrar: () -> Unit, contenido: @Composable () -> Unit) {
    Dialog(onDismissRequest = onCerrar, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onCerrar) { Text(stringResource(R.string.en_persona_cerrar)) }
                }
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(80.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_monedero), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(titulo, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    if (subtitulo != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(subtitulo, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(16.dp))
                    contenido()
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

/** El texto de un fallo del monedero, nunca un genérico. */
@Composable
private fun textoFallo(e: Throwable): String = when ((e as? MoneroExcepcion)?.codigo) {
    MoneroExcepcion.SIN_RED -> stringResource(R.string.monedero_err_sin_red)
    MoneroExcepcion.FONDOS -> stringResource(R.string.monedero_err_fondos)
    MoneroExcepcion.DIRECCION -> stringResource(R.string.monedero_err_direccion)
    MoneroExcepcion.NO_PREPARADO -> stringResource(R.string.monedero_err_en_vuelo)
    MoneroExcepcion.CONTRASENA -> stringResource(R.string.monedero_err_contrasena)
    MoneroExcepcion.COMISION -> stringResource(R.string.monedero_err_comision)
    else -> stringResource(R.string.monedero_err_otro, e.message ?: e.javaClass.simpleName)
}

private fun fecha(s: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s * 1000))

private fun numero(n: Long): String = java.text.NumberFormat.getIntegerInstance().format(n)

/** Por encima de esto se enseña «bloque X de Y» (una vuelta normal trae uno o dos). */
private const val BLOQUES_PARA_CONTADOR = 20L

/**
 * Pide el PIN si la app lo tiene; sin PIN, una confirmación sola (quien no
 * puso PIN no tiene otra barrera en el teléfono).
 *
 * [accion] corre en [alcance], el de la pantalla que abrió el diálogo y **no** uno
 * del propio diálogo: [onDismiss] lo saca de la composición, y con él se
 * cancelaría lo que acaba de empezar. Así, ver la semilla y borrar no hacían
 * nada, y un envío podía cortarse a medias sin enseñar el resultado.
 */
@Composable
internal fun ConfirmarConPinSiHay(
    mensaje: String,
    mensajeSinPin: String,
    alcance: CoroutineScope,
    onDismiss: () -> Unit,
    accion: suspend () -> Unit,
) {
    val s = AppServices.current() ?: return onDismiss()
    val ambito = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var comprobando by remember { mutableStateOf(false) }
    val txtMal = stringResource(R.string.pin_wrong)
    if (s.pinEnabled()) {
        ConfirmarConPinDialog(mensaje, error, comprobando, onDismiss) { pin ->
            if (comprobando) return@ConfirmarConPinDialog
            comprobando = true
            ambito.launch {
                val ok = withContext(Dispatchers.IO) { s.checkPin(pin) }
                if (ok) { alcance.launch { accion() }; onDismiss() } else { error = txtMal; comprobando = false }
            }
        }
    } else {
        ConfirmarSinPin(mensajeSinPin, alcance, onDismiss, accion)
    }
}

/** La confirmación sin PIN. Aparte para poder probarla sin los servicios de la app. */
@Composable
internal fun ConfirmarSinPin(mensaje: String, alcance: CoroutineScope, onDismiss: () -> Unit, accion: suspend () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(mensaje) },
        confirmButton = { TextButton(onClick = { alcance.launch { accion() }; onDismiss() }) { Text(stringResource(R.string.monedero_confirmar)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

// ---------------- la pantalla del monedero ----------------

private sealed interface PasoAlta {
    data class Semilla(val palabras: List<String>) : PasoAlta
    data class Comprobar(val palabras: List<String>) : PasoAlta
    data object Restaurar : PasoAlta
    data object Trabajando : PasoAlta
}

/** Ajustes → Monedero. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonederoPantalla(onDismiss: () -> Unit) {
    val servicio: ServicioMonedero = runCatching { AppServices.current()?.monedero }.getOrNull() ?: return onDismiss()
    val vista by servicio.vista.collectAsState()
    val interrumpido by servicio.interrumpido.collectAsState()
    val ambito = rememberCoroutineScope()
    var alta by remember { mutableStateOf<PasoAlta?>(null) }
    var fallo by remember { mutableStateOf<Throwable?>(null) }
    var recibir by remember { mutableStateOf(false) }
    var enviar by remember { mutableStateOf(false) }
    var verSemilla by remember { mutableStateOf<List<String>?>(null) }
    var pedirPinSemilla by remember { mutableStateOf(false) }
    var pedirPinBorrar by remember { mutableStateOf(false) }
    var pedirPinPendiente by remember { mutableStateOf(false) }
    var abriendoSemilla by remember { mutableStateOf(false) }
    var nodoEditando by remember { mutableStateOf(false) }
    var detalle by rememberSaveable { mutableStateOf<String?>(null) }

    // D6: abierto solo con su pantalla delante.
    DisposableEffect(Unit) {
        servicio.abrir()
        onDispose { servicio.cerrarDespues() }
    }
    LaunchedEffect(vista.encendido, vista.existe, vista.semillaPendiente) { if (vista.encendido && vista.existe) servicio.abrir() }

    fun trabajar(bloque: suspend () -> Unit) {
        ambito.launch {
            try {
                bloque()
            } catch (e: Exception) {
                fallo = e
                if (alta == PasoAlta.Trabajando) alta = null
            }
        }
    }

    PantallaMonederoBase(
        titulo = stringResource(R.string.monedero_titulo),
        subtitulo = if (!vista.encendido || !vista.existe) stringResource(R.string.monedero_resumen) else null,
        onCerrar = onDismiss,
    ) {
        when {
            alta is PasoAlta.Semilla -> PasoSemilla((alta as PasoAlta.Semilla).palabras) { alta = PasoAlta.Comprobar((alta as PasoAlta.Semilla).palabras) }
            alta is PasoAlta.Comprobar -> PasoComprobar((alta as PasoAlta.Comprobar).palabras, onVolver = { alta = PasoAlta.Semilla((alta as PasoAlta.Comprobar).palabras) }) {
                alta = null
                servicio.semillaConfirmada()
            }
            alta == PasoAlta.Restaurar -> PasoRestaurar(onCancelar = { alta = null }) { semilla, altura ->
                alta = PasoAlta.Trabajando
                trabajar {
                    try {
                        servicio.restaurar(semilla, altura)
                    } finally {
                        semilla.fill(0)
                    }
                    alta = null
                }
            }
            alta == PasoAlta.Trabajando -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.monedero_creando), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
            !vista.encendido -> IntroMonedero { servicio.encender() }
            !vista.existe -> {
                TarjetaMonedero {
                    Text(stringResource(R.string.monedero_alta_texto), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = {
                        alta = PasoAlta.Trabajando
                        trabajar {
                            val s = servicio.crear()
                            val palabras = s.decodeToString().trim().split(Regex("\\s+"))
                            s.fill(0)
                            alta = PasoAlta.Semilla(palabras)
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.monedero_crear)) }
                    OutlinedButton(onClick = { alta = PasoAlta.Restaurar }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.monedero_restaurar)) }
                }
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { ambito.launch { servicio.apagar() } }) { Text(stringResource(R.string.monedero_apagar)) }
            }
            // Creado, pero sin comprobar la semilla: salir a mitad no se salta este paso.
            vista.semillaPendiente -> {
                TarjetaMonedero {
                    Text(stringResource(R.string.monedero_pendiente_texto), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { pedirPinPendiente = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.monedero_pendiente_boton)) }
                }
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { pedirPinBorrar = true }) { Text(stringResource(R.string.monedero_borrar), color = MaterialTheme.colorScheme.error) }
            }
            else -> PrincipalMonedero(
                vista = vista,
                interrumpido = interrumpido,
                onOlvidarInterrumpido = servicio::olvidarInterrumpido,
                onRecibir = { recibir = true },
                onEnviar = { enviar = true },
                onSincronizar = servicio::sincronizarAhora,
                onSemilla = { pedirPinSemilla = true },
                onNodo = { nodoEditando = true },
                onApagar = { ambito.launch { servicio.apagar() } },
                onBorrar = { pedirPinBorrar = true },
                onMovimiento = { detalle = it.txid },
            )
        }
    }

    if (recibir) DialogoRecibir(servicio) { recibir = false }
    // Por txid y no el movimiento entero: así lo que llega al sincronizar (las
    // confirmaciones) se ve en la pantalla abierta.
    detalle?.let { t ->
        val m = vista.historial.firstOrNull { it.txid == t }
        if (m == null) detalle = null else DetalleMovimiento(servicio, m, vista) { detalle = null }
    }
    if (enviar) PantallaEnviar(servicio, destino = null, onDismiss = { enviar = false })
    if (pedirPinSemilla) ConfirmarConPinSiHay(stringResource(R.string.monedero_pin_semilla), stringResource(R.string.monedero_sinpin_semilla), ambito, { pedirPinSemilla = false }) {
        // Corre fuera de `trabajar`: un fallo aquí no puede cerrar la app.
        abriendoSemilla = true
        runCatching {
            val s = servicio.semilla()
            verSemilla = s.decodeToString().trim().split(Regex("\\s+"))
            s.fill(0)
        }.onFailure { fallo = it }
        abriendoSemilla = false
    }
    if (pedirPinPendiente) ConfirmarConPinSiHay(stringResource(R.string.monedero_pin_semilla), stringResource(R.string.monedero_sinpin_semilla), ambito, { pedirPinPendiente = false }) {
        abriendoSemilla = true
        runCatching {
            val s = servicio.semilla()
            alta = PasoAlta.Semilla(s.decodeToString().trim().split(Regex("\\s+")))
            s.fill(0)
        }.onFailure { fallo = it }
        abriendoSemilla = false
    }
    // Lo pulsado tiene que notarse siempre, aunque tarde poco.
    if (abriendoSemilla) {
        AlertDialog(
            onDismissRequest = {},
            text = {
                Column {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.monedero_abriendo), style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {},
        )
    }
    verSemilla?.let { palabras ->
        PantallaMonederoBase(stringResource(R.string.monedero_semilla_titulo), null, onCerrar = { verSemilla = null }) {
            RejillaSemilla(palabras)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { verSemilla = null }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.monedero_listo)) }
        }
    }
    if (pedirPinBorrar) ConfirmarConPinSiHay(stringResource(R.string.monedero_pin_borrar), stringResource(R.string.monedero_sinpin_borrar), ambito, { pedirPinBorrar = false }) {
        runCatching { servicio.borrar() }.onFailure { fallo = it }
    }
    if (nodoEditando) DialogoNodo(servicio.nodoPropio, onDismiss = { nodoEditando = false }) { n ->
        servicio.nodoPropio = n
        nodoEditando = false
        ambito.launch { servicio.cerrar(); servicio.abrir() }
    }
    fallo?.let { e ->
        AlertDialog(
            onDismissRequest = { fallo = null },
            text = { Text(textoFallo(e)) },
            confirmButton = { TextButton(onClick = { fallo = null }) { Text(stringResource(R.string.monedero_ok)) } },
        )
    }
}

/** Al encenderlo: qué es, en cuatro frases (§6). */
@Composable
private fun IntroMonedero(onEncender: () -> Unit) {
    TarjetaMonedero {
        for (r in listOf(R.string.monedero_intro_1, R.string.monedero_intro_2, R.string.monedero_intro_3, R.string.monedero_intro_4)) {
            Text("• " + stringResource(r), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
        }
        Text(stringResource(R.string.monedero_intro_red), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Button(onClick = onEncender, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.monedero_encender)) }
    }
}

@Composable
private fun RejillaSemilla(palabras: List<String>) {
    TarjetaMonedero {
        palabras.chunked(3).forEachIndexed { fila, grupo ->
            Row(Modifier.fillMaxWidth()) {
                grupo.forEachIndexed { i, p ->
                    Text(
                        "${fila * 3 + i + 1}. $p",
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f).padding(vertical = 3.dp),
                    )
                }
                repeat(3 - grupo.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** La semilla, una vez, al crear (§3.2). */
@Composable
private fun PasoSemilla(palabras: List<String>, onApuntado: () -> Unit) {
    Text(stringResource(R.string.monedero_semilla_aviso), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
    Spacer(Modifier.height(12.dp))
    RejillaSemilla(palabras)
    Spacer(Modifier.height(12.dp))
    Button(onClick = onApuntado, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.monedero_semilla_apuntada)) }
}

/** Tres palabras al azar antes de seguir (§3.2): sin esto el monedero no queda listo. */
@Composable
private fun PasoComprobar(palabras: List<String>, onVolver: () -> Unit, onBien: () -> Unit) {
    val indices = rememberSaveable { (palabras.indices).shuffled().take(3).sorted() }
    val escritas = remember { mutableStateOf(List(3) { "" }) }
    var mal by remember { mutableStateOf(false) }
    Text(stringResource(R.string.monedero_comprobar_texto), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    Spacer(Modifier.height(10.dp))
    indices.forEachIndexed { k, i ->
        OutlinedTextField(
            value = escritas.value[k],
            onValueChange = { v -> escritas.value = escritas.value.toMutableList().also { it[k] = v.trim().lowercase() }; mal = false },
            label = { Text(stringResource(R.string.monedero_palabra_n, i + 1)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
    }
    if (mal) Text(stringResource(R.string.monedero_comprobar_mal), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(8.dp))
    Button(onClick = {
        if (indices.withIndex().all { (k, i) -> escritas.value[k] == palabras[i].lowercase() }) onBien() else mal = true
    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.monedero_comprobar)) }
    TextButton(onClick = onVolver) { Text(stringResource(R.string.monedero_volver_semilla)) }
}

@Composable
private fun PasoRestaurar(onCancelar: () -> Unit, onRestaurar: (ByteArray, Long) -> Unit) {
    var texto by remember { mutableStateOf("") }
    var altura by remember { mutableStateOf("") }
    val palabras = texto.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    TarjetaMonedero {
        Text(stringResource(R.string.monedero_restaurar_texto), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = texto, onValueChange = { texto = it },
            label = { Text(stringResource(R.string.monedero_restaurar_palabras, palabras.size)) },
            minLines = 4, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = altura, onValueChange = { altura = it.filter(Char::isDigit) },
            label = { Text(stringResource(R.string.monedero_restaurar_altura)) },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Button(
            enabled = palabras.size == 25,
            onClick = { onRestaurar(palabras.joinToString(" ").encodeToByteArray(), altura.toLongOrNull() ?: 0L); texto = "" },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.monedero_restaurar)) }
        TextButton(onClick = onCancelar) { Text(stringResource(R.string.cancel)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrincipalMonedero(
    vista: ServicioMonedero.Vista,
    interrumpido: ServicioMonedero.Interrumpido?,
    onOlvidarInterrumpido: () -> Unit,
    onRecibir: () -> Unit,
    onEnviar: () -> Unit,
    onSincronizar: () -> Unit,
    onSemilla: () -> Unit,
    onNodo: () -> Unit,
    onApagar: () -> Unit,
    onBorrar: () -> Unit,
    onMovimiento: (MovimientoMonero) -> Unit,
) {
    TarjetaMonedero {
        val saldo = vista.saldo
        Text(
            if (saldo != null) "${formatoXmr(saldo.total)} XMR" else "…",
            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        )
        if (saldo != null && saldo.desbloqueado != saldo.total) {
            Text(
                stringResource(R.string.monedero_bloqueado, formatoXmr(saldo.total - saldo.desbloqueado)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
        }
        Text(
            stringResource(R.string.monedero_red),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        when {
            vista.sincronizando -> {
                val faltan = vista.punta - vista.altura
                // El contador solo si queda algo que contar: en una vuelta normal son
                // un par de bloques y el número no diría nada.
                if (vista.punta > 0 && faltan > BLOQUES_PARA_CONTADOR && vista.punta > vista.desde) {
                    LinearProgressIndicator(
                        progress = { ((vista.altura - vista.desde).toFloat() / (vista.punta - vista.desde)).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.monedero_sincronizando_bloques, numero(vista.altura), numero(vista.punta)),
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.monedero_sincronizando), style = MaterialTheme.typography.bodySmall)
                }
            }
            vista.error != null -> Text(
                stringResource(
                    when (vista.error) {
                        ServicioMonedero.Fallo.SIN_RED, ServicioMonedero.Fallo.SIN_TOR -> R.string.monedero_estado_sin_red
                        else -> R.string.monedero_estado_fallo
                    },
                    if (vista.ultimaSincronizacion > 0) fecha(vista.ultimaSincronizacion) else "—",
                ),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
            vista.ultimaSincronizacion > 0 -> Text(stringResource(R.string.monedero_al_dia, fecha(vista.ultimaSincronizacion)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRecibir, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.monedero_recibir)) }
            Button(onClick = onEnviar, enabled = vista.alDia, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.monedero_enviar)) }
        }
        if (!vista.alDia) Text(stringResource(R.string.monedero_enviar_espera), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = onSincronizar, enabled = !vista.sincronizando) { Text(stringResource(R.string.monedero_sincronizar)) }
        }
    }
    interrumpido?.let { i ->
        Spacer(Modifier.height(12.dp))
        TarjetaMonedero(stringResource(R.string.monedero_interrumpido_titulo)) {
            Text(
                stringResource(
                    when (i.salio) {
                        true -> R.string.monedero_interrumpido_salio
                        false -> R.string.monedero_interrumpido_no_salio
                        null -> R.string.monedero_interrumpido_no_se_sabe
                    },
                    formatoXmr(i.importe),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = onOlvidarInterrumpido) { Text(stringResource(R.string.monedero_ok)) }
        }
    }
    Spacer(Modifier.height(12.dp))
    TarjetaMonedero(stringResource(R.string.monedero_historial)) {
        if (vista.historial.isEmpty()) {
            Text(stringResource(R.string.monedero_historial_vacio), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        for ((n, m) in vista.historial.withIndex()) {
            if (n > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
            FilaMovimiento(m) { onMovimiento(m) }
        }
    }
    Spacer(Modifier.height(12.dp))
    TarjetaMonedero(stringResource(R.string.monedero_opciones)) {
        FilaOpcion(stringResource(R.string.monedero_ver_semilla), onClick = onSemilla)
        HorizontalDivider()
        FilaOpcion(stringResource(R.string.monedero_nodo), onClick = onNodo)
        HorizontalDivider()
        FilaOpcion(stringResource(R.string.monedero_apagar), onClick = onApagar)
        HorizontalDivider()
        FilaOpcion(stringResource(R.string.monedero_borrar), MaterialTheme.colorScheme.error, onBorrar)
    }
}

@Composable
private fun FilaOpcion(texto: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Text(
        texto, style = MaterialTheme.typography.bodyMedium, color = color,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
    )
}

@Composable
private fun FilaMovimiento(m: MovimientoMonero, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(if (m.entra) R.string.monedero_mov_entra else R.string.monedero_mov_sale),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                when {
                    m.fallida -> stringResource(R.string.monedero_mov_fallida)
                    m.pendiente -> stringResource(R.string.monedero_mov_pendiente)
                    else -> stringResource(R.string.monedero_mov_confirmaciones, m.confirmaciones.coerceAtMost(999))
                } + (if (m.fecha > 0) " · " + fecha(m.fecha) else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            (if (m.entra) "+" else "−") + formatoXmr(m.importe),
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            color = if (m.entra) colorVerificado else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** El estado de un movimiento en palabras: el mismo en el historial, el detalle y la burbuja. */
@Composable
private fun textoEstado(entra: Boolean, pendiente: Boolean, fallida: Boolean, confirmaciones: Long): String = when {
    fallida -> stringResource(R.string.monedero_estado_fallido)
    pendiente -> stringResource(R.string.monedero_estado_pendiente)
    confirmaciones < MovimientoMonero.CONFIRMACIONES_DISPONIBLE ->
        stringResource(R.string.monedero_estado_n_de_10, confirmaciones.toInt())
    entra -> stringResource(R.string.monedero_estado_disponible)
    else -> stringResource(R.string.monedero_estado_confirmado)
}

@Composable
private fun DatoDetalle(etiqueta: String, valor: String, mono: Boolean = false, copiar: Boolean = false) {
    val portapapeles = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(etiqueta, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(valor, style = if (mono) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium, fontFamily = if (mono) FontFamily.Monospace else null)
        if (copiar) TextButton(onClick = { portapapeles.setText(AnnotatedString(valor)) }) { Text(stringResource(R.string.monedero_copiar)) }
    }
}

/**
 * El detalle de un movimiento (§19.3): todo lo que wallet2 sabe de él, la
 * clave de la transacción a petición (sirve para probar el pago) y una nota que
 * se guarda en el fichero del monedero, así que viaja con la copia y la mudanza.
 */
@Composable
private fun DetalleMovimiento(servicio: ServicioMonedero, m: MovimientoMonero, vista: ServicioMonedero.Vista, onDismiss: () -> Unit) {
    val ambito = rememberCoroutineScope()
    var nota by rememberSaveable(m.txid) { mutableStateOf(m.nota) }
    var guardada by remember { mutableStateOf(false) }
    var clave by remember { mutableStateOf<String?>(null) }
    var sinClave by remember { mutableStateOf(false) }
    var fallo by remember { mutableStateOf<Throwable?>(null) }
    PantallaMonederoBase(
        stringResource(if (m.entra) R.string.monedero_mov_entra else R.string.monedero_mov_sale),
        (if (m.entra) "+" else "−") + formatoXmr(m.importe) + " XMR",
        onCerrar = onDismiss,
    ) {
        TarjetaMonedero {
            DatoDetalle(stringResource(R.string.monedero_detalle_estado), textoEstado(m.entra, m.pendiente, m.fallida, m.confirmaciones) +
                (if (!m.pendiente && !m.fallida && m.confirmaciones >= MovimientoMonero.CONFIRMACIONES_DISPONIBLE) " · " + stringResource(R.string.monedero_mov_confirmaciones, m.confirmaciones.coerceAtMost(999).toInt()) else ""))
            DatoDetalle(stringResource(R.string.monedero_detalle_importe), formatoXmr(m.importe) + " XMR")
            if (!m.entra) DatoDetalle(stringResource(R.string.monedero_detalle_comision), formatoXmr(m.comision) + " XMR")
            if (m.fecha > 0) DatoDetalle(stringResource(R.string.monedero_detalle_fecha), fecha(m.fecha))
            DatoDetalle(stringResource(R.string.monedero_detalle_altura), if (m.altura > 0) numero(m.altura) else "—")
            if (m.entra) {
                val sub = vista.subdirecciones.firstOrNull { it.indice == m.subdireccion }
                val nombre = when {
                    m.subdireccion == 0 -> stringResource(R.string.monedero_detalle_principal)
                    sub != null -> sub.etiqueta.ifBlank { stringResource(R.string.monedero_sin_etiqueta) }
                    else -> "#${m.subdireccion}"
                }
                DatoDetalle(stringResource(R.string.monedero_detalle_recibido_en), nombre + (sub?.let { "\n" + it.direccion } ?: ""), mono = sub != null)
            } else if (m.destino.isBlank()) {
                DatoDetalle(stringResource(R.string.monedero_detalle_destino), stringResource(R.string.monedero_detalle_destino_desconocido))
            } else {
                DatoDetalle(stringResource(R.string.monedero_detalle_destino), m.destino.replace(' ', '\n'), mono = true, copiar = true)
            }
            DatoDetalle(stringResource(R.string.monedero_detalle_txid), m.txid, mono = true, copiar = true)
        }
        if (!m.entra) {
            Spacer(Modifier.height(12.dp))
            TarjetaMonedero(stringResource(R.string.monedero_detalle_clave)) {
                Text(stringResource(R.string.monedero_detalle_clave_texto), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val k = clave
                when {
                    k != null -> DatoDetalle("", k, mono = true, copiar = true)
                    sinClave -> Text(stringResource(R.string.monedero_detalle_clave_no), style = MaterialTheme.typography.bodySmall)
                    else -> TextButton(onClick = {
                        ambito.launch {
                            runCatching { servicio.claveTx(m.txid) }
                                .onSuccess { if (it == null) sinClave = true else clave = it }
                                .onFailure { fallo = it }
                        }
                    }) { Text(stringResource(R.string.monedero_detalle_clave_ver)) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        TarjetaMonedero(stringResource(R.string.monedero_detalle_nota)) {
            OutlinedTextField(
                value = nota, onValueChange = { nota = it.take(ServicioMonedero.MAX_NOTA); guardada = false },
                minLines = 2, modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.monedero_detalle_nota_texto), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    enabled = nota.trim() != m.nota,
                    onClick = { ambito.launch { runCatching { servicio.ponerNota(m.txid, nota) }.onSuccess { guardada = true }.onFailure { fallo = it } } },
                ) { Text(stringResource(R.string.monedero_guardar)) }
                if (guardada) Text(stringResource(R.string.monedero_detalle_nota_guardada), style = MaterialTheme.typography.bodySmall, color = colorVerificado)
            }
        }
        fallo?.let { Text(textoFallo(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun DialogoNodo(actual: String?, onDismiss: () -> Unit, onGuardar: (String?) -> Unit) {
    var texto by remember { mutableStateOf(actual ?: "") }
    val valido = texto.isBlank() || Regex("^[a-z2-7]{56}\\.onion:\\d{1,5}$").matches(texto.trim())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.monedero_nodo)) },
        text = {
            Column {
                Text(stringResource(R.string.monedero_nodo_texto), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = texto, onValueChange = { texto = it.trim().lowercase() }, singleLine = true,
                    placeholder = { Text("…onion:18089", fontFamily = FontFamily.Monospace) },
                    isError = !valido,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            }
        },
        confirmButton = { TextButton(enabled = valido, onClick = { onGuardar(texto.ifBlank { null }) }) { Text(stringResource(R.string.monedero_guardar)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

// ---------------- recibir ----------------

/** Recibir: una dirección nueva y, debajo, las ya creadas, que no se pierden al salir. */
@Composable
private fun DialogoRecibir(servicio: ServicioMonedero, onDismiss: () -> Unit) {
    val ambito = rememberCoroutineScope()
    val portapapeles = LocalClipboardManager.current
    val vista by servicio.vista.collectAsState()
    var etiqueta by remember { mutableStateOf("") }
    var viendo by remember { mutableStateOf<String?>(null) }
    var creando by remember { mutableStateOf(false) }
    var fallo by remember { mutableStateOf<Throwable?>(null) }
    PantallaMonederoBase(stringResource(R.string.monedero_recibir), stringResource(R.string.monedero_recibir_texto), onCerrar = onDismiss) {
        val d = viendo
        if (d != null) {
            val sub = vista.subdirecciones.firstOrNull { it.direccion == d }
            val recibido = sub?.let { vista.recibidoEn(it.indice) } ?: 0L
            sub?.etiqueta?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
            }
            QrCode("monero:$d", Modifier.fillMaxWidth().padding(8.dp))
            Spacer(Modifier.height(8.dp))
            Text(d, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { portapapeles.setText(AnnotatedString(d)) }) { Text(stringResource(R.string.monedero_copiar)) }
            if (recibido > 0) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.monedero_recibido, formatoXmr(recibido)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.monedero_reusar_aviso), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { viendo = null }) { Text(stringResource(R.string.monedero_volver_lista)) }
        } else {
            TarjetaMonedero {
                OutlinedTextField(
                    value = etiqueta, onValueChange = { etiqueta = it.take(40) }, singleLine = true,
                    label = { Text(stringResource(R.string.monedero_etiqueta)) }, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    enabled = !creando,
                    onClick = {
                        creando = true
                        ambito.launch {
                            runCatching { servicio.subdireccionNueva(etiqueta.trim()) }
                                .onSuccess { viendo = it; etiqueta = "" }
                                .onFailure { fallo = it }
                            creando = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(if (creando) R.string.monedero_calculando else R.string.monedero_direccion_nueva)) }
            }
            Spacer(Modifier.height(12.dp))
            TarjetaMonedero(stringResource(R.string.monedero_direcciones)) {
                if (vista.subdirecciones.isEmpty()) {
                    Text(stringResource(R.string.monedero_direcciones_vacio), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                for ((n, s) in vista.subdirecciones.asReversed().withIndex()) {
                    if (n > 0) HorizontalDivider()
                    val recibido = vista.recibidoEn(s.indice)
                    Column(Modifier.fillMaxWidth().clickable { viendo = s.direccion }.padding(vertical = 8.dp)) {
                        Text(s.etiqueta.ifBlank { stringResource(R.string.monedero_sin_etiqueta) }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(s.direccion.take(10) + "…" + s.direccion.takeLast(8), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        Text(
                            if (recibido > 0) stringResource(R.string.monedero_recibido, formatoXmr(recibido)) else stringResource(R.string.monedero_sin_recibir),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        fallo?.let { Text(textoFallo(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

// ---------------- enviar ----------------

/**
 * «Rápida» (§19.1): la prioridad 3 de wallet2, la tarifa Fm del nodo (×16 la
 * de «Barata»). La 2 (×4) solo adelantaba con la cola llena, y entonces
 * «Normal» ya la elige sola.
 */
internal const val PRIORIDAD_RAPIDA = 3

/** El destino ya fijado: un contacto del chat que dio una subdirección para este pago (§6.1). */
data class DestinoContacto(val peerId: String, val nombre: String, val id: ByteArray, val direccion: String)

private sealed interface PasoEnvio {
    data object Editando : PasoEnvio
    data object Preparando : PasoEnvio
    data class Revisar(val direccion: String, val importe: Long, val comision: Long) : PasoEnvio
    data object Enviando : PasoEnvio
    data class Hecho(val txid: String) : PasoEnvio
}

/**
 * Enviar (§6): dirección (pegar o QR) o la de un contacto, importe y prioridad;
 * después una revisión con la dirección **entera**, el importe y la comisión, y
 * el PIN. Un solo envío en vuelo: el botón no deja tocar dos veces (la persona
 * impaciente, fallo 124), y el servicio lo vuelve a impedir por su lado.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PantallaEnviar(servicio: ServicioMonedero, destino: DestinoContacto?, onDismiss: () -> Unit) {
    val ambito = rememberCoroutineScope()
    var direccion by remember { mutableStateOf(destino?.direccion ?: "") }
    var importeTexto by remember { mutableStateOf("") }
    var prioridad by remember { mutableStateOf(0) }
    var paso by remember { mutableStateOf<PasoEnvio>(PasoEnvio.Editando) }
    var fallo by remember { mutableStateOf<Throwable?>(null) }
    var escaneando by remember { mutableStateOf(false) }
    var pidiendoPin by remember { mutableStateOf(false) }
    val importe = leerXmr(importeTexto)
    val txtRevisar = stringResource(R.string.monedero_pin_enviar)
    val vista by servicio.vista.collectAsState()
    val saldo = vista.saldo
    val excede = importe != null && saldo != null && importe > saldo.desbloqueado

    PantallaMonederoBase(
        stringResource(R.string.monedero_enviar),
        destino?.let { stringResource(R.string.monedero_enviar_a, it.nombre) },
        onCerrar = { if (paso != PasoEnvio.Enviando) onDismiss() },
    ) {
        when (val p = paso) {
            PasoEnvio.Editando, PasoEnvio.Preparando -> {
                if (saldo != null) {
                    TarjetaMonedero {
                        Text(stringResource(R.string.monedero_disponible, formatoXmr(saldo.desbloqueado)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (saldo.desbloqueado != saldo.total) {
                            Text(stringResource(R.string.monedero_bloqueado, formatoXmr(saldo.total - saldo.desbloqueado)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                if (destino == null) {
                    OutlinedTextField(
                        value = direccion, onValueChange = { direccion = it.trim() },
                        label = { Text(stringResource(R.string.monedero_direccion)) }, minLines = 2,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { escaneando = true }) { Text(stringResource(R.string.monedero_escanear)) }
                } else {
                    // La dirección de un contacto no se ofrece para copiar: es para este pago.
                    Text(stringResource(R.string.monedero_direccion_contacto), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = importeTexto, onValueChange = { importeTexto = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                    label = { Text(stringResource(R.string.monedero_importe)) }, singleLine = true,
                    suffix = { Text(stringResource(R.string.monedero_unidad)) }, isError = (importeTexto.isNotEmpty() && importe == null) || excede,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
                )
                if (excede) Text(stringResource(R.string.monedero_mas_de_lo_disponible), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.monedero_prioridad), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((v, r) in listOf(0 to R.string.monedero_prioridad_normal, PRIORIDAD_RAPIDA to R.string.monedero_prioridad_alta, 1 to R.string.monedero_prioridad_baja)) {
                        FilterChip(selected = prioridad == v, onClick = { prioridad = v }, label = { Text(stringResource(r)) })
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    enabled = p == PasoEnvio.Editando && importe != null && !excede && direccion.length >= 95,
                    onClick = {
                        val i = importe ?: return@Button
                        paso = PasoEnvio.Preparando
                        ambito.launch {
                            runCatching { servicio.preparar(direccion, i, prioridad) }
                                .onSuccess { c -> paso = PasoEnvio.Revisar(direccion, i, c) }
                                .onFailure { fallo = it; paso = PasoEnvio.Editando }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(if (p == PasoEnvio.Preparando) R.string.monedero_calculando else R.string.monedero_revisar)) }
            }
            is PasoEnvio.Revisar -> {
                TarjetaMonedero(stringResource(R.string.monedero_revision)) {
                    Text(stringResource(R.string.monedero_revision_a), style = MaterialTheme.typography.labelMedium)
                    if (destino != null) Text(destino.nombre, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(p.direccion, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.monedero_revision_importe, formatoXmr(p.importe)), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.monedero_revision_comision, formatoXmr(p.comision)), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.monedero_revision_total, formatoXmr(p.importe + p.comision)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(10.dp))
                Button(onClick = { pidiendoPin = true }, enabled = !pidiendoPin, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.monedero_enviar_ya)) }
                TextButton(onClick = { paso = PasoEnvio.Editando }) { Text(stringResource(R.string.monedero_corregir)) }
            }
            PasoEnvio.Enviando -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(R.string.monedero_enviando), style = MaterialTheme.typography.bodyMedium)
            }
            is PasoEnvio.Hecho -> {
                Text(stringResource(R.string.monedero_enviado), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(p.txid, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.monedero_listo)) }
            }
        }
        fallo?.let { Text(textoFallo(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }

    val revisar = paso as? PasoEnvio.Revisar
    if (pidiendoPin && revisar != null) {
        ConfirmarConPinSiHay(txtRevisar, stringResource(R.string.monedero_sinpin_enviar), ambito, { pidiendoPin = false }) {
            paso = PasoEnvio.Enviando
            runCatching {
                if (destino != null) servicio.pagarAContacto(destino.peerId, destino.id, revisar.direccion, revisar.importe)
                else servicio.confirmar(revisar.direccion, revisar.importe)
            }.onSuccess { paso = PasoEnvio.Hecho(it.txid) }.onFailure { fallo = it; paso = PasoEnvio.Editando }
        }
    }
    if (escaneando) {
        Dialog(onDismissRequest = { escaneando = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn)) {
            ScanQrScreen(
                onScanned = { t ->
                    val (d, i) = leerQrMonero(t)
                    direccion = d
                    if (i != null) importeTexto = formatoXmr(i)
                    escaneando = false
                },
                onCancel = { escaneando = false },
                title = stringResource(R.string.monedero_escanear),
            )
        }
    }
}

// ---------------- enviar a un contacto del chat ----------------

/**
 * «Enviar Monero» desde un chat (§6.1): abre el monedero, pide la dirección al
 * contacto y espera a que su teléfono conteste solo; después, [PantallaEnviar]
 * con ese destino fijado. Si el suyo está apagado, se dice.
 */
@Composable
fun EnviarMoneroAContacto(peerId: String, nombre: String, onDismiss: () -> Unit) {
    val servicio: ServicioMonedero = runCatching { AppServices.current()?.monedero }.getOrNull() ?: return onDismiss()
    val vista by servicio.vista.collectAsState()
    var destino by remember { mutableStateOf<DestinoContacto?>(null) }
    var noDisponible by remember { mutableStateOf(false) }
    var fallo by remember { mutableStateOf<Throwable?>(null) }
    var id by remember { mutableStateOf<ByteArray?>(null) }

    DisposableEffect(Unit) {
        servicio.abrir()
        onDispose { servicio.cerrarDespues() }
    }
    LaunchedEffect(Unit) {
        runCatching { servicio.pedirDireccion(peerId) }.onSuccess { id = it }.onFailure { fallo = it }
    }
    LaunchedEffect(id) {
        val pedido = id ?: return@LaunchedEffect
        launch { servicio.noDisponibles.collect { (p, i) -> if (p == peerId && i.contentEquals(pedido)) noDisponible = true } }
        servicio.direcciones.collect { d ->
            if (d.peerId == peerId && d.id.contentEquals(pedido)) destino = DestinoContacto(peerId, nombre, d.id, d.direccion)
        }
    }

    val d = destino
    if (d != null && vista.alDia) {
        PantallaEnviar(servicio, d, onDismiss)
        return
    }
    PantallaMonederoBase(stringResource(R.string.monedero_enviar), stringResource(R.string.monedero_enviar_a, nombre), onCerrar = onDismiss) {
        when {
            fallo != null -> Text(textoFallo(fallo!!), color = MaterialTheme.colorScheme.error)
            noDisponible -> Text(stringResource(R.string.monedero_contacto_apagado, nombre), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            else -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text(
                    if (d == null) stringResource(R.string.monedero_esperando_contacto, nombre) else stringResource(R.string.monedero_sincronizando),
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

// ---------------- la burbuja del chat ----------------

/**
 * Un pago en el chat (§6.1): el importe, el sentido, el estado y el txid
 * abreviado. El estado lo da el propio monedero (§19.2), de su última
 * sincronización: sin explorador y sin salir a la red desde el chat.
 */
@Composable
internal fun BurbujaPago(pago: PagoPayload.Enviado, saliente: Boolean) {
    val servicio = remember { runCatching { AppServices.current()?.monedero }.getOrNull() }
    val estados = servicio?.estados?.collectAsState()?.value
    val txid = remember(pago) { pago.txidHex() }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Icon(painterResource(R.drawable.ic_monedero), contentDescription = null, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text("${formatoXmr(pago.importe)} XMR", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(if (saliente) R.string.monedero_burbuja_enviado else R.string.monedero_burbuja_recibido),
                style = MaterialTheme.typography.bodySmall,
            )
            if (estados != null) {
                val e = estados[txid]
                Text(
                    if (e == null) stringResource(R.string.monedero_estado_sin_ver)
                    else textoEstado(!saliente, e.pendiente, e.fallida, e.confirmaciones),
                    style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                )
            }
            Text(txid.take(16) + "…", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
        }
    }
}
