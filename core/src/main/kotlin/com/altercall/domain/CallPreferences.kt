package com.altercall.domain

/** Phone settings › Advanced › Caller ID announcement. */
enum class AnnounceMode(val label: String) { ALWAYS("Always"), HEADSET("Only when using a headset"), NEVER("Never") }

/** Phone settings › General › Incoming call gesture. */
enum class AnswerGesture(val label: String) { TAP("Tap buttons"), SWIPE("Swipe to answer") }

/** Phone settings › General › Display options. */
enum class ContactSort(val label: String) { FIRST_NAME("First name"), LAST_NAME("Last name") }
enum class NameFormat(val label: String) { FIRST_FIRST("First name first"), LAST_FIRST("Last name first") }

object QuickResponses {
    val DEFAULTS = listOf(
        "Can't talk now. What's up?",
        "I'll call you right back.",
        "I'll call you later.",
        "Can't talk now. Call me later?",
    )
    const val MAX = 6
    const val MAX_LENGTH = 160

    /** Trimmed, non-blank, de-duplicated, at most [MAX] replies of [MAX_LENGTH] chars; never empty. */
    fun sanitize(list: List<String>): List<String> =
        list.map { it.trim().take(MAX_LENGTH) }.filter { it.isNotEmpty() }.distinct().take(MAX).ifEmpty { DEFAULTS }
}

/** Display name for "Last name first": "Priya Sharma" → "Sharma, Priya". Single-word names are unchanged. */
fun formatName(name: String, format: NameFormat): String {
    if (format == NameFormat.FIRST_FIRST) return name
    val parts = name.trim().split(Regex("\\s+"))
    if (parts.size < 2 || name.any { it.isDigit() }) return name
    return parts.last() + ", " + parts.dropLast(1).joinToString(" ")
}

/** Sort key for Display options › Sort by. */
fun sortKey(name: String, sort: ContactSort): String {
    val n = name.trim().lowercase()
    if (sort == ContactSort.FIRST_NAME) return n
    val parts = n.split(Regex("\\s+"))
    return if (parts.size < 2) n else parts.last() + " " + parts.dropLast(1).joinToString(" ")
}
