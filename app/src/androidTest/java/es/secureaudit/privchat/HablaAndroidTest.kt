package es.secureaudit.privchat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.p2pmsg.traduccion.HablaNativa
import es.secureaudit.p2pmsg.traduccion.ModelosConocidos
import es.secureaudit.p2pmsg.traduccion.VozNativa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * La voz sintética **en Android**, con las bibliotecas del APK:
 * `libprivchat_habla.so` y la `libonnxruntime.so` de Maven Central
 * (docs/diseno-fdroid.md §5, C7). La gemela de `HablaNativaRealTest` del
 * escritorio: sintetiza y, con los modelos de Whisper, lo transcribe para
 * comprobar que se entiende.
 *
 * `am instrument -e habla_modelo <carpeta> [-e voz_modelos <carpeta>]`; deja
 * los WAV en la caché de la app. Sin el argumento solo comprueba que cargan.
 */
@RunWith(AndroidJUnit4::class)
class HablaAndroidTest {

    private val argumentos = InstrumentationRegistry.getArguments()

    private val enDisco = mapOf(
        ModelosConocidos.HABLA_JSON to "tts.json",
        ModelosConocidos.HABLA_INDICE to "unicode_indexer.bin",
        ModelosConocidos.HABLA_ESTILO to "voice.bin",
        ModelosConocidos.HABLA_DURACION to "duration_predictor.int8.onnx",
        ModelosConocidos.HABLA_TEXTO to "text_encoder.int8.onnx",
        ModelosConocidos.HABLA_VECTOR to "vector_estimator.int8.onnx",
        ModelosConocidos.HABLA_VOCODER to "vocoder.int8.onnx",
    )

    @Test
    fun laBibliotecaCarga() {
        assertTrue("libprivchat_habla.so no carga", HablaNativa.cargarBiblioteca())
        assertTrue(HablaNativa.conPaquete)
        assertTrue(HablaNativa.admite("es"))
    }

    @Test
    fun loSintetizadoSeEntiende() {
        val modelo = argumentos.getString("habla_modelo")
        assumeTrue("solo con -e habla_modelo", modelo != null)
        for (n in ModelosConocidos.HABLA_FICHEROS) {
            assertTrue(n, HablaNativa.poner(n, File(modelo!!, enDisco.getValue(n)).readBytes()))
        }
        val id = HablaNativa.cargar(4)
        assertTrue("el motor no cargó: ${HablaNativa.ultimoError}", id != 0L)
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val audios = try {
            listOf(
                "es" to "Buenos días. El tren sale a las ocho de la mañana.",
                "en" to "Good morning. The train leaves at eight o'clock.",
                "ru" to "Доброе утро. Поезд отправляется в восемь часов.",
            ).map { (idioma, texto) ->
                val t0 = System.nanoTime()
                val a = HablaNativa.sintetizar(id, texto, idioma)
                assertNotNull("no sintetizó en $idioma: ${HablaNativa.ultimoError}", a)
                val ms = (System.nanoTime() - t0) / 1_000_000
                val rms = sqrt(a!!.pcm.fold(0.0) { s, x -> s + x * x } / a.pcm.size)
                println(">>> habla [$idioma] ${a.pcm.size.toDouble() / a.frecuencia} s a ${a.frecuencia} Hz en $ms ms; rms $rms")
                assertTrue("silencio en $idioma", rms > 0.01)
                File(cache, "habla-$idioma.wav").writeBytes(wav(a.pcm, a.frecuencia))
                idioma to a
            }
        } finally {
            HablaNativa.soltar(id)
        }
        val modelos = argumentos.getString("voz_modelos") ?: return
        val v = VozNativa.cargar(File(modelos, "ggml-base-q5_1.bin").readBytes(), File(modelos, "ggml-silero-v5.1.2.bin").readBytes())
        assertTrue("Whisper no cargó", v != 0L)
        val esperado = mapOf("es" to listOf("tren"), "en" to listOf("train"), "ru" to listOf("поезд", "отправля"))
        try {
            for ((idioma, a) in audios) {
                val r = VozNativa.transcribir(v, a16k(a.pcm, a.frecuencia), null, 4)
                assertNotNull("no transcribió en $idioma", r)
                println(">>> vuelta [$idioma → ${r!!.idioma}] ${r.texto}")
                assertEquals(idioma, r.idioma)
                assertTrue("no se entiende en $idioma: ${r.texto}", esperado.getValue(idioma).any { it in r.texto.lowercase() })
            }
        } finally {
            VozNativa.soltar(v)
        }
    }

    private fun a16k(pcm: FloatArray, frecuencia: Int): FloatArray {
        val n = (pcm.size.toLong() * 16_000 / frecuencia).toInt()
        return FloatArray(n) { i ->
            val a = (i.toLong() * frecuencia / 16_000).toInt()
            val b = minOf(pcm.size, maxOf(a + 1, ((i + 1).toLong() * frecuencia / 16_000).toInt()))
            var s = 0f
            for (k in a until b) s += pcm[k]
            s / (b - a)
        }
    }

    private fun wav(pcm: FloatArray, hz: Int): ByteArray {
        val b = ByteBuffer.allocate(44 + pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + pcm.size * 2).put("WAVEfmt ".toByteArray()).putInt(16)
        b.putShort(1).putShort(1).putInt(hz).putInt(hz * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(pcm.size * 2)
        for (x in pcm) b.putShort((x.coerceIn(-1f, 1f) * 32767).toInt().toShort())
        return b.array()
    }
}
