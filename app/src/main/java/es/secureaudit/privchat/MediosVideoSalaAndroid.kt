package es.secureaudit.privchat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.core.content.ContextCompat
import es.secureaudit.privchat.llamada.EncuadreVideo
import es.secureaudit.privchat.llamada.FuentePantalla
import es.secureaudit.privchat.llamada.GestorSala
import es.secureaudit.privchat.llamada.MediosVideoSala
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Cámara y pantallas de una **sala** en Android
 * (docs/diseno-llamadas-grupo-y-directos.md §7).
 *
 * - **Cámara**: la de las videollamadas 1:1, tal cual ([MediosVideoAndroid]:
 *   CameraX, H.264 Baseline por hardware, 320×240, 15 fps). De ella solo se usa
 *   la mitad de salida y la vista previa; no se le toca ni una línea.
 * - **Pantallas**: una [PantallaVideoSala] por persona con la cámara encendida,
 *   cada una con su descodificador `MediaCodec` y su `Surface`.
 *
 * Android limita los `MediaCodec` simultáneos por aparato y no garantiza un
 * número (§7.1): si el de alguien no se puede abrir, [pintar] devuelve false,
 * su tesela dice «Cámara no disponible» y la llamada sigue.
 */
class MediosVideoSalaAndroid(
    private val context: Context,
    private val maxPantallas: Int = GestorSala.MAX_CAMARAS,
) : MediosVideoSala {

    /**
     * La cámara: para la vista previa ([MediosVideoAndroid.vistaPrevia]) y «girar cámara». Se crea
     * al encenderla por primera vez: quien solo mira no toca CameraX.
     */
    val camara: MediosVideoAndroid by lazy { MediosVideoAndroid(context) }
    @Volatile private var camaraUsada = false

    private val pantallas = ConcurrentHashMap<String, PantallaVideoSala>()
    @Volatile private var parado = false

    /** Las pantallas compartidas de los demás (su segundo flujo, opción B), cada una con su descodificador. */
    private val compartidas = ConcurrentHashMap<String, PantallaVideoSala>()

    /** La pantalla compartida de [peerId], si ha llegado algo de ella. */
    fun pantallaCompartida(peerId: String): PantallaVideoSala? = compartidas[peerId]
    private val _version = MutableStateFlow(0)

    /** Cambia cada vez que aparece o desaparece una pantalla: la interfaz vuelve a preguntar. */
    val version: StateFlow<Int> = _version

    /** La pantalla de [peerId], si ha llegado algo suyo. */
    fun pantalla(peerId: String): PantallaVideoSala? = pantallas[peerId]

    override fun empezarCamara(alFotograma: (datos: ByteArray, clave: Boolean, giro: Int) -> Unit) {
        // Sin el permiso la cámara no arrancaría y nadie se enteraría: se dice, y el gestor la deja apagada.
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { "sin permiso de cámara" }
        camaraUsada = true
        camara.empezarCamara(alFotograma)
    }

    override fun pedirClave() {
        if (camaraUsada) camara.pedirClave()
    }

    override fun pararCamara() {
        if (camaraUsada) camara.pararCamara()
    }

    /** Mi pantalla compartida (O333), si la comparto. */
    @Volatile private var miPantalla: EmisorPantallaAndroid? = null

    /**
     * Mi pantalla compartida se ha parado sin pasar por la sala: la persona la cortó desde el sistema (true) o se cayó
     * sola (false). La sala deja de compartirla.
     */
    @Volatile var alPantallaCaida: ((porLaPersona: Boolean) -> Unit)? = null

    override fun empezarPantalla(fuente: FuentePantalla, listo: () -> Boolean, alFotograma: (datos: ByteArray, clave: Boolean, giro: Int) -> Unit) {
        check(!parado) { "medios de vídeo parados" }
        val nuevo = EmisorPantallaAndroid(context)
        val viejo = synchronized(this) { miPantalla.also { miPantalla = nuevo } }
        runCatching { viejo?.parar() }
        try {
            nuevo.empezar(fuente, listo, { porLaPersona -> if (miPantalla === nuevo) alPantallaCaida?.invoke(porLaPersona) }, alFotograma)
        } catch (e: Throwable) {
            synchronized(this) { if (miPantalla === nuevo) miPantalla = null }
            throw e
        }
    }

    override fun pararPantalla() {
        synchronized(this) { miPantalla.also { miPantalla = null } }?.parar()
    }

    override fun pedirClavePantalla() {
        miPantalla?.pedirClave()
    }

    override fun pintar(peerId: String, f: EncuadreVideo.Fotograma): Boolean = pintarEn(pantallas, peerId, f, esPantalla = false)

    override fun pintarPantalla(peerId: String, f: EncuadreVideo.Fotograma): Boolean = pintarEn(compartidas, peerId, f, esPantalla = true)

    override fun soltarPantalla(peerId: String) {
        val p = compartidas.remove(peerId) ?: return
        p.parar()
        _version.value++
    }

    /** Un fotograma a la de [peerId] en [donde] (cámaras o pantallas): el tope de descodificadores cuenta las dos. */
    private fun pintarEn(donde: ConcurrentHashMap<String, PantallaVideoSala>, peerId: String, f: EncuadreVideo.Fotograma, esPantalla: Boolean): Boolean {
        if (parado) return false
        val p = donde[peerId] ?: synchronized(this) {
            donde[peerId] ?: run {
                if (pantallas.size + compartidas.size >= maxPantallas) return false
                PantallaVideoSala(esPantalla = esPantalla).also {
                    donde[peerId] = it
                    _version.value++
                }
            }
        }
        return p.pintar(f)
    }

    /** 02-12-2026: su descodificador se rehízo (al girar) y espera un clave: que el gestor se lo pida. */
    override fun necesitaClaveLeida(peerId: String): Boolean = pantallas[peerId]?.faltaClaveLeida() ?: false

    /** Lo mismo con su pantalla compartida (final-10): al cambiarla de sitio, su superficie y su descodificador se rehacen. */
    override fun necesitaClavePantallaLeida(peerId: String): Boolean = compartidas[peerId]?.faltaClaveLeida() ?: false

    override fun soltar(peerId: String) {
        val p = pantallas.remove(peerId) ?: return
        p.parar()
        _version.value++
    }

    override fun parar() {
        parado = true
        val todas = pantallas.values.toList() + compartidas.values.toList()
        pantallas.clear()
        compartidas.clear()
        for (p in todas) p.parar()
        // Para también la cámara (y suelta CameraX), si llegó a encenderse.
        if (camaraUsada) camara.parar()
        pararPantalla()
        _version.value++
    }
}

