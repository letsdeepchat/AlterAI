package com.altercall.ai

/**
 * Cleans what the user types in Rules › AI greeting script before it is persisted and later spoken.
 *
 * - Never cuts a surrogate pair in half when truncating (an emoji at the limit used to leave a lone
 *   surrogate, which is not valid UTF-16 and can't be encoded as UTF-8 by the settings store).
 * - Drops control characters (pasted text can carry NULs, tabs, zero-width marks are kept).
 * - Name: one line, collapsed spaces. Greeting: keeps line breaks.
 * - Blank input falls back to the defaults, so the call greeting never says "assistant for ."
 */
object GreetingScriptInput {
    const val MAX_NAME = 40
    const val MAX_GREETING = 400
    const val DEFAULT_NAME = "the owner"

    fun name(raw: String?): String =
        (raw ?: "").filterNot { it.isISOControl() && !it.isWhitespace() }
            .replace(WHITESPACE, " ").trim()
            .takeSafely(MAX_NAME).trim()
            .ifBlank { DEFAULT_NAME }

    fun greeting(raw: String?): String =
        (raw ?: "").replace("\r\n", "\n")
            .filterNot { it.isISOControl() && it != '\n' }
            .trim()
            .takeSafely(MAX_GREETING).trim()
            .ifBlank { ScreeningStateMachine.Script.DEFAULT_GREETING }

    /** take(n) that backs off one char instead of splitting a surrogate pair. */
    fun String.takeSafely(n: Int): String {
        if (length <= n) return this
        val end = if (n > 0 && this[n - 1].isHighSurrogate()) n - 1 else n
        return substring(0, end)
    }

    private val WHITESPACE = Regex("\\s+")
}
