package es.secureaudit.privchat

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.MlKem
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.crypto.X3DH
import es.secureaudit.p2pmsg.protocol.Envelope
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.SecureRandom

/**
 * Medida sobre ART para el cierre de la criptografia
 * (docs/diseno-cierre-criptografia.md): lo que cuesta hoy sellar y abrir un
 * sobre con la X25519 de identidad, lo que costaria con una clave de sobre
 * derivada del ratchet (y la prueba por contacto que eso exige al abrir), el
 * primer sobre hibrido con ML-KEM, y responder un PQXDH probando varias
 * generaciones de prekeys. Mismo patron que MlDsaMedidaTest; los tiempos
 * salen por logcat con la etiqueta MEDIDA_SOBRE.
 */
@RunWith(AndroidJUnit4::class)
class SobreMedidaTest {

    private companion object {
        const val TAG = "MEDIDA_SOBRE"
        const val CALENTAR = 20
        const val REPETIR = 60
        /** cabecera sellada sin handshake: flags(1) + peer_id(16), mas nonce y tag. */
        const val CABECERA_BYTES = 17
        const val CUERPO_BYTES = 1121
    }

    private val rnd = SecureRandom()

    private fun medianaMs(veces: Int, calentar: Int = CALENTAR, bloque: () -> Unit): Double {
        repeat(calentar) { bloque() }
        val t = DoubleArray(veces) {
            val t0 = System.nanoTime()
            bloque()
            (System.nanoTime() - t0) / 1_000_000.0
        }
        t.sort()
        return t[veces / 2]
    }

    private fun f(x: Double) = "%.3f".format(x)
    private fun linea(s: String) = Log.i(TAG, s)

