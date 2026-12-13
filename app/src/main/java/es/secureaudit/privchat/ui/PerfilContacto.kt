package es.secureaudit.privchat.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import es.secureaudit.privchat.Fotos
import es.secureaudit.privchat.Multimedia
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.AttachmentUi
import es.secureaudit.privchat.chat.ContactUi
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.ui.theme.colorVerificado

/**
 * O102 (diseño de Apariencia §18.2, aprobado el 15-11): el perfil del contacto,
 * como en WhatsApp y Telegram. Se abre tocando la cabecera del chat (o «Ver
 * perfil» en el ⋮) y recoge lo que antes estaba en un menú de 19 entradas y en
 * la franja de procedencia del chat.
 *
 * No tiene lógica propia: cada fila llama a la MISMA acción que antes lanzaba
 * el menú (los diálogos siguen viviendo en [ChatScreen] y se abren encima). Va
 * en un diálogo a pantalla completa por eso mismo: lo que abre una fila (fondo,
 * nota, bloquear, multimedia, la foto…) sale por encima y, al cerrarlo, se
 * vuelve aquí. Lo que lleva a otra pantalla (verificar, en persona, llamar…)
 * cierra antes el perfil.
 *
 * Una fila null no se pinta: las condiciones (Mis notas, contacto caducado, sin
 * sesión, sin PIN de pánico) las decide quien construye las acciones, igual
 * que antes decidía qué entradas salían en el menú.
 */
internal class AccionesPerfil(
    val onVerFoto: (() -> Unit)?,
    val onRenombrar: () -> Unit,
    val onLlamar: (() -> Unit)?,
    val onVideo: (() -> Unit)?,
    val onBuscar: () -> Unit,
    val onMultimedia: () -> Unit,
    val onVerImagen: (AttachmentUi) -> Unit,
    val onVerificar: (() -> Unit)?,
    val onArreglar: (() -> Unit)?,
    val arreglando: Boolean,
    val resultadoArreglar: String?,
    val onEfimero: () -> Unit,
    val onFondo: () -> Unit,
    val onNota: () -> Unit,
    /** (encendido, alternar), o null si no se ofrece. */
    val panico: Pair<Boolean, () -> Unit>?,
    val voz: Pair<Boolean, () -> Unit>?,
    val llamadas: Pair<Boolean, () -> Unit>?,
    val onEnPersona: (() -> Unit)?,
    val onMallaPropia: (() -> Unit)?,
    val onCrearPaquete: (() -> Unit)?,
    val onImportarPaquete: (() -> Unit)?,
    val onVaciar: () -> Unit,
    val onBloquear: () -> Unit,
    val onDenunciar: () -> Unit,
    val onBorrar: () -> Unit,
)

/** De dónde salió este contacto, o null (lo que era la franja bajo la cabecera del chat). */
@Composable
internal fun textoProcedencia(contact: ContactUi): String? = when {
    // La procedencia de un presentado va PRIMERO: decir «le añadiste tú, con
    // su invitación» a los dos lados de un par que presentó el admin de un
    // grupo era mentir dos veces.
    contact.viaGrupo != null -> stringResource(R.string.chat_via_group, contact.viaGrupo!!)
    contact.viaInvitation != null -> stringResource(R.string.chat_came_with_invitation, contact.viaInvitation!!)
    contact.usedTheirInvitation -> stringResource(R.string.chat_you_added_them)
    else -> null
}

