package com.altercall.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local-only crash diagnostics (the app has no INTERNET permission, so nothing is sent anywhere).
 *
 * 1. An uncaught-exception handler writes the Java stack trace to app-private storage, then hands
 *    the crash to the previous handler, so Android still shows its normal "keeps stopping" dialog.
 * 2. On the next launch, [consume] returns that trace once. On Android 11+ it also reports a native
 *    crash, ANR or low-memory kill from ApplicationExitInfo, which a Java handler never sees.
 *
 * The user decides what to do with it: the dialog only offers "Copy details".
 */
object CrashLog {
    private const val FILE = "crash/last_crash.txt"
    private const val PREFS = "crash_log"
    private const val SEEN_EXIT = "seen_exit_ts"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** The last crash report, or null. Each report is returned once. */
    fun consume(context: Context): String? {
        val file = File(context.noBackupFilesDir, FILE)
        val java = file.takeIf { it.isFile }?.let { f -> runCatching { f.readText() }.getOrNull().also { f.delete() } }
        val exit = lastAbnormalExit(context)
        return listOfNotNull(java, exit).takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        val sw = StringWriter()
        PrintWriter(sw).use { pw ->
            pw.println(header(context))
            pw.println("Thread: ${thread.name}")
            error.printStackTrace(pw)
        }
        val file = File(context.noBackupFilesDir, FILE)
        file.parentFile?.mkdirs()
        file.writeText(sw.toString().take(MAX_CHARS))
    }

    private fun lastAbnormalExit(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val am = context.getSystemService(ActivityManager::class.java) ?: return null
        val info = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 1) }.getOrNull()?.firstOrNull() ?: return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(SEEN_EXIT, 0L) >= info.timestamp) return null
        prefs.edit().putLong(SEEN_EXIT, info.timestamp).apply()
        val reason = when (info.reason) {
            ApplicationExitInfo.REASON_CRASH -> return null // the Java trace above already covers it
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
            ApplicationExitInfo.REASON_ANR -> "app not responding (ANR)"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "killed by the system for low memory"
            else -> return null
        }
        val trace = if (info.reason == ApplicationExitInfo.REASON_ANR) {
            runCatching { info.traceInputStream?.bufferedReader()?.use { it.readText() } }.getOrNull()?.take(MAX_CHARS)
        } else null
        return buildString {
            appendLine(header(context))
            appendLine("Previous run ended: $reason at ${STAMP.format(Date(info.timestamp))}")
            appendLine("Status ${info.status} · ${info.description.orEmpty()}")
            appendLine("Memory: PSS ${info.pss / 1024} MB, RSS ${info.rss / 1024} MB")
            if (trace != null) append(trace)
        }
    }

    private fun header(context: Context): String {
        val pi = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        return "Callion ${pi?.versionName} (${pi?.longVersionCode}) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
            "${Build.MANUFACTURER} ${Build.MODEL} · ${STAMP.format(Date())}"
    }

    private const val MAX_CHARS = 12_000
    private val STAMP get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
}
