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
import dev.caraalink.ui.theme.Dash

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
                Icon(icon, contentDescription = null, tint = if (done) start else end, modifier = Modifier.size(52.dp))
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
fun SegmentedPicker(options: List<Segment>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, height: Dp = 52.dp, accent: Color = Dash.AccentAlt) {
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
                    .weight(1f)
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
                    style = MaterialTheme.typography.labelMedium,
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
fun ActionNote(icon: Painter, title: String, body: String, action: String, tint: Color, onClick: () -> Unit) {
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
            Text(body, color = Dash.Muted, style = MaterialTheme.typography.bodySmall, maxLines = 2,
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

/** The card that holds Home's dial, what is going on, the steps and the main action. */
@Composable
fun StatusCard(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile.copy(alpha = 0.85f))
            .border(1.dp, Dash.TileBorder, shape)
            .padding(horizontal = Dash.Space.md, vertical = Dash.Space.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

/** "ON THE CAR SCREEN": a small spaced capital heading over a group. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        color = Dash.Muted,
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = androidx.compose.ui.unit.TextUnit(1.2f, androidx.compose.ui.unit.TextUnitType.Sp)),
        modifier = modifier.fillMaxWidth().padding(start = 4.dp, bottom = Dash.Space.sm),
    )
}

/** One choice among [ModeTiles]: its icon, name, and a dot when it needs something first. */
data class ModeTile(val icon: Painter, val label: String, val attention: Boolean = false)

/**
 * What the car shows, as square tiles: the chosen one outlined and lit in the accent, the others still
 * readable at a glance (the mockup's dim grey was too faint for a dashboard).
 */
@Composable
fun ModeTiles(tiles: List<ModeTile>, selected: Int, onSelect: (Int) -> Unit, accent: Color = Dash.Accent) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dash.Space.sm)) {
        tiles.forEachIndexed { i, tile ->
            val on = i == selected
            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 76.dp)
                    .clip(shape)
                    .background(if (on) accent.copy(alpha = 0.12f) else Dash.Tile.copy(alpha = 0.85f))
                    .border(if (on) 1.5.dp else 1.dp, if (on) accent else Dash.TileBorder, shape)
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .semantics { this.selected = on }
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box {
                    Box(
                        Modifier.size(36.dp).background(
                            if (on) Brush.linearGradient(listOf(accent, Dash.Teal)) else Brush.linearGradient(listOf(Dash.Track, Dash.Track)),
                            RoundedCornerShape(10.dp),
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(tile.icon, contentDescription = null, tint = if (on) Dash.OnAccent else Dash.Text, modifier = Modifier.size(20.dp))
                    }
                    if (tile.attention) {
                        Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(10.dp).background(Dash.Amber, CircleShape))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    tile.label,
                    color = if (on) Dash.Text else Dash.Text.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    // "Android Auto" and "Phone screen" wrap rather than lose their second word.
                    maxLines = 2,
                    lineHeight = androidx.compose.ui.unit.TextUnit(15f, androidx.compose.ui.unit.TextUnitType.Sp),
                )
            }
        }
    }
}

/** A labelled setting on one card row: the name on the left, the control on the right. */
@Composable
fun SettingRow(label: String, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Tile.copy(alpha = 0.85f))
            .border(1.dp, Dash.TileBorder, shape)
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Dash.Text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        content()
    }
}

/**
 * Server → Hotspot → Car as small pills joined by short lines (Home's status card): a tick when done, a
 * lit dot and an outline for the step in hand, a hollow dot for what comes later. A third of
 * [StepTrack]'s height, so the dial keeps its room on one screen.
 */
@Composable
fun StepChips(steps: List<Step>, accent: Color, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        steps.forEachIndexed { i, step ->
            if (i > 0) Box(Modifier.width(10.dp).height(1.5.dp).background(Dash.TileBorder))
            val shape = RoundedCornerShape(50)
            val (ink, edge) = when (step.state) {
                StepState.DONE -> accent to Color.Transparent
                StepState.ACTIVE -> Dash.Text to accent
                StepState.PENDING -> Dash.Muted to Color.Transparent
            }
            Row(
                Modifier
                    .clip(shape)
                    .background(if (step.state == StepState.PENDING) Color.Transparent else Dash.Glass)
                    .border(1.dp, if (edge == Color.Transparent) Dash.Hairline else edge, shape)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .semantics(mergeDescendants = true) { stateDescription = step.status },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (step.state) {
                    StepState.DONE -> Icon(Icons.Rounded.Check, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                    StepState.ACTIVE -> Box(Modifier.size(8.dp).background(accent, CircleShape))
                    StepState.PENDING -> Box(Modifier.size(8.dp).border(1.5.dp, Dash.Muted, CircleShape))
                }
                Spacer(Modifier.width(6.dp))
                Text(step.name, color = ink, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}
