package com.altercall.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.altercall.domain.CallDirection
import com.altercall.domain.CallOutcome
import com.altercall.domain.CallerIntent
import com.altercall.domain.RuleType
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.Speaker

enum class HandlingMode { SCREENING_ROLE, DIALER_ROLE, SIMULATOR }

@Entity(
    tableName = "call_records",
    indices = [Index("startedAt"), Index("decision"), Index("e164")],
)
data class CallRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val e164: String?,
    /** Contact display name resolved at call time from the in-memory lookup; never the contact row itself. */
    val displayName: String?,
    val startedAt: Long,
    val durationMs: Long = 0,
    val mode: HandlingMode,
    val decision: ScreeningDecision,
    val outcome: CallOutcome,
    val riskScore: Double,
    val modelScore: Double?,
    val topReason: String,
    val verification: String,
    val presentation: String,
    val intent: CallerIntent? = null,
    val intentConfidence: Double? = null,
    val callerStatedName: String? = null,
    val summary: String? = null,
    /** Added in schema 2 (1.0.6): outgoing calls are logged too. Rows from 1.0.5 and earlier are incoming. */
    @ColumnInfo(defaultValue = "INCOMING") val direction: CallDirection = CallDirection.INCOMING,
    /** Added in schema 3 (1.0.8): the caller's name as the network presented it (CNAP), for numbers that aren't contacts. */
    val networkName: String? = null,
    /** Added in schema 4 (1.2.0): what the user typed in the call screen's ⋮ › Note during the call. */
    val note: String? = null,
)

@Entity(
    tableName = "screening_rules",
    indices = [Index(value = ["type", "pattern"], unique = true)],
)
data class ScreeningRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: RuleType,
    val pattern: String,
    val label: String?,
    val createdAt: Long,
)

@Entity(
    tableName = "transcript_turns",
    foreignKeys = [ForeignKey(
        entity = CallRecordEntity::class,
        parentColumns = ["id"],
        childColumns = ["callId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("callId")],
)
data class TranscriptTurnEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val callId: Long,
    val speaker: Speaker,
    val text: String,
    val atMs: Long,
    val intent: CallerIntent? = null,
)

// ── Secret vault (schema 5, 1.4.0) ──
// Everything here lives in the same SQLCipher file as the call history, so the cryptographic wipe destroys it too.

/** A private contact: its calls, texts and contact row are shown only inside the unlocked vault. */
@Entity(tableName = "vault_numbers")
data class VaultNumberEntity(
    /** E.164 when it can be formed, else the number as typed. */
    @PrimaryKey val number: String,
    val name: String,
    val addedAt: Long,
)

/** A note kept only in the vault. */
@Entity(tableName = "vault_notes", indices = [Index("updatedAt")])
data class VaultNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val updatedAt: Long,
)

/** A launcher shortcut to another app, opened from the vault. It doesn't hide that app: Android doesn't allow that. */
@Entity(tableName = "vault_apps")
data class VaultAppEntity(
    @PrimaryKey val packageName: String,
    val label: String,
    val addedAt: Long,
)