    @Test
    fun sobreSobreArt() {
        linea("INICIO sobre sellado sobre ART")
        val destinatario = CryptoPrimitives.generateX25519()
        val peerId = "0123456789abcdef0123456789abcdef"
        val cuerpo = ByteArray(CUERPO_BYTES).also { rnd.nextBytes(it) }

        // ---- 1. Hoy: X25519 efimera + acuerdo + HKDF + AEAD ----
        val sellarHoy = medianaMs(REPETIR) { Envelope.seal(destinatario.publicKey, peerId, null, cuerpo) }
        val sobre = Envelope.seal(destinatario.publicKey, peerId, null, cuerpo)
        val abrirHoy = medianaMs(REPETIR) { Envelope.open(destinatario.jcaPrivate, sobre) }
        linea("HOY sellar (X25519 nueva + acuerdo + HKDF + AEAD): ${f(sellarHoy)} ms")
        linea("HOY abrir (acuerdo + HKDF + AEAD): ${f(abrirHoy)} ms; sobre de ${sobre.size} B")

        // ---- 2. Con clave de sobre de sesion: HKDF(clave_epoca, sal) + AEAD ----
        val claveEpoca = CryptoPrimitives.randomBytes(32)
        val cabecera = ByteArray(CABECERA_BYTES).also { rnd.nextBytes(it) }
        val aad = java.security.MessageDigest.getInstance("SHA-256").digest(cuerpo)
        val info = "privchat-sobre-sesion-v1".toByteArray()
        fun sellarSesion(): Pair<ByteArray, ByteArray> {
            val sal = CryptoPrimitives.randomBytes(32)
            val k = CryptoPrimitives.hkdf(claveEpoca, salt = sal, info = info, length = 32)
            return sal to CryptoPrimitives.aeadEncrypt(k, aad, cabecera)
        }
        val sellarSesionMs = medianaMs(REPETIR) { sellarSesion() }
        val (sal, sellada) = sellarSesion()
        val abrirUna = medianaMs(REPETIR) {
            val k = CryptoPrimitives.hkdf(claveEpoca, salt = sal, info = info, length = 32)
            CryptoPrimitives.aeadDecrypt(k, aad, sellada)
        }
        linea("SESION sellar (HKDF + AEAD de 17 B): ${f(sellarSesionMs)} ms")
        linea("SESION abrir con la clave buena: ${f(abrirUna)} ms")

        // La prueba por contacto: N contactos x 2 claves (epoca actual y
        // siguiente) que NO abren, y al final la buena. Es el peor caso: el
        // sobre es del ultimo contacto que se prueba.
        for (n in intArrayOf(10, 100, 1000)) {
            val claves = Array(n * 2) { CryptoPrimitives.randomBytes(32) }
            val ms = medianaMs(if (n >= 1000) 10 else 30, calentar = 3) {
                for (c in claves) {
                    val k = CryptoPrimitives.hkdf(c, salt = sal, info = info, length = 32)
                    try {
                        CryptoPrimitives.aeadDecrypt(k, aad, sellada)
                    } catch (_: Exception) {
                    }
                }
                val k = CryptoPrimitives.hkdf(claveEpoca, salt = sal, info = info, length = 32)
                CryptoPrimitives.aeadDecrypt(k, aad, sellada)
            }
            linea("SESION abrir probando $n contactos x 2 claves (peor caso): ${f(ms)} ms")
        }

        // ---- 3. Primer sobre hibrido: DH de identidad + ML-KEM ----
        val kem = MlKem.generateKeyPair()
        val hibridoSellar = medianaMs(REPETIR) {
            val e = CryptoPrimitives.generateX25519()
            val dh = CryptoPrimitives.x25519Agree(e.jcaPrivate, destinatario.publicKey)
            val enc = MlKem.encapsulate(kem.publicKey)
            CryptoPrimitives.hkdf(dh + enc.sharedSecret, salt = e.publicKey, info = info, length = 32)
        }
        val e = CryptoPrimitives.generateX25519()
        val enc = MlKem.encapsulate(kem.publicKey)
        val hibridoAbrir = medianaMs(REPETIR) {
            val dh = CryptoPrimitives.x25519Agree(destinatario.jcaPrivate, e.publicKey)
            val ss = MlKem.decapsulate(kem.privateKey, enc.ciphertext)
            CryptoPrimitives.hkdf(dh + ss, salt = e.publicKey, info = info, length = 32)
        }
        linea("PRIMER SOBRE hibrido sellar (X25519 + encapsular): ${f(hibridoSellar)} ms; +${MlKem.CIPHERTEXT_BYTES} B en ese sobre")
        linea("PRIMER SOBRE hibrido abrir (acuerdo + desencapsular): ${f(hibridoAbrir)} ms")

        // ---- 4. Responder PQXDH probando generaciones de prekeys ----
        val alicia = IdentityKeyPair.generate()
        val bruno = IdentityKeyPair.generate()
        val generaciones = (1..3).map { PrekeyBundle.generate(bruno, numOneTime = 0) }
        val (secretosA, inicial) = X3DH.initiate(alicia, generaciones[2].bundle)
        val responderUna = medianaMs(REPETIR) {
            X3DH.respond(generaciones[2].signedPrekeyPrivateJca, emptyMap(), bruno, inicial, generaciones[2].kemPrivate)
        }
        val responderTres = medianaMs(REPETIR) {
            var ok = false
            for (g in generaciones) {
                val s = X3DH.respond(g.signedPrekeyPrivateJca, emptyMap(), bruno, inicial, g.kemPrivate)
                if (s.rootKey.contentEquals(secretosA.rootKey)) { ok = true; break }
            }
            check(ok)
        }
        assertArrayEquals(
            secretosA.rootKey,
            X3DH.respond(generaciones[2].signedPrekeyPrivateJca, emptyMap(), bruno, inicial, generaciones[2].kemPrivate).rootKey,
        )
        linea("PQXDH responder con la generacion buena: ${f(responderUna)} ms")
        linea("PQXDH responder probando 3 generaciones (peor caso, la buena es la ultima): ${f(responderTres)} ms")
        val generarPrekeys = medianaMs(20, calentar = 3) { PrekeyBundle.generate(bruno, numOneTime = 1) }
        linea("Generar una generacion de prekeys (spk + kem + 1 otp + firma hibrida): ${f(generarPrekeys)} ms")

        assertTrue(sellarHoy > 0)
        linea("FIN")
    }
}
