package com.altercall.backup

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-encrypted backup files, made and opened on the phone. Nothing about the password or the key is stored
 * anywhere: lose the password and the file can't be opened, by Callion or anyone else.
 *
 * Layout: "CALLIONBK" magic, format version (1 byte), PBKDF2 iterations (4 bytes), salt (16), IV (12), then
 * AES-256-GCM over the gzipped payload. The whole header is the GCM associated data, so changing any byte of it
 * (say, lowering the iteration count) makes the file fail to open instead of weakening it.
 */
object BackupCrypto {
    private val MAGIC = "CALLIONBK".toByteArray(Charsets.US_ASCII)
    const val VERSION: Byte = 1
    /** OWASP's 2023 figure for PBKDF2-HMAC-SHA256. About a second on a mid-range phone, once per backup or restore. */
    const val ITERATIONS = 600_000
    const val MIN_PASSWORD = 8
    private const val SALT = 16
    private const val IV = 12
    private const val TAG_BITS = 128
    private val HEADER = MAGIC.size + 1 + 4 + SALT + IV

    class WrongPassword : Exception("Wrong password, or the file was changed")
    class NotABackup : Exception("This isn't a Callion backup file")
    class TooNew : Exception("This backup was made by a newer version of Callion")

    fun encrypt(plain: ByteArray, password: CharArray, iterations: Int = ITERATIONS, random: SecureRandom = SecureRandom()): ByteArray {
        require(password.size >= MIN_PASSWORD) { "Password must be at least $MIN_PASSWORD characters" }
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER).put(MAGIC).put(VERSION).putInt(iterations).put(salt).put(iv).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(header)
        return header + cipher.doFinal(gzip(plain))
    }

    fun decrypt(file: ByteArray, password: CharArray): ByteArray {
        if (!isBackup(file)) throw NotABackup()
        val buf = ByteBuffer.wrap(file)
        buf.position(MAGIC.size)
        val version = buf.get()
        if (version > VERSION) throw TooNew()
        val iterations = buf.int
        if (iterations !in 10_000..10_000_000) throw NotABackup()
        val salt = ByteArray(SALT).also { buf.get(it) }
        val iv = ByteArray(IV).also { buf.get(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(file, 0, HEADER)
        val packed = try {
            cipher.doFinal(file, HEADER, file.size - HEADER)
        } catch (e: AEADBadTagException) {
            throw WrongPassword()
        }
        return gunzip(packed)
    }

    fun isBackup(file: ByteArray) = file.size > HEADER + TAG_BITS / 8 && file.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    /** A rough guide for the password field: 0 = too short, 1 = weak, 2 = fair, 3 = strong. */
    fun strength(password: CharSequence): Int {
        if (password.length < MIN_PASSWORD) return 0
        val classes = listOf(
            password.any(Char::isLowerCase), password.any(Char::isUpperCase), password.any(Char::isDigit),
            password.any { !it.isLetterOrDigit() },
        ).count { it }
        val distinct = password.toSet().size
        return when {
            password.length >= 14 && distinct >= 8 -> 3
            password.length >= 10 && classes >= 3 && distinct >= 6 -> 3
            classes >= 2 && distinct >= 5 -> 2
            else -> 1
        }
    }

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
    private fun gunzip(b: ByteArray): ByteArray = GZIPInputStream(b.inputStream()).use { it.readBytes() }
}
