package es.secureaudit.privchat

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.transport.CanalCerca
import es.secureaudit.p2pmsg.transport.CanalFlujos
import es.secureaudit.p2pmsg.transport.LoopbackNetwork
import es.secureaudit.p2pmsg.transport.LoopbackTransport
import es.secureaudit.p2pmsg.transport.MedioCerca
import es.secureaudit.p2pmsg.transport.RoutingTransport
import es.secureaudit.p2pmsg.transport.TransporteCerca
import es.secureaudit.privchat.cerca.EnPersona
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.Preferences
import es.secureaudit.privchat.chat.abrirSecureStorage
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * «En persona» y el paquete en un Android de verdad (docs/diseno-sin-internet.md,
 * plan de la fase 1, «instrumentados en el AVD desechable»): lo que la JVM no
 * prueba es la base **SQLCipher de Android** con las tablas nuevas, los sockets
 * del sistema y las preferencias. Solo en el AVD desechable (5558): nunca con
 * `connectedAndroidTest` contra los emulados emparejados.
 */
@RunWith(AndroidJUnit4::class)
class EnPersonaEngineTest {

    /** Descubrimiento en memoria y canales TCP de verdad sobre 127.0.0.1 del propio aparato. */
    private class MedioLocal(override val nombre: String, private val todos: MutableList<MedioLocal>) : MedioCerca {
        @Volatile var activo = false
        private var servidor: ServerSocket? = null
        private var anuncios: (() -> List<ByteArray>)? = null
        val canales = CopyOnWriteArrayList<CanalCerca>()

        override fun activar(
            anuncios: () -> List<ByteArray>,
            alVer: (ByteArray, () -> CanalCerca?) -> Unit,
            alEntrante: (CanalCerca) -> Unit,
        ) {
            this.anuncios = anuncios
            val s = ServerSocket(0, 8, InetAddress.getLoopbackAddress()).also { servidor = it }
            activo = true
            todos.add(this)
            thread(isDaemon = true) {
                while (activo) {
                    val socket = runCatching { s.accept() }.getOrNull() ?: break
                    alEntrante(canal(socket).also { canales.add(it) })
                }
            }
            thread(isDaemon = true) {
                while (activo) {
                    for (otro in todos) {
                        if (otro === this || !otro.activo) continue
                        for (sello in otro.anuncios?.invoke().orEmpty()) {
                            alVer(sello) {
                                runCatching { Socket(InetAddress.getLoopbackAddress(), otro.servidor!!.localPort) }
                                    .getOrNull()?.let { canal(it).also { c -> canales.add(c) } }
                            }
                        }
                    }
                    Thread.sleep(150)
                }
            }
        }

        private fun canal(s: Socket): CanalCerca = CanalFlujos(s.getInputStream(), s.getOutputStream(), { s.close() }, "tcp:${s.port}")

        override fun desactivar() {
            activo = false
            todos.remove(this)
            runCatching { servidor?.close() }
        }
    }

    private class Extremo(val engine: ChatEngine, val loopback: LoopbackTransport, val cerca: TransporteCerca, val db: String, val dir: File) {
        val direccion: String get() = loopback.myAddress()
    }

    private val extremos = mutableListOf<Extremo>()
    private val medios = CopyOnWriteArrayList<MedioLocal>()
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun extremo(etiqueta: String): Extremo {
        val identity = IdentityKeyPair.generate()
        val db = "test_cerca_${etiqueta}_${System.nanoTime()}.db"
        val storage = abrirSecureStorage(context, db, "clave-de-prueba".toCharArray())
        val dir = File(context.filesDir, "att_cerca_$etiqueta${System.nanoTime()}")
        val loopback = LoopbackTransport("loopback://${identity.peerId}")
        val cerca = TransporteCerca(identity.peerId).also { it.anadirMedio(MedioLocal(etiqueta, medios)) }
        val engine = ChatEngine(
            identity = identity,
            prekeys = PrekeyBundle.generate(identity),
            storage = storage,
            transport = RoutingTransport(loopback, null, cerca),
            displayName = etiqueta,
            attachmentsDir = dir,
            contentKey = ByteArray(32) { 1 },
        )
        engine.direccionesLocalesPermitidas = true
        engine.start()
        return Extremo(engine, loopback, cerca, db, dir).also { extremos.add(it) }
    }

    @After
    fun limpiar() {
        for (e in extremos) {
            runCatching { e.cerca.parar() }
            runCatching { e.engine.close() }
            context.deleteDatabase(e.db)
            e.dir.deleteRecursively()
        }
        LoopbackNetwork.unregisterAll()
    }

