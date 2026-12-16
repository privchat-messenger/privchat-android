package es.secureaudit.privchat

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * El compactador de MP4 (fallo 81): quita el relleno `free` de primer nivel
 * que deja el muxer de media3 y corrige `stco`/`co64` para que sigan
 * apuntando a los mismos bytes del `mdat`. Los ficheros se fabrican aquí
 * con la misma forma que deja `Mp4Writer`: `ftyp | moov | free | mdat` cuando
 * el moov cabe en el hueco reservado, y `ftyp | free | mdat | moov` cuando no.
 */
class Mp4Test {

    private fun caja(tipo: String, vararg partes: ByteArray): ByteArray {
        val cuerpo = partes.fold(ByteArray(0)) { a, b -> a + b }
        val b = ByteBuffer.allocate(8 + cuerpo.size)
        b.putInt(8 + cuerpo.size); b.put(tipo.toByteArray(Charsets.ISO_8859_1)); b.put(cuerpo)
        return b.array()
    }

    /** Un mdat con cabecera larga (size = 1 + largesize), como lo escribe media3. */
    private fun mdatLargo(datos: ByteArray): ByteArray {
        val b = ByteBuffer.allocate(16 + datos.size)
        b.putInt(1); b.put("mdat".toByteArray(Charsets.ISO_8859_1)); b.putLong((16 + datos.size).toLong()); b.put(datos)
        return b.array()
    }

    private fun stco(vararg offsets: Long): ByteArray {
        val b = ByteBuffer.allocate(8 + 4 * offsets.size)
        b.putInt(0); b.putInt(offsets.size); offsets.forEach { b.putInt(it.toInt()) }
        return caja("stco", b.array())
    }

    private fun co64(vararg offsets: Long): ByteArray {
        val b = ByteBuffer.allocate(8 + 8 * offsets.size)
        b.putInt(0); b.putInt(offsets.size); offsets.forEach { b.putLong(it) }
        return caja("co64", b.array())
    }

    private fun moov(vararg tablas: ByteArray): ByteArray =
        caja("moov", caja("mvhd", ByteArray(20)), caja("trak", caja("tkhd", ByteArray(12)), caja("mdia", caja("minf", caja("stbl", caja("stsd", ByteArray(8)), *tablas)))))

    private fun u32(b: ByteArray, p: Int): Long = ByteBuffer.wrap(b, p, 4).int.toLong() and 0xFFFF_FFFFL

    private fun tiposNivel1(b: ByteArray): List<String> {
        val tipos = ArrayList<String>(); var p = 0
        while (p < b.size) {
            var tam = u32(b, p); if (tam == 1L) tam = ByteBuffer.wrap(b, p + 8, 8).long
            tipos += String(b, p + 4, 4, Charsets.ISO_8859_1); p += tam.toInt()
        }
        return tipos
    }

    private fun buscar(b: ByteArray, tipo: String): Int {
        val patron = tipo.toByteArray(Charsets.ISO_8859_1)
        outer@ for (i in 0..b.size - 4) {
            for (j in 0 until 4) if (b[i + j] != patron[j]) continue@outer
            return i - 4
        }
        error("no hay $tipo")
    }

    @Test
    fun moovDelanteYRellenoDetras() {
        val ftyp = caja("ftyp", "isom".toByteArray(), ByteArray(4), "isom".toByteArray())
        val muestras = ByteArray(1000) { (it % 251).toByte() }
        val relleno = caja("free", ByteArray(400_000))
        // Los trozos empiezan en el mdat a 0 y a 500 bytes de sus datos.
        val moovSinOffsets = moov(stco(0, 0))
        val inicioMdat = ftyp.size + moovSinOffsets.size + relleno.size
        val datos0 = inicioMdat + 16L
        val fichero = ftyp + moov(stco(datos0, datos0 + 500)) + relleno + mdatLargo(muestras)

        assertEquals(400_008, Mp4.bytesDeRelleno(fichero))
        val limpio = Mp4.sinRelleno(fichero)

        assertEquals(fichero.size - 400_008, limpio.size)
        assertEquals(listOf("ftyp", "moov", "mdat"), tiposNivel1(limpio))
        val stco = buscar(limpio, "stco")
        val nuevo0 = u32(limpio, stco + 16); val nuevo1 = u32(limpio, stco + 20)
        assertEquals(nuevo0 + 500, nuevo1)
        // Los offsets nuevos apuntan a las mismas muestras.
        assertArrayEquals(muestras.copyOfRange(0, 500), limpio.copyOfRange(nuevo0.toInt(), nuevo0.toInt() + 500))
        assertArrayEquals(muestras.copyOfRange(500, 1000), limpio.copyOfRange(nuevo1.toInt(), nuevo1.toInt() + 500))
        assertEquals(0, Mp4.bytesDeRelleno(limpio))
    }

    @Test
    fun rellenoDelanteYMoovDetrasConCo64() {
        val ftyp = caja("ftyp", "isom".toByteArray(), ByteArray(4), "isom".toByteArray())
        val muestras = ByteArray(2000) { (it * 7 % 253).toByte() }
        val relleno = caja("free", ByteArray(400_000))
        val datos0 = (ftyp.size + relleno.size + 16).toLong()
        val fichero = ftyp + relleno + mdatLargo(muestras) + moov(co64(datos0, datos0 + 1200))

        val limpio = Mp4.sinRelleno(fichero)

        assertEquals(listOf("ftyp", "mdat", "moov"), tiposNivel1(limpio))
        val co64 = buscar(limpio, "co64")
        val nuevo0 = ByteBuffer.wrap(limpio, co64 + 16, 8).long
        val nuevo1 = ByteBuffer.wrap(limpio, co64 + 24, 8).long
        assertEquals(datos0 - relleno.size, nuevo0)
        assertArrayEquals(muestras.copyOfRange(1200, 2000), limpio.copyOfRange(nuevo1.toInt(), nuevo1.toInt() + 800))
    }

    @Test
    fun sinRellenoSeDevuelveElMismo() {
        val ftyp = caja("ftyp", ByteArray(8))
        val fichero = ftyp + moov(stco(100)) + mdatLargo(ByteArray(50))
        assertSame(fichero, Mp4.sinRelleno(fichero))
        assertEquals(0, Mp4.bytesDeRelleno(fichero))
    }

    @Test
    fun loQueNoSeEntiendeSeDevuelveIntacto() {
        val basura = ByteArray(300) { 0x42 }
        assertSame(basura, Mp4.sinRelleno(basura))
        // Una caja `free` suelta sin moov ni mdat tampoco se toca.
        val soloFree = caja("ftyp", ByteArray(8)) + caja("free", ByteArray(64))
        assertSame(soloFree, Mp4.sinRelleno(soloFree))
        // Y un fichero con las cajas mal medidas.
        val roto = caja("ftyp", ByteArray(8)) + caja("free", ByteArray(64)).copyOf(40)
        assertSame(roto, Mp4.sinRelleno(roto))
    }
}
