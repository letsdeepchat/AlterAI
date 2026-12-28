package com.altercall.ai.guard

import com.altercall.domain.PhoneKey

/** One phone number of one device contact, as read from ContactsContract.CommonDataKinds.Phone. */
data class PhoneRow(
    val contactId: Long,
    val name: String,
    val number: String,
    /** "Mobile", "Work", a custom label… Already localised by the platform. */
    val typeLabel: String,
    val isPrimary: Boolean = false,
    val photoUri: String? = null,
)

/** A number the picker can show: [key] identifies it across contacts and against the saved guardians. */
data class PickableNumber(
    val key: String,
    val number: String,
    val typeLabel: String,
    /** Already on the list being filled: shown as "Already added" and not selectable. */
    val alreadyAdded: Boolean,
    /** Usable on that list: for a guardian, a mobile-length number that can receive a text ([GuardianAlerts.validNumber]). */
    val valid: Boolean,
) {
    val selectable: Boolean get() = valid && !alreadyAdded
}

data class PickableContact(val contactId: Long, val name: String, val photoUri: String?, val numbers: List<PickableNumber>)

/**
 * The multi-select contact picker behind "Add a guardian" (Shield › Family safety). Pure, so grouping, de-duplication,
 * the "Already added" check and search are unit-tested without a device.
 */
object GuardianPicker {

    /**
     * Groups [rows] by contact (sorted by name), drops numbers repeated within a contact (the same number synced by two
     * accounts, or saved once with and once without +91), keeps the primary number first and marks numbers that are
     * already on the list. [usable] says which numbers may be picked.
     */
    fun build(
        rows: List<PhoneRow>, existingGuardianNumbers: Collection<String>, countryCode: String,
        usable: (String) -> Boolean = GuardianAlerts::validNumber,
    ): List<PickableContact> {
        val existingKeys = existingGuardianNumbers.mapNotNull { PhoneKey.of(it, countryCode) }.toSet()
        val existingTails = existingGuardianNumbers.map(PhoneKey::tail).filter { it.length == 10 }.toSet()
        return rows.groupBy { it.contactId }.values.mapNotNull { group ->
            val first = group.first()
            val numbers = group.sortedByDescending { it.isPrimary }
                .mapNotNull { r -> PhoneKey.of(r.number, countryCode)?.let { it to r } }
                .distinctBy { (key, r) -> PhoneKey.tail(r.number).takeIf { it.length == 10 } ?: key }
                .map { (key, r) ->
                    PickableNumber(
                        key = key, number = r.number.trim(), typeLabel = r.typeLabel,
                        alreadyAdded = key in existingKeys || PhoneKey.tail(r.number) in existingTails,
                        valid = usable(r.number),
                    )
                }
            if (numbers.isEmpty()) null
            else PickableContact(first.contactId, first.name.trim().ifEmpty { numbers.first().number }, group.firstNotNullOfOrNull { it.photoUri }, numbers)
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    /**
     * Search by any part of the name (case-insensitive) or by digits anywhere in a number, ignoring spaces, dashes, a
     * "+91" style country code and a leading 0. A contact matching by number keeps only its matching numbers.
     */
    fun filter(contacts: List<PickableContact>, query: String): List<PickableContact> {
        val q = query.trim()
        if (q.isEmpty()) return contacts
        val digits = q.filter(Char::isDigit)
        val numeric = digits.isNotEmpty() && q.all { it.isDigit() || it in "+-() " }
        if (!numeric) return contacts.filter { it.name.contains(q, ignoreCase = true) }
        val needle = (if (q.startsWith("+") && digits.length > 10) digits.takeLast(10) else digits.trimStart('0')).ifEmpty { digits }
        return contacts.mapNotNull { c ->
            val hits = c.numbers.filter { it.number.filter(Char::isDigit).contains(needle) }
            if (hits.isEmpty()) null else c.copy(numbers = hits)
        }
    }

    /**
     * The guardians to save for the selected [keys]: one per number, named after its contact, never one that is
     * already a guardian, in the order the contacts are listed.
     */
    fun guardiansFor(keys: Set<String>, contacts: List<PickableContact>): List<Guardian> =
        contacts.flatMap { c -> c.numbers.filter { it.key in keys && it.selectable }.map { Guardian(it.number, c.name) to it.key } }
            .distinctBy { it.second }
            .map { it.first }

    /** Room left under [GuardianAlerts.MAX_GUARDIANS] for [existing] guardians. */
    fun remaining(existing: Int, max: Int = GuardianAlerts.MAX_GUARDIANS): Int = (max - existing).coerceAtLeast(0)

    /** Family only has to be able to call, so a landline is fine too; a short code or sender ID isn't anyone's family. */
    fun canCall(raw: String): Boolean = raw.none { it.isLetter() } && raw.count { it.isDigit() } in 6..15
}