@Composable
internal fun PerfilContacto(
    contact: ContactUi,
    mensajes: List<MessageUi>,
    nota: String,
    cache: CacheMiniaturas,
    cargarAdjunto: suspend (String) -> ByteArray?,
    acciones: AccionesPerfil,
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
                Cabeza(contact, acciones)
                Spacer(Modifier.height(8.dp))
                Multimedia(mensajes, cache, cargarAdjunto, acciones)
                SeccionPerfil(stringResource(R.string.perfil_seguridad)) {
                    val nivel = nivelConfianza(contact)
                    FilaPerfil(
                        titulo = stringResource(nivel.etiqueta),
                        detalle = stringResource(nivel.explicacion),
                        icono = R.drawable.ic_escudo,
                        color = if (contact.verified) colorVerificado else null,
                        onClick = acciones.onVerificar,
                    )
                    if (!contact.verified) acciones.onVerificar?.let {
                        FilaPerfil(stringResource(R.string.chat_verify_in_person), icono = R.drawable.ic_verificar, onClick = it)
                    }
                    acciones.onArreglar?.let { arreglar ->
                        FilaPerfil(
                            titulo = stringResource(if (acciones.arreglando) R.string.curacion_arreglando else R.string.curacion_menu),
                            detalle = acciones.resultadoArreglar,
                            icono = R.drawable.ic_candado,
                            onClick = if (acciones.arreglando) null else arreglar,
                        )
                    }
                }
                textoProcedencia(contact)?.let { procedencia ->
                    SeccionPerfil(stringResource(R.string.perfil_como)) { FilaPerfil(procedencia) }
                }
                if (contact.grupos.isNotEmpty()) {
                    SeccionPerfil(stringResource(R.string.perfil_grupos, contact.grupos.size)) {
                        contact.grupos.forEach { FilaPerfil(it, icono = R.drawable.ic_grupo) }
                    }
                }
                SeccionPerfil(stringResource(R.string.perfil_este_chat)) {
                    FilaPerfil(
                        stringResource(R.string.chat_ephemeral_menu),
                        detalle = stringResource(
                            when (contact.ephemeralTtl) {
                                null -> R.string.ephemeral_off
                                60 * 60 -> R.string.ephemeral_1h
                                24 * 60 * 60 -> R.string.ephemeral_24h
                                else -> R.string.ephemeral_7d
                            },
                        ),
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
                    acciones.panico?.let { (encendido, alternar) ->
                        FilaInterruptorPerfil(stringResource(R.string.panico_contacto_menu), R.drawable.ic_aviso, encendido, alternar)
                    }
                    acciones.voz?.let { (encendido, alternar) ->
                        FilaInterruptorPerfil(stringResource(R.string.voz_distorsion_menu), R.drawable.ic_microfono_distorsion, encendido, alternar)
                    }
                    acciones.llamadas?.let { (encendidas, alternar) ->
                        FilaInterruptorPerfil(stringResource(R.string.perfil_llamadas), R.drawable.ic_telefono, encendidas, alternar)
                    }
                }
                if (acciones.onEnPersona != null || acciones.onMallaPropia != null || acciones.onCrearPaquete != null) {
                    SeccionPerfil(stringResource(R.string.perfil_sin_internet)) {
                        acciones.onEnPersona?.let { FilaPerfil(stringResource(R.string.en_persona_menu), icono = R.drawable.ic_en_persona, onClick = it) }
                        acciones.onMallaPropia?.let { FilaPerfil(stringResource(R.string.malla_propia_menu), icono = R.drawable.ic_red, onClick = it) }
                        acciones.onCrearPaquete?.let { FilaPerfil(stringResource(R.string.paquete_menu_crear), icono = R.drawable.ic_paquete, onClick = it) }
                        acciones.onImportarPaquete?.let { FilaPerfil(stringResource(R.string.paquete_menu_importar), icono = R.drawable.ic_paquete, onClick = it) }
                    }
                }
                SeccionPerfil(null) {
                    val rojo = MaterialTheme.colorScheme.error
                    FilaPerfil(stringResource(R.string.chat_clear), icono = R.drawable.ic_escoba, color = rojo, onClick = acciones.onVaciar)
                    FilaPerfil(
                        if (contact.bloqueado) stringResource(R.string.desbloquear) else stringResource(R.string.perfil_bloquear, contact.name),
                        icono = R.drawable.ic_candado,
                        color = if (contact.bloqueado) null else rojo,
                        onClick = acciones.onBloquear,
                    )
                    FilaPerfil(stringResource(R.string.perfil_denunciar, contact.name), icono = R.drawable.ic_aviso, color = rojo, onClick = acciones.onDenunciar)
                    FilaPerfil(stringResource(R.string.chat_delete_contact), icono = R.drawable.ic_borrar, color = rojo, onClick = acciones.onBorrar)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * Foto grande (sobre su portada, §19.3, si la ha mandado), nombre con su lápiz,
 * su frase (§19.2), la confianza y los tres botones.
 */
@Composable
private fun Cabeza(contact: ContactUi, acciones: AccionesPerfil) {
    CabeceraConPortada(portada = contact.portada, conBanda = false) { lado ->
        PeerAvatar(contact.peerId, contact.name, size = lado, foto = contact.foto, onClick = acciones.onVerFoto)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(12.dp))
        TextoConLapiz(
            texto = contact.name,
            estilo = MaterialTheme.typography.headlineSmall,
            peso = FontWeight.SemiBold,
            descripcionLapiz = stringResource(R.string.chat_rename),
            onEditar = acciones.onRenombrar,
        )
        // Su frase: la dice él y nadie la comprueba; sin enlaces activos y sin «~» (§19.2).
        contact.estado?.takeIf { it.isNotBlank() }?.let { frase ->
            Text(
                frase,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (contact.verified) {
                IconoDecorativo(R.drawable.ic_escudo, tam = 14.dp, tinte = colorVerificado)
                Spacer(Modifier.width(4.dp))
            }
            Text(
                stringResource(nivelConfianza(contact).etiqueta),
                style = MaterialTheme.typography.bodyMedium,
                color = if (contact.verified) colorVerificado else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
    FilaBotonesPerfil {
        acciones.onLlamar?.let { BotonPerfil(stringResource(R.string.llamada_boton), R.drawable.ic_telefono, it) }
        acciones.onVideo?.let { BotonPerfil(stringResource(R.string.perfil_video), R.drawable.ic_video, it) }
        BotonPerfil(stringResource(R.string.chat_search), R.drawable.ic_buscar, acciones.onBuscar)
    }
}

/** «Fotos, vídeos y archivos»: cuántos y las últimas fotos; tocar abre Multimedia. */
@Composable
private fun Multimedia(
    mensajes: List<MessageUi>,
    cache: CacheMiniaturas,
    cargarAdjunto: suspend (String) -> ByteArray?,
    acciones: AccionesPerfil,
) {
    // Lo mismo que cuenta la galería del chat: sin un solo uso ni lo que está llegando.
    val adjuntos = remember(mensajes) { mensajes.mapNotNull { it.attachment }.filter { !it.unaVez && !it.enCurso } }
    val fotos = remember(adjuntos) {
        adjuntos.filter { Multimedia.esImagen(it.name) && it.enApp() && !es.secureaudit.p2pmsg.comun.ImagenAnimada.esPegatina(it.name) }.takeLast(8).asReversed()
    }
    SeccionPerfil(null) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = acciones.onMultimedia).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.perfil_multimedia), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                adjuntos.size.toString() + "  ›",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (fotos.isEmpty()) {
            Text(
                stringResource(R.string.perfil_nada_compartido),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                fotos.forEach { adj -> MiniaturaCuadrada(adj, cache, cargarAdjunto) { acciones.onVerImagen(adj) } }
            }
        }
    }
}

/** Una foto recortada en cuadrado para la tira del perfil (descifrada en memoria, como en la burbuja). */
@Composable
private fun MiniaturaCuadrada(adj: AttachmentUi, cache: CacheMiniaturas, cargar: suspend (String) -> ByteArray?, onClick: () -> Unit) {
    val bitmap by produceState<Bitmap?>(cache.get(adj.id), adj.id) {
        if (value == null) {
            value = cargar(adj.id)?.let { Fotos.decodificar(it, Fotos.LADO_MINIATURA, paraMiniatura = true) }
        }
    }
    Box(
        Modifier
            .size(76.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
    ) {
        bitmap?.let {
            Image(it.asImageBitmap(), contentDescription = adj.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * O103 (15-11): la tira de las fotos que se van a enviar, cada una con su «×»
 * para quitarla antes de enviar. Con una sola foto el diálogo la enseña grande,
 * como siempre.
 */
@Composable
internal fun TiraFotosPendientes(fotos: List<es.secureaudit.privchat.Attachments.Picked>, onQuitar: (Int) -> Unit) {
    val quitar = stringResource(R.string.foto_quitar)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        fotos.forEachIndexed { i, foto ->
            val bitmap = remember(foto) { Fotos.decodificar(foto.content, Fotos.LADO_MINIATURA, paraMiniatura = true) }
            Box(
                Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                bitmap?.let {
                    Image(it.asImageBitmap(), contentDescription = foto.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(28.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f))
                        .clickable(onClickLabel = quitar) { onQuitar(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    IconoUi(R.drawable.ic_cerrar, quitar, tam = 16.dp, tinte = Color.White)
                }
            }
        }
    }
}
