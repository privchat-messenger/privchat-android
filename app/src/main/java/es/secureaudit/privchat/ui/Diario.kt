package es.secureaudit.privchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.R
import es.secureaudit.privchat.agenda.Fecha
import es.secureaudit.privchat.agenda.VistaAgenda
import es.secureaudit.privchat.agenda.ZonasDelSistema
import es.secureaudit.privchat.agenda.aLocal
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.diario.AjustesDiario
import es.secureaudit.privchat.diario.DiaDiario
import es.secureaudit.privchat.diario.Preguntas
import es.secureaudit.privchat.diario.VistaDiario
import java.util.Locale

/*
 * El diario de «Mis notas» en pantalla (docs/diseno-diario-notas.md §3): la
 * pagina del dia, el calendario del año y «tal dia como hoy». A que dia va
 * cada nota lo decide el nucleo (`VistaDiario`); aqui solo se pinta.
 *
 * El diario no tiene entradas propias: son las notas de siempre. La pagina
 * del dia la pinta la pantalla de Mis notas (`ChatScreen`) con las mismas
 * burbujas y la misma caja de escribir; aqui esta lo que va alrededor.
 */

/** Lo que la pantalla de Mis notas necesita para ser tambien diario. */
class DiarioDeNotas(
    val ajustes: AjustesDiario,
    /** Lo que el diario guarda de cada dia: animo, respuesta, recuerdo escondido. */
    val dias: Map<Fecha, DiaDiario>,
    val onAjustes: (AjustesDiario) -> Unit,
    val onAnimo: (dia: Fecha, animo: Int) -> Unit,
    val onResponder: (dia: Fecha, texto: String) -> Unit,
    val onOcultarRecuerdo: (dia: Fecha) -> Unit,
    /** Deshace lo anterior: los dias escondidos de «tal dia como hoy» vuelven a salir (J27). */
    val onMostrarRecuerdos: () -> Unit,
    /**
     * «Guardar desde otras apps» (fase 2, §5.2): si la app sale en la hoja de
     * compartir del sistema. null = no disponible aquí (disfraz puesto, o una
     * plataforma que no lo tiene).
     */
    val guardarDesdeOtras: Boolean? = null,
    val onGuardarDesdeOtras: (Boolean) -> Unit = {},
    /** «Exportar para leer» (fase 4, §8.3): Mis notas a un `.zip` sin cifrar. null = no disponible (disfraz puesto). */
    val exportar: ExportadorDeNotas? = null,
    /** Los nombres de las etiquetas de la agenda, que son los de los cuadernos (§8.2). */
    val etiquetas: List<String> = emptyList(),
    /** Una nota nueva, escrita desde la pagina de hoy. */
    val onNota: (texto: String) -> Unit,
)

