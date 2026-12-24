package es.secureaudit.privchat.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import es.secureaudit.privchat.R
import es.secureaudit.privchat.agenda.DatosEntrada
import es.secureaudit.privchat.agenda.Entrada
import es.secureaudit.privchat.agenda.Fecha
import es.secureaudit.privchat.agenda.Momento
import es.secureaudit.privchat.agenda.Regla
import es.secureaudit.privchat.agenda.VistaAgenda
import es.secureaudit.privchat.agenda.ZonasDelSistema
import es.secureaudit.privchat.agenda.aInstante
import es.secureaudit.privchat.agenda.aLocal
import es.secureaudit.privchat.chat.MessageUi
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/*
 * La agenda de «Mis notas» en pantalla (docs/diseno-calendario-notas.md §8):
 * la hoja de fecha, la rejilla de mes —que hace de selector y de vista— y la
 * lista por dias. Que cae en cada seccion lo decide el nucleo
 * (`VistaAgenda`); aqui solo se pinta.
 */

/**
 * Fechas y horas como las quiere **el telefono**, no el idioma de la app
 * (§8.6): quien tiene la app en ingles y el telefono en España ve lunes
 * primero y 24 horas.
 */
internal object FormatoAgenda {
    private val region: Locale get() = Locale.getDefault(Locale.Category.FORMAT)

    private fun Fecha.aLocalDate(): LocalDate = LocalDate.of(anio, mes, dia)

    fun hora(context: Context, minutos: Int): String {
        // El reloj de Ajustes → Apariencia; «el del sistema» es lo que diga el teléfono.
        es.secureaudit.p2pmsg.comun.FormatoDeHora.sistemaDoce = !DateFormat.is24HourFormat(context)
        val patron = es.secureaudit.p2pmsg.comun.FormatoDeHora.patron()
        return LocalTime.of(minutos / 60, minutos % 60).format(DateTimeFormatter.ofPattern(patron, region))
    }

    private fun conEsqueleto(f: Fecha, esqueleto: String): String =
        f.aLocalDate().format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(region, esqueleto), region))

    /** «mar 14 oct», y con el año si no es el de ahora. */
    fun dia(f: Fecha): String = conEsqueleto(f, if (f.anio == hoy().anio) "EEEdMMM" else "EEEdMMMyyyy")

    fun diaLargo(f: Fecha): String = conEsqueleto(f, "EEEEdMMMM")

    fun mes(f: Fecha): String = conEsqueleto(f, "LLLLyyyy").replaceFirstChar { it.titlecase(region) }

    /** Solo el nombre del mes, para el calendario del año del diario, que ya dice el año arriba. */
    fun mesSolo(f: Fecha): String = conEsqueleto(f, "LLLL").replaceFirstChar { it.titlecase(region) }

    /** El nombre corto de un mes (1..12), para rotular el mapa de actividad del diario. */
    fun mesCorto(mes: Int): String = java.time.Month.of(mes).getDisplayName(TextStyle.SHORT_STANDALONE, region).replaceFirstChar { it.titlecase(region) }

    /** 1 = lunes … 7 = domingo. */
    fun primerDiaDeLaSemana(): Int = WeekFields.of(region).firstDayOfWeek.value

    fun inicialDeDia(dia: Int): String = DayOfWeek.of(dia).getDisplayName(TextStyle.NARROW_STANDALONE, region)

    fun nombreCortoDeDia(dia: Int): String = DayOfWeek.of(dia).getDisplayName(TextStyle.SHORT_STANDALONE, region)

    fun ahora(): Momento = ZonasDelSistema.aLocal(System.currentTimeMillis() / 1000)

    fun hoy(): Fecha = ahora().fecha
}

/** Los cuatro colores de las etiquetas (§8.4). Fijos: lo que se edita es el nombre. */
internal val COLORES_ETIQUETA = listOf(
    Color(0xFF4F8EF7),
    Color(0xFFE5793B),
    Color(0xFF3DAA6D),
    Color(0xFFC95B8E),
)

@Composable
internal fun nombreDeEtiqueta(etiqueta: Int, nombres: List<String>): String {
    val propio = nombres.getOrNull(etiqueta - 1).orEmpty()
    if (propio.isNotBlank()) return propio
    return stringResource(
        when (etiqueta) {
            1 -> R.string.agenda_etiqueta_1
            2 -> R.string.agenda_etiqueta_2
            3 -> R.string.agenda_etiqueta_3
            else -> R.string.agenda_etiqueta_4
        },
    )
}

/** Una frase para la regla: «cada semana · lun, jue». */
@Composable
internal fun textoDeRegla(regla: Regla): String {
    // «Cada dia» va aparte de «cada N dias»: en ruso el plural de 1 es
    // tambien el de 21 y 31, y «cada dia» no vale para ellos.
    val base = if (regla.intervalo == 1) {
        stringResource(
            when (regla.cada) {
                Regla.Frecuencia.DIARIA -> R.string.agenda_cada_dia
                Regla.Frecuencia.SEMANAL -> R.string.agenda_cada_semana
                Regla.Frecuencia.MENSUAL -> R.string.agenda_cada_mes
                Regla.Frecuencia.ANUAL -> R.string.agenda_cada_anio
            },
        )
    } else {
        when (regla.cada) {
            Regla.Frecuencia.DIARIA -> pluralStringResource(R.plurals.agenda_cada_dias, regla.intervalo, regla.intervalo)
            Regla.Frecuencia.SEMANAL -> pluralStringResource(R.plurals.agenda_cada_semanas, regla.intervalo, regla.intervalo)
            Regla.Frecuencia.MENSUAL -> pluralStringResource(R.plurals.agenda_cada_meses, regla.intervalo, regla.intervalo)
            Regla.Frecuencia.ANUAL -> pluralStringResource(R.plurals.agenda_cada_anios, regla.intervalo, regla.intervalo)
        }
    }
    val dias = if (regla.cada == Regla.Frecuencia.SEMANAL && regla.dias.isNotEmpty()) {
        " · " + regla.dias.sorted().joinToString(", ") { FormatoAgenda.nombreCortoDeDia(it) }
    } else {
        ""
    }
    val fin = when {
        regla.hasta != null -> " · " + stringResource(R.string.agenda_hasta, FormatoAgenda.dia(regla.hasta!!))
        regla.veces != null -> " · " + pluralStringResource(R.plurals.agenda_veces, regla.veces!!, regla.veces!!)
        else -> ""
    }
    return base + dias + fin
}

