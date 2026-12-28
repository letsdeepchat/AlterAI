package com.altercall.presentation.viewmodel

import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.data.repository.VaultRepository
import com.altercall.domain.PhoneKey
import com.altercall.domain.RuleType
import com.altercall.presentation.ui.model.RecentNoteUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * The call screen's More menu actions that touch the contacts and rules (1.2.0). Kept out of [InCallViewModel] and
 * injected lazily, so the call screen opens without the rules database and only pays for it when More is used.
 */
class CallScreenActions @Inject constructor(
    private val rules: RuleRepository,
    private val contacts: ContactsLookup,
    private val cc: CountryCodeProvider,
    private val calls: CallLogRepository,
    private val vault: VaultRepository,
) {
    /**
     * Notes from earlier calls, newest first, for the note panel. The call going on now ([currentId]) is left out: its
     * note is the one being typed. So are the secret vault's private contacts, which only ever show inside the vault.
     */
    fun recentNotes(number: String?, currentId: Long?): Flow<List<RecentNoteUi>> =
        combine(calls.observeNotes(), vault.privateNumbers()) { notes, private ->
            val code = cc.callingCode()
            notes.filter { it.id != currentId && !private.hides(it.e164) }.map { n ->
                RecentNoteUi(
                    callId = n.id,
                    who = n.displayName?.ifBlank { null } ?: n.networkName?.ifBlank { null } ?: n.e164 ?: "Private number",
                    timeLabel = MessagesViewModel.timeLabel(n.startedAt),
                    text = n.note.trim(),
                    thisCaller = PhoneKey.same(n.e164, number, code),
                )
            }
        }.flowOn(Dispatchers.Default)

    /** The saved contact's id for [number], or null when it isn't saved (Add to contacts starts a new one). */
    suspend fun contactId(number: String?): Long? = withContext(Dispatchers.IO) { contacts.match(number)?.contactId }

    /** Blocks [raw]: future calls from it are declined. An allow-list entry for the same number is removed. */
    suspend fun block(raw: String) {
        val n = cc.normalize(raw) ?: raw
        rules.remove(RuleType.ALLOW, n)
        rules.add(RuleType.BLOCK, n, "Blocked during a call")
    }
}
