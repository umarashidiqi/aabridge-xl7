package dev.caraalink.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import dev.caraalink.ui.theme.DailyGreeting
import dev.caraalink.ui.theme.DayPart
import dev.caraalink.ui.theme.Motif
import dev.caraalink.ui.theme.Occasion
import dev.caraalink.ui.theme.Occasions
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Today's holiday, if Home should dress up for one. */
data class FestiveDay(val occasion: Occasion, val date: LocalDate, val key: String, val at: LocalDateTime)

private val Gold = Color(0xFFFDE68A)

/** Room Home leaves above its header on a holiday, for the garland: lights, ketupat, pennants. */
val FestiveBand = 30.dp

/**
 * The holiday for today, or null on an ordinary day or with the theme off. Rechecked every minute,
 * so Home changes at midnight and the New Year countdown ticks.
 */
@Composable
fun rememberFestiveDay(): FestiveDay? {
    val context = LocalContext.current
    val now = rememberNow()
    if (!AppSettings.festiveTheme(context)) return null
    val date = now.toLocalDate()
    val preview = AppSettings.festivePreview(context)
    if (preview != "auto") {
        val o = Occasion.entries.firstOrNull { it.name == preview } ?: return null
        return FestiveDay(o, date, "preview:${o.name}", now)
    }
    val occasion = Occasions.on(date) ?: return null
    return FestiveDay(occasion, date, Occasions.instanceKey(date) ?: occasion.name, now)
}

/** The time, refreshed every 30 s (every second on New Year's Eve, for the countdown). */
@Composable
fun rememberNow(): LocalDateTime {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(if (now.monthValue == 12 && now.dayOfMonth == 31) 1_000 else 30_000)
            now = LocalDateTime.now()
        }
    }
    return now
}

/** The sky Home shows on an ordinary day, or null on a holiday (it has its own look) or with the theme off. */
@Composable
fun rememberSky(festive: FestiveDay?): DayPart? {
    val context = LocalContext.current
    val now = rememberNow()
    if (festive != null || !AppSettings.festiveTheme(context)) return null
    val preview = AppSettings.festivePreview(context)
    if (preview.startsWith("SKY_")) return DayPart.entries.firstOrNull { "SKY_${it.name}" == preview }
    if (preview != "auto") return null
    return DailyGreeting.part(now.toLocalTime())
}

/**
 * Home's greeting card under the header: a holiday's greeting in gold, or on an ordinary day the
 * sky's word in bold ("Good night") with the day's line beside it. Nothing with the theme off.
 */
@Composable
fun GreetingCard(festive: FestiveDay?, sky: DayPart?) {
    if (festive == null && sky == null) return
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile.copy(alpha = 0.6f))
            .border(1.dp, Dash.TileBorder, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (festive != null) {
            FestiveGreeting(festive)
            return@Row
        }
        sky ?: return@Row
        val message = DailyGreeting.message(rememberNow())
        Text(sky.emoji, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(sky.greeting),
            color = Dash.Text,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        if (message != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(message),
                color = Dash.Muted,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                modifier = Modifier.weight(1f).greetingMarquee(),
            )
        }
    }
}

/**
 * One header line that scrolls slowly when it does not fit (the Indonesian greetings often do
 * not), and stays still when it does. It waits before moving so the start is read first.
 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.greetingMarquee(): Modifier = basicMarquee(
    iterations = Int.MAX_VALUE,
    initialDelayMillis = 2_000,
    delayMillis = 3_000,
    spacing = MarqueeSpacing.fractionOfContainer(1f / 3f),
    velocity = 30.dp,
)

/** A thin wash of the sky's colour over the top of Home: lighter than a holiday's, still dark enough for the dial. */
fun Modifier.skyGlow(sky: DayPart?): Modifier = if (sky == null) this else drawBehind {
    val colors = listOf(Color(sky.skyTop), Color(sky.skyBottom))
    drawRect(Brush.verticalGradient(colors.map { it.copy(alpha = 0.85f) } + Color.Transparent, startY = 0f, endY = size.height * 0.4f))
}

/**
 * One body in the sky beside the settings button: the sun rising, high, setting, or the moon among
 * stars. Slow, small, and still with animations removed.
 */
