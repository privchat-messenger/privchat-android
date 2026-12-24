package es.secureaudit.privchat.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import es.secureaudit.p2pmsg.traduccion.GestorModelos
import es.secureaudit.p2pmsg.traduccion.IndiceTraduccion
import es.secureaudit.p2pmsg.traduccion.ModelosConocidos
import es.secureaudit.p2pmsg.traduccion.ServicioTraduccion
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.MessageUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * La traducción en las conversaciones (docs/diseno-traduccion-chats.md §7 y
 * §8): las piezas que comparten el chat, el grupo, el canal, las encuestas y
 * las historias.
 *
 * Reglas que son de honradez y no de estilo, y que viven aquí para que
 * ninguna pantalla se las salte:
 *
 *  - **Nunca se pinta una traducción sin la etiqueta «Traducción automática»
 *    y sin «Ver original» a un toque** (§8.1). [ConTraduccion] es el único
 *    sitio que pinta un texto traducido, y siempre con las dos cosas.
 *  - **Nada se traduce sin pedirlo**, salvo con «Traducir siempre», y entonces
 *    al pintarse el mensaje ([ChipTraduccion] vive en el elemento visible de
 *    la lista), nunca al llegar ni en segundo plano.
 *  - **Nada se baja solo.** Si falta un idioma se pregunta
 *    ([AnfitrionTraduccion]); «Traducir siempre» no abre ese diálogo.
 *  - El original no se toca: responder, citar, reenviar, copiar y pagar
 *    siguen usando `message.body`. La traducción solo sale de aquí por
 *    «Copiar traducción».
 *  - De aquí no sale nada a la red: la descarga la hace el núcleo, por Tor,
 *    cuando la persona la pide.
 */

/** (id del mensaje, tipo): la clave de una traducción en [IndiceTraduccion]. */
internal typealias ClaveTraduccion = Pair<String, String>

/** Los doce idiomas, en el orden de los `string-array` de `traduccion_idiomas` y `traduccion_desde`. */
internal val IDIOMAS_TRADUCCION = listOf("en", "es", "ru", "zh", "fr", "de", "pt", "ar", "uk", "tr", "fa", "it")

/** «ruso». */
@Composable
internal fun nombreIdioma(codigo: String): String =
    stringArrayResource(R.array.traduccion_idiomas).getOrNull(IDIOMAS_TRADUCCION.indexOf(codigo)) ?: codigo

/** «del ruso», como pide cada lengua. */
@Composable
internal fun desdeIdioma(codigo: String): String =
    stringArrayResource(R.array.traduccion_desde).getOrNull(IDIOMAS_TRADUCCION.indexOf(codigo)) ?: codigo

/**
 * Lo que una conversación abierta sabe de sus traducciones: lo ya traducido,
 * lo que se está traduciendo, lo que la persona ha vuelto a poner en original
 * y los mensajes que esperan a que baje un idioma. Vive lo que la pantalla.
 */
