package com.altercall.ai

import com.altercall.ai.GreetingScriptInput.takeSafely
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GreetingScriptInputTest {

    @Test fun nameIsTrimmedAndSingleLine() {
        assertThat(GreetingScriptInput.name("  Deepak \n  Chaudhari\t")).isEqualTo("Deepak Chaudhari")
    }

    @Test fun blankOrNullNameFallsBackToDefault() {
        assertThat(GreetingScriptInput.name("   ")).isEqualTo(GreetingScriptInput.DEFAULT_NAME)
        assertThat(GreetingScriptInput.name(null)).isEqualTo(GreetingScriptInput.DEFAULT_NAME)
    }

    @Test fun nonLatinNamesAreKept() {
        assertThat(GreetingScriptInput.name("दीपक चौधरी")).isEqualTo("दीपक चौधरी")
    }

    @Test fun truncationNeverSplitsAnEmoji() {
        val name = "A".repeat(39) + "😀" // 41 UTF-16 chars, emoji straddles the 40 limit
        val out = GreetingScriptInput.name(name)
        assertThat(out).isEqualTo("A".repeat(39))
        assertThat(out.any { Character.isSurrogate(it) }).isFalse()
        assertThat(("x".repeat(10) + "😀").takeSafely(11)).isEqualTo("x".repeat(10))
        assertThat(("x".repeat(10) + "😀").takeSafely(12)).isEqualTo("x".repeat(10) + "😀")
    }

    @Test fun controlCharactersAreDropped() {
        assertThat(GreetingScriptInput.name("De\u0000ep\u0007ak")).isEqualTo("Deepak")
    }

    @Test fun greetingKeepsLineBreaksAndIsCapped() {
        assertThat(GreetingScriptInput.greeting("Hello\r\nthere\u0000")).isEqualTo("Hello\nthere")
        assertThat(GreetingScriptInput.greeting("x".repeat(500))).hasLength(GreetingScriptInput.MAX_GREETING)
    }

    @Test fun blankGreetingFallsBackToDefault() {
        assertThat(GreetingScriptInput.greeting(" \n ")).isEqualTo(ScreeningStateMachine.Script.DEFAULT_GREETING)
    }
}
