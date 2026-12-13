package es.secureaudit.privchat.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import es.secureaudit.privchat.Fotos
import es.secureaudit.privchat.Multimedia
import es.secureaudit.privchat.R
import es.secureaudit.p2pmsg.escaner.DocumentoPdf
import es.secureaudit.p2pmsg.escaner.OrigenesEscaner
import es.secureaudit.privchat.chat.AttachmentUi
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.MessageUi
import es.secureaudit.privchat.chat.mensajeAdjuntoProvisional
import es.secureaudit.privchat.chat.nuevoIdDeMensaje

/**
 * Las burbujas provisionales de lo que se envía (2.24.0, la construcción del
 * fallo 114 para todo, docs/diagnostico-fluidez-calculadora.md §4.3).
 *
 * El texto ya salía en el mismo fotograma del toque; una foto, una nota de
 * voz, un vídeo, un PDF o un archivo no aparecían hasta que el motor había
 * preparado, cifrado, escrito y refrescado (0,2-1,2 s en el emulador, más en
 * un teléfono con historial). Ahora el gesto pinta en el acto una burbuja
 * provisional con el id definitivo, el motor recibe ese id, y en cuanto la
 * fila de verdad llega con él la provisional desaparece sola.
 *
 * Vive aquí, en memoria del proceso y fuera de la pantalla del chat, porque
 * varias de esas rutas pasan por otra pantalla (la cámara, la grabadora de
 * vídeo, el escáner, el selector de archivos) y vuelven al chat: una lista
 * dentro de `ChatScreen` se perdía en el camino. **Nada de esto toca el
 * disco**: la miniatura es la foto ya limpia (sin metadatos) o el primer
 * fotograma del vídeo, decodificados en memoria; la de «una vez» no tiene.
 * Se pierde con el proceso, como el texto de una provisional rechazada.
 */
object EnviosProvisionales {

    enum class Tipo { FOTO, VOZ, VIDEO, ARCHIVO, PDF }

    /** Un envío que falló: qué era, cómo repetirlo con el mismo id y qué soltar si se borra. */
    class Fallido(val tipo: Tipo, val reintentar: () -> Unit, val alBorrar: (() -> Unit)? = null)

    private val porChat = HashMap<String, SnapshotStateList<MessageUi>>()
    private val miniaturas = mutableStateMapOf<String, Bitmap>()
    private val duraciones = HashMap<String, Int>()
    private val fallidos = mutableStateMapOf<String, Fallido>()
    private val principal = Handler(Looper.getMainLooper())

