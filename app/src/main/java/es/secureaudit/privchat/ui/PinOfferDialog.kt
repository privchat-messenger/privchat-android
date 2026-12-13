package es.secureaudit.privchat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.R

/**
 * Ofrece poner un PIN la primera vez, con la identidad recien creada.
 *
 * Existe por lo que la auditoria dejo escrito: la clave maestra del Keystore es
 * utilizable con el telefono encendido y la pantalla bloqueada, y **tiene que
 * serlo** — si no, la app no podria recibir mensajes en segundo plano. El PIN
 * es lo unico que cubre ese hueco, asi que dejarlo escondido en los ajustes
 * hacia que la proteccion existiera sobre el papel y no en la practica.
 *
 * Se ofrece, no se impone: quien no lo quiera sigue sin el. Pero se ofrece
 * **al principio**, cuando equivocarse todavia no cuesta nada, y no despues de
 * meses de conversaciones.
 */
@Composable
fun PinOfferDialog(onSetPin: () -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = { Text(stringResource(R.string.pin_offer_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.pin_offer_why),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.pin_offer_what_it_costs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.pin_offer_later_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onSetPin) { Text(stringResource(R.string.pin_offer_set)) } },
        dismissButton = { TextButton(onClick = onLater) { Text(stringResource(R.string.pin_offer_later)) } },
    )
}
