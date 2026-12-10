package com.altercall.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a device/emulator against the real AndroidKeyStore (hardware-backed where available). */
@RunWith(AndroidJUnit4::class)
class AndroidKeystoreInstrumentedTest {
    private val alias = "altercall_test_${System.nanoTime()}"
    private val km = KeystoreManager(AndroidKeystoreKeySource(), alias)

    @After fun tearDown() = km.destroyMasterKey()

    @Test fun roundTripWithHardwareKey() {
        val secret = ByteArray(32) { it.toByte() }
        assertThat(km.unwrap(km.wrap(secret, "db"), "db")).isEqualTo(secret)
        assertThat(km.securityLevel()).isNotNull()
    }

    @Test fun keyIsNonExportable() {
        km.wrap(ByteArray(1), "db")
        val key = AndroidKeystoreKeySource().getOrCreate(alias)
        assertThat(key.encoded).isNull()
    }
}
