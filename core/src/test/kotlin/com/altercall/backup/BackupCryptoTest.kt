package com.altercall.backup

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCryptoTest {
    private val pass = "correct horse battery".toCharArray()
    private val plain = """{"messages":[{"body":"नमस्ते, kal milte hain ₹500"}]}""".repeat(50).toByteArray()
    // Fewer rounds keep the test fast; the format stores the count, so it opens the same way.
    private fun enc(p: CharArray = pass) = BackupCrypto.encrypt(plain, p, iterations = 20_000)

    @Test fun roundTripsUnicodeAndCompresses() {
        val file = enc()
        assertThat(BackupCrypto.isBackup(file)).isTrue()
        assertThat(file.size).isLessThan(plain.size)
        assertThat(BackupCrypto.decrypt(file, pass)).isEqualTo(plain)
    }

    @Test fun wrongPasswordIsRefused() {
        assertThrows(BackupCrypto.WrongPassword::class.java) { BackupCrypto.decrypt(enc(), "correct horse battery!".toCharArray()) }
    }

    @Test fun anyChangedByteIsRefusedIncludingTheHeader() {
        val file = enc()
        for (i in listOf(10, 14, 30, file.size / 2, file.size - 1)) {
            val bad = file.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertThrows("byte $i", Exception::class.java) { BackupCrypto.decrypt(bad, pass) }
        }
    }

    @Test fun otherFilesAndNewerFormatsAreNamed() {
        assertThrows(BackupCrypto.NotABackup::class.java) { BackupCrypto.decrypt("hello world, not a backup at all....".repeat(4).toByteArray(), pass) }
        val newer = enc().also { it[9] = 9 }
        assertThrows(BackupCrypto.TooNew::class.java) { BackupCrypto.decrypt(newer, pass) }
    }

    @Test fun saltAndIvAreFreshEachTime() {
        assertThat(enc().copyOfRange(0, 41)).isNotEqualTo(enc().copyOfRange(0, 41))
    }

    @Test fun shortPasswordsAreRejectedAndStrengthIsGraded() {
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.encrypt(plain, "short".toCharArray()) }
        assertThat(BackupCrypto.strength("abc")).isEqualTo(0)
        assertThat(BackupCrypto.strength("aaaaaaaa")).isEqualTo(1)
        assertThat(BackupCrypto.strength("asha1957")).isEqualTo(2)
        assertThat(BackupCrypto.strength("Asha#1957-Pune")).isEqualTo(3)
    }
}
