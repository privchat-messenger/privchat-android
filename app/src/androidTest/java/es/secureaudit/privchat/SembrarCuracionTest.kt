package es.secureaudit.privchat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.p2pmsg.crypto.AlmacenPrekeys
import es.secureaudit.p2pmsg.crypto.ClavePrivadaX25519
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.protocol.Invitation
import es.secureaudit.p2pmsg.storage.DatabaseKey
import es.secureaudit.p2pmsg.transport.LoopbackTransport
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.PREFIJO_CURACION
import es.secureaudit.privchat.chat.PREFIJO_RESTABLECIDA
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.chat.abrirSecureStorage
import es.secureaudit.privchat.chat.clavesDe
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * DIAGNÓSTICO del lote 5 de la 2.24.0 (la interfaz de la recuperación
 * invisible). No prueba nada: **siembra** en el almacén de la app instalada
 * los estados que la interfaz tiene que pintar, para verlos después en la
 * compilación de release instalada encima (misma firma de depuración):
 *
 * - Olga: un día sin curarse y sin paquete suyo (T2 con T3).
 * - Diego: restablecida tres veces esta semana (T4) y la última entre dos mensajes (T1).
 * - Elena: restablecida una vez entre dos mensajes (T1).
 * - Fermín: contacto con mensajes sin confirmar (T5 → «Restableciendo…» y, la segunda vez, T6).
 * - Hugo: todo bien (T5 → «No hay nada que arreglar»).
 *
 * Los estados de curación se escriben en los ajustes que lee el motor
 * (`curacion.<peer>`, `restablecida.<peer>`), con el formato de
 * `ChatEngine.Curacion.serializar`: es lo único que no se puede provocar
 * de verdad sin esperar 24 h de reloj. Nunca contra un teléfono real ni los
 * emuladores emparejados: `am instrument` con `adb -s emulator-5602`.
 */
