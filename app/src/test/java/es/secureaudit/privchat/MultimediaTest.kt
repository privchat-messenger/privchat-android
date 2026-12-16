package es.secureaudit.privchat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fallo 109 (17-10-2026, visto con dos teléfonos reales y dos nodos MeshCore):
 * la nota de voz Codec2 de la malla llega como adjunto `nota-voz-<id>.c2` y la
 * burbuja la elige [Multimedia.esAudio]; la 2.20.0 no conocía `c2` y la pintaba
 * como archivo («tocar para abrir»), sin poder escucharla.
 */
class MultimediaTest {
    @Test
    fun la_nota_codec2_de_la_malla_es_audio() {
        assertTrue(Multimedia.esAudio("nota-voz-4adc306a60c9.c2"))
        assertTrue(GrabadoraVoz.esNota("nota-voz-4adc306a60c9.c2"))
        assertTrue(Multimedia.esAudio("nota-voz-20261017-122145.opus"))
    }

    @Test
    fun un_archivo_cualquiera_no_es_audio() {
        assertFalse(Multimedia.esAudio("documento.pdf"))
        assertFalse(GrabadoraVoz.esNota("foto.c2.jpg"))
    }
}
