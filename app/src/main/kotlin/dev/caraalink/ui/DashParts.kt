package dev.caraalink.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.caraalink.R
import dev.caraalink.ui.theme.Dash

enum class RingMode { IDLE, SPIN, FULL, ALERT }

/** The page behind the status: flat slate with a faint tint of the status colour near the top. */
fun Modifier.dashGlow(glow: Color): Modifier = background(Dash.Background).drawBehind {
    drawRect(Brush.radialGradient(listOf(glow, Dash.Background), center = Offset(size.width / 2, size.height * 0.25f), radius = size.width * 0.9f))
}

/** The status ring: spins while searching, fills and breathes when connected, turns amber when it needs the driver. */
@Composable
fun StatusRing(mode: RingMode, icon: Painter, label: String, modifier: Modifier = Modifier, size: Dp = 160.dp) {
    val still = rememberReducedMotion()
    val motion = rememberInfiniteTransition(label = "ring")
    val spin by motion.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "spin")
    val pulse by motion.animateFloat(0.6f, 1f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "breath")
    // With animations removed system-wide the ring holds still: the searching arc parks at the top.
    val angle = if (still) -90f else spin
    val breath = if (still) 1f else pulse
    val colors = if (mode == RingMode.ALERT) listOf(Dash.Amber, Dash.Orange, Dash.Amber) else listOf(Dash.Accent, Dash.AccentAlt, Dash.Accent)
    val labelColor = when (mode) {
        RingMode.IDLE -> Dash.Muted
        RingMode.ALERT -> Dash.Amber
        else -> Dash.Accent
    }
    // One element for TalkBack: the label says the state, the drawing adds nothing.
    Box(modifier.size(size).clearAndSetSemantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = 10.dp.toPx()
            val inset = 12.dp.toPx()
            val arcSize = androidx.compose.ui.geometry.Size(this.size.width - inset * 2, this.size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            drawArc(Dash.Track, 0f, 360f, false, topLeft, arcSize, style = Stroke(width))
            if (mode == RingMode.IDLE) return@Canvas
            val brush = Brush.sweepGradient(colors)
            val sweep = if (mode == RingMode.SPIN) 95f else 360f
            rotate(if (mode == RingMode.SPIN) angle else -90f) {
                // A single soft halo under the stroke; the flat style keeps effects to this one.
                drawArc(brush, 0f, sweep, false, topLeft, arcSize, alpha = 0.22f * breath, style = Stroke(width * 2.4f, cap = StrokeCap.Round))
                drawArc(brush, 0f, sweep, false, topLeft, arcSize, style = Stroke(width, cap = StrokeCap.Round))
            }
        }
        // Kept inside the ring's hole: with a large system font the label wraps instead of crossing the stroke.
        Column(Modifier.padding(horizontal = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, tint = if (mode == RingMode.IDLE) Dash.Muted else Dash.Text, modifier = Modifier.size(44.dp))
            Spacer(Modifier.height(Dash.Space.sm))
            Text(label.uppercase(), color = labelColor, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2)
        }
    }
}

/**
 * True when the user removed animations (Accessibility → Remove animations, or animator scale 0).
 * Compose's own transitions do not read that setting, so looping motion checks it here.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        android.provider.Settings.Global.getFloat(resolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

enum class Lamp { ON, OFF, ALERT }

/** One indicator light, like a car's instrument cluster: green when fine, amber when it needs the driver, dim when off. */
@Composable
fun Telltale(icon: Painter, label: String, lamp: Lamp) {
    val color = when (lamp) {
        Lamp.ON -> Dash.Accent
        Lamp.ALERT -> Dash.Amber
        Lamp.OFF -> Dash.LampOff
    }
    val state = stringResource(
        when (lamp) {
            Lamp.ON -> R.string.lamp_on
            Lamp.OFF -> R.string.lamp_off
            Lamp.ALERT -> R.string.lamp_alert
        },
    )
    Column(
        Modifier.semantics(mergeDescendants = true) { stateDescription = state },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(48.dp).drawBehind {
                if (lamp != Lamp.OFF) drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.25f), Color.Transparent)))
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        }
        // The label stays readable when the lamp is off; the dim icon already says "off".
        Text(label.uppercase(), color = Dash.Muted, style = MaterialTheme.typography.labelSmall)
    }
}

/** The main action: solid status green with dark text. */
@Composable
fun GlowButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    SolidButton(text, onClick, Dash.Accent, Dash.OnAccent, modifier)

/** The main action when something needs the driver. */
@Composable
fun AmberButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    SolidButton(text, onClick, Dash.Amber, Dash.OnAmber, modifier)

@Composable
private fun SolidButton(text: String, onClick: () -> Unit, fill: Color, ink: Color, modifier: Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(fill)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Dash.Space.md, vertical = Dash.Space.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = ink, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

/** Two-way choice in one pill, e.g. Android Auto | Layar HP; [selected] is 0 or 1. */
@Composable
fun ModeToggle(left: String, right: String, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) =
    ChoiceRow(listOf(left, right), selected, onSelect, modifier)

/** A few choices in one pill; [selected] is the index that is on. */
@Composable
fun ChoiceRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(MaterialTheme.shapes.medium)
            .border(BorderStroke(1.dp, Dash.ControlBorder), MaterialTheme.shapes.medium)
            .padding(Dash.Space.xs),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val fill by animateColorAsState(if (on) Dash.Accent.copy(alpha = 0.18f) else Color.Transparent, tween(Dash.Motion.SHORT), label = "choice")
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(fill)
                    .semantics { this.selected = on }
                    .clickable(role = Role.Tab) { if (!on) onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (on) Dash.Accent else Dash.Muted,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    modifier = Modifier.padding(horizontal = Dash.Space.xs),
                )
            }
        }
    }
}

/** The quiet secondary action under the main one; at least 48 dp tall to hit. */
@Composable
fun DashLink(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Dash.Space.md, vertical = Dash.Space.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Dash.Accent, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
    }
}

/** The author's name, under the wordmark and at the foot of Settings. */
@Composable
fun Byline(modifier: Modifier = Modifier) {
    // The build in every screenshot a user sends.
    Text(
        "${stringResource(R.string.made_by)} · v${dev.caraalink.BuildConfig.VERSION_NAME} (${dev.caraalink.BuildConfig.GIT_SHA})",
        modifier, color = Dash.Muted, style = MaterialTheme.typography.bodySmall,
    )
}

/** "AA BRIDGE" wordmark with the settings gear. */
@Composable
fun DashTopBar(onOpenSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = Dash.Space.lg, end = Dash.Space.sm, top = Dash.Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(stringResource(R.string.app_name).uppercase(), color = Dash.Accent, style = MaterialTheme.typography.labelSmall)
            Byline()
        }
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.settings), tint = Dash.Accent)
        }
    }
}
