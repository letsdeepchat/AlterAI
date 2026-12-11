package com.altercall.presentation.ui.model

/** Dialer › Contacts. Pure Kotlin (rendered by tools/ui-preview too). */
data class ContactRowUi(
    val id: Long,
    val name: String,
    val number: String?,
    val email: String?,
    val company: String?,
    val photoUri: String?,
    val starred: Boolean,
)

/** Contacts › filter toggles. None ticked = every contact; ticked ones are combined (any of them). */
enum class ContactKindFilter(val label: String) { PHONE("Phone contacts"), EMAIL("Email contacts"), COMPANY("Company contacts") }

data class ContactsUiState(
    val query: String = "",
    val filters: Set<ContactKindFilter> = emptySet(),
    val contacts: List<ContactRowUi> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = true,
    val needsPermission: Boolean = false,
)

fun matchesContactFilters(c: ContactRowUi, filters: Set<ContactKindFilter>): Boolean =
    filters.isEmpty() || filters.any { f ->
        when (f) {
            ContactKindFilter.PHONE -> !c.number.isNullOrBlank()
            ContactKindFilter.EMAIL -> !c.email.isNullOrBlank()
            ContactKindFilter.COMPANY -> !c.company.isNullOrBlank()
        }
    }

/** Search by name, company, e-mail or digits of the number; then the kind toggles. */
fun filterContactRows(all: List<ContactRowUi>, query: String, filters: Set<ContactKindFilter>): List<ContactRowUi> {
    val q = query.trim()
    val digits = q.filter(Char::isDigit)
    val numeric = digits.isNotEmpty() && q.all { it.isDigit() || it in "+-() " }
    return all.filter { c ->
        matchesContactFilters(c, filters) && (q.isEmpty() || if (numeric) c.number?.filter(Char::isDigit)?.contains(digits.trimStart('0').ifEmpty { digits }) == true
        else c.name.contains(q, true) || c.company?.contains(q, true) == true || c.email?.contains(q, true) == true)
    }
}

data class LabeledValueUi(val label: String, val value: String)

data class ContactDetailUi(
    val id: Long = 0,
    val name: String = "",
    val company: String? = null,
    val jobTitle: String? = null,
    val photoUri: String? = null,
    val starred: Boolean = false,
    val phones: List<LabeledValueUi> = emptyList(),
    val emails: List<LabeledValueUi> = emptyList(),
    val savedIn: List<String> = emptyList(),
    val loading: Boolean = true,
    val missing: Boolean = false,
)

/** An account a new contact can be saved to ("Google · me@gmail.com", "Phone (this device only)"). */
data class AccountUi(val key: String, val label: String)

data class NewContactUi(
    val first: String = "",
    val last: String = "",
    val phone: String = "",
    val email: String = "",
    val company: String = "",
    val accounts: List<AccountUi> = emptyList(),
    val accountKey: String? = null,
    val saving: Boolean = false,
) {
    val canSave: Boolean get() = !saving && (first.isNotBlank() || last.isNotBlank() || phone.isNotBlank() || email.isNotBlank() || company.isNotBlank())
}
