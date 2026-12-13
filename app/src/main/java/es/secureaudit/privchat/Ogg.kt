package es.secureaudit.privchat

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/**
 * Ogg mínimo para clips Opus, escrito y leído en memoria
 * (docs/diseno-videollamadas.md §7.2).
 *
 * Por qué un muxer propio y no `MediaMuxer`: el del sistema exige un
 * descriptor de fichero con búsqueda —un clip en claro en disco, justo lo que
 * toda la app evita— y para Ogg ni siquiera lo ofrece en todas las versiones.
 * Ogg es un formato de flujo: páginas secuenciales, cada una con su CRC, sin
 * ningún índice que reescribir al final. Se acumula en un buffer y listo, como
 * el ADTS de las notas de voz. Son dos cabeceras (`OpusHead`, `OpusTags`) y
 * páginas de datos; nada más hace falta para que `MediaPlayer` —el de este
 * teléfono y el de un cliente 1.x— lo reproduzca.
 *
 * Solo Kotlin puro, sin Android: así los tests de JVM lo ejercitan byte a
 * byte y el fuzzing del lector corre en la suite de siempre.
 */
object Ogg {

    /** Las posiciones de gránulo de Opus van SIEMPRE a 48 kHz (RFC 7845 §4). */
    const val TASA_GRANULO = 48_000

    /** Pre-skip por defecto de libopus: 6,5 ms de lookahead a 48 kHz. */
    const val PRE_SKIP_POR_DEFECTO = 312

    private const val BOS = 0x02
    private const val EOS = 0x04

    /** CRC-32 de Ogg: polinomio 0x04C11DB7, sin reflexión, sin XOR final, inicio 0. */
    private val TABLA_CRC = IntArray(256).also { tabla ->
        for (i in 0 until 256) {
            var r = i shl 24
            for (j in 0 until 8) {
                r = if (r and 0x80000000.toInt() != 0) (r shl 1) xor 0x04C11DB7 else r shl 1
            }
            tabla[i] = r
        }
    }

    fun crc(datos: ByteArray, desde: Int = 0, hasta: Int = datos.size): Int {
        var c = 0
        for (i in desde until hasta) {
            c = (c shl 8) xor TABLA_CRC[((c ushr 24) xor (datos[i].toInt() and 0xFF)) and 0xFF]
        }
        return c
    }

    /** Cabecera `OpusHead` (RFC 7845 §5.1): 19 bytes, familia de mapeo 0. */
    fun opusHead(canales: Int, preSkip: Int, tasaEntrada: Int): ByteArray =
        ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusHead".toByteArray(Charsets.US_ASCII))
            .put(1) // versión
            .put(canales.toByte())
            .putShort(preSkip.toShort())
            .putInt(tasaEntrada)
            .putShort(0) // ganancia de salida
            .put(0) // familia de mapeo: mono/estéreo
            .array()

    /** Cabecera `OpusTags` sin comentarios. El «vendor» es obligatorio; no dice nada nuevo. */
    fun opusTags(): ByteArray {
        val vendor = "PrivChat".toByteArray(Charsets.US_ASCII)
        return ByteBuffer.allocate(8 + 4 + vendor.size + 4).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusTags".toByteArray(Charsets.US_ASCII))
            .putInt(vendor.size)
            .put(vendor)
            .putInt(0)
            .array()
    }

    /**
     * Muestras a 48 kHz que dura un paquete Opus, leídas de su byte TOC
     * (RFC 6716 §3.1). Es lo que avanza el gránulo por paquete; contarlo del
     * paquete y no suponer 20 ms hace que la duración salga bien aunque el
     * codificador del fabricante use otra trama.
     */
    fun muestrasDePaquete(paquete: ByteArray): Int {
        if (paquete.isEmpty()) return 0
        val toc = paquete[0].toInt() and 0xFF
        val config = toc shr 3
        val duracionUs = when {
            config < 12 -> intArrayOf(10_000, 20_000, 40_000, 60_000)[config and 3]
            config < 16 -> intArrayOf(10_000, 20_000)[config and 1]
            else -> intArrayOf(2_500, 5_000, 10_000, 20_000)[config and 3]
        }
        val tramas = when (toc and 3) {
            0 -> 1
            1, 2 -> 2
            else -> if (paquete.size > 1) paquete[1].toInt() and 0x3F else 1
        }
        return (duracionUs.toLong() * tramas * TASA_GRANULO / 1_000_000).toInt()
    }

