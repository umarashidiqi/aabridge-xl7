package dev.caraalink.ui.theme

import androidx.compose.ui.graphics.Color
import dev.caraalink.R
import java.time.LocalDate

/** What a holiday hangs on Home: drawn in ui/Festive.kt. */
enum class Motif { LIGHTS, FIREWORKS, LANTERNS, FANOUS, KETUPAT, MOSQUE, BUNTING, FLOATING_LANTERNS, NIGHT, RAYS }

/**
 * A holiday or national day Home dresses up for. The status colours never change (green ready, amber
 * needs the driver); a holiday only adds [glow], ornaments in [motif] colours and a greeting.
 */
enum class Occasion(
    val greeting: Int,
    val tribute: Int,
    val motif: Motif,
    val glow: Color,
    val colors: List<Color>,
    /** For the widget, where Compose cannot draw. */
    val emoji: String,
) {
    CHRISTMAS(R.string.fest_christmas, R.string.fest_christmas_tribute, Motif.LIGHTS, Color(0xFF2A0F12),
        listOf(Color(0xFFEF4444), Color(0xFF22C55E), Color(0xFFFACC15), Color(0xFFF8FAFC)), "🎄"),
    NEW_YEAR(R.string.fest_new_year, R.string.fest_new_year_tribute, Motif.FIREWORKS, Color(0xFF1A1033),
        listOf(Color(0xFFFACC15), Color(0xFFF472B6), Color(0xFF60A5FA), Color(0xFF34D399)), "🎆"),
    IMLEK(R.string.fest_imlek, R.string.fest_imlek_tribute, Motif.LANTERNS, Color(0xFF2E0A0A),
        listOf(Color(0xFFDC2626), Color(0xFFFBBF24), Color(0xFFF9A8D4)), "🏮"),
    RAMADAN(R.string.fest_ramadan, R.string.fest_ramadan_tribute, Motif.FANOUS, Color(0xFF0A2420),
        listOf(Color(0xFFFBBF24), Color(0xFF2DD4BF), Color(0xFFFDE68A)), "🌙"),
    NYEPI(R.string.fest_nyepi, R.string.fest_nyepi_tribute, Motif.NIGHT, Color(0xFF070A14),
        listOf(Color(0xFFE2E8F0), Color(0xFF94A3B8)), "🕯️"),
    EID_FITR(R.string.fest_eid_fitr, R.string.fest_eid_fitr_tribute, Motif.KETUPAT, Color(0xFF0B2A16),
        listOf(Color(0xFF84CC16), Color(0xFFFACC15), Color(0xFF15803D)), "🌙"),
    EASTER(R.string.fest_easter, R.string.fest_easter_tribute, Motif.RAYS, Color(0xFF1F1A0A),
        listOf(Color(0xFFFEF3C7), Color(0xFFFDE68A), Color(0xFFF8FAFC)), "✝️"),
    ASCENSION(R.string.fest_ascension, R.string.fest_ascension_tribute, Motif.RAYS, Color(0xFF0F1A2A),
        listOf(Color(0xFFE0F2FE), Color(0xFFFDE68A), Color(0xFFF8FAFC)), "✨"),
    EID_ADHA(R.string.fest_eid_adha, R.string.fest_eid_adha_tribute, Motif.MOSQUE, Color(0xFF0A2420),
        listOf(Color(0xFFFBBF24), Color(0xFF2DD4BF)), "🕌"),
    VESAK(R.string.fest_vesak, R.string.fest_vesak_tribute, Motif.FLOATING_LANTERNS, Color(0xFF241A06),
        listOf(Color(0xFFFBBF24), Color(0xFFFDBA74), Color(0xFFFEF3C7)), "🪷"),
    INDEPENDENCE(R.string.fest_independence, R.string.fest_independence_tribute, Motif.BUNTING, Color(0xFF2A0A0C),
        listOf(Color(0xFFDC2626), Color(0xFFF8FAFC)), "🇮🇩");

    /** The number some greetings carry: the new year, the republic's age, the Saka year. */
    fun number(date: LocalDate): Int = when (this) {
        NEW_YEAR -> if (date.monthValue == 12) date.year + 1 else date.year
        INDEPENDENCE -> date.year - 1945
        NYEPI -> date.year - 78
        else -> date.year
    }
}

/**
 * When each occasion shows, from the government's holiday decree (SKB 3 Menteri 2027, 15 Sep 2026).
 * The Islamic dates follow the Minister of Religious Affairs and can still move by a day; an app update
 * moves them here. Ramadan starts 30 days before Idulfitri, as an estimate.
 */
object Occasions {

    private data class Span(val occasion: Occasion, val from: LocalDate, val to: LocalDate) {
        val days get() = to.toEpochDay() - from.toEpochDay()
    }

    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)

    private val spans = listOf(
        Span(Occasion.CHRISTMAS, d(2026, 12, 20), d(2026, 12, 26)),
        Span(Occasion.NEW_YEAR, d(2026, 12, 31), d(2027, 1, 2)),
        Span(Occasion.IMLEK, d(2027, 2, 5), d(2027, 2, 7)),
        Span(Occasion.RAMADAN, d(2027, 2, 9), d(2027, 3, 8)),
        Span(Occasion.NYEPI, d(2027, 3, 8), d(2027, 3, 8)),
        Span(Occasion.EID_FITR, d(2027, 3, 9), d(2027, 3, 17)),
        Span(Occasion.EASTER, d(2027, 3, 26), d(2027, 3, 28)),
        Span(Occasion.ASCENSION, d(2027, 5, 6), d(2027, 5, 6)),
        Span(Occasion.EID_ADHA, d(2027, 5, 17), d(2027, 5, 18)),
        Span(Occasion.VESAK, d(2027, 5, 19), d(2027, 5, 20)),
        Span(Occasion.INDEPENDENCE, d(2027, 8, 1), d(2027, 8, 17)),
        Span(Occasion.CHRISTMAS, d(2027, 12, 20), d(2027, 12, 26)),
        Span(Occasion.NEW_YEAR, d(2027, 12, 31), d(2028, 1, 2)),
    )

    /** The occasion on [date]; where two overlap (Nyepi inside Ramadan) the shorter one wins. */
    fun on(date: LocalDate): Occasion? =
        spans.filter { date in it.from..it.to }.minByOrNull { it.days }?.occasion

    /** A key that changes with each new instance, so a card closed at Christmas 2026 shows again in 2027. */
    fun instanceKey(date: LocalDate): String? =
        spans.filter { date in it.from..it.to }.minByOrNull { it.days }?.let { "${it.occasion.name}@${it.from}" }
}
