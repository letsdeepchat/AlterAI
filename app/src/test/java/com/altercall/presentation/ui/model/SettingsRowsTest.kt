package com.altercall.presentation.ui.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The Phone settings hub has the sections and rows the 1.0.6 spec lists, in that order. */
class SettingsRowsTest {
    private val main = settingsRows(SettingsPage.MAIN, CallSettingsUi())

    private fun titles(rows: List<SettingsRow>) = rows.map {
        when (it) {
            is SettingsRow.Header -> "# " + it.title
            is SettingsRow.Nav -> it.title
            is SettingsRow.Toggle -> it.title
            is SettingsRow.Choice -> it.title
            is SettingsRow.Action -> it.title
            is SettingsRow.Info -> "i"
            is SettingsRow.FontSize -> "Font size"
        }
    }

    @Test fun `main page sections and rows`() {
        assertThat(titles(main)).containsExactly(
            "# Call Assist", "AI call screening", "Caller ID & spam",
            "# General", "Accessibility", "Assisted dialing", "Blocked numbers", "Calling accounts", "Call recording",
            "Font size", "Display options", "Incoming call gesture", "Quick responses", "Sounds and vibration", "Voicemail",
            "# Advanced", "Caller ID announcement", "Flip to silence",
            "# Management", "Clear call history", "Help and feedback",
        ).inOrder()
    }

    @Test fun `the call screening switch says what happens to calls either way`() {
        fun row(on: Boolean) = settingsRows(SettingsPage.MAIN, CallSettingsUi(screenCalls = on))
            .filterIsInstance<SettingsRow.Toggle>().single { it.id == SettingId.SCREEN_CALLS }
        assertThat(row(true).checked).isTrue()
        assertThat(row(true).summary).startsWith("Contacts and family ring straight away. Everyone else talks to the AI first")
        assertThat(row(false).checked).isFalse()
        assertThat(row(false).summary).isEqualTo("Every call rings straight through. Numbers you blocked are still declined")
        // The same switch is on the Caller ID & spam page.
        assertThat(settingsRows(SettingsPage.CALLER_ID, CallSettingsUi()).filterIsInstance<SettingsRow.Toggle>().map { it.id })
            .contains(SettingId.SCREEN_CALLS)
    }

    @Test fun `clear call history asks for confirmation`() {
        val clear = main.filterIsInstance<SettingsRow.Action>().single { it.id == SettingId.CLEAR_HISTORY }
        assertThat(clear.destructive).isTrue()
    }

    @Test fun `clear call history summary counts in words`() {
        fun summary(n: Int) = settingsRows(SettingsPage.MAIN, CallSettingsUi(callCount = n))
            .filterIsInstance<SettingsRow.Action>().single { it.id == SettingId.CLEAR_HISTORY }.summary
        assertThat(summary(0)).isEqualTo("Call history is empty")
        assertThat(summary(1)).isEqualTo("Delete 1 call with its transcript, note and voice note")
        assertThat(summary(2)).isEqualTo("Delete all 2 calls with their transcripts, notes and voice notes")
    }

    @Test fun `every page builds and ids are unique per page`() {
        SettingsPage.entries.forEach { page ->
            val ids = settingsRows(page, CallSettingsUi()).mapNotNull {
                when (it) { is SettingsRow.Nav -> it.id; is SettingsRow.Toggle -> it.id; is SettingsRow.Choice -> it.id; is SettingsRow.Action -> it.id; is SettingsRow.FontSize -> it.id; else -> null }
            }
            assertThat(ids).containsNoDuplicates()
        }
    }

    @Test fun `choices point at a real option`() {
        SettingsPage.entries.flatMap { settingsRows(it, CallSettingsUi(retentionDays = 45)) }.filterIsInstance<SettingsRow.Choice>().forEach {
            assertThat(it.selected).isIn(it.options.indices)
        }
    }

    @Test fun `font size is on the main page and under accessibility, showing the saved preset`() {
        val large = com.altercall.domain.FontSizePreset.LARGE
        listOf(SettingsPage.MAIN, SettingsPage.ACCESSIBILITY).forEach { page ->
            assertThat(settingsRows(page, CallSettingsUi(fontSize = large)).filterIsInstance<SettingsRow.FontSize>().single().preset).isEqualTo(large)
        }
        assertThat(SettingsPage.FONT_SIZE.titleRes).isNotEqualTo(0)
    }
}
