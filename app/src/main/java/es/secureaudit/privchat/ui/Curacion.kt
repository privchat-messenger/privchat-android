package es.secureaudit.privchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.CuracionUi
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.chat.entregaEnDuda

/**
 * Lo que ve la persona de la recuperación invisible (2.24.0,
 * docs/diseno-recuperacion-invisible.md §6). Regla: nada mientras se cura;
 * una línea cuando se ha curado (T1); una banda neutra solo cuando lleva un
 * día sin curarse y el contacto da señales de vida (T2, con T3) o cuando se
 * ha tenido que restablecer tres veces en una semana (T4). El motor decide
 * cuándo (`ContactUi.curacion`); aquí solo se pinta. Fuera de `ReadyApp`,
 * que no puede crecer.
 */

/** Lo que devuelve el gesto «Arreglar la conversación» (T5) a la pantalla. */
enum class ResultadoArreglar {
    /** Hay un intento en marcha: la línea T1 saldrá cuando se cure. */
    EN_MARCHA,

    /** Sin paquete ni respuesta, o un intento manual hace menos de una hora: T6. */
    SE_INTENTARA,
}

/** T2: un día sin curarse con el contacto vivo. El motor ya aplica las 24 h y la señal de vida autenticada. */
fun muestraBandaSinCura(c: ContactUi): Boolean = c.curacion?.estado == CuracionUi.ESTADO_SIN_CURA

/**
 * T3, solo con T2: no hay ningún paquete suyo con margen. `sinPaquete` lo
 * dice mientras el intento espera paquete; en «sin cura» lo dice
 * `puedoRehacerSesion`, que desde la 2.24.0 es «hay copia con margen».
 */
fun muestraLineaSinPaquete(c: ContactUi): Boolean =
    // 2.24.1: tambien cuando el intento ya gasto un apreton con la copia que
    // hay y sigue sin cura: por fecha tenia margen, pero su generacion ya no
    // existe al otro lado (visto por Tor real el 29-10 con una 2.23.1).
    muestraBandaSinCura(c) &&
        (c.curacion?.sinPaquete == true || !c.puedoRehacerSesion || (c.curacion?.apretones ?: 0) >= 1)

/** T4: la tercera restauración con este contacto en 7 días. */
fun muestraBandaTresVeces(c: ContactUi): Boolean = (c.curacion?.vecesEstaSemana ?: 0) >= 3

/**
 * «No hay nada que arreglar» (T5): ninguna señal de que algo vaya mal. Ni
 * mensajes sin confirmar, ni sobres suyos que no abren, ni cuarentena, ni un
 * intento abierto. El motor no tiene un «está sana» (curar a mano siempre
 * rehace), así que se decide con lo que la pantalla ya sabe; ante la duda,
 * se intenta.
 */
fun nadaQueArreglar(c: ContactUi, mensajes: List<MessageUi> = emptyList(), ahoraSegundos: Double = 0.0): Boolean =
    // 29-10 (pasada por Tor real): `c.pending` es una foto del último refresco,
    // y el motor no refresca solo porque pasen los diez minutos de calma; en
    // una conversación muda nada lo provoca. El aviso «Hay mensajes sin
    // confirmar» del chat ya se calcula con la hora de AHORA, y el botón decía
    // «No hay nada que arreglar» a la vez, sin llamar al motor. Misma regla
    // que el aviso, con los mensajes que la pantalla tiene delante.
    !c.pending && mensajes.none { it.entregaEnDuda(ahoraSegundos) } &&
        !c.sesionRota && !c.cuarentena && c.curacion?.intentoEnCurso != true

/** T5 en el menú del chat: siempre que haya sesión con alguien que no soy yo. */
fun ofreceArreglar(c: ContactUi): Boolean = !c.esPropio && !c.caducado && c.tieneSesion && !c.pendienteClaves

