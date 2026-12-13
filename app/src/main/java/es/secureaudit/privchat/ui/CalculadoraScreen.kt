package es.secureaudit.privchat.ui

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.secureaudit.privchat.AppLoad
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.AppLock
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.clavesDe
import es.secureaudit.privchat.disfraz.Calculadora
import es.secureaudit.privchat.disfraz.Calculadora.Tecla
import es.secureaudit.privchat.disfraz.Disfraz
import es.secureaudit.privchat.loadApp
import es.secureaudit.privchat.service.PrivChatService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * La puerta con el disfraz puesto (docs/diseno-calculadora.md §5.5): donde
 * sin disfraz se compone `PinScreen`, se compone esto, con la misma lógica de
 * siempre detrás. No añade un camino nuevo: añade una piel.
 *
 * Vive fuera de `PrivChatRoot` y de `ReadyApp` (los dos están al límite de
 * tamaño de método) y tiene **un solo sitio de llamada**, para que lo
 * tecleado no se pierda al pasar de «cargando» a «bloqueado».
 *
 * Qué comprueba y en qué orden, igual que `PinScreen` (decisión 26): primero
 * el PIN normal (`loadApp` con el almacén cerrado, `AppLock.desbloquear` con
 * la app ya abierta), y solo si falla, el de pánico. Un PIN incorrecto
 * **calcula y calla**: ni «PIN incorrecto», ni vibración, ni retardo visible.
 *
 * @param load el estado de la carga; con [AppLoad.Ready] es un bloqueo en
 *   caliente (la app ya abierta detrás).
 * @param onAbre el PIN abre. En frío llega el PIN tecleado y el resultado de
 *   la carga ya hecha (`loadApp` con ese PIN), para que la raíz lo adopte en
 *   el acto sin volver a cargar ni pasar por «cargando» (§2.5 del
 *   diagnóstico); en caliente, null y null.
 */
