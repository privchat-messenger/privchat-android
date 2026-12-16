package es.secureaudit.privchat

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.bouncycastle.pqc.crypto.mldsa.MLDSAKeyGenerationParameters
import org.bouncycastle.pqc.crypto.mldsa.MLDSAKeyPairGenerator
import org.bouncycastle.pqc.crypto.mldsa.MLDSAParameters
import org.bouncycastle.pqc.crypto.mldsa.MLDSAPrivateKeyParameters
import org.bouncycastle.pqc.crypto.mldsa.MLDSAPublicKeyParameters
import org.bouncycastle.pqc.crypto.mldsa.MLDSASigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Security
import java.security.Signature

/**
 * Medida de ML-DSA-65 sobre ART, no sobre la JVM del PC
 * (docs/diseno-firmas-postcuanticas.md §1): en Android la aritmetica de
 * BouncyCastle corre en Java puro sobre ART, y el caso que importa es el
 * peor, ponerse al dia con una epoca entera de un canal.
 *
 * Se mide tambien Ed25519 por los DOS proveedores: el que resuelve
 * `Signature.getInstance("Ed25519")` con BouncyCastle en la posicion 1 (que
 * es lo que la app usa hoy) y Conscrypt a proposito, para saber si la
 * suposicion «Ed25519 va nativo en Android» es verdad en esta app.
 *
 * Lo que se afirma como test es solo la correccion (firmar y verificar
 * cierran sobre ART); los tiempos salen por logcat con la etiqueta
 * MEDIDA_PQ y se leen con `adb -s emulator-5558 logcat -d -s MEDIDA_PQ`.
 */
@RunWith(AndroidJUnit4::class)
class MlDsaMedidaTest {

    private companion object {
        const val TAG = "MEDIDA_PQ"
        const val CALENTAR = 20
        const val REPETIR = 60
        /** Una publicacion de canal corta: seq, fecha, hash anterior y texto. */
        const val MENSAJE_BYTES = 300
        /** spk(32) + kem(1184): lo que firma la invitacion. */
        const val INVITACION_BYTES = 32 + 1184
    }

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

    private fun primeraMs(bloque: () -> Unit): Double {
        val t0 = System.nanoTime()
        bloque()
        return (System.nanoTime() - t0) / 1_000_000.0
    }

    private fun linea(texto: String) {
        Log.i(TAG, texto)
    }

