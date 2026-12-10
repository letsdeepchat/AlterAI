package com.altercall.ai.tts

/**
 * Splits a script into synthesis chunks for streaming neural TTS.
 *
 * Latency model: first-audio latency ≈ synth(chunk₀), and every later chunk is synthesised while
 * the previous one plays. So chunk₀ is kept short (split at the first clause boundary once
 * it exceeds [firstChunkMaxChars]); later chunks are whole sentences, merged up to
 * [maxChars] so prosody isn't broken into choppy fragments.
 */
object SentenceChunker {

    private val SENTENCE_END = Regex("(?<=[.!?])\\s+(?=[A-Z0-9\"'(\\[])")
    private val CLAUSE = Regex("(?<=[,;:—–])\\s+")
    private val ABBREVIATIONS = setOf("mr.", "mrs.", "ms.", "dr.", "st.", "no.", "vs.", "e.g.", "i.e.", "etc.")

    fun chunk(text: String, firstChunkMaxChars: Int = 60, maxChars: Int = 220): List<String> {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()

        val sentences = mergeAbbreviations(clean.split(SENTENCE_END))
        val out = ArrayList<String>()
        for ((i, s) in sentences.withIndex()) {
            if (i == 0 && s.length > firstChunkMaxChars) {
                val clauses = s.split(CLAUSE)
                if (clauses.size > 1) {
                    out += clauses.first()
                    out += clauses.drop(1).joinToString(" ")
                    continue
                }
            }
            out += s
        }
        // Merge short tail sentences (but never into chunk 0) to keep natural phrasing.
        val merged = ArrayList<String>()
        out.forEachIndexed { i, c ->
            val last = merged.lastOrNull()
            if (i > 1 && last != null && last.length + 1 + c.length <= maxChars && c.length < 40) {
                merged[merged.size - 1] = "$last $c"
            } else merged += c
        }
        return merged.flatMap { hardWrap(it, maxChars) }
    }

    private fun mergeAbbreviations(parts: List<String>): List<String> {
        val out = ArrayList<String>()
        for (p in parts) {
            val prev = out.lastOrNull()
            if (prev != null && ABBREVIATIONS.any { prev.lowercase().endsWith(it) }) out[out.size - 1] = "$prev $p" else out += p
        }
        return out
    }

    /** Last resort for run-on text with no punctuation: wrap on word boundaries. */
    private fun hardWrap(s: String, max: Int): List<String> {
        if (s.length <= max) return listOf(s)
        val words = s.split(' ')
        val res = ArrayList<String>()
        val sb = StringBuilder()
        for (w in words) {
            if (sb.isNotEmpty() && sb.length + 1 + w.length > max) { res += sb.toString(); sb.clear() }
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(w)
        }
        if (sb.isNotEmpty()) res += sb.toString()
        return res
    }
}
