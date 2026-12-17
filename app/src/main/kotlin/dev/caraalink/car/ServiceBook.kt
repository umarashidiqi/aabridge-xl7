package dev.caraalink.car

import android.content.Context
import androidx.preference.PreferenceManager
import dev.caraalink.R
import java.util.Calendar

/**
 * Car upkeep the Status tab shows and reminds about. Parts (oil, service, tyres, battery) come due
 * every so many kilometres or months, whichever is first; papers (STNK tax, the five-yearly STNK,
 * insurance, the driving licence) on the date written on them. Nothing is due until the driver
 * records the last one, since AA Bridge cannot know the car's history.
 */
object ServiceBook {

    /**
     * [dated] kinds have a due date and renew every [defaultMonths]; the others count from the last
     * time they were done. 0 km means kilometres are not tracked. [remindDays] is how early to remind.
     */
    enum class Kind(val key: String, val defaultKm: Int, val defaultMonths: Int, val dated: Boolean = false, val remindDays: Int = 7) {
        OIL("oil", 5_000, 6),
        SERVICE("service", 10_000, 12),
        TIRES("tires", 40_000, 36),
        BATTERY("battery", 0, 24),
        /** Two weeks ahead, time enough to pay the tax. */
        STNK("stnk", 0, 12, dated = true, remindDays = 14),
        /** The five-yearly STNK with new plates, a month ahead: it needs the car at the Samsat. */
        PLATE("plate", 0, 60, dated = true, remindDays = 30),
        INSURANCE("insurance", 0, 12, dated = true, remindDays = 30),
        SIM("sim", 0, 60, dated = true, remindDays = 30),
    }

    /** How long until [kind] is due; null fields are not tracked, [set] false until recorded once. */
    data class Status(val kind: Kind, val set: Boolean, val kmLeft: Int?, val daysLeft: Int?) {
        /** Close enough to remind: a few hundred km, or [Kind.remindDays]. */
        val due: Boolean get() =
            set && ((kmLeft != null && kmLeft <= REMIND_KM) || (daysLeft != null && daysLeft <= kind.remindDays))

        /** Past the date, or driven past the kilometres. */
        val late: Boolean get() = set && ((kmLeft != null && kmLeft < 0) || (daysLeft != null && daysLeft < 0))
    }

    const val REMIND_KM = 300
    const val REMIND_DAYS = 7
    /** The STNK tax is announced two weeks ahead, time enough to pay it. */
    const val STNK_REMIND_DAYS = 14
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /** The parts, then the papers, as the Status tab lists them. */
    val PARTS = Kind.entries.filter { !it.dated }
    val PAPERS = Kind.entries.filter { it.dated }

    fun nameRes(kind: Kind): Int = when (kind) {
        Kind.OIL -> R.string.service_oil
        Kind.SERVICE -> R.string.service_service
        Kind.TIRES -> R.string.service_tires
        Kind.BATTERY -> R.string.service_battery
        Kind.STNK -> R.string.service_stnk
        Kind.PLATE -> R.string.service_plate
        Kind.INSURANCE -> R.string.service_insurance
        Kind.SIM -> R.string.service_sim
    }

