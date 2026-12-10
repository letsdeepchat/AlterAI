package com.altercall.telecom

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager

/**
 * All outgoing calls — including emergency numbers — go through TelecomManager.placeCall so the
 * OS applies emergency routing, SIM selection and carrier rules. We never dial via the modem.
 */
class OutgoingCalls(private val context: Context) {
    fun canPlace() = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** @return false if permission is missing (UI requests it) */
    @android.annotation.SuppressLint("MissingPermission") // checked by canPlace()
    fun place(number: String): Boolean {
        if (number.isBlank() || !canPlace()) return false
        val tm = context.getSystemService(TelecomManager::class.java) ?: return false
        return runCatching { tm.placeCall(Uri.fromParts("tel", number, null), Bundle()); true }.getOrDefault(false)
    }

    fun isEmergency(number: String): Boolean =
        runCatching { context.getSystemService(android.telephony.TelephonyManager::class.java)?.isEmergencyNumber(number) == true }
            .getOrDefault(false)
}
