package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import es.secureaudit.privchat.Attachments
import es.secureaudit.privchat.R

/**
 * En qué punto está el paquete que se prepara (docs/diseno-sin-internet.md §11.5).
 *
 * - [PREPARADO]: se enseña lo que va a llevar; todavía no se ha sellado nada.
 * - [SELLADO]: el fichero existe y sus mensajes ya no salen por internet, pero
 *   aún no se ha guardado ni compartido (si se cierra aquí, se anula).
 * - [EN_CAMINO]: guardado o entregado a otro canal.
 */
enum class FasePaquete { PREPARADO, SELLADO, EN_CAMINO }

/**
 * «Transportar mensajes» a pantalla completa, con el estilo de la
 * presentación (petición del usuario, 27-09-2026): un mensaje que cruza el
 * mundo en manos de un mensajero merece algo más que un diálogo. Tres tramos
 * —sellado, mensajero, entrega— y dos caminos: guardarlo (USB, archivos) o
 * compartirlo por cualquier otro canal.
 */
@Composable
fun PaqueteScreen(
    nombre: String,
    resumen: Pair<Int, Long>?,
    fase: FasePaquete,
    ocupado: Boolean,
    onGuardar: () -> Unit,
    onCompartir: () -> Unit,
    onNoLlego: () -> Unit,
    onCerrar: () -> Unit,
) {
    Dialog(
        onDismissRequest = onCerrar,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onCerrar) {
                        Text(stringResource(if (fase == FasePaquete.EN_CAMINO) R.string.paquete_cerrar else R.string.cancel))
                    }
                }
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Sello(enCamino = fase == FasePaquete.EN_CAMINO)
                    Spacer(Modifier.height(18.dp))
                    Text(
                        stringResource(if (fase == FasePaquete.EN_CAMINO) R.string.paquete_hecho_t else R.string.paquete_pantalla_titulo, nombre),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (fase == FasePaquete.EN_CAMINO) stringResource(R.string.paquete_hecho_c, nombre)
                        else stringResource(R.string.paquete_pantalla_sub),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(22.dp))
                    if (resumen == null && fase == FasePaquete.PREPARADO) {
                        Text(
                            stringResource(R.string.paquete_nada, nombre),
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        Tramo(
                            1,
                            stringResource(R.string.paquete_paso1_t, nombre),
                            resumen?.let {
                                stringResource(R.string.paquete_paso1_c, it.first, Attachments.tamanoLegible(it.second), nombre)
                            } ?: stringResource(R.string.paquete_paso1_sin, nombre),
                            hecho = fase != FasePaquete.PREPARADO,
                        )
                        Tramo(2, stringResource(R.string.paquete_paso2_t), stringResource(R.string.paquete_paso2_c), hecho = fase == FasePaquete.EN_CAMINO)
                        Tramo(3, stringResource(R.string.paquete_paso3_t), stringResource(R.string.paquete_paso3_c, nombre), hecho = false)
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                    if (ocupado) {
                        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(28.dp))
                        }
                    } else if (resumen != null || fase != FasePaquete.PREPARADO) {
                        Button(onClick = onGuardar, modifier = Modifier.fillMaxWidth()) {
                            Icon(painterResource(R.drawable.ic_guardar), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(if (fase == FasePaquete.EN_CAMINO) R.string.paquete_guardar_otra else R.string.paquete_guardar))
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onCompartir, modifier = Modifier.fillMaxWidth()) {
                            Icon(painterResource(R.drawable.ic_compartir), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.paquete_compartir))
                        }
                        if (fase == FasePaquete.EN_CAMINO) {
                            Spacer(Modifier.height(4.dp))
                            TextButton(onClick = onNoLlego, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.paquete_no_llego))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** El sello: el icono del paquete en un círculo que respira mientras se prepara, y quieto cuando va de camino. */
@Composable
private fun Sello(enCamino: Boolean) {
    val respira = rememberInfiniteTransition(label = "sello")
    val escala by respira.animateFloat(
        initialValue = 1f,
        // Con animaciones reducidas (Ajustes → Apariencia o el sistema), quieto.
        targetValue = if (enCamino || animacionesReducidas()) 1f else 1.06f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
        label = "escala",
    )
    Box(
        Modifier
            .padding(top = 12.dp)
            .size(112.dp)
            .scale(escala)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(if (enCamino) R.drawable.ic_verificar else R.drawable.ic_paquete),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
    }
}

@Composable
private fun Tramo(n: Int, titulo: String, texto: String, hecho: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(14.dp),
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (hecho) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (hecho) "✓" else n.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = if (hecho) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(titulo, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(texto, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Lo que dice la app al importar un paquete: «ha llegado», o por qué no se
 * abrió nada. Antes era una barra abajo que se perdía (fallo 84).
 */
@Composable
fun PaqueteRecibidoDialog(nombre: String?, abiertos: Int, total: Int, onCerrar: () -> Unit) {
    val llego = nombre != null && abiertos > 0
    AlertDialog(
        onDismissRequest = onCerrar,
        icon = {
            Icon(
                painterResource(if (llego) R.drawable.ic_paquete else R.drawable.ic_aviso),
                contentDescription = null,
                tint = if (llego) colorVerificado else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp),
            )
        },
        title = { Text(stringResource(if (llego) R.string.paquete_recibido_t else R.string.paquete_no_abierto_t)) },
        text = {
            Text(
                when {
                    nombre == null -> stringResource(R.string.paquete_no_es)
                    abiertos == 0 -> stringResource(R.string.paquete_importado_tarde)
                    else -> stringResource(R.string.paquete_importado, nombre, abiertos, total)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = { TextButton(onClick = onCerrar) { Text(stringResource(R.string.paquete_cerrar)) } },
    )
}
