package es.secureaudit.privchat.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.MessageUi
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * O106 (diseño de Apariencia §18.5, 15-11): la búsqueda dentro del chat, como
 * la de WhatsApp. Sigue siendo SOLO local: recorre lo que ya está descifrado
 * en este aparato; nada sale por el cable.
 *
 * Lo puro (normalizar, encontrar, resaltar) vive en [BusquedaTexto] para
 * poder probarlo sin interfaz.
 */
object BusquedaTexto {

    /**
     * Sin mayúsculas ni tildes: «Holí» y «HOLI» se buscan como «holi». NFD
     * separa cada letra de su tilde y las marcas se tiran; la «ñ» pasa a «n»,
     * como en los buscadores de las apps grandes.
     */
    fun normalizar(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            append(trozo(cp))
            i += Character.charCount(cp)
        }
    }

    /** Un carácter (punto de código) ya normalizado; puede quedar vacío o en varios. */
    private fun trozo(cp: Int): String =
        Normalizer.normalize(String(Character.toChars(cp)), Normalizer.Form.NFD)
            .replace(MARCAS, "")
            .lowercase(java.util.Locale.ROOT)

    private val MARCAS = Regex("\\p{Mn}+")

    /**
     * Dónde aparece [consulta] en [texto], como rangos del texto ORIGINAL
     * (inicio incluido, fin excluido), para poder resaltarlo tal cual se pinta
     * aunque normalizar cambie longitudes. Vacío si no aparece o si la
     * consulta está en blanco.
     */
    fun rangos(texto: String, consulta: String): List<Pair<Int, Int>> {
        val buscada = normalizar(consulta.trim())
        if (buscada.isEmpty() || texto.isEmpty()) return emptyList()
        // El texto normalizado y, para cada carácter suyo, de qué posición del original viene.
        val norm = StringBuilder()
        val origen = ArrayList<Int>()
        var i = 0
        while (i < texto.length) {
            val cp = texto.codePointAt(i)
            val n = Character.charCount(cp)
            for (c in trozo(cp)) {
                norm.append(c)
                origen.add(i)
            }
            i += n
        }
        val hechos = mutableListOf<Pair<Int, Int>>()
        var desde = 0
        while (true) {
            val p = norm.indexOf(buscada, desde)
            if (p < 0) break
            val ultimo = origen[p + buscada.length - 1]
            val finOriginal = ultimo + Character.charCount(texto.codePointAt(ultimo))
            hechos.add(origen[p] to finOriginal)
            desde = p + buscada.length
        }
        return hechos
    }

    fun coincide(texto: String?, consulta: String): Boolean =
        texto != null && rangos(texto, consulta).isNotEmpty()

    /** Un mensaje coincide por su texto, el pie de su foto o el nombre de su archivo. */
    fun mensajeCoincide(m: MessageUi, consulta: String): Boolean =
        coincide(m.body, consulta) || coincide(m.attachment?.pie, consulta) || coincide(m.attachment?.name, consulta)

    /**
     * El primer mensaje del día [diaUtcMillis] (lo que devuelve el selector de
     * fecha: medianoche UTC del día elegido) o el siguiente que exista, en la
     * zona de este aparato. -1 si no hay ninguno desde ese día.
     */
    fun indiceDesdeDia(mensajes: List<MessageUi>, diaUtcMillis: Long, zona: ZoneId = ZoneId.systemDefault()): Int {
        val dia = Instant.ofEpochMilli(diaUtcMillis).atZone(ZoneOffset.UTC).toLocalDate()
        val desde = dia.atStartOfDay(zona).toEpochSecond().toDouble()
        return mensajes.indexOfFirst { it.createdAt >= desde }
    }
}

/**
 * [base] con cada aparición de [consulta] sobre fondo: suave en todos los
 * mensajes que coinciden y fuerte en la coincidencia actual. El texto no cambia
 * (los enlaces de [base] siguen donde estaban).
 */
