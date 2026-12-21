package com.sonnik.topower.data

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** STP1 = magic + salt + nonce + ciphertext + tag. Параметры фиксированы версией формата. */
internal object ProtectedBackup {
    const val MIN_LENGTH = 10
    private val magic = "SonnikToPower/STP1\n".toByteArray()
    private const val SALT = 16
    private const val NONCE = 12
    private const val TAG = 16
    private val headerSize = magic.size + SALT + NONCE
    private val random = SecureRandom()

    fun matches(bytes: ByteArray) = bytes.size >= magic.size && magic.indices.all { bytes[it] == magic[it] }

    fun seal(json: String, password: CharArray): ByteArray {
        require(password.size >= MIN_LENGTH && password.any { !it.isWhitespace() })
        val header = magic + ByteArray(SALT + NONCE).also(random::nextBytes)
        val cipher = cipher(Cipher.ENCRYPT_MODE, header, password)
        val plain = json.toByteArray()
        return try {
            header + cipher.doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun open(bytes: ByteArray, password: CharArray): BackupFile {
        require(matches(bytes) && bytes.size > headerSize + TAG)
        val cipher = cipher(Cipher.DECRYPT_MODE, bytes.copyOf(headerSize), password)
        val plain = cipher.doFinal(bytes, headerSize, bytes.size - headerSize)
        return try {
            BackupCodec.decode(plain.toString(Charsets.UTF_8))
        } finally {
            plain.fill(0)
        }
    }

    private fun cipher(mode: Int, header: ByteArray, password: CharArray): Cipher {
        val salt = header.copyOfRange(magic.size, magic.size + SALT)
        val nonce = header.copyOfRange(magic.size + SALT, headerSize)
        val spec = PBEKeySpec(password, salt, 600_000, 256)
        val derived = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(derived, "AES"), GCMParameterSpec(TAG * 8, nonce))
                updateAAD(header)
            }
        } finally {
            derived.fill(0)
        }
    }
}
