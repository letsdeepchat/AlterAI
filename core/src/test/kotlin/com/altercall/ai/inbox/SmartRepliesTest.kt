package com.altercall.ai.inbox

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SmartRepliesTest {
    private fun s(t: String) = SmartReplies.suggest(t)

    @Test fun picksTheLanguageOfTheMessage() {
        assertThat(SmartReplies.language("Where are you?")).isEqualTo(SmartReplies.Lang.EN)
        assertThat(SmartReplies.language("Kahan ho yaar?")).isEqualTo(SmartReplies.Lang.HINGLISH)
        assertThat(SmartReplies.language("कहाँ हो?")).isEqualTo(SmartReplies.Lang.HI)
        assertThat(SmartReplies.language("Ok ho gaya")).isEqualTo(SmartReplies.Lang.HINGLISH)
        // English that happens to contain "ho" or "hi" isn't Hinglish
        assertThat(SmartReplies.language("Hope the meeting at the office went well, see you at home tonight")).isEqualTo(SmartReplies.Lang.EN)
    }

    @Test fun answersWhatWasAsked() {
        assertThat(s("Where are you? Everyone's here")).contains("On my way")
        assertThat(s("Kahan ho? Sab aa gaye")).contains("Raste mein hoon")
        assertThat(s("कहाँ हो? सब आ गए")).contains("रास्ते में हूँ")
        assertThat(s("Please call me when free")).contains("Calling you in 5 min")
        assertThat(s("Free ho toh call karo")).contains("5 min mein call karte hain")
        assertThat(s("Happy birthday!! 🎉")).contains("Thank you so much!")
        assertThat(s("Thanks for dinner")).contains("You're welcome!")
        assertThat(s("Kaise ho bhai?")).contains("Main theek hoon, aap?")
        assertThat(s("What time should we leave?")).contains("Around 6 PM")
        assertThat(s("Are you coming tomorrow?")).containsExactly("Yes", "No", "Let me check").inOrder()
        assertThat(s("Kya tum kal aa rahe ho")).contains("Haan")
        assertThat(s("Reached home safely")).contains("OK")
    }

    @Test fun neverSuggestsForCodesOrEmptyText() {
        assertThat(s("Your OTP is 482913. Do not share it")).isEmpty()
        assertThat(s("482913 is your verification code")).isEmpty()
        assertThat(s("   ")).isEmpty()
    }

    @Test fun atMostThreeAndHindiStaysGenderNeutral() {
        for (t in listOf("Where are you?", "Kahan ho?", "call karo", "कब तक आओगे?", "Kaise ho?", "ok")) {
            val r = s(t)
            assertThat(r.size).isAtMost(SmartReplies.MAX)
            r.forEach { assertThat(it).doesNotContainMatch("""\b(gaya|gayi|raha|rahi|karta|karti|sakta|sakti)\b|गया|गई|रहा|रही|करता|करती""") }
        }
    }
}
