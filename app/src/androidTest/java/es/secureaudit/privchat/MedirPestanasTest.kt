package es.secureaudit.privchat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.PestanasState
import org.junit.Test
import org.junit.runner.RunWith

/**
 * DIAGNÓSTICO de fluidez (incidencia 3): cuánto tarda, con el perfil que
 * dejó [SembrarPerfilFluidezTest], lo que hoy ocurre entre el toque en una
 * pestaña y el repintado: `Pestanas.seleccionar` (escribir el ajuste en la
 * base cifrada y releer todas las pestañas y sus chats) y el `refresh()`
 * completo del motor, que es lo que reconstruye la lista entera. Mide en el
 * proceso de la app, sin interfaz, en ms. No afirma nada: imprime.
 */
@RunWith(AndroidJUnit4::class)
class MedirPestanasTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private inline fun ms(bloque: () -> Unit): Double {
        val t0 = System.nanoTime()
        bloque()
        return (System.nanoTime() - t0) / 1e6
    }

    @Test
    fun medirSeleccionarYRefresh() {
        val services = AppServices.getOrCreate(ctx)
        val engine = services.engine
        val personalizadas = services.pestanas.state.value.personalizadas.map { it.id }
        val ids = listOf(PestanasState.TODO, PestanasState.NO_LEIDOS, PestanasState.CONTACTOS, PestanasState.GRUPOS, PestanasState.CANALES) + personalizadas
        val salida = StringBuilder()
        // Calentar una vez.
        services.pestanas.seleccionar(PestanasState.TODO)
        engine.refresh()
        for (id in ids) {
            val tiempos = (1..5).map { ms { services.pestanas.seleccionar(id) } }
            salida.append("MEDIDA seleccionar(${id.take(10)}): ${tiempos.joinToString(" ") { "%.1f".format(it) }} ms\n")
        }
        val refrescos = (1..5).map { ms { engine.refresh() } }
        salida.append("MEDIDA engine.refresh(): ${refrescos.joinToString(" ") { "%.1f".format(it) }} ms\n")
        val estado = engine.state.value
        salida.append("MEDIDA perfil: contactos=${estado.contacts.size} grupos=${estado.grupos.size} conversaciones=${estado.conversations.size} mensajes=${estado.conversations.values.sumOf { it.size }}\n")
        val notas = engine.peerId
        val lecturas = (1..5).map { ms { engine.state.value.messages(notas).size } }
        salida.append("MEDIDA state.messages(notas) (en memoria): ${lecturas.joinToString(" ") { "%.3f".format(it) }} ms\n")
        android.util.Log.i("Medida", salida.toString())
        System.err.println(salida)
        // Sin cerrar los servicios: el proceso muere con la instrumentación y
        // el perfil se queda como estaba.
    }
}
