package com.altercall.ai

/** Counts observed inside the sliding window for the number being screened. */
data class BurstStats(val sameNumberCount: Int, val sequentialPrefixCount: Int)

/**
 * In-memory sliding-window detector for call bursts (no persistence, no I/O on the hot path).
 *
 *  - same-number burst: the exact number called N times in the window
 *  - sequential-prefix burst: N distinct numbers sharing the same E.164 prefix
 *    (number minus last [prefixDropDigits] digits) — the classic "neighbour spoofing"
 *    / rotating DID pattern used by robodialers.
 */
class BurstDetector(
    private val windowMs: Long = 10 * 60 * 1000L,
    private val prefixDropDigits: Int = 3,
    private val maxEntries: Int = 512,
) {
    private data class Seen(val e164: String, val atMs: Long)
    private val seen = ArrayDeque<Seen>()

    @Synchronized
    fun record(e164: String, nowMs: Long) {
        evict(nowMs)
        seen.addLast(Seen(e164, nowMs))
        while (seen.size > maxEntries) seen.removeFirst()
    }

    /** Stats for [e164] EXCLUDING the current call (call [record] after evaluating). */
    @Synchronized
    fun stats(e164: String?, nowMs: Long): BurstStats {
        evict(nowMs)
        if (e164 == null) return BurstStats(0, 0)
        val prefix = prefixOf(e164)
        val same = seen.count { it.e164 == e164 }
        val seq = seen.asSequence().filter { it.e164 != e164 && prefixOf(it.e164) == prefix }.map { it.e164 }.distinct().count()
        return BurstStats(same, seq)
    }

    private fun prefixOf(e164: String) = if (e164.length > prefixDropDigits + 4) e164.dropLast(prefixDropDigits) else e164

    private fun evict(nowMs: Long) {
        while (seen.isNotEmpty() && nowMs - seen.first().atMs > windowMs) seen.removeFirst()
    }
}
