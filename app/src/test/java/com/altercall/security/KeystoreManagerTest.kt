package com.altercall.security

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** JVM test: same wrap/unwrap code path as production, with a software AES key standing in for AndroidKeyStore. */
class KeystoreManagerTest {

    private class FakeKeySource : MasterKeySource {
        val keys = HashMap<String, SecretKey>()
        override fun getOrCreate(alias: String) = keys.getOrPut(alias) { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }
        override fun exists(alias: String) = alias in keys
        override fun delete(alias: String) { keys.remove(alias) }
        override fun securityLevel(alias: String): KeySecurityLevel? = KeySecurityLevel.SOFTWARE
    }

    private val source = FakeKeySource()
    private val km = KeystoreManager(source)

    @Test fun `wrap then unwrap returns the secret`() {
        val secret = ByteArray(32) { (it * 7).toByte() }
        assertThat(km.unwrap(km.wrap(secret, "db"), "db")).isEqualTo(secret)
    }

    @Test fun `master key is created lazily and reused`() {
        assertThat(km.hasMasterKey()).isFalse()
        km.wrap(ByteArray(4), "db")
        val first = source.keys[KeystoreManager.MASTER_ALIAS]
        km.wrap(ByteArray(4), "db")
        assertThat(source.keys[KeystoreManager.MASTER_ALIAS]).isSameInstanceAs(first)
    }

    @Test fun `purpose binding prevents blob substitution`() {
        val blob = km.wrap(ByteArray(32), "db")
        assertThrows(AEADBadTagException::class.java) { km.unwrap(blob, "other") }
    }

    @Test fun `destroying master key makes blobs unrecoverable`() {
        val blob = km.wrap(ByteArray(32), "db")
        km.destroyMasterKey()
        assertThrows(KeyLostException::class.java) { km.unwrap(blob, "db") }
    }

    @Test fun `a new master key cannot open old blobs`() {
        val blob = km.wrap(ByteArray(32), "db")
        km.destroyMasterKey()
        km.wrap(ByteArray(1), "warmup") // regenerates
        assertThrows(AEADBadTagException::class.java) { km.unwrap(blob, "db") }
    }

    @Test fun `ciphertext does not contain plaintext`() {
        val secret = "super-secret-passphrase-0123456789".toByteArray()
        val blob = km.wrap(secret, "db")
        assertThat(String(blob, Charsets.ISO_8859_1)).doesNotContain("super-secret")
    }
}
