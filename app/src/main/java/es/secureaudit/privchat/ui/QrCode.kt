package es.secureaudit.privchat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import es.secureaudit.privchat.R
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * QR de la invitación, dibujado directamente en el Canvas de Compose.
 *
 * No se genera un Bitmap intermedio: la matriz de módulos se pinta como
 * rectángulos, así el código queda nítido a cualquier tamaño de pantalla sin
 * reescalados.
 *
 * Corrección de errores en nivel L: la invitación es larga y el QR se lee
 * desde la pantalla de otro móvil a 20 cm, no de un papel arrugado. Subir a M
 * o Q añadiría módulos y lo haría más difícil de enfocar, que es justo el
 * problema que se quiere evitar.
 *
 * Los colores van al revés de lo esperable —módulos claros sobre fondo
 * oscuro no los lee ningún escáner— así que el QR mantiene fondo blanco y
 * módulos negros aunque el resto de la app sea oscura.
 */
@Composable
fun QrCode(content: String, modifier: Modifier = Modifier) {
    val matrix = remember(content) { encodeQr(content) }
    val descripcionQr = stringResource(R.string.qr_descripcion)

    Box(
        modifier = modifier
            // Ocupa todo el ancho disponible, con tope para no desbordar en
            // tablets. Antes eran 260.dp fijos, acotados para que el codigo no
            // obligara a desplazarse — razonable con la invitacion de 79
            // modulos, y demasiado pequeno con los 155 de PQXDH: en hardware
            // real el otro dispositivo no conseguia reconocerlo.
            //
            // Cuanto mas grande se pinte, mas fraccion del fotograma ocupa a la
            // misma distancia, y esa fraccion es justo lo que decide si hay
            // pixeles de camara suficientes por modulo.
            .fillMaxWidth()
            .widthIn(max = QR_MAX_SIZE)
            .aspectRatio(1f)
            .background(Color.White, RoundedCornerShape(12.dp))
            .padding(10.dp)
            // TalkBack: el lienzo del QR no es texto; sin esto es un hueco
            // mudo en una pantalla cuyo unico contenido es el codigo.
            .semantics {
                contentDescription = descripcionQr
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val modules = matrix.width
            val module = size.minDimension / modules
            for (y in 0 until modules) {
                for (x in 0 until modules) {
                    if (matrix.get(x, y)) {
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset(x * module, y * module),
                            size = Size(module, module),
                        )
                    }
                }
            }
        }
    }
}

fun encodeQr(content: String): BitMatrix = QRCodeWriter().encode(
    content,
    BarcodeFormat.QR_CODE,
    0,
    0,
    mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
        EncodeHintType.MARGIN to 1,
        EncodeHintType.CHARACTER_SET to "ISO-8859-1",
    ),
)

private val QR_MAX_SIZE = 420.dp

