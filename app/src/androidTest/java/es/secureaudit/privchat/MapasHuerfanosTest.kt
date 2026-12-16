package es.secureaudit.privchat

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.p2pmsg.mapa.GestorMapas
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.PrivChatServices
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 2.24.2, el ANR del teléfono ROOT (30-10-2026): con la base apartada
 * («conservar la identidad»), las carpetas de mapas de la base vieja quedaron
 * sin fila, y crear el gestor al entrar en Ajustes → Mapas las trituraba en el
 * hilo de la pantalla. Aquí, por el camino de Android de verdad
 * (`PrivChatServices.mapas`, `SecureDelete` con `sync` en el disco del
 * aparato): 5 000 teselas huérfanas, el gestor se crea en menos de un segundo,
 * la carpeta ya no está entre las teselas y la papelera se vacía sola después.
 */
@RunWith(AndroidJUnit4::class)
class MapasHuerfanosTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun crearElGestorConMilesDeTeselasHuerfanasNoBloquea() {
        AppServices.current()?.close()
        PrivChatServices.factoryReset(ctx)
        val dirMapas = File(ctx.filesDir, PrivChatServices.MAPAS_DIR)
        val huerfana = File(dirMapas, "4242").apply { mkdirs() }
        val trozo = ByteArray(4096) { it.toByte() }
        repeat(5_000) { File(huerfana, "%032x".format(it)).writeBytes(trozo) }
        val services = AppServices.getOrCreate(ctx)
        try {
            val t0 = SystemClock.elapsedRealtime()
            // Lo que hace MapasAjustesPantalla al componerse.
            val g: GestorMapas = services.mapas
            val ms = SystemClock.elapsedRealtime() - t0
            android.util.Log.i("MapasHuerfanos", "gestor creado en $ms ms con 5000 teselas huérfanas")
            assertTrue("crear el gestor tardó $ms ms (la pantalla espera esto)", ms < 1_000)
            assertFalse("la carpeta huérfana ya no está entre las teselas", huerfana.exists())
            assertTrue(GestorMapas.directoriosDeTeselas(dirMapas).isEmpty())
            val papelera = File(dirMapas, GestorMapas.PAPELERA)
            val limite = SystemClock.elapsedRealtime() + 180_000
            while (SystemClock.elapsedRealtime() < limite && papelera.walkTopDown().any { it.isFile }) Thread.sleep(500)
            val tarda = SystemClock.elapsedRealtime() - t0
            android.util.Log.i("MapasHuerfanos", "papelera vacía a los $tarda ms")
            assertFalse("la papelera se vacía sola", papelera.walkTopDown().any { it.isFile })
            assertTrue(g.importados().isEmpty())
        } finally {
            services.close()
            PrivChatServices.factoryReset(ctx)
        }
    }
}
