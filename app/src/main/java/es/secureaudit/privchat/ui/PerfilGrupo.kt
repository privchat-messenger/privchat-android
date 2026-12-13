package es.secureaudit.privchat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.GrupoUi
import es.secureaudit.privchat.chat.MiembroGrupoUi

/**
 * O113 (docs/diseno-apariencia.md §19.7): el perfil del grupo, con la forma del
 * de un contacto (§18.2). Se abre tocando la cabecera del chat del grupo o con
 * «Ver el grupo» del ⋮, y reúne lo que antes estaba en el ⋮ y en el diálogo de
 * miembros. Como [PerfilContacto], no tiene lógica propia: cada fila llama a la
 * MISMA acción que antes lanzaba el menú (los diálogos siguen en
 * [GrupoChatScreen] y salen encima). Nada cambia en el cable.
 *
 * Una acción null no se pinta: quién puede qué (admin, moderador, grupo activo
 * o no) lo decide quien construye las acciones, igual que antes el menú.
 */
internal class AccionesPerfilGrupo(
    /** Tocar la foto: verla (y el admin, cambiarla o quitarla); null = nada. */
    val onFoto: (() -> Unit)?,
    val onRenombrar: () -> Unit,
    val onBuscar: () -> Unit,
    /** Añadir (el admin) o proponer (un moderador); null = no puede. */
    val onAnadir: (() -> Unit)?,
    val onEncuesta: (() -> Unit)?,
    val onEfimero: () -> Unit,
    val onFondo: () -> Unit,
    val onNota: () -> Unit,
    /** «Voz distorsionada» de este grupo (encendida, alternar); null = no se ofrece. */
    val voz: Pair<Boolean, () -> Unit>? = null,
    /** «Llamadas en este grupo» (docs/diseno-llamadas-grupo-y-directos.md §14.1): (activadas, alternar); null = no se ofrece. */
    val llamadas: Pair<Boolean, () -> Unit>? = null,
    val onPermisos: (() -> Unit)?,
    val onVaciar: () -> Unit,
    val onDenunciar: () -> Unit,
    val onSalir: (() -> Unit)?,
    val onBorrar: (() -> Unit)?,
    // Lo que hacía el diálogo de miembros (1.19.0).
    val onAbrirMiembro: ((String) -> Unit)?,
    val esContacto: (String) -> Boolean,
    val onExpulsar: (MiembroGrupoUi) -> Unit,
    val onSoloLectura: (String, Boolean) -> Unit,
    val onModerador: (String, Boolean) -> Unit,
    val onPedirSoloLectura: (String, Boolean) -> Unit,
)

/** Yo primero, el admin después, luego los moderadores y el resto en su orden (§19.7). */
internal fun ordenMiembros(miembros: List<MiembroGrupoUi>): List<MiembroGrupoUi> =
    miembros.filter { it.estado != "salido" }.sortedBy {
        when {
            it.nombre == null -> 0
            it.esAdmin -> 1
            it.moderador -> 2
            else -> 3
        }
    }