@Stable
internal class EstadoTraduccion(
    val servicio: ServicioTraduccion,
    private val ambito: CoroutineScope,
    /** La clave de «Traducir siempre»: el `peer_id`, el id del grupo o el del canal. Null donde no hay tal ajuste (historias). */
    val chat: String?,
) {
    /** Lo que se le pregunta a la persona antes de bajar nada (§7.5). */
    class Peticion(val clave: ClaveTraduccion, val origen: String, val idiomas: List<String>)

    /** Nombres propios que no se traducen (§8.3): el contacto, los miembros, el canal. */
    var nombres: Collection<String> = emptyList()

    /**
     * Mis notas (docs/diseno-diario-notas.md §8.1): solo se transcriben las
     * notas de voz, al pulsar, para poder buscarlas. Ahí no se traduce nada.
     */
    var soloVoz: Boolean = false
    var mostrarOriginal by mutableStateOf(true)
    var siempre by mutableStateOf(false)
        private set
    val hechas = mutableStateMapOf<ClaveTraduccion, IndiceTraduccion.Guardada>()
    val viendoOriginal = mutableStateMapOf<ClaveTraduccion, Boolean>()
    val traduciendo = mutableStateMapOf<ClaveTraduccion, Boolean>()

    /** El recurso del mensaje corto que queda bajo la burbuja cuando no se pudo. */
    val fallos = mutableStateMapOf<ClaveTraduccion, Int>()

    /** El idioma de cada texto ya mirado («» = nada que ofrecer), con el texto para notar una edición. */
    val idiomas = mutableStateMapOf<ClaveTraduccion, Pair<String, String>>()

    /** Mensajes que la persona pidió traducir y esperan a estos idiomas. */
    val esperando = mutableStateMapOf<ClaveTraduccion, List<String>>()
    var peticion by mutableStateOf<Peticion?>(null)

    // ---- notas de voz (§9): por mensaje ----

    /** Las transcripciones ya hechas. */
    val transcritas = mutableStateMapOf<String, IndiceTraduccion.Guardada>()
    val transcribiendo = mutableStateMapOf<String, Boolean>()

    /** El recurso del mensaje corto bajo la nota cuando no hubo texto. */
    val fallosVoz = mutableStateMapOf<String, Int>()

    /** Notas que la persona pidió transcribir y esperan al paquete de voz, con cómo leer sus bytes. */
    val esperandoVoz = mutableStateMapOf<String, suspend () -> ByteArray?>()

    /** La nota por la que se pregunta si descargar el paquete de voz. */
    var peticionVoz by mutableStateOf<Pair<String, suspend () -> ByteArray?>?>(null)

    // ---- escuchar la traducción de una nota (F3, §4.3): por mensaje ----

    val preparandoHabla = mutableStateMapOf<String, Boolean>()

    /** El recurso del mensaje corto bajo la nota cuando no se pudo leer. */
    val fallosHabla = mutableStateMapOf<String, Int>()

    /** Notas que la persona pidió escuchar y esperan a la voz sintética: (texto, idioma). */
    val esperandoHabla = mutableStateMapOf<String, Pair<String, String>>()

    /** La nota por la que se pregunta si descargar la voz sintética: (mensaje, texto, idioma). */
    var peticionHabla by mutableStateOf<Triple<String, String, String>?>(null)

    /**
     * Lee en voz alta [texto] (la traducción de la nota [mensaje]) en [idioma].
     * Siempre lo pide la persona. El audio vive en memoria: se sintetiza,
     * suena y se tira.
     */
    fun escuchar(mensaje: String, texto: String, idioma: String) {
        if (preparandoHabla[mensaje] == true) return
        preparandoHabla[mensaje] = true
        fallosHabla.remove(mensaje)
        ambito.launch {
            val r = try {
                withContext(Dispatchers.Default) { servicio.sintetizar(texto, idioma) }
            } catch (e: CancellationException) {
                preparandoHabla.remove(mensaje)
                throw e
            } catch (e: Throwable) {
                ServicioTraduccion.ResultadoHabla.Fallo
            }
            esperandoHabla.remove(mensaje)
            when (r) {
                is ServicioTraduccion.ResultadoHabla.Hecha ->
                    if (!es.secureaudit.privchat.AltavozHabla.sonar(mensaje, r.audio.pcm, r.audio.frecuencia)) fallosHabla[mensaje] = R.string.habla_fallo
                ServicioTraduccion.ResultadoHabla.FaltaPaquete -> {
                    if (servicio.estadoHabla() is GestorModelos.Estado.Bajando || DescargasEnEspera.habla) esperandoHabla[mensaje] = texto to idioma
                    else peticionHabla = Triple(mensaje, texto, idioma)
                }
                ServicioTraduccion.ResultadoHabla.NoDisponible -> fallosHabla[mensaje] = R.string.traduccion_no_disponible
                ServicioTraduccion.ResultadoHabla.Fallo -> fallosHabla[mensaje] = R.string.habla_fallo
                ServicioTraduccion.ResultadoHabla.Cancelada -> Unit
            }
            preparandoHabla.remove(mensaje)
        }
    }

    /** «Parar»: abandona la síntesis si aún no suena, o calla la voz. */
    fun pararHabla() {
        servicio.cancelarHabla()
        es.secureaudit.privchat.AltavozHabla.parar()
    }

    /**
     * Transcribe la nota del mensaje [mensaje]. Siempre lo pide la persona:
     * nada se transcribe solo. [bytes] da la nota descifrada (Ogg Opus).
     */
    fun transcribir(mensaje: String, guardar: Boolean = true, bytes: suspend () -> ByteArray?) {
        if (transcribiendo[mensaje] == true || transcritas.containsKey(mensaje)) return
        transcribiendo[mensaje] = true
        fallosVoz.remove(mensaje)
        ambito.launch {
            val r = try {
                withContext(Dispatchers.Default) {
                    servicio.transcribir(mensaje, guardar) { bytes()?.let { es.secureaudit.privchat.VozAPcm.deNota(it) } }
                }
            } catch (e: CancellationException) {
                transcribiendo.remove(mensaje)
                throw e
            } catch (e: Throwable) {
                ServicioTraduccion.ResultadoVoz.Fallo
            }
            esperandoVoz.remove(mensaje)
            when (r) {
                is ServicioTraduccion.ResultadoVoz.Hecha -> transcritas[mensaje] = r.transcripcion
                ServicioTraduccion.ResultadoVoz.FaltaPaquete -> {
                    if (servicio.estadoVoz() is GestorModelos.Estado.Bajando || DescargasEnEspera.voz) esperandoVoz[mensaje] = bytes
                    else peticionVoz = mensaje to bytes
                }
                ServicioTraduccion.ResultadoVoz.SinVoz -> fallosVoz[mensaje] = R.string.voz_sin_voz
                ServicioTraduccion.ResultadoVoz.NoDisponible -> fallosVoz[mensaje] = R.string.traduccion_no_disponible
                ServicioTraduccion.ResultadoVoz.Fallo -> fallosVoz[mensaje] = R.string.voz_fallo
                ServicioTraduccion.ResultadoVoz.Cancelada -> Unit
            }
            transcribiendo.remove(mensaje)
        }
    }

    /** Lo ya traducido y «Traducir siempre», de la base cifrada: fuera del hilo de pintar. */
    suspend fun cargar(prefijo: String?) {
        val voz = withContext(Dispatchers.IO) {
            if (!servicio.vozDisponible) emptyMap() else runCatching {
                when {
                    prefijo != null -> servicio.transcritasConPrefijo(prefijo)
                    chat != null -> servicio.transcritas(chat)
                    else -> emptyMap()
                }
            }.getOrDefault(emptyMap())
        }
        transcritas.putAll(voz)
        val (s, g) = withContext(Dispatchers.IO) {
            val s = chat?.let { runCatching { servicio.siempre(it) }.getOrDefault(false) } ?: false
            val g = runCatching {
                when {
                    prefijo != null -> servicio.guardadasConPrefijo(prefijo)
                    chat != null -> servicio.guardadas(chat)
                    else -> emptyMap()
                }
            }.getOrDefault(emptyMap())
            s to g
        }
        siempre = s
        // Lo que la base ya no tiene (el mensaje se editó: el disparador borra su traducción) se va también
        // de aquí. Las de encuestas se cargan aparte y lo que no se guarda (historias) no pasa por este camino.
        if (chat != null) hechas.keys.filter { it !in g && !it.first.startsWith("e:") }.forEach { hechas.remove(it) }
        hechas.putAll(g)
    }

    /** Las de una familia de claves que no cuelga de `messages` (una encuesta). */
    fun cargarPrefijo(prefijo: String) {
        ambito.launch {
            val g = withContext(Dispatchers.IO) { runCatching { servicio.guardadasConPrefijo(prefijo) }.getOrDefault(emptyMap()) }
            hechas.putAll(g)
        }
    }

    fun alternarSiempre() {
        val c = chat ?: return
        val nuevo = !siempre
        siempre = nuevo
        ambito.launch { withContext(Dispatchers.IO) { runCatching { servicio.ponerSiempre(c, nuevo) } } }
    }

    /** ¿Lleva chip este texto? Se mira una vez por texto, fuera del hilo de pintar (lee y escribe ajustes). */
    suspend fun mirar(clave: ClaveTraduccion, texto: String, remitente: String?) {
        if (idiomas[clave]?.first == texto) return
        val idioma = withContext(Dispatchers.Default) { runCatching { servicio.ofrece(texto, remitente) }.getOrNull() }
        idiomas[clave] = texto to (idioma ?: "")
    }

    /**
     * Traduce [texto] y, si sale, las piezas de [extras] (tipo → texto: las
     * opciones de una encuesta). [pedida] = lo ha pulsado la persona: solo
     * entonces se pregunta por descargar un idioma que falte.
     */
    fun traducir(
        clave: ClaveTraduccion,
        texto: String,
        origen: String,
        pedida: Boolean,
        guardar: Boolean = true,
        extras: List<Pair<String, String>> = emptyList(),
    ) {
        if (traduciendo[clave] == true || hechas.containsKey(clave)) return
        traduciendo[clave] = true
        fallos.remove(clave)
        ambito.launch {
            val r = try {
                withContext(Dispatchers.IO) { servicio.traducir(clave.first, clave.second, texto, origen, nombres, guardar) }
            } catch (e: CancellationException) {
                traduciendo.remove(clave)
                throw e
            } catch (e: Throwable) {
                ServicioTraduccion.Resultado.Fallo
            }
            when (r) {
                is ServicioTraduccion.Resultado.Hecha -> {
                    // Las opciones de una encuesta: la que no salga se queda en original.
                    for ((tipo, pieza) in extras) {
                        val e = runCatching {
                            withContext(Dispatchers.IO) { servicio.traducir(clave.first, tipo, pieza, origen, nombres, guardar) }
                        }.getOrNull()
                        if (e is ServicioTraduccion.Resultado.Hecha) hechas[clave.first to tipo] = e.traduccion
                    }
                    esperando.remove(clave)
                    viendoOriginal.remove(clave)
                    hechas[clave] = r.traduccion
                }
                is ServicioTraduccion.Resultado.FaltanIdiomas -> {
                    if (!pedida) {
                        // «Traducir siempre» no descarga nada: se queda el chip.
                        esperando.remove(clave)
                    } else if (r.idiomas.all { enMarcha(it) }) {
                        // Ya está bajando (lo pidió otro mensaje o Ajustes): este se apunta a la espera.
                        esperando[clave] = r.idiomas
                    } else {
                        peticion = Peticion(clave, origen, r.idiomas)
                    }
                }
                ServicioTraduccion.Resultado.Intocables -> { esperando.remove(clave); fallos[clave] = R.string.traduccion_intocables }
                ServicioTraduccion.Resultado.NoDisponible -> { esperando.remove(clave); fallos[clave] = R.string.traduccion_no_disponible_idioma }
                ServicioTraduccion.Resultado.Fallo -> { esperando.remove(clave); fallos[clave] = R.string.traduccion_fallo }
            }
            traduciendo.remove(clave)
        }
    }

    private fun enMarcha(idioma: String): Boolean =
        servicio.estadoIdioma(idioma) is GestorModelos.Estado.Bajando || idioma in DescargasEnEspera.idiomas

    fun alternarOriginal(clave: ClaveTraduccion) {
        if (viendoOriginal[clave] == true) viendoOriginal.remove(clave) else viendoOriginal[clave] = true
    }
}

