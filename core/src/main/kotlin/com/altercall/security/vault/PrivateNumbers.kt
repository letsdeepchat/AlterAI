package com.altercall.security.vault

import com.altercall.domain.PhoneKey

/**
 * The numbers the user moved into the secret vault (1.4.0). Their calls, texts and contact rows are left out of the
 * normal tabs and shown only inside the unlocked vault. Matching is by E.164 key, or by the last ten digits so a number
 * saved as "098765 43210" still matches a call from "+91 98765 43210".
 */
class PrivateNumbers private constructor(private val keys: Set<String>, private val tails: Set<String>, private val countryCode: String) {

    val isEmpty: Boolean get() = keys.isEmpty()
    val size: Int get() = keys.size

    fun hides(number: String?): Boolean {
        if (number.isNullOrBlank() || keys.isEmpty()) return false
        PhoneKey.of(number, countryCode)?.let { if (it in keys) return true }
        val tail = PhoneKey.tail(number)
        return tail.length == TAIL && tail in tails
    }

    companion object {
        private const val TAIL = 10
        val NONE = PrivateNumbers(emptySet(), emptySet(), "")

        fun of(numbers: Collection<String>, countryCode: String): PrivateNumbers {
            if (numbers.isEmpty()) return NONE
            return PrivateNumbers(
                numbers.mapNotNull { PhoneKey.of(it, countryCode) }.toSet(),
                numbers.map(PhoneKey::tail).filter { it.length == TAIL }.toSet(),
                countryCode,
            )
        }
    }
}
