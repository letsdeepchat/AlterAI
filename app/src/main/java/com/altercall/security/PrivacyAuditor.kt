package com.altercall.security

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.TrafficStats
import android.os.Process

/**
 * Measured — not asserted — privacy facts for the Vault screen.
 *
 * TrafficStats.getUidTx/RxBytes are kernel per-UID socket counters. Because the manifest
 * removes INTERNET, the kernel's inet group check rejects socket() for our UID, so these
 * stay 0 (UNSUPPORTED (-1) on some OEM kernels -> reported as "unavailable").
 */
class PrivacyAuditor(private val context: Context) {

    data class Report(
        val txBytes: Long?,
        val rxBytes: Long?,
        val internetPermissionDeclared: Boolean,
        val internetPermissionGranted: Boolean,
        /** SMS permissions are declared (ROLE_SMS needs that) but only GRANTED while CallionAI holds the role. */
        val smsRoleHeld: Boolean,
        val smsGranted: Boolean,
        val callLogPermissionDeclared: Boolean,
    )

    fun report(): Report {
        val uid = Process.myUid()
        val tx = TrafficStats.getUidTxBytes(uid).takeIf { it != TrafficStats.UNSUPPORTED.toLong() }
        val rx = TrafficStats.getUidRxBytes(uid).takeIf { it != TrafficStats.UNSUPPORTED.toLong() }
        val declared = runCatching {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions?.toSet().orEmpty()
        }.getOrDefault(emptySet())
        return Report(
            txBytes = tx,
            rxBytes = rx,
            internetPermissionDeclared = Manifest.permission.INTERNET in declared,
            internetPermissionGranted = context.checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED,
            smsRoleHeld = context.getSystemService(android.app.role.RoleManager::class.java)
                ?.isRoleHeld(android.app.role.RoleManager.ROLE_SMS) == true,
            smsGranted = SMS_PERMS.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED },
            callLogPermissionDeclared = Manifest.permission.READ_CALL_LOG in declared,
        )
    }

    private companion object {
        val SMS_PERMS = setOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS)
    }
}