    /** The name in the car's narrow side panel. */
    fun shortNameRes(kind: Kind): Int = when (kind) {
        Kind.STNK -> R.string.panel_info_stnk
        Kind.PLATE -> R.string.panel_info_plate
        else -> nameRes(kind)
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun everyKm(context: Context, kind: Kind): Int = prefs(context).getInt("svc_${kind.key}_every_km", kind.defaultKm)
    fun everyMonths(context: Context, kind: Kind): Int = prefs(context).getInt("svc_${kind.key}_every_months", kind.defaultMonths)
    fun setEvery(context: Context, kind: Kind, km: Int, months: Int) =
        prefs(context).edit().putInt("svc_${kind.key}_every_km", km).putInt("svc_${kind.key}_every_months", months).apply()

    /**
     * A part was done at [atMs] (today, or a day the driver picked), at the kilometres counted so far.
     * A paper was renewed: the next one is due [Kind.defaultMonths] after the date it was due, not after today.
     */
    fun markDone(context: Context, kind: Kind, nowMs: Long, atMs: Long = nowMs) {
        val edit = prefs(context).edit().remove("svc_${kind.key}_said_day").remove("svc_${kind.key}_notified_day")
        if (kind.dated) {
            val due = dueMs(context, kind) ?: nowMs
            edit.putLong("svc_${kind.key}_due_ms", addMonths(due, kind.defaultMonths))
        } else {
            edit.putLong("svc_${kind.key}_m", TripLog.odometerMeters(context)).putLong("svc_${kind.key}_ms", atMs)
        }
        edit.apply()
    }

    /** The date written on the paper: the tax is due, or the insurance or licence runs out. */
    fun setDue(context: Context, kind: Kind, dueMs: Long) =
        prefs(context).edit().putLong("svc_${kind.key}_due_ms", dueMs)
            .remove("svc_${kind.key}_said_day").remove("svc_${kind.key}_notified_day").apply()

    fun dueMs(context: Context, kind: Kind): Long? = prefs(context).getLong("svc_${kind.key}_due_ms", 0L).takeIf { it > 0 }

    /** When a part was last done; null until recorded. */
    fun lastDoneMs(context: Context, kind: Kind): Long? = prefs(context).getLong("svc_${kind.key}_ms", 0L).takeIf { it > 0 }

    fun stnkDueMs(context: Context): Long? = dueMs(context, Kind.STNK)

    /** The kilometres counted when a part was last done; null until recorded. */
    fun lastDoneOdoM(context: Context, kind: Kind): Long? =
        lastDoneMs(context, kind)?.let { prefs(context).getLong("svc_${kind.key}_m", 0L) }

    /** When a part comes due next: the date, the odometer, either null when not tracked. */
    data class Next(val atMs: Long?, val atOdoM: Long?)

    fun next(lastMs: Long, lastOdoM: Long, everyKm: Int, everyMonths: Int): Next = Next(
        atMs = everyMonths.takeIf { it > 0 }?.let { addMonths(lastMs, it) },
        atOdoM = everyKm.takeIf { it > 0 }?.let { lastOdoM + it * 1000L },
    )

    /** Everything stored for [kind], so a quick "done" on the Status tab can be taken back. */
    fun snapshot(context: Context, kind: Kind): Map<String, Any?> =
        prefs(context).all.filterKeys { it.startsWith("svc_${kind.key}_") }

    fun restore(context: Context, kind: Kind, snapshot: Map<String, Any?>) {
        val p = prefs(context)
        val edit = p.edit()
        p.all.keys.filter { it.startsWith("svc_${kind.key}_") }.forEach { edit.remove(it) }
        snapshot.forEach { (k, v) ->
            when (v) {
                is Long -> edit.putLong(k, v)
                is Int -> edit.putInt(k, v)
                is Boolean -> edit.putBoolean(k, v)
                is Float -> edit.putFloat(k, v)
                is String -> edit.putString(k, v)
            }
        }
        edit.apply()
    }

    /** How many are late, soon, fine and not set yet: the Status tab's ring. */
    data class Counts(val late: Int, val soon: Int, val ok: Int, val unset: Int) {
        val attention: Int get() = late + soon
    }

    fun counts(statuses: Collection<Status>): Counts = Counts(
        late = statuses.count { it.late },
        soon = statuses.count { it.due && !it.late },
        ok = statuses.count { it.set && !it.due },
        unset = statuses.count { !it.set },
    )

    fun status(context: Context, kind: Kind, nowMs: Long): Status {
        val p = prefs(context)
        if (kind.dated) return datedStatus(kind, dueMs(context, kind), nowMs)
        return status(kind, lastDoneMs(context, kind), p.getLong("svc_${kind.key}_m", 0L), everyKm(context, kind), everyMonths(context, kind), TripLog.odometerMeters(context), nowMs)
    }

    /** A rough driving day, to weigh kilometres left against days left. */
    private const val KM_PER_DAY = 40

    /** About how many days until [s] is due: its days, or its kilometres at [KM_PER_DAY], whichever is nearer. */
    fun daysToGo(s: Status): Int =
        minOf(s.daysLeft ?: Int.MAX_VALUE, s.kmLeft?.let { Math.floorDiv(it, KM_PER_DAY) } ?: Int.MAX_VALUE)

    /** Late ones first, then the soonest; on a tie, papers before parts (a fine beats a worn part). */
    val URGENCY: Comparator<Status> = compareBy({ !it.late }, { daysToGo(it) }, { !it.kind.dated })

    /** Every kind that is due, most urgent first. */
    fun urgent(context: Context, nowMs: Long): List<Status> =
        Kind.entries.map { status(context, it, nowMs) }.filter { it.due }.sortedWith(URGENCY)

    /** How much of the interval is left, 1 just done to 0 due; the nearer of km and days. Null until set. */
    fun leftFraction(status: Status, everyKm: Int, everyMonths: Int): Float? {
        if (!status.set) return null
        val byKm = status.kmLeft?.takeIf { everyKm > 0 }?.let { it.toFloat() / everyKm }
        val byDays = status.daysLeft?.takeIf { everyMonths > 0 }?.let { it / (everyMonths * 30.44f) }
        return listOfNotNull(byKm, byDays).minOrNull()?.coerceIn(0f, 1f)
    }

    private val NOTIFY_DAYS = setOf(7, 1, 0)

    /**
     * Whether the phone notification should mention [s] today: the first day it is due, a week,
     * a day and the day before its date, then once a week until it is done. [lastDay] is the day
     * it was last notified (days since 1970), -1 never.
     */
    fun shouldNotify(s: Status, lastDay: Int, today: Int): Boolean {
        if (!s.due || lastDay == today) return false
        if (lastDay < 0) return true
        if (s.daysLeft != null && s.daysLeft in NOTIFY_DAYS) return true
        return today - lastDay >= 7
    }

    /** The due items to notify about now, marked as notified today. */
    fun toNotify(context: Context, nowMs: Long): List<Status> {
        val today = (nowMs / DAY_MS).toInt()
        val p = prefs(context)
        val due = urgent(context, nowMs).filter { shouldNotify(it, p.getInt("svc_${it.kind.key}_notified_day", -1), today) }
        if (due.isNotEmpty()) p.edit().apply { due.forEach { putInt("svc_${it.kind.key}_notified_day", today) } }.apply()
        return due
    }

    fun status(kind: Kind, lastMs: Long?, lastOdoM: Long, everyKm: Int, everyMonths: Int, odoM: Long, nowMs: Long): Status {
        if (lastMs == null) return Status(kind, set = false, kmLeft = null, daysLeft = null)
        val kmLeft = everyKm.takeIf { it > 0 }?.let { (it - (odoM - lastOdoM) / 1000).toInt() }
        val daysLeft = everyMonths.takeIf { it > 0 }?.let { daysUntil(addMonths(lastMs, it), nowMs) }
        return Status(kind, set = true, kmLeft = kmLeft, daysLeft = daysLeft)
    }

    fun datedStatus(kind: Kind, dueMs: Long?, nowMs: Long): Status {
        if (dueMs == null) return Status(kind, set = false, kmLeft = null, daysLeft = null)
        return Status(kind, set = true, kmLeft = null, daysLeft = daysUntil(dueMs, nowMs))
    }

    fun stnkStatus(dueMs: Long?, nowMs: Long): Status = datedStatus(Kind.STNK, dueMs, nowMs)

    /** Says each due item at most once a day; returns those to say now. */
    fun toAnnounce(context: Context, nowMs: Long): List<Status> {
        val today = (nowMs / DAY_MS).toInt()
        val p = prefs(context)
        val due = urgent(context, nowMs).filter { p.getInt("svc_${it.kind.key}_said_day", -1) != today }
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
