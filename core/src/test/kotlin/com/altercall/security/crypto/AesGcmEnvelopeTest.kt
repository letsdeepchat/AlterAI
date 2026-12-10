package com.altercall.security.crypto

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

class AesGcmEnvelopeTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val aad = "altercall.db.passphrase.v1".toByteArray()

    @Test fun roundTrip() {
        val secret = ByteArray(32) { it.toByte() }
        val env = AesGcmEnvelope.seal(key, secret, aad)
        assertThat(AesGcmEnvelope.open(key, env, aad)).isEqualTo(secret)
    }

    @Test fun freshIvPerSeal() {
        val a = AesGcmEnvelope.seal(key, ByteArray(32), aad)
        val b = AesGcmEnvelope.seal(key, ByteArray(32), aad)
        assertThat(a).isNotEqualTo(b)
    }

    @Test fun tamperDetected() {
        val env = AesGcmEnvelope.seal(key, ByteArray(32), aad)
        env[env.size - 1] = (env[env.size - 1].toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { AesGcmEnvelope.open(key, env, aad) }
    }

    @Test fun wrongAadRejected() {
        val env = AesGcmEnvelope.seal(key, ByteArray(32), aad)
        assertThrows(AEADBadTagException::class.java) { AesGcmEnvelope.open(key, env, "other".toByteArray()) }
    }

    @Test fun wipeZeroes() {
        val b = ByteArray(8) { 7 }; b.wipe(); assertThat(b.all { it == 0.toByte() }).isTrue()
    }
}
