package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.chat.RecuperarArchivos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * La identidad abre y la base no (fallo 124; docs/diagnostico-fluidez-calculadora.md
 * §1.5.f y §7.9). Hasta la 2.23.1 esto se pintaba como «PIN incorrecto» con
 * el PIN bueno y ofrecía «empezar de cero», que borra una identidad sana.
 *
 * Aquí se dice la verdad y se ofrece lo que conserva la identidad: restaurar
 * una copia (apartando todo, sin borrar), conservar la identidad y empezar
 * las conversaciones de cero (apartando solo la base), o recuperar los
 * adjuntos que abran. «Borrar todo» solo en el menú, con su confirmación.
 */
@Composable
fun EstadoRotoScreen(conPin: Boolean, pin: String?, onRecargar: () -> Unit, onBorrarTodo: () -> Unit) {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    var trabajando by remember { mutableStateOf(false) }
    var aviso by remember { mutableStateOf<String?>(null) }
    var recuperados by remember { mutableStateOf<RecuperarArchivos.Resultado?>(null) }
    var confirmar by remember { mutableStateOf<Accion?>(null) }
    var menu by remember { mutableStateOf(false) }

    val elegirCarpeta = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        trabajando = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { RecuperarArchivos.exportar(context, pin, uri) } }
            trabajando = false
            r.onSuccess { recuperados = it; aviso = null }.onFailure { recuperados = null; aviso = textoDeErrorOGenerico(res, it) }
        }
    }

    fun ejecutar(accion: Accion) {
        trabajando = true
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    when (accion) {
                        Accion.RESTAURAR -> PrivChatServices.apartarParaRestaurar(context)
                        Accion.CONSERVAR -> PrivChatServices.apartarBase(context) ?: ""
                        Accion.BORRAR -> error("Borrar todo va por onBorrarTodo")
                    }
                }
            }
            trabajando = false
            r.onSuccess { onRecargar() }.onFailure { aviso = textoDeErrorOGenerico(res, it) }
        }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource(R.string.roto_titulo),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(if (conPin) R.string.roto_texto else R.string.roto_texto_sin_pin),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                if (trabajando) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.roto_trabajando), style = MaterialTheme.typography.bodySmall)
                } else {
                    Button(onClick = { confirmar = Accion.RESTAURAR }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.roto_restaurar))
                    }
                    Text(
                        stringResource(R.string.roto_restaurar_explica),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = { confirmar = Accion.CONSERVAR }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.roto_conservar), textAlign = TextAlign.Center)
                    }
                    Text(
                        stringResource(R.string.roto_conservar_explica),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = { elegirCarpeta.launch(null) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.roto_recuperar), textAlign = TextAlign.Center)
                    }
                    Text(
                        stringResource(R.string.roto_recuperar_explica),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                recuperados?.let {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        stringResource(R.string.roto_recuperados, it.recuperados, it.fallidos),
                        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = colorVerificado,
                    )
                }
                aviso?.let {
                    Spacer(Modifier.height(16.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error)
                }
            }
            // «Borrar todo» solo aqui, nunca al alcance del dedo (§7.9). Con el
            // margen de la barra de estado (se quedaba debajo de sus iconos) y
            // con nombre para TalkBack: el «⋮» solo no dice nada.
            Row(modifier = Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp)) {
                val masOpciones = stringResource(R.string.roto_mas_opciones)
                TextButton(
                    onClick = { menu = true },
                    enabled = !trabajando,
                    modifier = Modifier.semantics { contentDescription = masOpciones },
                ) { Text("⋮", style = MaterialTheme.typography.titleLarge) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.load_wipe_and_start_over), color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menu = false
                            confirmar = Accion.BORRAR
                        },
                    )
                }
            }
        }
    }

    confirmar?.let { accion ->
        AlertDialog(
            onDismissRequest = { confirmar = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = {
                Text(
                    stringResource(
                        when (accion) {
                            Accion.RESTAURAR -> R.string.roto_restaurar
                            Accion.CONSERVAR -> R.string.roto_conservar
                            Accion.BORRAR -> R.string.load_wipe_and_start_over
                        },
                    ),
                )
            },
            text = {
                Text(
                    stringResource(
                        when (accion) {
                            Accion.RESTAURAR -> R.string.roto_restaurar_explica
                            Accion.CONSERVAR -> R.string.roto_conservar_explica
                            Accion.BORRAR -> R.string.load_unavailable_explanation
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmar = null
                        when (accion) {
                            Accion.BORRAR -> onBorrarTodo()
                            else -> ejecutar(accion)
                        }
                    },
                ) {
                    Text(
                        stringResource(R.string.pin_understood),
                        color = if (accion == Accion.BORRAR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmar = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private enum class Accion { RESTAURAR, CONSERVAR, BORRAR }
