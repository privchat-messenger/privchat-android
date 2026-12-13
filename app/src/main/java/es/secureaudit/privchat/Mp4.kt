package es.secureaudit.privchat

/**
 * Compactar un MP4: quitar las cajas `free` de primer nivel y corregir los
 * desplazamientos de las tablas de trozos para que sigan apuntando a los
 * mismos bytes.
 *
 * **Por qué existe (fallo 81).** CameraX 1.6 escribe el MP4 con el muxer de
 * media3, y ese muxer reserva **400 000 bytes** de relleno detrás del `ftyp`
 * (`Mp4Writer.DEFAULT_MOOV_BOX_SIZE_BYTES`) para poder dejar el `moov` al
 * principio y que el fichero sea «streamable». Al terminar escribe el `moov`
 * en ese hueco y lo que sobra se queda como una caja `free` de ceros; si el
 * `moov` no cabe, va al final y los 400 000 bytes enteros se quedan de
 * relleno. El tope de tamaño de la grabadora cuenta solo las muestras
 * codificadas, así que un clip que la grabadora corta en 950 000 bytes sale
 * del muxer con unos 1 350 000: la historia (un fragmento de 1 MB, `Reels`)
 * no cabía nunca en un teléfono de verdad, y cada videomensaje llevaba
 * 400 KB de ceros cifrados por el cable. No hay forma pública de pedirle a
 * CameraX otro muxer ni de quitarle el relleno, así que se quita aquí.
 *
 * Lo que hace: recorre las cajas de primer nivel (`ftyp`, `free`, `moov`,
 * `mdat`…), deja fuera las `free`/`skip` de primer nivel y, en el `moov`, a
 * cada entrada de `stco`/`co64` (los únicos desplazamientos absolutos de un
 * MP4 no fragmentado) le resta lo que se ha quitado por delante. Todo lo
 * demás se copia tal cual. Si el fichero no se entiende, se devuelve intacto:
 * peor que un clip con relleno solo sería un clip que no se reproduce.
 */
object Mp4 {
    private const val CABECERA = 8
    private val CONTENEDORES = setOf("moov", "trak", "mdia", "minf", "stbl")
    private val RELLENO = setOf("free", "skip")

    /** Bytes que sobran en [mp4] por relleno de primer nivel (0 si no hay). */
    fun bytesDeRelleno(mp4: ByteArray): Int =
        runCatching { cajas(mp4, 0, mp4.size).filter { it.tipo in RELLENO }.sumOf { it.tamano } }.getOrDefault(0)

    /** El mismo vídeo sin relleno, o el original si no hay relleno o no se entiende. */
    fun sinRelleno(mp4: ByteArray): ByteArray = runCatching { compactar(mp4) ?: mp4 }.getOrDefault(mp4)

    private class Caja(val inicio: Int, val fin: Int, val tipo: String, val cabecera: Int) {
        val tamano get() = fin - inicio
        val cuerpo get() = inicio + cabecera
    }

    /** Las cajas seguidas entre [desde] y [hasta]; falla si no cuadran exactamente. */
    private fun cajas(b: ByteArray, desde: Int, hasta: Int): List<Caja> {
        val lista = ArrayList<Caja>()
        var p = desde
        while (p < hasta) {
            require(p + CABECERA <= hasta) { "cabecera cortada en $p" }
            var tamano = u32(b, p)
            var cabecera = CABECERA
            val tipo = String(b, p + 4, 4, Charsets.ISO_8859_1)
            when (tamano) {
                1L -> {
                    require(p + 16 <= hasta) { "largesize cortado en $p" }
                    tamano = u64(b, p + 8)
                    cabecera = 16
                }
                0L -> tamano = (hasta - p).toLong()
            }
            require(tamano >= cabecera && p + tamano <= hasta) { "caja $tipo fuera del fichero" }
            lista += Caja(p, (p + tamano).toInt(), tipo, cabecera)
            p += tamano.toInt()
        }
        return lista
    }

    private fun compactar(b: ByteArray): ByteArray? {
        val nivel1 = cajas(b, 0, b.size)
        val relleno = nivel1.filter { it.tipo in RELLENO }
        if (relleno.isEmpty()) return null
        if (nivel1.none { it.tipo == "moov" } || nivel1.none { it.tipo == "mdat" }) return null
        val salida = ByteArray(b.size - relleno.sumOf { it.tamano })
        var q = 0
        for (c in nivel1) {
            if (c.tipo in RELLENO) continue
            System.arraycopy(b, c.inicio, salida, q, c.tamano)
            if (c.tipo == "moov") corregirHijos(salida, q + c.cabecera, q + c.tamano, relleno)
            q += c.tamano
        }
        check(q == salida.size)
        return salida
    }

    /** Cuánto se ha quitado por delante de la posición [v] del fichero original. */
    private fun desplazamiento(v: Long, relleno: List<Caja>): Long =
        relleno.filter { it.inicio < v }.sumOf { it.tamano }.toLong()

    private fun corregirHijos(s: ByteArray, desde: Int, hasta: Int, relleno: List<Caja>) {
        for (c in cajas(s, desde, hasta)) {
            when (c.tipo) {
                "stco" -> {
                    val n = u32(s, c.cuerpo + 4).toInt()
                    require(c.cuerpo + 8 + 4L * n <= c.fin) { "stco cortado" }
                    for (i in 0 until n) {
                        val pos = c.cuerpo + 8 + 4 * i
                        val v = u32(s, pos)
                        escribirU32(s, pos, v - desplazamiento(v, relleno))
                    }
                }
                "co64" -> {
                    val n = u32(s, c.cuerpo + 4).toInt()
                    require(c.cuerpo + 8 + 8L * n <= c.fin) { "co64 cortado" }
                    for (i in 0 until n) {
                        val pos = c.cuerpo + 8 + 8 * i
                        val v = u64(s, pos)
                        escribirU64(s, pos, v - desplazamiento(v, relleno))
                    }
                }
                in CONTENEDORES -> corregirHijos(s, c.cuerpo, c.fin, relleno)
            }
        }
    }

    private fun u32(b: ByteArray, p: Int): Long =
        ((b[p].toLong() and 0xFF) shl 24) or ((b[p + 1].toLong() and 0xFF) shl 16) or
            ((b[p + 2].toLong() and 0xFF) shl 8) or (b[p + 3].toLong() and 0xFF)

    private fun u64(b: ByteArray, p: Int): Long = (u32(b, p) shl 32) or u32(b, p + 4)

    private fun escribirU32(b: ByteArray, p: Int, v: Long) {
        require(v in 0..0xFFFF_FFFFL) { "desplazamiento fuera de rango" }
        b[p] = (v shr 24).toByte(); b[p + 1] = (v shr 16).toByte()
        b[p + 2] = (v shr 8).toByte(); b[p + 3] = v.toByte()
    }

    private fun escribirU64(b: ByteArray, p: Int, v: Long) {
        require(v >= 0) { "desplazamiento fuera de rango" }
        escribirU32(b, p, v ushr 32); escribirU32(b, p + 4, v and 0xFFFF_FFFFL)
    }
}
