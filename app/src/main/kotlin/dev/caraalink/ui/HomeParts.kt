package dev.caraalink.ui

import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.caraalink.ui.theme.Dash
import kotlin.math.roundToInt

/** The colour family a Home state is drawn in: orange when the driver must act, green when it works. */
data class Tone(val start: Color, val end: Color, val glow: Color) {
    companion object {
        val Alert = Tone(Dash.OrangeLight, Dash.Orange, Dash.GlowAmber)
        val Live = Tone(Dash.Teal, Dash.Accent, Dash.GlowAccent)
        val Idle = Tone(Dash.AccentAlt, Dash.Accent, Dash.GlowIdle)
    }
}

/** "• Offline" / "• Live" next to the wordmark. */
@Composable
fun StatusPill(text: String, color: Color) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.45f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, style = MaterialTheme.typography.bodySmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
    }
}

/** A round glass button for the header (settings). */
@Composable
fun RoundIconButton(icon: Painter, contentDescription: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Dash.Glass)
            .border(1.dp, Dash.Hairline, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Dash.Text.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
    }
}

/**
 * How the dial's glow moves for a state: [periodMs] of one breath and the glow strength it swings
 * between. INVITE asks for a tap, CALM idles, SEARCH chases round, WARN warns, LIVE shines.
 */
enum class Pulse(val periodMs: Int, val low: Float, val high: Float) {
    INVITE(1600, 0.35f, 0.95f),
    CALM(2800, 0.20f, 0.50f),
    SEARCH(1800, 0.55f, 0.85f),
    WARN(2200, 0.30f, 0.75f),
    LIVE(2400, 0.45f, 0.95f),
}

/**
 * The big status dial of the mockups: faint orbit lines, a progress arc in the state's tone, and a
 * glassy disc holding the state's icon. [progress] 0..1 fills the arc from the left; [spinning]
 * turns a short comet instead (searching); [done] lights the full ring with a halo and a check badge.
 * The arc glows with a real blur that breathes as [pulse] says; colours cross-fade between states.
 */
