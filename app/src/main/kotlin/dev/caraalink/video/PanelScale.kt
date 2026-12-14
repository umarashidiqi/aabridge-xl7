package dev.caraalink.video

import kotlin.math.roundToInt

/**
 * How big the side panel draws at a given width, from panel-v2-spec.md §3: one column up to 600 dp
 * (back to one below 580, so a finger resting near the edge does not flip it), two columns beyond,
 * and a size factor rounded to 0.05 so a slow divider drag steps smoothly instead of every pixel.
 */
object PanelScale {

    data class Fit(val scale: Float, val twoCol: Boolean)

    /** The smallest scale; the panel squeezes parts away below it rather than shrinking further. */
    const val MIN = 0.85f

    /** [wDp] x [hDp] is the panel; [wasTwoCol] the layout it has now. */
    fun compute(wDp: Float, hDp: Float, wasTwoCol: Boolean): Fit {
        val twoCol = if (wasTwoCol) wDp >= 580f else wDp >= 600f
        // 28 is the panel's side padding, 12 the gap between the columns.
        val colW = if (twoCol) (wDp - 28f - 12f) / 2f else wDp
        val ref = if (twoCol) 300f else 330f
        // One column grows only as far as the height lets everything still fit.
        val heightCap = if (twoCol) 1.35f else (hDp / 540f) * 1.15f
        val raw = (colW / ref).coerceIn(MIN, minOf(1.35f, heightCap).coerceAtLeast(MIN))
        return Fit((raw * 20f).roundToInt() / 20f, twoCol)
    }
}

/** The panel's short number formats. Pure, so they are unit tested. */
object PanelFormat {

    /** This drive's time: minutes ("24") under an hour, then "1:05"; never seconds. */
    fun duration(minutes: Long): String =
        if (minutes < 60) minutes.toString() else "%d:%02d".format(minutes / 60, minutes % 60)

    /** Time to the next prayer: "7j 22m", or "22m" under an hour ([hour] is the local "j"/"h"). */
    fun left(minutes: Int, hour: String = "j"): String =
        if (minutes >= 60) "${minutes / 60}$hour ${minutes % 60}m" else "${minutes}m"
}
