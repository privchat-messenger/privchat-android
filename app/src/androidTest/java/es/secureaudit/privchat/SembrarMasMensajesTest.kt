package es.secureaudit.privchat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.chat.AppServices
import org.junit.Test
import org.junit.runner.RunWith

/**
 * DIAGNÓSTICO de fluidez (incidencia 3): segunda siembra, encima de
 * [SembrarPerfilFluidezTest], para medir cómo escala con el historial. Añade
 * unas 3 000 filas: 1 500 notas en «Mis notas» (sin cifrar: solo filas) y
 * 1 500 textos repartidos en los diez contactos con más conversación. Un
 * teléfono con meses de uso tiene más que esto.
 */
@RunWith(AndroidJUnit4::class)
class SembrarMasMensajesTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun sembrarHistorialLargo() {
        val services = AppServices.getOrCreate(ctx)
        val engine = services.engine
        val yo = engine.peerId
        val t0 = System.nanoTime()
        repeat(1_500) { k -> engine.sendText(yo, "Nota larga $k: lista de cosas, ideas sueltas y un enlace que no es https://ejemplo.invalid/$k") }
        val t1 = System.nanoTime()
        val contactos = engine.state.value.contacts.filter { it.peerId != yo }.sortedByDescending { it.unread }.take(10)
        var n = 0
        for (c in contactos) {
            repeat(150) { k -> engine.sendText(c.peerId, "Mensaje de relleno del historial $k para ${c.name}"); n++ }
        }
        val t2 = System.nanoTime()
        val estado = engine.state.value
        val msg = "MEDIDA siembra2: 1500 notas en ${(t1 - t0) / 1_000_000} ms; $n textos cifrados en ${(t2 - t1) / 1_000_000} ms; mensajes en memoria=${estado.conversations.values.sumOf { it.size }}"
        android.util.Log.i("Medida", msg)
        System.err.println(msg)
    }
}
