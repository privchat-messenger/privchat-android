package es.secureaudit.privchat.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.Fotos
import es.secureaudit.privchat.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Encuadre a mano de una foto de perfil, de grupo o de canal (1.13.1, v2 de
 * docs/diseno-foto-perfil.md §7). La foto llega ya limpia (sin EXIF, de
 * `Fotos.procesarParaEnvio`) y solo en memoria; el usuario la arrastra y la
 * pellizca dentro de un cuadrado, y lo que se ve en el cuadrado es lo que se
 * envía, a 256 px y menos de 12 KB, por `Fotos.recortarPerfil`.
 *
 * La imagen se pinta a la escala que cubre el cuadrado con su lado menor
 * (nunca queda un hueco) y se deja mover solo dentro de ese límite: el
 * encuadre siempre está lleno de foto.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecorteFotoScreen(
    jpeg: ByteArray,
    onUsar: (ByteArray) -> Unit,
    onCancel: () -> Unit,
) {
    val bitmap = remember(jpeg) { Fotos.decodificar(jpeg, Fotos.LADO_PERFIL * 4) }
    var escala by remember { mutableFloatStateOf(1f) }
    var desplazamiento by remember { mutableStateOf(Offset.Zero) }
    var trabajando by remember { mutableStateOf(false) }
    // Geometria del encuadre (lado del cuadrado, ancho y alto de la imagen a
    // escala 1, en px): la fija la composicion y la lee el boton.
    val geometria = remember { FloatArray(3) }
    val scope = rememberCoroutineScope()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.recorte_titulo), fontWeight = FontWeight.SemiBold) },
                navigationIcon = { BotonAtras(onCancel) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.recorte_ayuda),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            if (bitmap == null) {
                Text(stringResource(R.string.photo_process_failed), color = MaterialTheme.colorScheme.error)
                return@Column
            }
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black),
            ) {
                val density = LocalDensity.current
                val ladoPx = with(density) { maxWidth.toPx() }
                val base = ladoPx / minOf(bitmap.width, bitmap.height)
                val anchoPx = bitmap.width * base
                val altoPx = bitmap.height * base
                geometria[0] = ladoPx
                geometria[1] = anchoPx
                geometria[2] = altoPx
                fun acotar(o: Offset, z: Float): Offset {
                    val mx = ((anchoPx * z - ladoPx) / 2).coerceAtLeast(0f)
                    val my = ((altoPx * z - ladoPx) / 2).coerceAtLeast(0f)
                    return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
                }
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(
                            width = with(density) { anchoPx.toDp() },
                            height = with(density) { altoPx.toDp() },
                        )
                        .pointerInput(Unit) {
                            detectTransformGestures { _, arrastre, zoom, _ ->
                                escala = (escala * zoom).coerceIn(1f, 4f)
                                desplazamiento = acotar(desplazamiento + arrastre, escala)
                            }
                        }
                        .graphicsLayer {
                            scaleX = escala
                            scaleY = escala
                            translationX = desplazamiento.x
                            translationY = desplazamiento.y
                        },
                )
                // El marco: lo que queda dentro es lo que se manda.
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .fillMaxSize()
                        .border(2.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(12.dp)),
                )
            }
            Spacer(Modifier.height(20.dp))
            Button(
                enabled = !trabajando,
                onClick = {
                    trabajando = true
                    val ladoPx = geometria[0]
                    val ancho = geometria[1] * escala
                    val alto = geometria[2] * escala
                    // El cuadrado, como fraccion de la imagen entera: asi da
                    // igual a que resolucion se decodifique al recortar.
                    val fx = ((ancho - ladoPx) / 2 - desplazamiento.x) / ancho
                    val fy = ((alto - ladoPx) / 2 - desplazamiento.y) / alto
                    val fw = ladoPx / ancho
                    val fh = ladoPx / alto
                    scope.launch {
                        val salida = withContext(Dispatchers.IO) {
                            runCatching { Fotos.recortarPerfil(jpeg, fx, fy, fw, fh) }.getOrNull()
                        }
                        trabajando = false
                        if (salida != null) onUsar(salida) else onCancel()
                    }
                },
            ) { Text(stringResource(R.string.recorte_usar)) }
        }
    }
}
