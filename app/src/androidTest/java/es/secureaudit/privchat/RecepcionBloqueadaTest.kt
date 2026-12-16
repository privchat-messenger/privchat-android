package es.secureaudit.privchat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.chat.clavesDe
import es.secureaudit.privchat.service.RecepcionBloqueada
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * El buzón: guardar sobres con el almacén cerrado y entregarlos al
 * desbloquear (docs/diseno-buzon-bloqueado.md §2.2).
 *
 * Instrumentado y no de JVM porque la clave sale del Keystore, que solo
 * existe en un Android de verdad. Corre en el AVD desechable, como el resto.
 */
@RunWith(AndroidJUnit4::class)
class RecepcionBloqueadaTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun limpiarAntes() {
        // La clave del buzon sale del material de `db_key.bin`, que en la app
        // real crea el primer arranque. En una instalacion recien puesta por
        // el propio test no existe todavia, y sin el no hay clave: se crea
        // aqui, que es lo que hace la app al abrirse por primera vez.
        runCatching { clavesDe(ctx).derive() }
        limpiar()
    }

    @After
    fun limpiarDespues() {
        limpiar()
    }

    /**
     * Deja el buzón **vacío de verdad**, y lo comprueba.
     *
     * Borrar fichero a fichero no bastaba: `elTopeCorta` deja 512 ficheros de
     * relleno, y con uno solo que sobreviva la prueba siguiente arranca con el
     * buzón medio lleno. Eso daba un rojo que parecía del producto y no lo era
     * —medido el 2026-09-11: el camino real entrega 2 de 2 y descarta el
     * corrupto—. Se borra el directorio entero y se afirma el resultado: una
     * limpieza que falla en silencio es peor que no limpiar.
     */
    private fun limpiar() {
        val d = RecepcionBloqueada.dir(ctx)
        d.deleteRecursively()
        d.mkdirs()
        assertEquals("el buzon no quedo vacio entre pruebas", 0, RecepcionBloqueada.cuantos(ctx))
    }

    @Test
    fun guardaYEntregaEnOrden() {
        val sobres = (1..5).map { n -> ByteArray(200) { (n * 7).toByte() } }
        for (s in sobres) assertTrue(RecepcionBloqueada.guardar(ctx, s))
        assertEquals(5, RecepcionBloqueada.cuantos(ctx))

        val entregados = mutableListOf<ByteArray>()
        val n = RecepcionBloqueada.vaciar(ctx) { entregados.add(it) }
        assertEquals(5, n)
        assertEquals(5, entregados.size)
        // Se entregan en el orden en que llegaron: el ratchet lo agradece.
        for (i in sobres.indices) assertArrayEquals(sobres[i], entregados[i])
        assertEquals(0, RecepcionBloqueada.cuantos(ctx))
    }

    /** Lo guardado **no** es legible tal cual en disco: va envuelto. */
    @Test
    fun loGuardadoNoEstaEnClaro() {
        val sobre = "esto-no-puede-verse-en-disco".toByteArray()
        assertTrue(RecepcionBloqueada.guardar(ctx, sobre))
        val fichero = RecepcionBloqueada.dir(ctx).listFiles()!!.first()
        val bytes = fichero.readBytes()
        assertFalse(
            "el sobre aparece tal cual en el fichero del buzon",
            String(bytes, Charsets.ISO_8859_1).contains("esto-no-puede-verse-en-disco"),
        )
        assertTrue(bytes.size > sobre.size)
    }

    /** El tope existe para que nadie llene el disco de un teléfono bloqueado. */
    @Test
    fun elTopeCorta() {
        val d = RecepcionBloqueada.dir(ctx)
        d.mkdirs()
        // Se rellena con ficheros sueltos, que es lo que cuenta el tope: crear
        // MAX sobres de verdad tardaria mucho mas y probaria lo mismo.
        repeat(RecepcionBloqueada.MAX) { i -> File(d, "relleno$i").writeBytes(ByteArray(1)) }
        assertEquals(RecepcionBloqueada.MAX, RecepcionBloqueada.cuantos(ctx))
        assertFalse("el buzon acepto un sobre por encima del tope", RecepcionBloqueada.guardar(ctx, ByteArray(10)))
    }

    /** Un sobre que no descifra no puede parar la entrega de los demas. */
    @Test
    fun unFicheroCorruptoNoParaLaEntrega() {
        assertTrue(RecepcionBloqueada.guardar(ctx, ByteArray(50) { 1 }))
        File(RecepcionBloqueada.dir(ctx), "corrupto").writeBytes(ByteArray(80) { 0x7F })
        assertTrue(RecepcionBloqueada.guardar(ctx, ByteArray(50) { 2 }))

        val entregados = mutableListOf<ByteArray>()
        RecepcionBloqueada.vaciar(ctx) { entregados.add(it) }
        assertEquals(2, entregados.size)
        // Y el corrupto tampoco se queda ahi para siempre.
        assertEquals(0, RecepcionBloqueada.cuantos(ctx))
    }

    /** Vaciar un buzón vacío no es un error. */
    @Test
    fun vaciarVacioNoHaceNada() {
        assertEquals(0, RecepcionBloqueada.vaciar(ctx) { throw AssertionError("no deberia entregar nada") })
    }
}
