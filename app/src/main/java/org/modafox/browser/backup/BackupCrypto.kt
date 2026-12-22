package org.modafox.browser.backup

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Zero-dependency AES-256-GCM encryption for `.modafox` backup files using PBKDF2-HMAC-SHA256.
 *
 * Binary layout:
 * - [0..7]   8-byte magic header ("MFXBK01\0")
 * - [8..23]  16-byte random salt
 * - [24..35] 12-byte random GCM nonce
 * - [36..39] 4-byte big-endian PBKDF2 iteration count
 * - [40..]   AES-256-GCM ciphertext + 16-byte authentication tag (AAD = header bytes [0..39])
 */
internal object BackupCrypto {

    private val MAGIC = byteArrayOf(
        'M'.code.toByte(), 'F'.code.toByte(), 'X'.code.toByte(), 'B'.code.toByte(),
        'K'.code.toByte(), '0'.code.toByte(), '1'.code.toByte(), 0
    )
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val ITERATIONS_BYTES = 4
    private const val HEADER_BYTES = 8 + SALT_BYTES + IV_BYTES + ITERATIONS_BYTES
    private const val GCM_TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val DEFAULT_ITERATIONS = 210_000
    private const val MIN_ITERATIONS = 10_000
    private const val MAX_ITERATIONS = 1_000_000

    fun isEncrypted(data: ByteArray): Boolean {
        if (data.size < HEADER_BYTES + (GCM_TAG_BITS / 8)) return false
        for (i in MAGIC.indices) {
            if (data[i] != MAGIC[i]) return false
        }
        return true
    }

    fun encrypt(plainBytes: ByteArray, password: CharArray, iterations: Int = DEFAULT_ITERATIONS): ByteArray {
        require(password.isNotEmpty()) { "Password must not be empty" }
        val safeIterations = iterations.coerceIn(MIN_ITERATIONS, MAX_ITERATIONS)
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_BYTES)
            .put(MAGIC)
            .put(salt)
            .put(iv)
            .putInt(safeIterations)
            .array()

        val key = deriveKey(password, salt, safeIterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(header)
        val cipherText = cipher.doFinal(plainBytes)
        return ByteBuffer.allocate(header.size + cipherText.size)
            .put(header)
            .put(cipherText)
            .array()
    }

    @Throws(AEADBadTagException::class)
    fun decrypt(encryptedBytes: ByteArray, password: CharArray): ByteArray {
        require(isEncrypted(encryptedBytes)) { "Not an encrypted ModaFox backup" }
        val buf = ByteBuffer.wrap(encryptedBytes)
        val header = ByteArray(HEADER_BYTES)
        buf.get(header)

        val salt = header.copyOfRange(8, 8 + SALT_BYTES)
        val iv = header.copyOfRange(8 + SALT_BYTES, 8 + SALT_BYTES + IV_BYTES)
        val iterations = ByteBuffer.wrap(header, 8 + SALT_BYTES + IV_BYTES, ITERATIONS_BYTES).int
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "Unsupported KDF iteration count" }

        val cipherText = ByteArray(encryptedBytes.size - HEADER_BYTES)
        buf.get(cipherText)

        val key = deriveKey(password, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(header)
        return cipher.doFinal(cipherText)
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
