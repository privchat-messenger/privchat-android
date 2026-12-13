package es.secureaudit.privchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.GrabadoraVoz
import es.secureaudit.privchat.GrabadoraCodec2
import es.secureaudit.privchat.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * La nota de voz con el gesto de las apps grandes (1.11.1): **mantener** el
 * micrófono graba lo que dure, **soltar** envía, **deslizar a la izquierda**
 * cancela; **tocar** abre la barra de manos libres de siempre, para notas
 * largas sin sujetar el dedo.
 *
 * Viene de la «voz a pulsar» de la 1.11.0, que cortaba en clips de 8 s y los
 * encadenaba: el primer tester real no le vio sentido —«lo que uno quiere es
 * decir lo que tiene que decir y enviarlo, dure lo que dure»— y tenía razón.
 * Se conserva el gesto, que es el de todas las mensajerías, y se quita el
 * corte. El registro está en docs/diseno-videollamadas.md, Apéndice C.
 */

/** Cuánto hay que mantener el micro para que sea grabar y no tocar. */
const val UMBRAL_PULSACION_MS = 250L

/** Cuánto hay que deslizar a la izquierda para que soltar cancele. */
private val DESLIZAR_CANCELAR = 96.dp

/**
 * El ciclo de una nota grabada manteniendo el botón: [empezar] al bajar el
 * dedo, [soltar] envía lo grabado, [cancelar] lo descarta.
 *
 * @param onNota nombre generado y bytes Ogg Opus.
 * @param onAviso recurso de texto de un aviso transitorio (permiso, fallo, nota corta).
 */
