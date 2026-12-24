package es.secureaudit.privchat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import es.secureaudit.p2pmsg.traduccion.GestorModelos
import es.secureaudit.p2pmsg.traduccion.IndiceTraduccion
import es.secureaudit.p2pmsg.traduccion.ModelosConocidos
import es.secureaudit.p2pmsg.traduccion.ServicioTraduccion
import es.secureaudit.privchat.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Bajo una nota de voz recibida (docs/diseno-traduccion-chats.md §9): el chip
 * «Transcribir», la barra mientras se transcribe (cancelable), y después el
 * texto con su etiqueta fija «Transcripción automática, puede contener
 * errores» y, si está en otro idioma, lo mismo que cualquier texto: «Traducir
 * del ruso» y la traducción.
 *
 * Nada se transcribe solo: siempre lo pide la persona. La transcripción no se
 * puede citar ni responder: la respuesta cita la nota.
 *
 * @param mensaje el id del mensaje (o la clave del canal).
 * @param bytes la nota descifrada (Ogg Opus), leída solo si hace falta.
 */
@Composable
internal fun TranscripcionNota(
    estado: EstadoTraduccion?,
    mensaje: String,
    remitente: String?,
    modifier: Modifier = Modifier,
    bytes: suspend () -> ByteArray?,
) {
    if (estado == null || !estado.servicio.vozDisponible) return
    val servicio = estado.servicio
    val context = LocalContext.current
    val discreto = MaterialTheme.colorScheme.onSurfaceVariant
    val hecha = estado.transcritas[mensaje]

    if (hecha != null) {
        val ajustes by servicio.ajustes.collectAsState()
        val clave = mensaje to IndiceTraduccion.TIPO_VOZ
        val origen = remember(hecha, ajustes.leerEn) { servicio.ofreceTranscrita(hecha) }
        Column(modifier.padding(top = 4.dp)) {
            ConTraduccion(estado, mensaje, IndiceTraduccion.TIPO_VOZ, hecha.texto) {
                Text(hecha.texto, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                stringResource(R.string.voz_etiqueta, nombreIdioma(hecha.origen)),
                style = MaterialTheme.typography.labelSmall,
                color = discreto,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (origen != null && !estado.soloVoz) {
                ChipTraduccion(estado, mensaje, IndiceTraduccion.TIPO_VOZ, hecha.texto, remitente, origenSabido = origen)
            }
            // F3: con la nota ya traducida, oírla en mi idioma con una voz sintética.
            estado.hechas[clave]?.let { traducida -> EscucharTraduccion(estado, mensaje, traducida.texto, traducida.idioma) }
        }
        return
    }

    val estados by servicio.modelos.estados.collectAsState()
    val paquete = estados[ModelosConocidos.ID_VOZ] ?: GestorModelos.Estado.Ausente
    val espera = estado.esperandoVoz[mensaje]
    // Lo que esperaba al paquete: ya ha bajado, se transcribe lo que la persona pidió.
    LaunchedEffect(mensaje, espera != null, paquete is GestorModelos.Estado.Listo) {
        if (espera != null && paquete is GestorModelos.Estado.Listo) estado.transcribir(mensaje, bytes = espera)
    }
    Column(modifier.padding(top = 2.dp)) {
        when {
            estado.transcribiendo[mensaje] == true -> {
                var avance by remember(mensaje) { mutableIntStateOf(0) }
                LaunchedEffect(mensaje) {
                    while (true) {
                        avance = servicio.avanceVoz()
                        delay(200)
                    }
                }
                LineaDescarga(
                    texto = stringResource(R.string.voz_transcribiendo, avance),
                    accion = stringResource(R.string.cancel),
                    onAccion = { servicio.cancelarTranscripcion() },
                )
                LinearProgressIndicator(progress = { avance / 100f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp))
            }
            espera != null && paquete is GestorModelos.Estado.Bajando -> LineaDescarga(
                texto = if (paquete.esperando) {
                    stringResource(R.string.traduccion_sin_conexion)
                } else {
                    stringResource(R.string.voz_descargando, if (paquete.total > 0) paquete.hechos * 100 / paquete.total else 0)
                },
                accion = stringResource(R.string.cancel),
                onAccion = { estado.esperandoVoz.remove(mensaje); cancelarDescargaVoz(servicio) },
            )
            espera != null && DescargasEnEspera.voz -> LineaDescarga(
                texto = stringResource(R.string.traduccion_espera_wifi),
                accion = stringResource(R.string.traduccion_con_datos),
                onAccion = { pedirDescargaVoz(context, servicio, conDatos = true) },
            )
            espera != null && paquete is GestorModelos.Estado.Fallo -> LineaDescarga(
                texto = stringResource(
                    if (paquete.motivo == GestorModelos.Motivo.SIN_ESPACIO) R.string.voz_sin_espacio else R.string.voz_descarga_fallo,
                ),
                accion = stringResource(R.string.envio_reintentar),
                onAccion = { pedirDescargaVoz(context, servicio) },
            )
            else -> Text(
                stringResource(R.string.voz_transcribir),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) { estado.transcribir(mensaje, bytes = bytes) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
        estado.fallosVoz[mensaje]?.let { fallo ->
            Text(stringResource(fallo), style = MaterialTheme.typography.labelSmall, color = discreto, modifier = Modifier.padding(horizontal = 6.dp))
        }
    }
}

/**
 * «Escuchar la traducción» (F3, docs/diseno-traduccion-chats.md §4.3 y §9.1):
 * la traducción de una nota de voz, dicha por una voz sintética **en el
 * aparato** (sherpa-onnx con Supertonic-3; el TTS del sistema no se usa). Al
 * lado va siempre «Voz sintética»: lo que suena no es la voz de quien mandó la
 * nota. Nada se lee solo y el audio no se guarda.
 *
 * Donde no hay motor o el idioma no tiene voz (chino, persa): apagado, con
 * «No disponible» y sin motivos.
 */
@Composable
private fun EscucharTraduccion(estado: EstadoTraduccion, mensaje: String, texto: String, idioma: String) {
    val servicio = estado.servicio
    val context = LocalContext.current
    val discreto = MaterialTheme.colorScheme.onSurfaceVariant
    // Cargar la biblioteca la primera vez no es cosa del hilo que pinta.
    val admite by produceState<Boolean?>(null, servicio, idioma) {
        value = withContext(Dispatchers.IO) { runCatching { servicio.hablaDisponible && servicio.hablaAdmite(idioma) }.getOrDefault(false) }
    }
    val estados by servicio.modelos.estados.collectAsState()
    val paquete = estados[ModelosConocidos.ID_HABLA] ?: GestorModelos.Estado.Ausente
    val espera = estado.esperandoHabla[mensaje]
    // Lo que esperaba a la voz: ya ha bajado, suena lo que la persona pidió.
    LaunchedEffect(mensaje, espera != null, paquete is GestorModelos.Estado.Listo) {
        if (espera != null && paquete is GestorModelos.Estado.Listo) estado.escuchar(mensaje, espera.first, espera.second)
    }
    val sonando = es.secureaudit.privchat.AltavozHabla.sonando == mensaje
    val preparando = estado.preparandoHabla[mensaje] == true
    @Composable
    fun boton(texto: String, activo: Boolean, alPulsar: () -> Unit) {
        Text(
            texto,
            style = MaterialTheme.typography.labelMedium,
            color = if (activo) MaterialTheme.colorScheme.primary else discreto,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = activo, role = Role.Button, onClick = alPulsar)
                .padding(horizontal = 6.dp, vertical = 6.dp),
        )
    }
    Column(Modifier.padding(top = 2.dp)) {
        when {
            admite == null -> Unit
            admite == false -> Row(verticalAlignment = Alignment.CenterVertically) {
                boton(stringResource(R.string.habla_escuchar), false) {}
                Text(stringResource(R.string.traduccion_no_disponible), style = MaterialTheme.typography.labelSmall, color = discreto)
            }
            sonando || preparando -> Row(verticalAlignment = Alignment.CenterVertically) {
                boton(stringResource(R.string.habla_parar), true) { estado.pararHabla() }
                Text(
                    stringResource(if (sonando) R.string.habla_etiqueta else R.string.habla_preparando),
                    style = MaterialTheme.typography.labelSmall,
                    color = discreto,
                )
            }
            espera != null && paquete is GestorModelos.Estado.Bajando -> LineaDescarga(
                texto = if (paquete.esperando) {
                    stringResource(R.string.traduccion_sin_conexion)
                } else {
                    stringResource(R.string.habla_descargando, if (paquete.total > 0) paquete.hechos * 100 / paquete.total else 0)
                },
                accion = stringResource(R.string.cancel),
                onAccion = { estado.esperandoHabla.remove(mensaje); cancelarDescargaHabla(servicio) },
            )
            espera != null && DescargasEnEspera.habla -> LineaDescarga(
                texto = stringResource(R.string.traduccion_espera_wifi),
                accion = stringResource(R.string.traduccion_con_datos),
                onAccion = { pedirDescargaHabla(context, servicio, conDatos = true) },
            )
            espera != null && paquete is GestorModelos.Estado.Fallo -> LineaDescarga(
                texto = stringResource(
                    if (paquete.motivo == GestorModelos.Motivo.SIN_ESPACIO) R.string.voz_sin_espacio else R.string.voz_descarga_fallo,
                ),
                accion = stringResource(R.string.envio_reintentar),
                onAccion = { pedirDescargaHabla(context, servicio) },
            )
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                boton(stringResource(R.string.habla_escuchar), true) { estado.escuchar(mensaje, texto, idioma) }
                Text(stringResource(R.string.habla_etiqueta), style = MaterialTheme.typography.labelSmall, color = discreto)
            }
        }
        estado.fallosHabla[mensaje]?.let { fallo ->
            Text(stringResource(fallo), style = MaterialTheme.typography.labelSmall, color = discreto, modifier = Modifier.padding(horizontal = 6.dp))
        }
    }
}

/** «Para escuchar la traducción hace falta una descarga» (§7.5): nada se baja sin pedirlo. */
@Composable
internal fun DialogoPaqueteHabla(estado: EstadoTraduccion) {
    val p = estado.peticionHabla ?: return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { estado.peticionHabla = null },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.habla_descarga_titulo)) },
        text = { Text(stringResource(R.string.habla_descarga_texto, ServicioTraduccion.MIB_HABLA)) },
        confirmButton = {
            TextButton(onClick = {
                estado.esperandoHabla[p.first] = p.second to p.third
                pedirDescargaHabla(context, estado.servicio)
                estado.peticionHabla = null
            }) { Text(stringResource(R.string.traduccion_descargar)) }
        },
        dismissButton = {
            TextButton(onClick = { estado.peticionHabla = null }) { Text(stringResource(R.string.traduccion_ahora_no)) }
        },
    )
}

/** «Para transcribir notas de voz hace falta descargar el paquete de voz» (§7.5): nada se baja sin pedirlo. */
@Composable
internal fun DialogoPaqueteVoz(estado: EstadoTraduccion) {
    val p = estado.peticionVoz ?: return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { estado.peticionVoz = null },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.voz_descarga_titulo)) },
        text = { Text(stringResource(R.string.voz_descarga_texto, ServicioTraduccion.MIB_VOZ)) },
        confirmButton = {
            TextButton(onClick = {
                estado.esperandoVoz[p.first] = p.second
                pedirDescargaVoz(context, estado.servicio)
                estado.peticionVoz = null
            }) { Text(stringResource(R.string.traduccion_descargar)) }
        },
        dismissButton = {
            TextButton(onClick = { estado.peticionVoz = null }) { Text(stringResource(R.string.traduccion_ahora_no)) }
        },
    )
}
