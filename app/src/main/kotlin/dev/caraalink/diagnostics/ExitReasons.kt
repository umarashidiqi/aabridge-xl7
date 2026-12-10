package dev.caraalink.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Why Android ended this app's last processes, written into the new log at startup. A driver's log
 * showed sessions stopping mid-stream with no error and the app back three seconds later -- a kill
 * from outside, most likely the phone's battery saver with the screen off -- but nothing in the log
 * could say who did it. Android keeps that answer (Android 11 and up); this puts it in the log.
 */
object ExitReasons {

    /** Logs the last few exits, newest first. Nothing on Android 10, which keeps no such record. */
    fun logPrevious(context: Context, log: (String) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val exits = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS) }.getOrNull() ?: return
        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
        exits.forEach { e ->
            log(
                "previous exit ${time.format(Date(e.timestamp))}: ${reasonName(e.reason)} " +
                    "importance=${e.importance} pss=${e.pss / 1024}MB status=${e.status}" +
                    (e.description?.let { " -- $it" } ?: ""),
            )
        }
    }

    /** [ApplicationExitInfo]'s reason code as its name, so the log reads without a lookup table. */
    fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        // Added in Android 13 and 14: the cached-app freezer, a disabled or force-stopped package, an update.
        14 -> "FREEZER"
        15 -> "PACKAGE_STATE_CHANGE"
        16 -> "PACKAGE_UPDATED"
        else -> "UNKNOWN($reason)"
    }

    private const val MAX_EXITS = 3
}
