package dev.caraalink.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R

/**
 * Colours from docs/design-system/aa-bridge-xl7 (UI UX Pro Max, "Smart Home/IoT Dashboard": dark slate,
 * status green). Always dark: green when things are fine, amber when something needs the driver.
 * Danger and the control border are lightened from the generated palette to reach 4.5:1 and 3:1 on cards.
 */
object Dash {
    val Background = Color(0xFF0F172A)
    val Tile = Color(0xFF1B2336)
    /** Decorative edge between a card and the page; not a control outline. */
    val TileBorder = Color(0xFF273449)
    /** Outline of something you can press (3.3:1 on a card). */
    val ControlBorder = Color(0xFF64748B)
    val Track = Color(0xFF272F42)
    val Accent = Color(0xFF22C55E)
    val AccentAlt = Color(0xFF4ADE80)
    val OnAccent = Color(0xFF0F172A)
    val Amber = Color(0xFFFBBF24)
    val Orange = Color(0xFFF97316)
    val OnAmber = Color(0xFF1A0F02)
    val Danger = Color(0xFFF87171)
    val Text = Color(0xFFF8FAFC)
    val Muted = Color(0xFF94A3B8)
    /** An indicator that is off: visibly dim, its label stays [Muted] so it can still be read. */
    val LampOff = Color(0xFF475569)
    val GlowAccent = Color(0xFF0F2A24)
    val GlowAmber = Color(0xFF2A1F10)
    val GlowIdle = Color(0xFF131D33)

    /** Spacing scale of the design system (4/8 dp grid). */
    object Space {
        val xs = 4.dp
        val sm = 8.dp
        val md = 16.dp
        val lg = 24.dp
        val xl = 32.dp
        val xxl = 48.dp
    }

    /** Durations for the few transitions there are; short, since the app is glanced at. */
    object Motion {
        const val SHORT = 150
        const val MEDIUM = 250
    }
}

@OptIn(ExperimentalTextApi::class)
private fun jakarta(weight: FontWeight) =
    Font(R.font.plus_jakarta_sans, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

/** Plus Jakarta Sans, one variable file (OFL, docs/licenses), cut at the weights the app uses. */
val Jakarta = FontFamily(
    jakarta(FontWeight.Normal),
    jakarta(FontWeight.Medium),
    jakarta(FontWeight.SemiBold),
    jakarta(FontWeight.Bold),
    jakarta(FontWeight.ExtraBold),
)

private val Scheme = darkColorScheme(
    primary = Dash.Accent, onPrimary = Dash.OnAccent,
    primaryContainer = Dash.GlowAccent, onPrimaryContainer = Color(0xFFBBF7D0),
    secondary = Dash.AccentAlt, onSecondary = Dash.OnAccent,
    tertiary = Dash.Amber, onTertiary = Dash.OnAmber,
    tertiaryContainer = Dash.GlowAmber, onTertiaryContainer = Color(0xFFFDE68A),
    error = Dash.Danger, onError = Dash.OnAccent,
    background = Dash.Background, onBackground = Dash.Text,
    surface = Dash.Background, onSurface = Dash.Text,
    surfaceVariant = Dash.Track, onSurfaceVariant = Dash.Muted,
    surfaceContainerLowest = Color(0xFF0B1222), surfaceContainerLow = Color(0xFF141D30),
    surfaceContainer = Dash.Tile, surfaceContainerHigh = Color(0xFF222C42), surfaceContainerHighest = Color(0xFF29344C),
    outline = Dash.ControlBorder, outlineVariant = Dash.TileBorder,
)

private fun style(size: Int, line: Int, weight: FontWeight, tracking: Float = 0f) =
    TextStyle(fontFamily = Jakarta, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.sp)

/** The design system's 12/14/16/18/24/32 scale on Material's roles; body text is 16 sp. */
private val Type = Typography(
    displaySmall = style(32, 40, FontWeight.ExtraBold),
    headlineLarge = style(32, 40, FontWeight.ExtraBold),
    headlineMedium = style(28, 36, FontWeight.ExtraBold),
    headlineSmall = style(24, 32, FontWeight.Bold),
    titleLarge = style(20, 28, FontWeight.Bold),
    titleMedium = style(18, 24, FontWeight.Bold),
    titleSmall = style(16, 24, FontWeight.SemiBold),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 20, FontWeight.Normal),
    bodySmall = style(12, 16, FontWeight.Normal),
    labelLarge = style(16, 24, FontWeight.Bold),
    labelMedium = style(14, 20, FontWeight.SemiBold),
    labelSmall = style(12, 16, FontWeight.Bold, tracking = 1f),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun AaBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Type, shapes = Corners, content = content)
}