/**
 * El estado de traducción de una conversación. Null si no hay servicio o la
 * plataforma no tiene motor: entonces ninguna pieza de este fichero pinta nada.
 *
 * @param prefijo para lo que no cuelga de `messages` (un canal: `c:<canal>:`).
 */
@Composable
internal fun rememberEstadoTraduccion(
    servicio: ServicioTraduccion?,
    chat: String?,
    nombres: Collection<String>,
    prefijo: String? = null,
    /** Cambia cuando se edita algún texto ajeno: entonces se vuelve a leer lo guardado (lo editado ya no tiene traducción). */
    version: Any? = null,
    soloVoz: Boolean = false,
): EstadoTraduccion? {
    if (servicio == null || !servicio.disponible) return null
    // El idioma de la app puede cambiar con ella abierta (Ajustes del sistema → idioma de la app).
    val idiomaApp = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    remember(servicio, idiomaApp) { servicio.seguirIdiomaDeLaApp(idiomaApp); idiomaApp }
    val ajustes by servicio.ajustes.collectAsState()
    val ambito = rememberCoroutineScope()
    // Cambiar «Leer en» es empezar de cero: lo guardado es por idioma de lectura.
    val estado = remember(servicio, chat, prefijo, ajustes.leerEn) { EstadoTraduccion(servicio, ambito, chat) }
    estado.nombres = nombres
    estado.soloVoz = soloVoz
    estado.mostrarOriginal = ajustes.mostrarOriginal
    LaunchedEffect(estado, version) { estado.cargar(prefijo) }
    return estado
}

