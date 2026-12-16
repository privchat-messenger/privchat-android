package es.secureaudit.privchat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.PestanasState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * MEDIDA del lote 4 de la 2.24.0 (docs/diagnostico-fluidez-calculadora.md
 * §3.4 y §7.8), en el proceso de la app y con el perfil que dejaron
 * [SembrarPerfilFluidezTest] y [SembrarMasMensajesTest]. No afirma nada:
 * imprime líneas `MEDIDA`.
 *
 * 1. Cuántas veces emite el estado un `refresh()` que no cambia nada, con
 *    una foto propia puesta (antes de la 2.24.0: todas, por los ByteArray),
 *    y qué campo cambió en las que emitieron.
 * 2. El PEOR caso de la revisión: otro hilo refrescando sin parar (lo que
 *    hace el tráfico de Tor: cada sobre, ACK o relleno) y la pestaña elegida
 *    a la vez, como en la 2.23.1 (escribir el ajuste y releer todas las
 *    pestañas antes de publicar) y como en la 2.24.0 (publicar en memoria y
 *    escribir después).
 * 3. `refresh()` con el historial sembrado.
 */
@RunWith(AndroidJUnit4::class)
class MedirPeorCasoTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private fun p(valores: List<Double>, q: Double): Double {
        val o = valores.sorted()
        return o[((o.size - 1) * q).toInt()]
    }

    private fun linea(nombre: String, v: List<Double>) =
        "MEDIDA $nombre: n=${v.size} mediana=%.2f p95=%.2f max=%.2f ms".format(p(v, 0.5), p(v, 0.95), v.max())

    private fun ms(desde: Long, hasta: Long) = (hasta - desde) / 1e6

    @Test
    fun medirPeorCaso() {
        val services = AppServices.getOrCreate(ctx)
        val engine = services.engine
        val salida = ArrayList<String>()
        engine.ponerMiFoto(ByteArray(3_000) { (it % 251).toByte() })
        Thread.sleep(3_000) // que se calme lo que encoló poner la foto
        engine.refresh()

        // 1. Emisiones de 20 refrescos sin cambios, y qué cambia cuando emite.
        val emisiones = AtomicInteger()
        val ambito = CoroutineScope(Dispatchers.Default)
        ambito.launch { engine.state.drop(1).collect { emisiones.incrementAndGet() } }
        Thread.sleep(300)
        val diferencias = HashMap<String, Int>()
        fun anota(campo: String) { diferencias[campo] = (diferencias[campo] ?: 0) + 1 }
        repeat(20) {
            val a = engine.state.value
            engine.refresh()
            val b = engine.state.value
            if (a !== b) {
                if (a.invitations != b.invitations) anota("invitations")
                if (a.grupos != b.grupos) anota("grupos")
                if (a.notas != b.notas) anota("notas")
                if (a.historias != b.historias) anota("historias")
                if (a.misHistorias != b.misHistorias) anota("misHistorias")
                if (a.restauracion != b.restauracion) anota("restauracion")
                if (a.conversations != b.conversations) {
                    val chats = (a.conversations.keys + b.conversations.keys).count { a.conversations[it] != b.conversations[it] }
                    anota("conversations($chats)")
                }
                if (a.contacts.map { it.peerId } != b.contacts.map { it.peerId }) anota("contacts.orden")
                val pa = a.contacts.associateBy { it.peerId }
                for (cb in b.contacts) {
                    val ca = pa[cb.peerId] ?: continue
                    if (ca == cb) continue
                    val campos = ca.javaClass.declaredFields.filter { f ->
                        f.isAccessible = true
                        val x = f.get(ca)
                        val y = f.get(cb)
                        if (x is ByteArray || y is ByteArray) x !== y else x != y
                    }.map { it.name }
                    anota("contacto." + campos.joinToString("+"))
                }
            }
        }
        Thread.sleep(500)
        salida += "MEDIDA emisiones de 20 refrescos sin cambios (con foto propia): ${emisiones.get()}"
        salida += "MEDIDA qué cambió en los refrescos que emitieron: $diferencias"

        // 3. refresh() con el historial.
        val refrescos = (1..8).map { val t0 = System.nanoTime(); engine.refresh(); ms(t0, System.nanoTime()) }
        salida += linea("engine.refresh()", refrescos)

        // 2. El peor caso: otro hilo refrescando sin parar.
        val parar = AtomicBoolean(false)
        val trafico = thread(name = "trafico-simulado") { while (!parar.get()) runCatching { engine.refresh() } }
        Thread.sleep(500)
        val visibles = ArrayList<Double>()
        val guardadas = ArrayList<Double>()
        val comoAntes = ArrayList<Double>()
        for (i in 1..20) {
            // Como en la 2.23.1: escribir el ajuste y releer todas las pestañas antes de publicar.
            val a0 = System.nanoTime()
            services.pestanas.seleccionar(PestanasState.CONTACTOS)
            services.pestanas.refresh()
            comoAntes += ms(a0, System.nanoTime())
            Thread.sleep(37)
            // Como en la 2.24.0: la interfaz publica en memoria (lo que pinta la
            // lista) y la base se escribe después, en otro hilo.
            val id = if (i % 2 == 0) PestanasState.NO_LEIDOS else PestanasState.GRUPOS
            val t0 = System.nanoTime()
            services.pestanas.elegir(id)
            val t1 = System.nanoTime()
            check(services.pestanas.state.value.activa == id)
            services.pestanas.guardarActiva()
            val t2 = System.nanoTime()
            visibles += ms(t0, t1)
            guardadas += ms(t1, t2)
            Thread.sleep(37)
        }
        parar.set(true)
        trafico.join(5_000)
        ambito.cancel()
        salida += linea("pestaña como en la 2.23.1 (escribir + releer + publicar), con refrescos sin parar", comoAntes)
        salida += linea("pestaña visible en la 2.24.0 (publicar en memoria), con refrescos sin parar", visibles)
        salida += linea("pestaña guardada en la base en la 2.24.0 (después, fuera del hilo principal)", guardadas)
        val estado = engine.state.value
        salida += "MEDIDA perfil: contactos=${estado.contacts.size} grupos=${estado.grupos.size} mensajes=${estado.conversations.values.sumOf { it.size }}"
        for (l in salida) android.util.Log.i("Medida", l)
    }
}