    @Test
    fun mlDsa65SobreArt() {
        val proveedores = Security.getProviders().joinToString { it.name }
        linea("proveedores JCA en orden: $proveedores")
        linea("Ed25519 por defecto resuelve a: ${Signature.getInstance("Ed25519").provider.name}")

        val rnd = SecureRandom()
        val mensaje = ByteArray(MENSAJE_BYTES).also { rnd.nextBytes(it) }
        val invitacion = ByteArray(INVITACION_BYTES).also { rnd.nextBytes(it) }

        // ---- ML-DSA-65 ----
        val gen = MLDSAKeyPairGenerator()
        gen.init(MLDSAKeyGenerationParameters(rnd, MLDSAParameters.ml_dsa_65))
        val fria = primeraMs { gen.generateKeyPair() }
        linea("ML-DSA-65 keygen en frio (primera llamada, incluye carga de clases): ${"%.2f".format(fria)} ms")
        val par = gen.generateKeyPair()
        val priv = par.private as MLDSAPrivateKeyParameters
        val pub = par.public as MLDSAPublicKeyParameters
        assertEquals(1952, pub.encoded.size)

        val keygen = medianaMs(REPETIR) { gen.generateKeyPair() }
        linea("ML-DSA-65 keygen mediana: ${"%.2f".format(keygen)} ms")

        fun firmar(datos: ByteArray): ByteArray {
            val s = MLDSASigner()
            s.init(true, priv)
            s.update(datos, 0, datos.size)
            return s.generateSignature()
        }
        fun verificar(datos: ByteArray, firma: ByteArray): Boolean {
            val v = MLDSASigner()
            v.init(false, pub)
            v.update(datos, 0, datos.size)
            return v.verifySignature(firma)
        }

        val firma = firmar(mensaje)
        assertEquals(3309, firma.size)
        assertTrue(verificar(mensaje, firma))
        // Una firma que no es de ese mensaje NO verifica: la correccion, no solo el tiempo.
        assertTrue(!verificar(invitacion, firma))

        val firmarMs = medianaMs(REPETIR) { firmar(mensaje) }
        val verificarMs = medianaMs(REPETIR) { verificar(mensaje, firma) }
        linea("ML-DSA-65 firmar 300 B mediana: ${"%.2f".format(firmarMs)} ms")
        linea("ML-DSA-65 verificar 300 B mediana: ${"%.2f".format(verificarMs)} ms")

        val firmaInv = firmar(invitacion)
        val verificarInvMs = medianaMs(REPETIR) { verificar(invitacion, firmaInv) }
        linea("ML-DSA-65 verificar spk+kem (1216 B) mediana: ${"%.2f".format(verificarInvMs)} ms")

        // ---- Ed25519, por el proveedor que la app usa (BC en la posicion 1) ----
        val kpgBc = KeyPairGenerator.getInstance("Ed25519")
        val edBc = kpgBc.generateKeyPair()
        fun firmarEd(prov: String?, datos: ByteArray, kp: java.security.KeyPair): ByteArray {
            val s = if (prov == null) Signature.getInstance("Ed25519") else Signature.getInstance("Ed25519", prov)
            s.initSign(kp.private)
            s.update(datos)
            return s.sign()
        }
        fun verificarEd(prov: String?, datos: ByteArray, sig: ByteArray, kp: java.security.KeyPair): Boolean {
            val v = if (prov == null) Signature.getInstance("Ed25519") else Signature.getInstance("Ed25519", prov)
            v.initVerify(kp.public)
            v.update(datos)
            return v.verify(sig)
        }
        val sigBc = firmarEd(null, mensaje, edBc)
        assertTrue(verificarEd(null, mensaje, sigBc, edBc))
        val edFirmarBc = medianaMs(REPETIR) { firmarEd(null, mensaje, edBc) }
        val edVerificarBc = medianaMs(REPETIR) { verificarEd(null, mensaje, sigBc, edBc) }
        linea("Ed25519 (${Signature.getInstance("Ed25519").provider.name}) firmar: ${"%.2f".format(edFirmarBc)} ms, verificar: ${"%.2f".format(edVerificarBc)} ms")

        // ---- Ed25519 por Conscrypt, a proposito, para comparar ----
        val conscrypt = runCatching {
            val kpgC = KeyPairGenerator.getInstance("Ed25519", "AndroidOpenSSL")
            val edC = kpgC.generateKeyPair()
            val sigC = firmarEd("AndroidOpenSSL", mensaje, edC)
            assertTrue(verificarEd("AndroidOpenSSL", mensaje, sigC, edC))
            val f = medianaMs(REPETIR) { firmarEd("AndroidOpenSSL", mensaje, edC) }
            val v = medianaMs(REPETIR) { verificarEd("AndroidOpenSSL", mensaje, sigC, edC) }
            f to v
        }
        conscrypt.onSuccess { (f, v) ->
            linea("Ed25519 (AndroidOpenSSL/Conscrypt) firmar: ${"%.2f".format(f)} ms, verificar: ${"%.2f".format(v)} ms")
        }.onFailure {
            linea("Ed25519 por Conscrypt no disponible: ${it.javaClass.simpleName}: ${it.message}")
        }

        // ---- El caso peor: ponerse al dia con una epoca de 32 publicaciones ----
        val posts = (1..32).map { ByteArray(MENSAJE_BYTES).also { b -> rnd.nextBytes(b) } }
        val firmasPq = posts.map { firmar(it) }
        val firmasEd = posts.map { firmarEd(null, it, edBc) }
        val epocaTodoPq = medianaMs(10, calentar = 3) {
            for (i in posts.indices) check(verificar(posts[i], firmasPq[i]))
        }
        val epocaHibridaSello = medianaMs(10, calentar = 3) {
            for (i in posts.indices) check(verificarEd(null, posts[i], firmasEd[i], edBc))
            check(verificar(posts[31], firmasPq[31]))
        }
        val epocaHibridaTodo = medianaMs(10, calentar = 3) {
            for (i in posts.indices) {
                check(verificarEd(null, posts[i], firmasEd[i], edBc))
                check(verificar(posts[i], firmasPq[i]))
            }
        }
        linea("EPOCA 32 posts, 32 verificaciones ML-DSA-65: ${"%.1f".format(epocaTodoPq)} ms")
        linea("EPOCA 32 posts, 32 Ed25519 + 1 sello ML-DSA-65: ${"%.1f".format(epocaHibridaSello)} ms")
        linea("EPOCA 32 posts, 32 Ed25519 + 32 ML-DSA-65 (hibrido en cada post): ${"%.1f".format(epocaHibridaTodo)} ms")
        linea("FIN")
    }
}