/**
 * El vídeo de una persona de la sala: un descodificador H.264 de `MediaCodec`
 * que pinta en la `Surface` que ponga su tesela ([superficie]). Es el mismo
 * camino de la videollamada 1:1, con una diferencia: si el descodificador **no
 * se puede abrir** (el aparato ya no da más), lo dice ([pintar] devuelve false
 * desde entonces) en vez de seguir tirando fotogramas en silencio.
 */
class PantallaVideoSala(
    /**
     * Lo que llega es una pantalla compartida (bloque 6): hasta 1280×720 y con claves de hasta 120 000 B. El
     * descodificador se abre con ese tamaño y con el búfer de entrada fijado a lo que acepta el cable (abierto a 320×240,
     * el búfer lo elegía el aparato y un clave de pantalla podía no caber), y la imagen se pinta entera, sin recortar.
     * Con la cámara, todo sigue como estaba.
     */
    val esPantalla: Boolean = false,
) {
    private companion object {
        const val TAG = "PrivChatVideoSala"
        const val ANCHO = 320
        const val ALTO = 240
        const val FPS = 15
        const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        const val ANCHO_PANTALLA = 1280
        const val ALTO_PANTALLA = 720

        /** El mayor fotograma que deja pasar el cable, con margen. */
        const val ENTRADA_PANTALLA = EncuadreVideo.MAX_FOTOGRAMA + 8 * 1024

        /** Lo que se espera a la tesela nueva de una pantalla (al ampliarla) antes de soltar el descodificador. */
        const val ESPERA_TESELA_MS = 3_000L
    }

    private val _tamano = MutableStateFlow<Pair<Int, Int>?>(null)

    /** Con una pantalla: el tamaño de lo que sale del descodificador (para pintarla entera). */
    val tamano: StateFlow<Pair<Int, Int>?> = _tamano

    private val entrantes = LinkedBlockingQueue<EncuadreVideo.Fotograma>(60)
    @Volatile private var superficie: Surface? = null
    @Volatile private var decodificador: MediaCodec? = null
    @Volatile private var vivo = true
    @Volatile private var sinDescodificador = false
    private var hilo: Thread? = null

    /**
     * El descodificador se toca de uno en uno (F-E, caída del 30-11 al girar el teléfono): quitar la tesela lo paraba
     * desde la interfaz mientras el hilo de entrada escribía en su búfer, y ese `put` sobre memoria ya liberada tumbaba
     * el proceso (SIGSEGV en `DirectByteBuffer.put`).
     */
    private val cerrojoCodec = Any()

    /**
     * Llegó un fotograma que no es clave sin descodificador (se rehízo al girar, o al volver su tesela): hay que pedirle
     * uno (lo lee el gestor). Sin esto, el descodificador esperaba al clave periódico del otro (02-12: hasta 85 s en negro).
     */
    @Volatile private var faltaClave = false

    fun faltaClaveLeida(): Boolean = faltaClave.also { if (it) faltaClave = false }

    /** El giro con el que llega su imagen (para enderezarla al pintar). */
    @Volatile var giro = 0
        private set
    @Volatile var alGiro: ((Int) -> Unit)? = null

    /** La superficie donde se le pinta (la pone su tesela; null al quitarla). */
    fun superficie(s: Surface?) {
        synchronized(cerrojoCodec) {
            superficie = s
            val d = decodificador
            decodificador = null
            runCatching { d?.stop(); d?.release() }
            soltarHuerfana()
        }
    }

    /**
     * Con una pantalla (04-12, negro al ampliar): la superficie de la tesela que se acaba de quitar, viva hasta que
     * llega la de la tesela nueva. Antes, al ampliar, el descodificador se tiraba con la tesela vieja y el nuevo esperaba
     * a un clave pedido por Tor: segundos en negro. Ahora se le cambia la salida (`setOutputSurface`) y sigue con lo que
     * ya tenía; mientras no hay dónde pintar, descodifica sin pintar (así no pierde ningún fotograma de referencia).
     */
    private var huerfana: Pair<SurfaceTexture, Surface>? = null
    private var huerfanaDesde = 0L

    /** Con una pantalla: la última imagen que se vio, para la tesela nueva hasta que pinte la suya (sin negro). */
    @Volatile var ultimaImagen: Bitmap? = null
        private set

    /** Con una pantalla: su tesela tiene superficie nueva. Si hay descodificador, solo cambia adónde pinta. */
    fun superficiePantalla(s: Surface) {
        synchronized(cerrojoCodec) {
            val d = decodificador
            if (d != null && runCatching { d.setOutputSurface(s) }.isSuccess) {
                superficie = s
                soltarHuerfana()
                return
            }
            superficie = s
            decodificador = null
            runCatching { d?.stop(); d?.release() }
            soltarHuerfana()
        }
    }

    /**
     * Con una pantalla: su tesela se quita. Devuelve si la `TextureView` ha de soltar [st]: no, si se queda aquí de
     * salida del descodificador hasta que llegue la tesela nueva (o pasen [ESPERA_TESELA_MS]).
     */
    fun quitarSuperficiePantalla(st: SurfaceTexture, s: Surface): Boolean {
        synchronized(cerrojoCodec) {
            if (superficie !== s) {
                runCatching { s.release() }
                return true
            }
            superficie = null
            if (decodificador == null || !vivo) {
                runCatching { s.release() }
                return true
            }
            soltarHuerfana()
            huerfana = st to s
            huerfanaDesde = System.currentTimeMillis()
            return false
        }
    }

    /** Con una pantalla: guarda lo que enseña [v] (a su tamaño de verdad), para pintarlo al cambiar de tesela. */
    fun guardarImagen(v: TextureView) {
        val (w, h) = _tamano.value ?: return
        val reusar = ultimaImagen?.takeIf { it.width == w && it.height == h && it.isMutable }
        runCatching { if (reusar != null) v.getBitmap(reusar) else v.getBitmap(w, h) }.getOrNull()?.let { ultimaImagen = it }
    }

    /** Con [cerrojoCodec] cogido: suelta la superficie vieja guardada (el descodificador ya no pinta en ella). */
    private fun soltarHuerfana() {
        val h = huerfana ?: return
        huerfana = null
        runCatching { h.second.release() }
        runCatching { h.first.release() }
    }

    /**
     * Con [cerrojoCodec] cogido y sin tesela: si es una pantalla y su superficie vieja sigue guardada, se sigue
     * descodificando sin pintar; pasado [ESPERA_TESELA_MS] (la tesela no vuelve), se suelta todo.
     */
    private fun sigueSinTesela(): Boolean {
        if (!esPantalla || huerfana == null) return false
        if (decodificador != null && System.currentTimeMillis() - huerfanaDesde <= ESPERA_TESELA_MS) return true
        val d = decodificador
        decodificador = null
        runCatching { d?.stop(); d?.release() }
        soltarHuerfana()
        return false
    }

    /** False si este aparato no ha podido abrir un descodificador para él. */
    fun pintar(f: EncuadreVideo.Fotograma): Boolean {
        if (sinDescodificador || !vivo) return false
        if (f.giro != giro) {
            giro = f.giro
            alGiro?.invoke(f.giro)
        }
        if (!entrantes.offer(f)) {
            entrantes.clear()
            entrantes.offer(f)
        }
        synchronized(this) {
            if (hilo == null) hilo = thread(name = "privchat-sala-video-entrada", isDaemon = true) { bucle() }
        }
        return true
    }

    private fun bucle() {
        val info = MediaCodec.BufferInfo()
        var pts = 0L
        while (vivo) {
            val f = entrantes.poll(200, TimeUnit.MILLISECONDS)
            if (f == null) {
                // Una pantalla llega a dos fotogramas por segundo o menos: lo descodificado se saca aunque no llegue otro.
                if (esPantalla) synchronized(cerrojoCodec) {
                    if (superficie != null || sigueSinTesela()) decodificador?.let { d -> runCatching { sacar(d, info) } }
                }
                continue
            }
            synchronized(cerrojoCodec) { pts = meter(f, info, pts) }
        }
    }

    /** Un fotograma al descodificador (abriéndolo si hace falta), con [cerrojoCodec] cogido. Devuelve el pts siguiente. */
    private fun meter(f: EncuadreVideo.Fotograma, info: MediaCodec.BufferInfo, ptsAntes: Long): Long {
        var pts = ptsAntes
        run {
            val s = superficie
            if (s == null && !sigueSinTesela()) return pts
            var d = decodificador
            if (d == null) {
                if (s == null) return pts
                // Se empieza por un clave (lleva el SPS/PPS delante); si no lo es, se pide uno.
                if (!f.clave) {
                    faltaClave = true
                    return pts
                }
                d = runCatching {
                    MediaCodec.createDecoderByType(MIME).apply {
                        val formato = if (esPantalla) {
                            MediaFormat.createVideoFormat(MIME, ANCHO_PANTALLA, ALTO_PANTALLA).apply {
                                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, ENTRADA_PANTALLA)
                                setInteger(MediaFormat.KEY_MAX_WIDTH, ANCHO_PANTALLA)
                                setInteger(MediaFormat.KEY_MAX_HEIGHT, ALTO_PANTALLA)
                            }
                        } else {
                            MediaFormat.createVideoFormat(MIME, ANCHO, ALTO)
                        }
                        configure(formato, s, null, 0)
                        start()
                    }
                }.onFailure {
                    // La superficie puede haberse ido justo ahora (la tesela se está quitando): eso no es «no puedo».
                    if (superficie === s && s.isValid) {
                        Log.w(TAG, "Sin descodificador H.264 para esta cámara", it)
                        sinDescodificador = true
                    }
                }.getOrNull() ?: return pts
                decodificador = d
            }
            runCatching {
                val i = d.dequeueInputBuffer(20_000)
                if (i >= 0) {
                    val b = d.getInputBuffer(i)!!
                    b.clear()
                    b.put(f.datos, 0, minOf(f.datos.size, b.capacity()))
                    pts += 1_000_000L / FPS
                    d.queueInputBuffer(i, 0, minOf(f.datos.size, b.capacity()), pts, if (f.clave) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                }
                if (esPantalla) {
                    sacar(d, info)
                } else {
                    var o = d.dequeueOutputBuffer(info, 0)
                    while (o >= 0) {
                        d.releaseOutputBuffer(o, true)
                        o = d.dequeueOutputBuffer(info, 0)
                    }
                }
            }.onFailure {
                Log.w(TAG, "Descodificador caído; se espera al siguiente clave", it)
                runCatching { d.release() }
                decodificador = null
            }
        }
        return pts
    }

    /** Con una pantalla: saca lo descodificado y apunta su tamaño cuando cambia (sin recortes del descodificador). */
    private fun sacar(d: MediaCodec, info: MediaCodec.BufferInfo) {
        var o = d.dequeueOutputBuffer(info, 10_000)
        while (o >= 0 || o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val fmt = d.outputFormat
                val w = if (fmt.containsKey("crop-right") && fmt.containsKey("crop-left")) fmt.getInteger("crop-right") - fmt.getInteger("crop-left") + 1 else fmt.getInteger(MediaFormat.KEY_WIDTH)
                val h = if (fmt.containsKey("crop-bottom") && fmt.containsKey("crop-top")) fmt.getInteger("crop-bottom") - fmt.getInteger("crop-top") + 1 else fmt.getInteger(MediaFormat.KEY_HEIGHT)
                if (w > 0 && h > 0) _tamano.value = w to h
            } else {
                // Sin tesela (se está cambiando de sitio): se descodifica, pero no se pinta en la superficie vieja.
                d.releaseOutputBuffer(o, superficie != null)
            }
            o = d.dequeueOutputBuffer(info, 0)
        }
    }

    fun parar() {
        vivo = false
        superficie(null)
        entrantes.clear()
        ultimaImagen = null
    }
}
