package es.secureaudit.privchat

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.storage.SecureStorage
import es.secureaudit.privchat.chat.abrirSecureStorage
import es.secureaudit.p2pmsg.transport.LoopbackNetwork
import es.secureaudit.p2pmsg.transport.LoopbackTransport
import es.secureaudit.privchat.chat.ChatEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * El ciclo de vida completo de un grupo, con TRES motores reales en un
 * proceso: SQLCipher de verdad, ratchets de verdad, sobres de verdad por el
 * bus loopback — los mismos bytes que irian por Tor. Nadie descifra por
 * atajo.
 *
 * Cubre el camino que el diseño (docs/diseno-grupos.md) considera critico:
 * crear -> invitar -> aceptar -> lista firmada -> presentaciones entre
 * miembros que no se conocian -> abanico con acks por copia -> expulsion.
 */
@RunWith(AndroidJUnit4::class)
class GruposEngineTest {

    private class Motor(
        val engine: ChatEngine,
        val dbName: String,
        val attDir: File,
    ) {
        val peerId: String get() = engine.peerId
    }

    private val motores = mutableListOf<Motor>()

    private fun crearMotor(etiqueta: String): Motor {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val identity = IdentityKeyPair.generate()
        val prekeys = PrekeyBundle.generate(identity)
        val dbName = "test_grupos_${etiqueta}_${System.nanoTime()}.db"
        val storage = abrirSecureStorage(context, dbName, "clave-de-prueba".toCharArray())
        val attDir = File(context.filesDir, "att_test_$etiqueta${System.nanoTime()}")
        val engine = ChatEngine(
            identity = identity,
            prekeys = prekeys,
            storage = storage,
            transport = LoopbackTransport("loopback://${identity.peerId}"),
            displayName = "",
            attachmentsDir = attDir,
            contentKey = ByteArray(32) { 1 },
        )
        engine.direccionesLocalesPermitidas = true
        engine.start()
        return Motor(engine, dbName, attDir).also { motores.add(it) }
    }

    private lateinit var ana: Motor
    private lateinit var bea: Motor
    private lateinit var carlos: Motor

    @Before
    fun preparar() {
        ana = crearMotor("ana")
        bea = crearMotor("bea")
        carlos = crearMotor("carlos")
        // Ana conoce a Bea y a Carlos; Bea y Carlos NO se conocen entre si —
        // ese par es el que las presentaciones tienen que resolver.
        ana.engine.addContactFromInvitation(bea.engine.createInvitation("Ana"), "Bea")
        ana.engine.addContactFromInvitation(carlos.engine.createInvitation("Ana"), "Carlos")
    }

