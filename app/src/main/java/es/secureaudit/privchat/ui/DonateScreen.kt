package es.secureaudit.privchat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import es.secureaudit.privchat.R
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties

/**
 * Donaciones.
 *
 * Solo Monero y Bitcoin con Silent Payments, y esa eleccion es el contenido de
 * esta pantalla mas que un detalle de implementacion.
 *
 * Una direccion BTC o ETH corriente contradiria el producto: en una cadena
 * publica todos los donantes pagan al mismo sitio, y eso queda a la vista para
 * siempre. Cualquiera podria enumerar quien ha donado a una app de mensajeria
 * cifrada, que es justo el tipo de lista que esta app existe para no crear. Con
 * Monero las direcciones sigilosas impiden vincular los pagos entre si o con la
 * direccion; con Silent Payments (BIP-352) es la cartera del donante la que
 * deriva una direccion unica en cadena que solo el destinatario detecta.
 *
 * No hay cotizaciones, ni enlaces a exchanges, ni funcion de cartera: nada de
 * eso ayuda a donar, y todo eso convierte la pantalla en un producto financiero
 * a ojos de la revision de Google Play.
 */

/** Direcciones verificadas por checksum antes de fijarlas aqui. */
private const val XMR =
    "45hRduLUQD5Ek4qGgHTuWAZnncwroMET1WsLUDC9AF6DNSt5qMP1Fk7WUsN4EwzJdA1ypfL7TtJQQ8uqutAJWwJy5jzp8Pa"

private const val BTC =
    "sp1qqf2jvtz0k7rsy7f0cka9ejz6e4lmakz6v9zgae02ks0qpck3a6dxzqn73fp9gj6y632q8th2nfv2lv7rua49s5unzjpau3ahp29ssw689vwu9ksy"

/**
 * Primeros 64 bits de SHA-256 de cada direccion.
 *
 * Existen porque la direccion viaja en claro dentro del APK, y recompilarlo con
 * otra es el fraude clasico de las apps con donaciones: el usuario copia una
 * direccion que no es la tuya y no tiene forma de notarlo. Comparar la huella
 * con la publicada en un sitio de confianza lo detecta — y es el mismo gesto
 * que la app ya le pide para verificar un contacto, asi que no hay nada nuevo
 * que aprender.
 *
 * 64 bits y no 32: con 32 un atacante decidido podria generar direcciones suyas
 * hasta dar con una que colisione.
 */
private const val HUELLA_XMR = "1D63 68D5 7653 1887"
private const val HUELLA_BTC = "63BB FA03 F806 BC55"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DonateScreen(
    onCopy: (label: String, value: String) -> Unit,
    onBack: () -> Unit,
) {
    var qrVisible by remember { mutableStateOf<Pair<String, String>?>(null) }
    val tituloXmr = stringResource(R.string.donate_xmr_title)
    val tituloBtc = stringResource(R.string.donate_btc_title)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.donate_title), fontWeight = FontWeight.SemiBold) },
                navigationIcon = { BotonAtras(onBack) },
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.donate_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(16.dp))

            Moneda(
                titulo = stringResource(R.string.donate_xmr_title),
                explicacion = stringResource(R.string.donate_xmr_explanation),
                direccion = XMR,
                huella = HUELLA_XMR,
                onCopy = onCopy,
                onQr = { qrVisible = tituloXmr to XMR },
            )

            Spacer(Modifier.height(12.dp))

            Moneda(
                titulo = stringResource(R.string.donate_btc_title),
                explicacion = stringResource(R.string.donate_btc_explanation),
                direccion = BTC,
                huella = HUELLA_BTC,
                onCopy = onCopy,
                onQr = { qrVisible = tituloBtc to BTC },
            )

            Spacer(Modifier.height(16.dp))

            Card {
                SectionLabel(stringResource(R.string.donate_why_no_plain_btc))
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.donate_why_no_plain_btc_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(12.dp))

            Card {
                SectionLabel(stringResource(R.string.donate_verify_title))
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.donate_verify_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    qrVisible?.let { (titulo, valor) ->
        AlertDialog(
            onDismissRequest = { qrVisible = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.padding(horizontal = 12.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(titulo) },
            text = {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    QrCode(valor)
                }
            },
            confirmButton = { TextButton(onClick = { qrVisible = null }) { Text(stringResource(R.string.close)) } },
        )
    }
}

@Composable
private fun Moneda(
    titulo: String,
    explicacion: String,
    direccion: String,
    huella: String,
    onCopy: (String, String) -> Unit,
    onQr: () -> Unit,
) {
    Card {
        SectionLabel(titulo)
        Spacer(Modifier.height(6.dp))
        Text(
            text = explicacion,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = direccion,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.donate_fingerprint, huella),
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.donate_fingerprint_check),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(4.dp))
        Row2(
            izquierda = { TextButton(onClick = { onCopy(titulo, direccion) }) { Text(stringResource(R.string.donate_copy)) } },
            derecha = { TextButton(onClick = onQr) { Text(stringResource(R.string.donate_show_qr)) } },
        )
    }
}

@Composable
private fun Row2(izquierda: @Composable () -> Unit, derecha: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        izquierda()
        derecha()
    }
}
