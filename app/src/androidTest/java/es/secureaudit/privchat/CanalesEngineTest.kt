package es.secureaudit.privchat

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import es.secureaudit.p2pmsg.protocol.Canal
import es.secureaudit.p2pmsg.storage.SecureStorage
import es.secureaudit.privchat.chat.abrirSecureStorage
import es.secureaudit.p2pmsg.transport.TransporteCanales
import es.secureaudit.privchat.chat.Canales
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * El ciclo completo publicador-lector de un canal con DOS gestores reales en
 * un proceso: SQLCipher de verdad, firmas y cifrado de verdad, y los mismos
 * bytes de peticion/respuesta que irian por Tor — solo el transporte es un
 * bus en memoria. Nadie verifica por atajo.
 *
 * Cubre lo que docs/diseno-canales.md considera critico: crear -> publicar
 * -> invitar -> suscribirse -> sondear con verificacion de firma y cadena ->
 * delta en sondeos posteriores -> resistencia a corrupcion y a material
 * ilegible.
 */
@RunWith(AndroidJUnit4::class)
class CanalesEngineTest {

    /**
     * Transporte falso: la direccion es funcion de la semilla (como en arti)
     * y el sondeo entrega la peticion al que sirve, con corrupcion opcional
     * de la respuesta para simular basura en transito.
     */
    private class BusCanales : TransporteCanales {
        var servidor: ((String, ByteArray) -> ByteArray?)? = null
        var corromper = false

        override fun addChannelService(seed: ByteArray): String =
            "canal" + seed.take(8).joinToString("") { "%02x".format(it) } + ".onion"

        override fun removeChannelService(onion: String): Boolean = true

        override fun channelFetch(onion: String, request: ByteArray): ByteArray? {
            val respuesta = servidor?.invoke(onion, request) ?: return null
            if (corromper && respuesta.size > 100) {
                // Un byte volteado bien entrado en el primer registro.
                respuesta[80] = (respuesta[80].toInt() xor 0x55).toByte()
            }
            return respuesta
        }
    }

    private lateinit var bus: BusCanales
    private lateinit var publicador: Canales
    private lateinit var lector: Canales
    private val dbs = mutableListOf<String>()
    private val dirs = mutableListOf<File>()

    private fun crearGestor(etiqueta: String, clave: ByteArray): Canales {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbName = "test_canales_${etiqueta}_${System.nanoTime()}.db"
        dbs.add(dbName)
        val storage = abrirSecureStorage(context, dbName, "clave-de-prueba".toCharArray())
        val dir = File(context.filesDir, "canales_test_$etiqueta${System.nanoTime()}")
        dirs.add(dir)
        return Canales(dir, storage, bus, clave)
    }

    @Before
    fun preparar() {
        bus = BusCanales()
        publicador = crearGestor("pub", ByteArray(32) { 1 })
        lector = crearGestor("lec", ByteArray(32) { 2 })
        bus.servidor = publicador::servir
    }