@RunWith(AndroidJUnit4::class)
class SembrarCuracionTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private class PrekeysEnMemoria(private val identity: IdentityKeyPair) : AlmacenPrekeys {
        private val gens = mutableListOf(PrekeyBundle.generate(identity, numOneTime = 0))
        private val otps = LinkedHashMap<String, ClavePrivadaX25519>()
        private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
        @Synchronized override fun vigente() = gens.first()
        @Synchronized override fun generaciones() = gens.toList()
        @Synchronized override fun nuevaOtp(inviteId: String): ByteArray {
            val par = CryptoPrimitives.generateX25519()
            otps[par.publicKey.hex()] = par.jcaPrivate
            return par.publicKey
        }
        @Synchronized override fun otpPrivada(publica: ByteArray) = otps[publica.hex()]
        @Synchronized override fun consumirOtp(publica: ByteArray) { otps.remove(publica.hex()) }
        override fun mantenimiento(ahoraMs: Long) = false
        override fun rotarAhora(): Boolean { gens.add(0, PrekeyBundle.generate(identity, numOneTime = 0)); return true }
        override fun olvidarClaves() {}
    }

    private inner class Vivo(val nombre: String, keys: DatabaseKey.Keys, i: Int) {
        val identity: IdentityKeyPair = IdentityKeyPair.generate()
        val storage = abrirSecureStorage(ctx, "curacion_vivo_$i.db", keys.databasePassphrase)
        val engine = ChatEngine(
            identity = identity,
            prekeys = PrekeysEnMemoria(identity),
            storage = storage,
            transport = LoopbackTransport(PrivChatServices.loopbackAddress(identity.peerId)),
            displayName = nombre,
            attachmentsDir = File(ctx.filesDir, "curacion_att_$i"),
            contentKey = keys.contentKey,
        ).also {
            it.direccionesLocalesPermitidas = true
            it.onIncomingText = { de, texto -> it.sendText(de, "Recibido: ${texto.take(40)}") }
            it.start()
        }
        val peerId: String get() = identity.peerId
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    private fun ahora() = System.currentTimeMillis() / 1000.0

    /**
     * Un intento abierto hace 25 h, en «sin cura», que NO rehizo: si lo
     * marcara como rehecho, la revisión del motor lo daría por demostrado en
     * cuanto viera la sesión sana y lo cerraría con éxito (visto en el
     * emulador el 29-10: sale T1 en vez de T2).
     */
    private fun curacionSinCura(ahora: Double) =
        "${ahora - 25 * 3600};sin_cura;0;0.0;0.0;0;0.0;0.0;0.0;0;3;${ahora - 3600}"

    /** Solo vuelve a poner a Olga en «sin cura» (para repetir las capturas de T2/T3). */
    @Test
    fun soloOlgaSinCura() {
        val engine = AppServices.getOrCreate(ctx).engine
        val keys = clavesDe(ctx).derive()
        val olga = engine.state.value.contacts.first { it.name == "Olga" }.peerId
        val base = abrirSecureStorage(ctx, "privchat.db", keys.databasePassphrase)
        try {
            base.setSetting(PREFIJO_CURACION + olga, curacionSinCura(ahora()))
        } finally {
            base.close()
        }
    }

    @Test
    fun sembrarEstadosDeCuracion() {
        val services = AppServices.getOrCreate(ctx)
        val engine = services.engine
        val keys = clavesDe(ctx).derive()

        // Olga me añade a MÍ (no guardo su invitación): sin paquete suyo, T3.
        val olga = Vivo("Olga", keys, 0)
        olga.engine.addContactFromInvitation(engine.createInvitation("Olga"), "yo")
        olga.engine.sendText(engine.peerId, "Hola, ¿me lees?")
        // Diego, Elena y Hugo: los añado yo, con conversación.
        val diego = Vivo("Diego", keys, 1)
        val elena = Vivo("Elena", keys, 2)
        val hugo = Vivo("Hugo", keys, 3)
        for (v in listOf(diego, elena, hugo)) engine.addContactFromInvitation(v.engine.createInvitation("x"), v.nombre)
        Thread.sleep(3_000)
        for (v in listOf(diego, elena, hugo)) engine.sendText(v.peerId, "Antes de que se rompiera la conversación con ${v.nombre}.")
        Thread.sleep(3_000)
        val medio = ahora()
        Thread.sleep(3_000)
        for (v in listOf(diego, elena)) engine.sendText(v.peerId, "Y esto, después de restablecerse.")
        Thread.sleep(3_000)
        // Fermín: un contacto que no contesta, con mensajes sin confirmar.
        val id = IdentityKeyPair.generate()
        val bundle = PrekeyBundle.generate(id, numOneTime = 0).bundle
        val inv = Invitation.encode(CryptoPrimitives.randomBytes(Invitation.INVITE_ID_BYTES).hex(), PrivChatServices.loopbackAddress(id.peerId), "Fermín", bundle)
        val fermin = engine.addContactFromInvitation(inv, "Fermín")
        engine.sendText(fermin, "¿Sigues ahí? No me llegan tus confirmaciones.")

        // Si el apretón de Olga no llegó (mi invitación lleva la dirección
        // onion, que el bus local no conoce), Olga es un contacto pasivo
        // añadido por mí: T2 sin T3. Se dice en el registro.
        var olgaPeer = olga.peerId
        val limite = System.currentTimeMillis() + 10_000
        while (engine.state.value.contacts.none { it.peerId == olgaPeer } && System.currentTimeMillis() < limite) Thread.sleep(250)
        if (engine.state.value.contacts.none { it.peerId == olgaPeer }) {
            android.util.Log.w("SembrarCuracion", "El apretón de Olga no llegó: Olga queda como contacto pasivo (sin T3)")
            val idc = IdentityKeyPair.generate()
            val bc = PrekeyBundle.generate(idc, numOneTime = 0).bundle
            val ic = Invitation.encode(CryptoPrimitives.randomBytes(Invitation.INVITE_ID_BYTES).hex(), PrivChatServices.loopbackAddress(idc.peerId), "Olga", bc)
            olgaPeer = engine.addContactFromInvitation(ic, "Olga")
        } else {
            android.util.Log.i("SembrarCuracion", "Olga me añadió: sin paquete suyo (T3)")
        }
        // Los ajustes de la curación, en una segunda conexión a la misma base.
        val ahora = ahora()
        val base = abrirSecureStorage(ctx, "privchat.db", keys.databasePassphrase)
        try {
            // inicio;fase;apretones;toqueEn;apretonEn;apretonOtp;leidoPorAnteriorEn;manualEn;toqueRecibidoEn;rehice;peticiones;ultimaPeticionEn
            base.setSetting(PREFIJO_CURACION + olgaPeer, curacionSinCura(ahora))
            base.setSetting(PREFIJO_RESTABLECIDA + diego.peerId, "${ahora - 3 * 86400},${ahora - 86400},$medio")
            base.setSetting(PREFIJO_RESTABLECIDA + elena.peerId, "$medio")
        } finally {
            base.close()
        }
        Thread.sleep(1_000)
    }
}
