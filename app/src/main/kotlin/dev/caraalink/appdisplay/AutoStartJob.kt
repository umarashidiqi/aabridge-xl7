package dev.caraalink.appdisplay

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings

/**
 * Starts the car apps' shell service again after the phone restarted, with no tap: once the phone is on
 * Wi-Fi, AA Bridge turns Wireless debugging on (WRITE_SECURE_SETTINGS, granted by the service itself the
 * last time it ran), starts the service over it as "Start the service" does, and puts Wireless debugging
 * back the way it was. Scheduled at boot, when the service goes away, and while the app finds it stopped.
 */
class AutoStartJob : JobService() {

    enum class Decision { SKIP, WAIT, START }

    override fun onStartJob(params: JobParameters): Boolean {
        val ctx = applicationContext
        val decision = decide(
            featureOn = AppSettings.carAppsOn(ctx),
            running = AppDisplayClient.service != null,
            paired = AppDisplayClient.paired(ctx),
            canWriteSettings = AppDisplayClient.canAutoStart(ctx),
            onWifi = AppDisplayClient.onWifi(ctx),
        )
        if (decision == Decision.SKIP) return false
        if (decision == Decision.WAIT) {
            jobFinished(params, true)
            return true
        }
        val log = DiagnosticLogger(ctx, "app-display")
        Thread({
            val before = Settings.Global.getInt(ctx.contentResolver, ADB_WIFI, 0)
            var ok = false
            try {
                if (before != 1) Settings.Global.putInt(ctx.contentResolver, ADB_WIFI, 1)
                // adbd needs a moment to come up and announce itself before it can be reached.
                Thread.sleep(if (before == 1) 0 else ADBD_SETTLE_MS)
                // The driver may have tapped "Start the service" meanwhile.
                if (AppDisplayClient.service == null) AppDisplayClient.start(ctx)
                val until = SystemClock.elapsedRealtime() + WAIT_MS
                while (SystemClock.elapsedRealtime() < until) {
                    if (AppDisplayClient.service != null) break
                    Thread.sleep(500)
                }
                ok = AppDisplayClient.service != null
            } catch (e: Exception) {
                log.log("auto-start failed: $e")
            } finally {
                // Never leave Wireless debugging on behind the driver's back.
                if (before != 1) runCatching { Settings.Global.putInt(ctx.contentResolver, ADB_WIFI, before) }
            }
            log.log("auto-start after restart: ${if (ok) "service running" else "not yet, will try again"}")
            jobFinished(params, !ok)
        }, "auto-start").apply { isDaemon = true }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val JOB_ID = 4209
        private const val ADB_WIFI = "adb_wifi_enabled"
        private const val ADBD_SETTLE_MS = 3_000L
        private const val WAIT_MS = 25_000L

        /** Whether to start the service now, wait for another try, or leave it. Pure, for the tests. */
        internal fun decide(featureOn: Boolean, running: Boolean, paired: Boolean, canWriteSettings: Boolean, onWifi: Boolean): Decision = when {
            !featureOn || running || !paired || !canWriteSettings -> Decision.SKIP
            !onWifi -> Decision.WAIT
            else -> Decision.START
        }

        /** Once the phone is on an unmetered (Wi-Fi) network; kept across restarts. Repeated calls keep one job. */
        fun schedule(context: Context) {
            if (!AppSettings.carAppsOn(context) || !AppDisplayClient.canAutoStart(context)) return
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, AutoStartJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setPersisted(true)
                .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build()
            runCatching { scheduler.schedule(job) }
        }
    }
}