/** El texto de un mensaje que se puede traducir: (tipo, texto). El cuerpo, o el pie de su adjunto; null si no hay nada. */
internal fun MessageUi.traducible(): Pair<String, String>? {
    if (outgoing || borradoRemoto || pago != null || llamada != null || sala != null || encuesta != null || esPanico) return null
    val adjunto = attachment
    return when {
        adjunto == null -> body.takeIf { it.isNotBlank() }?.let { IndiceTraduccion.TIPO_TEXTO to it }
        adjunto.unaVez || adjunto.enCurso -> null
        else -> adjunto.pie?.takeIf { it.isNotBlank() }?.let { IndiceTraduccion.TIPO_PIE to it }
    }
}

// ------------------------------------------------------------- descargas

/**
 * Lo de «solo con Wi-Fi» (§7.5). El núcleo no mira la red («la decisión de
 * Wi-Fi o datos es de quien llama»), así que se decide aquí: un idioma pedido
 * con la red de pago espera en esta lista, y [VigilarWifi] lo arranca cuando
 * la red deja de serlo. En memoria: si la app muere, se vuelve a pedir.
 */
internal object DescargasEnEspera {
    val idiomas = mutableStateListOf<String>()

    /** El paquete de voz (§9) espera al Wi-Fi. */
    var voz by mutableStateOf(false)

    /** El paquete de voz se mandó bajar «con datos». */
    @Volatile
    var vozConDatos = false

    /** La voz sintética (F3) espera al Wi-Fi. */
    var habla by mutableStateOf(false)

    /** La voz sintética se mandó bajar «con datos». */
    @Volatile
    var hablaConDatos = false

    /** Los que la persona mandó bajar «con datos»: a esos no se los para al perder el Wi-Fi. */
    val conDatos: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
}

