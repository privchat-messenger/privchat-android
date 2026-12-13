package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.Puentes
import es.secureaudit.p2pmsg.transport.Moat
import es.secureaudit.p2pmsg.transport.PuentesTexto

/**
 * Elegir como se entra a Tor.
 *
 * ## Por que es una eleccion y no un formulario
 *
 * La primera version de esta pantalla era un campo de texto y cuatro parrafos
 * de matices. Aquello **explicaba** en vez de **resolver**: quien la abria no
 * sabia si tenia que escribir algo, ni que, ni que pasaba si no lo hacia.
 *
 * Y el fondo del problema era peor que la redaccion: obligaba a **conseguir**
 * puentes por su cuenta. Quien esta detras de un bloqueo no suele saber que es
 * un puente ni de donde se saca uno, y no tiene por que saberlo; asi que la
 * conclusion practica habria sido "esta aplicacion no funciona".
 *
 * Por eso hay tres opciones, la de en medio ya resuelta, y por eso el texto de
 * cada una dice **cuando elegirla**, no que es por dentro.
 */
@Composable
fun BridgesDialog(
    inicial: String,
    incorporados: String,
    resultado: String?,
    ocupado: Boolean,
    onAplicar: (String) -> Unit,
    onCerrar: () -> Unit,
    /** Dispara el fetch a moat ampliando `base`. null oculta el boton. Ver [Moat]. */
    onBuscarMas: ((base: String) -> Unit)? = null,
    /** true mientras el fetch está en curso: deshabilita y muestra aviso. */
    buscando: Boolean = false,
    /**
     * Conjunto ampliado que devuelve el fetch. Cuando cambia a no-null se vuelca
     * en el campo y se pasa a modo propios, para que el usuario lo revise y
     * decida aplicar.
     */
    sugerencia: String? = null,
) {
    var modo by remember { mutableStateOf(Puentes.modoDe(inicial, incorporados)) }
    var propios by remember {
        mutableStateOf(
            if (Puentes.modoDe(inicial, incorporados) == PuentesTexto.Modo.PROPIOS) inicial else "",
        )
    }
    LaunchedEffect(sugerencia) {
        if (sugerencia != null) {
            propios = sugerencia
            modo = PuentesTexto.Modo.PROPIOS
        }
    }

    AlertDialog(
        // El color de los demás diálogos (revisión 13-11, O47).
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        onDismissRequest = { if (!ocupado) onCerrar() },
        title = { Text(stringResource(R.string.bridges_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Opcion(
                    seleccionada = modo == PuentesTexto.Modo.DIRECTA,
                    titulo = stringResource(R.string.bridges_mode_direct),
                    detalle = stringResource(R.string.bridges_mode_direct_sub),
                    habilitada = !ocupado,
                ) { modo = PuentesTexto.Modo.DIRECTA }

                Opcion(
                    seleccionada = modo == PuentesTexto.Modo.INCORPORADOS,
                    titulo = stringResource(R.string.bridges_mode_builtin),
                    detalle = stringResource(R.string.bridges_mode_builtin_sub),
                    habilitada = !ocupado,
                ) { modo = PuentesTexto.Modo.INCORPORADOS }

                if (modo == PuentesTexto.Modo.INCORPORADOS) {
                    Detalle(stringResource(R.string.bridges_builtin_note))
                }

                Opcion(
                    seleccionada = modo == PuentesTexto.Modo.PROPIOS,
                    titulo = stringResource(R.string.bridges_mode_own),
                    detalle = stringResource(R.string.bridges_mode_own_sub),
                    habilitada = !ocupado,
                ) { modo = PuentesTexto.Modo.PROPIOS }

                // El campo solo aparece si hace falta. Enseñarlo siempre era lo
                // que hacia pensar que habia que rellenarlo si o si.
                if (modo == PuentesTexto.Modo.PROPIOS) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = propios,
                        onValueChange = { propios = it },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !ocupado,
                        minLines = 3,
                        maxLines = 6,
                    )
                    Detalle(stringResource(R.string.bridges_own_help))
                    Resumen(propios)
                }

                // Buscar mas puentes en moat. Amplia el conjunto efectivo del
                // modo actual: en «propios» sobre lo escrito, en «incorporados»
                // sobre los de fabrica, en «directa» desde cero. El resultado
                // aparece en el campo de propios para revisarlo antes de aplicar.
                if (onBuscarMas != null) {
                    val base = when (modo) {
                        PuentesTexto.Modo.DIRECTA -> ""
                        PuentesTexto.Modo.INCORPORADOS -> incorporados
                        PuentesTexto.Modo.PROPIOS -> propios
                    }
                    TextButton(
                        onClick = { onBuscarMas(base) },
                        enabled = !ocupado && !buscando,
                    ) {
                        Text(
                            stringResource(
                                if (buscando) R.string.bridges_fetching else R.string.bridges_fetch,
                            ),
                        )
                    }
                }

                if (resultado != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = AnnotatedString.fromHtml(resultado),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onAplicar(
                        when (modo) {
                            PuentesTexto.Modo.DIRECTA -> ""
                            PuentesTexto.Modo.INCORPORADOS -> incorporados
                            PuentesTexto.Modo.PROPIOS -> propios
                        },
                    )
                },
                enabled = !ocupado,
            ) { Text(stringResource(R.string.bridges_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onCerrar, enabled = !ocupado) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

@Composable
private fun Opcion(
    seleccionada: Boolean,
    titulo: String,
    detalle: String,
    habilitada: Boolean,
    onElegir: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = habilitada, onClick = onElegir)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = seleccionada, onClick = onElegir, enabled = habilitada)
        Column(Modifier.padding(start = 4.dp, top = 10.dp)) {
            Text(titulo, style = MaterialTheme.typography.bodyLarge)
            Text(
                // fromHtml en los dos ayudantes de esta pantalla: las cadenas
                // llevan el enfasis escapado (`&lt;b&gt;`) porque `getString` se
                // come el marcado de verdad, y pintarlas en plano deja las
                // etiquetas escritas. Paso una vez en la tarjeta de bateria.
                text = AnnotatedString.fromHtml(detalle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Detalle(texto: String) {
    Text(
        text = AnnotatedString.fromHtml(texto),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 48.dp, bottom = 4.dp),
    )
}

/**
 * Una sola linea sobre lo pegado, en castellano y no en jerga.
 *
 * Lo unico que hay que saber es cuantos van a servir y si el trafico va
 * disfrazado. Los nombres de los transportes no le dicen nada a quien no sepa
 * ya lo que son.
 */
@Composable
private fun Resumen(texto: String) {
    if (texto.isBlank()) return
    val revision = Puentes.clasifica(texto)
    val error = MaterialTheme.colorScheme.error
    val mensaje: AnnotatedString
    val color: Color
    when {
        revision.utilizables == 0 -> {
            mensaje = AnnotatedString(stringResource(R.string.bridges_summary_none))
            color = error
        }
        revision.transportes.isNotEmpty() -> {
            mensaje = AnnotatedString(
                stringResource(R.string.bridges_summary_hidden, revision.utilizables),
            )
            color = colorVerificado
        }
        else -> {
            mensaje = AnnotatedString.fromHtml(
                stringResource(R.string.bridges_summary_plain, revision.utilizables),
            )
            color = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(text = mensaje, style = MaterialTheme.typography.bodySmall, color = color)
    if (revision.noSoportados.isNotEmpty()) {
        Text(
            text = AnnotatedString.fromHtml(
                stringResource(
                    R.string.bridges_check_unsupported,
                    revision.noSoportados.joinToString(", "),
                ),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = error,
        )
    }
    if (revision.invalidos > 0) {
        Text(
            text = stringResource(R.string.bridges_check_invalid, revision.invalidos),
            style = MaterialTheme.typography.bodySmall,
            color = error,
        )
    }
}
