package com.altercall.data.backup

import com.altercall.ai.receptionist.ReceptionistRules
import com.altercall.ai.sms.SmsLabel
import com.altercall.backup.BackupCrypto
import com.altercall.data.local.AutoReplyRuleEntity
import com.altercall.data.local.GuardianEntity
import com.altercall.data.local.MessageGroupEntity
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsMessageEntity
import com.altercall.data.local.ThreadMetaEntity
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.BackupSnapshot
import com.altercall.data.repository.SmsRepository
import com.altercall.domain.Sensitivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypted backup of the messages store and Callion's settings to a file the user picks (Drive, a pen drive,
 * Downloads). The file is sealed with the user's password on the phone (see [BackupCrypto]); Callion has no
 * server and never sees or keeps the password. Restoring adds what is missing and skips what is already there.
 */
@Singleton
class BackupManager @Inject constructor(
    private val repo: SmsRepository,
    private val settings: SettingsRepository,
) {
    data class Summary(val messages: Int, val conversations: Int, val guardians: Int, val autoReplies: Int, val groups: Int)

    suspend fun export(out: OutputStream, password: CharArray): Summary = withContext(Dispatchers.IO) {
        val snap = repo.backupSnapshot()
        val json = encode(snap, settingsJson())
        out.use { it.write(BackupCrypto.encrypt(json.toString().toByteArray(Charsets.UTF_8), password)) }
        summary(snap, snap.messages.size)
    }

    /** Throws [BackupCrypto.WrongPassword], [BackupCrypto.NotABackup] or [BackupCrypto.TooNew]. */
    suspend fun restore(input: InputStream, password: CharArray): Summary = withContext(Dispatchers.IO) {
        val bytes = input.use { readCapped(it) }
        val json = JSONObject(String(BackupCrypto.decrypt(bytes, password), Charsets.UTF_8))
        if (json.optString("app") != APP) throw BackupCrypto.NotABackup()
        val snap = decode(json)
        val (added, threads) = repo.restore(snap)
        json.optJSONObject("settings")?.let { restoreSettings(it) }
        summary(snap, added).copy(conversations = threads)
    }

    private fun summary(s: BackupSnapshot, messages: Int) = Summary(
        messages = messages, conversations = s.messages.mapTo(HashSet()) { it.threadKey }.size,
        guardians = s.guardians.size, autoReplies = s.autoReplies.size, groups = s.groups.size,
    )

    private suspend fun settingsJson(): JSONObject {
        val s = settings.current()
        return JSONObject()
            .put("userName", s.userName).put("greeting", s.greeting).put("sensitivity", s.sensitivity.name)
            .put("otpGuard", s.otpGuard).put("guardContacts", s.guardContacts).put("reminders", s.reminders)
            .put("guardianAlerts", s.guardianAlerts).put("elderMode", s.elderMode).put("retentionDays", s.retentionDays)
            .put("quickResponses", JSONArray(s.quickResponses))
            .put("callScreening", s.callScreening)
            .put("receptionist", JSONObject().put("delivery", ReceptionistRules.encode(s.receptionist.delivery))
                .put("appointments", ReceptionistRules.encode(s.receptionist.appointments))
                .put("sales", ReceptionistRules.encode(s.receptionist.sales))
                .put("scams", ReceptionistRules.encode(s.receptionist.scams)))
    }

    private suspend fun restoreSettings(j: JSONObject) {
        // Elder mode first: turning it on moves the sensitivity, and the saved sensitivity should win.
        if (j.has("elderMode")) settings.setElderMode(j.getBoolean("elderMode"))
        if (j.has("userName")) settings.setUserName(j.getString("userName"))
        if (j.has("greeting")) settings.setGreeting(j.getString("greeting"))
        j.optString("sensitivity").let { n -> Sensitivity.entries.firstOrNull { it.name == n }?.let { settings.setSensitivity(it) } }
        if (j.has("otpGuard")) settings.setOtpGuard(j.getBoolean("otpGuard"))
        if (j.has("guardContacts")) settings.setGuardContacts(j.getBoolean("guardContacts"))
        if (j.has("reminders")) settings.setReminders(j.getBoolean("reminders"))
        if (j.has("guardianAlerts")) settings.setGuardianAlerts(j.getBoolean("guardianAlerts"))
        if (j.has("retentionDays")) settings.setRetentionDays(j.getInt("retentionDays"))
        j.optJSONArray("quickResponses")?.let { a -> settings.setQuickResponses((0 until a.length()).map { a.getString(it) }) }
        // After elder mode, which switches screening on: the saved switch wins.
        if (j.has("callScreening")) settings.setScreeningOn(j.getBoolean("callScreening"))
        j.optJSONObject("receptionist")?.let { r ->
            val d = ReceptionistRules.DEFAULT
            fun pick(k: String, fb: com.altercall.ai.receptionist.RuleAction) = ReceptionistRules.decode(r.optString(k).ifEmpty { null }, fb)
            settings.setReceptionist(ReceptionistRules(
                delivery = pick("delivery", d.delivery), appointments = pick("appointments", d.appointments),
                personal = d.personal, sales = pick("sales", d.sales), scams = pick("scams", d.scams),
            ))
        }
    }

    companion object {
        const val APP = "Callion"
        const val FORMAT = 1
        const val MIME = "application/octet-stream"
        private const val MAX_BYTES = 256L * 1024 * 1024

        fun fileName(dateIso: String) = "Callion-backup-$dateIso.callionbak"

        fun encode(s: BackupSnapshot, settings: JSONObject?): JSONObject = JSONObject()
            .put("app", APP).put("format", FORMAT).put("createdAt", System.currentTimeMillis())
            .put("messages", JSONArray().apply {
                s.messages.forEach { m ->
                    put(JSONObject().put("thread", m.threadKey).put("address", m.address).put("body", m.body).put("box", m.box.name)
                        .put("at", m.timestamp).put("read", m.read).put("label", m.label.name).put("score", m.spamScore)
                        .putOpt("reason", m.spamReason).put("sub", m.subId).putOpt("deliveredAt", m.deliveredAt).putOpt("error", m.errorCode))
                }
            })
            .put("threads", JSONArray().apply { s.meta.forEach { put(JSONObject().put("thread", it.threadKey).put("favourite", it.favourite)) } })
            .put("groups", JSONArray().apply { s.groups.forEach { put(JSONObject().put("name", it.name).put("members", it.members).put("createdAt", it.createdAt)) } })
            .put("guardians", JSONArray().apply { s.guardians.forEach { put(JSONObject().put("number", it.number).put("name", it.name).put("addedAt", it.addedAt)) } })
            .put("autoReplies", JSONArray().apply {
                s.autoReplies.forEach { r ->
                    put(JSONObject().put("name", r.name).put("message", r.message).put("start", r.startMinute).put("end", r.endMinute)
                        .put("days", r.days).put("missedCalls", r.missedCalls).put("texts", r.texts).put("contactsOnly", r.contactsOnly).put("enabled", r.enabled))
                }
            })
            .putOpt("settings", settings)

        fun decode(j: JSONObject): BackupSnapshot {
            if (j.optInt("format", 0) > FORMAT) throw BackupCrypto.TooNew()
            fun arr(name: String) = j.optJSONArray(name) ?: JSONArray()
            fun <T> JSONArray.each(f: (JSONObject) -> T?): List<T> = (0 until length()).mapNotNull { runCatching { f(getJSONObject(it)) }.getOrNull() }
            return BackupSnapshot(
                messages = arr("messages").each { m ->
                    SmsMessageEntity(
                        threadKey = m.getString("thread"), address = m.getString("address"), body = m.getString("body"),
                        box = SmsBox.valueOf(m.getString("box")), timestamp = m.getLong("at"), read = m.optBoolean("read", true),
                        label = runCatching { SmsLabel.valueOf(m.getString("label")) }.getOrDefault(SmsLabel.CLEAN),
                        spamScore = m.optDouble("score", 0.0), spamReason = m.optString("reason").ifEmpty { null },
                        subId = m.optInt("sub", -1),
                        deliveredAt = if (m.has("deliveredAt")) m.getLong("deliveredAt") else null,
                        errorCode = if (m.has("error")) m.getInt("error") else null,
                    ).takeIf { it.box == SmsBox.INBOX || it.box == SmsBox.SENT || it.box == SmsBox.FAILED }
                },
                meta = arr("threads").each { ThreadMetaEntity(it.getString("thread"), it.optBoolean("favourite")) },
                groups = arr("groups").each { MessageGroupEntity(name = it.getString("name"), members = it.getString("members"), createdAt = it.optLong("createdAt")) },
                guardians = arr("guardians").each { GuardianEntity(it.getString("number"), it.getString("name"), it.optLong("addedAt")) },
                autoReplies = arr("autoReplies").each { r ->
                    AutoReplyRuleEntity(
                        name = r.getString("name"), message = r.getString("message"), startMinute = r.getInt("start"), endMinute = r.getInt("end"),
                        days = r.getInt("days"), missedCalls = r.getBoolean("missedCalls"), texts = r.getBoolean("texts"),
                        contactsOnly = r.getBoolean("contactsOnly"), enabled = r.getBoolean("enabled"),
                    )
                },
            )
        }

        private fun readCapped(input: InputStream): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_BYTES) throw BackupCrypto.NotABackup()
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }
}