/** true si la red activa no es de pago (Wi-Fi o cable). Sin red, false: con «solo Wi-Fi» se espera. */
internal fun redSinTarifa(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching false
    val red = cm.activeNetwork ?: return@runCatching false
    cm.getNetworkCapabilities(red)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
}.getOrDefault(false)

/** Empieza a bajar [idiomas], o los deja esperando al Wi-Fi si así está puesto y no lo hay. */
internal fun pedirDescarga(context: Context, servicio: ServicioTraduccion, idiomas: List<String>, conDatos: Boolean = false) {
    val espera = !conDatos && servicio.ajustes.value.soloWifi && !redSinTarifa(context)
    for (i in idiomas) {
        if (servicio.estadoIdioma(i) is GestorModelos.Estado.Listo) continue
        if (espera) {
            if (i !in DescargasEnEspera.idiomas) DescargasEnEspera.idiomas.add(i)
        } else {
            DescargasEnEspera.idiomas.remove(i)
            if (conDatos) DescargasEnEspera.conDatos.add(i) else DescargasEnEspera.conDatos.remove(i)
            servicio.descargar(i)
        }
    }
}

/** Empieza a bajar el paquete de voz, o lo deja esperando al Wi-Fi si así está puesto y no lo hay. */
internal fun pedirDescargaVoz(context: Context, servicio: ServicioTraduccion, conDatos: Boolean = false) {
    if (servicio.estadoVoz() is GestorModelos.Estado.Listo) return
    if (!conDatos && servicio.ajustes.value.soloWifi && !redSinTarifa(context)) {
        DescargasEnEspera.voz = true
    } else {
        DescargasEnEspera.voz = false
        DescargasEnEspera.vozConDatos = conDatos
        servicio.descargarVoz()
    }
}

internal fun cancelarDescargaVoz(servicio: ServicioTraduccion) {
    DescargasEnEspera.voz = false
    DescargasEnEspera.vozConDatos = false
    servicio.cancelarDescargaVoz()
}

/** Empieza a bajar la voz sintética, o la deja esperando al Wi-Fi si así está puesto y no lo hay. */
internal fun pedirDescargaHabla(context: Context, servicio: ServicioTraduccion, conDatos: Boolean = false) {
    if (servicio.estadoHabla() is GestorModelos.Estado.Listo) return
    if (!conDatos && servicio.ajustes.value.soloWifi && !redSinTarifa(context)) {
        DescargasEnEspera.habla = true
    } else {
        DescargasEnEspera.habla = false
        DescargasEnEspera.hablaConDatos = conDatos
        servicio.descargarHabla()
    }
}

internal fun cancelarDescargaHabla(servicio: ServicioTraduccion) {
    DescargasEnEspera.habla = false
    DescargasEnEspera.hablaConDatos = false
    servicio.cancelarDescargaHabla()
}

internal fun cancelarDescarga(servicio: ServicioTraduccion, idioma: String) {
    DescargasEnEspera.idiomas.remove(idioma)
    DescargasEnEspera.conDatos.remove(idioma)
    servicio.cancelar(idioma)
}

/**
 * Mientras haya en pantalla algo de traducción: al volver el Wi-Fi arranca lo
 * que esperaba, y al perderlo para (y deja esperando) lo que bajaba sin
 * permiso de datos. Solo escucha el estado de la red; no pide nada a nadie.
 */
@Composable
internal fun VigilarWifi(servicio: ServicioTraduccion) {
    val context = LocalContext.current.applicationContext
    DisposableEffect(servicio) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        fun repasar(sinTarifa: Boolean) {
            if (sinTarifa) {
                val pendientes = DescargasEnEspera.idiomas.toList()
                DescargasEnEspera.idiomas.clear()
                pendientes.forEach { servicio.descargar(it) }
                if (DescargasEnEspera.voz) {
                    DescargasEnEspera.voz = false
                    servicio.descargarVoz()
                }
                if (DescargasEnEspera.habla) {
                    DescargasEnEspera.habla = false
                    servicio.descargarHabla()
                }
            } else if (servicio.ajustes.value.soloWifi) {
                if (!DescargasEnEspera.vozConDatos && servicio.estadoVoz() is GestorModelos.Estado.Bajando) {
                    servicio.cancelarDescargaVoz()
                    DescargasEnEspera.voz = true
                }
                if (!DescargasEnEspera.hablaConDatos && servicio.estadoHabla() is GestorModelos.Estado.Bajando) {
                    servicio.cancelarDescargaHabla()
                    DescargasEnEspera.habla = true
                }
                for (i in servicio.idiomas) {
                    if (i in DescargasEnEspera.conDatos || i == ModelosConocidos.PIVOTE) continue
                    if (servicio.estadoIdioma(i) is GestorModelos.Estado.Bajando) {
                        servicio.cancelar(i)
                        if (i !in DescargasEnEspera.idiomas) DescargasEnEspera.idiomas.add(i)
                    }
                }
            }
        }
        val escucha = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
                repasar(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            override fun onLost(network: Network) = repasar(false)
        }
        val registrada = runCatching { cm?.registerDefaultNetworkCallback(escucha, Handler(Looper.getMainLooper())) }.isSuccess && cm != null
        onDispose { if (registrada) runCatching { cm?.unregisterNetworkCallback(escucha) } }
    }
}

