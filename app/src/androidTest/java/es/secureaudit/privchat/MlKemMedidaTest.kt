package es.secureaudit.privchat

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.MlKem
import es.secureaudit.p2pmsg.crypto.RatchetState
import es.secureaudit.p2pmsg.crypto.SessionSecrets
import es.secureaudit.p2pmsg.storage.RatchetStateCodec
import org.bouncycastle.pqc.crypto.mlkem.MLKEMExtractor
import org.bouncycastle.pqc.crypto.mlkem.MLKEMGenerator
import org.bouncycastle.pqc.crypto.mlkem.MLKEMKeyGenerationParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMKeyPairGenerator
import org.bouncycastle.pqc.crypto.mlkem.MLKEMParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMPrivateKeyParameters
import org.bouncycastle.pqc.crypto.mlkem.MLKEMPublicKeyParameters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.SecureRandom

/**
 * Medida de ML-KEM-768 sobre ART para el diseño del ratchet post-cuantico
 * (docs/diseno-ratchet-postcuantico.md §2), con el mismo patron que
 * [MlDsaMedidaTest]: lo que se afirma como test es solo la correccion; los
 * tiempos salen por logcat con la etiqueta MEDIDA_PQ_KEM y se leen con
 * `adb -s emulator-5558 logcat -d -s MEDIDA_PQ_KEM`.
 *
 * Lo que se mide, y por que cada cosa:
 *
 * 1. Las tres operaciones del KEM (generar, encapsular, desencapsular), que
 *    son lo que cuesta cerrar una epoca post-cuantica.
 * 2. Si la privada puede guardarse como **semilla** de 64 bytes (FIPS 203
 *    §3.3) en vez de los 2400 bytes expandidos, y cuanto cuesta reexpandirla
 *    en cada uso: decide como se persiste dentro del estado del ratchet.
 * 3. El paso DH de hoy (`dhRatchetStep`: un X25519 nuevo, dos acuerdos, dos
 *    pasos de raiz) y lo que le añade la **prueba de plegado**: un paso de
 *    raiz mas y un AEAD que falla sobre un cuerpo de 1 KB.
 * 4. El ratchet real en ida y vuelta (cada mensaje abre epoca DH, que es lo
 *    que pasa en esta app porque el ACK viaja por el ratchet) y encima el
 *    **peor caso** del diseño: una epoca KEM cerrandose cada dos mensajes.
 * 5. Las claves saltadas hasta MAX_SKIP y el codec del estado, para dejar
 *    escrito que no cambian de orden de magnitud.
 */
@RunWith(AndroidJUnit4::class)
class MlKemMedidaTest {

    private companion object {
        const val TAG = "MEDIDA_PQ_KEM"
        const val CALENTAR = 20
        const val REPETIR = 60
        /** Un cuerpo del bucket de texto: paquete de 1024 B. */
        const val CUERPO_BYTES = 1024
        const val IDA_Y_VUELTA = 1000
    }

    private val rnd = SecureRandom()
    private val params = MLKEMParameters.ml_kem_768
    private val aad = "conversacion".toByteArray()

    private fun medianaMs(veces: Int, calentar: Int = CALENTAR, bloque: () -> Unit): Double {
        repeat(calentar) { bloque() }
        val tiempos = DoubleArray(veces) {
            val t0 = System.nanoTime()
            bloque()
            (System.nanoTime() - t0) / 1_000_000.0
        }
        tiempos.sort()
        return tiempos[veces / 2]
    }

    private fun totalMs(bloque: () -> Unit): Double {
        val t0 = System.nanoTime()
        bloque()
        return (System.nanoTime() - t0) / 1_000_000.0
    }

    private fun linea(texto: String) {
        Log.i(TAG, texto)
    }

    private fun f(x: Double) = "%.3f".format(x)

    private fun pareja(): Pair<RatchetState, RatchetState> {
        val secretos = SessionSecrets(
            rootKey = CryptoPrimitives.randomBytes(32),
            headerKeyIniciador = CryptoPrimitives.randomBytes(32),
            headerKeyReceptor = CryptoPrimitives.randomBytes(32),
        )
        val bobDh = CryptoPrimitives.generateX25519()
        return RatchetState.initSender(secretos, bobDh.publicKey) to
            RatchetState.initReceiver(secretos, bobDh.publicKey, bobDh.jcaPrivate)
    }

    /** Lo mismo que hace `hkdfRootStep` en DoubleRatchet.kt. */
    private fun pasoRaiz(root: ByteArray, entrada: ByteArray): ByteArray =
        CryptoPrimitives.hkdf(entrada, salt = root, info = "dr-root-step-he".toByteArray(), length = 96)