@Composable
internal fun PerfilGrupo(
    grupo: GrupoUi,
    nota: String,
    acciones: AccionesPerfilGrupo,
    onCerrar: () -> Unit,
) {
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
                    PeerAvatar(grupo.groupId, grupo.nombre, size = lado, foto = grupo.foto, onClick = acciones.onFoto)
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(12.dp))
                    TextoConLapiz(
                        texto = grupo.nombre,
                        estilo = MaterialTheme.typography.headlineSmall,
                        peso = FontWeight.SemiBold,
                        descripcionLapiz = stringResource(R.string.group_menu_rename),
                        onEditar = acciones.onRenombrar,
                    )
                    Text(
                        stringResource(R.string.perfil_grupo_subtitulo, grupo.miembrosActivos),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (grupo.soyAdmin) {
                        Text(
                            stringResource(R.string.perfil_grupo_admin),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
                FilaBotonesPerfil {
                    BotonPerfil(stringResource(R.string.chat_search), R.drawable.ic_buscar, acciones.onBuscar)
                    acciones.onAnadir?.let {
                        BotonPerfil(
                            stringResource(if (grupo.soyAdmin) R.string.perfil_grupo_anadir else R.string.perfil_grupo_proponer),
                            R.drawable.ic_anadir_persona,
                            it,
                        )
                    }
                    acciones.onEncuesta?.let { BotonPerfil(stringResource(R.string.perfil_grupo_encuesta), R.drawable.ic_seleccion, it) }
                }
                Spacer(Modifier.height(8.dp))

                val miembros = ordenMiembros(grupo.miembros)
                SeccionPerfil(stringResource(R.string.perfil_miembros, miembros.size)) {
                    miembros.forEach { FilaMiembro(grupo, it, acciones) }
                    if (grupo.soyAdmin && grupo.miembrosActivos > 1) {
                        Spacer(Modifier.height(4.dp))
                        NotaPerfil(stringResource(R.string.moderador_ayuda))
                    }
                    // El coste del abanico, medido de verdad (lote 2).
                    if (grupo.bytesEnviados > 0) {
                        NotaPerfil(stringResource(R.string.group_bytes_enviados, formatearBytesPerfil(grupo.bytesEnviados)))
                    }
                }

                SeccionPerfil(stringResource(R.string.perfil_este_grupo)) {
                    FilaPerfil(
                        stringResource(R.string.chat_ephemeral_menu),
                        detalle = stringResource(textoEfimero(grupo.ephemeralTtl)),
                        icono = R.drawable.ic_temporizador,
                        onClick = acciones.onEfimero,
                    )
                    FilaPerfil(stringResource(R.string.fondo_menu), icono = R.drawable.ic_fondo, onClick = acciones.onFondo)
                    FilaPerfil(
                        stringResource(R.string.nota_menu),
                        detalle = nota.takeIf { it.isNotBlank() },
                        icono = R.drawable.ic_texto,
                        onClick = acciones.onNota,
                    )
                    acciones.voz?.let { (encendida, alternar) ->
                        FilaInterruptorPerfil(stringResource(R.string.voz_distorsion_menu), R.drawable.ic_microfono_distorsion, encendida, alternar)
                    }
                    // Las llamadas de grupo: local, cada miembro en el suyo; encenderlo pasa antes por el aviso de riesgos.
                    acciones.llamadas?.let { (activadas, alternar) ->
                        FilaInterruptorPerfil(stringResource(R.string.sala_ajuste), R.drawable.ic_telefono, activadas, alternar)
                        NotaPerfil(stringResource(R.string.sala_ajuste_desc))
                    }
                    acciones.onPermisos?.let {
                        FilaPerfil(stringResource(R.string.grupo_permisos_menu), icono = R.drawable.ic_escudo, onClick = it)
                    }
                }

                SeccionPerfil(null) {
                    val rojo = MaterialTheme.colorScheme.error
                    FilaPerfil(stringResource(R.string.chat_clear), icono = R.drawable.ic_escoba, color = rojo, onClick = acciones.onVaciar)
                    FilaPerfil(stringResource(R.string.denunciar), icono = R.drawable.ic_aviso, color = rojo, onClick = acciones.onDenunciar)
                    acciones.onSalir?.let { FilaPerfil(stringResource(R.string.group_menu_leave), icono = R.drawable.ic_salir, color = rojo, onClick = it) }
                    acciones.onBorrar?.let { FilaPerfil(stringResource(R.string.group_menu_delete), icono = R.drawable.ic_borrar, color = rojo, onClick = it) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** El texto de la duración de los mensajes temporales, el mismo del perfil del contacto. */
internal fun textoEfimero(ttl: Int?): Int = when (ttl) {
    null -> R.string.ephemeral_off
    60 * 60 -> R.string.ephemeral_1h
    24 * 60 * 60 -> R.string.ephemeral_24h
    else -> R.string.ephemeral_7d
}

internal fun formatearBytesPerfil(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> "%.1f KB".format(n / 1024.0)
    else -> "%.1f MB".format(n / (1024.0 * 1024.0))
}

/**
 * Un miembro: foto, nombre y chapas arriba, y debajo lo que el admin (o un
 * moderador) puede hacer con él — lo mismo que el diálogo de miembros de antes.
 * Tocarlo abre su perfil si es contacto mío.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilaMiembro(grupo: GrupoUi, miembro: MiembroGrupoUi, acciones: AccionesPerfilGrupo) {
    val nombre = miembro.nombre ?: stringResource(R.string.group_you)
    val abrir = acciones.onAbrirMiembro?.takeIf { miembro.nombre != null && acciones.esContacto(miembro.peerId) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (abrir != null) Modifier.clickable { abrir(miembro.peerId) } else Modifier)
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PeerAvatar(miembro.peerId, nombre, size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
            Text(
                nombre,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (miembro.esAdmin) Chip(stringResource(R.string.group_admin_chip), MaterialTheme.colorScheme.primary)
                // En un grupo caducado nada de esto esta en curso (2.0.1).
                if (!grupo.caducado && miembro.estado == "invitado") {
                    Chip(stringResource(R.string.group_member_pending_chip), MaterialTheme.colorScheme.secondary)
                }
                // La presentacion entre este par sigue en curso.
                if (!grupo.caducado && miembro.estado == "activo" && !miembro.tieneSesion && miembro.nombre != null) {
                    Chip(stringResource(R.string.group_member_nosession_chip), MaterialTheme.colorScheme.tertiary)
                }
                if (miembro.soloLectura) Chip(stringResource(R.string.chip_solo_lectura), MaterialTheme.colorScheme.secondary)
                if (miembro.moderador) Chip(stringResource(R.string.chip_moderador), MaterialTheme.colorScheme.primary)
                if (!grupo.caducado && miembro.peticionPendiente != null) {
                    Chip(stringResource(R.string.chip_pedido_admin), MaterialTheme.colorScheme.tertiary)
                }
                if (!grupo.caducado && miembro.propuesto) Chip(stringResource(R.string.chip_propuesto), MaterialTheme.colorScheme.tertiary)
            }
            }
        }
        if (!grupo.caducado && grupo.soyAdmin && !miembro.esAdmin && miembro.nombre != null) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (miembro.estado == "activo" && !miembro.moderador) {
                    TextButton(onClick = { acciones.onSoloLectura(miembro.peerId, !miembro.soloLectura) }) {
                        Text(stringResource(if (miembro.soloLectura) R.string.rol_puede_escribir else R.string.rol_solo_lectura))
                    }
                }
                if (miembro.estado == "activo") {
                    TextButton(onClick = { acciones.onModerador(miembro.peerId, !miembro.moderador) }) {
                        Text(stringResource(if (miembro.moderador) R.string.rol_quitar_moderador else R.string.rol_hacer_moderador))
                    }
                }
                TextButton(onClick = { acciones.onExpulsar(miembro) }) {
                    Text(stringResource(R.string.group_expel), color = MaterialTheme.colorScheme.error)
                }
            }
        } else if (!grupo.caducado && grupo.soyModerador && grupo.estado == "activo" && !miembro.esAdmin && !miembro.moderador &&
            miembro.nombre != null && miembro.estado == "activo"
        ) {
            // Un moderador pide al admin; sobre el admin y otros moderadores no hay botones (1.19.0).
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { acciones.onPedirSoloLectura(miembro.peerId, !miembro.soloLectura) }) {
                    Text(stringResource(if (miembro.soloLectura) R.string.rol_puede_escribir else R.string.rol_solo_lectura))
                }
                TextButton(onClick = { acciones.onExpulsar(miembro) }) {
                    Text(stringResource(R.string.group_expel), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
