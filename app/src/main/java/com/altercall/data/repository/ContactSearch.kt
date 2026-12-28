package com.altercall.data.repository

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.util.Log
import com.altercall.presentation.ui.model.ContactUi
import com.altercall.search.SearchIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * The phone's contacts as one ready-to-search list for the Dialer (1.5.0). Until 1.4.3 every keystroke ran a contacts
 * query, after a pause to avoid running too many; now the address book is read once, in the background, when the
 * Dialer opens, and again only when it changes. Typing never touches the contacts provider.
 *
 * Like every contact lookup in Callion it lives only in memory, and it is dropped shortly after the Dialer is gone.
 * Contacts kept in the secret vault are left out.
 */
class ContactSearch(
    private val context: Context,
    private val contacts: ContactsLookup,
    vault: VaultRepository,
    scope: CoroutineScope,
) {
    data class Snapshot(val index: SearchIndex<ContactUi> = SearchIndex.empty(), val permission: Boolean = true, val loaded: Boolean = false)

    private val permission = MutableStateFlow(contacts.hasPermission())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val rows = permission.flatMapLatest { granted ->
        (if (granted) changes() else MutableStateFlow(Unit)).map { granted to contacts.phoneRows() }
    }.flowOn(Dispatchers.IO)

    val snapshot: StateFlow<Snapshot> = combine(rows, vault.privateNumbers()) { (granted, rows), private ->
        val list = rows.filterNot { private.hides(it.number) }.map { ContactUi(it.contactId, it.name, it.number, it.photoUri) }
            .distinctBy { it.id to it.number.filter(Char::isDigit) }
        Snapshot(SearchIndex(list, ContactUi::name, ContactUi::number), granted, loaded = true)
    }.catch { Log.w(TAG, "contacts can't be searched", it); emit(Snapshot(loaded = true)) }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(30_000), Snapshot(permission = permission.value))

    /** The contacts permission can change while Callion is in the background; the Dialer calls this when it's shown. */
    fun refreshPermission() { permission.value = contacts.hasPermission() }

    /** Once at the start, then whenever the address book changes. A sync changes it many times in a row: read it once. */
    private fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        val registered = runCatching { context.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer) }.isSuccess
        trySend(Unit)
        awaitClose { if (registered) context.contentResolver.unregisterContentObserver(observer) }
    }.conflate().let { flow ->
        var first = true
        flow.map { if (first) first = false else delay(SETTLE_MS) }
    }

    private companion object {
        const val TAG = "ContactSearch"
        const val SETTLE_MS = 1_000L
    }
}