@Composable
fun SkyAmbience(sky: DayPart?, modifier: Modifier = Modifier) {
    if (sky == null) return
    val still = rememberReducedMotion()
    val motion = rememberInfiniteTransition(label = "sky")
    val loop by motion.animateFloat(0f, 1f, infiniteRepeatable(tween(12_000, easing = LinearEasing)), label = "skyLoop")
    val phase = if (still) 0.25f else loop
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Canvas(modifier) {
        translate(top = topInset.toPx()) {
            // Right of the dial, under the greeting card, where the header's name and badge leave the sky free.
            val c = Offset(size.width - 56.dp.toPx(), 170.dp.toPx())
            when (sky) {
                DayPart.MORNING -> sunAtHorizon(c, 12.dp.toPx(), Color(0xFFFDBA74), phase, rays = true)
                DayPart.NOON -> noonSun(c, phase)
                DayPart.EVENING -> sunAtHorizon(c, 16.dp.toPx(), Color(0xFFFB923C), phase, rays = false)
                DayPart.NIGHT -> nightSky(c, phase)
            }
        }
    }
}

private fun DrawScope.sunAtHorizon(c: Offset, r: Float, color: Color, phase: Float, rays: Boolean) {
    val horizon = c.y + 8.dp.toPx()
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent), Offset(c.x, horizon), r * 3), r * 3, Offset(c.x, horizon))
    drawArc(color, 180f, 180f, true, Offset(c.x - r, horizon - r), Size(r * 2, r * 2))
    if (rays) {
        val len = 6.dp.toPx() + 3.dp.toPx() * (wave(phase, 0, 2f) + 1) / 2
        for (i in 0 until 5) {
            val a = PI + PI * (i + 1) / 6
            val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
            val from = Offset(c.x, horizon) + dir * (r + 3.dp.toPx())
            drawLine(color.copy(alpha = 0.8f), from, from + dir * len, 2.dp.toPx(), StrokeCap.Round)
        }
    }
    // Short enough to stop before the settings button, whatever the sun's size.
    val half = minOf(r * 2.6f, 30.dp.toPx())
    drawLine(color.copy(alpha = 0.5f), Offset(c.x - half, horizon), Offset(c.x + half, horizon), 1.5.dp.toPx(), StrokeCap.Round)
}

