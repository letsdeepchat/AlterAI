package com.altercall.ai.sms

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayOutputStream

class MmsNotificationIndTest {
    private fun pdu(block: ByteArrayOutputStream.() -> Unit) = ByteArrayOutputStream().apply(block).toByteArray()
    private fun ByteArrayOutputStream.b(vararg x: Int) = x.forEach { write(it) }
    private fun ByteArrayOutputStream.t(s: String) { write(s.toByteArray()); write(0) }

    @Test fun parsesTypicalNotification() {
        val from = "+14155550123/TYPE=PLMN"
        val p = pdu {
            b(0x8C, 0x82)                       // X-Mms-Message-Type: m-notification-ind
            b(0x98); t("T1234")                 // Transaction-Id
            b(0x8D, 0x92)                       // MMS-Version 1.2
            b(0x89, from.length + 2, 0x80); t(from) // From: value-length, address-present, text
            b(0x96, 0x09, 0xEA); t("Photo!!") // Subject: value-length 9, charset utf-8 (0xEA), text (7 chars + NUL)
            b(0x8A, 0x80)                       // Message-Class: personal
            b(0x8E, 0x02, 0x30, 0x39)           // Message-Size: 12345
            b(0x88, 0x05, 0x81, 0x03, 0x01, 0x51, 0x80) // Expiry: relative 86400 s
            b(0x83); t("http://mmsc.example/abc")
        }
        val n = MmsNotificationInd.parse(p)!!
        assertThat(n.from).isEqualTo("+14155550123")
        assertThat(n.subject).isEqualTo("Photo!!")
        assertThat(n.messageSize).isEqualTo(12345)
        assertThat(n.contentLocation).isEqualTo("http://mmsc.example/abc")
        assertThat(n.transactionId).isEqualTo("T1234")
    }

    @Test fun rejectsOtherMessageTypes() =
        assertThat(MmsNotificationInd.parse(pdu { b(0x8C, 0x86); b(0x98); t("x") })).isNull()

    @Test fun garbageNeverThrows() {
        assertThat(MmsNotificationInd.parse(byteArrayOf(0x8C.toByte()))).isNull()
        assertThat(MmsNotificationInd.parse(byteArrayOf(1, 2, 3))).isNull()
        assertThat(MmsNotificationInd.parse(null)).isNull()
    }
}
