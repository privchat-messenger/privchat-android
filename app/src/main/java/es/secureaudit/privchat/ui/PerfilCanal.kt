package es.secureaudit.privchat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.CanalPropioUi
import es.secureaudit.privchat.chat.SuscripcionUi

/**
 * O114 (docs/diseno-apariencia.md §19.8): el perfil del canal, propio o
 * suscrito, con la forma del de un contacto. Reúne lo que antes estaba en el ⋮
 * y en el diálogo de detalles; cada fila llama a la MISMA acción de antes (los
 * diálogos siguen en [CanalScreen] y salen encima). Tampoco cambia el cable.
 */
internal class AccionesPerfilCanal(
    val onFoto: (() -> Unit)?,
    val onRenombrar: () -> Unit,
    val onBuscar: () -> Unit,
    /** La invitación (QR y copiar/compartir); null = no hay que repartir (suscrito). */
    val onInvitacion: (() -> Unit)?,
    /** «Publicar» (solo el dueño): vuelve al canal, al campo de publicar. */
    val onPublicar: (() -> Unit)?,
    val onEfimero: (() -> Unit)?,
    val onFondo: () -> Unit,
    val onNota: () -> Unit,
    val onRecortar: (() -> Unit)?,
    val onEtapa: (() -> Unit)?,
    val onEnviarContacto: (() -> Unit)?,
    val onVaciar: (() -> Unit)?,
    val onDenunciar: (() -> Unit)?,
    val onCorte: (() -> Unit)?,
    val onBorrar: () -> Unit,
)

@Composable
internal fun PerfilCanal(
    propio: CanalPropioUi?,
    suscrito: SuscripcionUi?,
    nota: String,
    numPublicaciones: Int,
    acciones: AccionesPerfilCanal,
    onCerrar: () -> Unit,
) {
    val nombre = propio?.nombre ?: suscrito?.nombre ?: return
    val id = propio?.canalId ?: suscrito?.canalId.orEmpty()
    val foto = propio?.foto ?: suscrito?.foto
    val esPropio = propio != null
    val descripcion = (propio?.descripcion ?: suscrito?.descripcion).orEmpty()
    Dialog(
        onDismissRequest = onCerrar,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            IconosDeBarraSegunTema()
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BotonAtras(onCerrar)
                }
                CabeceraConPortada(portada = null, conBanda = false) { lado ->
                    PeerAvatar(id, nombre, size = lado, foto = foto, onClick = acciones.onFoto)
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(12.dp))
                    TextoConLapiz(
                        texto = nombre,
                        estilo = MaterialTheme.typography.headlineSmall,
                        peso = FontWeight.SemiBold,
                        descripcionLapiz = stringResource(if (esPropio) R.string.canal_renombrar else R.string.group_menu_rename),
                        onEditar = acciones.onRenombrar,
                    )
                    Text(
                        stringResource(if (esPropio) R.string.perfil_canal_propio else R.string.perfil_canal_suscrito),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // El nombre firmado, si lo he renombrado aquí: lo que el canal dice de sí.
                    if (suscrito != null && suscrito.nombreOficial != suscrito.nombre && suscrito.nombreOficial.isNotBlank()) {
                        Text(
                            suscrito.nombreOficial,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (descripcion.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(descripcion, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(16.dp))
                }
                FilaBotonesPerfil {
                    BotonPerfil(stringResource(R.string.chat_search), R.drawable.ic_buscar, acciones.onBuscar)
                    acciones.onInvitacion?.let { BotonPerfil(stringResource(R.string.perfil_canal_invitacion), R.drawable.ic_invitacion, it) }
                    acciones.onPublicar?.let { BotonPerfil(stringResource(R.string.canal_publicar), R.drawable.ic_enviar, it) }
                }
                Spacer(Modifier.height(8.dp))

                // Lo que era el diálogo de detalles.
                SeccionPerfil(stringResource(R.string.perfil_detalles)) {
                    Spacer(Modifier.height(4.dp))
                    NotaPerfil(stringResource(R.string.canal_detalles_publicaciones, numPublicaciones), color = MaterialTheme.colorScheme.onSurface)
                    val creadoEn = propio?.creadoEn ?: suscrito?.creadoEn
                    if (creadoEn != null) {
                        NotaPerfil(
                            stringResource(
                                if (esPropio) R.string.canal_detalles_creado else R.string.canal_detalles_suscrito,
                                fechaCanalPerfil(creadoEn),
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    NotaPerfil(stringResource(R.string.canal_detalles_id, id.take(16)))
                    if (suscrito != null) {
                        NotaPerfil(
                            stringResource(R.string.canal_detalles_recibido, formatearBytesPerfil(suscrito.bytesRecibidos)),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (propio != null) {
                        Text(
                            stringResource(R.string.canal_detalles_sondeos, propio.sondeos),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        NotaPerfil(
                            stringResource(R.string.canal_detalles_servido, formatearBytesPerfil(propio.bytesServidos)),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        NotaPerfil(stringResource(R.string.canal_detalles_sondeos_nota))
                    }
                }

                SeccionPerfil(stringResource(R.string.perfil_este_canal)) {
                    acciones.onEfimero?.let {
                        FilaPerfil(
                            stringResource(R.string.chat_ephemeral_menu),
                            detalle = stringResource(textoEfimero(suscrito?.ephemeralTtl)),
                            icono = R.drawable.ic_temporizador,
                            onClick = it,
                        )
                    }
                    FilaPerfil(stringResource(R.string.fondo_menu), icono = R.drawable.ic_fondo, onClick = acciones.onFondo)
                    FilaPerfil(
                        stringResource(R.string.nota_menu),
                        detalle = nota.takeIf { it.isNotBlank() },
                        icono = R.drawable.ic_texto,
                        onClick = acciones.onNota,
                    )
                    acciones.onRecortar?.let { FilaPerfil(stringResource(R.string.canal_recortar), icono = R.drawable.ic_recortar, onClick = it) }
                    acciones.onEtapa?.let { FilaPerfil(stringResource(R.string.canal_etapa), icono = R.drawable.ic_temporizador, onClick = it) }
                    acciones.onEnviarContacto?.let { FilaPerfil(stringResource(R.string.canal_enviar_contacto), icono = R.drawable.ic_reenviar, onClick = it) }
                }

                SeccionPerfil(null) {
                    val rojo = MaterialTheme.colorScheme.error
                    acciones.onVaciar?.let { FilaPerfil(stringResource(R.string.chat_clear), icono = R.drawable.ic_escoba, color = rojo, onClick = it) }
                    acciones.onDenunciar?.let { FilaPerfil(stringResource(R.string.denunciar), icono = R.drawable.ic_aviso, color = rojo, onClick = it) }
                    acciones.onCorte?.let { FilaPerfil(stringResource(R.string.canal_corte), icono = R.drawable.ic_recortar, color = rojo, onClick = it) }
                    FilaPerfil(
                        stringResource(if (esPropio) R.string.canal_borrar else R.string.canal_borrar_suscripcion),
                        icono = R.drawable.ic_borrar,
                        color = rojo,
                        onClick = acciones.onBorrar,
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun fechaCanalPerfil(epochSegundos: Double): String {
    val formato = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault())
    return formato.format(java.util.Date((epochSegundos * 1000).toLong()))
}
