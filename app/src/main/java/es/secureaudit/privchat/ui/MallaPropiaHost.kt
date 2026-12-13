package es.secureaudit.privchat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.malla.MallaPropia
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lo que la conversación puede pedir de las mallas propias (docs/diseno-meshtastic.md §21). */
class ControlMallaPropia internal constructor(
    /** «Malla propia con este contacto»: el diálogo de crearla y mandarle el enlace. */
    val crear: (ContactUi) -> Unit,
    /** «Usar esta malla con <contacto>» desde un mensaje suyo que trae el enlace. */
    val usar: (ContactUi, String) -> Unit,
)

/**
 * Las mallas propias en la app: crear una (nombre y tipo), guardarla, ponerla
 * en el nodo si está y mandarle al contacto el enlace como un texto normal;
 * y aceptar la que un contacto manda. El contenido sigue cerrado por PrivChat
 * en cualquier canal: la clave del canal es una segunda cerradura (§21).
 */
@Composable
fun rememberControlMallaPropia(services: PrivChatServices, snackbar: SnackbarHostState): ControlMallaPropia {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    var creando by remember { mutableStateOf<ContactUi?>(null) }
    var usando by remember { mutableStateOf<Pair<ContactUi, MallaPropia>?>(null) }
    var enlaceUsando by remember { mutableStateOf("") }

    fun aviso(texto: String) = scope.launch { snackbar.showSnackbar(texto) }

    creando?.let { contacto ->
        // Con una malla ya puesta con este contacto se enseña esa (como en «Mallas propias»), no el formulario vacío.
        var tic by remember { mutableIntStateOf(0) }
        LaunchedEffect(contacto.peerId) { while (true) { delay(5_000); tic++ } }
        val actual = remember(contacto.peerId, tic) { runCatching { services.malla.mallaPropiaCon(contacto.peerId) }.getOrNull() }
        if (actual != null) {
            val (propia, c) = actual
            val portapapeles = LocalClipboardManager.current
            AlertDialog(
                onDismissRequest = { creando = null },
                title = { Text(stringResource(R.string.malla_propia_titulo)) },
                text = {
                    Column {
                        Text(stringResource(R.string.malla_propia_actual, propia.malla.nombre), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (propia.malla.aparte) stringResource(R.string.malla_propia_aparte_canal) else stringResource(R.string.malla_propia_privada_canal, propia.indice),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        UsoMallaPropia(c)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = {
                            runCatching { services.engine.sendText(contacto.peerId, res.getString(R.string.malla_propia_mensaje, propia.malla.enlace())) }
                            aviso(res.getString(R.string.malla_propia_reenviado, contacto.name))
                            creando = null
                        }) { Text(stringResource(R.string.malla_propia_reenviar)) }
                        TextButton(onClick = {
                            portapapeles.setText(AnnotatedString(propia.malla.enlace()))
                            aviso(res.getString(R.string.malla_propia_copiado))
                        }) { Text(stringResource(R.string.malla_propia_copiar)) }
                        TextButton(onClick = {
                            services.malla.dejarMallaPropia(contacto.peerId) { enNodo ->
                                if (!enNodo) aviso(res.getString(R.string.malla_propia_nodo_pendiente))
                            }
                            aviso(res.getString(R.string.malla_propia_dejada, contacto.name))
                            creando = null
                        }) { Text(stringResource(R.string.malla_propia_dejar), color = MaterialTheme.colorScheme.error) }
                    }
                },
                confirmButton = { TextButton(onClick = { creando = null }) { Text(stringResource(R.string.malla_propia_cerrar)) } },
            )
        } else {
        var nombre by remember { mutableStateOf("") }
        var aparte by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { creando = null },
            title = { Text(stringResource(R.string.malla_propia_titulo)) },
            text = {
                Column {
                    Text(stringResource(R.string.malla_propia_texto), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = nombre,
                        onValueChange = { if (it.encodeToByteArray().size <= MallaPropia.NOMBRE_MAX) nombre = it },
                        label = { Text(stringResource(R.string.malla_propia_nombre)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    for (opcionAparte in listOf(false, true)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { aparte = opcionAparte }.padding(vertical = 2.dp),
                        ) {
                            RadioButton(selected = aparte == opcionAparte, onClick = { aparte = opcionAparte })
                            Column {
                                Text(stringResource(if (opcionAparte) R.string.malla_propia_aparte else R.string.malla_propia_privada), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    stringResource(if (opcionAparte) R.string.malla_propia_aparte_texto else R.string.malla_propia_privada_texto),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = nombre.isNotBlank(),
                    onClick = {
                        val resultado = services.malla.propias.crear(nombre, aparte) { enNodo ->
                            if (!enNodo) aviso(res.getString(R.string.malla_propia_nodo_pendiente))
                        }
                        if (resultado == null) {
                            aviso(res.getString(R.string.malla_propia_sin_sitio))
                        } else {
                            val (indice, malla) = resultado
                            services.malla.propias.asignarAlCrear(contacto.peerId, indice)
                            runCatching { services.engine.sendText(contacto.peerId, res.getString(R.string.malla_propia_mensaje, malla.enlace())) }
                            aviso(res.getString(R.string.malla_propia_usada, malla.nombre, contacto.name))
                        }
                        creando = null
                    },
                ) { Text(stringResource(R.string.malla_propia_crear)) }
            },
            dismissButton = { TextButton(onClick = { creando = null }) { Text(stringResource(R.string.cancel)) } },
        )
        }
    }

    usando?.let { (contacto, malla) ->
        AlertDialog(
            onDismissRequest = { usando = null },
            title = { Text(stringResource(R.string.malla_propia_usar_desde_mensaje, contacto.name)) },
            text = {
                Text(
                    "«${malla.nombre}» · " + stringResource(if (malla.aparte) R.string.malla_propia_aparte_texto else R.string.malla_propia_privada_texto),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val resultado = services.malla.propias.usar(contacto.peerId, enlaceUsando) { enNodo ->
                        if (!enNodo) aviso(res.getString(R.string.malla_propia_nodo_pendiente))
                    }
                    aviso(
                        if (resultado == null) res.getString(R.string.malla_propia_sin_sitio)
                        else res.getString(R.string.malla_propia_usada, malla.nombre, contacto.name),
                    )
                    usando = null
                }) { Text(stringResource(R.string.malla_propia_usar_desde_mensaje, contacto.name)) }
            },
            dismissButton = { TextButton(onClick = { usando = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    return remember {
        ControlMallaPropia(
            crear = { contacto -> creando = contacto },
            usar = { contacto, texto ->
                val malla = MallaPropia.deEnlace(texto)
                if (malla == null) aviso(res.getString(R.string.malla_propia_mala)) else { enlaceUsando = texto; usando = contacto to malla }
            },
        )
    }
}
