package es.secureaudit.privchat.ui

import es.secureaudit.privchat.ui.theme.colorVerificado
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.sp
import es.secureaudit.privchat.chat.InvitationUi

/**
 * Invitaciones emitidas.
 *
 * Una por persona a propósito. Un único código repartido a todo el mundo
 * parece más cómodo, pero rompe lo único que tiene el receptor para saber
 * quién le escribe: cuando llega el primer mensaje, sin invitación
 * identificable solo se ve un peer_id que no había visto nunca. Con una
 * invitación por persona, la app puede decir "esta es Ana" en el momento en
 * que Ana escribe.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvitationsScreen(
    invitations: List<InvitationUi>,
    qrTextOf: (String) -> String,
    /** Lo que va dentro del codigo, que no es lo mismo que lo que se copia. */
    qrPayloadOf: (String) -> String,
    onCreate: (String) -> Unit,
    onRevoke: (String) -> Unit,
    onDelete: (String) -> Unit,
    onCopy: (label: String, value: String) -> Unit,
    /** Compartir el enlace de una invitación con el selector del sistema (docs/diseno-enlace-invitacion.md §5.1). */
    onShareLink: (String) -> Unit = {},
    /** Hasta qué día (Unix) sirve lo que hoy se crea: lo mismo que la generación de prekeys vigente; 0 si no se sabe. */
    caducidadDia: Int = 0,
    /** Desde la lista vacía (2.22.1): el diálogo de la invitación nueva ya abierto. */
    crearAlAbrir: Boolean = false,
    /**
     * Desde Mi perfil (§19.1): qué hacer con la invitación recién creada —
     * "qr" la enseña con su código, "enlace" abre el selector para compartirla;
     * null, nada (la lista, como siempre).
     */
    trasCrear: String? = null,
    onBack: () -> Unit,
) {
    var creating by remember { mutableStateOf(crearAlAbrir) }
    var showing by remember { mutableStateOf<InvitationUi?>(null) }
    // Las que había antes de crear: la primera que no estaba es la nueva.
    var esperandoNueva by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(invitations, esperandoNueva) {
        val antes = esperandoNueva ?: return@LaunchedEffect
        val nueva = invitations.firstOrNull { it.inviteId !in antes } ?: return@LaunchedEffect
        esperandoNueva = null
        if (trasCrear == "enlace") onShareLink(nueva.inviteId) else showing = nueva
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.invitations_title), fontWeight = FontWeight.SemiBold) },
                navigationIcon = { BotonAtras(onBack) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                text = { Text(stringResource(R.string.invitations_new)) },
                icon = {},
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { innerPadding ->
        if (invitations.isEmpty()) {
            Column(
                Modifier.padding(innerPadding).fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.invitations_empty_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.invitations_empty_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(invitations, key = { it.inviteId }) { invitation ->
                    InvitationRow(invitation) { showing = invitation }
                }
            }
        }
    }

    if (creating) {
        NewInvitationDialog(
            onDismiss = { creating = false },
            onConfirm = { label ->
                creating = false
                if (trasCrear != null) esperandoNueva = invitations.mapTo(HashSet()) { it.inviteId }
                onCreate(label)
            },
        )
    }

    showing?.let { invitation ->
        InvitationDetailDialog(
            invitation = invitation,
            qrText = qrTextOf(invitation.inviteId),
            qrPayload = qrPayloadOf(invitation.inviteId),
            onCopy = onCopy,
            onShareLink = { onShareLink(invitation.inviteId) },
            caducidadDia = caducidadDia,
            onRevoke = {
                showing = null
                onRevoke(invitation.inviteId)
            },
            onDelete = {
                showing = null
                onDelete(invitation.inviteId)
            },
            onDismiss = { showing = null },
        )
    }
}

@Composable
private fun InvitationRow(invitation: InvitationUi, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = invitation.label,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            when {
                // Consumida y revocada no son lo mismo para quien mira: una
                // la gasto la otra persona, la otra la cancelaste tu.
                invitation.revoked -> Chip(stringResource(R.string.invitations_chip_revoked), MaterialTheme.colorScheme.error)
                invitation.useCount > 0 ->
                    Chip(stringResource(R.string.invitations_chip_used_up), MaterialTheme.colorScheme.onSurfaceVariant)
                invitation.useCount == 0 -> Chip(stringResource(R.string.invitations_chip_unused), MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Chip(stringResource(R.string.invitations_chip_in_use), colorVerificado)
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = when {
                invitation.useCount == 0 -> stringResource(R.string.invitations_nobody_used_it)
                invitation.useCount == 1 -> stringResource(
                    R.string.invitations_used_by,
                    invitation.usedByName ?: stringResource(R.string.invitations_someone),
                )
                else -> stringResource(R.string.invitations_used_times, invitation.useCount)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (invitation.useCount > 1) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.invitations_reused_warning),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun NewInvitationDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var label by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.invitations_new)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.invitations_who_for),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.invitations_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(label) }, enabled = label.isNotBlank()) { Text(stringResource(R.string.invitations_create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** El QR de una invitación con copiar, compartir, revocar y borrar; también lo abre «Mi QR» de Mi perfil. */
@Composable
internal fun InvitationDetailDialog(
    invitation: InvitationUi,
    qrText: String,
    qrPayload: String,
    onCopy: (String, String) -> Unit,
    onShareLink: () -> Unit = {},
    caducidadDia: Int = 0,
    onRevoke: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val etiquetaInvitacion = stringResource(R.string.invitations_label)
    AlertDialog(
        onDismissRequest = onDismiss,
        // Sin el ancho por defecto del sistema. El QR de PQXDH son 155 modulos
        // y lo que decide si el otro telefono puede leerlo es que fraccion del
        // fotograma ocupa; el ancho estandar del dialogo lo estrangulaba unos
        // 60 dp, que a esta densidad de modulos se nota. Comprobado en hardware
        // real: con el codigo mas pequeno no lo reconocia.
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 12.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(invitation.label) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val consumida = invitation.useCount > 0
                if (invitation.revoked || consumida) {
                    Text(
                        stringResource(
                            if (invitation.revoked) R.string.invitations_revoked_explanation
                            else R.string.invitations_used_up_explanation,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (invitation.revoked) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        QrCode(qrPayload)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = qrText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { onCopy(etiquetaInvitacion, qrText) }) { Text(stringResource(R.string.invitations_copy_as_text)) }
                        TextButton(onClick = onShareLink) { Text(stringResource(R.string.invitations_share_link)) }
                    }
                    // El enlace (docs/diseno-enlace-invitacion.md §5.1): lo que es
                    // y lo que deja en el camino, dicho antes de compartirlo.
                    Text(
                        if (caducidadDia > 0) {
                            stringResource(R.string.invitations_link_explanation, fechaDeDiaUnix(caducidadDia))
                        } else {
                            stringResource(R.string.invitations_link_explanation_sin_fecha)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    // La direccion .onion va en claro aqui dentro y no se puede
                    // evitar: es justo lo que la invitacion existe para
                    // comunicar. Lo que si se puede es decirlo.
                    Text(
                        stringResource(R.string.invitations_qr_warning),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        },
        confirmButton = {
            if (!invitation.revoked) {
                TextButton(onClick = onRevoke) {
                    Text(stringResource(R.string.invitations_revoke), color = MaterialTheme.colorScheme.error)
                }
            } else {
                TextButton(onClick = onDelete) {
                    Text(stringResource(R.string.invitations_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

/** Un día Unix (días desde 1970) como fecha corta del sistema. */
private fun fechaDeDiaUnix(dia: Int): String =
    java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(dia * 86_400_000L))
