package com.altercall.data.repository

import android.Manifest
import android.accounts.AccountManager
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.util.Log

/** One contact for the Contacts list and pickers. Read on demand, held in memory only. */
data class ContactSummary(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val phones: List<String>,
    val email: String?,
    val company: String?,
    val photoThumbUri: String?,
    val starred: Boolean,
)

data class LabeledValue(val label: String, val value: String)

data class ContactDetail(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val company: String?,
    val jobTitle: String?,
    val photoUri: String?,
    val starred: Boolean,
    val phones: List<LabeledValue>,
    val emails: List<LabeledValue>,
    /** "Google · me@gmail.com", "Phone" … the accounts this contact is stored in. */
    val savedIn: List<String>,
)

/** An account contacts can be saved to. [type] and [name] are both null for "this phone only". */
data class ContactAccount(val name: String?, val type: String?) {
    val label: String get() = when {
        type == null -> "Phone (this device only)"
        type == "com.google" -> "Google · $name"
        type.contains("sim", ignoreCase = true) -> "SIM card" + (name?.takeIf { it.isNotBlank() && !it.contains("sim", true) }?.let { " · $it" } ?: "")
        type.contains("exchange", ignoreCase = true) || type.contains("eas", ignoreCase = true) -> "Exchange · $name"
        name.isNullOrBlank() -> type.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        else -> "${type.substringAfterLast('.').replaceFirstChar { it.uppercase() }} · $name"
    }
}

data class DeviceGroup(val id: Long, val title: String, val contactIds: Set<Long>)

/**
 * The phone's contacts for the Dialer's Contacts screen, the composer's picker and "Add to a contact".
 * Like [ContactsLookup], nothing read here is written to Callion's databases, files or logs.
 * Writes (create, add a number, favourite) go straight to Android's contacts provider and need
 * WRITE_CONTACTS, which the UI asks for only when one of those actions is used.
 */
class ContactsDirectory(private val context: Context) {

    private val cr: ContentResolver get() = context.contentResolver

