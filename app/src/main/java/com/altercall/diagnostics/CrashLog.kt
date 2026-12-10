package com.altercall.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Local-only crash diagnostics (the app has no INTERNET permission, so nothing is sent anywhere).
 *
 * 1. Breadcrumbs: [breadcrumb] records start-up and native steps ("▶ tts.kokoro", "✓ litert"...)
 *    in a small per-process trail file, so a report says what the app was doing when it died.
 * 2. An uncaught-exception handler writes the Java stack trace plus the trail to app-private
 *    storage, then hands the crash to the previous handler (Android's normal dialog still shows).
 * 3. On the next launch, [consume] returns that report once. On Android 11+ it also reports a
 *    native crash, ANR or low-memory kill from ApplicationExitInfo, which a Java handler never sees.
 *    For a native crash on Android 12+ it adds the tombstone's signal, abort message and backtrace,
 *    the previous process's trail, and the [NativeGuard] step that was running.
 *
 * The user decides what to do with it: the dialog only offers "Copy details".
 */
object CrashLog {
    private const val FILE = "crash/last_crash.txt"
    private const val TRAIL_DIR = "crash/trails"
    private const val PREFS = "crash_log"
    private const val SEEN_EXIT = "seen_exit_ts"
    private const val MAX_CRUMBS = 60
    private const val KEEP_TRAILS = 4

    private val crumbs = ArrayDeque<String>()
    @Volatile private var trailFile: File? = null

    fun install(context: Context) {
        val app = context.applicationContext
        runCatching { startTrail(app) }
        runCatching { NativeGuard.init(app) }
        breadcrumb("process start (pid ${Process.myPid()})")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Records one step. Cheap (a few hundred bytes rewritten), safe from any thread, never throws. */
    fun breadcrumb(step: String) {
        val line = "${TIME.format(Date())} [${Thread.currentThread().name}] $step"
        val snapshot = synchronized(crumbs) {
            crumbs.addLast(line)
            while (crumbs.size > MAX_CRUMBS) crumbs.removeFirst()
            crumbs.joinToString("\n")
        }
        trailFile?.let { f -> runCatching { f.writeText(snapshot) } }
    }

    /** The last crash report, or null. Each report is returned once. */
    fun consume(context: Context): String? {
        val file = File(context.noBackupFilesDir, FILE)
        val java = file.takeIf { it.isFile }?.let { f -> runCatching { f.readText() }.getOrNull().also { f.delete() } }
        val exit = runCatching { lastAbnormalExit(context) }.getOrNull()
        return listOfNotNull(java, exit).takeIf { it.isNotEmpty() }?.joinToString("\n\n")?.take(MAX_CHARS)
    }

    private fun startTrail(context: Context) {
        val dir = File(context.noBackupFilesDir, TRAIL_DIR).apply { mkdirs() }
        dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP_TRAILS - 1).forEach { it.delete() }
        trailFile = File(dir, "${Process.myPid()}.txt")
    }

    private fun trailOf(context: Context, pid: Int): String? =
        File(context.noBackupFilesDir, "$TRAIL_DIR/$pid.txt").takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        val sw = StringWriter()
        PrintWriter(sw).use { pw ->
            pw.println(header(context))
            pw.println("Thread: ${thread.name}")
            error.printStackTrace(pw)
            pw.println()
            pw.println("Steps before the crash:")
            pw.println(synchronized(crumbs) { crumbs.joinToString("\n") })
        }
        val file = File(context.noBackupFilesDir, FILE)
        file.parentFile?.mkdirs()
        file.writeText(sw.toString().take(MAX_CHARS))
    }

    private fun lastAbnormalExit(context: Context): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) lastAbnormalExitApi30(context) else null

    @RequiresApi(Build.VERSION_CODES.R)
    private fun lastAbnormalExitApi30(context: Context): String? {
        val am = context.getSystemService(ActivityManager::class.java) ?: return null
        // Newest first. Look past the latest few exits: after a crash, a restarted process may have
        // been ended normally (app update, swipe-away) before the user opens the app again.
        val exits = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 8) }.getOrNull().orEmpty()
        if (exits.isEmpty()) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = prefs.getLong(SEEN_EXIT, 0L)
        prefs.edit().putLong(SEEN_EXIT, maxOf(seen, exits.maxOf { it.timestamp })).apply()
        fun reasonOf(i: ApplicationExitInfo): String? = when {
            i.reason == ApplicationExitInfo.REASON_CRASH -> null // the Java trace above already covers it
            NativeGuard.isNativeCrash(i) -> "native crash"
            i.reason == ApplicationExitInfo.REASON_ANR -> "app not responding (ANR)"
            i.reason == ApplicationExitInfo.REASON_LOW_MEMORY -> "killed by the system for low memory"
            else -> null
        }
        val info = exits.firstOrNull { it.timestamp > seen && reasonOf(it) != null } ?: return null
        val reason = reasonOf(info) ?: return null
        val trace = runCatching {
            when {
                info.reason == ApplicationExitInfo.REASON_ANR ->
                    info.traceInputStream?.bufferedReader()?.use { it.readText() }
                NativeGuard.isNativeCrash(info) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                    info.traceInputStream?.use { it.readBytes() }?.let(TombstoneSummary::summarize)
                else -> null
            }
        }.getOrNull()
        val nativeStep = NativeGuard.leftoversByPid[info.pid]?.joinToString(", ")
        val trail = trailOf(context, info.pid)
        return buildString {
            appendLine(header(context))
            appendLine("Previous run ended: $reason at ${STAMP.format(Date(info.timestamp))}")
            appendLine("Status ${info.status} · ${info.description.orEmpty()} · pid ${info.pid}")
            appendLine("Memory: PSS ${info.pss / 1024} MB, RSS ${info.rss / 1024} MB")
            if (nativeStep != null) appendLine("Native step running: $nativeStep (turned off on this version, the app falls back)")
            if (trace != null) { appendLine(); appendLine(trace.take(MAX_CHARS / 2)) }
            if (trail != null) { appendLine(); appendLine("Steps before the crash:"); appendLine(trail.takeLast(MAX_CHARS / 3)) }
        }.trimEnd()
    }

    private fun header(context: Context): String {
        val pi = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        return "Callion ${pi?.versionName} (${pi?.longVersionCode}) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
            "${Build.MANUFACTURER} ${Build.MODEL} · ${STAMP.format(Date())}"
    }

    private const val MAX_CHARS = 12_000
    private val STAMP get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val TIME get() = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
}
