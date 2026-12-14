package dev.caraalink.car

import android.content.Context
import androidx.preference.PreferenceManager
import java.util.Calendar

/**
 * Car upkeep the trip book reminds about: an oil change and a regular service, each every so many
 * kilometres or months, whichever comes first, and the yearly STNK tax on its date. Nothing is due
 * until the driver records the last one, since AA Bridge cannot know the car's history.
 */
object ServiceBook {

    enum class Kind(val key: String, val defaultKm: Int, val defaultMonths: Int) {
        OIL("oil", 5_000, 6),
        SERVICE("service", 10_000, 12),
        STNK("stnk", 0, 12),
    }

    /** How long until [kind] is due; null fields are not tracked, [set] false until recorded once. */
    data class Status(val kind: Kind, val set: Boolean, val kmLeft: Int?, val daysLeft: Int?) {
        /** Close enough to remind: a few hundred km or a week, or two weeks for the STNK. */
        val due: Boolean get() {
            val days = if (kind == Kind.STNK) STNK_REMIND_DAYS else REMIND_DAYS
            return set && ((kmLeft != null && kmLeft <= REMIND_KM) || (daysLeft != null && daysLeft <= days))
        }
    }

    const val REMIND_KM = 300
    const val REMIND_DAYS = 7
    /** The STNK tax is announced two weeks ahead, time enough to pay it. */
    const val STNK_REMIND_DAYS = 14
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun everyKm(context: Context, kind: Kind): Int = prefs(context).getInt("svc_${kind.key}_every_km", kind.defaultKm)
    fun everyMonths(context: Context, kind: Kind): Int = prefs(context).getInt("svc_${kind.key}_every_months", kind.defaultMonths)
    fun setEvery(context: Context, kind: Kind, km: Int, months: Int) =
        prefs(context).edit().putInt("svc_${kind.key}_every_km", km).putInt("svc_${kind.key}_every_months", months).apply()

    /** The oil was changed (or the car serviced) today, at the kilometres counted so far. */
    fun markDone(context: Context, kind: Kind, nowMs: Long) {
        val edit = prefs(context).edit().remove("svc_${kind.key}_said_day")
        if (kind == Kind.STNK) {
            // Paid: the next one is a year after the date it was due, not after today.
            val due = prefs(context).getLong("svc_stnk_due_ms", 0L).takeIf { it > 0 } ?: nowMs
            edit.putLong("svc_stnk_due_ms", addMonths(due, 12))
        } else {
            edit.putLong("svc_${kind.key}_m", TripLog.odometerMeters(context)).putLong("svc_${kind.key}_ms", nowMs)
        }
        edit.apply()
    }

    /** The date on the STNK the tax is next due. */
    fun setStnkDue(context: Context, dueMs: Long) =
        prefs(context).edit().putLong("svc_stnk_due_ms", dueMs).remove("svc_stnk_said_day").apply()

    fun stnkDueMs(context: Context): Long? = prefs(context).getLong("svc_stnk_due_ms", 0L).takeIf { it > 0 }

    fun status(context: Context, kind: Kind, nowMs: Long): Status {
        val p = prefs(context)
        if (kind == Kind.STNK) return stnkStatus(stnkDueMs(context), nowMs)
        val lastMs = p.getLong("svc_${kind.key}_ms", 0L)
        return status(kind, lastMs.takeIf { it > 0 }, p.getLong("svc_${kind.key}_m", 0L), everyKm(context, kind), everyMonths(context, kind), TripLog.odometerMeters(context), nowMs)
    }

    fun status(kind: Kind, lastMs: Long?, lastOdoM: Long, everyKm: Int, everyMonths: Int, odoM: Long, nowMs: Long): Status {
        if (lastMs == null) return Status(kind, set = false, kmLeft = null, daysLeft = null)
        val kmLeft = everyKm.takeIf { it > 0 }?.let { (it - (odoM - lastOdoM) / 1000).toInt() }
        val daysLeft = everyMonths.takeIf { it > 0 }?.let { daysUntil(addMonths(lastMs, it), nowMs) }
        return Status(kind, set = true, kmLeft = kmLeft, daysLeft = daysLeft)
    }

    fun stnkStatus(dueMs: Long?, nowMs: Long): Status {
        if (dueMs == null) return Status(Kind.STNK, set = false, kmLeft = null, daysLeft = null)
        return Status(Kind.STNK, set = true, kmLeft = null, daysLeft = daysUntil(dueMs, nowMs))
    }

    /** Says each due item at most once a day; returns those to say now. */
    fun toAnnounce(context: Context, nowMs: Long): List<Status> {
        val today = (nowMs / DAY_MS).toInt()
        val p = prefs(context)
        val due = Kind.entries.map { status(context, it, nowMs) }.filter { it.due && p.getInt("svc_${it.kind.key}_said_day", -1) != today }
        if (due.isNotEmpty()) p.edit().apply { due.forEach { putInt("svc_${it.kind.key}_said_day", today) } }.apply()
        return due
    }

    /** Whole days from [nowMs] until [thenMs], negative once past; a part day counts as one. */
    fun daysUntil(thenMs: Long, nowMs: Long): Int {
        val diff = thenMs - nowMs
        return if (diff >= 0) ((diff + DAY_MS - 1) / DAY_MS).toInt() else -((-diff) / DAY_MS).toInt()
    }

    fun addMonths(ms: Long, months: Int): Long =
        Calendar.getInstance().apply { timeInMillis = ms; add(Calendar.MONTH, months) }.timeInMillis
}
