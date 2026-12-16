package es.secureaudit.privchat

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import es.secureaudit.p2pmsg.protocol.RetryPolicy
import es.secureaudit.p2pmsg.storage.SecureStorage
import es.secureaudit.privchat.chat.abrirSecureStorage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * La cola de reintentos, contra una base SQLCipher de verdad.
 *
 * Cubre los dos hechos sobre los que se apoya la politica de rendirse. Si
 * cualquiera de los dos dejara de cumplirse, marcar un mensaje como `failed`
 * pasaria de "dejar de sondear" a "perderlo", y el fallo seria silencioso.
 */
@RunWith(AndroidJUnit4::class)
class RetryQueueTest {

    private lateinit var storage: SecureStorage
    private val nombreBase = "test_cola_${System.nanoTime()}.db"

    @Before
    fun abrir() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        storage = abrirSecureStorage(context, nombreBase, "clave-de-prueba".toCharArray())
    }

    @After
    fun cerrar() {
        storage.close()
        ApplicationProvider.getApplicationContext<android.content.Context>()
            .getDatabasePath(nombreBase).delete()
    }

    private fun encolarSaliente(id: String, peer: String = "peer1") {
        storage.enqueueMessage(
            msgId = id,
            peerId = peer,
            direction = "outgoing",
            ciphertextBlob = ByteArray(16) { 7 },
            bucketSize = "small",
            body = "hola",
        )
    }

    /**
     * Un mensaje `failed` tiene que seguir siendo visible para `retryNow`.
     *
     * Es lo que convierte "rendirse" en "dejar de sondear" y no en "perderlo":
     * `retryNow` lo revive, y se dispara solo cuando ese peer vuelve a
     * escribirnos.
     */
    @Test
    fun unMensajeFallidoSigueSiendoRecuperable() {
        encolarSaliente("m1")
        storage.markState("m1", "failed")

        val recuperables = storage.pendingOutgoingIds("peer1")
        assertTrue(
            "un mensaje 'failed' debe seguir apareciendo para el reintento manual",
            recuperables.contains("m1"),
        )
    }

    /** Y uno ya confirmado no debe revivir nunca. */
    @Test
    fun unMensajeConfirmadoNoRevive() {
        encolarSaliente("m2")
        storage.markState("m2", "acked")
        assertTrue(
            "un mensaje ya entregado no puede volver a la cola",
            !storage.pendingOutgoingIds("peer1").contains("m2"),
        )
    }

    /**
     * El reintento manual reinicia la escalera de backoff.
     *
     * Sin esto, "Ahora" serviria una sola vez: el mensaje volveria a esperar 30
     * minutos tras el primer intento, porque `attempt_count` seguiria alto.
     */
    @Test
    fun elReintentoManualReiniciaLaSecuencia() {
        encolarSaliente("m3")
        // Simula que ya agoto la escalera.
        repeat(6) { storage.rescheduleAsPending("m3", 1800.0) }

        storage.markState("m3", "pending")
        storage.scheduleNow("m3")

        val pendiente = storage.dueForRetry("peer1").firstOrNull { it.id == "m3" }
        assertTrue("el mensaje debe estar listo para reintentarse ya", pendiente != null)
        assertEquals(
            "tras el reintento manual el backoff vuelve al principio",
            0,
            pendiente!!.attemptCount,
        )
        assertEquals(
            "y el primer intento vuelve a ser el corto",
            RetryPolicy.BACKOFF_SECONDS.first(),
            RetryPolicy.nextBackoff(pendiente.attemptCount),
            0.001,
        )
    }

    /** `dueForRetry` tiene que traer la fecha de creacion: es lo que decide rendirse. */
    @Test
    fun laColaExponeCuandoSeCreoElMensaje() {
        val antes = System.currentTimeMillis() / 1000.0
        encolarSaliente("m4")
        val despues = System.currentTimeMillis() / 1000.0

        val pendiente = storage.dueForRetry("peer1").first { it.id == "m4" }
        assertTrue(
            "created_at debe ser un epoch plausible, fue ${pendiente.createdAt}",
            pendiente.createdAt >= antes - 1 && pendiente.createdAt <= despues + 1,
        )
    }

    /** El horizonte coincide con el borrado efimero, y eso es deliberado. */
    @Test
    fun elHorizonteCoincideConElBorradoEfimero() {
        assertEquals(
            "rendirse a las 24 h esta atado al TTL efimero: pasado eso no hay nada que entregar",
            24.0 * 60 * 60,
            RetryPolicy.GIVE_UP_SECONDS,
            0.001,
        )
    }
}
