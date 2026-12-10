package com.altercall.ai.sms

/**
 * Minimal decoder for the M-Notification.ind PDU carried by WAP_PUSH_DELIVER (OMA-TS-MMS_ENC).
 * It reads only the headers needed to tell the user "you got an MMS from X" — CallionAI does not
 * download MMS bodies yet, so nothing is silently dropped.
 */
data class MmsNotificationInd(
    val from: String?,
    val subject: String?,
    val messageSize: Long?,
    val contentLocation: String?,
    val transactionId: String?,
) {
    companion object {
        private const val MESSAGE_TYPE = 0x8C
        private const val TYPE_NOTIFICATION_IND = 0x82
        private const val CONTENT_LOCATION = 0x83
        private const val FROM = 0x89
        private const val MESSAGE_SIZE = 0x8E
        private const val SUBJECT = 0x96
        private const val TRANSACTION_ID = 0x98
        private const val ADDRESS_PRESENT = 0x80

        /** Returns null if [pdu] isn't an M-Notification.ind or is malformed. Never throws. */
        fun parse(pdu: ByteArray?): MmsNotificationInd? = runCatching { parseOrThrow(pdu ?: return null) }.getOrNull()

        private fun parseOrThrow(pdu: ByteArray): MmsNotificationInd? {
            val r = Reader(pdu)
            var type = -1
            var from: String? = null
            var subject: String? = null
            var size: Long? = null
            var location: String? = null
            var txId: String? = null
            while (r.hasMore()) {
                val field = r.u8()
                if (field < 0x80) return null // not a well-known header: bail out rather than guess
                when (field) {
                    MESSAGE_TYPE -> type = r.u8()
                    TRANSACTION_ID -> txId = r.text()
                    CONTENT_LOCATION -> location = r.text()
                    SUBJECT -> subject = r.encodedString()
                    MESSAGE_SIZE -> size = r.longInteger()
                    FROM -> {
                        val len = r.valueLength()
                        val end = r.pos + len
                        if (len > 0 && r.u8() == ADDRESS_PRESENT) from = r.encodedString()?.substringBefore("/TYPE=")
                        r.pos = end
                    }
                    else -> r.skipValue()
                }
            }
            if (type != TYPE_NOTIFICATION_IND) return null
            return MmsNotificationInd(from, subject, size, location, txId)
        }
    }

    private class Reader(private val b: ByteArray) {
        var pos = 0
        fun hasMore() = pos < b.size
        fun u8(): Int = b[pos++].toInt() and 0xFF
        private fun peek(): Int = b[pos].toInt() and 0xFF

        fun uintvar(): Long {
            var v = 0L
            repeat(5) { val x = u8(); v = (v shl 7) or (x and 0x7F).toLong(); if (x and 0x80 == 0) return v }
            error("uintvar too long")
        }

        fun valueLength(): Int {
            val x = u8()
            return when {
                x <= 30 -> x
                x == 31 -> uintvar().toInt()
                else -> error("bad value-length")
            }
        }

        fun text(): String {
            if (peek() == 0x7F) pos++ // quote
            val start = pos
            while (b[pos].toInt() != 0) pos++
            return String(b, start, pos++ - start, Charsets.UTF_8)
        }

        fun longInteger(): Long {
            val n = u8()
            require(n in 1..8)
            var v = 0L
            repeat(n) { v = (v shl 8) or u8().toLong() }
            return v
        }

        /** Encoded-string-value: Text-string | Value-length Char-set Text-string. Charset is assumed UTF-8/ASCII-compatible. */
        fun encodedString(): String? {
            val x = peek()
            if (x > 31) return text()
            val len = valueLength()
            val end = pos + len
            if (peek() >= 0x80) pos++ else { val n = u8(); pos += n } // charset: short-integer | long-integer
            val s = if (pos < end) text() else null
            pos = end
            return s
        }

        fun skipValue() {
            val x = peek()
            when {
                x <= 30 -> pos += 1 + x
                x == 31 -> { pos++; val l = uintvar(); pos += l.toInt() }
                x < 128 -> text()
                else -> pos++
            }
        }
    }
}
