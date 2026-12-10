package com.altercall.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TombstoneSummaryTest {

    @Test fun `summarises signal, abort message and the crashing thread's backtrace`() {
        val s = TombstoneSummary.summarize(sampleTombstone())!!
        assertTrue(s, s.contains("Signal: SIGABRT (SI_TKILL)"))
        assertTrue(s, s.contains("Abort message: No pending exception expected: java.lang.NoSuchMethodError"))
        assertTrue(s, s.contains("Thread: sherpa-tts (tid 4321)")) // the crashing tid, not the first map entry
        assertTrue(s, s.contains("#00 pc 000000000005c5bc  /apex/com.android.runtime/lib64/bionic/libc.so (abort+164)"))
        assertTrue(s, s.contains("#02 pc 0000000000001234  /data/app/~~x/com.callion.app/lib/arm64/libsherpa-onnx-jni.so"))
    }

    @Test fun `falls back to readable strings when the layout is unexpected`() {
        val junk = byteArrayOf(0x0f, 0x7f) + "libsherpa-onnx-jni.so".toByteArray() + byteArrayOf(0x00) + "Abort message here".toByteArray()
        val s = TombstoneSummary.summarize(junk)!!
        assertTrue(s, s.contains("libsherpa-onnx-jni.so"))
        assertTrue(s, s.contains("Abort message here"))
    }

    @Test fun `empty input gives nothing`() {
        assertNull(TombstoneSummary.summarize(ByteArray(0)))
        assertEquals(null, TombstoneSummary.summarize(byteArrayOf(1, 2, 3)))
    }
}
