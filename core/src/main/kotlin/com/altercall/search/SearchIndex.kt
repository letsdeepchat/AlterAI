package com.altercall.search

import java.text.Normalizer
import java.util.Locale

/** What the user typed, prepared once per search. Text matches ignore case and accents; numbers ignore spaces, dashes and +91 / 0. */
class SearchQuery private constructor(val text: String, private val words: List<String>, private val digits: String?) {

    val isBlank: Boolean get() = text.isEmpty()

    /** How well a row matches, best first, or null when it doesn't. */
    internal fun rank(name: String, number: String): Int? {
        if (isBlank) return RANK_ANY
        if (digits != null) {
            val at = number.indexOf(digits)
            // The start of the number, or of its national part after a country code (10 digits left).
            if (at == 0 || (at > 0 && number.length - at == NATIONAL_DIGITS)) return RANK_START
            if (at > 0) return RANK_INSIDE
        }
        return when {
            name == text -> RANK_EXACT
            name.startsWith(text) -> RANK_START
            words.all { startsAWord(name, it) } -> RANK_WORDS
            name.contains(text) || words.all { it in name } -> RANK_INSIDE
            else -> null
        }
    }

    private fun startsAWord(name: String, word: String): Boolean {
        var at = name.indexOf(word)
        while (at >= 0) {
            if (at == 0 || !name[at - 1].isLetterOrDigit()) return true
            at = name.indexOf(word, at + 1)
        }
        return false
    }

    companion object {
        private const val NATIONAL_DIGITS = 10
        private const val RANK_EXACT = 0
        private const val RANK_START = 1
        private const val RANK_WORDS = 2
        private const val RANK_INSIDE = 3
        private const val RANK_ANY = 4
        private val MARKS = Regex("\\p{Mn}+")
        private val SPACES = Regex("\\s+")

        fun of(typed: String): SearchQuery {
            val text = fold(typed)
            val numeric = text.any(Char::isDigit) && text.all { it.isDigit() || it in "+-() " }
            val digits = if (!numeric) null else text.filter(Char::isDigit).let { d ->
                if (text.startsWith("+91") && d.length > 2) d.drop(2) else d.trimStart('0').ifEmpty { d }
            }
            return SearchQuery(text, text.split(' ').filter { it.isNotEmpty() }, digits)
        }

        /** Lower case, single spaces and no accents, so "jose" finds "José". */
        internal fun fold(s: String): String {
            val lower = s.trim().lowercase(Locale.ROOT)
            val plain = if (lower.all { it.code < 128 }) lower else Normalizer.normalize(lower, Normalizer.Form.NFD).replace(MARKS, "")
            return if ("  " in plain || '\t' in plain) plain.replace(SPACES, " ") else plain
        }
    }
}

/**
 * An in-memory search over names and phone numbers. Everything slow (folding case and accents, picking the digits out
 * of numbers) happens once when the index is built, so a keystroke only compares ready-made strings: a few
 * milliseconds for thousands of rows, with no database or contacts query. Held only in memory, never saved.
 */
class SearchIndex<T>(items: List<T>, name: (T) -> String, number: (T) -> String?) {

    private class Row<T>(val item: T, val name: String, val number: String)

    private val rows = items.map { Row(it, SearchQuery.fold(name(it)), number(it).orEmpty().filter(Char::isDigit)) }

    val size: Int get() = rows.size
    val items: List<T> get() = rows.map { it.item }

    /** Best match first; equally good matches keep the order the index was built in. A blank query returns everything. */
    fun ranked(query: SearchQuery): List<T> {
        if (query.isBlank) return items
        return rows.mapNotNull { r -> query.rank(r.name, r.number)?.let { it to r.item } }.sortedBy { it.first }.map { it.second }
    }

    /** Every match in the order the index was built in (call history: newest first). A blank query returns everything. */
    fun matches(query: SearchQuery): List<T> =
        if (query.isBlank) items else rows.filter { query.rank(it.name, it.number) != null }.map { it.item }

    companion object { fun <T> empty(): SearchIndex<T> = SearchIndex(emptyList(), { "" }, { null }) }
}