    /**
     * Escribe una página: cabecera de 27 bytes, tabla de segmentos y datos.
     * El CRC se calcula con su propio campo a cero y se pega después.
     */
    internal fun pagina(
        paquetes: List<ByteArray>,
        granulo: Long,
        serie: Int,
        numero: Int,
        bos: Boolean,
        eos: Boolean,
    ): ByteArray {
        val lacing = ArrayList<Int>()
        for (p in paquetes) {
            var n = p.size
            while (n >= 255) {
                lacing.add(255)
                n -= 255
            }
            lacing.add(n)
        }
        require(lacing.size <= 255) { "demasiados segmentos para una página Ogg" }
        val datos = paquetes.sumOf { it.size }
        val buf = ByteBuffer.allocate(27 + lacing.size + datos).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("OggS".toByteArray(Charsets.US_ASCII))
        buf.put(0) // versión del formato
        buf.put(((if (bos) BOS else 0) or (if (eos) EOS else 0)).toByte())
        buf.putLong(granulo)
        buf.putInt(serie)
        buf.putInt(numero)
        buf.putInt(0) // CRC, se rellena abajo
        buf.put(lacing.size.toByte())
        for (l in lacing) buf.put(l.toByte())
        for (p in paquetes) buf.put(p)
        val bytes = buf.array()
        ByteBuffer.wrap(bytes, 22, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(crc(bytes))
        return bytes
    }

    /** Lo que ocupará una página con estos paquetes, sin construirla. */
    internal fun tamanoPagina(paquetes: List<ByteArray>): Int {
        var segmentos = 0
        var datos = 0
        for (p in paquetes) {
            segmentos += p.size / 255 + 1
            datos += p.size
        }
        return 27 + segmentos + datos
    }
}

/**
 * Acumula paquetes Opus en un flujo Ogg en memoria.
 *
 * @param opusHead la cabecera que emite el codificador de Android (`csd-0`),
 *   que ya trae canales, pre-skip y tasa; si no la hay se construye una con
 *   el pre-skip por defecto de libopus.
 */
class MuxerOgg(
    canales: Int = 1,
    tasaEntrada: Int = 16_000,
    opusHead: ByteArray? = null,
) {
    private val salida = ByteArrayOutputStream()
    private val serie = Random.nextInt()
    private var numeroPagina = 0
    private var granulo = 0L
    private val pendientes = ArrayList<ByteArray>()
    private var segmentosPendientes = 0

    /** Pre-skip de la cabecera escrita: hace falta para calcular la duración. */
    val preSkip: Int

    var paquetes: Int = 0
        private set

    init {
        val cabecera = if (opusHead != null && LectorOgg.esOpusHead(opusHead)) {
            opusHead
        } else {
            Ogg.opusHead(canales, Ogg.PRE_SKIP_POR_DEFECTO, tasaEntrada)
        }
        preSkip = LectorOgg.preSkipDe(cabecera)
        escribir(listOf(cabecera), 0, bos = true, eos = false)
        escribir(listOf(Ogg.opusTags()), 0, bos = false, eos = false)
    }

    /**
     * Un paquete Opus más. Se vuelca una página cada [PAQUETES_POR_PAGINA]
     * (≈ 1 s a 20 ms por paquete) o antes si la tabla de segmentos se llena.
     */
    fun paquete(datos: ByteArray) {
        val segmentos = datos.size / 255 + 1
        if (segmentosPendientes + segmentos > 255) volcar(eos = false)
        pendientes.add(datos)
        segmentosPendientes += segmentos
        granulo += Ogg.muestrasDePaquete(datos)
        paquetes++
        if (pendientes.size >= PAQUETES_POR_PAGINA) volcar(eos = false)
    }

    /** Lo que ocupará el flujo si se cierra ahora mismo: lo escrito más la página pendiente. */
    fun tamanoSiCierra(): Int =
        salida.size() + if (pendientes.isEmpty()) Ogg.tamanoPagina(emptyList()) else Ogg.tamanoPagina(pendientes)

    /** Cierra el flujo (página final con EOS) y devuelve todos los bytes. */
    fun cerrar(): ByteArray {
        volcar(eos = true)
        return salida.toByteArray()
    }

    private fun volcar(eos: Boolean) {
        if (pendientes.isEmpty() && !eos) return
        escribir(pendientes.toList(), granulo, bos = false, eos = eos)
        pendientes.clear()
        segmentosPendientes = 0
    }

    private fun escribir(paquetes: List<ByteArray>, granulo: Long, bos: Boolean, eos: Boolean) {
        salida.write(Ogg.pagina(paquetes, granulo, serie, numeroPagina++, bos, eos))
    }

    private companion object {
        const val PAQUETES_POR_PAGINA = 50
    }
}

/**
 * Lo poco que la app lee de un Ogg: si es Opus y cuánto dura. La
 * decodificación es cosa de `MediaPlayer`; esto solo recorre cabeceras de
 * página, y por eso puede —y debe— ser inmune a la basura: los bytes vienen
 * del otro extremo del cable. Nunca lanza; ante algo que no cuadra devuelve 0.
 */
object LectorOgg {