    fun canRead() = granted(Manifest.permission.READ_CONTACTS)
    fun canWrite() = granted(Manifest.permission.WRITE_CONTACTS)
    private fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Every contact with a name, number, e-mail or company, sorted by display name. */
    fun all(): List<ContactSummary> {
        if (!canRead()) return emptyList()
        class Acc(val id: Long, val lookup: String, val name: String, val thumb: String?, val starred: Boolean) {
            val phones = LinkedHashSet<String>(); var email: String? = null; var company: String? = null
        }
        val byId = LinkedHashMap<Long, Acc>()
        runCatching {
            cr.query(
                Data.CONTENT_URI,
                arrayOf(Data.CONTACT_ID, Data.LOOKUP_KEY, Data.DISPLAY_NAME_PRIMARY, Data.PHOTO_THUMBNAIL_URI, Data.STARRED, Data.MIMETYPE, Data.DATA1),
                "${Data.MIMETYPE} IN (?,?,?,?)",
                arrayOf(Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE, Organization.CONTENT_ITEM_TYPE, StructuredName.CONTENT_ITEM_TYPE),
                "${Data.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val a = byId.getOrPut(id) { Acc(id, c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3), c.getInt(4) == 1) }
                    val v = c.getString(6)?.trim().orEmpty()
                    if (v.isEmpty()) continue
                    when (c.getString(5)) {
                        Phone.CONTENT_ITEM_TYPE -> if (a.phones.none { it.filter(Char::isDigit) == v.filter(Char::isDigit) }) a.phones += v
                        Email.CONTENT_ITEM_TYPE -> if (a.email == null) a.email = v
                        Organization.CONTENT_ITEM_TYPE -> if (a.company == null) a.company = v
                    }
                }
            }
        }.onFailure { Log.w(TAG, "contacts query failed", it) }
        return byId.values.filter { it.name.isNotBlank() || it.phones.isNotEmpty() }.map {
            ContactSummary(it.id, it.lookup, it.name.ifBlank { it.phones.first() }, it.phones.toList(), it.email, it.company, it.thumb, it.starred)
        }
    }

    fun detail(id: Long): ContactDetail? {
        if (!canRead()) return null
        var lookup = ""; var name = ""; var photo: String? = null; var starred = false
        var company: String? = null; var title: String? = null
        val phones = ArrayList<LabeledValue>(); val emails = ArrayList<LabeledValue>()
        val res = context.resources
        val found = runCatching {
            cr.query(
                Data.CONTENT_URI,
                arrayOf(Data.LOOKUP_KEY, Data.DISPLAY_NAME_PRIMARY, Data.PHOTO_URI, Data.STARRED, Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3, Data.DATA4),
                "${Data.CONTACT_ID} = ?", arrayOf(id.toString()), null,
            )?.use { c ->
                var any = false
                while (c.moveToNext()) {
                    any = true
                    lookup = c.getString(0) ?: lookup; name = c.getString(1) ?: name; photo = c.getString(2) ?: photo; starred = c.getInt(3) == 1
                    val v = c.getString(5)?.trim().orEmpty()
                    when (c.getString(4)) {
                        Phone.CONTENT_ITEM_TYPE -> if (v.isNotEmpty() && phones.none { it.value.filter(Char::isDigit) == v.filter(Char::isDigit) }) {
                            phones += LabeledValue(Phone.getTypeLabel(res, c.getInt(6), c.getString(7)).toString(), v)
                        }
                        Email.CONTENT_ITEM_TYPE -> if (v.isNotEmpty()) emails += LabeledValue(Email.getTypeLabel(res, c.getInt(6), c.getString(7)).toString(), v)
                        Organization.CONTENT_ITEM_TYPE -> { if (v.isNotEmpty()) company = v; c.getString(8)?.takeIf { it.isNotBlank() }?.let { title = it } }
                    }
                }
                any
            } ?: false
        }.getOrDefault(false)
        if (!found) return null
        return ContactDetail(id, lookup, name.ifBlank { phones.firstOrNull()?.value ?: "" }, company, title, photo, starred, phones, emails,
            rawAccounts(id).map { it.label }.distinct())
    }

    private fun rawAccounts(contactId: Long): List<ContactAccount> = runCatching {
        cr.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE),
            "${RawContacts.CONTACT_ID} = ? AND ${RawContacts.DELETED} = 0", arrayOf(contactId.toString()), null)?.use { c ->
            buildList { while (c.moveToNext()) add(ContactAccount(c.getString(0), c.getString(1))) }
        }.orEmpty()
    }.getOrDefault(emptyList())

    /**
     * Accounts a new contact can be saved to: "this phone", then every account with a contacts sync
     * adapter that accepts uploads (Google, Exchange, …) plus any account that already holds contacts.
     * AccountManager shows contacts accounts to apps holding READ_CONTACTS, so GET_ACCOUNTS isn't needed.
     */
    fun accounts(): List<ContactAccount> {
        val out = LinkedHashSet<ContactAccount>()
        out += ContactAccount(null, null)
        runCatching {
            val writableTypes = ContentResolver.getSyncAdapterTypes()
                .filter { it.authority == ContactsContract.AUTHORITY && it.supportsUploading() }.map { it.accountType }.toSet()
            AccountManager.get(context).accounts.filter { it.type in writableTypes }.forEach { out += ContactAccount(it.name, it.type) }
        }.onFailure { Log.d(TAG, "account list unavailable: ${it.message}") }
        if (canRead()) runCatching {
            cr.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE), "${RawContacts.DELETED} = 0", null, null)?.use { c ->
                while (c.moveToNext()) {
                    val type = c.getString(1)
                    if (type != null && !type.contains("sim", true)) out += ContactAccount(c.getString(0), type)
                }
            }
        }
        // Google first after "this phone": that's where most people want contacts backed up.
        return out.sortedWith(compareBy({ it.type != null }, { it.type != "com.google" }, { it.label.lowercase() }))
    }

    /** Creates a contact in [account]; returns its contact id, or null if the provider refused. */
    fun create(first: String, last: String, phone: String, email: String, company: String, account: ContactAccount): Long? {
        if (!canWrite()) return null
        val ops = ArrayList<ContentProviderOperation>()
        ops += ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
            .withValue(RawContacts.ACCOUNT_TYPE, account.type).withValue(RawContacts.ACCOUNT_NAME, account.name).build()
        ops += ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0)
            .withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
            .withValue(StructuredName.GIVEN_NAME, first.trim()).withValue(StructuredName.FAMILY_NAME, last.trim()).build()
        if (phone.isNotBlank()) ops += ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0)
            .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, phone.trim()).withValue(Phone.TYPE, Phone.TYPE_MOBILE).build()
        if (email.isNotBlank()) ops += ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0)
            .withValue(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE).withValue(Email.ADDRESS, email.trim()).withValue(Email.TYPE, Email.TYPE_OTHER).build()
        if (company.isNotBlank()) ops += ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0)
            .withValue(Data.MIMETYPE, Organization.CONTENT_ITEM_TYPE).withValue(Organization.COMPANY, company.trim())
            .withValue(Organization.TYPE, Organization.TYPE_WORK).build()
        return runCatching {
            val raw = cr.applyBatch(ContactsContract.AUTHORITY, ops).firstOrNull()?.uri ?: return null
            cr.query(raw, arrayOf(RawContacts.CONTACT_ID), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        }.onFailure { Log.w(TAG, "create contact failed", it) }.getOrNull()
    }

    /** "Add to a contact": adds [number] as a mobile number to the contact's first raw contact. */
    fun addNumber(contactId: Long, number: String): Boolean {
        if (!canWrite() || number.isBlank()) return false
        return runCatching {
            val rawId = cr.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID),
                "${RawContacts.CONTACT_ID} = ? AND ${RawContacts.DELETED} = 0", arrayOf(contactId.toString()), null)
                ?.use { c -> if (c.moveToFirst()) c.getLong(0) else null } ?: return false
            cr.applyBatch(ContactsContract.AUTHORITY, arrayListOf(
                ContentProviderOperation.newInsert(Data.CONTENT_URI).withValue(Data.RAW_CONTACT_ID, rawId)
                    .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, number.trim())
                    .withValue(Phone.TYPE, Phone.TYPE_MOBILE).build(),
            ))
            true
        }.onFailure { Log.w(TAG, "add number failed", it) }.getOrDefault(false)
    }

    fun setStarred(contactId: Long, starred: Boolean): Boolean {
        if (!canWrite()) return false
        return runCatching {
            cr.update(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId),
                android.content.ContentValues().apply { put(ContactsContract.Contacts.STARRED, if (starred) 1 else 0) }, null, null) > 0
        }.getOrDefault(false)
    }

    /** The phone's own contact labels (Family, Work, …) with their members; "My Contacts" is skipped. */
    fun deviceGroups(): List<DeviceGroup> {
        if (!canRead()) return emptyList()
        return runCatching {
            val titles = HashMap<Long, String>()
            cr.query(ContactsContract.Groups.CONTENT_URI,
                arrayOf(ContactsContract.Groups._ID, ContactsContract.Groups.TITLE, ContactsContract.Groups.SYSTEM_ID),
                "${ContactsContract.Groups.DELETED} = 0", null, null)?.use { c ->
                while (c.moveToNext()) {
                    val system = c.getString(2)
                    if (system == "Contacts") continue // "My Contacts": everyone
                    c.getString(1)?.takeIf { it.isNotBlank() }?.let { titles[c.getLong(0)] = it }
                }
            }
            val members = HashMap<Long, MutableSet<Long>>()
            cr.query(Data.CONTENT_URI, arrayOf(Data.CONTACT_ID, GroupMembership.GROUP_ROW_ID),
                "${Data.MIMETYPE} = ?", arrayOf(GroupMembership.CONTENT_ITEM_TYPE), null)?.use { c ->
                while (c.moveToNext()) members.getOrPut(c.getLong(1)) { HashSet() } += c.getLong(0)
            }
            // Two accounts can both have "Family": merge by title.
            titles.entries.groupBy { it.value }.map { (title, entries) ->
                DeviceGroup(entries.first().key, title, entries.flatMap { members[it.key].orEmpty() }.toSet())
            }.filter { it.contactIds.isNotEmpty() }.sortedBy { it.title.lowercase() }
        }.getOrDefault(emptyList())
    }

    fun lookupUri(id: Long, lookupKey: String): Uri = ContactsContract.Contacts.getLookupUri(id, lookupKey)

    private companion object { const val TAG = "ContactsDirectory" }
}