    private fun espera(descripcion: String, ms: Long = 30_000, condicion: () -> Boolean) {
        val limite = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < limite) {
            if (condicion()) return
            Thread.sleep(100)
        }
        assertTrue("tiempo agotado esperando: $descripcion", condicion())
    }

    private fun mensajes(e: Extremo, peer: String) = e.engine.state.value.messages(peer)

    private fun emparejados(): Pair<Extremo, Extremo> {
        val ana = extremo("ana")
        val bruno = extremo("bruno")
        bruno.engine.addContactFromInvitation(ana.engine.createInvitation("ana"), "Ana")
        bruno.engine.sendText(ana.engine.peerId, "hola")
        espera("el saludo llega a Ana") { mensajes(ana, bruno.engine.peerId).any { it.body == "hola" } }
        ana.engine.sendText(bruno.engine.peerId, "hola a ti")
        espera("la respuesta llega a Bruno") { mensajes(bruno, ana.engine.peerId).any { it.body == "hola a ti" } }
        espera("todo confirmado") {
            mensajes(ana, bruno.engine.peerId).all { !it.outgoing || it.state == MessageState.ACKED } &&
                mensajes(bruno, ana.engine.peerId).all { !it.outgoing || it.state == MessageState.ACKED }
        }
        return ana to bruno
    }

    private fun sinInternet(vararg es: Extremo) = es.forEach { LoopbackNetwork.unregister(it.direccion) }

    @Test
    fun conElInternetApagadoElTextoYUnaFotoCruzanElEnlaceConSqlcipher() {
        val (ana, bruno) = emparejados()
        sinInternet(ana, bruno)
        val hasta = System.currentTimeMillis() + 60 * 60_000L
        // Como la app: las claves se piden al motor cada vez (la semilla del par se renueva, §6.5).
        ana.cerca.activarContacto(bruno.engine.peerId, bruno.direccion, { ana.engine.clavesCercaCon(bruno.engine.peerId) }, hasta)
        bruno.cerca.activarContacto(ana.engine.peerId, ana.direccion, { bruno.engine.clavesCercaCon(ana.engine.peerId) }, hasta)
        espera("el enlace") { ana.cerca.enlaceVivo(bruno.direccion) && bruno.cerca.enlaceVivo(ana.direccion) }
        ana.engine.sendText(bruno.engine.peerId, "en persona en Android")
        val foto = ByteArray(1_500_000) { (it * 7).toByte() }
        ana.engine.sendAttachment(bruno.engine.peerId, "foto.jpg", foto)
        espera("texto y foto en Bruno", ms = 60_000) {
            val ms = mensajes(bruno, ana.engine.peerId)
            ms.any { it.body == "en persona en Android" } && ms.any { it.attachment?.name == "foto.jpg" && it.attachment?.sizeBytes == foto.size.toLong() }
        }
        assertArrayEquals(foto, bruno.engine.readAttachment(mensajes(bruno, ana.engine.peerId).first { it.attachment?.name == "foto.jpg" }.attachment!!.id))
        espera("los ACK vuelven por el enlace", ms = 60_000) {
            mensajes(ana, bruno.engine.peerId).filter { it.outgoing }.all { it.state == MessageState.ACKED }
        }
        // El relleno no cruza.
        val antes = bruno.engine.dummyTraffic.value.received
        repeat(3) { ana.engine.sendDummy(bruno.engine.peerId) }
        Thread.sleep(800)
        assertEquals(antes, bruno.engine.dummyTraffic.value.received)
    }

    @Test
    fun elPaqueteVaYVuelveConLaBaseDeAndroid() {
        val (ana, bruno) = emparejados()
        sinInternet(bruno)
        ana.engine.sendText(bruno.engine.peerId, "para llevar")
        ana.engine.sendText(bruno.engine.peerId, "y otro")
        Thread.sleep(500)
        val creado = ana.engine.crearPaquete(bruno.engine.peerId)
        assertNotNull(creado)
        assertEquals(2, creado!!.nSobres)
        espera("congelados") {
            mensajes(ana, bruno.engine.peerId).filter { it.outgoing && it.state != MessageState.ACKED }.all { it.state == MessageState.EN_PAQUETE }
        }
        // Por un fichero de verdad, como el que se lleva en un pendrive.
        val fichero = File(context.cacheDir, "documento.bin").also { it.writeBytes(creado.fichero) }
        LoopbackNetwork.register(bruno.direccion) { bruno.engine.onWire(it) }
        val importado = bruno.engine.importarPaquete(fichero.readBytes())
        fichero.delete()
        assertNotNull(importado)
        assertEquals(2, importado!!.abiertos)
        espera("los dos textos en Bruno") { mensajes(bruno, ana.engine.peerId).map { it.body }.containsAll(listOf("para llevar", "y otro")) }
        espera("confirmados en Ana") { mensajes(ana, bruno.engine.peerId).filter { it.outgoing }.all { it.state == MessageState.ACKED } }
        ana.engine.processRetryTick()
        assertEquals("entregado", ana.engine.paquetesDe(bruno.engine.peerId).single().estado)
        // Un fichero cualquiera no es un paquete.
        assertEquals(null, bruno.engine.importarPaquete(CryptoPrimitives.randomBytes(3_000)))
    }

    @Test
    fun unMedioQueNoArrancaSeDiceYLaDuracionSeRecuerda() {
        val t = TransporteCerca("aaaa")
        t.anadirMedio(object : MedioCerca {
            override val nombre = "roto"
            override fun activar(anuncios: () -> List<ByteArray>, alVer: (ByteArray, () -> CanalCerca?) -> Unit, alEntrante: (CanalCerca) -> Unit) =
                throw IllegalStateException("el Bluetooth está apagado")
            override fun desactivar() {}
        })
        t.activarContacto("bbbb", "dir", CryptoPrimitives.randomBytes(32), System.currentTimeMillis() + 60_000)
        assertTrue(t.estado.value.sinMedio)
        t.parar()
        assertFalse(t.estado.value.sinMedio)

        val antes = Preferences.enPersonaMinutos(context)
        try {
            Preferences.setEnPersonaMinutos(context, 240)
            assertEquals(EnPersona.Duracion.CUATRO_HORAS, EnPersona.Duracion.de(Preferences.enPersonaMinutos(context)))
            Preferences.setEnPersonaMinutos(context, 7) // no es una de las tres
            assertEquals(60, Preferences.enPersonaMinutos(context))
        } finally {
            Preferences.setEnPersonaMinutos(context, antes)
        }
    }
}
