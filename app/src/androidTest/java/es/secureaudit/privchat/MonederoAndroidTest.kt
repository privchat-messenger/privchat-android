package es.secureaudit.privchat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.monero.AlmacenMonedero
import es.secureaudit.p2pmsg.monero.MoneroExcepcion
import es.secureaudit.p2pmsg.monero.MotorMoneroJni
import es.secureaudit.p2pmsg.monero.RedMonero
import es.secureaudit.p2pmsg.monero.ServicioMonedero
import es.secureaudit.p2pmsg.monero.TransporteMonero
import es.secureaudit.p2pmsg.storage.SecureStorage
import es.secureaudit.p2pmsg.transport.LoopbackNetwork
import es.secureaudit.p2pmsg.transport.LoopbackTransport
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.MessageState
import es.secureaudit.privchat.chat.abrirSecureStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/**
 * El monedero de punta a punta **en Android**, con la biblioteca nativa de
 * verdad del APK (docs/diseno-monedero-monero.md §11, fase 2): dos
 * [ChatEngine] por el bus en memoria, dos [ServicioMonedero] y un `monerod
 * --regtest` en el PC, alcanzado por `adb reverse` en 127.0.0.1 (el freno de
 * regtest solo habla con 127.0.0.1).
 *
 * Además de lo de la fase 1: la persona impaciente (dos «Enviar ya» a la vez),
 * morir a mitad de un envío, el arranque en frío y el cliente sin el bit.
 *
 * Solo en un AVD desechable, con `am instrument -e monero_puerto <puerto>`
 * (nunca `connectedAndroidTest`, nunca un teléfono real). Sin el argumento se
 * omite. Solo regtest: cadena local, falsa y sin valor.
 */