    @After
    fun limpiar() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        for (db in dbs) context.getDatabasePath(db).delete()
        for (d in dirs) d.deleteRecursively()
    }

    @Test
    fun cicloCompletoDeUnCanal() {
        // ---- Crear y publicar ----
        val canalId = publicador.crearCanal("Avisos", "Canal de pruebas")
        val propio = publicador.state.value.propio(canalId)
        assertNotNull("el canal existe para su dueño", propio)
        assertNotNull("con el bus presente el onion queda asignado al crear", propio!!.onion)

        publicador.publicar(canalId, "primera")
        publicador.publicar(canalId, "segunda")
        publicador.publicar(canalId, "tercera")
        assertEquals(3, publicador.state.value.propio(canalId)!!.publicaciones.size)

        // ---- Invitar y suscribirse ----
        val invitacion = publicador.invitacionDe(canalId)
        assertNotNull(invitacion)
        val idSuscrito = lector.suscribirse(Canal.encodeInvitacion(invitacion!!))
        assertEquals("el canal_id sale de la clave de firma en ambos lados", canalId, idSuscrito)

        // ---- Primer sondeo: cabecera + 3 posts, todo verificado ----
        assertEquals(4, lector.sondear(canalId))
        var suscrito = lector.state.value.suscrito(canalId)!!
        assertEquals("el nombre firmado de la cabecera manda sobre el sugerido", "Avisos", suscrito.nombre)
        assertEquals(listOf("primera", "segunda", "tercera"), suscrito.posts.map { it.texto })
        assertEquals("la cabecera no cuenta como no leido", 3, suscrito.unread)

        lector.marcarLeido(canalId)
        assertEquals(0, lector.state.value.suscrito(canalId)!!.unread)

        // El publicador cuenta el sondeo — volumen, no identidad.
        publicador.refresh()
        assertEquals(1, publicador.state.value.propio(canalId)!!.sondeos)

        // ---- Delta: solo llega lo nuevo, sin duplicar lo visto ----
        assertEquals("sin novedades no entra nada", 0, lector.sondear(canalId))
        publicador.publicar(canalId, "cuarta")
        publicador.publicar(canalId, "quinta")
        assertEquals(2, lector.sondear(canalId))
        suscrito = lector.state.value.suscrito(canalId)!!
        assertEquals(5, suscrito.posts.size)
        assertEquals(2, suscrito.unread)

        // ---- Corrupcion en transito: el registro roto (el primero del
        // lote, la cabecera reenviada) se descarta sin costar el resto ----
        publicador.publicar(canalId, "sexta")
        bus.corromper = true
        assertEquals("el registro corrupto cae, el post nuevo entra", 1, lector.sondear(canalId))
        bus.corromper = false
        assertEquals("sexta", lector.state.value.suscrito(canalId)!!.posts.last().texto)

        // ---- Canal caido: -1, y el estado local no se toca ----
        bus.servidor = null
        assertEquals(-1, lector.sondear(canalId))
        assertEquals(6, lector.state.value.suscrito(canalId)!!.posts.size)
        bus.servidor = publicador::servir

        // ---- Baja del lector y borrado del canal ----
        lector.borrarSuscripcion(canalId)
        assertNull(lector.state.value.suscrito(canalId))
        publicador.borrarCanal(canalId)
        assertNull(publicador.state.value.propio(canalId))
        assertNull("sin canal, el servicio no contesta ni a peticiones validas",
            publicador.servir(propio.onion!!, Canal.encodePeticion(0)))
    }

    @Test
    fun materialIlegibleDegradaSinRomper() {
        // El equivalente al fallo real del cambio de PIN: si la clave en
        // memoria no abre el material sellado, el canal queda inservible
        // pero nada revienta — y con la clave buena vuelve a funcionar.
        val canalId = publicador.crearCanal("Fragil", "")
        publicador.publicar(canalId, "unica")
        val onion = publicador.state.value.propio(canalId)!!.onion!!

        publicador.actualizarContentKey(ByteArray(32) { 9 })
        publicador.publicar(canalId, "no debe entrar")
        assertNull("sin material no hay invitacion", publicador.invitacionDe(canalId))
        assertNull("sin material no se sirve", publicador.servir(onion, Canal.encodePeticion(0)))

        publicador.actualizarContentKey(ByteArray(32) { 1 })
        assertEquals("con la clave buena todo sigue donde estaba",
            listOf("unica"), publicador.state.value.propio(canalId)!!.publicaciones.map { it.texto })
        assertNotNull(publicador.servir(onion, Canal.encodePeticion(0)))
    }

    @Test
    fun mediaConPieRecorteYMedidores() {
        // ---- Foto con pie, de punta a punta ----
        val canalId = publicador.crearCanal("Guia", "")
        for (i in 1..5) publicador.publicar(canalId, "texto $i")
        val foto = ByteArray(20_000) { (it % 251).toByte() }
        publicador.publicarFoto(canalId, foto, "el pie de la guia")

        val inv = publicador.invitacionDe(canalId)!!
        lector.suscribirse(Canal.encodeInvitacion(inv))
        assertEquals(7, lector.sondear(canalId))
        val ultimo = lector.state.value.suscrito(canalId)!!.posts.last()
        assertEquals("el pie de la guia", ultimo.texto)
        assertEquals(Canal.CUERPO_FOTO, ultimo.tipoMedia)
        assertTrue("la foto llega identica", foto.contentEquals(ultimo.media!!))

        // ---- Medidores de coste: agregados, en los dos lados ----
        publicador.refresh()
        assertTrue(publicador.state.value.propio(canalId)!!.bytesServidos > 20_000)
        assertTrue(lector.state.value.suscrito(canalId)!!.bytesRecibidos > 20_000)

        // ---- Recorte: el lector nuevo reengancha por TOFU ----
        publicador.recortarHistoria(canalId, conservar = 2)
        assertEquals(2, publicador.state.value.propio(canalId)!!.publicaciones.size)
        val lector2 = crearGestor("lec2", ByteArray(32) { 3 })
        lector2.suscribirse(Canal.encodeInvitacion(inv))
        // 2.0: el recorte republica la cabecera con las claves, y un lector
        // nuevo la recibe ademas de la de la seq 0 y las 2 conservadas.
        assertEquals("cabecera + las 2 conservadas + la cabecera republicada", 4, lector2.sondear(canalId))
        assertEquals(
            listOf("texto 5", "el pie de la guia"),
            lector2.state.value.suscrito(canalId)!!.posts.map { it.texto },
        )

        // ---- Rezagado ante un recorte: se detiene, y reengancha SOLO con
        // el gesto explicito ----
        for (i in 7..9) publicador.publicar(canalId, "s$i")
        publicador.recortarHistoria(canalId, conservar = 1)
        assertEquals("el hueco con historia verificada detiene", 0, lector.sondear(canalId))
        assertTrue(lector.state.value.suscrito(canalId)!!.historiaRecortada)
        lector.aceptarRecorte(canalId)
        // Cabecera republicada, la foto que quedo por debajo del recorte (se
        // republica tambien) y s9.
        assertEquals("cabecera + foto + lo conservado tras reenganchar", 3, lector.sondear(canalId))
        assertEquals(listOf("s9"), lector.state.value.suscrito(canalId)!!.posts.map { it.texto })

        // ---- «No responde desde…»: contabilidad local ----
        bus.servidor = null
        assertEquals(-1, lector.sondear(canalId))
        assertTrue(lector.state.value.suscrito(canalId)!!.inalcanzable)
        bus.servidor = publicador::servir
        lector.sondear(canalId)
        assertTrue(!lector.state.value.suscrito(canalId)!!.inalcanzable)
        assertTrue(lector.state.value.suscrito(canalId)!!.ultimoOk != null)
    }

    @Test
    fun epocasEntreganHistorialLargoPorTramos() {
        val canalId = publicador.crearCanal("Largo", "")
        for (i in 1..40) publicador.publicar(canalId, "post $i")

        val invitacion = publicador.invitacionDe(canalId)!!
        lector.suscribirse(Canal.encodeInvitacion(invitacion))

        // La respuesta de una peticion tiene tope de registros; el lector
        // repite el sondeo hasta quedar al dia, como hara el tick real.
        var total = 0
        var vuelta = 0
        while (vuelta < 10) {
            val nuevos = lector.sondear(canalId)
            assertTrue("el canal responde", nuevos >= 0)
            total += nuevos
            if (nuevos == 0) break
            vuelta++
        }
        assertEquals("cabecera + 40 posts", 41, total)
        val posts = lector.state.value.suscrito(canalId)!!.posts
        assertEquals(40, posts.size)
        assertEquals("post 40", posts.last().texto)
    }
}
