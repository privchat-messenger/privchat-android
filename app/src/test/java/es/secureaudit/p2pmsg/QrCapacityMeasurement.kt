package es.secureaudit.p2pmsg

import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.protocol.Invitation
import es.secureaudit.privchat.ui.QrLuminanceDecoder
import es.secureaudit.privchat.ui.encodeQr
import org.junit.Test
import java.util.Base64
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Utilidad de desarrollo: mide hasta donde aguanta el QR de la invitacion.
 *
 * La pregunta que responde es la de PQXDH. Anadir una clave de encapsulacion
 * ML-KEM al bundle de prekeys engorda la invitacion, la invitacion viaja en un
 * QR, y ese QR se lee desde la pantalla de otro movil con la camara analizando
 * a 640x480 (CameraX por defecto, ver ScanQrScreen). Lo que se mide aqui es
 * cuantos pixeles de fotograma necesita cada tamano de invitacion para
 * decodificarse de forma fiable, usando el decodificador real de la app.
 *
 * No es un test del comportamiento: solo corre con -Dprivchat.qrCapacity=1.
 */
class QrCapacityMeasurement {

    /** Repeticiones por punto de medida. */
    private val MUESTRAS = 40

    /** Exito exigido para dar por buena una talla. */
    private val UMBRAL = 0.99

    /**
     * Tamanos de clave publica de encapsulacion, en bytes, segun FIPS 203.
     * PQXDH tal como lo despliega Signal usa ML-KEM-768.
     */
    private val VARIANTES = listOf(
        "X3DH actual" to 0,
        "+ ML-KEM-512" to 800,
        "+ ML-KEM-768 (PQXDH)" to 1184,
        "+ ML-KEM-1024" to 1568,
    )

    /**
     * Desenfoque en PIXELES DE CAMARA (sigma de la gaussiana), no en modulos.
     *
     * La distincion no es cosmetica. Escalarlo al tamano del modulo —como hacia
     * la primera version— hace que los codigos densos reciban menos desenfoque
     * absoluto que los ligeros, y produce una tabla imposible: PQXDH con 2,86
     * px/modulo sacaba 100% donde X3DH con 5,61 sacaba 83%. El desenfoque es
     * una propiedad de la optica y del enfoque, y no sabe que le estas
     * apuntando: son los mismos pixeles borrosos para todos los codigos.
     *
     * El de 0 no es un escenario real: es el control que valida el banco.
     */
    private val DESENFOQUES = listOf(
        0.0f to "ideal (control)",
        0.5f to "camara nitida",
        1.0f to "enfoque tipico",
        1.5f to "enfoque pobre",
    )

    /**
     * Busca una invitacion REAL que el detector normal de ZXing no encuentre.
     *
     * Corre con -PqrFixture=1. Existe porque el fixture de
     * `QrDecodingTest` se busco sobre invitaciones de la version 2 (~500
     * caracteres, QR version 15) y PQXDH las llevo a ~2200 caracteres y version
     * 34: el patron de fallo del detector no tiene por que ser el mismo, asi
     * que el fixture hay que rehacerlo, no adaptarlo.
     */
    /**
     * Compara meter la invitacion en el QR como base64 o como bytes crudos.
     *
     * El QR tiene modo binario: no hace falta pasar por base64, que desperdicia
     * un 25% (6 bits utiles por cada caracter de 8). El texto para copiar y
     * pegar seguiria siendo base64; solo cambiaria lo que se mete en el codigo.
     */
    /** Modulos por tamano de carga, para decidir que sacar del QR. */
    @Test
    fun modulosPorTamano() {
        if (System.getProperty("privchat.qrSizes") == null) return
        println()
        println("%8s %9s %9s %16s %16s".format("bytes", "modulos", "version", "px/mod 1080@45%", "px/mod 1080@60%"))
        println("-".repeat(64))
        for (n in listOf(120, 150, 200, 260, 340, 410, 500, 700, 1000, 1290, 1656)) {
            val contenido = String(ByteArray(n) { (it % 251).toByte() }, Charsets.ISO_8859_1)
            val m = encodeQr(contenido).width
            println(
                "%8d %9d %9d %16.2f %16.2f".format(
                    n, m, (m - 19) / 4,
                    (1080.0 * 0.45 * 240 / 260) / m,
                    (1080.0 * 0.60 * 240 / 260) / m,
                ),
            )
        }
        println()
    }

