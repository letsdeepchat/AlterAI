package com.altercall.diagnostics

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NativeGuardTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dir get() = File(ctx.noBackupFilesDir, "native-guard")
    private val deadPid = 4242

    @Before fun clean() {
        dir.deleteRecursively()
        ctx.getSharedPreferences("native_guard", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("crash_log", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun leaveMarker(step: String, pid: Int = deadPid) {
        dir.mkdirs(); File(dir, step).writeText("$pid|1|0|sherpa-tts")
    }

    private fun exit(reason: Int, status: Int = 6, trace: ByteArray? = null, pid: Int = deadPid, at: Long = System.currentTimeMillis()) {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val b = ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
            .setPid(pid).setReason(reason).setStatus(status).setTimestamp(at)
            .setProcessName(ctx.packageName).setDescription("crash")
        if (trace != null) b.setTraceInputStream(trace.inputStream())
        shadowOf(am).addApplicationExitInfo(b.build())
    }

    @Test fun `a step that was running during a native crash is tripped and skipped next launch`() {
        leaveMarker("tts.kokoro")
        exit(ApplicationExitInfo.REASON_CRASH_NATIVE)
        NativeGuard.init(ctx)
        assertTrue(NativeGuard.isTripped("tts.kokoro"))
        assertFalse(NativeGuard.isTripped("tts.piper"))
        assertEquals(listOf("tts.kokoro"), NativeGuard.leftoversByPid[deadPid])
        assertFalse("marker consumed", File(dir, "tts.kokoro").exists())
    }

    @Test fun `a SIGABRT recorded as SIGNALED (status 6) also counts as a native crash`() {
        leaveMarker("tts.kokoro")
        exit(ApplicationExitInfo.REASON_SIGNALED, status = 6)
        NativeGuard.init(ctx)
        assertTrue(NativeGuard.isTripped("tts.kokoro"))
    }

    @Test fun `a SIGKILL (low memory killer, force stop) does not trip it`() {
        leaveMarker("tts.kokoro")
        exit(ApplicationExitInfo.REASON_SIGNALED, status = 9)
        NativeGuard.init(ctx)
        assertFalse(NativeGuard.isTripped("tts.kokoro"))
    }

    @Test fun `a swipe-away or low-memory kill during the step does not trip it`() {
        leaveMarker("tts.kokoro")
        exit(ApplicationExitInfo.REASON_USER_REQUESTED, status = 0)
        NativeGuard.init(ctx)
        assertFalse(NativeGuard.isTripped("tts.kokoro"))
    }

    @Test fun `a trip from another app version is ignored, and clearTrip re-enables`() {
        ctx.getSharedPreferences("native_guard", Context.MODE_PRIVATE).edit().putString("trip:litert", "999|0|native crash").commit()
        NativeGuard.init(ctx)
        assertFalse(NativeGuard.isTripped("litert"))
        leaveMarker("litert"); exit(ApplicationExitInfo.REASON_CRASH_NATIVE)
        NativeGuard.init(ctx)
        assertTrue(NativeGuard.isTripped("litert"))
        NativeGuard.clearTrip("litert")
        assertFalse(NativeGuard.isTripped("litert"))
    }

    @Test fun `guard leaves no marker after success or a Java exception`() {
        NativeGuard.init(ctx)
        assertEquals(7, NativeGuard.guard("sqlcipher") { assertTrue(File(dir, "sqlcipher").exists()); 7 })
        assertFalse(File(dir, "sqlcipher").exists())
        runCatching { NativeGuard.guard("sqlcipher") { error("boom") } }
        assertFalse(File(dir, "sqlcipher").exists())
    }

    @Test fun `crash report names the native step and includes the tombstone summary`() {
        leaveMarker("tts.kokoro")
        exit(ApplicationExitInfo.REASON_CRASH_NATIVE, trace = sampleTombstone())
        CrashLog.install(ctx)
        val report = CrashLog.consume(ctx)
        assertNotNull(report)
        assertTrue(report, report!!.contains("Previous run ended: native crash"))
        assertTrue(report, report.contains("Native step running: tts.kokoro"))
        assertTrue(report, report.contains("Abort message: No pending exception expected"))
        assertTrue(report, report.contains("Thread: sherpa-tts"))
    }

    @Test fun `crash report still finds the crash when a normal exit came after it`() {
        val now = System.currentTimeMillis()
        exit(ApplicationExitInfo.REASON_SIGNALED, status = 6, at = now - 60_000)
        exit(ApplicationExitInfo.REASON_PACKAGE_UPDATED, status = 0, pid = 5151, at = now)
        CrashLog.install(ctx)
        val report = CrashLog.consume(ctx)
        assertNotNull(report)
        assertTrue(report, report!!.contains("Previous run ended: native crash"))
        assertTrue(report, report.contains("pid $deadPid"))
        assertEquals("shown once", null, CrashLog.consume(ctx))
    }
}
