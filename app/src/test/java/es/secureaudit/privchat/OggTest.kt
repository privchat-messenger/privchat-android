package es.secureaudit.privchat

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * El muxer y el lector de Ogg de los clips de voz a pulsar
 * (docs/diseno-videollamadas.md §7.2 y §10, fase 1, criterio 1).
 *
 * Sin codificador: aqui los paquetes Opus son sinteticos (un byte TOC valido
 * y relleno). Lo que se comprueba es el contenedor —paginas, CRC, granulos,
 * banderas— y el invariante de tamaño del que depende que un clip viaje en
 * el bucket de 16 KB y no en el de 256 KB.
 */
class OggTest {

    /** TOC de SILK banda ancha, 20 ms, una trama: config 9, s=0, c=0. */
    private val TOC_WB_20MS = 0x48.toByte()

    private fun paquete(bytes: Int, toc: Byte = TOC_WB_20MS): ByteArray =
        ByteArray(bytes) { if (it == 0) toc else (it * 7).toByte() }

    private fun clip(paquetes: Int, bytesPorPaquete: Int = 30): ByteArray {
        val m = MuxerOgg(1, 16_000)
        repeat(paquetes) { m.paquete(paquete(bytesPorPaquete)) }
        return m.cerrar()
    }

    /** Recorre las paginas comprobando captura y CRC; devuelve (paginas, banderas). */
    private fun paginas(bytes: ByteArray): List<Pair<Int, Long>> {
        val salida = mutableListOf<Pair<Int, Long>>()
        var pos = 0
        while (pos < bytes.size) {
            assertEquals("captura en $pos", "OggS", String(bytes, pos, 4, Charsets.US_ASCII))
            val flags = bytes[pos + 5].toInt() and 0xFF
            val granulo = ByteBuffer.wrap(bytes, pos + 6, 8).order(ByteOrder.LITTLE_ENDIAN).long
            val crcLeido = ByteBuffer.wrap(bytes, pos + 22, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val segmentos = bytes[pos + 26].toInt() and 0xFF
            var datos = 0
            for (i in 0 until segmentos) datos += bytes[pos + 27 + i].toInt() and 0xFF
            val fin = pos + 27 + segmentos + datos
            val copia = bytes.copyOfRange(pos, fin)
            ByteBuffer.wrap(copia, 22, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(0)
            assertEquals("CRC de la pagina en $pos", crcLeido, Ogg.crc(copia))
            salida.add(flags to granulo)
            pos = fin
        }
        return salida
    }

    @Test
    fun elFlujoEmpiezaPorOpusHeadConBosYAcabaConEos() {
        val bytes = clip(paquetes = 120) // 2,4 s
        assertTrue(LectorOgg.esOggOpus(bytes))
        val p = paginas(bytes)
        // OpusHead, OpusTags, 50 + 50 + 20 paquetes → 3 paginas de datos.
        assertEquals(5, p.size)
        assertEquals("BOS solo en la primera", 0x02, p[0].first)
        assertEquals(0L, p[0].second)
        assertEquals(0, p[1].first)
        assertEquals("EOS solo en la ultima", 0x04, p.last().first)
        // 120 paquetes × 960 muestras a 48 kHz.
        assertEquals(120L * 960, p.last().second)
    }

    @Test
    fun laDuracionSaleDelGranuloMenosElPreSkip() {
        val bytes = clip(paquetes = 400) // 8,0 s
        val esperado = (400L * 960 - Ogg.PRE_SKIP_POR_DEFECTO) * 1000 / 48_000
        assertEquals(esperado.toInt(), LectorOgg.duracionMs(bytes))
        assertEquals(7993, LectorOgg.duracionMs(bytes))
    }

    @Test
    fun laCabeceraDelCodificadorSeRespeta() {
        val head = Ogg.opusHead(canales = 1, preSkip = 120, tasaEntrada = 16_000)
        val m = MuxerOgg(1, 16_000, head)
        repeat(50) { m.paquete(paquete(30)) }
        val bytes = m.cerrar()
        assertEquals(120, m.preSkip)
        assertEquals(((50L * 960 - 120) * 1000 / 48_000).toInt(), LectorOgg.duracionMs(bytes))
        // Una csd-0 que no sea OpusHead se ignora y se pone la de libopus.
        val otro = MuxerOgg(1, 16_000, byteArrayOf(1, 2, 3))
        assertEquals(Ogg.PRE_SKIP_POR_DEFECTO, otro.preSkip)
    }

    @Test
    fun elTamanoAnunciadoAntesDeCerrarEsElReal() {
        // Es el invariante del que depende el tope de 16 000 bytes: la
        // grabadora pregunta cuanto ocupara si cierra ahora, y la respuesta
        // no puede quedarse corta.
        for (n in listOf(1, 7, 49, 50, 51, 133, 400)) {
            val m = MuxerOgg(1, 16_000)
            repeat(n) { m.paquete(paquete(31)) }
            val anunciado = m.tamanoSiCierra()
            val real = m.cerrar().size
            assertEquals("con $n paquetes", real, anunciado)
        }
    }

    @Test
    fun diezSegundosCabenEn16KBYDiezMinutosEnUnSoloPaqueteDe1MB() {
        // 12 kbit/s → 30 bytes cada 20 ms. Son los dos topes que dan sentido
        // a la nota en Opus: la corta viaja en el cuanto de 16 KB y la de
        // diez minutos (GrabadoraVoz.MAX_SEGUNDOS) en UN paquete de 1 MB, no
        // en dos fragmentos.
        val nombre = 2 + GrabadoraVoz.nombreNota().toByteArray().size
        val corta = clip(paquetes = 10 * 50, bytesPorPaquete = 30)
        assertTrue("${corta.size} bytes", nombre + corta.size <= 16 * 1024 - 26)
        val larga = clip(paquetes = GrabadoraVoz.MAX_SEGUNDOS * 50, bytesPorPaquete = 30)
        assertTrue("${larga.size} bytes", nombre + larga.size <= 1024 * 1024 - 26)
        val esperado = ((GrabadoraVoz.MAX_SEGUNDOS * 50L * 960 - Ogg.PRE_SKIP_POR_DEFECTO) * 1000 / 48_000).toInt()
        assertEquals(esperado, LectorOgg.duracionMs(larga)) // 600 s menos el pre-skip
        assertEquals(LectorOgg.duracionMs(larga), GrabadoraVoz.duracionMs(larga))
    }

    @Test
    fun unPaqueteLargoSePartEnSegmentosDe255() {
        val m = MuxerOgg(1, 16_000)
        m.paquete(paquete(300))
        m.paquete(paquete(255)) // multiplo exacto: termina con un segmento de 0
        val bytes = m.cerrar()
        val p = paginas(bytes)
        assertEquals(3, p.size)
        // La pagina de datos: 27 + 4 segmentos (255,45,255,0) + 555 bytes.
        val inicio = bytes.size - (27 + 4 + 555)
        assertEquals("OggS", String(bytes, inicio, 4, Charsets.US_ASCII))
        assertEquals(4, bytes[inicio + 26].toInt() and 0xFF)
    }

    @Test
    fun elGranuloSigueAlTocDelPaquete() {
        assertEquals(960, Ogg.muestrasDePaquete(byteArrayOf(0x48))) // SILK WB 20 ms
        assertEquals(2880, Ogg.muestrasDePaquete(byteArrayOf(0x58))) // SILK WB 60 ms
        assertEquals(480, Ogg.muestrasDePaquete(byteArrayOf(0x40))) // SILK WB 10 ms
        assertEquals(960 * 2, Ogg.muestrasDePaquete(byteArrayOf(0x49))) // dos tramas de 20 ms
        assertEquals(120, Ogg.muestrasDePaquete(byteArrayOf(0x80.toByte()))) // CELT NB 2,5 ms
        assertEquals(960 * 3, Ogg.muestrasDePaquete(byteArrayOf(0x4B, 0x03))) // codigo 3: 3 tramas
        assertEquals(0, Ogg.muestrasDePaquete(ByteArray(0)))
    }

    @Test
    fun elLectorDevuelveCeroAnteLoQueNoEsOggOpus() {
        assertEquals(0, LectorOgg.duracionMs(ByteArray(0)))
        assertEquals(0, LectorOgg.duracionMs("hola que tal".toByteArray()))
        assertFalse(LectorOgg.esOggOpus("OggS".toByteArray()))
        // Un Ogg valido cuyo primer paquete no es OpusHead (Vorbis, por ejemplo).
        val m = MuxerOgg(1, 16_000)
        val bytes = m.cerrar()
        val roto = bytes.copyOf()
        val inicioDatos = 27 + (roto[26].toInt() and 0xFF)
        roto[inicioDatos] = 'V'.code.toByte()
        assertEquals(0, LectorOgg.duracionMs(roto))
        assertFalse(LectorOgg.esOggOpus(roto))
        // Truncado a media pagina: lo que se pueda leer, sin excepcion.
        val bueno = clip(120)
        assertEquals(LectorOgg.duracionMs(bueno.copyOf(bueno.size / 2)) >= 0, true)
    }

    @Test
    fun elCrcEsElDeOgg() {
        // Vector conocido: CRC-32/MPEG-2 sin XOR final ni reflexion sobre
        // "123456789" con inicio 0 es 0x89A1897F.
        assertEquals(0x89A1897F.toInt(), Ogg.crc("123456789".toByteArray()))
        assertArrayEquals(
            "OpusHead".toByteArray(),
            Ogg.opusHead(1, 312, 16_000).copyOf(8),
        )
    }
}