private fun DrawScope.noonSun(c: Offset, phase: Float) {
    val sun = Color(0xFFFDE047)
    val r = 10.dp.toPx()
    drawCircle(Brush.radialGradient(listOf(sun.copy(alpha = 0.3f), Color.Transparent), c, r * 3.2f), r * 3.2f, c)
    rotate(phase * 90f, pivot = c) {
        for (i in 0 until 8) {
            val a = 2 * PI * i / 8
            val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
            drawLine(sun.copy(alpha = 0.8f), c + dir * (r + 3.dp.toPx()), c + dir * (r + 8.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
        }
    }
    drawCircle(sun, r, c)
    // A thin cloud drifting past the sun.
    val cloud = c + Offset(-14.dp.toPx() + 10.dp.toPx() * wave(phase, 0), 10.dp.toPx())
    val white = Color(0xFFF8FAFC).copy(alpha = 0.28f)
    drawCircle(white, 7.dp.toPx(), cloud)
    drawCircle(white, 9.dp.toPx(), cloud + Offset(9.dp.toPx(), -3.dp.toPx()))
    drawCircle(white, 6.dp.toPx(), cloud + Offset(18.dp.toPx(), 1.dp.toPx()))
}

private fun DrawScope.nightSky(c: Offset, phase: Float) {
    val moon = Color(0xFFFEF3C7)
    drawCircle(Brush.radialGradient(listOf(moon.copy(alpha = 0.18f), Color.Transparent), c, 34.dp.toPx()), 34.dp.toPx(), c)
    crescent(c, 11.dp.toPx(), moon)
    val stars = listOf(0.08f to 12, 0.22f to 4, 0.36f to 10, 0.5f to 2, 0.6f to 14, 0.92f to 8, 0.97f to 70, 0.04f to 90, 0.94f to 130, 0.06f to 160)
    stars.forEachIndexed { i, (x, y) ->
        val a = 0.25f + 0.6f * (wave(phase, i, 3f) + 1) / 2
        drawCircle(moon.copy(alpha = a), (if (i % 3 == 0) 1.6f else 1.1f).dp.toPx(), Offset(size.width * x, y.dp.toPx()))
    }
}

/** A warm tint of the holiday's colour across the top, over the status glow and under everything else. */
fun Modifier.festiveGlow(day: FestiveDay?): Modifier = if (day == null) this else drawBehind {
    drawRect(
        Brush.verticalGradient(listOf(day.occasion.glow.copy(alpha = 0.9f), Color.Transparent), startY = 0f, endY = size.height * 0.45f),
    )
}

/**
 * The holiday's ornaments, drawn behind Home's content: along the top edge and down the sides, clear of
 * the dial in the middle. They move slowly, and hold still when the phone has animations removed.
 */
@Composable
fun FestiveDecoration(day: FestiveDay?, modifier: Modifier = Modifier) {
    if (day == null) return
    val still = rememberReducedMotion()
    val motion = rememberInfiniteTransition(label = "festive")
    val loop by motion.animateFloat(0f, 1f, infiniteRepeatable(tween(6_000, easing = LinearEasing)), label = "loop")
    val phase = if (still) 0.3f else loop
    val o = day.occasion
    // Ornaments hang from below the status bar, clear of the clock and the system icons.
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Canvas(modifier) {
        translate(top = topInset.toPx()) { drawMotif(o, phase) }
    }
}

private fun DrawScope.drawMotif(o: Occasion, phase: Float) {
    run {
        when (o.motif) {
            Motif.LIGHTS -> lights(phase, o.colors)
            Motif.FIREWORKS -> fireworks(phase, o.colors)
            Motif.LANTERNS -> lanterns(phase, o.colors)
            Motif.FANOUS -> fanous(phase, o.colors)
            Motif.KETUPAT -> ketupat(phase, o.colors)
            Motif.MOSQUE -> mosque(phase, o.colors)
            Motif.BUNTING -> bunting(phase, o.colors)
            Motif.FLOATING_LANTERNS -> floatingLanterns(phase, o.colors)
            Motif.NIGHT -> night(o.colors)
            Motif.RAYS -> rays(phase, o.colors)
        }
    }
}

/** The greeting under the car name in Home's header. */
@Composable
fun FestiveGreeting(day: FestiveDay?) {
    if (day == null) return
    val n = day.occasion.number(day.date)
    Text(
        "${day.occasion.emoji} " + stringResource(day.occasion.greeting, n, n - 1),
        color = Gold,
        style = MaterialTheme.typography.bodySmall,
        maxLines = 1,
        modifier = Modifier.greetingMarquee(),
    )
}

/**
 * The holiday's tribute under the dial, with a close button until the next holiday. Returns whether it
 * showed: it takes the USB tip's place, so a holiday never costs the dial its room.
 */
@Composable
fun FestiveCard(day: FestiveDay?, modifier: Modifier = Modifier): Boolean {
    if (day == null) return false
    val context = LocalContext.current
    var closed by remember(day.key) { mutableStateOf(AppSettings.festiveDismissed(context) == day.key) }
    if (closed) return false
    val o = day.occasion
    val n = o.number(day.date)
    val shape = RoundedCornerShape(14.dp)
    // One line under the dial: the greeting is already in the header, so the card carries the tribute.
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(o.glow, Dash.Tile)))
            .border(1.dp, o.colors.first().copy(alpha = 0.45f), shape)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(o.emoji, fontSize = 20.sp)
        Spacer(Modifier.width(10.dp))
        Text(
            newYearCountdown(day) ?: stringResource(o.tribute, n, n - 1),
            color = Gold,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            Icons.Rounded.Close,
            contentDescription = stringResource(R.string.fest_close),
            tint = Dash.Muted,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                AppSettings.setFestiveDismissed(context, day.key)
                closed = true
            }.padding(8.dp),
        )
    }
    return true
}

/** On New Year's Eve the card counts down to midnight instead of the tribute. */
@Composable
private fun newYearCountdown(day: FestiveDay): String? {
    if (day.occasion != Occasion.NEW_YEAR || day.date.monthValue != 12 || day.date.dayOfMonth != 31) return null
    val left = Duration.between(day.at, day.date.plusDays(1).atStartOfDay()).coerceAtLeast(Duration.ZERO)
    val s = left.seconds
    val hms = "%02d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
    return stringResource(R.string.fest_new_year_countdown, day.date.year + 1, hms)
}

// ---- Ornaments. All sizes in dp, so they look the same on every screen. ----

private fun DrawScope.wave(phase: Float, i: Int, speed: Float = 1f) = sin(2 * PI * (phase * speed + i * 0.37)).toFloat()

