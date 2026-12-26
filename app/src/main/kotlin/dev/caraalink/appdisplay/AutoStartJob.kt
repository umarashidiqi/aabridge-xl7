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
 *
 * Putting Wireless debugging back off with USB debugging off stops adbd, and the service dies with it; its
 * death scheduled this job again, which turned Wireless debugging on again, every few minutes (2.1.1). So it
 * starts nothing that would die at once, and tries only [MAX_TRIES] times per boot.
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
            survives = AppDisplayClient.usbDebuggingOn(ctx) || Settings.Global.getInt(ctx.contentResolver, ADB_WIFI, 0) == 1,
            triesThisBoot = triesThisBoot(ctx),
        )
        if (decision == Decision.SKIP) return false
        if (decision == Decision.WAIT) {
            jobFinished(params, true)
            return true
        }
        val log = DiagnosticLogger(ctx, "app-display")
        countTry(ctx)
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
            jobFinished(params, !ok && triesThisBoot(ctx) < MAX_TRIES)
        }, "auto-start").apply { isDaemon = true }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val JOB_ID = 4209
        private const val ADB_WIFI = "adb_wifi_enabled"
        private const val ADBD_SETTLE_MS = 3_000L
        private const val WAIT_MS = 25_000L
        internal const val MAX_TRIES = 3
        private const val KEY_BOOT = "autostart_boot"
        private const val KEY_TRIES = "autostart_tries"

        /**
         * Whether to start the service now, wait for another try, or leave it. Pure, for the tests.
         * [survives]: USB debugging, or Wireless debugging left on by the driver, keeps adbd and the service alive
         * once this job puts Wireless debugging back.
         */
        internal fun decide(
            featureOn: Boolean, running: Boolean, paired: Boolean, canWriteSettings: Boolean, onWifi: Boolean,
            survives: Boolean, triesThisBoot: Int,
        ): Decision = when {
            !featureOn || running || !paired || !canWriteSettings || !survives || triesThisBoot >= MAX_TRIES -> Decision.SKIP
            !onWifi -> Decision.WAIT
            else -> Decision.START
        }

        private fun prefs(context: Context) = context.getSharedPreferences("app_display", Context.MODE_PRIVATE)

        private fun bootCount(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

        private fun triesThisBoot(context: Context): Int {
            val p = prefs(context)
            return if (p.getInt(KEY_BOOT, -2) == bootCount(context)) p.getInt(KEY_TRIES, 0) else 0
        }

        private fun countTry(context: Context) {
            prefs(context).edit().putInt(KEY_BOOT, bootCount(context)).putInt(KEY_TRIES, triesThisBoot(context) + 1).apply()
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
