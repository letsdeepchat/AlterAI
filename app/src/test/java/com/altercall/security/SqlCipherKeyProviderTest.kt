package com.altercall.security

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SqlCipherKeyProviderTest {
    @Test fun `raw key passphrase format is x-quoted lowercase hex`() {
        val raw = byteArrayOf(0x00, 0x0f, 0xab.toByte(), 0xff.toByte())
        assertThat(String(SqlCipherKeyProvider.toRawKeyPassphrase(raw), Charsets.US_ASCII)).isEqualTo("x'000fabff'")
    }

    @Test fun `raw key passphrase length for 256-bit key`() {
        assertThat(SqlCipherKeyProvider.toRawKeyPassphrase(ByteArray(32)).size).isEqualTo(3 + 64)
    }
}
