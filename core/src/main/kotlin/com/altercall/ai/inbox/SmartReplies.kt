package com.altercall.ai.inbox

/**
 * Suggested replies for a personal text, worked out on the phone from the last message alone. Rule-based, so it is
 * instant, needs no model file and nothing leaves the phone. Answers in the language the message was written in:
 * English, Hinglish (Hindi in Latin letters) or Hindi (Devanagari). The Hindi uses "karte hain" style plural forms
 * so a suggestion never assumes the user's gender.
 *
 * Callers must not ask for suggestions on codes, bank alerts, business senders or anything filed as spam.
 */
object SmartReplies {
    enum class Lang { EN, HINGLISH, HI }

    private enum class Intent { WHERE, CALL, WHEN, THANKS, CONGRATS, HOW_ARE_YOU, SORRY, QUESTION, OTHER }

    const val MAX = 3

    fun suggest(lastIncoming: String): List<String> {
        val text = lastIncoming.trim()
        if (text.isEmpty() || CODE.containsMatchIn(text) || text.length > 600) return emptyList()
        val lang = language(text)
        return REPLIES.getValue(intent(text.lowercase())).getValue(lang).take(MAX)
    }

    fun language(text: String): Lang {
        if (text.any { it in 'ऀ'..'ॿ' }) return Lang.HI
        val words = WORD.findAll(text.lowercase()).map { it.value }.toList()
        val hits = words.count { it in HINGLISH_MARKERS }
        return if (hits >= 1 && (hits >= 2 || words.size <= 4)) Lang.HINGLISH else Lang.EN
    }

    private fun intent(t: String): Intent = when {
        has(t, "where are you", "where r u", "wru", "where are u", "kahan ho", "kaha ho", "kidhar ho", "kaha pe ho", "kahan pahunche",
            "reached?", "reached yet", "pahunche?", "pahunch gaye?", "pahuche kya", "eta", "how far", "how long will",
            "कहाँ हो", "कहां हो", "पहुँचे?", "पहुंचे?") -> Intent.WHERE
        has(t, "call me", "call back", "call karo", "call kar", "call kijiye", "phone karo", "phone kar", "give me a call", "can you call",
            "ring me", "कॉल करो", "फोन करो", "फ़ोन करो", "कॉल कीजिए") -> Intent.CALL
        has(t, "happy birthday", "hbd", "congrats", "congratulations", "badhai", "badhaai", "mubarak", "बधाई", "जन्मदिन", "मुबारक") -> Intent.CONGRATS
        has(t, "thank", "thanks", "thx", "tysm", "shukriya", "dhanyavad", "dhanyawad", "धन्यवाद", "शुक्रिया") -> Intent.THANKS
        has(t, "sorry", "my bad", "maaf", "maafi", "माफ़", "माफ", "सॉरी") -> Intent.SORRY
        has(t, "how are you", "how r u", "how are u", "how's it going", "hows it going", "what's up", "whats up", "kaise ho", "kaisi ho",
            "kya haal", "kaisa hai", "कैसे हो", "कैसी हो", "क्या हाल") -> Intent.HOW_ARE_YOU
        has(t, "what time", "when will", "when are", "when do", "when should", "kitne baje", "kab aa", "kab tak", "kab milte", "kab milna",
            "कितने बजे", "कब आ", "कब तक") -> Intent.WHEN
        t.trimEnd().endsWith("?") || QUESTION_START.containsMatchIn(t) -> Intent.QUESTION
        else -> Intent.OTHER
    }

    private fun has(t: String, vararg cues: String) = cues.any { c ->
        if (c.any { it in 'ऀ'..'ॿ' }) t.contains(c)
        else Regex("(?<![a-z])" + Regex.escape(c) + "(?![a-z])").containsMatchIn(t)
    }