@Composable
fun HeroRing(
    tone: Tone,
    icon: Painter,
    label: String,
    caption: String?,
    progress: Float,
    spinning: Boolean,
    done: Boolean,
    pulse: Pulse,
    modifier: Modifier = Modifier,
    size: Dp = 264.dp,
    /** The icon's colour; the state's tone when null. */
    iconTint: Color? = null,
    iconSize: Dp = 52.dp,
) {
    val still = rememberReducedMotion()
    val fade = tween<Color>(600)
    val start by animateColorAsState(tone.start, fade, label = "toneStart")
    val end by animateColorAsState(tone.end, fade, label = "toneEnd")
    val disc by animateColorAsState(tone.glow, fade, label = "toneGlow")
    val motion = rememberInfiniteTransition(label = "hero")
    val spin by motion.animateFloat(0f, 360f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "spin")
    val sheen by motion.animateFloat(0f, 360f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "sheen")
    // 0..1 and back, eased at both ends so the glow swells and fades rather than blinking.
    val phase by motion.animateFloat(0f, 1f, infiniteRepeatable(tween(pulse.periodMs, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    val breath = if (still) 0.5f else phase
    val glow = pulse.low + (pulse.high - pulse.low) * breath
    val sweepTarget by animateFloatAsState(if (done) 360f else 360f * progress.coerceIn(0f, 1f), tween(Dash.Motion.MEDIUM * 2), label = "sweep")
    val glowPaint = remember { Paint() }
    Box(modifier.size(size).clearAndSetSemantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2
            val c = center
            // Orbits: a dotted outer line and a plain inner one, barely there.
            drawCircle(Color.White.copy(alpha = 0.08f), r - 1.dp.toPx(), c, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 5.dp.toPx()))))
            drawCircle(Color.White.copy(alpha = 0.05f), r * 0.87f, c, style = Stroke(1.dp.toPx()))
            val ringR = r * 0.73f
            val stroke = 7.dp.toPx()
            val box = Size(ringR * 2, ringR * 2)
            val topLeft = Offset(c.x - ringR, c.y - ringR)
            val blur = (r * 0.11f).coerceIn(8.dp.toPx(), 18.dp.toPx())
            drawCircle(end.copy(alpha = 0.16f), ringR, c, style = Stroke(stroke))
            val brush = Brush.sweepGradient(listOf(start, end, start), c)
            when {
                spinning -> {
                    val angle = if (still) 0f else spin
                    rotate(angle, c) {
                        // A comet: transparent tail, bright head, with the glow riding on the head.
                        val comet = Brush.sweepGradient(0f to Color.Transparent, 0.14f to start.copy(alpha = 0.35f), 0.333f to end, 0.34f to Color.Transparent, center = c)
                        drawArc(comet, 0f, 120f, false, topLeft, box, style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    glowArc(glowPaint, end, glow, angle + 60f, 60f, topLeft, box, stroke * 1.5f, blur)
                }
                done -> {
                    glowArc(glowPaint, end, glow * 0.8f, 0f, 360f, topLeft, box, stroke * 2.2f, blur * 1.3f)
                    drawCircle(brush, ringR, c, style = Stroke(stroke))
                    if (!still) rotate(sheen, c) {
                        // A thin highlight that drifts round the lit ring.
                        val glint = Brush.sweepGradient(0f to Color.Transparent, 0.055f to Color.White.copy(alpha = 0.55f), 0.11f to Color.Transparent, center = c)
                        drawArc(glint, 0f, 40f, false, topLeft, box, style = Stroke(stroke * 0.6f, cap = StrokeCap.Round))
                    }
                }
                sweepTarget > 0f -> {
                    glowArc(glowPaint, end, glow, 180f, sweepTarget, topLeft, box, stroke * 1.6f, blur)
                    drawArc(brush, 180f, sweepTarget, false, topLeft, box, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
            // The glass disc: lit from the top left, edged with a hairline, tinted by the state.
            val discR = r * 0.6f
            drawCircle(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.04f), disc.copy(alpha = 0.6f)),
                    center = Offset(c.x - discR * 0.35f, c.y - discR * 0.45f),
                    radius = discR * 1.6f,
                ),
                discR, c,
            )
            drawCircle(end.copy(alpha = 0.06f + 0.10f * breath), discR, c, style = Stroke(1.dp.toPx()))
        }
        Box(contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, contentDescription = null, tint = iconTint ?: if (done) start else end, modifier = Modifier.size(iconSize))
                if (caption != null) {
                    Spacer(Modifier.height(Dash.Space.sm))
                    // TAP breathes with the glow: the one thing on screen asking to be pressed.
                    Text(caption, color = end.copy(alpha = 0.55f + 0.45f * breath), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (done) {
                Box(
                    Modifier
                        .offset(x = 30.dp, y = (-26).dp)
                        .size(26.dp)
                        .background(Brush.linearGradient(listOf(start, end)), CircleShape)
                        .border(2.dp, Dash.Background, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = Dash.OnAccent, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/** Draws an arc softened by a real blur (BlurMaskFilter, hardware-drawn from API 28), as a glow. */
private fun DrawScope.glowArc(paint: Paint, color: Color, alpha: Float, startAngle: Float, sweep: Float, topLeft: Offset, box: Size, width: Float, blur: Float) {
    if (alpha <= 0f || sweep <= 0f) return
    drawIntoCanvas { canvas ->
        paint.asFrameworkPaint().apply {
            isAntiAlias = true
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = width
            strokeCap = android.graphics.Paint.Cap.ROUND
            this.color = color.copy(alpha = alpha.coerceIn(0f, 1f)).toArgb()
            maskFilter = android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawArc(topLeft.x, topLeft.y, topLeft.x + box.width, topLeft.y + box.height, startAngle, sweep, false, paint)
    }
}

enum class StepState { DONE, ACTIVE, PENDING }

/** One step of Server → Hotspot → Car: its icon, name and a word on where it stands. */
data class Step(val icon: Painter, val name: String, val status: String, val state: StepState)

/** The three steps to a running Android Auto, linked by lines that light up as they are done. */
@Composable
fun StepTrack(steps: List<Step>, activeTone: Tone, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        steps.forEachIndexed { i, step ->
            if (i > 0) {
                val lit = steps[i - 1].state == StepState.DONE && step.state == StepState.DONE
                val line by animateColorAsState(if (lit) Dash.Teal else Color.White.copy(alpha = 0.12f), tween(Dash.Motion.MEDIUM), label = "link")
                Box(Modifier.weight(1f).padding(top = 23.dp).height(2.dp).background(line, RoundedCornerShape(1.dp)))
            }
            StepNode(step, activeTone)
        }
    }
}

@Composable
private fun StepNode(step: Step, activeTone: Tone) {
    val (ring, fill, ink, statusColor) = when (step.state) {
        StepState.DONE -> listOf(Dash.Teal.copy(alpha = 0.55f), Dash.Teal.copy(alpha = 0.10f), Dash.AccentAlt, Dash.AccentAlt)
        StepState.ACTIVE -> listOf(activeTone.end, activeTone.end.copy(alpha = 0.18f), activeTone.start, activeTone.start)
        StepState.PENDING -> listOf(Color.White.copy(alpha = 0.12f), Dash.Glass, Dash.Muted, Dash.Muted)
    }
    Column(
        Modifier.widthIn(min = 72.dp).semantics(mergeDescendants = true) { stateDescription = step.status },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .drawBehind {
                    if (step.state == StepState.ACTIVE) drawCircle(Brush.radialGradient(listOf(activeTone.end.copy(alpha = 0.35f), Color.Transparent)), size.minDimension * 0.75f)
                }
                .background(fill, CircleShape)
                .border(1.5.dp, ring, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(step.icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(Dash.Space.sm))
        Text(step.name, color = Dash.Text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Text(step.status, color = statusColor, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

/** One choice of a segmented picker: an optional icon, a label, and the full name when the label is short. */
data class Segment(val icon: Painter?, val label: String, val description: String? = null)

/** The glass segmented control of the mockups (Android Auto | Phone Screen). */
@Composable
fun SegmentedPicker(options: List<Segment>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, height: Dp = 52.dp, accent: Color = Dash.AccentAlt, textStyle: androidx.compose.ui.text.TextStyle? = null, weights: List<Float>? = null) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clip(shape)
            .background(Dash.Glass)
            .border(1.dp, Dash.Hairline, shape)
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, option ->
            val on = i == selected
            val fill by animateColorAsState(if (on) Color.White.copy(alpha = 0.08f) else Color.Transparent, tween(Dash.Motion.SHORT), label = "seg")
            val inner = RoundedCornerShape(14.dp)
            Row(
                Modifier
                    .weight(weights?.getOrNull(i) ?: 1f)
                    .heightIn(min = height - 10.dp)
                    .clip(inner)
                    .background(fill)
                    .then(if (on) Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), inner) else Modifier)
                    .semantics(mergeDescendants = true) {
                        this.selected = on
                        option.description?.let { contentDescription = it }
                    }
                    .clickable(role = Role.Tab) { if (!on) onSelect(i) }
                    .padding(horizontal = Dash.Space.xs),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                option.icon?.let {
                    Icon(it, contentDescription = null, tint = if (on) accent else Dash.Muted, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    option.label,
                    color = if (on) Dash.Text else Dash.Muted,
                    style = textStyle ?: MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The main action as a gradient slab: orange to act on something, green to connect. */
@Composable
fun GradientButton(text: String, tone: Tone, ink: Color, trailingIcon: Painter? = null, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(tone.start, tone.end)))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Dash.Space.md, vertical = Dash.Space.sm),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = ink, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        trailingIcon?.let {
            Spacer(Modifier.width(Dash.Space.sm))
            Icon(it, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
        }
    }
}

/** A quiet glass button whose text carries the colour, e.g. Disconnect. */
@Composable
fun GlassButton(text: String, color: Color, leadingIcon: Painter? = null, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(Dash.Glass)
            .border(BorderStroke(1.dp, Dash.Hairline), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Dash.Space.md, vertical = Dash.Space.sm),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leadingIcon?.let {
            Icon(it, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Dash.Space.sm))
        }
        Text(text, color = color, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

/** A square glass button with only an icon, beside the main action (Hotspot settings, Send log). */
@Composable
fun GlassIconButton(icon: Painter, contentDescription: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .size(56.dp)
            .clip(shape)
            .background(Dash.Glass)
            .border(BorderStroke(1.dp, Dash.Hairline), shape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Dash.Muted, modifier = Modifier.size(22.dp))
    }
}

/** What Android Auto is playing (or the next turn), as a pill under the title. */
@Composable
fun NowPlayingPill(icon: Painter, title: String, subtitle: String?, playing: Boolean, bars: Boolean = true) {
    Row(
        Modifier
            .widthIn(max = 360.dp)
            .clip(CircleShape)
            .background(Dash.Glass)
            .border(1.dp, Dash.Hairline, CircleShape)
            .padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(Brush.linearGradient(listOf(Dash.Teal, Dash.Accent)), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Dash.OnAccent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(Dash.Space.md))
        Column(Modifier.weight(1f, fill = false)) {
            Text(title, color = Dash.Text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, color = Dash.Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (bars) {
            Spacer(Modifier.width(Dash.Space.md))
            EqualizerBars(playing)
        }
    }
}

/** Four green bars that dance while music plays and rest when it is paused (or motion is off). */
@Composable
private fun EqualizerBars(playing: Boolean) {
    val still = rememberReducedMotion() || !playing
    val motion = rememberInfiniteTransition(label = "eq")
    val phases = listOf(520, 680, 450, 600).map { period ->
        motion.animateFloat(0.25f, 1f, infiniteRepeatable(tween(period), RepeatMode.Reverse), label = "bar$period")
    }
    val rest = listOf(0.45f, 0.8f, 0.55f, 0.95f)
    Row(Modifier.height(20.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        phases.forEachIndexed { i, phase ->
            val h = if (still) rest[i] else phase.value
            Box(Modifier.width(3.dp).fillMaxHeight(h).background(Dash.AccentAlt, RoundedCornerShape(2.dp)))
        }
    }
}

/**
 * A quiet glass note with an icon, for a hint the driver may need (e.g. that a cable works too).
 * With [onClick] it is a tappable warning in [tint], for something the driver should fix.
 */
@Composable
fun InfoNote(icon: Painter, text: String, tint: Color = Dash.Muted, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Glass)
            .border(1.dp, if (onClick != null) tint.copy(alpha = 0.5f) else Dash.Hairline, shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = Dash.Space.sm)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onClick != null) {
            // Something to do: the icon in a tinted circle and a chevron, like a row that opens a page.
            Box(Modifier.size(36.dp).background(tint.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text(text, color = Dash.Text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(Dash.Space.sm))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        } else {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Dash.Space.sm))
            Text(text, color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}



/**
 * Something the driver should do, with the action spelled out on a pill (Home's background-running note):
 * the icon in a tinted square, a bold title over a short reason, and the button on the right.
 */
@Composable
fun ActionNote(icon: Painter, title: String, body: String, action: String, tint: Color, bodyLines: Int = 2, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tint.copy(alpha = 0.07f))
            .border(1.dp, tint.copy(alpha = 0.45f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).background(tint.copy(alpha = 0.15f), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Dash.Text, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(body, color = Dash.Muted, style = MaterialTheme.typography.bodySmall, maxLines = bodyLines,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(Dash.Space.sm))
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(tint).padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(action, color = Dash.OnAmber, style = MaterialTheme.typography.labelLarge)
        }
    }
}

// ---- Home v8 (home-v8-spec.md) ----

/** Home's page: a deep green night lit from the top right corner. */
fun Modifier.homeBackdrop(): Modifier = background(Brush.verticalGradient(listOf(Dash.HomeBgTop, Dash.HomeBgBottom))).drawBehind {
    drawRect(
        Brush.radialGradient(
            listOf(Dash.Aurora.copy(alpha = 0.55f), Color.Transparent),
            center = Offset(size.width, 0f),
            radius = size.width * 0.9f,
        ),
    )
}

/** The temperature and the sky beside the wordmark; nothing at all without a fresh reading. */
@Composable
fun WeatherPill(weather: dev.caraalink.car.Weather.Now?, modifier: Modifier = Modifier) {
    weather ?: return
    val sky = stringResource(skyName(weather.sky))
    val temp = weather.tempC.roundToInt()
    val cd = stringResource(dev.caraalink.R.string.weather_cd, temp, sky.lowercase())
    Row(
        modifier
            .height(50.dp)
            .clip(RoundedCornerShape(25.dp))
            .background(Dash.CardFill)
            .border(1.dp, Dash.CardBorder, RoundedCornerShape(25.dp))
            .padding(start = 12.dp, end = 14.dp)
            .clearAndSetSemantics { contentDescription = cd },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(skyIcon(weather.sky)), contentDescription = null,
            tint = if (weather.sky == dev.caraalink.car.Weather.Sky.CLEAR) Dash.Sun else Dash.Text,
            modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text("$temp°C", color = Dash.Text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, lineHeight = 17.sp))
            Text(sky, color = Dash.HomeMuted, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 14.sp), maxLines = 1)
        }
    }
}

private fun skyIcon(sky: dev.caraalink.car.Weather.Sky) = when (sky) {
    dev.caraalink.car.Weather.Sky.CLEAR -> dev.caraalink.R.drawable.ic_wx_sun
    dev.caraalink.car.Weather.Sky.CLOUDY -> dev.caraalink.R.drawable.ic_wx_cloud
    dev.caraalink.car.Weather.Sky.FOG -> dev.caraalink.R.drawable.ic_wx_fog
    dev.caraalink.car.Weather.Sky.DRIZZLE, dev.caraalink.car.Weather.Sky.RAIN, dev.caraalink.car.Weather.Sky.HEAVY_RAIN -> dev.caraalink.R.drawable.ic_wx_rain
    dev.caraalink.car.Weather.Sky.THUNDER -> dev.caraalink.R.drawable.ic_wx_thunder
}

private fun skyName(sky: dev.caraalink.car.Weather.Sky) = when (sky) {
    dev.caraalink.car.Weather.Sky.CLEAR -> dev.caraalink.R.string.sky_clear
    dev.caraalink.car.Weather.Sky.CLOUDY -> dev.caraalink.R.string.sky_cloudy
    dev.caraalink.car.Weather.Sky.FOG -> dev.caraalink.R.string.sky_fog
    dev.caraalink.car.Weather.Sky.DRIZZLE -> dev.caraalink.R.string.sky_drizzle
    dev.caraalink.car.Weather.Sky.RAIN -> dev.caraalink.R.string.sky_rain
    dev.caraalink.car.Weather.Sky.HEAVY_RAIN -> dev.caraalink.R.string.sky_heavy_rain
    dev.caraalink.car.Weather.Sky.THUNDER -> dev.caraalink.R.string.sky_thunder
}

/** The card holding the dial, the state and the main button, over a faint road through the hills. */
@Composable
fun HeroCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(30.dp)
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.025f))))
            .border(1.dp, Dash.CardBorder, shape),
    ) {
        RoadScenery(Modifier.matchParentSize())
        Column(
            Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

/**
 * Two ridges of hills and a curving road with a dashed middle line, behind the dial; drawn rather than
 * a picture so it fits any card. Fades out below, where the words are.
 */
@Composable
private fun RoadScenery(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = 200.dp.toPx().coerceAtMost(size.height * 0.55f)
        // A thin highlight along the top edge, as light catching the glass.
        drawLine(Color.White.copy(alpha = 0.10f), Offset(30.dp.toPx(), 0.5f), Offset(w - 30.dp.toPx(), 0.5f), 1.dp.toPx())
        val far = Path().apply {
            moveTo(0f, h * 0.62f)
            cubicTo(w * 0.18f, h * 0.38f, w * 0.30f, h * 0.52f, w * 0.42f, h * 0.44f)
            cubicTo(w * 0.58f, h * 0.30f, w * 0.72f, h * 0.48f, w, h * 0.30f)
            lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(far, Color(0xFF1B2A27).copy(alpha = 0.55f))
        val near = Path().apply {
            moveTo(0f, h * 0.80f)
            cubicTo(w * 0.25f, h * 0.60f, w * 0.45f, h * 0.78f, w * 0.65f, h * 0.66f)
            cubicTo(w * 0.80f, h * 0.58f, w * 0.90f, h * 0.70f, w, h * 0.62f)
            lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(near, Color(0xFF15221F).copy(alpha = 0.75f))
        // The road: a wide pale band with its dashed middle line, curving across below the hills.
        val road = Path().apply {
            moveTo(-w * 0.05f, h * 1.02f)
            cubicTo(w * 0.25f, h * 0.86f, w * 0.60f, h * 0.88f, w * 1.05f, h * 0.90f)
        }
        drawPath(road, Color.White.copy(alpha = 0.05f), style = Stroke(26.dp.toPx()))
        drawPath(road, Color.White.copy(alpha = 0.20f), style = Stroke(1.dp.toPx()))
        drawPath(
            road, Color.White.copy(alpha = 0.35f),
            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 9.dp.toPx()))),
        )
        // Fade into the card where the words begin, so they stay easy to read.
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF0D1715)), startY = h * 0.55f, endY = h * 1.15f), topLeft = Offset(0f, 0f), size = Size(w, h * 1.15f))
    }
}

/** "● Step 2 of 3" over the title: the dot and the words in the state's colour. */
@Composable
fun StateChip(text: String, tone: ChipTone) {
    val (fill, ink, dot) = when (tone) {
        ChipTone.NEUTRAL -> Triple(Color.White.copy(alpha = 0.07f), Color(0xFFD3DED9), Color(0xFFD3DED9))
        ChipTone.ALERT -> Triple(Dash.Orange.copy(alpha = 0.14f), Dash.OrangeLight, Dash.Orange)
        ChipTone.SEARCH -> Triple(Dash.Teal.copy(alpha = 0.14f), Dash.Teal, Dash.Teal)
        ChipTone.LIVE -> Triple(StatusGreen.copy(alpha = 0.16f), StatusGreen, StatusGreen)
    }
    Row(
        Modifier.height(26.dp).clip(RoundedCornerShape(13.dp)).background(fill).padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(dot, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(text, color = ink, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold), maxLines = 1)
    }
}

/** Ready and Live stay green whatever the accent, like a dashboard lamp. */
val StatusGreen = Color(0xFF4ADE80)

/** How the main button looks: green to go on, orange to fix something, quiet to stop. */
enum class CtaStyle { LIVE, ALERT, QUIET }

/** Home's main button: a full-width pill with an icon and a divider on the left, the label, a chevron. */
@Composable
fun PillCtaButton(text: String, icon: Painter, style: CtaStyle, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(30.dp)
    val ink = when (style) {
        CtaStyle.LIVE -> Dash.OnEmerald
        CtaStyle.ALERT -> Dash.OnAmber
        CtaStyle.QUIET -> Dash.Text
    }
    val glow = when (style) {
        CtaStyle.LIVE -> Dash.Emerald
        CtaStyle.ALERT -> Dash.Orange
        CtaStyle.QUIET -> null
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(if (glow != null) Modifier.shadow(28.dp, shape, ambientColor = glow.copy(alpha = 0.35f), spotColor = glow.copy(alpha = 0.35f)) else Modifier)
            .clip(shape)
            .background(
                when (style) {
                    CtaStyle.LIVE -> Brush.horizontalGradient(listOf(Dash.Emerald, Dash.EmeraldLight))
                    CtaStyle.ALERT -> Brush.horizontalGradient(listOf(Dash.Orange, Dash.OrangeLight))
                    CtaStyle.QUIET -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.08f)))
                },
            )
            .then(if (style != CtaStyle.QUIET) Modifier.border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.Transparent)), shape) else Modifier.border(1.dp, Dash.CardBorder, shape))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Box(Modifier.width(1.dp).height(22.dp).background(ink.copy(alpha = 0.25f)))
        Text(
            text,
            color = ink,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold),
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
    }
}