    fun esOpusHead(bytes: ByteArray): Boolean =
        bytes.size >= 19 && String(bytes, 0, 8, Charsets.US_ASCII) == "OpusHead"

    /** Pre-skip de una cabecera OpusHead (sin signo, 16 bits). */
    fun preSkipDe(opusHead: ByteArray): Int =
        if (esOpusHead(opusHead)) {
            ((opusHead[11].toInt() and 0xFF) shl 8) or (opusHead[10].toInt() and 0xFF)
        } else {
            Ogg.PRE_SKIP_POR_DEFECTO
        }

    /** true si los bytes empiezan por una página Ogg cuyo primer paquete es OpusHead. */
    fun esOggOpus(bytes: ByteArray): Boolean {
        if (bytes.size < 27 + 1 + 19) return false
        if (!esCaptura(bytes, 0)) return false
        val segmentos = bytes[26].toInt() and 0xFF
        val inicio = 27 + segmentos
        if (segmentos < 1 || inicio + 19 > bytes.size) return false
        return String(bytes, inicio, 8, Charsets.US_ASCII) == "OpusHead"
    }

    /**
     * Duración en milisegundos, a partir del último gránulo menos el pre-skip
     * (RFC 7845 §4.1). 0 si el flujo no se entiende.
     */
    fun duracionMs(bytes: ByteArray): Int {
        var pos = 0
        var preSkip = -1
        var ultimoGranulo = 0L
        var paginas = 0
        while (pos + 27 <= bytes.size && paginas < MAX_PAGINAS) {
            if (!esCaptura(bytes, pos)) break
            val granulo = ByteBuffer.wrap(bytes, pos + 6, 8).order(ByteOrder.LITTLE_ENDIAN).long
            val segmentos = bytes[pos + 26].toInt() and 0xFF
            val inicioDatos = pos + 27 + segmentos
            if (inicioDatos > bytes.size) break
            var datos = 0
            for (i in 0 until segmentos) datos += bytes[pos + 27 + i].toInt() and 0xFF
            if (inicioDatos + datos > bytes.size) break
            if (paginas == 0) {
                if (datos < 19 || String(bytes, inicioDatos, 8, Charsets.US_ASCII) != "OpusHead") return 0
                preSkip = ((bytes[inicioDatos + 11].toInt() and 0xFF) shl 8) or (bytes[inicioDatos + 10].toInt() and 0xFF)
            }
            // -1 marca una página sin paquete completo; no cuenta.
            if (granulo > ultimoGranulo) ultimoGranulo = granulo
            paginas++
            pos = inicioDatos + datos
        }
        if (preSkip < 0) return 0
        val muestras = ultimoGranulo - preSkip
        if (muestras <= 0 || muestras > MAX_MUESTRAS) return 0
        return (muestras * 1000 / Ogg.TASA_GRANULO).toInt()
    }

    private fun esCaptura(bytes: ByteArray, pos: Int): Boolean =
        pos + 4 <= bytes.size &&
            bytes[pos] == 'O'.code.toByte() && bytes[pos + 1] == 'g'.code.toByte() &&
            bytes[pos + 2] == 'g'.code.toByte() && bytes[pos + 3] == 'S'.code.toByte()

    /** Un adjunto de 8 MB en páginas mínimas no llega ni de lejos; el tope corta bucles absurdos. */
    private const val MAX_PAGINAS = 1_000_000

    /** Un día de audio a 48 kHz. Más que eso no es una nota de voz, es basura. */
    private const val MAX_MUESTRAS = 48_000L * 3600 * 24
}
