package com.altercall.telecom

import android.os.Build
import android.telecom.Call
import android.telecom.Connection
import android.telecom.TelecomManager
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.domain.CallDirection
import com.altercall.domain.CallSignals
import com.altercall.domain.Presentation
import com.altercall.domain.VerificationStatus

/** Call.Details -> platform-neutral [CallSignals]. Pure mapping, no I/O except the contacts lookup lambda. */
class CallSignalsMapper(private val cc: CountryCodeProvider) {

    fun map(details: Call.Details, isContact: (String?) -> Boolean): CallSignals {
        val raw = details.handle?.schemeSpecificPart
        val presentation = when (details.handlePresentation) {
            TelecomManager.PRESENTATION_ALLOWED -> Presentation.ALLOWED
            TelecomManager.PRESENTATION_RESTRICTED -> Presentation.RESTRICTED
            TelecomManager.PRESENTATION_PAYPHONE -> Presentation.PAYPHONE
            TelecomManager.PRESENTATION_UNAVAILABLE -> Presentation.UNAVAILABLE
            else -> Presentation.UNKNOWN
        }
        val verification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            when (details.callerNumberVerificationStatus) {
                Connection.VERIFICATION_STATUS_PASSED -> VerificationStatus.PASSED
                Connection.VERIFICATION_STATUS_FAILED -> VerificationStatus.FAILED
                else -> VerificationStatus.NOT_VERIFIED
            }
        } else VerificationStatus.NOT_VERIFIED
        val direction = when (details.callDirection) {
            Call.Details.DIRECTION_INCOMING -> CallDirection.INCOMING
            Call.Details.DIRECTION_OUTGOING -> CallDirection.OUTGOING
            else -> CallDirection.UNKNOWN
        }
        val e164 = if (presentation == Presentation.ALLOWED) cc.normalize(raw) else null
        return CallSignals(raw, e164, presentation, verification, direction, isContact(raw), details.creationTimeMillis,
            networkName = networkName(details.callerDisplayName, details.callerDisplayNamePresentation, raw),
            emergency = isEmergency(details, raw))
    }

    private fun isEmergency(details: Call.Details, raw: String?): Boolean =
        details.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && details.hasProperty(Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL)) ||
            cc.isEmergency(raw)

    companion object {
        /**
         * The caller's name from the network (CNAP: in India, the KYC name telcos show on 4G/5G since November 2026),
         * or null when the caller restricted it, it is missing, or it only repeats the number.
         */
        fun networkName(name: String?, presentation: Int, number: String?): String? {
            if (presentation != TelecomManager.PRESENTATION_ALLOWED) return null
            val n = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val digits = n.filter { it.isDigit() }
            if (digits.length >= 6 && n.count { it.isLetter() } == 0) return null // a number, not a name
            if (number != null && digits.isNotEmpty() && number.filter { it.isDigit() }.endsWith(digits)) return null
            return n
        }
    }
}