/** Lo que la pantalla de Mis notas necesita del motor para ser tambien diario. Todo local. */
@Composable
fun diarioDeNotas(
    engine: es.secureaudit.privchat.chat.ChatEngine,
    state: es.secureaudit.privchat.chat.ChatState,
    contact: es.secureaudit.privchat.chat.ContactUi,
    enFondo: (() -> Unit) -> Unit,
    traduccion: es.secureaudit.p2pmsg.traduccion.ServicioTraduccion? = null,
): DiarioDeNotas {
    // Los ajustes, el animo y los recuerdos escondidos no estan en el estado
    // del motor: cambiarlos no lo mueve, asi que la pantalla no se enteraria.
    // Esta cuenta sube con cada cambio hecho desde aqui y obliga a releer.
    val cambios = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val version = cambios.intValue
    val contexto = LocalContext.current.applicationContext
    return DiarioDeNotas(
        ajustes = remember(state, version) { runCatching { engine.ajustesDiario() }.getOrDefault(AjustesDiario()) },
        dias = remember(state, version) { runCatching { engine.diasDiario() }.getOrDefault(emptyMap()) },
        onAjustes = { a -> enFondo { engine.setAjustesDiario(a); cambios.intValue++ } },
        onAnimo = { dia, animo -> enFondo { engine.setAnimo(dia, animo); cambios.intValue++ } },
        onResponder = { dia, texto -> enFondo { engine.responderPregunta(dia, texto); cambios.intValue++ } },
        onOcultarRecuerdo = { dia -> enFondo { engine.ocultarRecuerdo(dia); cambios.intValue++ } },
        onMostrarRecuerdos = {
            enFondo {
                engine.diasDiario().filterValues { it.sinRecuerdo }.keys.forEach { engine.ocultarRecuerdo(it, false) }
                cambios.intValue++
            }
        },
        onNota = { texto -> enFondo { engine.sendText(contact.peerId, texto) } },
        guardarDesdeOtras = remember(version) {
            if (es.secureaudit.privchat.GuardarDesdeOtras.disponible(contexto)) es.secureaudit.privchat.GuardarDesdeOtras.querido(contexto) else null
        },
        onGuardarDesdeOtras = { v -> enFondo { es.secureaudit.privchat.GuardarDesdeOtras.poner(contexto, v); cambios.intValue++ } },
        // Con el disfraz puesto no se ofrece (§8.3): un zip de notas en Descargas diría lo que el disfraz calla.
        exportar = if (es.secureaudit.privchat.disfraz.Disfraz.puesto(contexto)) null else { destino, textos, avance ->
            // Lo transcrito de las notas de voz va con ellas; sin motor de traducción, sin ello.
            val voz = runCatching {
                traduccion?.takeIf { it.disponible }?.transcritas(contact.peerId)?.mapValues { it.value.texto }
            }.getOrNull().orEmpty()
            val salida = contexto.contentResolver.openOutputStream(destino) ?: throw java.io.IOException("no se pudo abrir el destino")
            salida.buffered().use { engine.exportarNotas(it, textos, voz, avance) }
        },
        etiquetas = remember(state, version) { runCatching { engine.etiquetasAgenda() }.getOrDefault(emptyList()) },
    )
}

/**
 * Los cinco colores del animo, de «muy mal» a «muy bien». Una escala
 * tranquila, sin rojo: el calendario del año se ve por encima del hombro y no
 * tiene que gritar que dias fueron malos.
 */
internal val COLORES_ANIMO = listOf(
    Color(0xFF7E57C2),
    Color(0xFF5C6BC0),
    Color(0xFF78909C),
    Color(0xFF26A69A),
    Color(0xFF9CCC65),
)

/** El idioma de la app, para la pregunta del dia: el de los recursos, no el del telefono. */
@Composable
private fun idiomaDeLaApp(): String {
    val locales = androidx.compose.ui.platform.LocalConfiguration.current.locales
    return if (locales.isEmpty) Locale.getDefault().language else locales[0].language
}

@Composable
private fun nombreDeAnimo(animo: Int): String = stringResource(
    when (animo) {
        1 -> R.string.diario_animo_1
        2 -> R.string.diario_animo_2
        3 -> R.string.diario_animo_3
        4 -> R.string.diario_animo_4
        else -> R.string.diario_animo_5
    },
)

/**
 * Lo que el diario tiene elegido: la vista y el dia. Vive en la pantalla de
 * Mis notas, porque la pagina del dia la pinta ella: son las mismas burbujas
 * del chat, solo las de ese dia, con la misma caja de escribir (§3.2).
 */
internal class EstadoDiario(diaInicial: Fecha) {
    /** 0 = la pagina del dia, 1 = el calendario del año, 2 = el mapa de actividad. */
    var vista by mutableStateOf(0)
    var dia by mutableStateOf(diaInicial)
        private set
    var anio by mutableStateOf(diaInicial.anio)

    fun irADia(f: Fecha) {
        dia = f
        UltimaPestana.dia = f
    }

