package com.altercall.data.repository

import com.altercall.data.local.DatabaseHolder
import com.altercall.data.local.FamilyMemberEntity
import com.altercall.domain.PhoneKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

data class FamilyMember(val number: String, val name: String)

/**
 * Who counts as family for Strict screening (1.5.0): the people picked in Shield › Family safety, plus the family
 * guardians. Kept in the encrypted call database.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FamilyRepository(
    private val holder: DatabaseHolder,
    private val sms: SmsRepository,
    private val cc: CountryCodeProvider,
) {
    fun observeMembers(): Flow<List<FamilyMember>> =
        flow { emit(holder.db()) }.flatMapLatest { it.family().observeAll() }.map { l -> l.map { FamilyMember(it.number, it.name) } }

    /** Everyone who rings through, each number once. */
    fun observeAll(): Flow<List<FamilyMember>> = combine(observeMembers(), sms.observeGuardians()) { members, guardians ->
        val code = cc.callingCode()
        members + guardians.filterNot { g -> members.any { PhoneKey.same(it.number, g.number, code) } }.map { FamilyMember(it.number, it.name) }
    }

    /** Asked while a call rings, so it reads the lists as they are now: a person added a moment ago already counts. */
    suspend fun isFamily(number: String?): Boolean {
        if (number.isNullOrBlank()) return false
        val code = cc.callingCode()
        return holder.db().family().getAll().any { PhoneKey.same(it.number, number, code) } ||
            sms.guardians().any { PhoneKey.same(it.number, number, code) }
    }

    /** How many were added, or -1 when that would be more than [MAX]. */
    suspend fun add(list: List<FamilyMember>): Int {
        val now = System.currentTimeMillis()
        return holder.db().family().add(list.mapIndexed { i, m ->
            FamilyMemberEntity(cc.normalize(m.number) ?: m.number.trim(), m.name.trim().ifEmpty { m.number.trim() }, now + i)
        }, MAX)
    }

    suspend fun remove(number: String) = holder.db().family().delete(number)

    companion object { const val MAX = 20 }
}