@RunWith(AndroidJUnit4::class)
class MonederoAndroidTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val puerto = InstrumentationRegistry.getArguments().getString("monero_puerto")?.toIntOrNull()
    private val nodo get() = "127.0.0.1:$puerto"

    private class Lado(val engine: ChatEngine, val storage: SecureStorage, val db: String, val dir: File, var monedero: ServicioMonedero)

    private val lados = mutableListOf<Lado>()

    /** TCP simple a 127.0.0.1 (adb reverse lo lleva al PC): el papel de arti. */
    private val tcp = TransporteMonero { host, port, peticion, plazoMs, _ ->
        if (host != "127.0.0.1") return@TransporteMonero null
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", port.toInt()), 5000)
                s.soTimeout = plazoMs.coerceAtLeast(1000)
                s.getOutputStream().write(peticion)
                s.getInputStream().readBytes()
            }
        }.getOrNull()
    }

    private fun servicio(engine: ChatEngine, storage: SecureStorage, dir: File, nodos: List<String> = listOf(nodo)) = ServicioMonedero(
        engine = engine, storage = storage,
        almacen = AlmacenMonedero(dir) { ByteArray(32) { 7 } },
        transporte = tcp, io = Dispatchers.IO, red = RedMonero.REGTEST, motor = MotorMoneroJni,
        nodosPorDefecto = nodos, nombreDe = { "Ana" }, cadaMs = 1500,
    )

    private fun lado(etiqueta: String): Lado {
        val identity = IdentityKeyPair.generate()
        val db = "test_monero_${etiqueta}_${System.nanoTime()}.db"
        val storage = abrirSecureStorage(ctx, db, "clave-de-prueba".toCharArray())
        val engine = ChatEngine(
            identity = identity, prekeys = PrekeyBundle.generate(identity), storage = storage,
            transport = LoopbackTransport("loopback://${identity.peerId}"), displayName = "",
            attachmentsDir = File(ctx.filesDir, "att_monero_$etiqueta${System.nanoTime()}"), contentKey = ByteArray(32) { 1 },
        )
        engine.direccionesLocalesPermitidas = true
        engine.start()
        val dir = File(ctx.filesDir, "monero_prueba_$etiqueta${System.nanoTime()}")
        return Lado(engine, storage, db, dir, servicio(engine, storage, dir)).also { lados.add(it) }
    }

    @Before
    fun hayRegtest() {
        assumeTrue("sin -e monero_puerto (monerod --regtest por adb reverse)", puerto != null)
        assumeTrue("libprivchat_monero no está en el APK", MotorMoneroJni.disponible)
    }

    @After
    fun limpiar() = runBlocking {
        for (l in lados) {
            runCatching { l.monedero.cerrar() }
            runCatching { l.engine.close() }
            ctx.getDatabasePath(l.db).delete()
            l.dir.deleteRecursively()
        }
        LoopbackNetwork.unregisterAll()
    }

    private fun espera(que: String, segundos: Int = 60, cond: () -> Boolean) {
        val fin = System.currentTimeMillis() + segundos * 1000L
        while (System.currentTimeMillis() < fin) {
            if (cond()) return
            Thread.sleep(200)
        }
        assertTrue("tiempo agotado: $que", cond())
    }

    /** `generateblocks` por HTTP crudo (el `HttpURLConnection` de la app no deja HTTP en claro). */
    private fun minar(direccion: String, bloques: Int) {
        val cuerpo = """{"jsonrpc":"2.0","id":"0","method":"generateblocks","params":{"amount_of_blocks":$bloques,"wallet_address":"$direccion"}}"""
        val p = "POST /json_rpc HTTP/1.1\r\nHost: $nodo\r\nContent-Type: application/json\r\nContent-Length: ${cuerpo.length}\r\nConnection: close\r\n\r\n$cuerpo"
        val r = tcp.peticion("127.0.0.1", puerto.toString(), p.toByteArray(), 60_000, false)?.decodeToString()
        assertTrue("generateblocks: $r", r?.contains("\"height\"") == true)
    }

    private fun emparejar(a: Lado, b: Lado) {
        b.engine.addContactFromInvitation(a.engine.createInvitation("Bruno"), "Ana")
        b.engine.sendText(a.engine.peerId, "hola")
        espera("saludo") { a.engine.state.value.messages(b.engine.peerId).any { it.body == "hola" } }
        a.engine.sendText(b.engine.peerId, "hola a ti")
        espera("confirmado") { a.engine.state.value.messages(b.engine.peerId).any { it.body == "hola a ti" && it.state == MessageState.ACKED } }
    }

    /** Crea su monedero, lo abre y espera a que esté al día. */
    private fun crearYAbrir(l: Lado, minarBloques: Int = 0) = runBlocking {
        val semilla = l.monedero.crear()
        assertEquals(25, semilla.decodeToString().trim().split(Regex("\\s+")).size)
        if (minarBloques > 0) minar(l.monedero.direccionPrincipal(), minarBloques)
        l.monedero.semillaConfirmada()
        l.monedero.sincronizarAhora()
        espera("al día", 90) { l.monedero.vista.value.alDia && !l.monedero.vista.value.sincronizando && (minarBloques == 0 || (l.monedero.vista.value.saldo?.desbloqueado ?: 0) > 0) }
    }

    @Test
    fun pagarAUnContactoDesdeElChatEnElTelefono() = runBlocking {
        val ana = lado("ana")
        val bruno = lado("bruno")
        emparejar(ana, bruno)
        crearYAbrir(ana, minarBloques = 120)
        crearYAbrir(bruno)

        // Sin el bit, Ana no puede pedir (el cliente sin el bit: la opción no sale).
        bruno.engine.anunciaMonero = false
        bruno.engine.sendText(ana.engine.peerId, "aún sin monedero")
        espera("texto") { ana.engine.state.value.messages(bruno.engine.peerId).any { it.body == "aún sin monedero" } }
        assertFalse(ana.engine.soportaMonero(bruno.engine.peerId))
        try {
            ana.monedero.pedirDireccion(bruno.engine.peerId)
            fail("pidió a quien no anunció el monedero")
        } catch (e: IllegalStateException) {
        }

        // Con el bit (el monedero de Bruno encendido), sí.
        bruno.monedero.encender()
        assertTrue(bruno.engine.anunciaMonero)
        bruno.engine.sendText(ana.engine.peerId, "ya")
        espera("Ana ve el bit") { ana.engine.soportaMonero(bruno.engine.peerId) }

        val id = ana.monedero.pedirDireccion(bruno.engine.peerId)
        val d = withTimeout(60_000) { ana.monedero.direcciones.first { it.id.contentEquals(id) } }
        assertEquals(2, MotorMoneroJni.validarDireccion(RedMonero.REGTEST, d.direccion))
        val importe = RedMonero.ATOMICAS_POR_XMR / 4
        assertTrue(ana.monedero.preparar(d.direccion, importe) > 0)
        val envio = ana.monedero.pagarAContacto(bruno.engine.peerId, id, d.direccion, importe)

        espera("burbuja en Bruno") { bruno.engine.state.value.messages(ana.engine.peerId).any { it.pago?.txidHex() == envio.txid } }
        val burbuja = bruno.engine.state.value.messages(ana.engine.peerId).single { it.pago != null }.pago!!
        val c = bruno.monedero.comprobar(burbuja, d.direccion)
        assertEquals("comprobado con la clave antes de sincronizar", importe, c?.recibido)

        minar(ana.monedero.direccionPrincipal(), 10)
        bruno.monedero.sincronizarAhora()
        espera("Bruno lo tiene desbloqueado", 90) { bruno.monedero.vista.value.saldo?.desbloqueado == importe }
        assertTrue(bruno.monedero.vista.value.historial.any { it.entra && it.txid == envio.txid && it.subdireccion == 1 })
    }

    @Test
    fun salirAMitadNoSeSaltaLaComprobacionDeLaSemilla() = runBlocking {
        val a = lado("pendiente")
        a.monedero.encender()
        val semilla = a.monedero.crear().decodeToString()
        assertTrue(a.monedero.vista.value.semillaPendiente)
        assertTrue(a.monedero.vista.value.existe)
        assertFalse("sin comprobar no se anuncia a los contactos", a.engine.anunciaMonero)
        a.monedero.abrir()
        assertFalse("sin comprobar no se abre ni sincroniza", a.monedero.vista.value.abierto)

        // Sale a mitad y vuelve (arranque en frío): sigue pendiente, con la misma semilla.
        val luego = servicio(a.engine, a.storage, a.dir)
        a.monedero = luego
        assertTrue(luego.vista.value.semillaPendiente)
        assertFalse(a.engine.anunciaMonero)
        assertEquals(semilla, luego.semilla().decodeToString())

        luego.semillaConfirmada()
        assertFalse(luego.vista.value.semillaPendiente)
        assertTrue(a.engine.anunciaMonero)
        espera("al día", 90) { luego.vista.value.alDia && !luego.vista.value.sincronizando }

        // Y ya no vuelve a pedirla: ni al volver a entrar.
        val despues = servicio(a.engine, a.storage, a.dir)
        assertFalse(despues.vista.value.semillaPendiente)
    }

    @Test
    fun unNodoCaidoNoImpideCrearNiSincronizar() = runBlocking {
        // El puerto 1 no contesta. El servicio empieza por uno al azar: con varias
        // vueltas, sale seguro alguna en que el caído es el primero.
        repeat(6) { i ->
            val a = lado("nodo$i")
            a.monedero = servicio(a.engine, a.storage, a.dir, listOf("127.0.0.1:1", nodo))
            a.monedero.encender()
            val semilla = a.monedero.crear()
            semilla.fill(0)
            a.monedero.semillaConfirmada()
            espera("al día con el nodo que contesta", 60) { a.monedero.vista.value.alDia && !a.monedero.vista.value.sincronizando }
            assertEquals("no queda error", null, a.monedero.vista.value.error)
            a.monedero.cerrar()
        }
    }

    @Test
    fun laPersonaImpacienteNoEnviaDosVeces() = runBlocking {
        val ana = lado("ana")
        val bruno = lado("bruno")
        crearYAbrir(ana, minarBloques = 120)
        crearYAbrir(bruno)
        val dir = bruno.monedero.subdireccionNueva("prueba")
        val importe = RedMonero.ATOMICAS_POR_XMR / 10
        ana.monedero.preparar(dir, importe)
        // Dos «Enviar ya» a la vez: sale uno.
        val r = listOf(
            async(Dispatchers.IO) { runCatching { ana.monedero.confirmar(dir, importe) } },
            async(Dispatchers.IO) { runCatching { ana.monedero.confirmar(dir, importe) } },
        ).awaitAll()
        assertEquals("uno sale: $r", 1, r.count { it.isSuccess })
        val malo = r.single { it.isFailure }.exceptionOrNull()
        assertTrue("el otro, con motivo propio: $malo", malo is MoneroExcepcion && malo.codigo == MoneroExcepcion.NO_PREPARADO)
        assertEquals(1, ana.monedero.vista.value.historial.count { !it.entra })
    }

    @Test
    fun envioCortadoYArranqueEnFrio() = runBlocking {
        val ana = lado("ana")
        val bruno = lado("bruno")
        crearYAbrir(ana, minarBloques = 120)
        crearYAbrir(bruno)
        val dir = bruno.monedero.subdireccionNueva("prueba")
        val importe = RedMonero.ATOMICAS_POR_XMR / 8
        ana.monedero.preparar(dir, importe)
        ana.monedero.confirmar(dir, importe)
        val saldo = ana.monedero.vista.value.saldo
        val historial = ana.monedero.vista.value.historial.map { it.txid }.toSet()
        // El proceso «muere» justo después de emitir, antes de quitar la marca.
        ana.storage.setSetting(ServicioMonedero.AJUSTE_EN_VUELO, "$dir|$importe|${System.currentTimeMillis() / 1000}")
        ana.monedero.cerrar()

        // Arranque en frío: otro servicio sobre la misma base y la misma carpeta.
        ana.monedero = servicio(ana.engine, ana.storage, ana.dir)
        assertTrue(ana.monedero.vista.value.encendido && ana.monedero.vista.value.existe)
        ana.monedero.abrir()
        espera("al día tras el arranque en frío", 90) { ana.monedero.vista.value.alDia }
        assertEquals(saldo?.total, ana.monedero.vista.value.saldo?.total)
        assertEquals(historial, ana.monedero.vista.value.historial.map { it.txid }.toSet())
        val i = ana.monedero.interrumpido.value
        assertEquals("salió: está en el historial", true, i?.salio)
        assertEquals(importe, i?.importe)

        // Y uno que de verdad no salió.
        ana.monedero.olvidarInterrumpido()
        ana.storage.setSetting(ServicioMonedero.AJUSTE_EN_VUELO, "$dir|12345|${System.currentTimeMillis() / 1000}")
        ana.monedero.sincronizarAhora()
        espera("resuelto", 60) { ana.monedero.interrumpido.value != null }
        assertEquals(false, ana.monedero.interrumpido.value?.salio)
        assertNotEquals(null, ana.storage.getSetting(ServicioMonedero.AJUSTE_ENCENDIDO))
    }
}