/** T1: «La conversación se ha restablecido.», discreta, en su sitio de la conversación. */
@Composable
fun LineaRestablecida() {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("curacion_t1"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.curacion_restablecida),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

/**
 * T2 (con T3) y T4, bandas neutras arriba de la conversación. Nunca rojas:
 * no es una alarma, es una explicación de algo que se arregla solo. Los dos
 * botones de T2 van en una fila que salta de línea: con letra 1,3 y en ruso
 * no caben uno al lado del otro.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BandasCuracion(
    contact: ContactUi,
    arreglando: Boolean,
    onArreglar: () -> Unit,
    onAbrirInvitacion: () -> Unit,
) {
    if (muestraBandaSinCura(contact)) {
        Column(
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 2.dp)
                .testTag("curacion_t2"),
        ) {
            Text(
                // Según quién no puede leer (2.24.1): si yo le leo, es él.
                stringResource(
                    if (contact.curacion?.noMeLee == true) R.string.curacion_banda_no_me_lee else R.string.curacion_banda,
                    contact.name,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (muestraLineaSinPaquete(contact)) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.curacion_sin_paquete),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("curacion_t3"),
                )
            }
            FlowRow(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onAbrirInvitacion) {
                    Text(stringResource(R.string.curacion_abrir_invitacion))
                }
                TextButton(onClick = onArreglar, enabled = !arreglando) {
                    Text(stringResource(if (arreglando) R.string.curacion_arreglando else R.string.curacion_arreglar_ahora))
                }
            }
        }
    }
    val veces = contact.curacion?.vecesEstaSemana ?: 0
    // «Entendido» la oculta hasta que la cuenta suba: solo en memoria de la
    // pantalla. Guardarlo en preferencias en claro dejaría fuera del almacén
    // cifrado el rastro de qué contacto tiene problemas.
    var vista by rememberSaveable(contact.peerId) { mutableIntStateOf(0) }
    if (muestraBandaTresVeces(contact) && veces > vista) {
        Column(
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 2.dp)
                .testTag("curacion_t4"),
        ) {
            Text(
                stringResource(R.string.curacion_tres_veces, contact.name),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { vista = veces }) { Text(stringResource(R.string.curacion_entendido)) }
            }
        }
    }
}

/** La línea con el resultado del gesto (T5/T6), neutra, debajo de las bandas. */
@Composable
fun LineaResultadoArreglar(texto: String) {
    Box(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("curacion_resultado"),
    ) {
        Text(texto, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * T5 en el menú del chat. Mientras trabaja dice «Arreglando…» con su
 * indicador y no se puede volver a pulsar (fallo 124, regla 2: la persona
 * impaciente pulsa cuatro veces y es un solo intento).
 */
@Composable
fun ItemArreglarConversacion(arreglando: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(if (arreglando) R.string.curacion_arreglando else R.string.curacion_menu)) },
        leadingIcon = {
            if (arreglando) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                IconoDecorativo(R.drawable.ic_candado)
            }
        },
        enabled = !arreglando,
        onClick = onClick,
        modifier = Modifier.testTag("curacion_t5"),
    )
}

/**
 * T5 contra el motor. Bloquea (Tor, por C-3): desde IO. `true` del motor
 * quiere decir que el intento se abrió o se empujó; si después de eso se
 * quedó esperando un paquete (sin copia con margen y sin respuesta a C-3), lo
 * honesto es T6. `false` es el freno manual de una hora o un contacto
 * excluido: también T6, porque el intento que hay sigue solo.
 */
fun arreglarConversacionCon(engine: ChatEngine, peerId: String): ResultadoArreglar {
    if (!engine.arreglarConversacion(peerId)) return ResultadoArreglar.SE_INTENTARA
    engine.refresh()
    val c = engine.state.value.contacts.firstOrNull { it.peerId == peerId }?.curacion
    return if (c?.estado == CuracionUi.ESTADO_ESPERANDO_PAQUETE) ResultadoArreglar.SE_INTENTARA else ResultadoArreglar.EN_MARCHA
}
