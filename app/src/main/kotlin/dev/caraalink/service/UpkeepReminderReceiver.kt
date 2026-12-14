package dev.caraalink.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.caraalink.MainActivity
import dev.caraalink.R
import dev.caraalink.car.ServiceBook
import dev.caraalink.settings.AppSettings
import java.util.Calendar

/**
 * Once a day, around nine in the morning, posts one notification for the upkeep coming due (oil,
 * service, tyres, battery, STNK, insurance, licence), so a reminder reaches the driver even on days
 * the car is not connected. [ServiceBook.shouldNotify] keeps it to a few days per item, not every day.
 * An inexact alarm: no exact-alarm permission, and the hour does not matter to the minute.
 */
class UpkeepReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (!AppSettings.setupComplete(context) || !AppSettings.upkeepNotify(context)) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val due = ServiceBook.toNotify(context, System.currentTimeMillis())
        if (due.isEmpty()) return

        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val lines = due.map { line(context, it) }
        val open = PendingIntent.getActivity(
            context, REQUEST_OPEN,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_STATUS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (lines.size == 1) lines[0]
        else context.resources.getQuantityString(R.plurals.upkeep_notify_more, lines.size - 1, lines[0], lines.size - 1)
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(context.getString(R.string.upkeep_notify_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n) }
    }

    companion object {
        private const val CHANNEL_ID = "reminders"
        private const val NOTIFICATION_ID = 43
        private const val REQUEST_OPEN = 43
        private const val HOUR = 9

        /** "Ganti oli · 200 km", "Pajak STNK tahunan · 7 hari lagi", "SIM pengemudi · lewat 3 hari". */
        fun line(context: Context, s: ServiceBook.Status): String =
            context.getString(ServiceBook.nameRes(s.kind)) + " · " + left(context, s)

        /** "Lewat 3 hari", "Sekarang", "Sisa 200 km", "7 hari lagi". */
        fun left(context: Context, s: ServiceBook.Status): String {
            val days = s.daysLeft
            val km = s.kmLeft
            return when {
                days != null && days < 0 -> context.getString(R.string.service_late_days, -days)
                (km != null && km <= 0) || days == 0 -> context.getString(R.string.service_now)
                km != null && km <= ServiceBook.REMIND_KM -> context.getString(R.string.service_left_km, km.toString())
                else -> context.resources.getQuantityString(R.plurals.service_days_left, days ?: 0, days ?: 0)
            }
        }

        /**
         * Arms the daily alarm; the same intent each time, so calling it again only moves it. Alarms
         * do not survive a reboot, and the app's process starting again (boot broadcast included)
         * calls this from the Application.
         */
        fun schedule(context: Context) {
            val alarm = context.getSystemService(AlarmManager::class.java) ?: return
            val pending = PendingIntent.getBroadcast(
                context, 0,
                Intent(context, UpkeepReminderReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val next = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, HOUR); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
            }.timeInMillis
            runCatching { alarm.setInexactRepeating(AlarmManager.RTC_WAKEUP, next, AlarmManager.INTERVAL_DAY, pending) }
        }
    }
}