    /** Todo cambio de estado en el hilo principal: la lista es de la pantalla. */
    private fun enPrincipal(bloque: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) bloque() else principal.post(bloque)
    }

    /** Las provisionales de [chatId]: la misma lista que lleva el texto (fallo 114). */
    fun de(chatId: String): SnapshotStateList<MessageUi> =
        porChat.getOrPut(chatId) { mutableStateListOf() }

    fun miniatura(id: String): Bitmap? = miniaturas[id]
    fun fallido(id: String): Fallido? = fallidos[id]

    /**
     * Pinta la provisional de un adjunto y lanza el envío con su id. [lanzar]
     * es el `run` de la actividad: el bloque va a un hilo de E/S y, si falla,
     * llama a su primer argumento en el principal (y enseña el motivo).
     * [miniatura] se calcula dentro del bloque, fuera del hilo principal, antes
     * de enviar. [envio] recibe el id y llama al motor con él.
     */
    fun enviar(
        chatId: String,
        tipo: Tipo,
        nombre: String,
        tamano: Long,
        pie: String = "",
        unaVez: Boolean = false,
        miniatura: ((id: String) -> Bitmap?)? = null,
        lanzar: (alFallar: () -> Unit, bloque: () -> Unit) -> Unit,
        envio: (id: String) -> Unit,
    ): String {
        val id = nuevoIdDeMensaje()
        val ahora = System.currentTimeMillis() / 1000.0
        enPrincipal {
            de(chatId).add(mensajeAdjuntoProvisional(id, nombre, tamano, pie, ahora, preparando = -1f, unaVez = unaVez))
        }
        lanzarEnvio(chatId, id, tipo, if (unaVez) null else miniatura, lanzar, envio)
        return id
    }

    /**
     * Lanza el envío de una provisional que ya está pintada (la nota de voz se
     * pinta al soltar, antes de que el códec termine). Mismo trato que [enviar].
     */
    fun continuar(
        chatId: String,
        id: String,
        tipo: Tipo,
        lanzar: (alFallar: () -> Unit, bloque: () -> Unit) -> Unit,
        alBorrar: (() -> Unit)? = null,
        envio: (id: String) -> Unit,
    ) = lanzarEnvio(chatId, id, tipo, null, lanzar, envio, alBorrar)

    private fun lanzarEnvio(
        chatId: String,
        id: String,
        tipo: Tipo,
        miniatura: ((id: String) -> Bitmap?)?,
        lanzar: (alFallar: () -> Unit, bloque: () -> Unit) -> Unit,
        envio: (id: String) -> Unit,
        alBorrar: (() -> Unit)? = null,
    ) {
        lanzar(
            {
                // No desaparece en silencio: queda «sin entregar» con
                // «Reintentar» (el mismo gesto, el mismo id) y «Borrar».
                marcar(chatId, id, MessageState.FAILED)
                fallidos[id] = Fallido(tipo, reintentar = {
                    fallidos.remove(id)
                    marcar(chatId, id, MessageState.PENDING)
                    lanzarEnvio(chatId, id, tipo, null, lanzar, envio, alBorrar)
                }, alBorrar = alBorrar)
            },
        ) {
            if (miniatura != null && miniaturas[id] == null) {
                runCatching { miniatura(id) }.getOrNull()?.let { b -> enPrincipal { miniaturas[id] = b } }
            }
            envio(id)
        }
    }

    private fun marcar(chatId: String, id: String, estado: MessageState) = enPrincipal {
        val lista = de(chatId)
        val i = lista.indexOfFirst { it.id == id }
        if (i >= 0) lista[i] = lista[i].copy(state = estado)
    }

    /** El avance de la preparación (0..1), en la burbuja provisional. */
    fun avance(chatId: String, id: String, fraccion: Float) = enPrincipal {
        val lista = de(chatId)
        val i = lista.indexOfFirst { it.id == id }
        val adj = if (i >= 0) lista[i].attachment else null
        if (adj != null) lista[i] = lista[i].copy(attachment = adj.copy(preparando = fraccion))
    }

    /** Una provisional que no llegó a enviarse (nota demasiado corta): fuera, sin más. */
    fun descartar(chatId: String, id: String) = enPrincipal {
        de(chatId).removeAll { it.id == id }
        miniaturas.remove(id)
        duraciones.remove(id)
    }

    /** «Borrar» en una provisional que falló: fuera de la pantalla, y nada más (nunca llegó a la base). */
    fun borrar(id: String) = enPrincipal {
        porChat.values.forEach { l -> l.removeAll { it.id == id } }
        miniaturas.remove(id)
        duraciones.remove(id)
        fallidos.remove(id)?.alBorrar?.let { runCatching { it() } }
    }

    /**
     * La fila de verdad ya está: la miniatura y la duración pasan a la caché de
     * la pantalla, para que la burbuja de verdad no vuelva a descifrar nada.
     * Se llama durante la composición, antes de pintar esa burbuja: solo lee
     * de aquí y escribe en la caché.
     */
    fun sembrar(idsGuardados: Set<String>, cache: CacheMiniaturas) {
        if (miniaturas.isEmpty() && duraciones.isEmpty()) return
        for (id in idsGuardados) {
            miniaturas[id]?.let { cache.put(id, it) }
            duraciones[id]?.let { cache.ponDuracionMs(id, it) }
        }
    }

    /** Después de sembrar, las provisionales cuya fila ya está se olvidan. */
    fun confirmadas(chatId: String, idsGuardados: Set<String>) {
        val lista = porChat[chatId] ?: return
        if (lista.isEmpty()) return
        for (m in lista.filter { it.id in idsGuardados }) {
            miniaturas.remove(m.id)
            duraciones.remove(m.id)
            fallidos.remove(m.id)
        }
        lista.removeAll { it.id in idsGuardados }
    }

    /**
     * Un adjunto ya en memoria (foto con su pie, vídeo recién grabado, nota de
     * voz, archivo pequeño): la provisional en el acto y el motor con su id.
     * [lanzar] es el `run` de la actividad.
     */
    fun enviarAdjunto(
        engine: ChatEngine,
        chatId: String,
        nombre: String,
        datos: ByteArray,
        pie: String = "",
        unaVez: Boolean = false,
        lanzar: (alFallar: () -> Unit, bloque: () -> Unit) -> Unit,
    ): String {
        val tipo = tipoDe(nombre)
        val miniatura = when (tipo) {
            Tipo.FOTO -> miniaturaDeFoto(datos)
            Tipo.VIDEO -> miniaturaDeVideo(datos)
            else -> null
        }
        return enviar(chatId, tipo, nombre, datos.size.toLong(), pie, unaVez, miniatura, lanzar) { id ->
            engine.sendAttachment(chatId, nombre, datos, pie, unaVez, msgId = id)
        }
    }

    /**
     * El PDF del escáner (docs/diseno-escaner-pdf.md): la pantalla vuelve al
     * chat en el acto y el documento se monta aquí, en segundo plano, con su
     * avance en la burbuja. [preparar] monta el PDF con las páginas que la
     * pantalla dejó a nuestro cargo, y [cerrar] las borra: al terminar bien,
     * o al «Borrar» la burbuja si falló (si falla se conservan para
     * «Reintentar»).
     */
    fun enviarPdf(
        engine: ChatEngine,
        chatId: String,
        nombre: String,
        preparar: (avance: (Int, Int) -> Unit) -> DocumentoPdf,
        cerrar: () -> Unit,
        lanzar: (alFallar: () -> Unit, bloque: () -> Unit) -> Unit,
    ): String {
        val id = nuevoIdDeMensaje()
        val ahora = System.currentTimeMillis() / 1000.0
        enPrincipal { de(chatId).add(mensajeAdjuntoProvisional(id, nombre, 0, "", ahora, preparando = 0f)) }
        lanzarEnvio(chatId, id, Tipo.PDF, null, lanzar, { i ->
            val doc = preparar { hechas, total -> if (total > 0) avance(chatId, i, hechas.toFloat() / total) }
            avance(chatId, i, -1f)
            OrigenesEscaner.enviar(engine, chatId, nombre, doc, i)
            runCatching { cerrar() }
        }, alBorrar = cerrar)
        return id
    }

    /** La miniatura de una foto: la ya limpia que se va a enviar, a tamaño de burbuja. */
    fun miniaturaDeFoto(jpeg: ByteArray): (String) -> Bitmap? = { _ ->
        Fotos.decodificar(jpeg, Fotos.LADO_MINIATURA, paraMiniatura = true)
    }

    /** El primer fotograma de un vídeo en memoria (nunca un temporal en claro), y su duración. */
    fun miniaturaDeVideo(bytes: ByteArray): (String) -> Bitmap? = { id ->
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(FuenteMemoria(bytes))
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull()
            if (dur != null) enPrincipal { duraciones[id] = dur }
            val crudo = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            crudo?.let { c ->
                val lado = maxOf(c.width, c.height)
                if (lado <= Fotos.LADO_MINIATURA) c else {
                    val f = Fotos.LADO_MINIATURA.toFloat() / lado
                    Bitmap.createScaledBitmap(c, (c.width * f).toInt().coerceAtLeast(1), (c.height * f).toInt().coerceAtLeast(1), true)
                }
            }
        } finally {
            runCatching { r.release() }
        }
    }

    fun tipoDe(nombre: String): Tipo = when {
        Multimedia.esImagen(nombre) -> Tipo.FOTO
        Multimedia.esAudio(nombre) -> Tipo.VOZ
        Multimedia.esVideo(nombre) -> Tipo.VIDEO
        nombre.endsWith(".pdf", ignoreCase = true) -> Tipo.PDF
        else -> Tipo.ARCHIVO
    }
}

