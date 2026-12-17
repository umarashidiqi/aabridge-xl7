package dev.caraalink.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.preference.PreferenceManager
import dev.caraalink.donation.Donation

/**
 * The accent the app and the car panel are drawn in. Green is everyone's; the others thank a donor.
 * [main] fills buttons and the speed arc, [light] is its text tint, [end] closes the gradients and
 * [glow] is the dark wash behind Home.
 */
enum class AccentPalette(val key: String, val main: Color, val light: Color, val end: Color, val glow: Color, val donorOnly: Boolean) {
    GREEN("green", Color(0xFF22C55E), Color(0xFF4ADE80), Color(0xFF2DD4BF), Color(0xFF0A2A1E), donorOnly = false),
    OCEAN("ocean", Color(0xFF38BDF8), Color(0xFF7DD3FC), Color(0xFF818CF8), Color(0xFF0A1E2E), donorOnly = true),
    VIOLET("violet", Color(0xFFA78BFA), Color(0xFFC4B5FD), Color(0xFFF472B6), Color(0xFF1E1236), donorOnly = true),
    GOLD("gold", Color(0xFFF59E0B), Color(0xFFFCD34D), Color(0xFFFB923C), Color(0xFF2A1E08), donorOnly = true),
    MERAH_PUTIH("merah_putih", Color(0xFFEF4444), Color(0xFFFCA5A5), Color(0xFFF8FAFC), Color(0xFF2A0E0E), donorOnly = true);

    val mainArgb: Int get() = main.toArgb()
    val lightArgb: Int get() = light.toArgb()
    val endArgb: Int get() = end.toArgb()

    companion object {
        private const val KEY = "accent"

        private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

        /** Told when the colour changes, for views drawn outside Compose (the car's screens). */
        fun addListener(listener: () -> Unit) { listeners += listener }
        fun removeListener(listener: () -> Unit) { listeners -= listener }

        /** What is drawn now; Compose redraws when it changes. */
        var current by mutableStateOf(GREEN)
            private set

        fun chosen(context: Context): AccentPalette {
            val key = PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, null)
            return entries.firstOrNull { it.key == key } ?: GREEN
        }

        /** A donor colour only while this phone is unlocked (or the build has no donation gate). */
        fun allowed(palette: AccentPalette, unlocked: Boolean, gateOn: Boolean): Boolean =
            !palette.donorOnly || unlocked || !gateOn

        fun canUse(context: Context, palette: AccentPalette): Boolean =
            allowed(palette, Donation.isUnlocked(context), Donation.enabled)

        fun choose(context: Context, palette: AccentPalette) {
            PreferenceManager.getDefaultSharedPreferences(context).edit().putString(KEY, palette.key).apply()
            apply(context)
        }

        /** At start and after an unlock: the chosen colour if this phone may use it, green otherwise. */
        fun apply(context: Context) {
            val was = current
            current = chosen(context).takeIf { canUse(context, it) } ?: GREEN
            if (current != was) listeners.forEach { it() }
            // The home screen widget draws in the accent too.
            dev.caraalink.service.ConnectWidget.refresh(context)
        }
    }
}
