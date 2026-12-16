package es.secureaudit.privchat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.p2pmsg.transport.ArtiNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * El hallazgo **A-1** de `auditoria-dependencias-jni-2026-09.md`, sobre el
 * aparato y sin depender de ganar una carrera.
 *
 * Hasta la 2.4 el `handle` **era un puntero** que `nativeStop` liberaba con
 * `Box::from_raw`. Usarlo después de parar no daba `false`: seguía el puntero
 * y leía memoria ajena — comportamiento indefinido, y `catch_jni` no ayuda
 * porque eso captura pánicos de Rust, no fallos de segmentación. La carrera
 * real (parar mientras se envía) es esa misma situación con menos margen.
 *
 * Desde la 2.5 el número es un **identificador** en un registro de Rust: uno
 * ya parado simplemente no está, y cada función contesta lo que le toca decir
 * cuando no hay nodo. Esta prueba lo comprueba llamando a **todas** las
 * funciones de la frontera con un handle ya parado.
 *
 * Si esta prueba se ejecutase contra la 2.4, lo esperable sería un
 * `Fatal signal 11 (SIGSEGV)` que se lleva por delante el proceso de pruebas.
 */
@RunWith(AndroidJUnit4::class)
class HandleParadoTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    /** Un directorio propio: esto arranca un arti de verdad, aparte del de la app. */
    private fun dirs(): Pair<File, File> {
        val base = File(ctx.cacheDir, "handle_parado")
        base.deleteRecursively()
        val estado = File(base, "state").apply { mkdirs() }
        val cache = File(base, "cache").apply { mkdirs() }
        return estado to cache
    }

    /**
     * Arranca, para, y **usa el handle parado en las nueve funciones**.
     *
     * No hace falta que Tor llegue a conectarse: si `nativeStart` devuelve 0
     * (sin red en el AVD, por ejemplo) la prueba se salta la parte de arrancar
     * y prueba igual con un identificador inventado, que recorre exactamente
     * el mismo camino: `node_ref` no lo encuentra y cada función contesta.
     */
    @Test
    fun unHandleYaParadoNoRevientaEnNingunaFuncion() {
        assertTrue("sin librería nativa no hay nada que probar", ArtiNative.load())
        val (estado, cache) = dirs()

        val handle = ArtiNative.nativeStart(
            estado.absolutePath,
            cache.absolutePath,
            ByteArray(32) { 7 },
            "",
            "",
            "",
            SinCallbacks,
        )

        val parado = if (handle != 0L) {
            ArtiNative.nativeStop(handle)
            handle
        } else {
            // Sin arranque no hay handle vivo; un número cualquiera recorre el
            // mismo camino (no está en el registro).
            0x5EC0_1DEDL
        }
        assertNotEquals(0L, parado)

        // Y ahora, todas. Ninguna puede caerse; todas tienen que decir «no hay».
        assertFalse("send con un handle parado", ArtiNative.nativeSend(parado, "x".repeat(56) + ".onion", ByteArray(32)))
        assertNull("onionAddress con un handle parado", ArtiNative.nativeOnionAddress(parado))
        assertEquals("bridgesInUse con un handle parado", 0, ArtiNative.nativeBridgesInUse(parado))
        assertNull("channelFetch con un handle parado", ArtiNative.nativeChannelFetch(parado, "y".repeat(56) + ".onion", ByteArray(16)))
        assertNull("addChannelService con un handle parado", ArtiNative.nativeAddChannelService(parado, ByteArray(32)))
        assertFalse("removeChannelService con un handle parado", ArtiNative.nativeRemoveChannelService(parado, "z".repeat(56) + ".onion"))
        assertNull("torHttpPost con un handle parado", ArtiNative.nativeTorHttpPost(parado, "example.onion", 80, false, "/", "text/plain", "hola"))

        // Y pararlo otra vez no puede hacer nada raro: antes era un doble
        // `Box::from_raw`, que es corrupción de montón de manual.
        ArtiNative.nativeStop(parado)
        ArtiNative.nativeStop(parado)
        assertFalse(ArtiNative.nativeSend(parado, "x".repeat(56) + ".onion", ByteArray(1)))
    }

    /** Cero nunca ha sido un nodo, y sigue sin serlo. */
    @Test
    fun elHandleCeroNoEsUnNodo() {
        assertTrue(ArtiNative.load())
        assertFalse(ArtiNative.nativeSend(0L, "x".repeat(56) + ".onion", ByteArray(8)))
        assertNull(ArtiNative.nativeOnionAddress(0L))
        assertEquals(0, ArtiNative.nativeBridgesInUse(0L))
        ArtiNative.nativeStop(0L)
    }

    /** Un negativo tampoco: antes se habría interpretado como una dirección. */
    @Test
    fun unHandleNegativoNoSeInterpretaComoDireccion() {
        assertTrue(ArtiNative.load())
        assertFalse(ArtiNative.nativeSend(-42L, "x".repeat(56) + ".onion", ByteArray(8)))
        assertNull(ArtiNative.nativeOnionAddress(-42L))
        ArtiNative.nativeStop(-42L)
    }

    /** Callbacks que no hacen nada: aquí no se prueba la mensajería. */
    private object SinCallbacks : es.secureaudit.p2pmsg.transport.ArtiCallback {
        override fun onStatus(status: String) = Unit
        override fun onMessage(data: ByteArray) = Unit
        override fun onChannelRequest(onion: String, request: ByteArray): ByteArray? = null
        override fun onInvitationRequest(request: ByteArray): ByteArray? = null
    }
}
