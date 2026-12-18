package app.gamenative

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.IvParameterSpec

/**
 * Crypto class that uses the Android KeyStore
 * Reference: https://github.com/philipplackner/EncryptedDataStore
 */
object Crypto {

    private const val ALGORITHM = KeyProperties.KEY_ALGORITHM_AES
    private const val BLOCK_MODE = KeyProperties.BLOCK_MODE_CBC
    private const val KEY_ALIAS = "pluvia_secret"
    private const val PADDING = KeyProperties.ENCRYPTION_PADDING_PKCS7
    private const val TRANSFORMATION = "$ALGORITHM/$BLOCK_MODE/$PADDING"

    private val keyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    // Thread 'Safety'
    private fun getCipher(): Cipher = Cipher.getInstance(TRANSFORMATION)

    // First use may come from two stores. Only one caller should create the shared key.
    @Synchronized
    private fun getKey(): SecretKey {
        val existingKey = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        return existingKey?.secretKey ?: createKey()
    }

    private fun createKey(): SecretKey {
        return KeyGenerator
            .getInstance(ALGORITHM)
            .apply {
                val keySpec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                init(
                    keySpec.setBlockModes(BLOCK_MODE)
                        .setEncryptionPaddings(PADDING)
                        .setRandomizedEncryptionRequired(true)
                        .setUserAuthenticationRequired(false)
                        .setKeySize(256)
                        .build(),
                )
            }
            .generateKey()
    }

    fun encrypt(bytes: ByteArray): ByteArray {
        require(bytes.isNotEmpty()) {
            "Input bytes cannot be empty"
        }

        val cipher = getCipher()
        cipher.init(Cipher.ENCRYPT_MODE, getKey())
        return cipher.iv + cipher.doFinal(bytes)
    }

    fun decrypt(bytes: ByteArray): ByteArray {
        val cipher = getCipher()

        require(bytes.size > cipher.blockSize) {
            "Input bytes too short to contain IV and data. " +
                "Minimum length is ${cipher.blockSize + 1}"
        }

        val iv = bytes.copyOfRange(0, cipher.blockSize)
        val data = bytes.copyOfRange(cipher.blockSize, bytes.size)
        cipher.init(Cipher.DECRYPT_MODE, getKey(), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    /**
     * Encrypts raw bytes into a Base64 string suitable for storing in a file.
     * The IV is prepended to the ciphertext before encoding.
     */
    fun encryptToString(bytes: ByteArray): String =
        android.util.Base64.encodeToString(encrypt(bytes), android.util.Base64.NO_WRAP)

    /**
     * Decrypts a Base64 string produced by [encryptToString]. Returns null when
     * the input is not a valid encrypted payload.
     */
    fun decryptFromString(value: String): ByteArray? =
        runCatching { decrypt(android.util.Base64.decode(value, android.util.Base64.NO_WRAP)) }.getOrNull()
}
