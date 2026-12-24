package es.secureaudit.privchat

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.disfraz.Disfraz
import es.secureaudit.privchat.ui.theme.PrivChatTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **Guardar desde otras apps** (fase 2 de docs/diseno-diario-notas.md, §5).
 *
 * Lo que otra app comparte («Compartir → PrivChat») se guarda en «Mis notas»
 * y en ningún otro sitio: no se elige contacto, nada sale por el cable.
 *
 * - **Apagado de fábrica.** La actividad [GuardarEnNotas] nace deshabilitada
 *   en el manifiesto; la enciende el interruptor de los ajustes del diario
 *   ([poner]). Con el disfraz puesto se apaga sola ([aplicar]): un destino
 *   «PrivChat» en la hoja de compartir delataría la app.
 * - **Nada se analiza al recibir.** Lo compartido se guarda como bytes, con
 *   las mismas reglas que un adjunto elegido desde dentro: las imágenes se
 *   recomprimen (fuera EXIF: GPS, modelo), lo demás entra tal cual.
 * - **Almacén cerrado** (opción A del §5.3): se pasa a la app, que pide el PIN
 *   con su pantalla de siempre (pánico, intentos, todo igual) y luego enseña
 *   la misma hoja. No queda nada fuera de la base.
 */
object GuardarDesdeOtras {
    private const val TAG = "GuardarEnNotas"

    /** `SEND_MULTIPLE`: hasta veinte elementos por gesto (§5.1). */
    const val MAX_ELEMENTOS = 20

    /** Lo que la persona ha elegido en el interruptor. */
    fun querido(context: Context): Boolean = Preferences.guardarDesdeOtras(context)

    /** Con el disfraz puesto no se ofrece: «No disponible». */
    fun disponible(context: Context): Boolean = !Disfraz.puesto(context)

    fun poner(context: Context, encendido: Boolean) {
        Preferences.setGuardarDesdeOtras(context, encendido)
        aplicar(context)
    }

    /**
     * Deja el componente como toca: encendido solo si la persona lo quiere y
     * no hay disfraz. Se llama al cambiar el interruptor, al poner o quitar
     * el disfraz y tras un borrado.
     */
    fun aplicar(context: Context) {
        runCatching {
            val app = context.applicationContext
            val pm = app.packageManager
            val componente = ComponentName(app, GuardarEnNotas::class.java)
            val quiere = querido(app) && disponible(app)
            val estado = if (quiere) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            if (pm.getComponentEnabledSetting(componente) != estado) {
                pm.setComponentEnabledSetting(componente, estado, PackageManager.DONT_KILL_APP)
            }
        }.onFailure { Log.w(TAG, "No se pudo conmutar «Guardar desde otras apps»", it) }
    }

    /** Lo compartido, ya leído del `Intent`. Solo texto y direcciones `content://`. */
    class Compartido(val titulo: String?, val texto: String?, val uris: List<Uri>, val sobran: Int) {
        val vacio: Boolean get() = texto.isNullOrBlank() && uris.isEmpty()
    }

    /** Lo que espera a que la app esté abierta (almacén cerrado). Solo en memoria. */
    val pendiente = MutableStateFlow<Compartido?>(null)