class ControlNotaVoz(
    private val scope: CoroutineScope,
    private val onNota: (String, ByteArray) -> Unit,
    private val onAviso: (Int) -> Unit,
    /** Si una nota nueva debe ir en Codec2 por la malla (automático, §2 del diseño). */
    private val porMalla: () -> Boolean = { false },
    /** Envía una nota Codec2 por la malla: (duración ms, tramas). */
    private val onNotaMalla: (Int, ByteArray) -> Unit = { _, _ -> },
    /** Voz distorsionada hacia este contacto (docs/diseno-panico-y-voz.md §4.6): se mira al empezar cada nota. */
    private val distorsion: () -> Boolean = { false },
    /**
     * 2.24.0 (diagnóstico §4.3): al SOLTAR, antes de que el códec termine,
     * pinta la burbuja provisional y devuelve con qué terminar (los datos de
     * la nota, o null si no vale). Null = como siempre, [onNota] al final.
     */
    private val alSoltar: () -> ((ByteArray?) -> Unit)? = { null },
    /**
     * El tope (ms) de una nota en ESTE chat, o null para el de siempre. Lo
     * pone un grupo (docs/diseno-llamadas-grupo-y-directos.md §8.1 y §14.9):
     * al llegar, la nota se envía sola y, si se sigue manteniendo, empieza otra.
     */
    private val topeMs: () -> Int? = { null },
    /** Si tras cortar por el tope se puede empezar otra sin preguntar (no, si esa nota va a pedir confirmar su coste). */
    private val encadenar: () -> Boolean = { true },
) {
    var grabando by mutableStateOf(false)
        private set

    /** El dedo sigue en el botón (lo dice [BotonMicrofono]). */
    var manteniendo = false

    /** El tope de la nota en curso si es el de su chat (se enseña junto al contador); 0 si es el de siempre. */
    var topeEnCursoMs by mutableIntStateOf(0)
        private set

    var milisegundos by mutableIntStateOf(0)
        private set

    /** true mientras el dedo está más allá del umbral de cancelar. */
    var cancelando by mutableStateOf(false)
        private set

    private var grabadora: GrabadoraVoz? = null
    private var grabadoraC2: GrabadoraCodec2? = null
    private var contador: Job? = null

    fun empezar() {
        if (grabadora != null || grabadoraC2 != null) return
        // Automático: por radio y con soporte Codec2, la nota es para la malla.
        if (porMalla() && GrabadoraCodec2.disponible) {
            val g = GrabadoraCodec2(distorsion = distorsion())
            runCatching { g.start() }
                .onSuccess {
                    grabadoraC2 = g
                    grabando = true; cancelando = false; milisegundos = 0
                    contador = scope.launch {
                        while (isActive) {
                            milisegundos = g.milisegundos
                            if (g.milisegundos >= GrabadoraCodec2.MAX_SEGUNDOS * 1000) { soltar(); break }
                            delay(100)
                        }
                    }
                }
                .onFailure { onAviso(R.string.voice_failed) }
            return
        }
        val g = GrabadoraVoz(distorsion = distorsion())
        // El tope de un grupo, si este chat lo tiene; si no, el de la grabadora.
        val propio = runCatching { topeMs() }.getOrNull()?.takeIf { it > 0 }
        val limite = propio ?: (GrabadoraVoz.MAX_SEGUNDOS * 1000)
        runCatching { g.start() }
            .onSuccess {
                grabadora = g
                grabando = true
                cancelando = false
                milisegundos = 0
                topeEnCursoMs = propio ?: 0
                contador = scope.launch {
                    while (isActive) {
                        milisegundos = g.milisegundos
                        // El tope lo corta la propia grabadora; aqui solo se
                        // remata: lo grabado sale como si hubieran soltado.
                        if (g.milisegundos >= limite) {
                            soltar(porTope = propio != null)
                            break
                        }
                        delay(100)
                    }
                }
            }
            .onFailure { onAviso(R.string.voice_failed) }
    }

    fun soltar() = soltar(porTope = false)

    private fun soltar(porTope: Boolean) {
        grabadoraC2?.let { g ->
            grabadoraC2 = null
            parar()
            val dur = milisegundos
            scope.launch {
                val tramas = withContext(Dispatchers.IO) { g.stop() }
                when {
                    tramas == null || tramas.isEmpty() -> onAviso(R.string.voice_failed)
                    dur < GrabadoraVoz.MIN_MS -> onAviso(R.string.voice_too_short)
                    else -> onNotaMalla(dur, tramas)
                }
            }
            return
        }
        val g = grabadora ?: return
        grabadora = null
        val grabado = milisegundos
        parar()
        // La burbuja sale en este mismo fotograma; una nota que ya se sabe
        // demasiado corta no la pinta, para no enseñar algo que se va a quitar.
        val terminar = if (grabado >= GrabadoraVoz.MIN_MS) alSoltar() else null
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { g.stop() }
            when {
                bytes == null || bytes.isEmpty() -> { terminar?.invoke(null); onAviso(R.string.voice_failed) }
                GrabadoraVoz.duracionMs(bytes) < GrabadoraVoz.MIN_MS -> { terminar?.invoke(null); onAviso(R.string.voice_too_short) }
                else -> if (terminar != null) terminar(bytes) else onNota(GrabadoraVoz.nombreNota(), bytes)
            }
            // §14.9 de las llamadas en grupo: cortada por el tope y con el
            // dedo aún puesto, empieza otra. Después de parar esta: dos
            // grabadoras a la vez se pisarían el micrófono.
            if (porTope && manteniendo && encadenar()) empezar()
        }
    }

    fun cancelar() {
        grabadoraC2?.let { g ->
            grabadoraC2 = null
            parar()
            scope.launch { withContext(Dispatchers.IO) { g.cancel() } }
            grabando = false
            cancelando = false
            return
        }
        val g = grabadora ?: return
        grabadora = null
        parar()
        scope.launch(Dispatchers.IO) { g.cancel() }
    }

    fun marcarCancelando(valor: Boolean) {
        cancelando = valor
    }

    private fun parar() {
        contador?.cancel()
        contador = null
        grabando = false
        cancelando = false
        topeEnCursoMs = 0
    }
}

/**
 * El botón del micrófono con los tres gestos. Tocar (soltar antes de
 * [UMBRAL_PULSACION_MS]) va a [onTap]; mantener graba con [control]; deslizar
 * a la izquierda mientras se graba y soltar, cancela.
 */