    /** Al entrar en la pestaña: el dia que se dejo elegido en la agenda, si no es del futuro. */
    fun alEntrar() {
        val elegido = diaDeEntrada()
        if (elegido != dia) {
            // Se eligio otro dia en la agenda: se entra por su pagina.
            dia = elegido
            vista = 0
        }
    }

    companion object {
        // El diario no tiene paginas de mañana.
        fun diaDeEntrada(): Fecha = FormatoAgenda.hoy().let { h -> UltimaPestana.diaVigente()?.takeIf { it <= h } ?: h }
    }
}

@Composable
internal fun rememberEstadoDiario(): EstadoDiario = remember { EstadoDiario(EstadoDiario.diaDeEntrada()) }

/**
 * Las notas que pinta la pagina de [dia]: las guardadas ese dia, menos la
 * respuesta a la pregunta, que ya se enseña arriba con su pregunta.
 */
internal fun notasDelDia(notas: List<MessageUi>, dia: Fecha, respuesta: String?): List<MessageUi> =
    notas.filter { it.id != respuesta && VistaDiario.diaDe(it.createdAt.toLong(), ZonasDelSistema) == dia }

/** Dia · Año · Actividad, «Hoy» y los ajustes del diario. */
@Composable
internal fun BarraDelDiario(estado: EstadoDiario, diario: DiarioDeNotas) {
    val ahoraS = rememberAhoraSegundos().toLong()
    val hoy = remember(ahoraS) { ZonasDelSistema.aLocal(ahoraS).fecha }
    var ajustando by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(selected = estado.vista == 0, onClick = { estado.vista = 0 }, label = { Text(stringResource(R.string.diario_vista_dia)) })
        FilterChip(
            selected = estado.vista == 1,
            onClick = { estado.anio = estado.dia.anio; estado.vista = 1 },
            label = { Text(stringResource(R.string.diario_vista_anio)) },
        )
        FilterChip(selected = estado.vista == 2, onClick = { estado.vista = 2 }, label = { Text(stringResource(R.string.diario_vista_actividad)) })
        Spacer(Modifier.weight(1f))
        if (estado.vista == 0 && estado.dia != hoy) {
            TextButton(onClick = { estado.irADia(hoy) }) { Text(stringResource(R.string.fecha_hoy)) }
        }
        IconButton(onClick = { ajustando = true }) {
            IconoUi(R.drawable.ic_ajustes, stringResource(R.string.diario_ajustes))
        }
    }
    if (ajustando) {
        DialogoAjustesDiario(
            diario.ajustes,
            escondidos = diario.dias.count { it.value.sinRecuerdo },
            onMostrarEscondidos = diario.onMostrarRecuerdos,
            guardarDesdeOtras = diario.guardarDesdeOtras,
            exportar = diario.exportar,
            etiquetas = diario.etiquetas,
            onGuardarDesdeOtras = diario.onGuardarDesdeOtras,
            onGuardar = diario.onAjustes,
            onDismiss = { ajustando = false },
        )
    }
}