/** A heading over a Home group: a small icon in the accent and a bold name. */
@Composable
fun HomeSectionTitle(icon: Painter, text: String) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = Dash.Emerald, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = Dash.Text, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold))
    }
}

/**
 * One way to show the car screen: an icon on a tile, the name and a few words. The chosen one is
 * edged and lit in the accent with a check in its corner; [attention] puts an amber dot on the tile.
 */
@Composable
fun ModeCard(icon: Painter, label: String, sub: String, selected: Boolean, attention: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val still = rememberReducedMotion()
    val edge by animateColorAsState(if (selected) Dash.Emerald else Dash.CardBorder, tween(if (still) 0 else Dash.Motion.MEDIUM), label = "modeEdge")
    Box(
        modifier
            .heightIn(min = 84.dp)
            .then(if (selected) Modifier.shadow(22.dp, shape, ambientColor = Dash.Emerald.copy(alpha = 0.25f), spotColor = Dash.Emerald.copy(alpha = 0.25f)) else Modifier)
            .clip(shape)
            .background(
                if (selected) Brush.verticalGradient(listOf(Dash.Emerald.copy(alpha = 0.14f), Dash.Emerald.copy(alpha = 0.04f)))
                else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.035f), Color.White.copy(alpha = 0.035f))),
            )
            .border(if (selected) 1.5.dp else 1.dp, edge, shape)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box {
                Box(
                    Modifier.size(34.dp).background(if (selected) Dash.Emerald else Color.White.copy(alpha = 0.06f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = if (selected) Dash.OnEmerald else Color(0xFFDCE5E1), modifier = Modifier.size(19.dp))
                }
                if (attention) Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(10.dp).background(Dash.Amber, CircleShape))
            }
            Spacer(Modifier.height(6.dp))
            Text(label, color = Dash.Text, style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = Dash.HomeMuted, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp).size(18.dp).background(Dash.Emerald, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = Dash.OnEmerald, modifier = Modifier.size(12.dp))
            }
        }
    }
}

/**
 * The picture before connecting, on one row: a play ring, the name and what the choice means, and the
 * choices always in sight on the right.
 */
@Composable
fun QualityCard(title: String, hint: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = 0.04f))
            .border(1.dp, Dash.CardBorder, shape)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).border(1.5.dp, Color(0xFFC7D3CE), CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(dev.caraalink.R.drawable.ic_play), contentDescription = null, tint = Color(0xFFC7D3CE), modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Dash.Text, style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1)
            Text(hint, color = Dash.HomeMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.widthIn(max = 168.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.30f)).padding(4.dp),
        ) {
            options.forEachIndexed { i, option ->
                val on = i == selected
                Box(
                    Modifier
                        .weight(1f, fill = false)
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (on) Color.White.copy(alpha = 0.12f) else Color.Transparent)
                        .semantics { this.selected = on }
                        .clickable(role = Role.Tab) { if (!on) onSelect(i) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(option, color = if (on) Dash.Text else Dash.HomeMuted, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1)
                }
            }
        }
    }
}