    @Test
    fun mlKem768SobreArt() {
        linea("INICIO ML-KEM-768 sobre ART")

        // ---- 1. Las tres operaciones ----
        val gen = MLKEMKeyPairGenerator()
        gen.init(MLKEMKeyGenerationParameters(rnd, params))
        val fria = totalMs { gen.generateKeyPair() }
        linea("keygen en frio (primera llamada, incluye carga de clases): ${f(fria)} ms")

        val par = gen.generateKeyPair()
        val pub = par.public as MLKEMPublicKeyParameters
        val priv = par.private as MLKEMPrivateKeyParameters
        assertEquals(MlKem.PUBLIC_KEY_BYTES, pub.encoded.size)
        linea("tallas: publica ${pub.encoded.size} B, privada expandida ${priv.encoded.size} B, semilla ${priv.seed?.size ?: -1} B")

        val keygenMs = medianaMs(REPETIR) { gen.generateKeyPair() }
        val encap = MLKEMGenerator(rnd).generateEncapsulated(pub)
        assertEquals(MlKem.CIPHERTEXT_BYTES, encap.encapsulation.size)
        val encapsMs = medianaMs(REPETIR) { MLKEMGenerator(rnd).generateEncapsulated(pub) }
        val decapsMs = medianaMs(REPETIR) { MLKEMExtractor(priv).extractSecret(encap.encapsulation) }
        assertArrayEquals(encap.secret, MLKEMExtractor(priv).extractSecret(encap.encapsulation))
        linea("keygen mediana: ${f(keygenMs)} ms")
        linea("encapsular mediana: ${f(encapsMs)} ms")
        linea("desencapsular mediana: ${f(decapsMs)} ms")
        linea("EPOCA completa (keygen + encaps + decaps): ${f(keygenMs + encapsMs + decapsMs)} ms")

        // Por la fachada que usa la app, para que el numero sea el de verdad.
        val parApp = MlKem.generateKeyPair()
        val encApp = MlKem.encapsulate(parApp.publicKey)
        val fachadaMs = medianaMs(REPETIR) { MlKem.decapsulate(parApp.privateKey, encApp.ciphertext) }
        linea("MlKem.decapsulate (fachada de la app, privada expandida de ${parApp.privateKey.size} B): ${f(fachadaMs)} ms")

        // ---- 2. La semilla como forma de la privada ----
        val semilla = priv.seed
        if (semilla != null) {
            val desdeSemilla = MLKEMPrivateKeyParameters(params, semilla)
            assertArrayEquals(
                "la privada reconstruida desde la semilla debe desencapsular lo mismo",
                encap.secret, MLKEMExtractor(desdeSemilla).extractSecret(encap.encapsulation),
            )
            assertArrayEquals("misma publica desde la semilla", pub.encoded, desdeSemilla.publicKeyParameters.encoded)
            val reexpandirMs = medianaMs(REPETIR) { MLKEMPrivateKeyParameters(params, semilla) }
            val decapsDesdeSemillaMs = medianaMs(REPETIR) {
                MLKEMExtractor(MLKEMPrivateKeyParameters(params, semilla)).extractSecret(encap.encapsulation)
            }
            linea("semilla ${semilla.size} B -> reexpandir: ${f(reexpandirMs)} ms; reexpandir + desencapsular: ${f(decapsDesdeSemillaMs)} ms")
        } else {
            linea("semilla: BC no la conserva en esta version; habria que guardar los ${priv.encoded.size} B expandidos")
        }

        // ---- 3. El paso DH de hoy y la prueba de plegado ----
        val remoto = CryptoPrimitives.generateX25519()
        var root = CryptoPrimitives.randomBytes(32)
        val pasoDhMs = medianaMs(REPETIR) {
            val propio = CryptoPrimitives.generateX25519()
            val dh1 = CryptoPrimitives.x25519Agree(propio.jcaPrivate, remoto.publicKey)
            root = pasoRaiz(root, dh1).copyOfRange(0, 32)
            val nuevo = CryptoPrimitives.generateX25519()
            val dh2 = CryptoPrimitives.x25519Agree(nuevo.jcaPrivate, remoto.publicKey)
            root = pasoRaiz(root, dh2).copyOfRange(0, 32)
        }
        linea("paso DH de hoy (X25519 nuevo + 2 acuerdos + 2 pasos de raiz): ${f(pasoDhMs)} ms")

        val ss = CryptoPrimitives.randomBytes(32)
        val cuerpoAjeno = CryptoPrimitives.aeadEncrypt(CryptoPrimitives.randomBytes(32), aad, ByteArray(CUERPO_BYTES))
        val pruebaPlegadoMs = medianaMs(REPETIR) {
            val dh = CryptoPrimitives.randomBytes(32)
            val candidato = pasoRaiz(root, dh + ss)
            val cadena = CryptoPrimitives.hkdf(candidato.copyOfRange(32, 64), ByteArray(32), "dr-chain-step".toByteArray(), 64)
            try {
                CryptoPrimitives.aeadDecrypt(cadena.copyOfRange(32, 64), aad, cuerpoAjeno)
            } catch (_: Exception) {
                // Es lo esperado: el candidato equivocado no abre.
            }
        }
        linea("prueba de plegado que falla (paso de raiz + paso de cadena + AEAD de 1 KB que no abre): ${f(pruebaPlegadoMs)} ms")

        // ---- 4. El ratchet real, ida y vuelta ----
        val (a, b) = pareja()
        val claro = ByteArray(CUERPO_BYTES).also { rnd.nextBytes(it) }
        // Cada vuelta abre epoca DH en los dos lados: es la conversacion de
        // esta app, donde el ACK viaja por el ratchet.
        val baseMs = totalMs {
            repeat(IDA_Y_VUELTA) {
                b.decrypt(a.encrypt(claro, aad, 0), aad)
                a.decrypt(b.encrypt(claro, aad, 0), aad)
            }
        }
        linea("RATCHET HOY: $IDA_Y_VUELTA idas y vueltas (${2 * IDA_Y_VUELTA} mensajes, ${2 * IDA_Y_VUELTA} pasos DH): ${f(baseMs)} ms = ${f(baseMs / (2 * IDA_Y_VUELTA))} ms/mensaje")

        // El peor caso del diseño: en cada paso DH el receptor prueba el
        // plegado (un intento que falla y otro que abre, aqui contado como el
        // que falla, que es el caro), y una epoca KEM se cierra cada DOS
        // mensajes (dos carriles, cada uno cerrando cada cuatro paquetes).
        val (c, d) = pareja()
        var kp = gen.generateKeyPair()
        val peorMs = totalMs {
            repeat(IDA_Y_VUELTA) { i ->
                d.decrypt(c.encrypt(claro, aad, 0), aad)
                pruebaPlegadoFallida(root, ss, cuerpoAjeno)
                a.decrypt(b.encrypt(claro, aad, 0), aad)
                pruebaPlegadoFallida(root, ss, cuerpoAjeno)
                // Una epoca por vuelta = una cada dos mensajes.
                val pubK = kp.public as MLKEMPublicKeyParameters
                val privK = kp.private as MLKEMPrivateKeyParameters
                val e = MLKEMGenerator(rnd).generateEncapsulated(pubK)
                MLKEMExtractor(privK).extractSecret(e.encapsulation)
                kp = gen.generateKeyPair()
                if (i == 0) linea("(peor caso en marcha)")
            }
        }
        linea("PEOR CASO: $IDA_Y_VUELTA idas y vueltas + prueba de plegado en cada paso + una epoca KEM cada 2 mensajes: ${f(peorMs)} ms = ${f(peorMs / (2 * IDA_Y_VUELTA))} ms/mensaje")

        // ---- 5. Claves saltadas y codec, para constancia ----
        val (e1, e2) = pareja()
        e2.decrypt(e1.encrypt(claro, aad, 0), aad)
        val cifrados = (1..1000).map { e1.encrypt(claro, aad, 0) }
        val saltoMs = totalMs { e2.decrypt(cifrados.last(), aad) }
        linea("MAX_SKIP: descifrar el mensaje 1000 saltando 999 (999 pasos de cadena + 999 claves guardadas): ${f(saltoMs)} ms")
        val jsonConSaltos = RatchetStateCodec.encode(e2)
        val codecMs = medianaMs(20, calentar = 3) { RatchetStateCodec.decode(RatchetStateCodec.encode(e2)) }
        linea("codec del estado con 999 claves saltadas: ${jsonConSaltos.length} caracteres, ida y vuelta ${f(codecMs)} ms")
        val (g1, _) = pareja()
        val jsonLimpio = RatchetStateCodec.encode(g1)
        val codecLimpioMs = medianaMs(REPETIR) { RatchetStateCodec.decode(RatchetStateCodec.encode(g1)) }
        linea("codec del estado limpio: ${jsonLimpio.length} caracteres, ida y vuelta ${f(codecLimpioMs)} ms")
        // Lo que el estado PQ añadiria en hexadecimal: semilla(64) + publica
        // pendiente(1184) + buffer de reensamblado(2272) + secreto(32).
        val extraHex = (64 + 1184 + 2272 + 32) * 2
        val hexMs = medianaMs(REPETIR) {
            val bytes = ByteArray(extraHex / 2)
            val hex = bytes.joinToString("") { "%02x".format(it) }
            ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }
        linea("hex de los ${extraHex / 2} B que añadiria el estado PQ (ida y vuelta): ${f(hexMs)} ms")

        assertTrue(baseMs > 0 && peorMs > 0)
        linea("FIN")
    }

    private fun pruebaPlegadoFallida(root: ByteArray, ss: ByteArray, cuerpoAjeno: ByteArray) {
        val candidato = pasoRaiz(root, CryptoPrimitives.randomBytes(32) + ss)
        val cadena = CryptoPrimitives.hkdf(candidato.copyOfRange(32, 64), ByteArray(32), "dr-chain-step".toByteArray(), 64)
        try {
            CryptoPrimitives.aeadDecrypt(cadena.copyOfRange(32, 64), aad, cuerpoAjeno)
        } catch (_: Exception) {
        }
    }
}
