package com.altercall.data.repository

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import com.altercall.domain.E164Normalizer

data class ContactMatch(val displayName: String, val contactId: Long? = null)
data class ContactEntry(val id: Long, val name: String, val number: String)

/**
 * Contacts are queried on the fly via the indexed PhoneLookup URI and held only in memory
 * for the duration of a call / screen. Nothing from ContactsContract is ever written to our
 * database, DataStore, logs or files.
 */
class ContactsLookup(private val context: Context) {

    fun hasPermission() =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** O(log n) indexed lookup; typically <10 ms, safe inside the 5 s screening budget. */
    fun match(number: String?): ContactMatch? {
        if (number.isNullOrBlank() || !hasPermission()) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return runCatching {
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup._ID), null, null, null)?.use { c ->
                if (c.moveToFirst()) ContactMatch(c.getString(0) ?: number, c.getLong(1).takeIf { it > 0 }) else null
            }
        }.getOrNull()
    }

    /**
     * Every phone number of every contact, for the guardian picker (1.4.0). Call off the main thread: a large address
     * book takes a few hundred ms. The type label ("Mobile", "Work", a custom label) comes localised from Android.
     * Results live only in the ViewModel's memory.
     */
    fun phoneRows(): List<com.altercall.ai.guard.PhoneRow> {
        if (!hasPermission()) return emptyList()
        val p = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val out = ArrayList<com.altercall.ai.guard.PhoneRow>()
        runCatching {
            context.contentResolver.query(
                p,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.TYPE,
                    ContactsContract.CommonDataKinds.Phone.LABEL,
                    ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
                    ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
                ),
                null, null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val number = c.getString(2)?.takeIf { it.isNotBlank() } ?: continue
                    val type = if (c.isNull(3)) ContactsContract.CommonDataKinds.Phone.TYPE_OTHER else c.getInt(3)
                    val label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(context.resources, type, c.getString(4)).toString()
                    out += com.altercall.ai.guard.PhoneRow(
                        contactId = c.getLong(0), name = c.getString(1).orEmpty(), number = number, typeLabel = label,
                        isPrimary = c.getInt(5) != 0, photoUri = c.getString(6),
                    )
                }
            }
        }
        return out
    }

    /** Dialer search by name or digits. Results live only in the ViewModel's memory. */
    fun search(query: String, limit: Int = 50): List<ContactEntry> {
        if (!hasPermission()) return emptyList()
        val q = query.trim()
        val (selection, args) = when {
            q.isEmpty() -> null to null
            q.all { it.isDigit() || it == '+' } ->
                "${ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER} LIKE ? OR ${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ?" to
                    arrayOf("%$q%", "%$q%")
            else -> "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} LIKE ?" to arrayOf("%$q%")
        }
        val out = ArrayList<ContactEntry>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                ),
                selection, args,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC",
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    out += ContactEntry(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "")
                }
            }
        }
        return out.distinctBy { it.id to it.number.filter(Char::isDigit) }
    }
}

/** Device country calling code, derived offline from SIM/network ISO (no permission needed). */
class CountryCodeProvider(private val context: Context) {
    fun callingCode(): String {
        val tm = context.getSystemService(android.telephony.TelephonyManager::class.java)
        val iso = (tm?.simCountryIso?.takeIf { it.isNotBlank() } ?: tm?.networkCountryIso ?: "")
            .ifBlank { java.util.Locale.getDefault().country }.uppercase()
        return ISO_TO_CC[iso] ?: "1"
    }

    fun normalize(raw: String?) = E164Normalizer.normalize(raw, callingCode())

    /** 112, 911, 100… as this SIM and network define them. */
    fun isEmergency(raw: String?): Boolean = !raw.isNullOrBlank() && runCatching {
        context.getSystemService(android.telephony.TelephonyManager::class.java)?.isEmergencyNumber(raw) == true
    }.getOrDefault(false)

    private companion object {
        // Compact table for the most common markets; extend as needed.
        val ISO_TO_CC = mapOf(
            "US" to "1", "CA" to "1", "IN" to "91", "GB" to "44", "DE" to "49", "FR" to "33", "IT" to "39",
            "ES" to "34", "AU" to "61", "JP" to "81", "CN" to "86", "BR" to "55", "MX" to "52", "PK" to "92",
            "BD" to "880", "NG" to "234", "ID" to "62", "PH" to "63", "ZA" to "27", "TR" to "90", "AE" to "971",
            "SA" to "966", "SG" to "65", "NL" to "31", "SE" to "46", "IE" to "353", "NZ" to "64", "KR" to "82",
        )
    }
}
