package com.altercall.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalContext

/**
 * FLAG_SECURE while the composable is on screen: blocks screenshots, screen recording,
 * casting and the recents thumbnail. Ref-counted so nested secure screens don't clear the
 * flag early when an inner one leaves composition.
 */
object SecureWindow {
    private val counts = HashMap<Activity, Int>()

    fun acquire(activity: Activity) = synchronized(counts) {
        val n = (counts[activity] ?: 0) + 1
        counts[activity] = n
        if (n == 1) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun release(activity: Activity) = synchronized(counts) {
        val n = (counts[activity] ?: 1) - 1
        if (n <= 0) {
            counts.remove(activity)
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else counts[activity] = n
    }
}

@Composable
fun SecureScreen() {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity) {
        SecureWindow.acquire(activity)
        onDispose { SecureWindow.release(activity) }
    }
}

/** Modifier form: `Modifier.secureScreen()` on the root of a sensitive screen. */
fun Modifier.secureScreen(): Modifier = composed {
    SecureScreen()
    this
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
