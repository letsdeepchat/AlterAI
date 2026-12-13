package com.altercall.data.backup

import com.altercall.ai.sms.SmsLabel
import com.altercall.backup.BackupCrypto
import com.altercall.data.local.AutoReplyRuleEntity
import com.altercall.data.local.GuardianEntity
import com.altercall.data.local.MessageGroupEntity
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsMessageEntity
import com.altercall.data.local.ThreadMetaEntity
import com.altercall.data.repository.BackupSnapshot
import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class BackupFormatTest {
    private val snap = BackupSnapshot(
        messages = listOf(
            SmsMessageEntity(id = 7, threadKey = "+919876543210", address = "+919876543210", body = "कहाँ हो? Khana ready hai 🍛", box = SmsBox.INBOX,
                timestamp = 1_765_500_000_000, read = false, label = SmsLabel.CLEAN, subId = 1, providerId = 99),
            SmsMessageEntity(id = 8, threadKey = "+919876543210", address = "+919876543210", body = "Raste mein hoon", box = SmsBox.SENT,
                timestamp = 1_765_500_060_000, read = true, deliveredAt = 1_765_500_061_000),
            SmsMessageEntity(id = 9, threadKey = "AX-SCAMMR", address = "AX-SCAMMR", body = "KYC blocked bit.ly/x", box = SmsBox.INBOX,
                timestamp = 1_765_500_100_000, read = true, label = SmsLabel.SPAM, spamScore = 0.97, spamReason = "Shortened link"),
        ),
        meta = listOf(ThreadMetaEntity("+919876543210", favourite = true)),
        groups = listOf(MessageGroupEntity(id = 3, name = "Family", members = "+919876543210\tMom", createdAt = 5)),
        guardians = listOf(GuardianEntity("+919812345678", "Rahul", 10)),
        autoReplies = listOf(AutoReplyRuleEntity(id = 4, name = "Driving", message = "Driving, will call back", startMinute = 0, endMinute = 1440,
            days = 127, missedCalls = true, texts = true, contactsOnly = true, enabled = false)),
    )

    @Test fun everythingSurvivesTheRoundTripThroughEncryption() {
        val json = BackupManager.encode(snap, JSONObject().put("userName", "Asha"))
        val sealed = BackupCrypto.encrypt(json.toString().toByteArray(), "Asha#1957-Pune".toCharArray(), iterations = 20_000)
        val back = BackupManager.decode(JSONObject(String(BackupCrypto.decrypt(sealed, "Asha#1957-Pune".toCharArray()))))

        assertThat(back.messages.map { it.copy(id = 0, providerId = null) }).isEqualTo(snap.messages.map { it.copy(id = 0, providerId = null) })
        assertThat(back.meta).isEqualTo(snap.meta)
        assertThat(back.groups.single().copy(id = 3)).isEqualTo(snap.groups.single())
        assertThat(back.guardians).isEqualTo(snap.guardians)
        assertThat(back.autoReplies.single().copy(id = 4)).isEqualTo(snap.autoReplies.single())
    }

    @Test fun theFileCarriesNoPhoneSpecificIds() {
        val text = BackupManager.encode(snap, null).toString()
        assertThat(text).doesNotContain("providerId")
        assertThat(text).doesNotContain("\"id\"")
    }

    @Test fun newerFormatsAndBrokenRowsAreHandled() {
        assertThrows(BackupCrypto.TooNew::class.java) { BackupManager.decode(JSONObject().put("app", "Callion").put("format", 99)) }
        val j = BackupManager.encode(snap, null)
        j.getJSONArray("messages").getJSONObject(0).put("box", "NOT_A_BOX")
        assertThat(BackupManager.decode(j).messages).hasSize(2) // the broken row is skipped, the rest restore
    }
}
