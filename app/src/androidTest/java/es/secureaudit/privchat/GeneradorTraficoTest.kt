package es.secureaudit.privchat

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.chat.AppServices
import org.junit.Test
import org.junit.runner.RunWith

/**
 * HERRAMIENTA de medida del lote 4 bis de la 2.24.0 (partir `ReadyApp`), no
 * una prueba: no afirma nada. Corre en el proceso de la app, con el perfil de
 * [SembrarPerfilFluidezTest] y [SembrarMasMensajesTest], y durante
 * `segundos` (argumento de la instrumentación, 120 por defecto) manda un
 * texto a un contacto cada `cadaMs` (3 000 por defecto): cada uno cambia el
 * estado del motor y recompone la pantalla principal, que es lo que hace el
 * tráfico de verdad (un sobre que llega, un ACK, un envío). Sin Tor, el texto
 * se queda en la cola; lo que se mide es la interfaz mientras tanto.
 *
 * Se lanza con `am instrument -w -e class es.secureaudit.privchat.GeneradorTraficoTest`
 * y, mientras corre, se abre la app con `am start` (mismo proceso) y se mide
 * desde fuera con `framestats`. Nunca con `connectedAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class GeneradorTraficoTest {

    @Test
    fun generarTrafico() {
        val args = InstrumentationRegistry.getArguments()
        val segundos = args.getString("segundos")?.toLongOrNull() ?: 120L
        val cadaMs = args.getString("cadaMs")?.toLongOrNull() ?: 3_000L
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = AppServices.getOrCreate(ctx).engine
        val destinos = engine.state.value.contacts.map { it.peerId }.filter { it != engine.peerId }.take(5)
        check(destinos.isNotEmpty()) { "el perfil no tiene contactos: siembra antes" }
        val fin = System.currentTimeMillis() + segundos * 1_000
        var n = 0
        while (System.currentTimeMillis() < fin) {
            runCatching { engine.sendText(destinos[n % destinos.size], "tráfico de prueba $n") }
            n++
            Thread.sleep(cadaMs)
        }
        Log.i("GeneradorTrafico", "MEDIDA generados=$n en ${segundos}s")
    }
}