/** A point on a swag of wire hanging between two points, t from 0 to 1. */
private fun swag(x0: Float, x1: Float, y: Float, sag: Float, t: Float) =
    Offset(x0 + (x1 - x0) * t, y + sag * 4 * t * (1 - t))

private fun DrawScope.wire(x0: Float, x1: Float, y: Float, sag: Float, color: Color) {
    val path = Path().apply {
        moveTo(x0, y)
        quadraticBezierTo((x0 + x1) / 2, y + sag * 2, x1, y)
    }
    drawPath(path, color, style = Stroke(1.5.dp.toPx()))
}

/** Christmas: strings of bulbs along the top, twinkling in turn, and a small star-topped tree in each corner. */
private fun DrawScope.lights(phase: Float, colors: List<Color>) {
    val y = 4.dp.toPx()
    val sag = 14.dp.toPx()
    val swags = 3
    var bulb = 0
    for (s in 0 until swags) {
        val x0 = size.width * s / swags
        val x1 = size.width * (s + 1) / swags
        wire(x0, x1, y, sag, Color(0xFF1F2937))
        for (k in 1..5) {
            val p = swag(x0, x1, y, sag, k / 6f)
            val c = colors[bulb % (colors.size - 1)]
            val glow = 0.35f + 0.65f * (wave(phase, bulb, 2f) + 1) / 2
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.55f * glow), Color.Transparent), p + Offset(0f, 6.dp.toPx()), 14.dp.toPx()), 14.dp.toPx(), p + Offset(0f, 6.dp.toPx()))
            drawRect(Color(0xFF374151), p - Offset(2.dp.toPx(), 0f), Size(4.dp.toPx(), 3.dp.toPx()))
            drawOval(c.copy(alpha = 0.5f + 0.5f * glow), p + Offset(-3.5.dp.toPx(), 2.dp.toPx()), Size(7.dp.toPx(), 10.dp.toPx()))
            bulb++
        }
    }
    tree(Offset(size.width * 0.08f, 200.dp.toPx()), 0.9f, phase, colors)
    tree(Offset(size.width * 0.92f, 215.dp.toPx()), 0.75f, phase + 0.5f, colors)
}

private fun DrawScope.tree(base: Offset, scale: Float, phase: Float, colors: List<Color>) {
    val h = 64.dp.toPx() * scale
    val w = 40.dp.toPx() * scale
    val green = Color(0xFF15803D).copy(alpha = 0.8f)
    for (tier in 0 until 3) {
        val top = base.y - h + tier * h * 0.22f
        val half = w / 2 * (0.55f + tier * 0.22f)
        drawPath(Path().apply {
            moveTo(base.x, top)
            lineTo(base.x - half, top + h * 0.42f)
            lineTo(base.x + half, top + h * 0.42f)
            close()
        }, green)
    }
    drawRect(Color(0xFF78350F).copy(alpha = 0.8f), Offset(base.x - 3.dp.toPx() * scale, base.y - h * 0.12f), Size(6.dp.toPx() * scale, h * 0.14f))
    for (i in 0 until 5) {
        val a = (0.4f + 0.6f * (wave(phase, i, 2f) + 1) / 2)
        drawCircle(colors[i % 3].copy(alpha = a), 2.5.dp.toPx() * scale, Offset(base.x + (i - 2) * w * 0.13f, base.y - h * (0.25f + (i % 3) * 0.17f)))
    }
    star(Offset(base.x, base.y - h - 2.dp.toPx()), 7.dp.toPx() * scale, Color(0xFFFACC15))
}

