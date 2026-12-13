package es.secureaudit.privchat.ui

import android.content.Context
import android.content.Intent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import es.secureaudit.p2pmsg.protocol.Invitation
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.EnlaceEntrante

/**
 * El enlace de invitación recibido (docs/diseno-enlace-invitacion.md §3.2):
 * se convierte a la misma compacta pegable del QR y entra por el diálogo de
 * añadir de siempre, con la huella a la vista; lo que no sea nuestro enlace se
 * dice y se descarta. Vive fuera de `ReadyApp` porque esa función roza el
 * tamaño máximo de un método.
 */
@Composable
fun AtenderEnlaceEntrante(snackbarHostState: SnackbarHostState, alTenerCompacta: (String) -> Unit) {
    val context = LocalContext.current
    val res = LocalResources.current
    val enlace by EnlaceEntrante.url.collectAsState()
    LaunchedEffect(enlace) {
        val url = enlace ?: return@LaunchedEffect
        EnlaceEntrante.url.value = null
        val compacta = Invitation.deEnlace(url)
        if (compacta == null) {
            snackbarHostState.showSnackbar(res.getString(R.string.enlace_no_valido))
        } else {
            alTenerCompacta(compacta)
        }
    }
}

/**
 * El idioma con el que se ve la app ahora mismo (el elegido por app en los
 * ajustes del sistema si lo hay; si no, el del sistema): es el que lleva el
 * enlace de invitación, para que quien lo abra sin la app vea la página de la
 * web en el idioma de quien se lo mandó. Si no es uno de los cuatro, inglés.
 */
fun idiomaDeLaApp(context: Context): String =
    context.resources.configuration.locales[0]?.language.orEmpty()

/** El selector del sistema con una frase y el enlace (§5.1); nada más viaja. */
fun compartirEnlace(context: Context, enlace: String) {
    val envio = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, context.getString(R.string.invitations_link_share_text, enlace))
    }
    context.startActivity(Intent.createChooser(envio, context.getString(R.string.invitations_share_link)))
}
