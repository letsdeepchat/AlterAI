package com.altercall.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Crash-loop breaker for native code.
 *
 * try/catch cannot stop a SIGABRT or SIGSEGV inside a .so: the process is simply gone. So before
 * risky native work (loading the neural voice, synthesising, LiteRT, opening SQLCipher) [guard]
 * writes a small marker file, and removes it when the work returns or throws. If the process dies
 * inside, the marker survives. On the next launch [init] finds it, checks with ApplicationExitInfo
 * that the process really crashed (not a swipe-away or a low-memory kill), and records a trip for
 * that step and this app version.
 *
 * Callers ask [isTripped] and skip the step: the neural voice falls back to the system voice,
 * the spam model to rules-only scoring. One crash at most, never a crash loop. A new app version
 * clears the trips, because the new code may have fixed the cause. Everything stays on the device.
 */
object NativeGuard {

    object Steps {
        fun tts(family: String) = "tts.${family.lowercase()}"
        const val LITERT = "litert"
        const val SQLCIPHER = "sqlcipher"
    }

    data class Trip(val step: String, val version: Long, val at: Long, val reason: String)

    private const val DIR = "native-guard"
    private const val PREFS = "native_guard"
    private const val TAG = "NativeGuard"

    @Volatile private var dir: File? = null
    @Volatile private var prefs: android.content.SharedPreferences? = null
    @Volatile private var version: Long = 0
    private val active = ConcurrentHashMap<String, AtomicInteger>()

    /** Steps whose marker a crashed process left behind, keyed by that process's pid. */
    @Volatile var leftoversByPid: Map<Int, List<String>> = emptyMap()
        private set

    /** Call once per process, early (Application.onCreate). Cheap when nothing crashed. */
    fun init(context: Context) {
        val app = context.applicationContext
        val d = File(app.noBackupFilesDir, DIR).apply { mkdirs() }
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode }.getOrDefault(0L)
        dir = d; prefs = p
        val me = Process.myPid()
        val found = mutableMapOf<Int, MutableList<String>>()
        d.listFiles().orEmpty().forEach { f ->
            val parts = runCatching { f.readText().split('|') }.getOrNull()
            val pid = parts?.getOrNull(0)?.toIntOrNull()
            if (pid == null || pid != me) {
                if (pid != null) found.getOrPut(pid) { mutableListOf() } += f.name
                f.delete()
            }
        }
        leftoversByPid = found
        found.forEach { (pid, steps) ->
            val reason = exitReason(app, pid)
            if (reason != null) steps.forEach { step ->
                p.edit().putString("trip:$step", "$version|${System.currentTimeMillis()}|$reason").apply()
                Log.w(TAG, "$step was running when process $pid ended ($reason); skipping it on this version")
            }
        }
    }

    /** True if [step] crashed the app on this version. */
    fun isTripped(step: String): Boolean = trip(step) != null

    fun trip(step: String): Trip? {
        val raw = prefs?.getString("trip:$step", null) ?: return null
        val (v, at, reason) = raw.split('|', limit = 3).let { Triple(it.getOrNull(0)?.toLongOrNull(), it.getOrNull(1)?.toLongOrNull(), it.getOrNull(2)) }
        if (v != version) return null // an older version tripped it; this version gets a fresh try
        return Trip(step, v, at ?: 0L, reason.orEmpty())
    }

    fun clearTrip(step: String) { prefs?.edit()?.remove("trip:$step")?.apply() }

    /**
     * Runs [block] with a crash marker for [step]. Inline so the block may suspend.
     * A Java exception from [block] propagates as usual (and removes the marker).
     */
    inline fun <T> guard(step: String, crumb: Boolean = true, block: () -> T): T {
        enter(step, crumb)
        var ok = false
        try {
            return block().also { ok = true }
        } finally {
            exit(step, crumb, ok)
        }
    }

    @PublishedApi internal fun enter(step: String, crumb: Boolean) {
        if (crumb) CrashLog.breadcrumb("▶ $step")
        val n = active.getOrPut(step) { AtomicInteger() }
        if (n.incrementAndGet() == 1) runCatching {
            dir?.let { File(it, step).writeText("${Process.myPid()}|$version|${System.currentTimeMillis()}|${Thread.currentThread().name}") }
        }
    }

    @PublishedApi internal fun exit(step: String, crumb: Boolean, ok: Boolean) {
        if (crumb) CrashLog.breadcrumb(if (ok) "✓ $step" else "✗ $step (exception)")
        val n = active[step] ?: return
        if (n.decrementAndGet() <= 0) runCatching { dir?.let { File(it, step).delete() } }
    }

    /** Why [pid] ended, if it crashed; null for a normal death (user, low memory, update...). */
    private fun exitReason(context: Context, pid: Int): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "process died (Android 10, reason unknown)"
        val am = context.getSystemService(ActivityManager::class.java) ?: return null
        val info = runCatching { am.getHistoricalProcessExitReasons(context.packageName, pid, 1) }.getOrNull()?.firstOrNull()
            ?: return null
        return when {
            isNativeCrash(info) -> "native crash, signal ${info.status}"
            info.reason == ApplicationExitInfo.REASON_ANR -> "not responding (ANR)"
            else -> null
        }
    }

    /**
     * Android records a native crash as REASON_CRASH_NATIVE when debuggerd reports it, but on some
     * devices (and the emulator) the same SIGABRT shows up as REASON_SIGNALED with status 6.
     * SIGKILL/SIGTERM are ordinary kills (low memory, force stop), not crashes.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun isNativeCrash(info: ApplicationExitInfo): Boolean =
        info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
            (info.reason == ApplicationExitInfo.REASON_SIGNALED && info.status in CRASH_SIGNALS)

    // SIGILL, SIGTRAP, SIGABRT, SIGBUS, SIGFPE, SIGSEGV, SIGSYS
    private val CRASH_SIGNALS = setOf(4, 5, 6, 7, 8, 11, 31)
}
