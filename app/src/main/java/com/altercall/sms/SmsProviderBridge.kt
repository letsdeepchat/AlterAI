package com.altercall.sms

import android.content.ContentValues
import android.content.Context
import android.provider.Telephony
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsMessageEntity
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.SmsRepository

/**
 * One-shot bridges to Android's shared SMS store (Telephony.Sms). Both need ROLE_SMS (READ_SMS
 * and the default-app write access come with the role; nothing is requested at runtime).
 *
 *  - import: copy existing history INTO the encrypted store (re-runnable; providerId de-duplicates).
 *  - export: copy messages received while CallionAI was the SMS app BACK to the shared store, so
 *    they aren't stranded if the user switches to another SMS app. Exported copies are NOT
 *    encrypted by CallionAI (they're protected by Android's file-based encryption only).
 */
class SmsProviderBridge(
    private val context: Context,
    private val repo: SmsRepository,
    private val ingest: SmsIngest,
    private val contacts: ContactsLookup,
) {
    suspend fun importAll(limit: Int = 20_000): Int {
        val cr = context.contentResolver
        val out = ArrayList<SmsMessageEntity>()
        val cols = arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ, Telephony.Sms.SUBSCRIPTION_ID)
        val contactCache = HashMap<String, Boolean>()
        // No "LIMIT" in sortOrder: some OEM SmsProviders use strict SQL grammar and reject it.
        val rows = ArrayList<Array<Any?>>()
        cr.query(Telephony.Sms.CONTENT_URI, cols, null, null, "${Telephony.Sms.DATE} DESC")?.use { c ->
            while (c.moveToNext() && rows.size < limit) {
                rows += arrayOf(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), c.getInt(4), c.getInt(5), c.getInt(6))
            }
        }
        val repliedKeys = rows.filter { it[4] == Telephony.Sms.MESSAGE_TYPE_SENT }.mapNotNull { (it[1] as String?)?.let(repo::threadKey) }.toHashSet()
        run {
            for (r in rows) {
                val c = Row(r)
                val address = c.getString(1) ?: continue
                val body = c.getString(2) ?: ""
                val box = when (c.getInt(4)) {
                    Telephony.Sms.MESSAGE_TYPE_INBOX -> SmsBox.INBOX
                    Telephony.Sms.MESSAGE_TYPE_SENT -> SmsBox.SENT
                    Telephony.Sms.MESSAGE_TYPE_FAILED -> SmsBox.FAILED
                    else -> continue // drafts / queued belong to the previous app
                }
                val key = repo.threadKey(address)
                val isContact = contactCache.getOrPut(address) { contacts.match(address) != null }
                val v = if (box == SmsBox.INBOX) ingest.verdict(key, address, body, isContact, replied = key in repliedKeys, sticky = false) else null
                out += SmsMessageEntity(
                    threadKey = key, address = address, body = body, box = box, timestamp = c.getLong(3),
                    read = c.getInt(5) != 0 || box != SmsBox.INBOX,
                    label = v?.label ?: com.altercall.ai.sms.SmsLabel.CLEAN, spamScore = v?.score ?: 0.0, spamReason = v?.topReason,
                    subId = c.getInt(6), providerId = c.getLong(0),
                )
            }
        }
        return repo.insertImported(out)
    }

    /** Cursor-shaped view over a copied row so the mapping above reads like cursor code. */
    private class Row(private val r: Array<Any?>) {
        fun getLong(i: Int) = r[i] as Long
        fun getString(i: Int) = r[i] as String?
        fun getInt(i: Int) = r[i] as Int
    }

    suspend fun exportAll(): Int {
        var n = 0
        for (m in repo.notExported()) {
            val uri = if (m.box == SmsBox.INBOX) Telephony.Sms.Inbox.CONTENT_URI else Telephony.Sms.Sent.CONTENT_URI
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, m.address)
                put(Telephony.Sms.BODY, m.body)
                put(Telephony.Sms.DATE, m.timestamp)
                put(Telephony.Sms.READ, if (m.read) 1 else 0)
                put(Telephony.Sms.SEEN, 1)
                if (m.subId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, m.subId)
            }
            val row = context.contentResolver.insert(uri, values) ?: continue
            row.lastPathSegment?.toLongOrNull()?.let { repo.setProviderId(m.id, it); n++ }
        }
        return n
    }
}