fun resaltarBusqueda(base: AnnotatedString, consulta: String, fondo: Color): AnnotatedString {
    val rangos = BusquedaTexto.rangos(base.text, consulta)
    if (rangos.isEmpty()) return base
    return buildAnnotatedString {
        append(base)
        for ((ini, fin) in rangos) addStyle(SpanStyle(background = fondo), ini, fin)
    }
}

/** Los dos fondos del resaltado: el de los mensajes que coinciden y el de la actual. */
@Composable
internal fun fondoResaltado(actual: Boolean): Color =
    if (actual) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f)

/**
 * La cabecera mientras se busca: una píldora flotante como la barra de
 * escribir (O97). «←» cierra; vacía, el calendario; con texto, «3 de 12» y
 * las flechas (↑ la anterior, más antigua; ↓ la siguiente). La tecla de buscar
 * del teclado va a la anterior, como en WhatsApp.
 */
@Composable
internal fun PildoraBusqueda(
    consulta: String,
    onConsulta: (String) -> Unit,
    /** «3 de 12» o «Sin resultados»; null con la consulta vacía. */
    posicion: String?,
    puedeAnterior: Boolean,
    puedeSiguiente: Boolean,
    onAnterior: () -> Unit,
    onSiguiente: () -> Unit,
    /** null = sin calendario (la lista de chats, O115). */
    onCalendario: (() -> Unit)?,
    onCerrar: () -> Unit,
) {
    val foco = remember { FocusRequester() }
    // Vacía, el teclado sale ya; si llega con la palabra puesta (desde la
    // búsqueda de la lista, O115), no: taparía justo el mensaje encontrado.
    LaunchedEffect(Unit) { if (consulta.isEmpty()) runCatching { foco.requestFocus() } }
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp,
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCerrar) {
                IconoUi(R.drawable.ic_atras, stringResource(R.string.cd_close), tam = 22.dp)
            }
            TextField(
                value = consulta,
                onValueChange = onConsulta,
                placeholder = { Text(stringResource(R.string.busqueda_placeholder)) },
                singleLine = true,
                colors = coloresCampoPildora(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (puedeAnterior) onAnterior() }),
                modifier = Modifier.weight(1f).focusRequester(foco),
            )
            if (posicion == null) {
                if (onCalendario != null) IconButton(onClick = onCalendario) {
                    IconoUi(R.drawable.ic_calendario, stringResource(R.string.busqueda_ir_fecha), tam = 22.dp)
                }
            } else {
                Text(
                    posicion,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                IconButton(onClick = onAnterior, enabled = puedeAnterior) {
                    IconoUi(R.drawable.ic_subir, stringResource(R.string.busqueda_anterior), tam = 22.dp)
                }
                IconButton(onClick = onSiguiente, enabled = puedeSiguiente) {
                    IconoUi(R.drawable.ic_bajar, stringResource(R.string.busqueda_siguiente), tam = 22.dp)
                }
            }
        }
    }
}

/**
 * «Ir a una fecha»: el selector de Material, solo hasta hoy. Devuelve la
 * medianoche UTC del día elegido (lo que da [DatePicker]); quien lo usa busca
 * el primer mensaje desde ese día con [BusquedaTexto.indiceDesdeDia].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectorFechaChat(onElegir: (Long) -> Unit, onCerrar: () -> Unit) {
    val hoyUtc = remember {
        LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val estado = rememberDatePickerState(
        initialSelectedDateMillis = hoyUtc,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= hoyUtc
            override fun isSelectableYear(year: Int) = year <= LocalDate.now().year
        },
    )
    DatePickerDialog(
        onDismissRequest = onCerrar,
        confirmButton = {
            TextButton(
                onClick = { estado.selectedDateMillis?.let(onElegir); onCerrar() },
                enabled = estado.selectedDateMillis != null,
            ) { Text(stringResource(R.string.busqueda_ir)) }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text(stringResource(R.string.cancel)) } },
    ) {
        DatePicker(state = estado)
    }
}
