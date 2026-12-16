package es.secureaudit.p2pmsg.crypto

import es.secureaudit.p2pmsg.assertTrue

/**
 * Reproduce el escenario real que se observo entre dos dispositivos: el primer
 * mensaje se confirma, el segundo se queda en "enviado, sin confirmar" para
 * siempre, y a partir de ahi **nada** vuelve a descifrarse en ninguna direccion
 * — ni los mensajes ni el trafico de relleno.
 *
 * El transporte estaba descartado como causa: la autoprueba onion daba ida y
 * vuelta en 2,4 s mientras los sobres seguian fallando con
 * `AEADBadTagException`. Asi que el fallo tiene que estar en el ratchet, y
 * estos tests lo acorralan sin necesidad de dispositivos ni de Tor.
 */
private fun setup(): Pair<RatchetState, RatchetState> {
    val rootKey = CryptoPrimitives.randomBytes(32)
    val bobDh = CryptoPrimitives.generateX25519()
    val secretos = SessionSecrets(
        rootKey = rootKey,
        headerKeyIniciador = CryptoPrimitives.randomBytes(32),
        headerKeyReceptor = CryptoPrimitives.randomBytes(32),
    )
    return RatchetState.initSender(secretos, bobDh.publicKey) to
        RatchetState.initReceiver(secretos, bobDh.publicKey, bobDh.jcaPrivate)
}

private val AAD = "conversacion".toByteArray()

/**
 * El caso exacto de la conversacion rota.
 *
 * A escribe dos mensajes. B los recibe y contesta a cada uno con su ACK, pero
 * entre medias B envia trafico de relleno que **se pierde por el camino** — que
 * es lo normal: `sendDummy` no pasa por la cola de reintentos, si no llega da
 * igual. La pregunta es si A puede seguir descifrando los ACK de B despues de
 * ese hueco.
 */
fun test_ack_still_decrypts_after_a_lost_dummy() {
    val (a, b) = setup()

    val ct1 = a.encrypt("mensaje uno".toByteArray(), AAD, 0)
    b.decrypt(ct1, AAD).plaintext

    val ack1 = b.encrypt("ack-1".toByteArray(), AAD, 0)
    assertTrue(String(a.decrypt(ack1, AAD).plaintext) == "ack-1", "el primer ACK debe descifrar")

    // Relleno de B hacia A que no llega nunca. B ya ha gastado el eslabon.
    b.encrypt("relleno".toByteArray(), AAD, 0)

    val ct2 = a.encrypt("mensaje dos".toByteArray(), AAD, 0)
    b.decrypt(ct2, AAD).plaintext

    val ack2 = b.encrypt("ack-2".toByteArray(), AAD, 0)
    assertTrue(
        String(a.decrypt(ack2, AAD).plaintext) == "ack-2",
        "el segundo ACK debe descifrar aunque se perdiera un relleno por el camino",
    )
}

/** Varios paquetes perdidos seguidos, en la misma epoca. */
fun test_survives_several_consecutive_losses() {
    val (a, b) = setup()

    val ct = a.encrypt("arranque".toByteArray(), AAD, 0)
    b.decrypt(ct, AAD).plaintext

    repeat(5) { b.encrypt("relleno perdido".toByteArray(), AAD, 0) }

    val bueno = b.encrypt("este si llega".toByteArray(), AAD, 0)
    assertTrue(
        String(a.decrypt(bueno, AAD).plaintext) == "este si llega",
        "cinco perdidas seguidas no pueden romper la cadena",
    )
}

/**
 * Perdidas cruzandose con un DH-ratchet, que es lo que de verdad pasa cuando
 * las dos partes hablan a la vez: cada vuelta cambia la clave DH y abre una
 * epoca nueva, y los paquetes perdidos quedan en la epoca anterior.
 */
fun test_survives_loss_across_a_dh_ratchet_step() {
    val (a, b) = setup()

    val ct1 = a.encrypt("uno".toByteArray(), AAD, 0)
    b.decrypt(ct1, AAD).plaintext

    // B contesta (abre epoca nueva) pero ese paquete se pierde.
    b.encrypt("respuesta perdida".toByteArray(), AAD, 0)
    // Y manda otro relleno, tambien perdido.
    b.encrypt("relleno perdido".toByteArray(), AAD, 0)

    // Ahora B manda algo que si llega, ya en la epoca nueva.
    val bueno = b.encrypt("el bueno".toByteArray(), AAD, 0)
    assertTrue(
        String(a.decrypt(bueno, AAD).plaintext) == "el bueno",
        "A debe saltar los perdidos de la epoca nueva",
    )

    // Y la conversacion tiene que seguir viva en los dos sentidos.
    val ct2 = a.encrypt("dos".toByteArray(), AAD, 0)
    assertTrue(String(b.decrypt(ct2, AAD).plaintext) == "dos", "A->B debe seguir funcionando")
}

/**
 * Los dos hablan a la vez sin haber recibido lo del otro: cada uno cree que
 * abre una epoca nueva. Es exactamente lo que produce el trafico de relleno
 * automatico corriendo en ambos lados a la vez.
 */
fun test_survives_simultaneous_sends_from_both_sides() {
    val (a, b) = setup()

    val ct1 = a.encrypt("uno".toByteArray(), AAD, 0)
    b.decrypt(ct1, AAD).plaintext

    // B responde; A todavia no lo ha visto.
    val deB = b.encrypt("de B".toByteArray(), AAD, 0)
    // A, sin saberlo, manda lo suyo en la epoca vieja.
    val deA = a.encrypt("de A".toByteArray(), AAD, 0)

    // Ahora se cruzan.
    assertTrue(String(a.decrypt(deB, AAD).plaintext) == "de B", "A debe abrir lo de B")
    assertTrue(String(b.decrypt(deA, AAD).plaintext) == "de A", "B debe abrir lo de A, de la epoca anterior")
}