/**
 * Lo que una pantalla con traducción pone una vez: el diálogo de «hace falta
 * descargarlo» (§7.5) y la vigilancia del Wi-Fi.
 */
@Composable
internal fun AnfitrionTraduccion(estado: EstadoTraduccion?) {
    if (estado == null) return
    VigilarWifi(estado.servicio)
    DialogoPaqueteVoz(estado)
    DialogoPaqueteHabla(estado)
    val p = estado.peticion ?: return
    val context = LocalContext.current
    val mb = ServicioTraduccion.MIB_POR_IDIOMA * p.idiomas.size
    AlertDialog(
        onDismissRequest = { estado.peticion = null },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.traduccion_descarga_titulo, desdeIdioma(p.origen))) },
        text = {
            Text(
                if (p.idiomas.size == 1) {
                    stringResource(R.string.traduccion_descarga_texto, mb, nombreIdioma(p.idiomas[0]))
                } else {
                    val lista = p.idiomas.map { nombreIdioma(it) }.joinToString(", ")
                    stringResource(R.string.traduccion_descarga_texto_varios, mb, lista)
                },
            )
        },
        confirmButton = {
            TextButton(onClick = {
                estado.esperando[p.clave] = p.idiomas
                pedirDescarga(context, estado.servicio, p.idiomas)
                estado.peticion = null
            }) { Text(stringResource(R.string.traduccion_descargar)) }
        },
        dismissButton = {
            TextButton(onClick = { estado.peticion = null }) { Text(stringResource(R.string.traduccion_ahora_no)) }
        },
    )
}

// ------------------------------------------------------------- el chip

/**
 * Bajo la burbuja de un mensaje entrante en otro idioma: «Traducir del ruso»
 * (§7.2), o lo que esté pasando con su descarga (§7.5). Desaparece cuando el
 * mensaje ya está traducido: entonces manda [ConTraduccion], dentro.
 *
 * Con «Traducir siempre» es también quien traduce al pintarse (§7.3): este
 * composable solo existe mientras el mensaje está en pantalla.
 *
 * @param remitente de quién es el texto (su `peer_id`, o el canal), para recordar su idioma.
 * @param guardar false para lo que no cuelga de un mensaje guardado (una historia).
 * @param extras piezas que se traducen con esta (tipo → texto): las opciones de una encuesta.
 */
