package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificadoContenedor
import es.secureaudit.privchat.ui.theme.colorSobreVerificadoContenedor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import es.secureaudit.privchat.R
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.ContactUi

/**
 * Verificación en persona, en los dos sentidos.
 *
 * El QR de la invitación solo cierra media puerta: quien lo escanea sabe a
 * quién añade, porque las claves le llegaron por la cámara, pero el que lo
 * entregó no tiene forma de saber si ese código llegó a las manos previstas.
 * Aquí cada uno enseña el suyo y escanea el del otro, y la conversación queda
 * atada a dos personas que se han visto.
 *
 * La comparación de dígitos sigue estando: sirve cuando no hay cámara o cuando
 * la verificación se hace por una llamada de voz que ya se considera segura.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VerifyScreen(
    contact: ContactUi,
    myCode: String,
    resultado: ChatEngine.VerificationResult?,
    onScan: () -> Unit,
    /** El codigo del otro, pegado como texto: lo que publica un bot en su web (docs/diseno-bots.md §8.4). */
    onPaste: (String) -> Unit,
    onManual: () -> Unit,
    onUnverify: () -> Unit,
    onBack: () -> Unit,
    /**
     * La curacion post-cuantica con este contacto (2.1.0): activa desde
     * cuando, pendiente, o parada. null = sin sesion todavia. Va aqui, junto
     * a la huella, porque es la otra cosa que describe la seguridad de
     * **esta** relacion y no de la app en general.
     */
    curacionPq: ChatEngine.CuracionPq? = null,
) {
    var pegando by remember { mutableStateOf(false) }
    var codigoPegado by remember { mutableStateOf("") }
    if (pegando) {
        AlertDialog(
            onDismissRequest = { pegando = false },
            title = { Text(stringResource(R.string.verify_paste_code)) },
            text = {
                OutlinedTextField(
                    value = codigoPegado,
                    onValueChange = { codigoPegado = it },
                    label = { Text(stringResource(R.string.verify_paste_field)) },
                    singleLine = false,
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = codigoPegado.isNotBlank(),
                    onClick = {
                        val c = codigoPegado.trim()
                        pegando = false
                        codigoPegado = ""
                        onPaste(c)
                    },
                ) { Text(stringResource(R.string.verify_paste_check)) }
            },
            dismissButton = { TextButton(onClick = { pegando = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    Scaffold(
        topBar = {
            // La barra de las demás pantallas: surfaceContainer y seminegrita (revisión 13-11, O46).
            TopAppBar(
                title = { Text(stringResource(R.string.verify_title, contact.name), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
                navigationIcon = { BotonAtras(onBack) },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (resultado != null) {
                Spacer(Modifier.height(16.dp))
                ResultadoBanner(resultado, contact.name)
            }

            // Los tres niveles con nombre (1.14.0): el actual, marcado.
            Spacer(Modifier.height(20.dp))
            SectionLabel(stringResource(R.string.confianza_titulo))
            val nivel = nivelConfianza(contact)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(16.dp),
            ) {
                for (n in NivelConfianza.entries) {
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.Top) {
                        if (n == nivel) {
                            IconoDecorativo(R.drawable.ic_marca, tam = 18.dp, tinte = MaterialTheme.colorScheme.primary)
                        } else {
                            Spacer(Modifier.width(18.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                stringResource(n.etiqueta),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (n == nivel) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                                color = if (n == nivel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                stringResource(n.explicacion),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (n != NivelConfianza.VERIFICADO) Spacer(Modifier.height(10.dp))
                }
            }

            Spacer(Modifier.height(20.dp))
            SectionLabel(stringResource(R.string.verify_your_code))
            Text(
                stringResource(R.string.verify_your_code_explanation, contact.name),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                QrCode(myCode)
            }

            Spacer(Modifier.height(24.dp))
            Button(onClick = onScan, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.verify_scan_theirs, contact.name))
            }
            Spacer(Modifier.height(8.dp))
            // Un bot (o cualquiera) puede publicar su codigo como texto en vez
            // de ensenar un QR: se pega y se comprueba con el mismo camino.
            OutlinedButton(onClick = { pegando = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.verify_paste_code))
            }

            Spacer(Modifier.height(24.dp))
            SectionLabel(stringResource(R.string.verify_no_camera))
            Text(
                stringResource(R.string.verify_no_camera_explanation),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                contact.fingerprint,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onManual, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.verify_compare_by_hand))
            }

            // Sin aviso, sin banda, sin boton: la funcion no pide nada al
            // usuario. Solo dice, con honestidad, si con este contacto ya
            // esta o que le falta.
            Spacer(Modifier.height(24.dp))
            SectionLabel(stringResource(R.string.pq_curacion_titulo))
            val textoPq = when {
                curacionPq == null -> stringResource(R.string.pq_curacion_pendiente)
                curacionPq.parada -> stringResource(R.string.pq_curacion_parada)
                curacionPq.activaDesde > 0L -> stringResource(
                    R.string.pq_curacion_activa,
                    java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.getDefault())
                        .format(java.util.Date(curacionPq.activaDesde)),
                )
                else -> stringResource(R.string.pq_curacion_pendiente)
            }
            Text(
                textoPq,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            if (contact.verified) {
                Spacer(Modifier.height(24.dp))
                TextButton(onClick = onUnverify) { Text(stringResource(R.string.verify_remove)) }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun ResultadoBanner(resultado: ChatEngine.VerificationResult, nombre: String) {
    // El color separa "todo bien" de "para y mira": un contacto verificado usa
    // el mismo acento que el resto de la app, y cualquier otro desenlace usa el
    // de error, incluido el despiste de escanear a otra persona. Un aviso que
    // se parece a un mensaje normal no es un aviso.
    val (texto, esBueno) = when (resultado) {
        is ChatEngine.VerificationResult.Coincide ->
            stringResource(R.string.verify_result_match, nombre) to true

        is ChatEngine.VerificationResult.EsOtroContacto ->
            stringResource(R.string.verify_result_other_person, resultado.nombre, nombre) to false

        is ChatEngine.VerificationResult.EsMiPropioCodigo ->
            stringResource(R.string.verify_result_own_code, nombre) to false

        is ChatEngine.VerificationResult.NoCoincide ->
            stringResource(R.string.verify_result_mismatch) to false

        is ChatEngine.VerificationResult.CodigoInvalido ->
            stringResource(R.string.verify_code_unreadable) to false
    }

    val fondo = if (esBueno) {
        colorVerificadoContenedor
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val tinta = if (esBueno) {
        colorSobreVerificadoContenedor
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(fondo)
            .padding(16.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(texto, style = MaterialTheme.typography.bodyMedium, color = tinta)
    }
}