private fun DrawScope.star(c: Offset, r: Float, color: Color) {
    val path = Path()
    for (i in 0 until 10) {
        val rr = if (i % 2 == 0) r else r * 0.45f
        val a = -PI / 2 + i * PI / 5
        val p = Offset(c.x + (rr * cos(a)).toFloat(), c.y + (rr * sin(a)).toFloat())
        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    path.close()
    drawPath(path, color)
}

/** New Year: fireworks bursting in turn, high on both sides and in the middle of the top. */
private fun DrawScope.fireworks(phase: Float, colors: List<Color>) {
    // Beside the dial, never over the header's words.
    val bursts = listOf(
        Offset(size.width * 0.12f, 150.dp.toPx()) to 0f,
        Offset(size.width * 0.88f, 130.dp.toPx()) to 0.33f,
        Offset(size.width * 0.9f, 230.dp.toPx()) to 0.66f,
        Offset(size.width * 0.1f, 250.dp.toPx()) to 0.5f,
    )
    bursts.forEachIndexed { i, (c, offset) ->
        val p = (phase * 2 + offset) % 1f
        if (p > 0.85f) return@forEachIndexed
        val t = p / 0.85f
        val r = (36 + 10 * (i % 2)).dp.toPx() * (1 - (1 - t) * (1 - t))
        val alpha = (1 - t).coerceIn(0f, 1f)
        val color = colors[i % colors.size]
        for (ray in 0 until 14) {
            val a = 2 * PI * ray / 14
            val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
            drawLine(color.copy(alpha = alpha * 0.8f), c + dir * (r * 0.55f), c + dir * r, 2.dp.toPx(), StrokeCap.Round)
            drawCircle(color.copy(alpha = alpha), 2.dp.toPx(), c + dir * r + Offset(0f, t * 6.dp.toPx()))
        }
    }
}

/** Imlek: a pair of red lanterns swaying on their strings down both sides, with plum blossom. */
private fun DrawScope.lanterns(phase: Float, colors: List<Color>) {
    // At the very edges, so their strings pass beside the header's words and the settings button.
    hanging(Offset(size.width * 0.045f, 0f), 120.dp.toPx(), 6f * wave(phase, 0)) { chinaLantern(colors) }
    hanging(Offset(size.width * 0.955f, 0f), 150.dp.toPx(), 6f * wave(phase, 3)) { chinaLantern(colors) }
    for (i in 0 until 6) {
        blossom(Offset(size.width * (0.2f + i * 0.13f), 8.dp.toPx() + (i % 2) * 8.dp.toPx()), colors[2])
    }
}

/** Draws [body] at the end of a string hung from [top], swinging by [angle] degrees. */
private fun DrawScope.hanging(top: Offset, length: Float, angle: Float, body: DrawScope.() -> Unit) {
    rotate(angle, pivot = top) {
        drawLine(Color(0xFFFBBF24).copy(alpha = 0.6f), top, top + Offset(0f, length), 1.dp.toPx())
        translate(top.x, top.y + length) { body() }
    }
}

private fun DrawScope.chinaLantern(colors: List<Color>) {
    val w = 38.dp.toPx()
    val h = 44.dp.toPx()
    drawCircle(Brush.radialGradient(listOf(colors[0].copy(alpha = 0.35f), Color.Transparent), Offset(0f, h / 2), w), w, Offset(0f, h / 2))
    drawRect(colors[1], Offset(-w * 0.25f, -3.dp.toPx()), Size(w * 0.5f, 5.dp.toPx()))
    drawOval(colors[0], Offset(-w / 2, 0f), Size(w, h))
    for (k in 1..3) {
        val rx = w / 2 * k / 4
        drawOval(Color(0xFF7F1D1D).copy(alpha = 0.6f), Offset(-rx, 0f), Size(rx * 2, h), style = Stroke(1.dp.toPx()))
    }
    drawRect(colors[1], Offset(-w * 0.25f, h - 2.dp.toPx()), Size(w * 0.5f, 5.dp.toPx()))
    for (k in -2..2) drawLine(colors[1], Offset(k * 2.dp.toPx(), h + 3.dp.toPx()), Offset(k * 3.dp.toPx(), h + 18.dp.toPx()), 1.dp.toPx())
}

private fun DrawScope.blossom(c: Offset, color: Color) {
    val r = 4.dp.toPx()
    for (i in 0 until 5) {
        val a = 2 * PI * i / 5
        drawCircle(color.copy(alpha = 0.85f), r, c + Offset((r * cos(a)).toFloat(), (r * sin(a)).toFloat()))
    }
    drawCircle(Color(0xFFFBBF24), r * 0.6f, c)
}

/** Ramadan: lanterns hanging at different heights with a breathing glow, a crescent and stars. */
private fun DrawScope.fanous(phase: Float, colors: List<Color>) {
    listOf(0.045f to 120, 0.955f to 150).forEachIndexed { i, (x, len) ->
        hanging(Offset(size.width * x, 0f), len.dp.toPx(), 4f * wave(phase, i)) {
            val glow = 0.5f + 0.5f * (wave(phase, i, 1.5f) + 1) / 2
            fanousBody(colors, glow)
        }
    }
    crescent(Offset(size.width * 0.5f, 14.dp.toPx()), 10.dp.toPx(), colors[0])
    listOf(0.38f to 8, 0.6f to 18, 0.3f to 20, 0.7f to 6).forEachIndexed { i, (x, y) ->
        star(Offset(size.width * x, y.dp.toPx()), (3 + i % 2).dp.toPx(), colors[2].copy(alpha = 0.4f + 0.6f * (wave(phase, i, 2f) + 1) / 2))
    }
}

private fun DrawScope.fanousBody(colors: List<Color>, glow: Float) {
    val w = 26.dp.toPx()
    val h = 40.dp.toPx()
    drawCircle(Brush.radialGradient(listOf(colors[2].copy(alpha = 0.45f * glow), Color.Transparent), Offset(0f, h * 0.55f), w * 1.3f), w * 1.3f, Offset(0f, h * 0.55f))
    drawPath(Path().apply {
        moveTo(0f, 0f); lineTo(w * 0.35f, h * 0.15f); lineTo(-w * 0.35f, h * 0.15f); close()
    }, colors[0])
    drawPath(Path().apply {
        moveTo(-w * 0.5f, h * 0.2f); lineTo(w * 0.5f, h * 0.2f); lineTo(w * 0.35f, h * 0.85f); lineTo(-w * 0.35f, h * 0.85f); close()
    }, colors[0], style = Stroke(2.dp.toPx()))
    drawOval(colors[2].copy(alpha = 0.6f * glow), Offset(-w * 0.2f, h * 0.35f), Size(w * 0.4f, h * 0.35f))
    drawRect(colors[0], Offset(-w * 0.4f, h * 0.85f), Size(w * 0.8f, 3.dp.toPx()))
}

private fun DrawScope.crescent(c: Offset, r: Float, color: Color) {
    val moon = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
    val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c + Offset(r * 0.45f, -r * 0.2f), r * 0.85f)) }
    drawPath(Path().apply { op(moon, bite, PathOperation.Difference) }, color)
}