@Composable
internal fun ChipTraduccion(
    estado: EstadoTraduccion?,
    mensaje: String,
    tipo: String,
    texto: String,
    remitente: String?,
    modifier: Modifier = Modifier,
    guardar: Boolean = true,
    extras: List<Pair<String, String>> = emptyList(),
    /** El idioma ya sabido (el que oyó Whisper en una nota de voz): entonces no se adivina del texto. */
    origenSabido: String? = null,
) {
    if (estado == null || texto.isBlank()) return
    val clave = mensaje to tipo
    if (estado.hechas.containsKey(clave)) return
    val origen = if (origenSabido != null) origenSabido else {
        LaunchedEffect(clave, texto) { estado.mirar(clave, texto, remitente) }
        estado.idiomas[clave]?.takeIf { it.first == texto }?.second?.takeIf { it.isNotEmpty() } ?: return
    }

    val context = LocalContext.current
    val estados by estado.servicio.modelos.estados.collectAsState()
    fun estadoDe(idioma: String) = estados[ModelosConocidos.idTexto(idioma)] ?: GestorModelos.Estado.Ausente
    val espera = estado.esperando[clave]
    val faltan = espera?.filter { estadoDe(it) !is GestorModelos.Estado.Listo }.orEmpty()
    val puedeYa = remember(estados, origen) { estado.servicio.faltan(origen).isEmpty() }
    val fallo = estado.fallos[clave]
    LaunchedEffect(clave, origen, espera != null, faltan.isEmpty(), estado.siempre, puedeYa, fallo) {
        if (fallo != null) return@LaunchedEffect
        if (espera != null && faltan.isEmpty()) {
            // Lo que esperaba ya ha bajado: se traduce lo que la persona pidió.
            estado.traducir(clave, texto, origen, pedida = false, guardar = guardar, extras = extras)
        } else if (espera == null && estado.siempre && puedeYa) {
            estado.traducir(clave, texto, origen, pedida = false, guardar = guardar, extras = extras)
        }
    }

    val discreto = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.padding(top = 2.dp)) {
        val bajando = faltan.firstOrNull { estadoDe(it) is GestorModelos.Estado.Bajando }
        val enEspera = faltan.firstOrNull { it in DescargasEnEspera.idiomas }
        val roto = faltan.firstOrNull { estadoDe(it) is GestorModelos.Estado.Fallo }
        when {
            estado.traduciendo[clave] == true ->
                Text(stringResource(R.string.traduccion_traduciendo), style = MaterialTheme.typography.labelMedium, color = discreto)
            bajando != null -> {
                val e = estadoDe(bajando) as GestorModelos.Estado.Bajando
                LineaDescarga(
                    texto = if (e.esperando) {
                        stringResource(R.string.traduccion_sin_conexion)
                    } else {
                        stringResource(R.string.traduccion_descargando, nombreIdioma(bajando), if (e.total > 0) e.hechos * 100 / e.total else 0)
                    },
                    accion = stringResource(R.string.cancel),
                    onAccion = { faltan.forEach { cancelarDescarga(estado.servicio, it) } },
                )
            }
            enEspera != null -> LineaDescarga(
                texto = stringResource(R.string.traduccion_espera_wifi),
                accion = stringResource(R.string.traduccion_con_datos),
                onAccion = { pedirDescarga(context, estado.servicio, faltan, conDatos = true) },
            )
            roto != null -> {
                val motivo = (estadoDe(roto) as GestorModelos.Estado.Fallo).motivo
                LineaDescarga(
                    texto = stringResource(
                        if (motivo == GestorModelos.Motivo.SIN_ESPACIO) R.string.traduccion_sin_espacio else R.string.traduccion_descarga_fallo,
                        nombreIdioma(roto),
                    ),
                    accion = stringResource(R.string.envio_reintentar),
                    onAccion = { pedirDescarga(context, estado.servicio, faltan) },
                )
            }
            else -> Text(
                stringResource(R.string.traduccion_chip, desdeIdioma(origen)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) {
                        estado.traducir(clave, texto, origen, pedida = true, guardar = guardar, extras = extras)
                    }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
        if (fallo != null) {
            Text(
                stringResource(fallo),
                style = MaterialTheme.typography.labelSmall,
                color = discreto,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
    }
}

/** «Descargando ruso… 34 %» y su «Cancelar», en una línea discreta. */
@Composable
internal fun LineaDescarga(texto: String, accion: String, onAccion: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            texto,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp).weight(1f, fill = false),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            accion,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = onAccion)
                .padding(horizontal = 6.dp, vertical = 6.dp),
        )
    }
}

// ------------------------------------------------------------- la burbuja

/**
 * El texto de un mensaje, traducido si lo está (§7.2 y §7.4): el original
 * arriba, pequeño y gris (si «Mostrar el original»), la raya, la traducción,
 * los avisos de cifras y negación (§8.3) y la etiqueta «Traducción
 * automática · Ver original», que no se puede quitar. Viendo el original se
 * pinta [contenido] tal cual —el de siempre de cada pantalla— con «Ver
 * traducción» debajo.
 *
 * Sin traducción (o sin [estado]) es solo [contenido].
 */
@Composable
internal fun ConTraduccion(
    estado: EstadoTraduccion?,
    mensaje: String,
    tipo: String,
    original: String,
    modifier: Modifier = Modifier,
    /** El toque en un enlace de la traducción: la misma advertencia que en el original. Null = texto plano. */
    onEnlace: ((String) -> Unit)? = null,
    contenido: @Composable () -> Unit,
) {
    val clave = mensaje to tipo
    val hecha = estado?.hechas?.get(clave)
    if (estado == null || hecha == null) {
        contenido()
        return
    }
    val enlace = MaterialTheme.colorScheme.primary
    val discreto = MaterialTheme.colorScheme.onSurfaceVariant
    if (estado.viendoOriginal[clave] == true) {
        // El margen va solo en «Ver traducción»: el contenido de siempre ya trae el suyo.
        Column {
            contenido()
            Text(
                stringResource(R.string.traduccion_ver_traduccion),
                style = MaterialTheme.typography.labelSmall,
                color = enlace,
                modifier = modifier.clickable(role = Role.Button) { estado.alternarOriginal(clave) }.padding(vertical = 4.dp),
            )
        }
        return
    }
    val verOriginal = stringResource(R.string.traduccion_ver_original)
    val descripcion = stringResource(R.string.traduccion_cd, desdeIdioma(hecha.origen), hecha.texto)
    Column(modifier) {
        if (estado.mostrarOriginal) {
            // Con su idioma, para que el lector de pantalla lo pronuncie con esa voz (§7.7).
            val conIdioma = remember(original, hecha.origen) {
                buildAnnotatedString {
                    withStyle(SpanStyle(localeList = LocaleList(Locale(hecha.origen)))) { append(original) }
                }
            }
            // «Más pequeño» es relativo: bodySmall sigue el tamaño de letra del sistema.
            Text(conIdioma, style = MaterialTheme.typography.bodySmall, color = discreto)
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(4.dp))
        }
        val semantica = Modifier.semantics {
            contentDescription = descripcion
            customActions = listOf(CustomAccessibilityAction(verOriginal) { estado.alternarOriginal(clave); true })
        }
        if (onEnlace != null && tieneEnlaces(hecha.texto)) {
            val cuerpo = remember(hecha.texto, enlace) { textoConEnlaces(hecha.texto, enlace, onEnlace) }
            Text(cuerpo, style = MaterialTheme.typography.bodyMedium, modifier = semantica)
        } else {
            Text(hecha.texto, style = MaterialTheme.typography.bodyMedium, modifier = semantica)
        }
        AvisosTraduccion(hecha.avisos)
        EtiquetaTraduccion(verOriginal) { estado.alternarOriginal(clave) }
    }
}