/**
 * La burbuja de un adjunto propio que aún no está en la base: la miniatura si
 * la hay (foto limpia, primer fotograma), si no el nombre y el tamaño; debajo,
 * «Preparando…» con su barra, o el fallo con «Reintentar» y «Borrar».
 */
@Composable
internal fun BurbujaProvisional(message: MessageUi, attachment: AttachmentUi) {
    val miniatura = EnviosProvisionales.miniatura(message.id)
    Column {
        if (miniatura != null) {
            val proporcion = miniatura.width.toFloat() / miniatura.height.toFloat()
            Image(
                bitmap = miniatura.asImageBitmap(),
                contentDescription = attachment.name,
                contentScale = ContentScale.Fit,
                // O104/O100: con el tamaño exacto de la foto, como la burbuja de verdad.
                modifier = tamExacto(proporcion).clip(RoundedCornerShape(12.dp)),
            )
        } else {
            Box(
                Modifier
                    .widthIn(min = 160.dp, max = 240.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Column {
                    Text(attachment.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    if (attachment.sizeBytes > 0) {
                        Text(
                            attachment.humanSize(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        val fallido = if (message.state == MessageState.FAILED) EnviosProvisionales.fallido(message.id) else null
        if (fallido != null) {
            Text(
                stringResource(
                    when (fallido.tipo) {
                        EnviosProvisionales.Tipo.FOTO -> R.string.envio_fallo_foto
                        EnviosProvisionales.Tipo.VOZ -> R.string.envio_fallo_voz
                        EnviosProvisionales.Tipo.VIDEO -> R.string.envio_fallo_video
                        EnviosProvisionales.Tipo.PDF -> R.string.envio_fallo_pdf
                        EnviosProvisionales.Tipo.ARCHIVO -> R.string.envio_fallo_archivo
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
            Row {
                TextButton(onClick = fallido.reintentar) { Text(stringResource(R.string.envio_reintentar)) }
                TextButton(onClick = { EnviosProvisionales.borrar(message.id) }) { Text(stringResource(R.string.envio_borrar)) }
            }
        } else {
            val avance = attachment.preparando
            // Del ancho de la burbuja, sin imponerle el suyo (O104).
            BarraSinAnchoPropio {
                if (avance != null && avance in 0f..1f) {
                    LinearProgressIndicator(progress = { avance }, modifier = it)
                } else {
                    LinearProgressIndicator(modifier = it)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                stringResource(R.string.envio_preparando),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
