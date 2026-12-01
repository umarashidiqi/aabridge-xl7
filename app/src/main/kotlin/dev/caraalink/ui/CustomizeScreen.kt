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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.aa.AaLook
import dev.caraalink.aa.AaReconnectBus
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash

/** What the driver can change about Android Auto on the car: size, theme, name, apps and wallpaper. */
@Composable
fun CustomizeScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    // Size and name are part of the session's opening handshake, so a running one reconnects.
    val reconnect = {
        AaReconnectBus.onVideoSettingsChanged?.let {
            Toast.makeText(context, R.string.look_reconnecting, Toast.LENGTH_SHORT).show()
            it()
        }
    }
    SubScreen(stringResource(R.string.look_title), onBack) {
        Section(R.string.look_source, R.string.look_source_hint) {
            var source by remember { mutableStateOf(AppSettings.aaSource(context)) }
            ChoiceRow(
                listOf(stringResource(R.string.look_source_google), stringResource(R.string.look_source_gearslip)),
                selected = if (source == AppSettings.AaSource.GEARSLIP) 1 else 0,
                onSelect = { i ->
                    source = if (i == 1) AppSettings.AaSource.GEARSLIP else AppSettings.AaSource.GOOGLE
                    AppSettings.setAaSource(context, source)
                    reconnect()
                },
            )
            if (source == AppSettings.AaSource.GEARSLIP && !AndroidAutoServer.gearslipInstalled(context)) {
                Spacer(Modifier.height(10.dp))
                GlowButton(stringResource(R.string.look_source_download), {
                    context.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(AndroidAutoServer.GEARSLIP_DOWNLOAD))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                })
            }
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
                Spacer(Modifier.height(6.dp))
                DashLink(stringResource(R.string.look_color_reset)) { update(AaLook.Color()) }
            }
        }
        Section(R.string.look_name, R.string.look_name_hint) {
            var name by remember { mutableStateOf(AppSettings.aaDisplayName(context)) }
            var saved by remember { mutableStateOf(name) }
            val focus = LocalFocusManager.current
            // Saved when the field loses focus or Done is tapped, not per keystroke: each save reconnects.
            val save = {
                val clean = AaLook.cleanName(name, context.getString(R.string.car_model))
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
                    focusedBorderColor = Dash.Teal,
                    unfocusedBorderColor = Dash.Teal.copy(alpha = 0.35f),
                    focusedTextColor = Dash.Text,
                    unfocusedTextColor = Dash.Text,
                    cursorColor = Dash.Teal,
                ),
                modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused) save() },
            )
        }
        Section(R.string.look_apps, R.string.look_apps_hint) {
            PathHint(listOf("Display", "Customise launcher"))
            Spacer(Modifier.height(8.dp))
            PathHint(listOf("Display", "Wallpaper"))
            Spacer(Modifier.height(14.dp))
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
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .padding(16.dp),
    ) {
        Text(stringResource(title), color = Dash.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(hint), color = Dash.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

/** One labelled slider over whole steps; the label shows the value so a setting can be noted down. */
@Composable
private fun ColorSlider(label: Int, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), color = Dash.Text, fontSize = 13.sp, modifier = Modifier.width(84.dp))
        Slider(
            value = value.toFloat(),
            onValueChange = { v -> v.roundToInt().let { if (it != value) onChange(it) } },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = SliderDefaults.colors(thumbColor = Dash.Teal, activeTrackColor = Dash.Teal),
            modifier = Modifier.weight(1f),
        )
        Text(value.toString(), color = Dash.Muted, fontSize = 12.sp, modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
    }
}

/** The menu path to tap in Android Auto's settings, as chips: Display → Wallpaper. */
@Composable
private fun PathHint(steps: List<String>) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed { i, step ->
            if (i > 0) Text("→", color = Dash.Muted, fontSize = 16.sp)
            Text(
                step,
                color = if (i == steps.lastIndex) Dash.Teal else Dash.Text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Dash.Teal.copy(alpha = if (i == steps.lastIndex) 0.15f else 0.06f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}
