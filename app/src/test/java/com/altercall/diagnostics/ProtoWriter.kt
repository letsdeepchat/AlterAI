package com.altercall.diagnostics

import java.io.ByteArrayOutputStream

/** Minimal protobuf encoder for building tombstone fixtures in tests. */
internal class ProtoWriter {
    private val out = ByteArrayOutputStream()
    private fun raw(v: Long) { var x = v; while (true) { if (x and 0x7fL.inv() == 0L) { out.write(x.toInt()); return }; out.write(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 } }
    fun varint(field: Int, v: Long) = apply { raw((field.toLong() shl 3) or 0); raw(v) }
    fun bytes(field: Int, b: ByteArray) = apply { raw((field.toLong() shl 3) or 2); raw(b.size.toLong()); out.write(b) }
    fun string(field: Int, s: String) = bytes(field, s.toByteArray())
    fun message(field: Int, m: ProtoWriter) = bytes(field, m.toByteArray())
    fun toByteArray(): ByteArray = out.toByteArray()
}

/** A tombstone shaped like debuggerd's tombstone.proto for an abort on the sherpa-tts thread. */
internal fun sampleTombstone(): ByteArray {
    fun frame(pc: Long, file: String, fn: String, off: Long) =
        ProtoWriter().varint(1, pc).varint(2, pc + 0x7000_0000).string(4, fn).varint(5, off).string(6, file)
    val crashing = ProtoWriter().varint(1, 4321).string(2, "sherpa-tts")
        .message(4, frame(0x5c5bc, "/apex/com.android.runtime/lib64/bionic/libc.so", "abort", 164))
        .message(4, frame(0x7a1f0, "/apex/com.android.art/lib64/libart.so", "art::Thread::AssertNoPendingException() const", 412))
        .message(4, frame(0x1234, "/data/app/~~x/com.callion.app/lib/arm64/libsherpa-onnx-jni.so", "", 0))
    val other = ProtoWriter().varint(1, 1000).string(2, "main")
    return ProtoWriter()
        .varint(1, 3) // arch
        .string(2, "OPPO/CPH2495/fingerprint")
        .varint(5, 1000).varint(6, 4321)
        .message(10, ProtoWriter().varint(1, 6).string(2, "SIGABRT").varint(3, -6L and 0xffffffffL).string(4, "SI_TKILL"))
        .string(14, "No pending exception expected: java.lang.NoSuchMethodError: no non-static method \"invoke([F)Ljava/lang/Integer;\"")
        .message(16, ProtoWriter().varint(1, 1000).message(2, other))
        .message(16, ProtoWriter().varint(1, 4321).message(2, crashing))
        .toByteArray()
}
