package com.altercall.telecom

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.domain.AssistedDialing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * All outgoing calls — including emergency numbers — go through TelecomManager.placeCall so the
 * OS applies emergency routing, SIM selection and carrier rules. We never dial via the modem.
 * Settings › Assisted dialing rewrites national-format numbers while roaming (never emergencies).
 */
class OutgoingCalls(
    private val context: Context,
    settings: SettingsRepository? = null,
    private val cc: CountryCodeProvider? = null,
    scope: CoroutineScope? = null,
) {
    @Volatile private var assisted = true

    init {
        if (settings != null && scope != null) scope.launch { settings.settings.collect { assisted = it.assistedDialing } }
    }

    fun canPlace() = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** @return false if permission is missing (UI requests it) */
    @android.annotation.SuppressLint("MissingPermission") // checked by canPlace()
    fun place(number: String): Boolean {
        if (number.isBlank() || !canPlace()) return false
        val tm = context.getSystemService(TelecomManager::class.java) ?: return false
        val dial = if (assisted) assistedNumber(number) else number
        if (dial != number) Log.i(TAG, "assisted dialing: roaming, added the home country code")
        return runCatching { tm.placeCall(Uri.fromParts("tel", dial, null), Bundle()); true }.getOrDefault(false)
    }

    /** Keypad › touch and hold 1, Settings › Voicemail › Call voicemail. */
    @android.annotation.SuppressLint("MissingPermission")
    fun placeVoicemail(): Boolean {
        if (!canPlace()) return false
        val tm = context.getSystemService(TelecomManager::class.java) ?: return false
        return runCatching { tm.placeCall(Uri.fromParts("voicemail", "", null), Bundle()); true }.getOrDefault(false)
    }

    /** The carrier's voicemail number, when Android exposes it to the default dialer. */
    @android.annotation.SuppressLint("MissingPermission")
    fun voicemailNumber(): String? = runCatching {
        context.getSystemService(TelephonyManager::class.java)?.voiceMailNumber?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun isEmergency(number: String): Boolean =
        runCatching { context.getSystemService(TelephonyManager::class.java)?.isEmergencyNumber(number) == true }
            .getOrDefault(false)

    private fun assistedNumber(number: String): String {
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return number
        val home = cc?.callingCode() ?: return number
        return AssistedDialing.rewrite(number, home, tm.simCountryIso, tm.networkCountryIso, isEmergency(number))
    }

    private companion object { const val TAG = "OutgoingCalls" }
}