@Composable
internal fun PuertaCalculadora(load: AppLoad, onAbre: (pin: String?, cargado: AppLoad?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val soloCalculadora = Disfraz.soloCalculadoraUi.value
    // 2.24.1 (§2.5 del diagnóstico): en cuanto la identidad abre con el PIN,
    // la pantalla de carga normal. Va a abrir de todos modos, así que enseñarlo
    // no delata nada; un PIN equivocado nunca llega aquí y la calculadora sigue muda.
    var abriendo by remember { mutableStateOf(false) }
    if (abriendo) {
        LoadingScreen()
        return
    }
    CalculadoraScreen(
        onIgual = { candidata ->
            // Tras el pánico (D.3): una calculadora y nada más.
            if (soloCalculadora) return@CalculadoraScreen
            val puerta = Disfraz.puerta(context)
            val pin = puerta.alIgual(candidata) ?: return@CalculadoraScreen
            scope.launch {
                val resultado = withContext(Dispatchers.IO) {
                    runCatching { comprobar(context, load, pin) { abriendo = true } }
                        .onFailure { Log.w("Disfraz", "Comprobacion fallida", it) }
                        .getOrDefault(Comprobacion(Veredicto.FALLO))
                }
                puerta.terminar(abre = resultado.veredicto == Veredicto.ABRE, panico = resultado.veredicto == Veredicto.PANICO)
                if (resultado.veredicto != Veredicto.ABRE) abriendo = false
                if (resultado.veredicto == Veredicto.ABRE) {
                    if (load is AppLoad.Ready) onAbre(null, null) else onAbre(pin, resultado.cargado)
                }
            }
        },
    )
}

/**
 * Si el resultado de `loadApp` con el PIN tecleado cuenta como «abre» para la
 * puerta. Todo lo que no sea «PIN incorrecto» abre: la app ya abierta, la
 * identidad ilegible, la migración pendiente y, desde la 2.24.0, **la base
 * ilegible con la identidad abierta** (fallo 124, P2): el PIN era el bueno,
 * así que no cuenta como fallo y la pantalla que toca es la del estado roto,
 * no una calculadora muda que castiga (§7.9 y §7.10 del diagnóstico).
 */
internal fun abreConLaCarga(cargado: AppLoad): Boolean = cargado !is AppLoad.Locked

/**
 * Si toca la calculadora: con el disfraz puesto, donde sin él irían la
 * pantalla de carga o `PinScreen` (almacén cerrado, o bloqueo en caliente); y
 * siempre tras el pánico (D.3), pase lo que pase con la carga.
 */
internal fun esPuertaCalculadora(load: AppLoad, bloqueada: Boolean): Boolean {
    if (Disfraz.soloCalculadoraUi.value) return true
    if (!Disfraz.puestoUi.value) return false
    return load is AppLoad.Loading || load is AppLoad.Locked || (load is AppLoad.Ready && bloqueada)
}

private enum class Veredicto { ABRE, PANICO, FALLO }

/** El veredicto y, en frío, lo que `loadApp` devolvió (para no cargar dos veces). */
private class Comprobacion(val veredicto: Veredicto, val cargado: AppLoad? = null)

/** Bloqueante (Argon2id, Keystore, disco): desde IO. */
private fun comprobar(context: android.content.Context, load: AppLoad, pin: String, alConfirmarPin: () -> Unit = {}): Comprobacion {
    var cargado: AppLoad? = null
    val abre = if (load is AppLoad.Ready) {
        AppLock.desbloquear(context, load.services, pin)
    } else {
        // Con el almacén cerrado, abrirlo ES comprobar el PIN. Cualquier cosa
        // que no sea «PIN incorrecto» (abierto, identidad ilegible,
        // migración pendiente, base ilegible) se le pasa a la raíz, que
        // sabe qué pantalla toca; y se le pasa el resultado, para que no
        // vuelva a cargar (una sola derivación, §2.3 del diagnóstico).
        cargado = loadApp(context, pin, alConfirmarPin)
        abreConLaCarga(cargado)
    }
    if (abre) return Comprobacion(Veredicto.ABRE, cargado)
    if (!clavesDe(context).isPanicPin(pin)) return Comprobacion(Veredicto.FALLO)
    // PIN de pánico. Primero la marca de «solo calculadora» (D.3): si el
    // proceso muere a mitad del borrado, lo que queda es una calculadora.
    Disfraz.marcarSoloCalculadora(context)
    if (load is AppLoad.Ready) {
        // El aviso a los contactos de pánico, como en PinScreen: con tope,
        // y se traga cualquier fallo (docs/diseno-panico-y-voz.md §3.2).
        runCatching {
            load.services.engine.avisarPanico(
                es.secureaudit.privchat.chat.TOPE_PANICO_MS,
                context.getString(R.string.panico_texto_fabrica),
            )
        }
    }
    PrivChatService.stop(context)
    es.secureaudit.privchat.service.RetryWorker.cancel(context)
    AppServices.factoryReset(context)
    AppLock.olvidar(context)
    return Comprobacion(Veredicto.PANICO)
}

/**
 * La calculadora (§5.1): calcula de verdad, encadenada, con la coma del
 * idioma, la letra del sistema, modo oscuro y TalkBack. Material 3 con los
 * colores del tema, sin copiar la disposición ni los iconos de la de Google o
 * la de Samsung. Ningún texto dice PrivChat.
 *
 * @param onIgual cada «=», con la tira si tiene la forma de la secuencia
 *   secreta ([Calculadora.Resultado.candidata]) o null.
 */
@Composable
fun CalculadoraScreen(onIgual: (String?) -> Unit) {
    // Ajustes → Apariencia no llega aquí (§5 de docs/diseno-apariencia.md):
    // ni la letra, ni el negro, ni nada que la distinga de una calculadora.
    es.secureaudit.privchat.ui.theme.SinApariencia { CalculadoraSinApariencia(onIgual) }
}

@Composable
private fun CalculadoraSinApariencia(onIgual: (String?) -> Unit) {
    val calc = remember { Calculadora() }
    var version by remember { mutableIntStateOf(0) }
    val locale = LocalConfiguration.current.locales[0]
    val separador = remember(locale) { java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator }

    fun pulsar(tecla: Tecla) {
        val r = calc.pulsar(tecla)
        version++
        if (tecla == Tecla.IGUAL) onIgual(r.candidata)
    }

    // Se lee `version` para que cada pulsación vuelva a pintar la pantalla.
    @Suppress("UNUSED_VARIABLE") val v = version
    val pantalla = if (calc.error) stringResource(R.string.calc_error) else calc.pantalla(separador)
    val expresion = calc.expresion(separador)

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Column(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    expresion,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    text = pantalla,
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    style = TextStyle(
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Light,
                        textAlign = TextAlign.End,
                    ),
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 72.sp, stepSize = 2.sp),
                )
                Spacer(Modifier.height(16.dp))
            }
            Column(
                Modifier.fillMaxWidth().weight(1.6f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val coma = separador.toString()
                FilaTeclas {
                    Boton(Tecla.BORRAR_TODO, "C", R.string.calc_borrar_todo, Clase.FUNCION, ::pulsar)
                    Boton(Tecla.SIGNO, "±", R.string.calc_signo, Clase.FUNCION, ::pulsar)
                    Boton(Tecla.PORCIENTO, "%", R.string.calc_porciento, Clase.FUNCION, ::pulsar)
                    Boton(Tecla.ENTRE, "÷", R.string.calc_entre, Clase.OPERADOR, ::pulsar)
                }
                FilaTeclas {
                    for (d in 7..9) Cifra(d, ::pulsar)
                    Boton(Tecla.POR, "×", R.string.calc_por, Clase.OPERADOR, ::pulsar)
                }
                FilaTeclas {
                    for (d in 4..6) Cifra(d, ::pulsar)
                    Boton(Tecla.MENOS, "−", R.string.calc_menos, Clase.OPERADOR, ::pulsar)
                }
                FilaTeclas {
                    for (d in 1..3) Cifra(d, ::pulsar)
                    Boton(Tecla.MAS, "+", R.string.calc_mas, Clase.OPERADOR, ::pulsar)
                }
                FilaTeclas {
                    Boton(Tecla.RETROCESO, "⌫", R.string.calc_retroceso, Clase.FUNCION, ::pulsar)
                    Cifra(0, ::pulsar)
                    Boton(Tecla.COMA, coma, R.string.calc_coma, Clase.CIFRA, ::pulsar)
                    Boton(Tecla.IGUAL, "=", R.string.calc_igual, Clase.IGUAL, ::pulsar)
                }
            }
        }
    }
}

