package com.altercall.telecom

/**
 * What the call screen and call notifications call the other party. Never blank: Android's CallStyle refuses a
 * nameless caller, and 1.0.6 crashed when a voicemail call (whose number is empty) reached it.
 */
object CallLabels {
    const val VOICEMAIL = "Voicemail"
    const val CONFERENCE = "Conference call"

    /**
     * @param scheme the call handle's scheme ("tel", "sip", "voicemail") or null when there is no handle
     * @param number the handle's number, blank treated as missing
     * @param contactName the saved contact's name, blank treated as missing
     * @param networkName the name the network presents (CNAP), used when the number isn't a contact
     */
    fun label(scheme: String?, number: String?, contactName: String?, conference: Boolean = false, networkName: String? = null): String = when {
        conference -> CONFERENCE
        scheme == "voicemail" -> VOICEMAIL
        !contactName.isNullOrBlank() -> contactName.trim()
        !networkName.isNullOrBlank() -> networkName.trim()
        !number.isNullOrBlank() -> number.trim()
        else -> CallNotifications.UNKNOWN_CALLER
    }

    /** The handle's number, or null when it is missing or blank. */
    fun number(schemeSpecificPart: String?): String? = schemeSpecificPart?.trim()?.takeIf { it.isNotEmpty() }
}
