package com.altercall.ai

import com.altercall.domain.CallerIntent
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/** 1.3.0: callers who speak Hinglish (Hindi in Latin letters, as speech-to-text writes it) or Hindi in Devanagari. */
class IntentClassifierHindiTest {
    private val c = IntentClassifier()

    private val cases = listOf(
        // Scams
        "Main bank se bol raha hoon, aapka account block ho jayega. Abhi OTP batao." to CallerIntent.SCAM_URGENCY,
        "Sir aapka KYC pending hai, khata band ho jayega, turant update karna hoga" to CallerIntent.SCAM_URGENCY,
        "Aapke naam ka parcel pakda gaya hai, usme drugs mile hain, police case darj hoga" to CallerIntent.SCAM_URGENCY,
        "Papa main hoon, accident ho gaya, turant paise bhejo" to CallerIntent.SCAM_URGENCY,
        "Aapki bijli kat jayegi aaj raat, bill update nahi hua" to CallerIntent.SCAM_URGENCY,
        "मैं बैंक से बोल रहा हूँ, आपका खाता बंद हो जाएगा, ओटीपी बताइए" to CallerIntent.SCAM_URGENCY,
        "आपकी लॉटरी लगी है, इनाम के लिए तुरंत पैसे भेजो" to CallerIntent.SCAM_URGENCY,
        "मैं सीबीआई से बोल रहा हूँ, आप डिजिटल अरेस्ट में हैं" to CallerIntent.SCAM_URGENCY,
        // Delivery
        "Bhaiya aapka parcel aaya hai, gate pe khada hoon, neeche aao" to CallerIntent.DELIVERY,
        "Amazon se delivery hai, aapka order hai, ghar ke bahar hoon" to CallerIntent.DELIVERY,
        "सर आपका पार्सल है, डिलीवरी के लिए गेट पर हूँ" to CallerIntent.DELIVERY,
        // Personal
        "Arre main hoon Ravi, tumhara dost, naya number hai" to CallerIntent.PERSONAL,
        "Beta mummy bol rahi hoon, ghar pe sab theek hai, call karna" to CallerIntent.PERSONAL,
        "पहचाना? मैं हूँ, तुम्हारा दोस्त, ये नया नंबर है" to CallerIntent.PERSONAL,
        // Telemarketing
        "Sir ek special offer hai, loan chahiye kya, sirf aaj ke liye scheme hai" to CallerIntent.TELEMARKETING,
        "सर बीमा पॉलिसी का नया प्लान है, मुफ्त में जानकारी" to CallerIntent.TELEMARKETING,
        // Real appointments
        "Main clinic se bol rahi hoon, kal aapka doctor ke saath appointment hai" to CallerIntent.BANK_VERIFIED,
        "नमस्ते, अस्पताल से बोल रहे हैं, कल डॉक्टर के साथ अपॉइंटमेंट है" to CallerIntent.BANK_VERIFIED,
    )

    @Test fun `Hinglish and Hindi callers get the right intent`() {
        val wrong = cases.map { (t, want) -> Triple(t, want, c.classify(t)) }.filter { it.second != it.third.intent }
            .map { (t, want, r) -> "$t\n  want $want, got ${r.intent} ${"%.2f".format(r.confidence)} ${r.matchedTerms}" }
        assertWithMessage(wrong.joinToString("\n")).that(wrong).isEmpty()
    }

    @Test fun `Devanagari survives normalising and spelling variants match`() {
        assertThat(IntentClassifier.normalize("ओटीपी बताइए!")).isEqualTo("ओटीपी बताइए")
        assertThat(IntentClassifier.normalize("मैं हूँ")).isEqualTo(IntentClassifier.normalize("मैं हूं"))
        assertThat(IntentClassifier.normalize("फ़ोन")).isEqualTo("फोन")
        assertThat(c.classify("ओटीपी बताइए").intent).isEqualTo(CallerIntent.SCAM_URGENCY)
        // A Hindi-only transcript used to normalise to nothing and read as silence
        assertThat(c.classify("नमस्ते").intent).isNotEqualTo(CallerIntent.SILENCE)
    }

    @Test fun `names are picked up in Hinglish and Hindi but an organisation is not a name`() {
        assertThat(c.classify("Hello, mera naam Suresh hai, Flipkart se").extractedName).isEqualTo("Suresh")
        assertThat(c.classify("Main Ravi bol raha hoon").extractedName).isEqualTo("Ravi")
        assertThat(c.classify("मैं रवि बोल रहा हूं").extractedName).isEqualTo("रवि")
        assertThat(c.classify("Main bank se bol raha hoon").extractedName).isNull()
    }

    @Test fun `a Hindi word inside a longer word doesn't count`() {
        // "दोस्ती" (friendship) is not "दोस्त" (friend) as a whole word
        assertThat(c.classify("दोस्ती").matchedTerms).doesNotContain("दोस्त")
    }
}
