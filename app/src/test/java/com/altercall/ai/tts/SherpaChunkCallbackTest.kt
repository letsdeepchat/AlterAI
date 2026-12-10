package com.altercall.ai.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression test for the 1.0.1 SIGABRT. sherpa-onnx's JNI looks the TTS callback up as
 * invoke([F)Ljava/lang/Integer; on the callback object's class. A Kotlin lambda does not have
 * that method (only invoke(Object): Object), so the lookup failed and ART aborted the app.
 */
class SherpaChunkCallbackTest {

    @Test fun `declares the exact JVM method sherpa's JNI looks up`() {
        val m = SherpaChunkCallback::class.java.getDeclaredMethod("invoke", FloatArray::class.java)
        assertEquals(Integer::class.java, m.returnType) // boxed: "([F)Ljava/lang/Integer;"
        assertTrue(java.lang.reflect.Modifier.isPublic(m.modifiers))
    }

    @Test fun `a plain Kotlin lambda lacks that method, which is why it crashed`() {
        val lambda: (FloatArray) -> Int = { 1 }
        val found = runCatching { lambda.javaClass.getMethod("invoke", FloatArray::class.java) }.isSuccess
        assertEquals(false, found)
    }

    @Test fun `counts samples and maps continue and stop to sherpa's 1 and 0`() {
        var calls = 0
        val cb = SherpaChunkCallback { calls++ < 1 }
        assertEquals(SherpaChunkCallback.CONTINUE, cb(FloatArray(100)))
        assertEquals(SherpaChunkCallback.STOP, cb(FloatArray(50)))
        assertEquals(150, cb.totalSamples)
    }

    @Test fun `an exception in the consumer stops generation instead of escaping into native code`() {
        val cb = SherpaChunkCallback { error("player gone") }
        assertEquals(SherpaChunkCallback.STOP, cb(FloatArray(10)))
    }
}
