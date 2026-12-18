package com.altercall.data.repository

import com.altercall.data.local.AlterCallDatabase
import com.altercall.data.local.CallRecordEntity
import com.altercall.data.local.DatabaseHolder
import com.altercall.data.local.VaultAppEntity
import com.altercall.data.local.VaultNoteEntity
import com.altercall.data.local.VaultNumberEntity
import com.altercall.security.vault.PrivateNumbers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * The secret vault's own data (1.4.0): private contacts, notes and app shortcuts, all in the encrypted call database.
 * [privateNumbers] is what the normal tabs filter on, so a private contact's calls and texts appear only in the vault.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VaultRepository(private val holder: DatabaseHolder, private val cc: CountryCodeProvider) {

    private fun <T> dbFlow(block: suspend (AlterCallDatabase) -> Flow<T>): Flow<T> = flow { emit(holder.db()) }.flatMapLatest { block(it) }
    private suspend fun dao() = holder.db().vault()

    fun observeNumbers(): Flow<List<VaultNumberEntity>> = dbFlow { it.vault().observeNumbers() }
    fun observeNotes(): Flow<List<VaultNoteEntity>> = dbFlow { it.vault().observeNotes() }
    fun observeApps(): Flow<List<VaultAppEntity>> = dbFlow { it.vault().observeApps() }

    /** Emits once the table is read, so a list combined with it never shows a private item for a frame. */
    fun privateNumbers(): Flow<PrivateNumbers> =
        observeNumbers().map { list -> PrivateNumbers.of(list.map { it.number }, cc.callingCode()) }

    /** Calls with the private contacts, newest first: the vault's call log. */
    fun observePrivateCalls(calls: CallLogRepository): Flow<List<CallRecordEntity>> =
        kotlinx.coroutines.flow.combine(calls.observeAll(), privateNumbers()) { all, p -> if (p.isEmpty) emptyList() else all.filter { p.hides(it.e164) } }

    /** Stored by E.164 when it can be formed, so every format of the number matches. Returns false for a blank number. */
    suspend fun addNumber(name: String, number: String): Boolean {
        val n = number.trim()
        if (n.count(Char::isDigit) < 3) return false
        val key = cc.normalize(n) ?: n
        dao().upsertNumber(VaultNumberEntity(key, name.trim().ifEmpty { n }, System.currentTimeMillis()))
        return true
    }

    suspend fun removeNumber(number: String) = dao().deleteNumber(number)

    suspend fun saveNote(id: Long, title: String, body: String): Long =
        dao().upsertNote(VaultNoteEntity(id = id, title = title.trim(), body = body.trim(), updatedAt = System.currentTimeMillis()))

    suspend fun deleteNote(id: Long) = dao().deleteNote(id)

    suspend fun addApp(packageName: String, label: String) = dao().upsertApp(VaultAppEntity(packageName, label, System.currentTimeMillis()))
    suspend fun removeApp(packageName: String) = dao().deleteApp(packageName)

    /** Turning the vault off. */
    suspend fun clearAll() = dao().clearAll()
}