@Composable
internal fun textoDeAviso(minutos: Int): String = when {
    minutos == 0 -> stringResource(R.string.agenda_aviso_a_la_hora)
    minutos % (7 * 1440) == 0 -> pluralStringResource(R.plurals.agenda_aviso_semanas, minutos / (7 * 1440), minutos / (7 * 1440))
    minutos % 1440 == 0 -> pluralStringResource(R.plurals.agenda_aviso_dias, minutos / 1440, minutos / 1440)
    minutos % 60 == 0 -> pluralStringResource(R.plurals.agenda_aviso_horas, minutos / 60, minutos / 60)
    else -> pluralStringResource(R.plurals.agenda_aviso_minutos, minutos, minutos)
}

/** La linea que lleva debajo una nota con fecha: «mar 14 oct · 10:30 · cada año». */
@Composable
internal fun LineaDeFecha(entrada: Entrada, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val cuando = entrada.cuando
    val partes = ArrayList<String>()
    if (cuando != null) {
        // Anclada a otra zona: se pinta en la hora de aqui.
        val primera = if (entrada.zona == null) {
            cuando
        } else {
            ZonasDelSistema.aLocal(entrada.instanteDe(cuando.fecha, ZonasDelSistema))
        }
        val proxima = entrada.siguienteOcurrencia(FormatoAgenda.hoy()) ?: primera.fecha
        partes.add(FormatoAgenda.dia(proxima))
        if (!entrada.diaEntero) partes.add(FormatoAgenda.hora(context, primera.minutos))
        entrada.regla?.let { partes.add(textoDeRegla(it)) }
    } else {
        partes.add(stringResource(R.string.agenda_sin_fecha))
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (entrada.etiqueta in 1..COLORES_ETIQUETA.size) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(COLORES_ETIQUETA[entrada.etiqueta - 1]))
            Spacer(Modifier.width(6.dp))
        }
        IconoDecorativo(
            if (entrada.regla != null) R.drawable.ic_repetir else R.drawable.ic_calendario,
            tam = 13.dp,
            tinte = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            partes.joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------------- La rejilla de mes ----------------

/**
 * Un mes en rejilla. Es el selector de fecha y es la vista de mes: un solo
 * componente, propio, para no depender de los selectores de Material 3.
 *
 * @param marcas por dia, las etiquetas de lo que tiene (0 = sin etiqueta).
 * @param desde el primer dia que se puede elegir, o null si vale cualquiera.
 */
@Composable
internal fun RejillaMes(
    mes: Fecha,
    onMes: (Fecha) -> Unit,
    elegido: Fecha?,
    onDia: (Fecha) -> Unit,
    marcas: Map<Fecha, List<Int>> = emptyMap(),
    desde: Fecha? = null,
    hasta: Fecha? = null,
) {
    val hoy = remember { FormatoAgenda.hoy() }
    val primero = Fecha(mes.anio, mes.mes, 1)
    val primerDia = FormatoAgenda.primerDiaDeLaSemana()
    val hueco = (primero.diaDeLaSemana() - primerDia + 7) % 7
    val dias = Fecha.diasDelMes(mes.anio, mes.mes)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onMes(primero.masMeses(-1, 1)) }, enabled = primero.anio > 1970 || primero.mes > 1) {
                IconoUi(R.drawable.ic_atras, stringResource(R.string.agenda_mes_anterior))
            }
            Text(
                FormatoAgenda.mes(primero),
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clickable { onMes(Fecha(hoy.anio, hoy.mes, 1)) },
            )
            IconButton(onClick = { onMes(primero.masMeses(1, 1)) }, enabled = primero.anio < 9998) {
                // La misma flecha, del reves: un icono menos que mantener.
                androidx.compose.material3.Icon(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.ic_atras),
                    contentDescription = stringResource(R.string.agenda_mes_siguiente),
                    modifier = Modifier.size(22.dp).scale(scaleX = -1f, scaleY = 1f),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            for (i in 0 until 7) {
                Text(
                    FormatoAgenda.inicialDeDia((primerDia - 1 + i) % 7 + 1),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        val filas = (hueco + dias + 6) / 7
        for (fila in 0 until filas) {
            Row(Modifier.fillMaxWidth()) {
                for (columna in 0 until 7) {
                    val n = fila * 7 + columna - hueco + 1
                    if (n !in 1..dias) {
                        Spacer(Modifier.weight(1f).aspectRatio(1f))
                        continue
                    }
                    val dia = Fecha(mes.anio, mes.mes, n)
                    val vale = (desde == null || dia >= desde) && (hasta == null || dia <= hasta)
                    val esElegido = dia == elegido
                    Column(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .padding(2.dp)
                            .clip(CircleShape)
                            .background(if (esElegido) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .clickable(enabled = vale) { onDia(dia) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            n.toString(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = when {
                                esElegido -> MaterialTheme.colorScheme.onPrimary
                                !vale -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                                dia == hoy -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                        )
                        val suyas = marcas[dia].orEmpty()
                        Row(Modifier.height(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            for (etiqueta in suyas.take(3)) {
                                Box(
                                    Modifier.size(5.dp).clip(CircleShape).background(
                                        when {
                                            esElegido -> MaterialTheme.colorScheme.onPrimary
                                            etiqueta in 1..COLORES_ETIQUETA.size -> COLORES_ETIQUETA[etiqueta - 1]
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- La hora ----------------

/** La hora, con sus botones y su teclado. Por dentro siempre son minutos del dia. */
@Composable
internal fun SelectorHora(minutos: Int, onMinutos: (Int) -> Unit) {
    val context = LocalContext.current
    val de24 = !es.secureaudit.p2pmsg.comun.FormatoDeHora.doce
    val hora = minutos / 60
    val minuto = minutos % 60
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CampoDeNumero(
                valor = if (de24) hora else ((hora + 11) % 12 + 1),
                rango = if (de24) 0..23 else 1..12,
                etiqueta = stringResource(R.string.agenda_hora),
                onValor = { h ->
                    val nueva = if (de24) h else (h % 12) + (if (hora >= 12) 12 else 0)
                    onMinutos(nueva * 60 + minuto)
                },
            )
            Text(":", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 6.dp))
            CampoDeNumero(
                valor = minuto,
                rango = 0..59,
                etiqueta = stringResource(R.string.agenda_minuto),
                dosCifras = true,
                onValor = { onMinutos(hora * 60 + it) },
            )
        }
        // En su propia fila: al lado de los dos campos no caben en un telefono
        // estrecho y «PM» se partia en dos lineas (visto en el emulador).
        if (!de24) {
            // «AM»/«PM» del idioma de la app (上午/下午 en chino), no literales (2.22.1, §4.125).
            val amPm = java.text.DateFormatSymbols.getInstance(
                androidx.compose.ui.platform.LocalConfiguration.current.locales[0],
            ).amPmStrings
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = hora < 12,
                    onClick = { if (hora >= 12) onMinutos(minutos - 12 * 60) },
                    label = { Text(amPm[0]) },
                )
                FilterChip(
                    selected = hora >= 12,
                    onClick = { if (hora < 12) onMinutos(minutos + 12 * 60) },
                    label = { Text(amPm[1]) },
                )
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (rapida in listOf(8 * 60, 9 * 60, 12 * 60, 15 * 60, 18 * 60, 21 * 60)) {
                FilterChip(
                    selected = minutos == rapida,
                    onClick = { onMinutos(rapida) },
                    label = { Text(FormatoAgenda.hora(context, rapida)) },
                )
            }
        }
    }
}

@Composable
private fun CampoDeNumero(
    valor: Int,
    rango: IntRange,
    etiqueta: String,
    dosCifras: Boolean = false,
    onValor: (Int) -> Unit,
) {
    var texto by remember(valor) { mutableStateOf(if (dosCifras) valor.toString().padStart(2, '0') else valor.toString()) }
    OutlinedTextField(
        value = texto,
        onValueChange = { nuevo ->
            val limpio = nuevo.filter { it in '0'..'9' }.take(2)
            texto = limpio
            limpio.toIntOrNull()?.takeIf { it in rango }?.let(onValor)
        },
        label = { Text(etiqueta) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.width(84.dp),
    )
}

// ---------------- La hoja de fecha ----------------

private enum class Repite { NUNCA, DIA, SEMANA, DOS_SEMANAS, MES, ANIO, OTRA }

private enum class Fin { NUNCA, FECHA, VECES }

/**
 * Poner fecha a una nota (§8.1). Arriba, los plazos rapidos: uno de ellos
 * guarda y cierra, que son los dos toques. Debajo, a la vista y opcional,
 * todo lo demas.
 *
 * @param conTexto true cuando la nota aun no existe (se crea desde la agenda).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HojaFecha(
    inicial: Entrada?,
    textoInicial: String = "",
    conTexto: Boolean = false,
    etiquetas: List<String> = emptyList(),
    onGuardar: (texto: String, datos: DatosEntrada) -> Unit,
    onQuitar: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val ahora = remember { FormatoAgenda.ahora() }
    val hoy = ahora.fecha
    var texto by remember { mutableStateOf(textoInicial) }
    var conFecha by remember { mutableStateOf(inicial?.cuando != null || inicial == null) }
    var fecha by remember { mutableStateOf(inicial?.cuando?.fecha ?: hoy) }
    var mes by remember { mutableStateOf(Fecha(fecha.anio, fecha.mes, 1)) }
    var minutos by remember {
        mutableStateOf(inicial?.cuando?.minutos ?: (((ahora.minutos / 60) + 1).coerceAtMost(23) * 60))
    }
    var diaEntero by remember { mutableStateOf(inicial?.diaEntero == true) }
    var tarea by remember { mutableStateOf(inicial?.tipo == Entrada.Tipo.TAREA) }
    var etiqueta by remember { mutableStateOf(inicial?.etiqueta ?: 0) }
    var avisos by remember { mutableStateOf(inicial?.avisos?.toSet() ?: setOf(0)) }
    var zonaFija by remember { mutableStateOf(inicial?.zona != null) }

    val reglaInicial = inicial?.regla
    var repite by remember {
        mutableStateOf(
            when {
                reglaInicial == null -> Repite.NUNCA
                reglaInicial.hasta != null || reglaInicial.veces != null || reglaInicial.dias.isNotEmpty() -> Repite.OTRA
                reglaInicial.intervalo == 1 -> when (reglaInicial.cada) {
                    Regla.Frecuencia.DIARIA -> Repite.DIA
                    Regla.Frecuencia.SEMANAL -> Repite.SEMANA
                    Regla.Frecuencia.MENSUAL -> Repite.MES
                    Regla.Frecuencia.ANUAL -> Repite.ANIO
                }
                reglaInicial.intervalo == 2 && reglaInicial.cada == Regla.Frecuencia.SEMANAL -> Repite.DOS_SEMANAS
                else -> Repite.OTRA
            },
        )
    }
    var cada by remember { mutableStateOf(reglaInicial?.cada ?: Regla.Frecuencia.SEMANAL) }
    var intervalo by remember { mutableStateOf(reglaInicial?.intervalo ?: 1) }
    var diasSemana by remember { mutableStateOf(reglaInicial?.dias ?: emptySet()) }
    var fin by remember {
        mutableStateOf(
            when {
                reglaInicial?.hasta != null -> Fin.FECHA
                reglaInicial?.veces != null -> Fin.VECES
                else -> Fin.NUNCA
            },
        )
    }
    var hasta by remember { mutableStateOf(reglaInicial?.hasta ?: hoy.masMeses(3)) }
    var mesHasta by remember { mutableStateOf(Fecha(hasta.anio, hasta.mes, 1)) }
    var veces by remember { mutableStateOf(reglaInicial?.veces ?: 10) }
    var menuRepite by remember { mutableStateOf(false) }

    fun regla(): Regla? = when (repite) {
        Repite.NUNCA -> null
        Repite.DIA -> Regla(Regla.Frecuencia.DIARIA)
        Repite.SEMANA -> Regla(Regla.Frecuencia.SEMANAL)
        Repite.DOS_SEMANAS -> Regla(Regla.Frecuencia.SEMANAL, 2)
        Repite.MES -> Regla(Regla.Frecuencia.MENSUAL)
        Repite.ANIO -> Regla(Regla.Frecuencia.ANUAL)
        Repite.OTRA -> Regla(
            cada = cada,
            intervalo = intervalo.coerceIn(1, Regla.INTERVALO_MAX),
            dias = if (cada == Regla.Frecuencia.SEMANAL) diasSemana else emptySet(),
            hasta = hasta.takeIf { fin == Fin.FECHA && it >= fecha },
            veces = veces.coerceIn(1, Regla.VECES_MAX).takeIf { fin == Fin.VECES },
        )
    }

    fun datos(cuando: Momento?, entero: Boolean = diaEntero): DatosEntrada = DatosEntrada(
        tipo = if (tarea) Entrada.Tipo.TAREA else Entrada.Tipo.CITA,
        diaEntero = entero,
        cuando = cuando,
        zona = if (zonaFija && cuando != null) (inicial?.zona ?: ZonasDelSistema.delAparato()) else null,
        duracionMin = inicial?.duracionMin,
        regla = if (cuando != null) regla() else null,
        avisos = avisos.toList(),
        etiqueta = etiqueta,
    )

    val puedeGuardar = !conTexto || texto.isNotBlank()

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(if (inicial == null) R.string.agenda_poner_fecha else R.string.agenda_cambiar_fecha),
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(12.dp))
                if (conTexto) {
                    OutlinedTextField(
                        value = texto,
                        onValueChange = { if (it.length <= 2000) texto = it },
                        placeholder = { Text(stringResource(R.string.agenda_que)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 4,
                    )
                    Spacer(Modifier.height(12.dp))
                }

                // Los plazos rapidos: guardan y cierran.
                val tarde = Momento(hoy, 18 * 60).takeIf { it > ahora }
                val manana = Momento(hoy.masDias(1), 9 * 60)
                val lunes = Momento(hoy.lunes().masDias(7), 9 * 60)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((etiquetaPlazo, momento) in listOfNotNull(
                        tarde?.let { stringResource(R.string.agenda_rapido_hoy, FormatoAgenda.hora(context, it.minutos)) to it },
                        stringResource(R.string.agenda_rapido_manana, FormatoAgenda.hora(context, manana.minutos)) to manana,
                        "${FormatoAgenda.nombreCortoDeDia(1)} ${FormatoAgenda.hora(context, lunes.minutos)}" to lunes,
                    )) {
                        FilterChip(
                            selected = false,
                            enabled = puedeGuardar,
                            onClick = {
                                onGuardar(texto, datos(momento, entero = false))
                                onDismiss()
                            },
                            label = { Text(etiquetaPlazo) },
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = tarea, onCheckedChange = { tarea = it })
                    Text(stringResource(R.string.agenda_es_tarea), modifier = Modifier.clickable { tarea = !tarea })
                }
                // Una tarea puede no tener fecha; una cita, no.
                if (tarea) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = !conFecha, onCheckedChange = { conFecha = !it })
                        Text(stringResource(R.string.agenda_sin_fecha), modifier = Modifier.clickable { conFecha = !conFecha })
                    }
                }

                if (conFecha || !tarea) {
                    RejillaMes(mes = mes, onMes = { mes = it }, elegido = fecha, onDia = { fecha = it })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = diaEntero, onCheckedChange = { diaEntero = it })
                        Text(stringResource(R.string.agenda_todo_el_dia), modifier = Modifier.clickable { diaEntero = !diaEntero })
                    }
                    if (!diaEntero) SelectorHora(minutos) { minutos = it }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()
                    // Repetir.
                    Box {
                        TextButton(onClick = { menuRepite = true }) {
                            IconoDecorativo(R.drawable.ic_repetir, tam = 18.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(R.string.agenda_repetir) + ": " + (regla()?.let { textoDeRegla(it) } ?: stringResource(R.string.agenda_nunca)),
                            )
                        }
                        DropdownMenu(expanded = menuRepite, onDismissRequest = { menuRepite = false }) {
                            for ((opcion, nombre) in listOf(
                                Repite.NUNCA to stringResource(R.string.agenda_nunca),
                                Repite.DIA to stringResource(R.string.agenda_cada_dia),
                                Repite.SEMANA to stringResource(R.string.agenda_cada_semana),
                                Repite.DOS_SEMANAS to pluralStringResource(R.plurals.agenda_cada_semanas, 2, 2),
                                Repite.MES to stringResource(R.string.agenda_cada_mes),
                                Repite.ANIO to stringResource(R.string.agenda_cada_anio),
                                Repite.OTRA to stringResource(R.string.agenda_repetir_otra),
                            )) {
                                DropdownMenuItem(text = { Text(nombre) }, onClick = { repite = opcion; menuRepite = false })
                            }
                        }
                    }
                    if (repite == Repite.OTRA) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.agenda_cada))
                            Spacer(Modifier.width(8.dp))
                            CampoDeNumero(intervalo, 1..99, "", onValor = { intervalo = it })
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for ((f, nombre) in listOf(
                                Regla.Frecuencia.DIARIA to stringResource(R.string.agenda_unidad_dias),
                                Regla.Frecuencia.SEMANAL to stringResource(R.string.agenda_unidad_semanas),
                                Regla.Frecuencia.MENSUAL to stringResource(R.string.agenda_unidad_meses),
                                Regla.Frecuencia.ANUAL to stringResource(R.string.agenda_unidad_anios),
                            )) {
                                FilterChip(selected = cada == f, onClick = { cada = f }, label = { Text(nombre) })
                            }
                        }
                        if (cada == Regla.Frecuencia.SEMANAL) {
                            val primerDia = FormatoAgenda.primerDiaDeLaSemana()
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (i in 0 until 7) {
                                    val d = (primerDia - 1 + i) % 7 + 1
                                    FilterChip(
                                        selected = d in diasSemana,
                                        onClick = { diasSemana = if (d in diasSemana) diasSemana - d else diasSemana + d },
                                        label = { Text(FormatoAgenda.nombreCortoDeDia(d)) },
                                    )
                                }
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = fin == Fin.NUNCA, onClick = { fin = Fin.NUNCA }, label = { Text(stringResource(R.string.agenda_fin_nunca)) })
                            FilterChip(selected = fin == Fin.FECHA, onClick = { fin = Fin.FECHA }, label = { Text(stringResource(R.string.agenda_fin_fecha)) })
                            FilterChip(selected = fin == Fin.VECES, onClick = { fin = Fin.VECES }, label = { Text(stringResource(R.string.agenda_fin_veces)) })
                        }
                        if (fin == Fin.FECHA) {
                            RejillaMes(mes = mesHasta, onMes = { mesHasta = it }, elegido = hasta, onDia = { hasta = it }, desde = fecha)
                        }
                        if (fin == Fin.VECES) CampoDeNumero(veces, 1..99, "", onValor = { veces = it })
                    }
                    // Los meses que no tienen ese dia (§6.2): se dice cuando aplica.
                    val r = regla()
                    if (r != null && fecha.dia > 28 && (r.cada == Regla.Frecuencia.MENSUAL || (r.cada == Regla.Frecuencia.ANUAL && fecha.mes == 2))) {
                        Text(
                            stringResource(R.string.agenda_meses_cortos),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // Avisar: hasta tres.
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.agenda_avisar), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (m in (listOf(0, 10, 30, 60, 1440, 7 * 1440) + avisos).distinct().sorted()) {
                            FilterChip(
                                selected = m in avisos,
                                onClick = {
                                    avisos = when {
                                        m in avisos -> avisos - m
                                        avisos.size < Entrada.AVISOS_MAX -> avisos + m
                                        else -> avisos
                                    }
                                },
                                label = { Text(textoDeAviso(m)) },
                            )
                        }
                    }
                    if (avisos.isEmpty()) {
                        Text(
                            stringResource(R.string.agenda_sin_avisos),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = zonaFija, onCheckedChange = { zonaFija = it })
                        Column(Modifier.clickable { zonaFija = !zonaFija }) {
                            Text(stringResource(R.string.agenda_hora_fija, inicial?.zona ?: ZonasDelSistema.delAparato()))
                            Text(
                                stringResource(R.string.agenda_hora_fija_expl),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Etiqueta.
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 1..Entrada.ETIQUETAS) {
                        FilterChip(
                            selected = etiqueta == i,
                            onClick = { etiqueta = if (etiqueta == i) 0 else i },
                            leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(COLORES_ETIQUETA[i - 1])) },
                            label = { Text(nombreDeEtiqueta(i, etiquetas)) },
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                // «Quitar la fecha» va en su propia linea: con la letra grande
                // del sistema los tres botones no caben en una y Guardar salia
                // letra a letra (fallo 91).
                if (onQuitar != null) {
                    TextButton(onClick = { onQuitar(); onDismiss() }) {
                        Text(stringResource(R.string.agenda_quitar_fecha), color = MaterialTheme.colorScheme.error)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), softWrap = false) }
                    Button(
                        enabled = puedeGuardar,
                        onClick = {
                            val cuando = if (conFecha || !tarea) Momento(fecha, if (diaEntero) 0 else minutos) else null
                            onGuardar(texto, datos(cuando))
                            onDismiss()
                        },
                    ) { Text(stringResource(R.string.agenda_guardar), softWrap = false) }
                }
            }
        }
    }
}

/**
 * Elegir un momento cualquiera: el recordatorio de un mensaje y el envio
 * programado, que hasta la 2.11.0 solo tenian plazos fijos (§8.1, §11.2).
 *
 * @param maximoS lo mas lejos que se puede elegir, en segundos desde ahora.
 */
@Composable
internal fun MomentoDialog(
    titulo: String,
    maximoS: Double? = null,
    onElegir: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    val ahora = remember { FormatoAgenda.ahora() }
    var fecha by remember { mutableStateOf(ahora.fecha) }
    var mes by remember { mutableStateOf(Fecha(fecha.anio, fecha.mes, 1)) }
    var minutos by remember { mutableStateOf(((ahora.minutos / 60) + 1).coerceAtMost(23) * 60) }
    val tope = remember(maximoS) { maximoS?.let { ZonasDelSistema.aLocal((System.currentTimeMillis() / 1000.0 + it).toLong()).fecha } }
    val instante = ZonasDelSistema.aInstante(Momento(fecha, minutos))
    val enElFuturo = instante > System.currentTimeMillis() / 1000
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(titulo) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                RejillaMes(mes = mes, onMes = { mes = it }, elegido = fecha, onDia = { fecha = it }, desde = ahora.fecha, hasta = tope)
                Spacer(Modifier.height(8.dp))
                SelectorHora(minutos) { minutos = it }
                if (!enElFuturo) {
                    Text(
                        stringResource(R.string.agenda_ya_paso),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = enElFuturo, onClick = { onDismiss(); onElegir(instante.toDouble()) }) {
                Text(stringResource(R.string.agenda_guardar))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

// ---------------- La pestaña Agenda ----------------

/**
 * Todo lo que la pantalla de Mis notas necesita para ser tambien agenda. Va
 * junto para que `ChatScreen` no gane diez parametros que solo usa un chat.
 */
class AgendaDeNotas(
    val acciones: AccionesAgenda,
    /** Recordatorios de otros chats y envios programados: se enseñan mezclados. */
    val sueltos: List<VistaAgenda.Suelto>,
    /** Los nombres que el usuario puso a sus etiquetas; vacio = el de por defecto. */
    val etiquetas: List<String>,
    val nombreDeChat: (String) -> String,
    val conPin: Boolean,
    val onCasilla: (msgId: String, linea: Int) -> Unit,
    /** Cambiar el nombre de una etiqueta (1..4); cadena vacia = volver al de por defecto. */
    val onEtiqueta: (etiqueta: Int, nombre: String) -> Unit,
    /** «Vaciar Mis notas»: solo las notas, o todo con la agenda (§10.1). */
    val onVaciar: (conservarAgenda: Boolean) -> Unit,
    /** El diario (docs/diseno-diario-notas.md): va aqui para que `ChatScreen` no gane otro parametro. */
    val diario: DiarioDeNotas,
    /** Tocar la foto o el nombre de Mis notas abre «Mi perfil», como en un chat abre el del contacto. */
    val onMiPerfil: () -> Unit,
    /** Los cuadernos (docs/diseno-diario-notas.md §8.2): poner una nota en uno (1..4) o sacarla (0). */
    val onCuaderno: (msgId: String, etiqueta: Int) -> Unit = { _, _ -> },
    /** El cuaderno que la pantalla tiene abierto (su filtro): lo que se escriba entra en él. 0 = ninguno. */
    val onCuadernoAbierto: (Int) -> Unit = {},
)

/**
 * Mis notas tal como sale en la lista de chats: con su nombre y, debajo, lo
 * proximo de hoy o de mañana si lo hay (§8.2); si no, la ultima nota, como
 * siempre. No enseña mas de lo que ya enseñaba la vista previa.
 */
@Composable
fun notasConLoProximo(state: es.secureaudit.privchat.chat.ChatState): es.secureaudit.privchat.chat.ContactUi? {
    val notas = state.notas ?: return null
    val context = LocalContext.current
    // Clave estrecha (2.24.0, docs/diagnostico-fluidez-calculadora.md §3.4.3):
    // solo los mensajes de Mis notas. Con `state` entero se recalculaba con
    // CADA refresco del motor (cualquier ACK, relleno o mensaje de otro chat)
    // filtrando todas las notas.
    // Y el minuto: «lo próximo» depende de la hora, así que se rehace como
    // mucho una vez por minuto aunque las notas no cambien.
    val mensajesNotas = state.messages(notas.peerId)
    val minuto = System.currentTimeMillis() / 60_000
    val proximo = remember(mensajesNotas, minuto) {
        val conFecha = mensajesNotas.filter { it.agenda != null }
            .map { VistaAgenda.Nota(it.id, it.preview(), it.agenda) }
        VistaAgenda.proximo(conFecha, System.currentTimeMillis() / 1000, ZonasDelSistema)
    }
    val debajo = proximo?.let { f ->
        val dia = stringResource(if (f.seccion == VistaAgenda.Seccion.HOY) R.string.fecha_hoy else R.string.agenda_manana)
        val hora = if (f.entrada?.diaEntero == true) "" else " " + FormatoAgenda.hora(context, f.momento?.minutos ?: 0)
        "$dia$hora · ${f.texto}"
    }
    return notas.copy(name = stringResource(R.string.notas_titulo), lastMessage = debajo ?: notas.lastMessage)
}

/** Lo que la pantalla de Mis notas necesita del motor para ser tambien agenda. */
@Composable
fun agendaDeNotas(
    engine: es.secureaudit.privchat.chat.ChatEngine,
    state: es.secureaudit.privchat.chat.ChatState,
    contact: es.secureaudit.privchat.chat.ContactUi,
    conPin: Boolean,
    /** Como se hace algo fuera del hilo de la interfaz: lo sabe la actividad. */
    enFondo: (() -> Unit) -> Unit,
    onAbrirChat: (String) -> Unit,
    onMiPerfil: () -> Unit = {},
    /** Para llevar a «Exportar para leer» lo ya transcrito de las notas de voz. */
    traduccion: es.secureaudit.p2pmsg.traduccion.ServicioTraduccion? = null,
): AgendaDeNotas = AgendaDeNotas(
    acciones = AccionesAgenda(
        onNueva = { texto, datos -> enFondo { engine.guardarNotaConFecha(texto, datos) } },
        onFecha = { id, datos -> enFondo { engine.ponerFecha(id, datos) } },
        onQuitarFecha = { id -> enFondo { engine.quitarFecha(id) } },
        onHecha = { id, hecha, ocurrencia -> enFondo { engine.marcarHecha(id, hecha, ocurrencia) } },
        onSaltar = { id, ocurrencia -> enFondo { engine.saltarOcurrencia(id, ocurrencia) } },
        onPosponer = { id, hasta -> enFondo { engine.posponerAviso(id, hasta) } },
        onQuitarPendiente = { id -> enFondo { engine.setMensajePendiente(id, false) } },
        onQuitarRecordatorio = { id -> enFondo { engine.setRecordatorio(id, null) } },
        onBorrar = { id -> enFondo { engine.deleteMessage(id) } },
        onIrA = { chatId, _ -> if (chatId != null) onAbrirChat(chatId) },
    ),
    // Lo que tiene hora en otros chats —un recordatorio, un envio
    // programado— se enseña mezclado con lo de Mis notas.
    sueltos = remember(state) { engine.sueltosDeAgenda() },
    etiquetas = remember(state) { runCatching { engine.etiquetasAgenda() }.getOrDefault(emptyList()) },
    nombreDeChat = { chatId ->
        if (chatId == contact.peerId) contact.name
        else state.contact(chatId)?.name ?: state.grupo(chatId)?.nombre.orEmpty()
    },
    conPin = conPin,
    onCasilla = { id, linea -> enFondo { engine.alternarCasilla(id, linea) } },
    onEtiqueta = { etiqueta, nombre -> enFondo { engine.setEtiquetaAgenda(etiqueta, nombre) } },
    onVaciar = { conservar -> enFondo { engine.clearConversation(contact.peerId, conservar) } },
    diario = diarioDeNotas(engine, state, contact, enFondo, traduccion),
    onMiPerfil = onMiPerfil,
    onCuaderno = { id, etiqueta -> enFondo { engine.ponerCuaderno(id, etiqueta) } },
    onCuadernoAbierto = { engine.cuadernoAbierto = it },
)

/** La pestaña de Mis notas que se uso la ultima vez (§8.2). Solo en memoria: no dice nada a nadie. */
internal object UltimaPestana {
    var agenda: Boolean = false
    var diario: Boolean = false

    /** El mes que el calendario del año del diario pide abrir en la agenda; se consume al pintarla. */
    var mesDeAgenda: Fecha? = null

    /**
     * El dia que se esta mirando, compartido por el diario y la vista de mes
     * de la agenda: al cambiar de pestaña se sigue en el mismo dia.
     */
    var dia: Fecha? = null
        set(valor) {
            field = valor
            puestoEl = FormatoAgenda.hoy()
        }
    private var puestoEl: Fecha? = null

    /** El dia elegido, si se eligio hoy: al dia siguiente se vuelve a empezar por hoy. */
    fun diaVigente(): Fecha? = dia.takeIf { puestoEl == FormatoAgenda.hoy() }
}

private enum class Filtro { TODO, CITAS, TAREAS, HECHAS }

/** Lo que la pestaña le pide a quien la pone. Todo local. */
class AccionesAgenda(
    val onNueva: (texto: String, datos: DatosEntrada) -> Unit,
    val onFecha: (msgId: String, datos: DatosEntrada) -> Unit,
    val onQuitarFecha: (msgId: String) -> Unit,
    val onHecha: (msgId: String, hecha: Boolean, ocurrencia: Fecha?) -> Unit,
    val onSaltar: (msgId: String, ocurrencia: Fecha) -> Unit,
    val onPosponer: (msgId: String, hasta: Double) -> Unit,
    val onQuitarPendiente: (msgId: String) -> Unit,
    val onQuitarRecordatorio: (msgId: String) -> Unit,
    val onBorrar: (msgId: String) -> Unit,
    /** Ir al mensaje: en Mis notas ([chatId] null) o en el chat que sea. */
    val onIrA: (chatId: String?, msgId: String) -> Unit,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PantallaAgenda(
    notas: List<MessageUi>,
    sueltos: List<VistaAgenda.Suelto>,
    etiquetas: List<String>,
    nombreDeChat: (String) -> String,
    /** Con PIN, la nota honesta de la cabecera (Apendice B del diseño). */
    conPin: Boolean,
    acciones: AccionesAgenda,
    onEtiqueta: (etiqueta: Int, nombre: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val ahoraS = rememberAhoraSegundos().toLong()
    val mesPedido = remember { UltimaPestana.mesDeAgenda.also { UltimaPestana.mesDeAgenda = null } }
    var enMes by remember { mutableStateOf(mesPedido != null) }
    var filtro by remember { mutableStateOf(Filtro.TODO) }
    var etiquetaFiltro by remember { mutableStateOf(0) }
    val diaDeEntrada = remember { mesPedido ?: UltimaPestana.diaVigente() ?: FormatoAgenda.hoy() }
    var mes by remember { mutableStateOf(Fecha(diaDeEntrada.anio, diaDeEntrada.mes, 1)) }
    var diaElegido by remember { mutableStateOf(diaDeEntrada) }
    var creando by remember { mutableStateOf<Fecha?>(null) }
    var editando by remember { mutableStateOf<VistaAgenda.Fila?>(null) }
    var borrando by remember { mutableStateOf<VistaAgenda.Fila?>(null) }
    var nombrando by remember { mutableStateOf(false) }

    val delNucleo = remember(notas) {
        notas.filter { !it.borradoRemoto }.map { VistaAgenda.Nota(it.id, it.preview(), it.agenda, it.pendiente) }
    }
    fun pasa(f: VistaAgenda.Fila): Boolean {
        if (etiquetaFiltro != 0 && f.entrada?.etiqueta != etiquetaFiltro) return false
        return when (filtro) {
            Filtro.TODO -> true
            Filtro.CITAS -> f.clase == VistaAgenda.Clase.ENTRADA && f.entrada?.tipo == Entrada.Tipo.CITA
            Filtro.TAREAS -> f.clase == VistaAgenda.Clase.PENDIENTE || f.entrada?.tipo == Entrada.Tipo.TAREA
            Filtro.HECHAS -> f.hecha
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(selected = !enMes, onClick = { enMes = false }, label = { Text(stringResource(R.string.agenda_vista_lista)) })
            FilterChip(selected = enMes, onClick = { enMes = true }, label = { Text(stringResource(R.string.agenda_vista_mes)) })
            Box(Modifier.height(24.dp).width(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
            for ((f, nombre) in listOf(
                Filtro.TODO to stringResource(R.string.agenda_filtro_todo),
                Filtro.CITAS to stringResource(R.string.agenda_filtro_citas),
                Filtro.TAREAS to stringResource(R.string.agenda_filtro_tareas),
                Filtro.HECHAS to stringResource(R.string.agenda_filtro_hechas),
            )) {
                FilterChip(selected = filtro == f, onClick = { filtro = f }, label = { Text(nombre) })
            }
            for (i in 1..Entrada.ETIQUETAS) {
                FilterChip(
                    selected = etiquetaFiltro == i,
                    onClick = { etiquetaFiltro = if (etiquetaFiltro == i) 0 else i },
                    leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(COLORES_ETIQUETA[i - 1])) },
                    label = { Text(nombreDeEtiqueta(i, etiquetas)) },
                )
            }
            TextButton(onClick = { nombrando = true }) { Text(stringResource(R.string.agenda_etiquetas_nombres)) }
        }
        if (conPin) {
            Text(
                stringResource(R.string.agenda_nota_pin),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (enMes) {
                val ultimo = Fecha(mes.anio, mes.mes, Fecha.diasDelMes(mes.anio, mes.mes))
                val marcas = remember(delNucleo, sueltos, mes) {
                    VistaAgenda.marcas(delNucleo, sueltos, mes, ultimo, ZonasDelSistema)
                }
                val delDia = remember(delNucleo, sueltos, diaElegido, ahoraS) {
                    VistaAgenda.delDia(delNucleo, sueltos, diaElegido, ahoraS, ZonasDelSistema)
                }.filter { pasa(it) }
                LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 88.dp)) {
                    item {
                        RejillaMes(mes = mes, onMes = { mes = it }, elegido = diaElegido, onDia = { diaElegido = it; UltimaPestana.dia = it }, marcas = marcas)
                        CabeceraDeSeccion(FormatoAgenda.diaLargo(diaElegido))
                    }
                    if (delDia.isEmpty()) item { VacioDeAgenda(stringResource(R.string.agenda_dia_vacio)) }
                    items(delDia, key = { "${it.msgId}-${it.ocurrencia?.aTexto()}-${it.clase}" }) { fila ->
                        FilaDeAgenda(fila, conDia = false, nombreDeChat, acciones, onEditar = { editando = fila }, onBorrar = { borrando = fila })
                    }
                }
            } else {
                val filas = remember(delNucleo, sueltos, ahoraS, filtro) {
                    VistaAgenda.lista(delNucleo, sueltos, ahoraS, ZonasDelSistema, todasLasHechas = filtro == Filtro.HECHAS)
                }.filter { pasa(it) }
                LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 88.dp)) {
                    if (filas.isEmpty()) item { VacioDeAgenda(stringResource(R.string.agenda_vacia)) }
                    for (seccion in VistaAgenda.Seccion.entries) {
                        val suyas = filas.filter { it.seccion == seccion }
                        if (suyas.isEmpty()) continue
                        item(key = "seccion-$seccion") {
                            CabeceraDeSeccion(
                                stringResource(
                                    when (seccion) {
                                        VistaAgenda.Seccion.ATRASADO -> R.string.agenda_atrasado
                                        VistaAgenda.Seccion.HOY -> R.string.fecha_hoy
                                        VistaAgenda.Seccion.MANANA -> R.string.agenda_manana
                                        VistaAgenda.Seccion.SEMANA -> R.string.agenda_esta_semana
                                        VistaAgenda.Seccion.DESPUES -> R.string.agenda_despues
                                        VistaAgenda.Seccion.SIN_FECHA -> R.string.agenda_sin_fecha
                                        VistaAgenda.Seccion.HECHAS -> R.string.agenda_filtro_hechas
                                    },
                                ),
                                alerta = seccion == VistaAgenda.Seccion.ATRASADO,
                            )
                        }
                        items(suyas, key = { "${it.seccion}-${it.msgId}-${it.ocurrencia?.aTexto()}-${it.clase}" }) { fila ->
                            FilaDeAgenda(
                                fila,
                                conDia = seccion !in setOf(VistaAgenda.Seccion.HOY, VistaAgenda.Seccion.MANANA),
                                nombreDeChat, acciones,
                                onEditar = { editando = fila },
                                onBorrar = { borrando = fila },
                            )
                        }
                    }
                }
            }
            Button(
                onClick = { creando = if (enMes) diaElegido else FormatoAgenda.hoy() },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            ) {
                IconoDecorativo(R.drawable.ic_calendario, tam = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.agenda_nueva))
            }
        }
    }

    if (nombrando) {
        val porDefecto = (1..Entrada.ETIQUETAS).map { nombreDeEtiqueta(it, emptyList()) }
        var nombres by remember { mutableStateOf((1..Entrada.ETIQUETAS).map { etiquetas.getOrNull(it - 1).orEmpty() }) }
        AlertDialog(
            onDismissRequest = { nombrando = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.agenda_etiquetas_nombres)) },
            text = {
                Column {
                    for (i in 1..Entrada.ETIQUETAS) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(COLORES_ETIQUETA[i - 1]))
                            Spacer(Modifier.width(8.dp))
                            OutlinedTextField(
                                value = nombres[i - 1],
                                onValueChange = { nuevo ->
                                    if (nuevo.length <= 24) nombres = nombres.toMutableList().also { it[i - 1] = nuevo }
                                },
                                placeholder = { Text(porDefecto[i - 1]) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    for (i in 1..Entrada.ETIQUETAS) {
                        if (nombres[i - 1] != etiquetas.getOrNull(i - 1).orEmpty()) onEtiqueta(i, nombres[i - 1])
                    }
                    nombrando = false
                }) { Text(stringResource(R.string.agenda_guardar)) }
            },
            dismissButton = { TextButton(onClick = { nombrando = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    creando?.let { dia ->
        HojaFecha(
            inicial = null,
            conTexto = true,
            etiquetas = etiquetas,
            onGuardar = { texto, datos ->
                // Desde la vista de mes, el dia tocado es el que se propone.
                val cuando = datos.cuando
                acciones.onNueva(
                    texto,
                    if (cuando != null && cuando.fecha == FormatoAgenda.hoy() && dia != cuando.fecha && enMes) {
                        datos.copy(cuando = Momento(dia, cuando.minutos))
                    } else {
                        datos
                    },
                )
            },
            onDismiss = { creando = null },
        )
    }
    editando?.let { fila ->
        HojaFecha(
            inicial = fila.entrada ?: Entrada(fila.msgId, tipo = Entrada.Tipo.TAREA),
            etiquetas = etiquetas,
            onGuardar = { _, datos -> acciones.onFecha(fila.msgId, datos) },
            onQuitar = if (fila.entrada != null) { { acciones.onQuitarFecha(fila.msgId) } } else null,
            onDismiss = { editando = null },
        )
    }
    borrando?.let { fila ->
        val repetida = fila.entrada?.regla != null && fila.ocurrencia != null
        AlertDialog(
            onDismissRequest = { borrando = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.agenda_borrar_titulo)) },
            text = { Text(stringResource(if (repetida) R.string.agenda_borrar_repetida else R.string.agenda_borrar_texto)) },
            confirmButton = {
                TextButton(onClick = { acciones.onBorrar(fila.msgId); borrando = null }) {
                    Text(
                        stringResource(if (repetida) R.string.agenda_borrar_todas else R.string.msg_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                Row {
                    if (repetida) {
                        TextButton(onClick = { acciones.onSaltar(fila.msgId, fila.ocurrencia!!); borrando = null }) {
                            Text(stringResource(R.string.agenda_borrar_solo_esta))
                        }
                    }
                    TextButton(onClick = { borrando = null }) { Text(stringResource(R.string.cancel)) }
                }
            },
        )
    }
}

@Composable
private fun CabeceraDeSeccion(texto: String, alerta: Boolean = false) {
    Text(
        texto.uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelMedium,
        color = if (alerta) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun VacioDeAgenda(texto: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            texto,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FilaDeAgenda(
    fila: VistaAgenda.Fila,
    conDia: Boolean,
    nombreDeChat: (String) -> String,
    acciones: AccionesAgenda,
    onEditar: () -> Unit,
    onBorrar: () -> Unit,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val entrada = fila.entrada
    val esTarea = fila.clase == VistaAgenda.Clase.PENDIENTE || entrada?.tipo == Entrada.Tipo.TAREA
    val apagada = fila.hecha || (fila.pasada && !esTarea)
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(onClick = { menu = true }, onLongClick = { menu = true })
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (esTarea || fila.hecha) {
                Checkbox(
                    checked = fila.hecha,
                    onCheckedChange = { marcada ->
                        if (fila.clase == VistaAgenda.Clase.PENDIENTE) {
                            acciones.onQuitarPendiente(fila.msgId)
                        } else {
                            acciones.onHecha(fila.msgId, marcada, fila.ocurrencia)
                        }
                    },
                )
            } else {
                Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
                    IconoDecorativo(
                        when (fila.clase) {
                            VistaAgenda.Clase.RECORDATORIO -> R.drawable.ic_temporizador
                            VistaAgenda.Clase.PROGRAMADO -> R.drawable.ic_reenviar
                            else -> R.drawable.ic_calendario
                        },
                        tam = 18.dp,
                        tinte = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    fila.texto,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (fila.hecha) TextDecoration.LineThrough else null,
                    color = if (apagada) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                val detalle = ArrayList<String>()
                fila.momento?.let { m ->
                    if (conDia) detalle.add(FormatoAgenda.dia(m.fecha))
                    if (entrada?.diaEntero == true) {
                        detalle.add(stringResource(R.string.agenda_todo_el_dia))
                    } else {
                        detalle.add(FormatoAgenda.hora(context, m.minutos))
                    }
                }
                when (fila.clase) {
                    VistaAgenda.Clase.RECORDATORIO ->
                        detalle.add(stringResource(R.string.agenda_recordatorio_de, fila.chatId?.let(nombreDeChat).orEmpty()))
                    VistaAgenda.Clase.PROGRAMADO ->
                        detalle.add(stringResource(R.string.agenda_envio_a, fila.chatId?.let(nombreDeChat).orEmpty()))
                    else -> Unit
                }
                entrada?.regla?.let { detalle.add(textoDeRegla(it)) }
                entrada?.zona?.let { detalle.add(it) }
                entrada?.pospuesto?.let { hasta ->
                    val m = ZonasDelSistema.aLocal(hasta.toLong())
                    detalle.add(stringResource(R.string.agenda_pospuesto_a, FormatoAgenda.hora(context, m.minutos)))
                }
                if (detalle.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (entrada != null && entrada.etiqueta in 1..COLORES_ETIQUETA.size) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(COLORES_ETIQUETA[entrada.etiqueta - 1]))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            detalle.joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (fila.seccion == VistaAgenda.Seccion.ATRASADO && !fila.hecha) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            fun cerrar(accion: () -> Unit): () -> Unit = { menu = false; accion() }
            val deNotas = fila.clase == VistaAgenda.Clase.ENTRADA || fila.clase == VistaAgenda.Clase.PENDIENTE
            if (fila.clase == VistaAgenda.Clase.ENTRADA && !esTarea) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (fila.hecha) R.string.agenda_deshacer else R.string.aviso_hecho)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_marca) },
                    onClick = cerrar { acciones.onHecha(fila.msgId, !fila.hecha, fila.ocurrencia) },
                )
            }
            if (deNotas) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (entrada == null) R.string.agenda_poner_fecha else R.string.agenda_cambiar_fecha)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_calendario) },
                    onClick = cerrar(onEditar),
                )
            }
            if (fila.clase == VistaAgenda.Clase.ENTRADA && fila.instante != null && !fila.hecha) {
                val ahora = System.currentTimeMillis() / 1000.0
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.agenda_posponer_10)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
                    onClick = cerrar { acciones.onPosponer(fila.msgId, ahora + 600) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.agenda_posponer_60)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
                    onClick = cerrar { acciones.onPosponer(fila.msgId, ahora + 3600) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.agenda_posponer_manana)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
                    onClick = cerrar {
                        val manana = Momento(FormatoAgenda.hoy().masDias(1), Entrada.HORA_DIA_ENTERO)
                        acciones.onPosponer(fila.msgId, ZonasDelSistema.aInstante(manana).toDouble())
                    },
                )
            }
            if (entrada?.regla != null && fila.ocurrencia != null && !fila.hecha) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.agenda_saltar)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_repetir) },
                    onClick = cerrar { acciones.onSaltar(fila.msgId, fila.ocurrencia!!) },
                )
            }
            if (fila.clase == VistaAgenda.Clase.RECORDATORIO) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.recordatorio_quitar)) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_temporizador) },
                    onClick = cerrar { acciones.onQuitarRecordatorio(fila.msgId) },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.agenda_ir_al_mensaje)) },
                leadingIcon = { IconoDecorativo(R.drawable.ic_texto) },
                onClick = cerrar { acciones.onIrA(fila.chatId, fila.msgId) },
            )
            if (deNotas) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_delete), color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { IconoDecorativo(R.drawable.ic_borrar) },
                    onClick = cerrar(onBorrar),
                )
            }
        }
    }
}
