package dev.caraalink.aa

/**
 * How Android Auto looks on the car, as far as a head unit decides it: the UI size (through the
 * density it declares) and day or night (through its night-mode sensor). Pure, so it is tested.
 */
object AaLook {

    enum class UiSize(val key: String) { SMALL("small"), NORMAL("normal"), LARGE("large"), XLARGE("xlarge") }
    enum class Theme(val key: String) { SUN("sun"), PHONE("phone"), DAY("day"), NIGHT("night") }

    /**
     * Density multipliers. Live testing on a car found a *higher* declared density makes AA's UI
     * *smaller*, so the larger sizes declare less. One table, so a car test can flip it.
     */
    private val sizeFactor = mapOf(
        UiSize.SMALL to 1.2f,
        UiSize.NORMAL to 1.0f,
        UiSize.LARGE to 0.85f,
        UiSize.XLARGE to 0.72f,
    )

    /** The density that fits a [width]x[height] video, the same formula CarDisplay uses. */
    fun baseDpi(width: Int, height: Int): Int = (minOf(width, height) / 720f * 213).toInt()

    fun uiSizeDpi(base: Int, size: UiSize): Int = (base * sizeFactor.getValue(size)).toInt().coerceIn(120, 320)

    /** Null means nothing is known, so nothing is sent and AA keeps its own default. */
    fun nightFor(theme: Theme, sunNight: Boolean?, phoneNight: Boolean): Boolean? = when (theme) {
        Theme.SUN -> sunNight
        Theme.PHONE -> phoneNight
        Theme.DAY -> false
        Theme.NIGHT -> true
    }

    fun uiSize(key: String?): UiSize = UiSize.entries.firstOrNull { it.key == key } ?: UiSize.NORMAL
    fun theme(key: String?): Theme = Theme.entries.firstOrNull { it.key == key } ?: Theme.SUN

    /** Software colour correction for a washed-out or tinted car panel, LIVI-style. */
    data class Color(
        /** -50..50, added to every channel. */
        val brightness: Int = 0,
        /** 50..150 percent, around mid-grey. */
        val contrast: Int = 100,
        /** 50..150 percent per channel. */
        val red: Int = 100,
        val green: Int = 100,
        val blue: Int = 100,
    ) {
        val isNeutral get() = this == Color()
    }

    /**
     * The 4x5 [android.graphics.ColorMatrix] for [c]: contrast around mid-grey plus brightness,
     * then each channel's gain. Null when neutral, so an untouched panel costs nothing.
     */
    fun colorMatrix(c: Color): FloatArray? {
        if (c.isNeutral) return null
        val k = c.contrast / 100f
        val offset = 128f * (1 - k) + c.brightness * 2.55f
        val m = FloatArray(20)
        listOf(c.red, c.green, c.blue).forEachIndexed { row, gainPct ->
            val g = gainPct / 100f
            m[row * 5 + row] = k * g
            m[row * 5 + 4] = offset * g
        }
        m[18] = 1f // alpha untouched
        return m
    }

    const val NAME_MAX = 24
    fun cleanName(raw: String?, fallback: String): String = raw?.trim()?.take(NAME_MAX)?.ifBlank { null } ?: fallback
}