@Composable
fun BotonMicrofono(
    control: ControlNotaVoz,
    tienePermiso: () -> Boolean,
    pedirPermiso: () -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    contenido: @Composable (grabando: Boolean) -> Unit,
) {
    val haptico = LocalHapticFeedback.current
    val descripcion = stringResource(R.string.cd_hold_record)
    val controlActual by rememberUpdatedState(control)
    val permisoActual by rememberUpdatedState(tienePermiso)
    val pedirActual by rememberUpdatedState(pedirPermiso)
    val tapActual by rememberUpdatedState(onTap)
    Box(
        modifier
            .semantics {
                role = Role.Button
                contentDescription = descripcion
            }
            .pointerInput(Unit) {
                val umbralCancelar = DESLIZAR_CANCELAR.toPx()
                coroutineScope {
                    while (isActive) {
                        var arranque: Job? = null
                        awaitPointerEventScope {
                            val bajada = awaitFirstDown()
                            var empezado = false
                            var cancelado = false
                            controlActual.manteniendo = true
                            arranque = this@coroutineScope.launch {
                                delay(UMBRAL_PULSACION_MS)
                                if (permisoActual()) {
                                    empezado = true
                                    haptico.performHapticFeedback(HapticFeedbackType.LongPress)
                                    controlActual.empezar()
                                } else {
                                    pedirActual()
                                }
                            }
                            // Se sigue al dedo hasta que se levanta: la
                            // distancia a la izquierda decide si soltar envia
                            // o cancela, y se enseña mientras tanto.
                            while (true) {
                                val evento = awaitPointerEvent()
                                val cambio = evento.changes.firstOrNull { it.id == bajada.id } ?: break
                                val desplazado = bajada.position.x - cambio.position.x > umbralCancelar
                                if (empezado && desplazado != cancelado) {
                                    cancelado = desplazado
                                    controlActual.marcarCancelando(cancelado)
                                }
                                if (!cambio.pressed) break
                            }
                            arranque?.cancel()
                            controlActual.manteniendo = false
                            when {
                                empezado && cancelado -> controlActual.cancelar()
                                empezado -> controlActual.soltar()
                                else -> tapActual()
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        contenido(control.grabando)
    }
}

/** «0:05», o «0:05 / 0:08» cuando la nota tiene el tope de su chat. */
internal fun contadorNota(milisegundos: Int, topeMs: Int): String =
    if (topeMs > 0) "${tiempo(milisegundos)} / ${tiempo(topeMs)}" else tiempo(milisegundos)

/** Punto rojo, contador y la pista de cancelar: lo que se ve mientras se mantiene el micro. */
@Composable
fun IndicadorGrabando(
    milisegundos: Int,
    cancelando: Boolean,
    modifier: Modifier = Modifier,
    /** Voz distorsionada (docs/diseno-panico-y-voz.md §4.6): el chip, para saber con qué voz sale antes de soltar. */
    distorsionada: Boolean = false,
    /** El tope de esta nota si es el de su chat (un grupo): se enseña junto al contador. 0 = el de siempre. */
    topeMs: Int = 0,
) {
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            visible = !visible
            delay(500)
        }
    }
    // El chip de la voz distorsionada va ENCIMA de la fila, no dentro: en la
    // fila aplastaba «Grabando… / desliza para cancelar» (visto en el emulador).
    Column(modifier) {
    if (distorsionada) ChipVozDistorsionada()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier
                .size(10.dp)
                .background(if (visible) MaterialTheme.colorScheme.error else Color.Transparent, CircleShape),
        )
        Text(contadorNota(milisegundos, topeMs), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
        // Con la letra grande cede el texto, recortado, y nunca letra a letra (2.22.1).
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(if (cancelando) R.string.voice_release_cancel else R.string.voice_recording),
                style = MaterialTheme.typography.bodySmall,
                color = if (cancelando) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (!cancelando) {
                Text(
                    stringResource(R.string.voice_slide_cancel),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
    }
}

/** El chip «voz distorsionada» de la barra de grabación (docs/diseno-panico-y-voz.md §7.3). */
@Composable
fun ChipVozDistorsionada() {
    Row(
        Modifier
            .background(MaterialTheme.colorScheme.tertiaryContainer, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconoDecorativo(R.drawable.ic_microfono_distorsion, tam = 14.dp, tinte = MaterialTheme.colorScheme.onTertiaryContainer)
        Text(
            stringResource(R.string.voz_distorsion_chip),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}