/** «Revisa las cifras en el original» y el aviso de negación (§8.3), si la traducción los trae. */
@Composable
internal fun AvisosTraduccion(avisos: Int) {
    if (avisos and IndiceTraduccion.AVISO_CIFRAS != 0) {
        Text(
            stringResource(R.string.traduccion_aviso_cifras),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
    if (avisos and IndiceTraduccion.AVISO_NEGACION != 0) {
        Text(
            stringResource(R.string.traduccion_aviso_negacion),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/**
 * «Traducción automática · Ver original»: va con toda traducción que se pinte
 * (§8.1). [conEtiqueta] = false solo cuando lo que se ve es el original y la
 * línea es nada más que «Ver traducción».
 */
@Composable
internal fun EtiquetaTraduccion(alternar: String, conEtiqueta: Boolean = true, onAlternar: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (conEtiqueta) Text(
            stringResource(R.string.traduccion_etiqueta) + " · ",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            alternar,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable(role = Role.Button, onClick = onAlternar).padding(vertical = 4.dp),
        )
    }
}

// ------------------------------------------------------------- los menús

/**
 * En el menú de la pulsación larga, cuando el mensaje está traducido:
 * «Copiar original» (si la pantalla no lo ofrece ya con su «Copiar») y
 * «Copiar traducción». Es la única salida de la traducción; todo lo demás
 * (responder, reenviar, pagar) usa el original.
 */
@Composable
internal fun ElementosMenuTraduccion(
    estado: EstadoTraduccion?,
    mensaje: String,
    tipo: String,
    original: String,
    conOriginal: Boolean,
    onCerrar: () -> Unit,
) {
    val hecha = estado?.hechas?.get(mensaje to tipo) ?: return
    val context = LocalContext.current
    if (conOriginal) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.traduccion_copiar_original)) },
            leadingIcon = { IconoDecorativo(R.drawable.ic_copiar) },
            onClick = { onCerrar(); copiarSensible(context, original) },
        )
    }
    DropdownMenuItem(
        text = { Text(stringResource(R.string.traduccion_copiar_traduccion)) },
        leadingIcon = { IconoDecorativo(R.drawable.ic_copiar) },
        onClick = { onCerrar(); copiarSensible(context, hecha.texto) },
    )
}

/** «Traducir siempre este chat» (o grupo, o canal), en el ⋮ de la conversación (§7.3). Marcado cuando está puesto. */
@Composable
internal fun ElementoMenuTraducirSiempre(estado: EstadoTraduccion?, texto: Int, onCerrar: () -> Unit) {
    if (estado == null || estado.chat == null || estado.soloVoz) return
    DropdownMenuItem(
        text = { Text(stringResource(texto)) },
        // Para el lector de pantalla: si está puesto o no (la marca de la derecha es solo dibujo).
        modifier = Modifier.semantics { selected = estado.siempre },
        leadingIcon = { IconoDecorativo(R.drawable.ic_texto) },
        trailingIcon = if (estado.siempre) ({ IconoDecorativo(R.drawable.ic_marca, tam = 18.dp, tinte = MaterialTheme.colorScheme.primary) }) else null,
        onClick = { onCerrar(); estado.alternarSiempre() },
    )
}

/** La burbuja de «Traducción automática» aparte, para un texto que no vive en una burbuja de chat (una historia). */
@Composable
internal fun SuperficieTraduccion(contenido: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) { contenido() }
    }
}