    private val WORD = Regex("""[a-z]+""")
    /** A code or OTP: never suggest a reply that could be mistaken for sharing it. */
    private val CODE = Regex("""(?i)\b(otp|code|pin|password)\b.{0,30}\d{4,8}|\d{4,8}.{0,30}\b(otp|code)\b""")
    private val QUESTION_START = Regex("""^(are|can|could|will|would|do|did|does|is|shall|should|have|has)\s+(you|u|we|it|i)\b|^(kya|kyaa)\b|^क्या""")
    private val HINGLISH_MARKERS = setOf(
        "hai", "hain", "ho", "hoon", "hu", "kya", "kahan", "kaha", "kab", "kaise", "kaisi", "aap", "tum", "nahi", "nahin", "haan",
        "accha", "acha", "theek", "thik", "bhai", "yaar", "kar", "karo", "karna", "raha", "rahi", "rahe", "gaya", "gayi", "abhi",
        "kal", "aaj", "mujhe", "tujhe", "bata", "batao", "chalo", "chal", "mein", "bhi", "toh", "ji", "baje", "jaldi", "ghar",
    )

    private val REPLIES: Map<Intent, Map<Lang, List<String>>> = mapOf(
        Intent.WHERE to mapOf(
            Lang.EN to listOf("On my way", "10 more minutes", "Almost there"),
            Lang.HINGLISH to listOf("Raste mein hoon", "10 min aur lagenge", "Bas paas mein hoon"),
            Lang.HI to listOf("रास्ते में हूँ", "10 मिनट और लगेंगे", "बस पास में हूँ"),
        ),
        Intent.CALL to mapOf(
            Lang.EN to listOf("Calling you in 5 min", "Can't talk now, will call later", "Can you text instead?"),
            Lang.HINGLISH to listOf("5 min mein call karte hain", "Abhi baat nahi ho payegi, baad mein call karte hain", "Message kar do please"),
            Lang.HI to listOf("5 मिनट में कॉल करते हैं", "अभी बात नहीं हो पाएगी, बाद में कॉल करते हैं", "मैसेज कर दीजिए"),
        ),
        Intent.WHEN to mapOf(
            Lang.EN to listOf("In 30 minutes", "Around 6 PM", "Let me check and tell you"),
            Lang.HINGLISH to listOf("Aadhe ghante mein", "Shaam 6 baje", "Check karke batate hain"),
            Lang.HI to listOf("आधे घंटे में", "शाम 6 बजे", "देखकर बताते हैं"),
        ),
        Intent.THANKS to mapOf(
            Lang.EN to listOf("You're welcome!", "Anytime 🙂", "No problem"),
            Lang.HINGLISH to listOf("Koi baat nahi", "Welcome 🙂", "Arre, mention not"),
            Lang.HI to listOf("कोई बात नहीं", "आपका स्वागत है", "🙂"),
        ),
        Intent.CONGRATS to mapOf(
            Lang.EN to listOf("Thank you so much!", "Thanks a lot 🙏", "Thank you!"),
            Lang.HINGLISH to listOf("Thank you so much!", "Bahut shukriya 🙏", "Dhanyavaad!"),
            Lang.HI to listOf("बहुत धन्यवाद!", "शुक्रिया 🙏", "धन्यवाद!"),
        ),
        Intent.HOW_ARE_YOU to mapOf(
            Lang.EN to listOf("I'm good, you?", "All good here!", "Doing well, thanks"),
            Lang.HINGLISH to listOf("Main theek hoon, aap?", "Sab badhiya!", "Badhiya, tum batao"),
            Lang.HI to listOf("मैं ठीक हूँ, आप?", "सब बढ़िया!", "बढ़िया, आप बताइए"),
        ),
        Intent.SORRY to mapOf(
            Lang.EN to listOf("No worries", "It's okay", "All good"),
            Lang.HINGLISH to listOf("Koi baat nahi", "Chalta hai", "It's okay"),
            Lang.HI to listOf("कोई बात नहीं", "चलता है", "ठीक है"),
        ),
        Intent.QUESTION to mapOf(
            Lang.EN to listOf("Yes", "No", "Let me check"),
            Lang.HINGLISH to listOf("Haan", "Nahi", "Check karke batate hain"),
            Lang.HI to listOf("हाँ", "नहीं", "देखकर बताते हैं"),
        ),
        Intent.OTHER to mapOf(
            Lang.EN to listOf("OK", "Sounds good", "👍"),
            Lang.HINGLISH to listOf("Theek hai", "Accha", "👍"),
            Lang.HI to listOf("ठीक है", "अच्छा", "👍"),
        ),
    )
}