    @Suppress("DEPRECATION")
    fun leer(context: Context, intent: Intent?): Compartido? {
        if (intent == null) return null
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty().filterNotNull()
            else -> return null
        }
            // Solo proveedores de contenido de OTRAS apps. Un `file://`, o una
            // dirección de nuestro propio proveedor, harían que la app se
            // leyera a sí misma por encargo de quien comparte.
            .filter { it.scheme == "content" && it.authority?.startsWith(context.packageName) != true }
            .distinct()
        val texto = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val titulo = (intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: intent.getStringExtra(Intent.EXTRA_TITLE))
            ?.trim()?.takeIf { it.isNotEmpty() }
        return Compartido(titulo, texto, uris.take(MAX_ELEMENTOS), (uris.size - MAX_ELEMENTOS).coerceAtLeast(0))
    }

    /** El texto de la nota: el título que dio la app de origen, lo compartido y lo que añade la persona. */
    fun textoDeNota(c: Compartido, nota: String): String? {
        val titulo = c.titulo?.takeIf { c.texto != null && !c.texto.contains(it) }
        return listOfNotNull(titulo, c.texto, nota.trim().takeIf { it.isNotEmpty() })
            .joinToString("\n").takeIf { it.isNotBlank() }
    }

    /**
     * Guarda en «Mis notas». Devuelve cuántos elementos no se pudieron
     * guardar. Fuera del hilo de la interfaz: lee y recomprime.
     */
    fun guardar(context: Context, engine: ChatEngine, c: Compartido, nota: String): Int {
        val yo = engine.peerId
        var fallidos = 0
        for (uri in c.uris) {
            runCatching {
                val info = Attachments.inspect(context, uri)
                val tipo = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
                val imagen = Multimedia.esImagen(info.name) || tipo.startsWith("image/")
                if (imagen) {
                    // La regla única de las fotos: recomprimir antes de guardar,
                    // por los metadatos (EXIF: GPS, modelo). Si no se puede
                    // decodificar, no se guarda cruda: falla y se dice.
                    val leida = Attachments.read(context, uri)
                    val limpia = Fotos.procesarEspecial(leida.content, delTeclado = false) ?: Fotos.procesarParaEnvio(leida.content)
                    engine.sendAttachment(yo, limpia.name, limpia.content)
                } else if (info.size < 0) {
                    val leida = Attachments.read(context, uri)
                    engine.sendAttachment(yo, leida.name, leida.content)
                } else {
                    engine.sendAttachmentStream(yo, info.name, info.size, uri.toString())
                }
            }.onFailure {
                fallidos++
                Log.w(TAG, "Un elemento compartido no se pudo guardar", it)
            }
        }
        textoDeNota(c, nota)?.let { texto ->
            runCatching { engine.sendText(yo, texto) }.onFailure {
                fallidos++
                Log.w(TAG, "El texto compartido no se pudo guardar", it)
            }
        }
        return fallidos
    }
}

/**
 * La actividad que el sistema enseña en la hoja de compartir. Una hoja
 * pequeña sobre la app de origen: qué se va a guardar, un campo para una
 * nota y «Guardar». No enseña nada de lo que ya hay en «Mis notas».
 */
