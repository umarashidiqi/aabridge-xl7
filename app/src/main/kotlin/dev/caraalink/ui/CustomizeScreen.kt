package dev.caraalink.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.text.style.TextAlign
import kotlin.math.roundToInt
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.caraalink.R
import dev.caraalink.aa.AaLook
import dev.caraalink.aa.AaReconnectBus
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Brush
import dev.caraalink.ui.theme.AccentPalette

/** What the driver can change about Android Auto on the car: size, theme, name, apps and wallpaper. */
@Composable
fun CustomizeScreen(onBack: () -> Unit, onDonate: () -> Unit) {
    val context = LocalContext.current
    // Size and name are part of the session's opening handshake, so a running one reconnects.
    val reconnect = {
        AaReconnectBus.onVideoSettingsChanged?.let {
            Toast.makeText(context, R.string.look_reconnecting, Toast.LENGTH_SHORT).show()
            it()
        }
    }
    SubScreen(stringResource(R.string.look_title), onBack) {
        Section(R.string.car_apps_title, R.string.car_apps_hint) {
            CarAppsSettings()
        }
        Section(R.string.look_size, R.string.look_size_hint) {
            var size by remember { mutableStateOf(AppSettings.aaUiSize(context)) }
            val sizes = AaLook.UiSize.entries
            ChoiceRow(
                listOf(R.string.look_size_small, R.string.look_size_normal, R.string.look_size_large, R.string.look_size_xlarge)
                    .map { stringResource(it) },
                selected = sizes.indexOf(size),
                onSelect = { i ->
                    size = sizes[i]
                    AppSettings.setAaUiSize(context, size)
                    reconnect()
                },
            )
        }
        Section(R.string.look_driver, R.string.look_driver_hint) {
            var right by remember { mutableStateOf(AppSettings.aaDriverRight(context)) }
            ChoiceRow(
                listOf(stringResource(R.string.look_driver_left), stringResource(R.string.look_driver_right)),
                selected = if (right) 1 else 0,
                onSelect = { i ->
                    right = i == 1
                    AppSettings.setAaDriverRight(context, right)
                    reconnect()
                },
            )
        }
        Section(R.string.look_split, R.string.look_split_hint) {
            var split by remember { mutableStateOf(AppSettings.splitMode(context)) }
            val modes = AppSettings.SplitMode.entries
            ChoiceRow(
                listOf(R.string.look_split_off, R.string.look_split_aa_left, R.string.look_split_aa_right)
                    .map { stringResource(it) },
                selected = modes.indexOf(split),
                onSelect = { i ->
                    split = modes[i]
                    AppSettings.setSplitMode(context, split)
                    reconnect()
                },
            )
        }
        Section(R.string.look_prayer, R.string.look_prayer_hint) {
            var prayer by remember { mutableStateOf(AppSettings.panelPrayer(context)) }
            ChoiceRow(
                listOf(stringResource(R.string.look_prayer_off), stringResource(R.string.look_prayer_on)),
                selected = if (prayer) 1 else 0,
                onSelect = { i ->
                    prayer = i == 1
                    AppSettings.setPanelPrayer(context, prayer)
                },
            )
        }
        Section(R.string.look_sites, R.string.look_sites_hint) {
            var sites by remember { mutableStateOf(AppSettings.panelSites(context)) }
            ChoiceRow(
                listOf(stringResource(R.string.look_sites_off), stringResource(R.string.look_sites_on)),
                selected = if (sites) 1 else 0,
                onSelect = { i ->
                    sites = i == 1
                    AppSettings.setPanelSites(context, sites)
                },
            )
        }
        Section(R.string.look_weather, R.string.look_weather_hint) {
            var weather by remember { mutableStateOf(AppSettings.panelWeather(context)) }
            ChoiceRow(
                listOf(stringResource(R.string.look_prayer_off), stringResource(R.string.look_prayer_on)),
                selected = if (weather) 1 else 0,
                onSelect = { i ->
                    weather = i == 1
                    AppSettings.setPanelWeather(context, weather)
                },
            )
        }
        Section(R.string.look_odd_even, R.string.look_odd_even_hint) {
            var plate by remember { mutableStateOf(AppSettings.oddEvenPlate(context).orEmpty()) }
            val focus = LocalFocusManager.current
            OutlinedTextField(
                value = plate,
                onValueChange = { plate = it.uppercase().take(12); AppSettings.setOddEvenPlate(context, plate) },
                singleLine = true,
                placeholder = { Text("B 1234 XYZ", color = Dash.Muted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Dash.Accent,
                    unfocusedBorderColor = Dash.Accent.copy(alpha = 0.35f),
                    focusedTextColor = Dash.Text,
                    unfocusedTextColor = Dash.Text,
                    cursorColor = Dash.Accent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Section(R.string.look_theme, R.string.look_theme_hint) {
            var theme by remember { mutableStateOf(AppSettings.aaTheme(context)) }
            val themes = AaLook.Theme.entries
            ChoiceRow(
                listOf(R.string.look_theme_sun, R.string.look_theme_phone, R.string.look_theme_day, R.string.look_theme_night)
                    .map { stringResource(it) },
                selected = themes.indexOf(theme),
                onSelect = { i ->
                    theme = themes[i]
                    AppSettings.setAaTheme(context, theme)
                },
            )
        }
        Section(R.string.accent_title, R.string.accent_hint) {
            AccentPicker(onDonate)
        }
        Section(R.string.look_color, R.string.look_color_hint) {
            var color by remember { mutableStateOf(AppSettings.carColor(context)) }
            // Saved and pushed to the car on every step, so the change shows while the slider moves.
            val update = { c: AaLook.Color ->
                color = c
                AppSettings.setCarColor(context, c)
                AaReconnectBus.onCarColorChanged?.invoke()
            }
            ColorSlider(R.string.look_color_brightness, color.brightness, -50..50) { update(color.copy(brightness = it)) }
            ColorSlider(R.string.look_color_contrast, color.contrast, 50..150) { update(color.copy(contrast = it)) }
            ColorSlider(R.string.look_color_red, color.red, 50..150) { update(color.copy(red = it)) }
            ColorSlider(R.string.look_color_green, color.green, 50..150) { update(color.copy(green = it)) }
            ColorSlider(R.string.look_color_blue, color.blue, 50..150) { update(color.copy(blue = it)) }
            if (!color.isNeutral) {
                Spacer(Modifier.height(8.dp))
                DashLink(stringResource(R.string.look_color_reset)) { update(AaLook.Color()) }
            }
        }
        Section(R.string.look_name, R.string.look_name_hint) {
            var name by remember { mutableStateOf(AppSettings.aaDisplayName(context)) }
            var saved by remember { mutableStateOf(name) }
            val focus = LocalFocusManager.current
            // Saved when the field loses focus or Done is tapped, not per keystroke: each save reconnects.
            val save = {
                val clean = AaLook.cleanName(name, context.getString(R.string.car_default))
                name = clean
                if (clean != saved) {
                    saved = clean
                    AppSettings.setAaDisplayName(context, clean)
                    reconnect()
                }
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(AaLook.NAME_MAX) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Dash.Accent,
                    unfocusedBorderColor = Dash.Accent.copy(alpha = 0.35f),
                    focusedTextColor = Dash.Text,
                    unfocusedTextColor = Dash.Text,
                    cursorColor = Dash.Accent,
                ),
                modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused) save() },
            )
        }
        Section(R.string.look_apps, R.string.look_apps_hint) {
            PathHint(listOf("Display", "Customise launcher"))
            Spacer(Modifier.height(8.dp))
            PathHint(listOf("Display", "Wallpaper"))
            Spacer(Modifier.height(16.dp))
            GlowButton(stringResource(R.string.look_open_aa), { AndroidAutoServer.openSettings(context) })
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: Int, hint: Int, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .padding(16.dp),
    ) {
        Text(stringResource(title), color = Dash.Text, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(hint), color = Dash.Muted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

/** One labelled slider over whole steps; the label shows the value so a setting can be noted down. */
@Composable
private fun ColorSlider(label: Int, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), color = Dash.Text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(84.dp))
        Slider(
            value = value.toFloat(),
            onValueChange = { v -> v.roundToInt().let { if (it != value) onChange(it) } },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = SliderDefaults.colors(thumbColor = Dash.Accent, activeTrackColor = Dash.Accent),
            modifier = Modifier.weight(1f),
        )
        Text(value.toString(), color = Dash.Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
    }
}

/** The menu path to tap in Android Auto's settings, as chips: Display → Wallpaper. */
@Composable
private fun PathHint(steps: List<String>) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed { i, step ->
            if (i > 0) Text("→", color = Dash.Muted, style = MaterialTheme.typography.bodyLarge)
            Text(
                step,
                color = if (i == steps.lastIndex) Dash.Accent else Dash.Text,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Dash.Accent.copy(alpha = if (i == steps.lastIndex) 0.15f else 0.06f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

/** The accent swatches: green for everyone, the rest with a lock until this phone has donated. */
@Composable
private fun AccentPicker(onDonate: () -> Unit) {
    val context = LocalContext.current
    val names = mapOf(
        AccentPalette.GREEN to R.string.accent_green,
        AccentPalette.OCEAN to R.string.accent_ocean,
        AccentPalette.VIOLET to R.string.accent_violet,
        AccentPalette.GOLD to R.string.accent_gold,
        AccentPalette.MERAH_PUTIH to R.string.accent_merah_putih,
    )
    var chosen by remember { mutableStateOf(AccentPalette.chosen(context)) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        AccentPalette.entries.forEach { palette ->
            val usable = AccentPalette.canUse(context, palette)
            val selected = palette == AccentPalette.current
            Column(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        if (usable) {
                            chosen = palette
                            AccentPalette.choose(context, palette)
                            Toast.makeText(context, R.string.accent_next_drive, Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, R.string.accent_locked, Toast.LENGTH_LONG).show()
                            onDonate()
                        }
                    }
                    .padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(palette.main, palette.end)))
                        .border(if (selected) 3.dp else 1.dp, if (selected) Dash.Text else Dash.TileBorder, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!usable) Icon(Icons.Rounded.Lock, null, tint = Dash.OnAccent, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text(stringResource(names.getValue(palette)), color = if (selected) Dash.Text else Dash.Muted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    if (chosen != AccentPalette.current && !AccentPalette.canUse(context, chosen)) {
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.accent_locked), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
    }
}