    @Test
    fun compararBase64ContraBytesCrudos() {
        if (System.getProperty("privchat.qrBytes") == null) return
        println()
        println("%-14s %8s %9s %8s %14s".format("codificacion", "tamano", "modulos", "version", "px/mod 1080p@45%"))
        println("-".repeat(60))
        val texto = invitacion(0, Random(1))
        for ((nombre, contenido) in listOf(
            "base64" to texto,
            "bytes crudos" to String(Base64.getUrlDecoder().decode(texto), Charsets.ISO_8859_1),
        )) {
            val m = encodeQr(contenido).width
            println(
                "%-14s %8d %9d %8d %14.2f".format(
                    nombre, contenido.length, m, (m - 19) / 4, (1080.0 * 0.45 * 240 / 260) / m,
                ),
            )
        }
        println()
    }

    @Test
    fun buscarInvitacionQueElDetectorNoEncuentra() {
        if (System.getProperty("privchat.qrFixture") == null) return

        val lector = com.google.zxing.qrcode.QRCodeReader()
        var probadas = 0
        for (semilla in 1..400) {
            val texto = invitacion(0, Random(semilla.toLong()))
            probadas++
            val matriz = encodeQr(texto)
            val esc = 6
            val w = matriz.width * esc
            val data = ByteArray(w * w)
            for (y in 0 until w) for (x in 0 until w) {
                data[y * w + x] = if (matriz.get(x / esc, y / esc)) 0 else 0xFF.toByte()
            }
            val fuente = com.google.zxing.PlanarYUVLuminanceSource(data, w, w, 0, 0, w, w, false)
            val encontrado = try {
                lector.decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(fuente)))
                true
            } catch (e: Exception) {
                false
            } finally {
                lector.reset()
            }
            if (!encontrado) {
                println()
                println("=== INVITACION QUE EL DETECTOR NORMAL NO ENCUENTRA ===")
                println("semilla=$semilla  probadas=$probadas  modulos=${matriz.width}  chars=${texto.length}")
                println(texto)
                println("=== fin ===")
                return
            }
        }
        println("Ninguna de las $probadas invitaciones se le resistio al detector normal.")
    }

    @Test
    fun medirCapacidadDelQr() {
        if (System.getProperty("privchat.qrCapacity") == null) return

        println()
        println("=".repeat(74))
        println("CAPACIDAD DEL QR DE INVITACION")
        println("Camara 640x480 (CameraX por defecto). Decodificador real de la app.")
        println("=".repeat(74))

        val muestrasPor = VARIANTES.associate { (nombre, extra) ->
            nombre to (1..MUESTRAS).map { invitacion(extra, Random(it.toLong())) }
        }

        println()
        println("%-24s %7s %8s %9s %8s".format("variante", "bytes", "base64", "modulos", "version"))
        println("-".repeat(74))
        for ((nombre, _) in VARIANTES) {
            val m = muestrasPor.getValue(nombre)
            val bytes = Base64.getUrlDecoder().decode(m.first().take(m.first().length / 4 * 4)).size
            val modulos = encodeQr(m.first()).width
            println(
                "%-24s %7d %8d %9d %8d".format(
                    nombre, bytes, m.first().length, modulos, (modulos - 19) / 4,
                ),
            )
        }

        // --- diagnostico: round-trip puro, 8 px por modulo, sin degradar ---
        println()
        println("ROUND-TRIP PURO (8 px/modulo, sin desenfoque ni ruido, sin borde)")
        println("%8s %8s %8s %8s".format("bytes", "chars", "modulos", "exito"))
        for (extra in listOf(0, 800, 1184, 1568)) {
            val m = (1..20).map { invitacion(extra, Random(it.toLong() * 7)) }
            val modulos = encodeQr(m.first()).width
            var ok = 0
            for (texto in m) {
                val mat = encodeQr(texto)
                val esc = 8
                val w = mat.width * esc
                val data = ByteArray(w * w)
                for (y in 0 until w) for (x in 0 until w) {
                    data[y * w + x] = if (mat.get(x / esc, y / esc)) 0 else 0xFF.toByte()
                }
                if (QrLuminanceDecoder().decode(data, w, w, w) == texto) ok++
            }
            println("%8d %8d %8d %7d%%".format(extra, m.first().length, modulos, ok * 100 / m.size))
        }

        println()
        println("PX POR MODULO segun la resolucion de ImageAnalysis")
        println("Geometria pura, sin simulacion: (alto * 240/260) / modulos, con la")
        println("tarjeta del QR llenando el alto del fotograma. Por debajo de ~3 px")
        println("por modulo no hay decodificador fiable; ~4 es donde se quiere estar.")
        println()
        val alturas = listOf(480 to "640x480 (actual)", 720 to "1280x720", 1080 to "1920x1080")
        print("%-24s".format("variante"))
        for ((_, etq) in alturas) print(" %20s".format(etq))
        println()
        println("-".repeat(24 + 21 * alturas.size))
        for ((nombre, _) in VARIANTES) {
            val n = encodeQr(muestrasPor.getValue(nombre).first()).width
            print("%-24s".format(nombre))
            for ((alto, _) in alturas) print(" %20.2f".format((alto.toDouble() * 240 / 260) / n))
            println()
        }

        println()
        println("TASA DE EXITO MEDIDA (tarjeta llenando el fotograma, enfoque tipico)")
        println("Los valores marginales son ruidosos: el banco no es fiable cerca del")
        println("umbral. Sirven para la tendencia, no como cifra exacta.")
        println()
        print("%-24s".format("variante"))
        for ((_, etq) in alturas) print(" %20s".format(etq))
        println()
        println("-".repeat(24 + 21 * alturas.size))
        for ((nombre, _) in VARIANTES) {
            val m = muestrasPor.getValue(nombre)
            print("%-24s".format(nombre))
            for ((alto, _) in alturas) print(" %19.0f%%".format(tasaExito(m, alto, 1.0f) * 100))
            println()
        }
        println()
    }

    private data class Fila(
        val nombre: String,
        val bytes: Int,
        val base64: Int,
        val modulos: Int,
        val version: Int,
        val minimo: Int?,
    )

    /**
     * Invitacion real con [extra] bytes de mas.
     *
     * El relleno se anade al texto base64 ya codificado, no a un campo de la
     * invitacion: los campos de nombre y direccion llevan longitud de 1 byte y
     * truncan a 255, que fue lo que hizo salir identicas las tres variantes en
     * la primera version de esta medida. Lo que se mide es el QR, y a un QR le
     * da igual que byte es cual: solo cuenta cuantos hay.
     */
    private fun invitacion(extra: Int, rnd: Random): String {
        val peer = IdentityKeyPair.generate()
        val base = Invitation.encode(
            rnd.nextBytes(16).joinToString("") { "%02x".format(it) },
            "loopback://${peer.peerId}",
            "Ana",
            PrekeyBundle.generate(peer).bundle,
        )
        if (extra == 0) return base
        val alfabeto = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val chars = (extra * 4 + 2) / 3   // bytes -> caracteres base64
        return base + (1..chars).map { alfabeto[rnd.nextInt(alfabeto.length)] }.joinToString("")
    }

    /** Busca por biseccion el lado minimo que decodifica por encima del umbral. */
    private fun buscarMinimo(muestras: List<String>, desenfoque: Float): Int? {
        if (tasaExito(muestras, 640, desenfoque) < UMBRAL) return null
        var falla = 40
        var pasa = 640
        while (pasa - falla > 4) {
            val medio = (pasa + falla) / 2
            if (tasaExito(muestras, medio, desenfoque) >= UMBRAL) pasa = medio else falla = medio
        }
        return pasa
    }

    private fun tasaExito(muestras: List<String>, lado: Int, desenfoque: Float): Double {
        var ok = 0
        for (texto in muestras) {
            val (data, w, h) = capturar(texto, lado, desenfoque)
            if (QrLuminanceDecoder().decode(data, w, h, w) == texto) ok++
        }
        return ok.toDouble() / muestras.size
    }

    /**
     * Simula el fotograma de la camara apuntando a la tarjeta del QR.
     *
     * Reproduce la geometria de [QrCode]: caja de 260.dp con fondo blanco y
     * 10.dp de relleno, o sea el codigo ocupa 240/260 del lado y el resto es
     * zona de silencio.
     *
     * El codigo se dibuja primero a escala entera y luego se reduce
     * promediando por area, que es lo que hace un sensor: cada pixel integra la
     * luz que le cae encima. La primera version de esta funcion muestreaba por
     * vecino mas cercano y producia resultados imposibles —0% de exito para un
     * QR mas pequeno que otro que daba 90%—, porque a 3,8 px por modulo el
     * vecino mas cercano se come modulos enteros. Ese artefacto era del banco
     * de pruebas, no del QR.
     */
    private fun capturar(texto: String, lado: Int, desenfoquePx: Float): Triple<ByteArray, Int, Int> {
        val matriz = encodeQr(texto)
        val n = matriz.width
        val contenido = lado * 240 / 260
        val borde = (lado - contenido) / 2

        // Lienzo a escala entera MUY por encima del destino. Fija, no derivada
        // del tamano de destino: con una escala ajustada (3-5 px por modulo en
        // origen) el promediado por area sigue aliaseando, y eso produjo una
        // medida sin sentido —0% de exito a 155 modulos y 93% a 171—. A 12 px
        // por modulo en origen, cada pixel de destino promedia decenas de
        // muestras y el artefacto desaparece.
        //
        // Y tiene que crecer con el destino: con una escala fija de 12, un
        // fotograma de 1080 px pedia mas pixeles de los que tenia el lienzo de
        // origen (12*79 = 948 < 996) y el promediado degeneraba en vecino mas
        // cercano, haciendo que 1080 midiera PEOR que 480.
        val escala = ((contenido + n - 1) / n + 8).coerceAtLeast(12)
        val alto = n * escala
        val grande = FloatArray(alto * alto)
        for (y in 0 until alto) {
            for (x in 0 until alto) {
                grande[y * alto + x] = if (matriz.get(x / escala, y / escala)) 0f else 255f
            }
        }

        // Reduccion por area: cada pixel destino promedia su huella en origen.
        val gris = FloatArray(lado * lado) { 255f }
        for (py in 0 until contenido) {
            val y0 = py * alto / contenido
            val y1 = ((py + 1) * alto / contenido).coerceAtLeast(y0 + 1)
            for (px in 0 until contenido) {
                val x0 = px * alto / contenido
                val x1 = ((px + 1) * alto / contenido).coerceAtLeast(x0 + 1)
                var acc = 0f
                var cuenta = 0
                for (y in y0 until y1) for (x in x0 until x1) {
                    acc += grande[y * alto + x]; cuenta++
                }
                gris[(py + borde) * lado + (px + borde)] = acc / cuenta
            }
        }

        val suave = desenfocar(gris, lado, desenfoquePx)

        val rnd = Random(texto.hashCode() * 31L + lado)
        val out = ByteArray(lado * lado)
        for (i in out.indices) {
            val ruido = if (desenfoquePx == 0f) 0f else (rnd.nextFloat() - 0.5f) * 24f
            out[i] = (suave[i] + ruido).coerceIn(0f, 255f).toInt().toByte()
        }
        return Triple(out, lado, lado)
    }

    /** Gaussiana separable. */
    private fun desenfocar(src: FloatArray, lado: Int, sigma: Float): FloatArray {
        if (sigma < 0.35f) return src
        val r = (sigma * 3).toInt().coerceAtLeast(1)
        val k = FloatArray(2 * r + 1)
        var suma = 0f
        for (i in -r..r) {
            k[i + r] = exp(-(i * i) / (2f * sigma * sigma))
            suma += k[i + r]
        }
        for (i in k.indices) k[i] /= suma

        val tmp = FloatArray(src.size)
        for (y in 0 until lado) for (x in 0 until lado) {
            var acc = 0f
            for (i in -r..r) acc += k[i + r] * src[y * lado + (x + i).coerceIn(0, lado - 1)]
            tmp[y * lado + x] = acc
        }
        val dst = FloatArray(src.size)
        for (y in 0 until lado) for (x in 0 until lado) {
            var acc = 0f
            for (i in -r..r) acc += k[i + r] * tmp[(y + i).coerceIn(0, lado - 1) * lado + x]
            dst[y * lado + x] = acc
        }
        return dst
    }
}