/** Idulfitri: a garland of woven ketupat along the top, swinging gently, with ribbon tails. */
private fun DrawScope.ketupat(phase: Float, colors: List<Color>) {
    val y = 6.dp.toPx()
    val sag = 10.dp.toPx()
    wire(0f, size.width, y, sag, colors[1].copy(alpha = 0.6f))
    for (k in 1..7) {
        val p = swag(0f, size.width, y, sag, k / 8f)
        val angle = 8f * wave(phase, k)
        val s = (if (k % 2 == 0) 15 else 12).dp.toPx()
        rotate(angle, pivot = p) {
            drawLine(colors[1].copy(alpha = 0.6f), p, p + Offset(0f, 5.dp.toPx()), 1.dp.toPx())
            val c = p + Offset(0f, 5.dp.toPx() + s * 0.7f)
            rotate(45f, pivot = c) {
                drawRect(colors[2], c - Offset(s / 2, s / 2), Size(s, s))
                for (j in 1..3) {
                    val d = s * j / 4
                    drawLine(colors[0], c + Offset(-s / 2 + d, -s / 2), c + Offset(-s / 2 + d, s / 2), 1.5.dp.toPx())
                    drawLine(colors[0].copy(alpha = 0.7f), c + Offset(-s / 2, -s / 2 + d), c + Offset(s / 2, -s / 2 + d), 1.5.dp.toPx())
                }
            }
            val tail = c + Offset(0f, s * 0.7f)
            drawLine(colors[1], tail, tail + Offset(-4.dp.toPx(), 7.dp.toPx()), 1.5.dp.toPx())
            drawLine(colors[1], tail, tail + Offset(4.dp.toPx(), 7.dp.toPx()), 1.5.dp.toPx())
        }
    }
}

/** Iduladha: a crescent over a mosque's outline in the top corner, under twinkling stars. */
private fun DrawScope.mosque(phase: Float, colors: List<Color>) {
    val base = Offset(size.width * 0.86f, 210.dp.toPx())
    val c = colors[0].copy(alpha = 0.35f)
    val u = 10.dp.toPx()
    drawRect(c, base + Offset(-4 * u, -3 * u), Size(8 * u, 3 * u))
    drawArc(c, 180f, 180f, true, base + Offset(-2.5f * u, -5.5f * u), Size(5 * u, 5 * u))
    drawRect(c, base + Offset(-5.2f * u, -7 * u), Size(0.8f * u, 7 * u))
    drawRect(c, base + Offset(4.4f * u, -7 * u), Size(0.8f * u, 7 * u))
    crescent(base + Offset(0f, -8.5f * u), 1.4f * u, colors[0].copy(alpha = 0.8f))
    listOf(0.6f to 40, 0.7f to 20, 0.95f to 60, 0.15f to 50, 0.3f to 25).forEachIndexed { i, (x, y) ->
        star(Offset(size.width * x, y.dp.toPx()), 3.dp.toPx(), colors[0].copy(alpha = 0.3f + 0.6f * (wave(phase, i, 2f) + 1) / 2))
    }
}

