package es.secureaudit.p2pmsg.storage

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifrado en reposo respaldado por el Android Keystore.
 *
 * La clave maestra AES-256-GCM se genera dentro del Keystore y nunca sale
 * de ahí: este proceso solo puede pedirle que cifre o descifre, no puede
 * leer sus bytes. Si el dispositivo tiene StrongBox (Titan M / elemento
 * seguro), la clave vive en el hardware dedicado.
 *
 * Consecuencia deliberada: el material sellado es irrecuperable si se
 * desinstala la app, se borran los datos, o se restaura un backup en otro
 * dispositivo. Para la identidad eso es lo correcto — una identidad que se
 * pudiera exfiltrar del almacenamiento no valdria de nada.
 *
 * Formato del blob sellado: iv(12) | ciphertext+tag.
 */
object KeystoreVault : Sellado {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    /**
     * PrivChatApp inserta BouncyCastle en la posicion 1 de JCA, asi que
     * pedir "AES/GCM/NoPadding" a secas puede resolver a BC, que no sabe
     * operar con una clave del Keystore (no tiene bytes exportables).
     * Nombramos explicitamente el proveedor del Keystore.
     */
    private const val KEYSTORE_CIPHER_PROVIDER = "AndroidKeyStoreBCWorkaround"

    private const val GCM_TAG_BITS = 128
    private const val IV_SIZE = 12

    /** Cifra [plaintext] con la clave maestra [alias], creandola si no existe. */
    fun seal(alias: String, plaintext: ByteArray): ByteArray {
        val cipher = aesGcm()
        cipher.init(Cipher.ENCRYPT_MODE, masterKey(alias))
        val ciphertext = cipher.doFinal(plaintext)
        val iv = cipher.iv
        check(iv.size == IV_SIZE) { "IV inesperado de ${iv.size} bytes" }
        return iv + ciphertext
    }

    /**
     * Descifra un blob producido por [seal].
     *
     * @throws VaultUnavailableException si la clave maestra ya no existe o
     *   el blob no se puede autenticar con ella (backup restaurado en otro
     *   dispositivo, reset de credenciales, fichero corrupto).
     */
    fun open(alias: String, sealed: ByteArray): ByteArray {
        if (sealed.size <= IV_SIZE) {
            throw VaultUnavailableException("Blob sellado demasiado corto (${sealed.size} bytes)")
        }
        val key = existingKey(alias)
            ?: throw VaultUnavailableException("No existe la clave maestra '$alias' en el Keystore")
        return try {
            val cipher = aesGcm()
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, sealed, 0, IV_SIZE))
            cipher.doFinal(sealed, IV_SIZE, sealed.size - IV_SIZE)
        } catch (e: Exception) {
            throw VaultUnavailableException("No se pudo descifrar el blob sellado", e)
        }
    }

    fun hasKey(alias: String): Boolean = existingKey(alias) != null

    /** Borra la clave maestra: todo lo sellado con ella queda ilegible para siempre. */
    fun deleteKey(alias: String) {
        val ks = keyStore()
        if (ks.containsAlias(alias)) ks.deleteEntry(alias)
    }

    // La cara que ve el nucleo (docs/diseno-bots.md §4.2): los mismos cuatro
    // metodos con nombre de la casa. El demonio de bots implementa la misma
    // interfaz con una passphrase, porque un servidor no tiene Keystore.
    override fun sellar(alias: String, claro: ByteArray): ByteArray = seal(alias, claro)
    override fun abrir(alias: String, sellado: ByteArray): ByteArray = open(alias, sellado)
    override fun existe(alias: String): Boolean = hasKey(alias)
    override fun destruir(alias: String) = deleteKey(alias)

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingKey(alias: String): SecretKey? =
        keyStore().getKey(alias, null) as? SecretKey

    private fun masterKey(alias: String): SecretKey = existingKey(alias) ?: generateKey(alias)

    private fun generateKey(alias: String): SecretKey {
        return try {
            generateKey(alias, strongBox = true)
        } catch (e: StrongBoxUnavailableException) {
            // La mayoria de dispositivos no tiene elemento seguro dedicado;
            // el TEE normal sigue siendo suficiente.
            generateKey(alias, strongBox = false)
        }
    }

    private fun generateKey(alias: String, strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            // Exige IV aleatorio por operacion: impide reutilizar nonce con la misma clave.
            .setRandomizedEncryptionRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(spec)
        return generator.generateKey()
    }

    private fun aesGcm(): Cipher = try {
        Cipher.getInstance(TRANSFORMATION, KEYSTORE_CIPHER_PROVIDER)
    } catch (e: java.security.NoSuchProviderException) {
        Cipher.getInstance(TRANSFORMATION)
    }
}
