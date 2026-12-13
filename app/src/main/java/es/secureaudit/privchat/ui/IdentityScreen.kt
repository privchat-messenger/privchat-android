package es.secureaudit.privchat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.secureaudit.privchat.R

/**
 * Mi perfil (O109, docs/diseno-apariencia.md §19.1; hasta la 2.29 «Mi
 * identidad»): quién eres en PrivChat, con la forma del perfil de un contacto
 * (§18.2) — portada y foto grande arriba, nombre y frase con su lápiz, «Así te
 * ven tus contactos», los botones Mi QR · Compartir enlace · Mis historias y
 * todo lo demás en tarjetas.
 *
 * Lo que había en «Mi identidad» sigue aquí, reubicado: el peer y la huella
 * (Identidad), lo que hizo la migración a 2.0, las invitaciones, mudarse de
 * teléfono con el aviso de las dos exportaciones, la copia de seguridad y el
 * borrado total. Los textos que iban sueltos (de la foto y del nombre) pasan a
 * los diálogos de editar, donde se leen cuando hacen falta.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdentityScreen(
    peerId: String,
    fingerprint: String,
    justCreated: Boolean,
    /** Lo que hizo la migracion a 2.0, mientras convenga decirlo; null si nada. */
    migracion2: String? = null,
    onOpenInvitations: () -> Unit,
    onCopy: (label: String, value: String) -> Unit,
    onFactoryReset: () -> Unit,
    // Mudarse de telefono (1.23.0, docs/diseno-mudanza-identidad.md).
    /** true si hay PIN: sin el no se exporta, y esa es la puerta. */
    hayPin: Boolean = false,
    /** Fecha legible de la ultima exportacion, o null. */
    exportadaEn: String? = null,
    onExportarMudanza: () -> Unit = {},
    onPonerPin: () -> Unit = {},
    onOlvidarExportacion: () -> Unit = {},
    /** Mi foto de perfil (1.13.0) y sus tres gestos; null = sin foto. */
    miFoto: ByteArray? = null,
    onFotoGaleria: () -> Unit = {},
    onFotoCamara: () -> Unit = {},
    onQuitarFoto: () -> Unit = {},
    /** Historias (2.9.0): la pantalla de las mias. */
    onMisHistorias: () -> Unit = {},
    /** 2.15 (docs/diseno-grupos-200.md §7): mi nombre visible, y guardarlo (vacio = quitarlo). */
    miNombre: String? = null,
    onPonerNombre: (String) -> Unit = {},
    /** 2.30 (§19.2 y §19.3): mi frase de estado y mi portada (un fondo de chat); null = quitar. */
    miEstado: String? = null,
    onPonerEstado: (String?) -> Unit = {},
    miPortada: String? = null,
    onPonerPortada: (String?) -> Unit = {},
    /** «Mi QR» y «Compartir enlace»: una invitación sin preguntar a quién, enseñada como QR o compartida como enlace. */
    onMiQr: () -> Unit = onOpenInvitations,
    onCompartirEnlace: () -> Unit = onOpenInvitations,
    /** Invitaciones vigentes que nadie ha usado aún (el «2 sin usar» de la fila). */
    invitacionesSinUsar: Int = 0,
    onBack: () -> Unit,
    /** La copia de seguridad periodica (docs/diseno-copia-periodica.md §8); null = sin tarjeta. */
    copia: AccionesCopia? = null,
) {
    var confirmingReset by remember { mutableStateOf(false) }
    var opcionesFoto by remember { mutableStateOf(false) }
    var viendoFoto by remember { mutableStateOf(false) }
    var editandoNombre by remember { mutableStateOf(false) }
    var editandoFrase by remember { mutableStateOf(false) }
    var eligiendoPortada by remember { mutableStateOf(false) }
    val etiquetaPeerId = stringResource(R.string.identity_peer_id)
    val yo = stringResource(R.string.identity_me)
    val nombreMostrado = miNombre?.takeIf { it.isNotBlank() } ?: yo

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.identity_title), fontWeight = FontWeight.SemiBold) },
                navigationIcon = { BotonAtras(onBack) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            // Cabecera: portada (§19.3) con la foto montada en su borde; tocar
            // la foto la enseña, la cambia o la quita (sustituye a «Poner foto»).
            CabeceraConPortada(portada = miPortada, conBanda = true, onPortada = { eligiendoPortada = true }) { lado ->
                PeerAvatar(peerId, nombreMostrado, size = lado, foto = miFoto, onClick = { opcionesFoto = true })
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(8.dp))
                TextoConLapiz(
                    texto = nombreMostrado,
                    estilo = MaterialTheme.typography.headlineSmall,
                    peso = FontWeight.SemiBold,
                    descripcionLapiz = stringResource(R.string.perfil_nombre_titulo),
                    onEditar = { editandoNombre = true },
                )
                TextoConLapiz(
                    texto = miEstado?.takeIf { it.isNotBlank() } ?: stringResource(R.string.perfil_frase_vacia),
                    estilo = MaterialTheme.typography.bodyMedium,
                    color = if (miEstado.isNullOrBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    descripcionLapiz = stringResource(R.string.perfil_frase_titulo),
                    onEditar = { editandoFrase = true },
                )
                Text(
                    stringResource(R.string.perfil_asi_te_ven),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
            }
            FilaBotonesPerfil {
                BotonPerfil(stringResource(R.string.perfil_mi_qr), R.drawable.ic_escanear, onMiQr)
                BotonPerfil(stringResource(R.string.perfil_compartir_enlace), R.drawable.ic_compartir, onCompartirEnlace)
                BotonPerfil(stringResource(R.string.historias_mias), R.drawable.ic_video, onMisHistorias)
            }
            Spacer(Modifier.height(8.dp))

            // El ID de peer y la huella, cada uno en su tarjeta con su icono,
            // como estaban en «Mi identidad» (el usuario, 17-11: «antes estaba mejor»).
            SeccionPerfil(etiquetaPeerId, R.drawable.ic_identidad) {
                // 32 caracteres hex: a este tamaño entran en una sola línea.
                Mono(peerId)
                TextButton(onClick = { onCopy(etiquetaPeerId, peerId) }) { Text(stringResource(R.string.identity_copy_id)) }
            }
            SeccionPerfil(stringResource(R.string.identity_fingerprint), R.drawable.ic_verificar) {
                Text(
                    text = fingerprint,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(6.dp))
                NotaPerfil(stringResource(R.string.identity_fingerprint_explanation))
                if (migracion2 != null) {
                    NotaPerfil(stringResource(R.string.identity_huella_nueva), color = MaterialTheme.colorScheme.primary)
                }
                NotaPerfil(
                    stringResource(if (justCreated) R.string.identity_just_created else R.string.identity_existing),
                )
            }

            // Lo que hizo la migracion a 2.0 (docs/diseno-firmas-postcuanticas.md
            // §7.2): cuantos contactos recibieron la despedida y que los canales
            // propios tienen invitacion nueva que repartir.
            if (migracion2 != null) {
                SeccionPerfil(stringResource(R.string.migracion2_card_titulo), R.drawable.ic_escudo) {
                    NotaPerfil(migracion2)
                }
            }

            SeccionPerfil(stringResource(R.string.identity_invitations), R.drawable.ic_invitacion) {
                NotaPerfil(stringResource(R.string.identity_invitations_explanation))
                FilaPerfil(
                    stringResource(R.string.identity_see_invitations),
                    icono = R.drawable.ic_invitacion,
                    detalle = if (invitacionesSinUsar > 0) stringResource(R.string.perfil_sin_usar, invitacionesSinUsar) else null,
                    final = "›",
                    onClick = onOpenInvitations,
                )
            }

            // Mudarse de telefono (1.23.0): informacion que hay que tener ANTES
            // de necesitarla; cuando alguien cambia de movil ya no hay pantalla
            // que enseñarle.
            SeccionPerfil(stringResource(R.string.mudanza_titulo), R.drawable.ic_movil) {
                NotaPerfil(stringResource(R.string.mudanza_body))
                if (hayPin) {
                    FilaPerfil(stringResource(R.string.mudanza_exportar), icono = R.drawable.ic_movil, final = "›", onClick = onExportarMudanza)
                } else {
                    // El PIN no es burocracia: es lo que impide que esto sea
                    // una puerta nueva para quien coja el movil desbloqueado.
                    NotaPerfil(stringResource(R.string.mudanza_necesita_pin))
                    FilaPerfil(stringResource(R.string.mudanza_poner_pin), icono = R.drawable.ic_candado, final = "›", onClick = onPonerPin)
                }
            }

            if (exportadaEn != null) {
                SeccionPerfil(null) {
                    Text(
                        text = stringResource(R.string.mudanza_aviso_dos_titulo),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    )
                    NotaPerfil(stringResource(R.string.mudanza_aviso_dos, exportadaEn))
                    TextButton(onClick = onOlvidarExportacion) {
                        Text(stringResource(R.string.mudanza_aviso_dos_ok))
                    }
                }
            }

            // La copia de seguridad periodica (docs/diseno-copia-periodica.md §8).
            if (copia != null) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 5.dp)) {
                    TarjetaCopia(copia, hayPin = hayPin, onPonerPin = onPonerPin, icono = R.drawable.ic_guardar)
                }
            }

            // Aparte, en rojo: lo único que destruye la identidad.
            SeccionPerfil(null) {
                FilaPerfil(
                    stringResource(R.string.identity_wipe),
                    icono = R.drawable.ic_borrar,
                    color = MaterialTheme.colorScheme.error,
                    onClick = { confirmingReset = true },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (viendoFoto) {
        miFoto?.let { VisorFotoPerfil(it, nombreMostrado) { viendoFoto = false } }
    }

    if (opcionesFoto) {
        FotoOrigenDialog(
            titulo = stringResource(R.string.perfil_foto_titulo),
            tieneFoto = miFoto != null,
            onGaleria = onFotoGaleria,
            onCamara = onFotoCamara,
            onQuitar = onQuitarFoto,
            onDismiss = { opcionesFoto = false },
            onVer = miFoto?.let { { viendoFoto = true } },
            explicacion = stringResource(R.string.perfil_foto_pie),
        )
    }

    if (editandoNombre) {
        NombreVisibleDialog(miNombre, onGuardar = onPonerNombre, onDismiss = { editandoNombre = false })
    }
    if (editandoFrase) {
        FraseEstadoDialog(miEstado, onGuardar = onPonerEstado, onDismiss = { editandoFrase = false })
    }
    if (eligiendoPortada) {
        PortadaDialog(miPortada, onGuardar = onPonerPortada, onDismiss = { eligiendoPortada = false })
    }

    if (confirmingReset) {
        AlertDialog(
            onDismissRequest = { confirmingReset = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.identity_wipe_title)) },
            text = {
                Text(
                    stringResource(R.string.identity_wipe_explanation),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmingReset = false
                    onFactoryReset()
                }) { Text(stringResource(R.string.identity_wipe_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmingReset = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