    @After
    fun limpiar() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        for (m in motores) {
            runCatching { m.engine.close() }
            context.getDatabasePath(m.dbName).delete()
            m.attDir.deleteRecursively()
        }
        LoopbackNetwork.unregisterAll()
    }

    /** Espera activa con tope: el bus entrega en su propio hilo. */
    private fun espera(descripcion: String, timeoutMs: Long = 30_000, condicion: () -> Boolean) {
        val limite = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < limite) {
            if (condicion()) return
            Thread.sleep(100)
        }
        assertTrue("tiempo agotado esperando: $descripcion", condicion())
    }

    @Test
    fun cicloCompletoDeUnGrupo() {
        // ---- Crear e invitar ----
        val groupId = ana.engine.createGroup("La peña", listOf(bea.peerId, carlos.peerId))

        espera("Bea ve la invitacion del grupo") {
            bea.engine.state.value.grupo(groupId)?.pendienteAceptar == true
        }
        espera("Carlos ve la invitacion del grupo") {
            carlos.engine.state.value.grupo(groupId)?.pendienteAceptar == true
        }
        // La invitacion trae al admin con su nombre local (la etiqueta de la
        // invitacion 1:1 con la que Ana llego a Bea).
        assertEquals("Ana", bea.engine.state.value.grupo(groupId)?.adminNombre)

        // ---- Aceptar: la lista firmada del admin activa a cada uno ----
        bea.engine.acceptGroupInvitation(groupId)
        espera("la lista con Bea llega a Bea") {
            bea.engine.state.value.grupo(groupId)?.enLista == true
        }
        carlos.engine.acceptGroupInvitation(groupId)
        espera("la lista con los tres llega a Bea") {
            bea.engine.state.value.grupo(groupId)?.miembrosActivos == 3
        }
        espera("la lista con los tres llega a Carlos") {
            carlos.engine.state.value.grupo(groupId)?.miembrosActivos == 3
        }

        // ---- Presentaciones: Bea y Carlos acaban con sesion propia ----
        // (la deriva quien tenga el peer_id menor, con la invitacion que el
        // mayor genera y el admin releva; el dummy de cortesia cierra el par)
        espera("Bea y Carlos tienen sesion entre si") {
            val beaVeACarlos = bea.engine.state.value.grupo(groupId)
                ?.miembros?.firstOrNull { it.peerId == carlos.peerId }?.tieneSesion == true
            val carlosVeABea = carlos.engine.state.value.grupo(groupId)
                ?.miembros?.firstOrNull { it.peerId == bea.peerId }?.tieneSesion == true
            beaVeACarlos && carlosVeABea
        }

        // ---- Abanico: un mensaje del admin llega a los dos ----
        ana.engine.sendGroupText(groupId, "hola grupo")
        espera("el mensaje de Ana llega a Bea") {
            bea.engine.state.value.messages(groupId).any { it.body == "hola grupo" }
        }
        espera("el mensaje de Ana llega a Carlos") {
            carlos.engine.state.value.messages(groupId).any { it.body == "hola grupo" }
        }
        // El remitente se pinta con el nombre local, nunca uno del cable.
        assertEquals(
            "Ana",
            bea.engine.state.value.messages(groupId).first { it.body == "hola grupo" }.remitenteNombre,
        )
        // Y las dos copias se confirman: "entregado a 2/2".
        espera("las dos copias de Ana quedan confirmadas") {
            ana.engine.state.value.messages(groupId)
                .firstOrNull { it.body == "hola grupo" }?.entrega == (2 to 2)
        }

        // ---- Un miembro no-admin escribe, incluido al que conocio por el grupo ----
        val holaId = bea.engine.state.value.messages(groupId).first { it.body == "hola grupo" }.id
        bea.engine.sendGroupText(groupId, "hola a todos", replyTo = holaId)
        espera("el mensaje de Bea llega a Ana") {
            ana.engine.state.value.messages(groupId).any { it.body == "hola a todos" }
        }
        espera("el mensaje de Bea llega a Carlos, por la sesion presentada") {
            carlos.engine.state.value.messages(groupId).any { it.body == "hola a todos" }
        }
        // La cita viaja por grupo_msg_id y se resuelve en local.
        assertEquals(
            "hola grupo",
            carlos.engine.state.value.messages(groupId)
                .first { it.body == "hola a todos" }.cita?.texto,
        )

        // ---- Expulsion: lista nueva, el expulsado lo sabe, los demas lo aplican ----
        ana.engine.expelMember(groupId, carlos.peerId)
        espera("Carlos descubre que esta fuera") {
            carlos.engine.state.value.grupo(groupId)?.estado == "salido"
        }
        espera("Bea aplica la lista sin Carlos") {
            bea.engine.state.value.grupo(groupId)?.miembrosActivos == 2
        }
        // El expulsado ya no puede escribir: el motor ni encola.
        carlos.engine.sendGroupText(groupId, "sigo aqui?")
        Thread.sleep(1_500)
        assertTrue(
            "un mensaje del expulsado no debe llegar a nadie",
            bea.engine.state.value.messages(groupId).none { it.body == "sigo aqui?" } &&
                ana.engine.state.value.messages(groupId).none { it.body == "sigo aqui?" },
        )
        // Y un mensaje de los que quedan sigue fluyendo, ya sin copia para el
        // expulsado: entregado a 1/1 (solo Bea).
        ana.engine.sendGroupText(groupId, "seguimos")
        espera("el grupo sigue vivo para los que quedan") {
            bea.engine.state.value.messages(groupId).any { it.body == "seguimos" }
        }
        espera("la unica copia pendiente era la de Bea") {
            ana.engine.state.value.messages(groupId)
                .firstOrNull { it.body == "seguimos" }?.entrega == (1 to 1)
        }
        assertTrue(
            "el expulsado no recibe lo posterior",
            carlos.engine.state.value.messages(groupId).none { it.body == "seguimos" },
        )
    }

    @Test
    fun salirDelGrupoAvisaAlAdminYCongelaAlQueSale() {
        val groupId = ana.engine.createGroup("Efimero", listOf(bea.peerId))
        espera("Bea ve la invitacion") {
            bea.engine.state.value.grupo(groupId)?.pendienteAceptar == true
        }
        bea.engine.acceptGroupInvitation(groupId)
        espera("Bea queda en lista") {
            bea.engine.state.value.grupo(groupId)?.enLista == true
        }

        bea.engine.leaveGroup(groupId)
        assertEquals("salido", bea.engine.state.value.grupo(groupId)?.estado)
        espera("el admin registra la salida de Bea") {
            ana.engine.state.value.grupo(groupId)?.miembrosActivos == 1
        }
        // Y lo que Bea intentara despues ni se encola.
        bea.engine.sendGroupText(groupId, "ya me fui")
        Thread.sleep(1_000)
        assertTrue(
            ana.engine.state.value.messages(groupId).none { it.body == "ya me fui" },
        )
    }

    @Test
    fun unMensajeDeGrupoNuncaVisibleParaUnClienteSinLista() {
        // Ana y Bea comparten grupo; Carlos NO esta en el. Si un miembro
        // malicioso reenviara mensajes de grupo a un no-miembro, o la lista
        // aun no llego, el receptor los guarda como huerfanos invisibles (o
        // los ignora), jamas los pinta.
        val groupId = ana.engine.createGroup("Privado", listOf(bea.peerId))
        espera("Bea ve la invitacion") {
            bea.engine.state.value.grupo(groupId)?.pendienteAceptar == true
        }
        bea.engine.acceptGroupInvitation(groupId)
        espera("Bea queda en lista") {
            bea.engine.state.value.grupo(groupId)?.enLista == true
        }
        ana.engine.sendGroupText(groupId, "solo para bea")
        espera("Bea lo recibe") {
            bea.engine.state.value.messages(groupId).any { it.body == "solo para bea" }
        }
        // Carlos no sabe nada de este grupo: ni conversacion ni rastro en la UI.
        assertTrue(carlos.engine.state.value.grupo(groupId) == null)
        assertTrue(carlos.engine.state.value.messages(groupId).isEmpty())
    }
}