/** El calendario del año o el mapa de actividad, segun [EstadoDiario.vista]. */
@Composable
internal fun VistasDelDiario(
    estado: EstadoDiario,
    notas: List<MessageUi>,
    sueltos: List<VistaAgenda.Suelto>,
    diario: DiarioDeNotas,
    /** Abrir un mes en la pestaña Agenda. */
    onMesDeAgenda: (Fecha) -> Unit,
) {
    val ahoraS = rememberAhoraSegundos().toLong()
    val hoy = remember(ahoraS) { ZonasDelSistema.aLocal(ahoraS).fecha }
    val vivas = remember(notas) { notas.filter { !it.borradoRemoto } }
    val delDiario = remember(vivas) { vivas.map { VistaDiario.Nota(it.id, it.createdAt.toLong()) } }
    if (estado.vista == 2) {
        val primerDiaDeSemana = FormatoAgenda.primerDiaDeLaSemana()
        val actividad = remember(delDiario, hoy, primerDiaDeSemana) {
            VistaDiario.actividad(delDiario, hoy, ZonasDelSistema, primerDiaDeSemana)
        }
        MapaDeActividad(actividad, hoy, onDia = { estado.irADia(it); estado.vista = 0 })
    } else {
        val anio = estado.anio
        val deAgenda = remember(vivas) { vivas.map { VistaAgenda.Nota(it.id, it.preview(), it.agenda, it.pendiente) } }
        val conNotas = remember(delDiario) { VistaDiario.diasConNotas(delDiario, ZonasDelSistema) }
        val conAgenda = remember(deAgenda, sueltos, anio) {
            VistaAgenda.marcas(deAgenda, sueltos, Fecha(anio, 1, 1), Fecha(anio, 12, 31), ZonasDelSistema).keys
        }
        val meses = remember(conNotas, conAgenda, diario.dias, diario.ajustes.animo, anio) {
            val animos = if (diario.ajustes.animo) diario.dias.mapValues { it.value.animo } else emptyMap()
            VistaDiario.anio(anio, conNotas, conAgenda, animos, FormatoAgenda.primerDiaDeLaSemana())
        }
        CalendarioDelAnio(
            anio = anio,
            onAnio = { estado.anio = it },
            meses = meses,
            hoy = hoy,
            onDia = { estado.irADia(it); estado.vista = 0 },
            onMes = onMesDeAgenda,
        )
    }
}

// ---------------- La pagina del dia ----------------

/**
 * Lo que la pagina del dia lleva encima de sus burbujas: la fecha con sus
 * flechas, el animo, la pregunta y lo que la agenda tiene ese dia. Va dentro
 * de la lista del chat, en una tarjeta para que se lea sobre el fondo.
 */
@Composable
internal fun CabeceraDelDia(
    estado: EstadoDiario,
    /** Todas las notas, no solo las del dia: la agenda de hoy puede venir de una nota de otro dia. */
    notas: List<MessageUi>,
    sueltos: List<VistaAgenda.Suelto>,
    diario: DiarioDeNotas,
    /** Si debajo hay burbujas de ese dia. */
    hayNotas: Boolean,
    /** Ir a la burbuja de una nota, en la pestaña Notas. */
    onIrA: (msgId: String) -> Unit,
) {
    val context = LocalContext.current
    val ahoraS = rememberAhoraSegundos().toLong()
    val hoy = remember(ahoraS) { ZonasDelSistema.aLocal(ahoraS).fecha }
    val dia = estado.dia
    val esHoy = dia == hoy
    val suDia = diario.dias[dia] ?: DiaDiario(dia)
    val vivas = remember(notas) { notas.filter { !it.borradoRemoto } }
    val deAgenda = remember(vivas) { vivas.map { VistaAgenda.Nota(it.id, it.preview(), it.agenda, it.pendiente) } }
    // Una cita cuya nota se guardo este mismo dia ya esta debajo, en su burbuja con su fecha: no se repite.
    val citas = remember(deAgenda, vivas, sueltos, dia, ahoraS) {
        val deEsteDia = notasDelDia(vivas, dia, null).mapTo(HashSet()) { it.id }
        VistaAgenda.delDia(deAgenda, sueltos, dia, ahoraS, ZonasDelSistema).filter { it.chatId != null || it.msgId !in deEsteDia }
    }
    // La respuesta, si su nota sigue ahi; si se borro, la pregunta vuelve a estar sin contestar.
    val respuesta = suDia.respuesta?.let { id -> vivas.firstOrNull { it.id == id } }
    val minutosAhora = ZonasDelSistema.aLocal(ahoraS).minutos
    val verPregunta = diario.ajustes.pregunta && (
        respuesta != null || (esHoy && minutosAhora >= (diario.ajustes.avisoMin ?: 0))
        )
    var contestando by remember(dia) { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { estado.irADia(dia.masDias(-1L)) }, enabled = dia > Fecha(1970, 1, 2)) {
                    IconoUi(R.drawable.ic_atras, stringResource(R.string.diario_dia_anterior))
                }
                Text(
                    FormatoAgenda.diaLargo(dia) + if (dia.anio != hoy.anio) " ${dia.anio}" else "",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                // No hay paginas del futuro: lo que viene es de la agenda.
                IconButton(onClick = { estado.irADia(dia.masDias(1L)) }, enabled = dia < hoy) {
                    androidx.compose.material3.Icon(
                        painter = androidx.compose.ui.res.painterResource(R.drawable.ic_atras),
                        contentDescription = stringResource(R.string.diario_dia_siguiente),
                        modifier = Modifier.size(22.dp).scale(scaleX = -1f, scaleY = 1f),
                    )
                }
            }

            if (diario.ajustes.animo) {
                FilaDeAnimo(suDia.animo) { nuevo -> diario.onAnimo(dia, if (nuevo == suDia.animo) 0 else nuevo) }
            }

            if (verPregunta) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            stringResource(R.string.diario_pregunta),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            Preguntas.delDia(dia, idiomaDeLaApp()),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        if (respuesta != null) {
                            Text(
                                respuesta.body,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 8.dp).clickable { onIrA(respuesta.id) },
                            )
                        } else {
                            CajaDeEscribir(
                                valor = contestando,
                                onValor = { contestando = it },
                                pista = stringResource(R.string.diario_responder),
                                onEnviar = { diario.onResponder(dia, contestando.trim()); contestando = "" },
                            )
                        }
                    }
                }
            }

            if (citas.isNotEmpty()) {
                CabeceraDelDiario(stringResource(R.string.diario_en_la_agenda))
                for (f in citas) {
                    val hora = if (f.entrada?.diaEntero == true || f.momento == null) "" else FormatoAgenda.hora(context, f.momento!!.minutos)
                    FilaDelDiario(
                        hora = hora,
                        texto = f.texto,
                        tachada = f.hecha,
                        onClick = if (f.chatId == null) { { onIrA(f.msgId) } } else null,
                    )
                }
            }

            if (hayNotas) {
                CabeceraDelDiario(stringResource(R.string.diario_guardado))
            } else if (citas.isEmpty() && respuesta == null) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(if (esHoy) R.string.diario_hoy_vacio else R.string.diario_dia_vacio),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** «Tal dia como hoy» (§3.4), bajo las burbujas de hoy: plegado, y cada año se puede esconder. */
