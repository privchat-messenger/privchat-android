package es.secureaudit.privchat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.p2pmsg.monero.AlmacenMonedero
import es.secureaudit.privchat.chat.AppServices
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * El borrado de fábrica (el mismo que dispara el PIN de pánico) se lleva el
 * monedero entero (docs/diseno-monedero-monero.md §3.4): después, el dinero
 * solo vuelve con la semilla.
 *
 * Borra el estado local: solo en un AVD desechable con `am instrument -e class`.
 */
@RunWith(AndroidJUnit4::class)
class MonederoBorradoTest {

    @Test
    fun elBorradoDeFabricaSeLlevaElMonedero() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        runCatching { AppServices.current()?.close() }
        val dir = File(ctx.filesDir, AlmacenMonedero.CARPETA).also { it.mkdirs() }
        for (n in AlmacenMonedero.FICHEROS) File(dir, n).writeBytes(ByteArray(4096) { 7 })
        assertTrue(File(dir, AlmacenMonedero.CLAVE).isFile)

        AppServices.factoryReset(ctx)

        assertFalse("no queda ni un fichero del monedero", dir.exists() && (dir.listFiles()?.isNotEmpty() == true))
    }
}
