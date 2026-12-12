package com.altercall.presentation.viewmodel

import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.domain.RuleType
import kotlinx.coroutines.Dispatchers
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
) {
    /** The saved contact's id for [number], or null when it isn't saved (Add to contacts starts a new one). */
    suspend fun contactId(number: String?): Long? = withContext(Dispatchers.IO) { contacts.match(number)?.contactId }

    /** Blocks [raw]: future calls from it are declined. An allow-list entry for the same number is removed. */
    suspend fun block(raw: String) {
        val n = cc.normalize(raw) ?: raw
        rules.remove(RuleType.ALLOW, n)
        rules.add(RuleType.BLOCK, n, "Blocked during a call")
    }
}