/** HUT RI: two strings of red-and-white pennants across the top, fluttering, and the year's number. */
private fun DrawScope.bunting(phase: Float, colors: List<Color>) {
    val y = 4.dp.toPx()
    for (row in 0 until 1) {
        val sag = 12.dp.toPx()
        val yy = y + row * 8.dp.toPx()
        wire(0f, size.width, yy, sag, Color(0xFF9CA3AF).copy(alpha = 0.6f))
        val n = 12
        for (k in 0 until n) {
            val a = swag(0f, size.width, yy, sag, k / n.toFloat())
            val b = swag(0f, size.width, yy, sag, (k + 1) / n.toFloat())
            val flutter = 3.dp.toPx() * wave(phase, k + row * 5, 2f)
            val tip = Offset((a.x + b.x) / 2 + flutter, (a.y + b.y) / 2 + 15.dp.toPx())
            drawPath(Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(tip.x, tip.y); close() },
                (if ((k + row) % 2 == 0) colors[0] else colors[1]).copy(alpha = 0.9f))
        }
    }
}

/** Waisak: small warm lanterns rising slowly up the sides and fading out near the top. */
private fun DrawScope.floatingLanterns(phase: Float, colors: List<Color>) {
    val xs = listOf(0.06f, 0.14f, 0.1f, 0.88f, 0.94f, 0.82f, 0.2f, 0.78f)
    xs.forEachIndexed { i, x ->
        val t = (phase + i * 0.137f) % 1f
        val y = size.height * 0.55f * (1 - t) + 10.dp.toPx()
        val alpha = (if (t > 0.8f) (1 - t) / 0.2f else 1f) * 0.85f
        val c = Offset(size.width * x + 4.dp.toPx() * wave(phase, i), y)
        drawCircle(Brush.radialGradient(listOf(colors[0].copy(alpha = 0.4f * alpha), Color.Transparent), c, 16.dp.toPx()), 16.dp.toPx(), c)
        drawRoundRect(colors[i % colors.size].copy(alpha = alpha), c - Offset(5.dp.toPx(), 7.dp.toPx()), Size(10.dp.toPx(), 14.dp.toPx()),
            androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
    }
}

/** Nyepi: a still, quiet night sky. Nothing moves on the Day of Silence. */
private fun DrawScope.night(colors: List<Color>) {
    val stars = listOf(0.05f to 30, 0.18f to 60, 0.3f to 22, 0.45f to 48, 0.62f to 18, 0.74f to 56, 0.86f to 28, 0.95f to 70, 0.1f to 110, 0.9f to 120)
    stars.forEachIndexed { i, (x, y) -> drawCircle(colors[i % 2].copy(alpha = 0.55f), (1 + i % 2).dp.toPx(), Offset(size.width * x, y.dp.toPx())) }
}

/** Easter and Ascension: soft rays of light from the top, breathing slowly. */
private fun DrawScope.rays(phase: Float, colors: List<Color>) {
    val top = Offset(size.width / 2, -20.dp.toPx())
    val len = size.height * 0.5f
    rotate(3f * wave(phase, 0), pivot = top) {
        for (i in -4..4) {
            val a = PI / 2 + i * 0.16
            val spread = 0.05
            val p1 = top + Offset((len * cos(a - spread)).toFloat(), (len * sin(a - spread)).toFloat())
            val p2 = top + Offset((len * cos(a + spread)).toFloat(), (len * sin(a + spread)).toFloat())
            drawPath(Path().apply { moveTo(top.x, top.y); lineTo(p1.x, p1.y); lineTo(p2.x, p2.y); close() },
                Brush.verticalGradient(listOf(colors[i.mod(colors.size)].copy(alpha = 0.22f), Color.Transparent), top.y, top.y + len))
        }
    }
}