class GuardarEnNotas : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Por si el componente quedó encendido y el interruptor o el disfraz
        // dicen otra cosa: se corrige y no se atiende.
        if (!GuardarDesdeOtras.querido(this) || !GuardarDesdeOtras.disponible(this)) {
            GuardarDesdeOtras.aplicar(this)
            finish()
            return
        }
        val compartido = GuardarDesdeOtras.leer(this, intent)
        if (compartido == null || compartido.vacio) {
            Toast.makeText(this, R.string.guardar_notas_nada, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (Preferences.screenSecurityEnabled(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        val apariencia = Preferences.apariencia(this)
        setContent {
            PrivChatTheme(apariencia.tema.texto, apariencia) {
                val scope = rememberCoroutineScope()
                var guardando by remember { mutableStateOf(false) }
                // Con la app cerrada y sin PIN, el almacén lo abre la hoja,
                // como hacen los trabajos de fondo. Si hace falta el PIN (o
                // cualquier otra cosa que solo sabe resolver la app), se pasa
                // a la app, que lo pide con su pantalla de siempre.
                var servicios by remember { mutableStateOf(AppServices.current()) }
                LaunchedEffect(Unit) {
                    if (servicios == null) {
                        val abiertos = withContext(Dispatchers.IO) {
                            runCatching { AppServices.getOrCreate(applicationContext) }.getOrNull()
                        }
                        if (abiertos == null) pasarALaApp(compartido) else servicios = abiertos
                    }
                }
                Box(
                    Modifier.fillMaxSize().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { if (!guardando) finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Surface(
                        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                            // El toque en la hoja no la cierra.
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                    ) {
                        Column(Modifier.navigationBarsPadding().imePadding().padding(20.dp)) {
                            ContenidoDeGuardar(
                                compartido = compartido,
                                guardando = guardando || servicios == null,
                                onCancelar = { finish() },
                                onGuardar = { nota ->
                                    val motor = servicios?.engine ?: return@ContenidoDeGuardar
                                    guardando = true
                                    scope.launch {
                                        val fallidos = withContext(Dispatchers.IO) {
                                            GuardarDesdeOtras.guardar(this@GuardarEnNotas, motor, compartido, nota)
                                        }
                                        avisarResultado(this@GuardarEnNotas, fallidos)
                                        finish()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Almacén cerrado con PIN (§5.3, opción A): lo pide la app. Los permisos
     * de lectura viajan con el ClipData; lo compartido, en memoria (mismo
     * proceso), nunca en disco fuera de la base.
     */
    private fun pasarALaApp(compartido: GuardarDesdeOtras.Compartido) {
        GuardarDesdeOtras.pendiente.value = compartido
        val paso = Intent(this, ActividadPrincipal::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (compartido.uris.isNotEmpty()) {
            val clip = ClipData.newRawUri(null, compartido.uris.first())
            compartido.uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            paso.clipData = clip
            paso.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(paso)
        finish()
    }
}

private fun avisarResultado(context: Context, fallidos: Int) {
    Toast.makeText(
        context,
        if (fallidos == 0) R.string.guardar_notas_hecho else R.string.guardar_notas_fallo,
        Toast.LENGTH_SHORT,
    ).show()
}

/** Lo que se va a guardar, el campo de la nota y los dos botones. */
@Composable
private fun ContenidoDeGuardar(
    compartido: GuardarDesdeOtras.Compartido,
    guardando: Boolean,
    onCancelar: () -> Unit,
    onGuardar: (nota: String) -> Unit,
) {
    var nota by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.guardar_notas_titulo), style = MaterialTheme.typography.titleMedium)
        compartido.titulo?.takeIf { compartido.texto != null && !compartido.texto.contains(it) }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        compartido.texto?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (compartido.uris.isNotEmpty()) {
            Text(
                stringResource(R.string.guardar_notas_archivos, compartido.uris.size),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (compartido.sobran > 0) {
            Text(
                stringResource(R.string.guardar_notas_demasiados, GuardarDesdeOtras.MAX_ELEMENTOS),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = nota,
            onValueChange = { nota = it },
            enabled = !guardando,
            placeholder = { Text(stringResource(R.string.guardar_notas_campo)) },
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (guardando) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(12.dp))
            }
            TextButton(onClick = onCancelar, enabled = !guardando) { Text(stringResource(R.string.cancel)) }
            Spacer(Modifier.size(8.dp))
            Button(onClick = { onGuardar(nota) }, enabled = !guardando) { Text(stringResource(R.string.guardar_notas_guardar)) }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/**
 * Dentro de la app ya abierta: lo que llegó con el almacén cerrado y esperaba
 * al PIN. La misma hoja, como diálogo; al acabar, la app vuelve atrás para
 * dejar a la persona donde estaba.
 */
@Composable
fun AtenderCompartido(engine: ChatEngine) {
    val compartido by GuardarDesdeOtras.pendiente.collectAsState()
    val c = compartido ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var guardando by remember(c) { mutableStateOf(false) }
    fun cerrar() {
        GuardarDesdeOtras.pendiente.value = null
        (context as? android.app.Activity)?.moveTaskToBack(true)
    }
    AlertDialog(
        onDismissRequest = { if (!guardando) cerrar() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        confirmButton = {},
        text = {
            ContenidoDeGuardar(
                compartido = c,
                guardando = guardando,
                onCancelar = { cerrar() },
                onGuardar = { nota ->
                    guardando = true
                    scope.launch {
                        val fallidos = withContext(Dispatchers.IO) { GuardarDesdeOtras.guardar(context, engine, c, nota) }
                        avisarResultado(context, fallidos)
                        cerrar()
                    }
                },
            )
        },
    )
}