private enum class Clase { CIFRA, FUNCION, OPERADOR, IGUAL }

@Composable
private fun ColumnScope.FilaTeclas(contenido: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().weight(1f),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = contenido,
    )
}

@Composable
private fun RowScope.Cifra(d: Int, pulsar: (Tecla) -> Unit) {
    val tecla = Tecla.deCifra('0' + d)
    Boton(tecla, d.toString(), null, Clase.CIFRA, pulsar)
}

@Composable
private fun RowScope.Boton(tecla: Tecla, etiqueta: String, descripcion: Int?, clase: Clase, pulsar: (Tecla) -> Unit) {
    val esquema = MaterialTheme.colorScheme
    val (fondo, tinta) = when (clase) {
        Clase.CIFRA -> esquema.surfaceContainerHigh to esquema.onSurface
        Clase.FUNCION -> esquema.secondaryContainer to esquema.onSecondaryContainer
        Clase.OPERADOR -> esquema.tertiaryContainer to esquema.onTertiaryContainer
        Clase.IGUAL -> esquema.primary to esquema.onPrimary
    }
    val texto = descripcion?.let { stringResource(it) } ?: etiqueta
    Surface(
        onClick = { pulsar(tecla) },
        shape = RoundedCornerShape(22.dp),
        color = fondo,
        contentColor = tinta,
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .semantics { contentDescription = texto },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                etiqueta,
                style = MaterialTheme.typography.headlineMedium,
                color = if (clase == Clase.IGUAL) tinta else Color.Unspecified,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