@Composable
internal fun RecuerdosDelDia(estado: EstadoDiario, notas: List<MessageUi>, diario: DiarioDeNotas, onIrA: (msgId: String) -> Unit) {
    val context = LocalContext.current
    val ahoraS = rememberAhoraSegundos().toLong()
    val hoy = remember(ahoraS) { ZonasDelSistema.aLocal(ahoraS).fecha }
    val dia = estado.dia
    if (dia != hoy || !diario.ajustes.recuerdos) return
    val vivas = remember(notas) { notas.filter { !it.borradoRemoto } }
    val porId = remember(vivas) { vivas.associateBy { it.id } }
    val recuerdos = remember(vivas, dia, diario.dias) {
        VistaDiario.talDia(vivas.map { VistaDiario.Nota(it.id, it.createdAt.toLong()) }, dia, ZonasDelSistema, diario.dias.filterValues { it.sinRecuerdo }.keys)
    }
    if (recuerdos.isEmpty()) return
    var abiertos by remember(dia) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth().clickable { abiertos = !abiertos }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { CabeceraDelDiario(stringResource(R.string.diario_tal_dia)) }
                Text(
                    if (abiertos) "−" else "+",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            if (abiertos) {
                for (r in recuerdos) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            r.fecha.anio.toString(),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f).padding(start = 4.dp).clickable { estado.irADia(r.fecha) },
                        )
                        TextButton(onClick = { diario.onOcultarRecuerdo(r.fecha) }) {
                            Text(stringResource(R.string.diario_no_volver), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    for (n in r.notas) {
                        val m = porId[n.msgId] ?: continue
                        FilaDelDiario(
                            hora = FormatoAgenda.hora(context, ZonasDelSistema.aLocal(n.creada).minutos),
                            texto = m.preview(),
                            // Abre la pagina de aquel dia, con su burbuja.
                            onClick = { estado.irADia(r.fecha) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * La caja de la respuesta a la pregunta del dia: la misma barra flotante del
 * resto de la app (`BarraFlotante`), con su pildora y su boton redondo. Lo
 * demas se escribe con la caja del chat, con sus adjuntos y su nota de voz.
 */
@Composable
private fun CajaDeEscribir(valor: String, onValor: (String) -> Unit, pista: String, onEnviar: () -> Unit) {
    BarraFlotante(
        pildora = {
            androidx.compose.material3.TextField(
                value = valor,
                onValueChange = onValor,
                placeholder = { Text(pista, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.weight(1f),
                maxLines = 6,
                colors = coloresCampoPildora(),
            )
        },
        boton = {
            // Siempre con su color entero, como el boton del chat; vacio no hace nada.
            BotonRedondo(R.drawable.ic_enviar, stringResource(R.string.agenda_guardar)) { if (valor.isNotBlank()) onEnviar() }
        },
    )
}

@Composable
private fun CabeceraDelDiario(texto: String) {
    Text(
        texto.uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun FilaDelDiario(hora: String, texto: String, tachada: Boolean = false, onClick: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Text(
            hora,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp).padding(top = 2.dp),
        )
        Text(
            texto,
            style = MaterialTheme.typography.bodyMedium,
            textDecoration = if (tachada) TextDecoration.LineThrough else null,
            color = if (tachada) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

// En varias filas si hace falta: en ruso «Настроение» y «Хорошо» no caben con los cinco círculos en un teléfono, y
// el nombre se partía por la mitad de la palabra (visto el 24-12). El nombre entero baja a la línea siguiente.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilaDeAnimo(actual: Int, onAnimo: (Int) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(
            stringResource(R.string.diario_animo),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.align(Alignment.CenterVertically).padding(start = 4.dp, end = 12.dp),
        )
        for (i in 1..VistaDiario.ANIMO_MAX) {
            val nombre = nombreDeAnimo(i)
            val color = COLORES_ANIMO[i - 1]
            Box(
                Modifier
                    .align(Alignment.CenterVertically)
                    .padding(horizontal = 6.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (actual == i) color else color.copy(alpha = 0.22f))
                    .then(if (actual == i) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                    .clickable { onAnimo(i) }
                    .semantics { contentDescription = nombre },
            )
        }
        if (actual in 1..VistaDiario.ANIMO_MAX) {
            Text(
                nombreDeAnimo(actual),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.align(Alignment.CenterVertically).padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
            )
        }
    }
}

// ---------------- El calendario del año ----------------

/**
 * Doce meses, un cuadrado por dia (§3.3). El color solo dice si hay algo y,
 * con el animo encendido, cual fue: ni cuantas notas ni de que tipo.
 */
@Composable
private fun CalendarioDelAnio(
    anio: Int,
    onAnio: (Int) -> Unit,
    meses: List<VistaDiario.Mes>,
    hoy: Fecha,
    onDia: (Fecha) -> Unit,
    onMes: (Fecha) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
        item(key = "anio") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onAnio(anio - 1) }, enabled = anio > 1970) {
                    IconoUi(R.drawable.ic_atras, stringResource(R.string.diario_anio_anterior))
                }
                Text(
                    anio.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clickable { onAnio(hoy.anio) },
                )
                IconButton(onClick = { onAnio(anio + 1) }, enabled = anio < hoy.anio) {
                    androidx.compose.material3.Icon(
                        painter = androidx.compose.ui.res.painterResource(R.drawable.ic_atras),
                        contentDescription = stringResource(R.string.diario_anio_siguiente),
                        modifier = Modifier.size(22.dp).scale(scaleX = -1f, scaleY = 1f),
                    )
                }
            }
        }
        // De tres en tres: asi los doce meses caben en una pantalla (§3.3).
        items(meses.chunked(3), key = { "m-${it.first().mes}" }) { par ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (m in par) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            FormatoAgenda.mesSolo(Fecha(anio, m.mes, 1)),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.clickable { onMes(Fecha(anio, m.mes, 1)) }.padding(vertical = 4.dp),
                        )
                        val filas = (m.hueco + m.dias.size + 6) / 7
                        for (fila in 0 until filas) {
                            Row(Modifier.fillMaxWidth()) {
                                for (columna in 0 until 7) {
                                    val celda = m.dias.getOrNull(fila * 7 + columna - m.hueco)
                                    if (celda == null) {
                                        Spacer(Modifier.weight(1f).aspectRatio(1f))
                                        continue
                                    }
                                    val futuro = celda.fecha > hoy
                                    val color = when {
                                        celda.animo in 1..COLORES_ANIMO.size -> COLORES_ANIMO[celda.animo - 1]
                                        celda.conAlgo -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = if (futuro) 0.05f else 0.10f)
                                    }
                                    val etiqueta = FormatoAgenda.diaLargo(celda.fecha)
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .padding(1.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(color)
                                            .then(
                                                if (celda.fecha == hoy) {
                                                    Modifier.border(1.5.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(3.dp))
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .clickable(enabled = !futuro) { onDia(celda.fecha) }
                                            .semantics { contentDescription = etiqueta },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- El mapa de actividad ----------------

/**
 * El ultimo año de un vistazo: una columna por semana y un cuadrado por dia,
 * mas intenso cuantas mas notas se guardaron. Se entra por la semana de hoy,
 * que es la del final. No lleva racha ni metas: solo lo que hay.
 */
@Composable
private fun MapaDeActividad(actividad: VistaDiario.Actividad, hoy: Fecha, onDia: (Fecha) -> Unit) {
    val lado = 18.dp
    val rotulos = remember(actividad) { actividad.meses.toMap() }
    val primerDia = actividad.semanas.firstOrNull()?.firstOrNull()?.fecha?.diaDeLaSemana() ?: 1
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text(stringResource(R.string.diario_actividad_notas, actividad.notas), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.diario_actividad_dias, actividad.dias),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    // Los dias de la semana, uno si y uno no, como rotulo de las filas.
                    Column(Modifier.padding(end = 6.dp)) {
                        Spacer(Modifier.height(lado))
                        for (i in 0 until 7) {
                            Box(Modifier.height(lado), contentAlignment = Alignment.CenterStart) {
                                if (i % 2 == 1) {
                                    Text(
                                        FormatoAgenda.nombreCortoDeDia((primerDia - 1 + i) % 7 + 1),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    // Se entra por el final: la semana de hoy.
                    Column(Modifier.weight(1f).horizontalScroll(rememberScrollState(Int.MAX_VALUE))) {
                        Row {
                            for (s in actividad.semanas.indices) {
                                Box(Modifier.size(lado)) {
                                    val mes = rotulos[s]
                                    if (mes != null) {
                                        Text(
                                            FormatoAgenda.mesCorto(mes),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            softWrap = false,
                                            modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true),
                                        )
                                    }
                                }
                            }
                        }
                        Row {
                            for (semana in actividad.semanas) {
                                Column {
                                    for (d in semana) {
                                        if (d == null) {
                                            Spacer(Modifier.size(lado))
                                            continue
                                        }
                                        val etiqueta = FormatoAgenda.diaLargo(d.fecha) + " · " + d.cuantas
                                        Box(
                                            Modifier
                                                .size(lado)
                                                .padding(1.5.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(colorDeNivel(d.nivel))
                                                .then(
                                                    if (d.fecha == hoy) {
                                                        Modifier.border(1.5.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(4.dp))
                                                    } else {
                                                        Modifier
                                                    },
                                                )
                                                .clickable { onDia(d.fecha) }
                                                .semantics { contentDescription = etiqueta },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.diario_actividad_pista),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Text(stringResource(R.string.diario_menos), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    for (nivel in 0..VistaDiario.NIVEL_MAX) {
                        Box(Modifier.size(14.dp).padding(1.5.dp).clip(RoundedCornerShape(3.dp)).background(colorDeNivel(nivel)))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.diario_mas), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** El color de un nivel del mapa de actividad: el de la app, mas lleno cuanto mas alto. */
@Composable
private fun colorDeNivel(nivel: Int): Color = when (nivel) {
    0 -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    1 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
    2 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
    3 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
    else -> MaterialTheme.colorScheme.primary
}

// ---------------- Los ajustes ----------------

/** Las horas que se ofrecen para el aviso de la pregunta, en minutos del dia; null = sin aviso. */
private val HORAS_DE_AVISO: List<Int?> = listOf(null, 20 * 60, 21 * 60, 22 * 60)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DialogoAjustesDiario(
    ajustes: AjustesDiario,
    escondidos: Int,
    onMostrarEscondidos: () -> Unit,
    guardarDesdeOtras: Boolean?,
    onGuardarDesdeOtras: (Boolean) -> Unit,
    exportar: ExportadorDeNotas?,
    etiquetas: List<String>,
    onGuardar: (AjustesDiario) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var a by remember { mutableStateOf(ajustes) }
    fun cambiar(nuevo: AjustesDiario) {
        a = nuevo
        onGuardar(nuevo)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.diario_ajustes)) },
        text = {
            Column {
                AjusteConInterruptor(
                    stringResource(R.string.diario_ajuste_animo),
                    stringResource(R.string.diario_ajuste_animo_nota),
                    a.animo,
                ) { cambiar(a.copy(animo = it)) }
                AjusteConInterruptor(
                    stringResource(R.string.diario_pregunta),
                    stringResource(R.string.diario_ajuste_pregunta_nota),
                    a.pregunta,
                ) { cambiar(a.copy(pregunta = it)) }
                if (a.pregunta) {
                    Text(
                        stringResource(R.string.diario_ajuste_aviso),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    // En varias filas si hace falta: con la hora en 12 h, las cuatro no caben en una.
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (h in HORAS_DE_AVISO) {
                            FilterChip(
                                selected = a.avisoMin == h,
                                onClick = { cambiar(a.copy(avisoMin = h)) },
                                label = {
                                    Text(if (h == null) stringResource(R.string.diario_aviso_no) else FormatoAgenda.hora(context, h))
                                },
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.diario_ajuste_aviso_nota),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                AjusteConInterruptor(
                    stringResource(R.string.diario_tal_dia),
                    stringResource(R.string.diario_ajuste_recuerdos_nota),
                    a.recuerdos,
                ) { cambiar(a.copy(recuerdos = it)) }
                // «No volver a enseñar este día» se deshace aquí (J27).
                if (escondidos > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.diario_escondidos, escondidos),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onMostrarEscondidos) { Text(stringResource(R.string.diario_volver_a_ensenar)) }
                    }
                }
                // Guardar desde otras apps (fase 2, §5.2 y §5.6): apagado de fábrica.
                var compartir by remember(guardarDesdeOtras) { mutableStateOf(guardarDesdeOtras == true) }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(stringResource(R.string.diario_ajuste_compartir), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(if (guardarDesdeOtras == null) R.string.diario_no_disponible else R.string.diario_ajuste_compartir_nota),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = compartir,
                        enabled = guardarDesdeOtras != null,
                        onCheckedChange = { compartir = it; onGuardarDesdeOtras(it) },
                    )
                }
                FilaExportarNotas(exportar, etiquetas)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.diario_listo)) } },
    )
}

@Composable
private fun AjusteConInterruptor(titulo: String, nota: String, valor: Boolean, onValor: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(titulo, style = MaterialTheme.typography.bodyLarge)
            Text(nota, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = valor, onCheckedChange = onValor)
    }
}
