package com.altercall.diagnostics

/**
 * Turns the native-crash tombstone that Android 12+ hands back through
 * ApplicationExitInfo.getTraceInputStream() (a protobuf, debuggerd's tombstone.proto) into a short,
 * readable summary: signal, abort message, and the crashing thread's backtrace.
 *
 * A tiny wire-format reader, no protobuf dependency. Fields used (tombstone.proto):
 *   Tombstone: tid = 6, signal_info = 10, abort_message = 14, threads = 16 (map<uint32, Thread>)
 *   Signal: name = 2, code_name = 4
 *   Thread: id = 1, name = 2, current_backtrace = 4
 *   BacktraceFrame: rel_pc = 1, function_name = 4, function_offset = 5, file_name = 6
 * If the layout ever differs, it falls back to the readable strings in the blob, which still name
 * the library and the abort message.
 */
object TombstoneSummary {

    private const val MAX_FRAMES = 24

    fun summarize(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        return runCatching { structured(bytes) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: runCatching { strings(bytes) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private class Field(val number: Int, val wire: Int, val varint: Long, val start: Int, val end: Int)

    private fun fields(b: ByteArray, from: Int = 0, to: Int = b.size): List<Field> {
        val out = ArrayList<Field>()
        var pos = from
        fun varint(): Long {
            var r = 0L; var shift = 0
            while (true) {
                require(pos < to) { "truncated varint" }
                val x = b[pos++].toInt()
                r = r or ((x and 0x7f).toLong() shl shift)
                if (x and 0x80 == 0) return r
                shift += 7
                require(shift < 64) { "bad varint" }
            }
        }
        while (pos < to) {
            val tag = varint()
            val number = (tag ushr 3).toInt()
            val wire = (tag and 7).toInt()
            require(number > 0) { "bad field number" }
            when (wire) {
                0 -> out += Field(number, wire, varint(), pos, pos)
                1 -> { require(pos + 8 <= to); out += Field(number, wire, 0, pos, pos + 8); pos += 8 }
                2 -> {
                    val n = varint().toInt()
                    require(n >= 0 && pos + n <= to) { "bad length" }
                    out += Field(number, wire, 0, pos, pos + n); pos += n
                }
                5 -> { require(pos + 4 <= to); out += Field(number, wire, 0, pos, pos + 4); pos += 4 }
                else -> error("unsupported wire type $wire")
            }
        }
        return out
    }

    private fun ByteArray.text(f: Field) = String(this, f.start, f.end - f.start, Charsets.UTF_8)

    private fun structured(b: ByteArray): String? {
        val top = fields(b)
        val tid = top.firstOrNull { it.number == 6 && it.wire == 0 }?.varint?.toInt()
        val abort = top.firstOrNull { it.number == 14 && it.wire == 2 }?.let { b.text(it) }?.takeIf { it.isNotBlank() }
        val signal = top.firstOrNull { it.number == 10 && it.wire == 2 }?.let { s ->
            val sf = fields(b, s.start, s.end)
            val name = sf.firstOrNull { it.number == 2 && it.wire == 2 }?.let { b.text(it) }
            val code = sf.firstOrNull { it.number == 4 && it.wire == 2 }?.let { b.text(it) }
            listOfNotNull(name, code?.let { "($it)" }).joinToString(" ").takeIf { it.isNotBlank() }
        }
        // threads: map entries {1: key, 2: Thread}
        val threads = top.filter { it.number == 16 && it.wire == 2 }.mapNotNull { e ->
            val ef = fields(b, e.start, e.end)
            val key = ef.firstOrNull { it.number == 1 && it.wire == 0 }?.varint?.toInt()
            val t = ef.firstOrNull { it.number == 2 && it.wire == 2 } ?: return@mapNotNull null
            key to t
        }
        val crashing = threads.firstOrNull { it.first == tid }?.second ?: threads.firstOrNull()?.second
        val sb = StringBuilder()
        if (signal != null) sb.appendLine("Signal: $signal")
        if (abort != null) sb.appendLine("Abort message: $abort")
        if (crashing != null) {
            val tf = fields(b, crashing.start, crashing.end)
            val name = tf.firstOrNull { it.number == 2 && it.wire == 2 }?.let { b.text(it) }
            val id = tf.firstOrNull { it.number == 1 && it.wire == 0 }?.varint
            sb.appendLine("Thread: ${name ?: "?"} (tid ${id ?: tid ?: "?"})")
            tf.filter { it.number == 4 && it.wire == 2 }.take(MAX_FRAMES).forEachIndexed { i, fr ->
                val ff = fields(b, fr.start, fr.end)
                val pc = ff.firstOrNull { it.number == 1 && it.wire == 0 }?.varint ?: 0L
                val file = ff.firstOrNull { it.number == 6 && it.wire == 2 }?.let { b.text(it) }.orEmpty()
                val fn = ff.firstOrNull { it.number == 4 && it.wire == 2 }?.let { b.text(it) }.orEmpty()
                val off = ff.firstOrNull { it.number == 5 && it.wire == 0 }?.varint ?: 0L
                sb.append("  #%02d pc %016x  %s".format(i, pc, file))
                if (fn.isNotEmpty()) sb.append(" ($fn+$off)")
                sb.appendLine()
            }
        }
        return sb.toString().trimEnd().takeIf { abort != null || signal != null || crashing != null }
    }

    /** Fallback: the readable strings in the blob, in order, deduplicated. */
    private fun strings(b: ByteArray): String {
        val seen = LinkedHashSet<String>()
        val cur = StringBuilder()
        fun flush() { if (cur.length >= 6) seen += cur.toString(); cur.clear() }
        for (x in b) {
            val c = x.toInt() and 0xff
            if (c in 0x20..0x7e) cur.append(c.toChar()) else flush()
            if (seen.size >= 40) break
        }
        flush()
        return seen.joinToString("\n")
    }
}
