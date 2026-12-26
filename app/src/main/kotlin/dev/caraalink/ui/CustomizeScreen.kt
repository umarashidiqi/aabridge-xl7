package dev.caraalink.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import dev.caraalink.R
import dev.caraalink.aa.AaLook
import dev.caraalink.aa.AaReconnectBus
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.donation.Donation
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.AccentPalette
import dev.caraalink.ui.theme.Dash
import kotlin.math.roundToInt

/**
 * What the driver can change about Android Auto on the car, after the owner's redesign: a preview, the
 * car (name and steering side), the screen (size, theme, fit, crop, colour), the side panel, the accent
 * colour, and Android Auto's own apps and wallpaper. Apps on the car has its own page ([CarAppsScreen]).
 */
@Composable
fun CustomizeScreen(onBack: () -> Unit, onDonate: () -> Unit, onCarApps: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    // Size, steering side, split and name are part of the session's opening handshake, so a running one reconnects.
    val reconnect = {
        AaReconnectBus.onVideoSettingsChanged?.let {
            Toast.makeText(context, R.string.look_reconnecting, Toast.LENGTH_SHORT).show()
            it()
        }
    }
    var split by remember { mutableStateOf(AppSettings.splitMode(context)) }
    var right by remember { mutableStateOf(AppSettings.aaDriverRight(context)) }
    var name by remember { mutableStateOf(AppSettings.aaDisplayName(context)) }
    var editCar by remember { mutableStateOf(false) }

    SubScreen(stringResource(R.string.look_title), onBack, large = true) {
        // ---- Preview ----
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(20.dp))
                .background(Dash.CardFill).border(1.dp, Dash.CardBorder, RoundedCornerShape(20.dp)).padding(12.dp),
        ) {
            CarPreview(split, right, name)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.Info, null, tint = Dash.HomeMuted, modifier = Modifier.size(14.dp).offset(y = 2.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.look_preview_note), color = Dash.HomeMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(12.dp))

        // ---- My car ----
        SettingsGroup {
            RowFrame(
                title = stringResource(R.string.look_my_car),
                hint = stringResource(R.string.look_my_car_value, name, stringResource(if (right) R.string.look_wheel_right else R.string.look_wheel_left)),
                indent = false,
                modifier = Modifier.clickable(role = Role.Button) { editCar = true },
                icon = painterResource(R.drawable.ic_car),
            ) {
                Text(stringResource(R.string.adv_change), color = Dash.Emerald, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
            }
        }
        if (editCar) {
            CarDialog(name, right, onDismiss = { editCar = false }) { newName, newRight ->
                editCar = false
                val clean = AaLook.cleanName(newName, context.getString(R.string.car_default))
                if (clean == name && newRight == right) return@CarDialog
                name = clean
                right = newRight
                AppSettings.setAaDisplayName(context, clean)
                AppSettings.setAaDriverRight(context, newRight)
                reconnect()
            }
        }

        // ---- Screen ----
        SettingsSection(R.string.look_sec_screen, R.string.look_sec_screen_sub)
        SettingsGroup {
            var size by remember { mutableStateOf(AppSettings.aaUiSize(context)) }
            val sizes = AaLook.UiSize.entries
            PickerBlock(
                R.string.look_size_short, stringResource(R.string.look_size_side),
                listOf(R.string.look_size_small, R.string.look_size_normal, R.string.look_size_large, R.string.look_size_xlarge).map { stringResource(it) },
                sizes.indexOf(size),
            ) { i ->
                size = sizes[i]
                AppSettings.setAaUiSize(context, size)
                reconnect()
            }
            var theme by remember { mutableStateOf(AppSettings.aaTheme(context)) }
            val themes = AaLook.Theme.entries
            val themeSide = listOf(R.string.look_theme_side_sun, R.string.look_theme_side_phone, R.string.look_theme_side_day, R.string.look_theme_side_night)
            PickerBlock(
                R.string.look_theme, stringResource(themeSide[themes.indexOf(theme)]),
                listOf(R.string.look_theme_sun, R.string.look_theme_phone, R.string.look_theme_day, R.string.look_theme_night).map { stringResource(it) },
                themes.indexOf(theme),
            ) { i ->
                theme = themes[i]
                AppSettings.setAaTheme(context, theme)
            }
            var fill by remember { mutableStateOf(prefs.getString("aa_fill_mode", "fit") == "fill") }
            PickerBlock(
                R.string.look_fill, stringResource(if (fill) R.string.look_fill_side_fill else R.string.look_fill_side_fit),
                listOf(stringResource(R.string.look_fill_fit), stringResource(R.string.look_fill_fill)),
                if (fill) 1 else 0,
            ) { i ->
                fill = i == 1
                prefs.edit().putString("aa_fill_mode", if (fill) "fill" else "fit").apply()
            }
            Spacer(Modifier.height(4.dp))
            var crop by remember { mutableStateOf(AppSettings.aaAutoCrop(context)) }
            ToggleRow(stringResource(R.string.adv_crop), stringResource(R.string.look_crop_hint), crop) {
                crop = it
                prefs.edit().putBoolean("aa_auto_crop", it).apply()
                reconnect()
            }
            var fullApps by remember { mutableStateOf(AppSettings.aaFullScreenApps(context)) }
            ToggleRow(stringResource(R.string.look_full_apps), stringResource(R.string.look_full_apps_hint), fullApps) {
                fullApps = it
                prefs.edit().putBoolean("aa_full_apps", it).apply()
                reconnect()
            }
            Line()
            ColorCorrection()
        }

        // ---- Side panel ----
        SettingsSection(R.string.look_sec_panel, R.string.look_sec_panel_sub)
        SettingsGroup {
            val modes = AppSettings.SplitMode.entries
            PickerBlock(
                R.string.look_split, null,
                listOf(R.string.look_split_off, R.string.look_split_aa_left, R.string.look_split_aa_right).map { stringResource(it) },
                modes.indexOf(split),
            ) { i ->
                split = modes[i]
                AppSettings.setSplitMode(context, split)
                reconnect()
            }
            Text(
                stringResource(R.string.look_split_note),
                color = Dash.HomeMuted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
            Line(full = true)
            var prayer by remember { mutableStateOf(AppSettings.panelPrayer(context)) }
            ToggleRow(stringResource(R.string.look_prayer_short), stringResource(R.string.look_prayer_row_hint), prayer, icon = painterResource(R.drawable.ic_moon)) {
                prayer = it
                AppSettings.setPanelPrayer(context, it)
            }
            Line(start = 66)
            var weather by remember { mutableStateOf(AppSettings.panelWeather(context)) }
            ToggleRow(stringResource(R.string.look_weather_short), stringResource(R.string.look_weather_row_hint), weather, icon = painterResource(R.drawable.ic_wx_cloud)) {
                weather = it
                AppSettings.setPanelWeather(context, it)
            }
            Line(start = 66)
            var sites by remember { mutableStateOf(AppSettings.panelSites(context)) }
            ToggleRow(stringResource(R.string.look_sites_short), stringResource(R.string.look_sites_row_hint), sites, icon = painterResource(R.drawable.ic_grid)) {
                sites = it
                AppSettings.setPanelSites(context, it)
            }
            Line(start = 66)
            PlateRow()
            Line(start = 66)
            val appsOn = AppSettings.carAppsOn(context)
            RowFrame(
                title = stringResource(R.string.car_apps_title),
                hint = stringResource(if (appsOn) R.string.look_car_apps_on else R.string.look_car_apps_off),
                indent = false,
                modifier = Modifier.clickable(role = Role.Button, onClick = onCarApps),
                icon = painterResource(R.drawable.ic_apps),
            ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Dash.HomeMuted)
            }
        }

        // ---- Accent ----
        SettingsSection(R.string.accent_title, R.string.look_accent_sub)
        SettingsGroup { AccentPicker(onDonate) }

        // ---- Android Auto's apps and wallpaper ----
        SettingsSection(R.string.look_apps, R.string.look_apps_sub)
        SettingsGroup {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PathRow(stringResource(R.string.look_apps_order), listOf("Display", "Customise launcher"))
                PathRow(stringResource(R.string.look_wallpaper), listOf("Display", "Wallpaper"))
                Spacer(Modifier.height(4.dp))
                OutlineButton(stringResource(R.string.look_open_aa)) { AndroidAutoServer.openSettings(context) }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** "Aplikasi HP di mobil" on its own page, opened from the side-panel section. */
@Composable
fun CarAppsScreen(onBack: () -> Unit) {
    SubScreen(stringResource(R.string.car_apps_title), onBack, large = true) {
        Text(
            stringResource(R.string.car_apps_hint),
            color = Dash.HomeMuted,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
        )
        SettingsGroup {
            Column(Modifier.padding(16.dp)) { CarAppsSettings() }
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** A title with a small note on its right, then a segmented choice. */
@Composable
private fun PickerBlock(title: Int, side: String?, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 10.dp)) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(title), color = Dash.Text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (side != null) Text(side, color = Dash.HomeMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
        }
        Spacer(Modifier.height(10.dp))
        // Four choices need a smaller face for "Sangat besar" to fit on a phone.
        val small = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
        // Each choice as wide as its name needs, so a long one ("Sangat besar") is not cut.
        val weights = if (options.size > 3) options.map { it.length.coerceAtLeast(5).toFloat() } else null
        SegmentedPicker(options.map { Segment(null, it) }, selected, onSelect, height = 44.dp, textStyle = if (options.size > 3) small else null, weights = weights)
    }
}

/** "Koreksi warna layar  Netral ⌄": the five sliders open under it; pushed to the car while they move. */
@Composable
private fun ColorCorrection() {
    val context = LocalContext.current
    var color by remember { mutableStateOf(AppSettings.carColor(context)) }
    var open by remember { mutableStateOf(false) }
    val update = { c: AaLook.Color ->
        color = c
        AppSettings.setCarColor(context, c)
        AaReconnectBus.onCarColorChanged?.invoke()
    }
    RowFrame(
        title = stringResource(R.string.look_color_row),
        hint = stringResource(R.string.look_color_row_hint),
        indent = false,
        modifier = Modifier.clickable(role = Role.Button) { open = !open },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(if (color.isNeutral) R.string.look_color_neutral else R.string.look_color_custom),
                color = Dash.Text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Dash.HomeMuted, modifier = Modifier.size(20.dp).rotate(if (open) 180f else 0f))
        }
    }
    AnimatedVisibility(open) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            ColorSlider(R.string.look_color_brightness, color.brightness, -50..50) { update(color.copy(brightness = it)) }
            ColorSlider(R.string.look_color_contrast, color.contrast, 50..150) { update(color.copy(contrast = it)) }
            ColorSlider(R.string.look_color_red, color.red, 50..150) { update(color.copy(red = it)) }
            ColorSlider(R.string.look_color_green, color.green, 50..150) { update(color.copy(green = it)) }
            ColorSlider(R.string.look_color_blue, color.blue, 50..150) { update(color.copy(blue = it)) }
            if (!color.isNeutral) DashLink(stringResource(R.string.look_color_reset)) { update(AaLook.Color()) }
        }
    }
}

/** Odd-even reminder: the plate number field under its title. */
@Composable
private fun PlateRow() {
    val context = LocalContext.current
    var plate by remember { mutableStateOf(AppSettings.oddEvenPlate(context).orEmpty()) }
    val focus = LocalFocusManager.current
    Column {
        RowFrame(stringResource(R.string.look_odd_even), stringResource(R.string.look_odd_even_row_hint), indent = false, modifier = Modifier, icon = painterResource(R.drawable.ic_car)) {}
        Column(Modifier.padding(start = 66.dp, end = 16.dp, bottom = 14.dp)) {
            Text(stringResource(R.string.look_plate_label), color = Dash.HomeBody, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = plate,
                onValueChange = { plate = it.uppercase().take(12); AppSettings.setOddEvenPlate(context, plate) },
                singleLine = true,
                placeholder = { Text("B 1234 XYZ", color = Dash.HomeMuted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = Dash.Text),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Dash.Emerald,
                    unfocusedBorderColor = Dash.CardBorder,
                    cursorColor = Dash.Emerald,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Name and steering side together; Save reconnects once when something changed. */
@Composable
private fun CarDialog(name: String, right: Boolean, onDismiss: () -> Unit, onSave: (String, Boolean) -> Unit) {
    var newName by remember { mutableStateOf(name) }
    var newRight by remember { mutableStateOf(right) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF14201D),
        title = { Text(stringResource(R.string.look_my_car), color = Dash.Text) },
        text = {
            Column {
                Text(stringResource(R.string.look_name), color = Dash.HomeBody, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it.take(AaLook.NAME_MAX) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Dash.Text),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Dash.Emerald, unfocusedBorderColor = Dash.CardBorder, cursorColor = Dash.Emerald),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.look_driver), color = Dash.HomeBody, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                SegmentedPicker(
                    listOf(Segment(null, stringResource(R.string.look_driver_left)), Segment(null, stringResource(R.string.look_driver_right))),
                    if (newRight) 1 else 0,
                    { newRight = it == 1 },
                    height = 44.dp,
                )
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.look_car_dialog_note), color = Dash.HomeMuted, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(newName, newRight) }) { Text(stringResource(R.string.look_save), color = Dash.Emerald) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.look_cancel), color = Dash.HomeMuted) } },
    )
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
            colors = SliderDefaults.colors(thumbColor = Dash.Emerald, activeTrackColor = Dash.Emerald),
            modifier = Modifier.weight(1f),
        )
        Text(value.toString(), color = Dash.HomeMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
    }
}

/** "Urutan aplikasi   Display › Customise launcher": where to tap in Android Auto's settings. */
@Composable
private fun PathRow(label: String, steps: List<String>) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Dash.HomeBody, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), maxLines = 2, modifier = Modifier.width(72.dp))
        steps.forEachIndexed { i, step ->
            if (i > 0) Text("›", color = Dash.HomeMuted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 6.dp))
            Text(
                step,
                color = Dash.Text,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, Dash.CardBorder, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

/** The outlined accent button of the reference, with the "opens outside" mark. */
@Composable
private fun OutlineButton(text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(shape).background(Dash.Emerald.copy(alpha = 0.08f))
            .border(1.dp, Dash.Emerald.copy(alpha = 0.5f), shape).clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Dash.Emerald, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
        Spacer(Modifier.width(8.dp))
        Icon(painterResource(R.drawable.ic_open_in_new), null, tint = Dash.Emerald, modifier = Modifier.size(16.dp))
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
    Column(Modifier.padding(horizontal = 4.dp, vertical = 14.dp)) {
        Row(Modifier.fillMaxWidth()) {
            AccentPalette.entries.forEach { palette ->
                val usable = AccentPalette.canUse(context, palette)
                val selected = palette == chosen && usable
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable {
                        if (usable) {
                            chosen = palette
                            AccentPalette.choose(context, palette)
                            Toast.makeText(context, R.string.accent_next_drive, Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, R.string.accent_locked, Toast.LENGTH_LONG).show()
                            onDonate()
                        }
                    }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.size(if (selected) 52.dp else 46.dp).clip(CircleShape)
                                .then(if (selected) Modifier.border(2.dp, palette.main, CircleShape).padding(4.dp).clip(CircleShape) else Modifier)
                                .background(Brush.linearGradient(listOf(palette.main, palette.end)).let { b -> b })
                                .then(if (!usable) Modifier.background(Color.Black.copy(alpha = 0.25f)) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) Icon(Icons.Rounded.Check, null, tint = Dash.OnAccent, modifier = Modifier.size(24.dp))
                        }
                        if (!usable) {
                            Box(
                                Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(Color(0xFF0E1614))
                                    .border(1.dp, Dash.CardBorder, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Lock, null, tint = palette.light, modifier = Modifier.size(11.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(names.getValue(palette)),
                        color = if (selected) Dash.Text else Dash.HomeMuted,
                        // "Merah Putih" is the widest name; unbounded so it is never cut at the column's edge.
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.wrapContentWidth(unbounded = true),
                    )
                }
            }
        }
        if (Donation.enabled && !Donation.isUnlocked(context)) {
            Spacer(Modifier.height(12.dp))
            val shape = RoundedCornerShape(16.dp)
            Row(
                Modifier.fillMaxWidth().clip(shape).background(Dash.Amber.copy(alpha = 0.10f))
                    .border(1.dp, Dash.Amber.copy(alpha = 0.45f), shape).padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.look_accent_banner), color = Color(0xFFFDE68A), style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), modifier = Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.look_support),
                    color = Dash.OnAmber,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Dash.Amber).clickable(onClick = onDonate)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/**
 * A small picture of the car screen: Android Auto (a map and the rail on the driver's side) and, with the
 * screen split, the side panel with the clock. Follows [split] and [right] as they change.
 */
@Composable
private fun CarPreview(split: AppSettings.SplitMode, right: Boolean, name: String) {
    val accent = Dash.Emerald
    val clock = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date()) }
    Box(Modifier.fillMaxWidth().aspectRatio(2.35f).clip(RoundedCornerShape(12.dp)).background(Color(0xFF050807))) {
        Canvas(Modifier.fillMaxSize()) {
            val pad = size.height * 0.05f
            val inner = Size(size.width - 2 * pad, size.height - 2 * pad)
            val panelW = if (split == AppSettings.SplitMode.OFF) 0f else inner.width * 0.42f
            val gap = if (panelW > 0f) pad else 0f
            val aaW = inner.width - panelW - gap
            val aaX = if (split == AppSettings.SplitMode.AA_RIGHT) pad + panelW + gap else pad
            val panelX = if (split == AppSettings.SplitMode.AA_RIGHT) pad else pad + aaW + gap
            drawAa(Offset(aaX, pad), Size(aaW, inner.height), right, accent)
            if (panelW > 0f) drawPanel(Offset(panelX, pad), Size(panelW, inner.height), accent)
        }
        // Text on top of the drawing, laid out in the same proportions: the car's name in Android Auto and
        // the panel's clock.
        val nameStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp)
        val clockStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxSize().padding(8.dp)) {
            val aa: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
                Box(Modifier.weight(0.58f).fillMaxHeight().padding(8.dp)) {
                    Text(name, color = Dash.Text, style = nameStyle, maxLines = 1)
                }
            }
            val panel: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
                Box(Modifier.weight(0.42f).fillMaxHeight().padding(start = 16.dp, top = 6.dp)) {
                    Text(clock, color = Dash.Text, style = clockStyle)
                }
            }
            when (split) {
                AppSettings.SplitMode.OFF -> Box(Modifier.weight(1f).fillMaxHeight().padding(8.dp)) { Text(name, color = Dash.Text, style = nameStyle, maxLines = 1) }
                AppSettings.SplitMode.AA_LEFT -> { aa(); panel() }
                AppSettings.SplitMode.AA_RIGHT -> { panel(); aa() }
            }
        }
    }
}

private fun DrawScope.drawAa(at: Offset, box: Size, right: Boolean, accent: Color) {
    val r = CornerRadius(box.height * 0.06f)
    drawRoundRect(Color(0xFF16263A), at, box, r)
    // A few roads and the route.
    val road = Color(0xFF2B4A6E)
    for (k in 1..3) {
        val x = at.x + box.width * (0.15f + 0.25f * k)
        drawLine(road, Offset(x, at.y), Offset(x - box.width * 0.08f, at.y + box.height), strokeWidth = 2f)
    }
    val route = Path().apply {
        moveTo(at.x, at.y + box.height * 0.8f)
        cubicTo(at.x + box.width * 0.35f, at.y + box.height * 0.85f, at.x + box.width * 0.4f, at.y + box.height * 0.35f, at.x + box.width * 0.8f, at.y + box.height * 0.3f)
    }
    drawPath(route, Color(0xFF3B82F6), style = Stroke(width = box.height * 0.045f, cap = StrokeCap.Round))
    // The rail on the driver's side: the first button in the accent, the rest grey.
    val railW = box.height * 0.11f
    val railX = if (right) at.x + box.width - railW - box.height * 0.05f else at.x + box.height * 0.05f
    for (k in 0..3) {
        val y = at.y + box.height * (0.18f + 0.18f * k)
        drawRoundRect(if (k == 0) accent else Color(0xFF6B7280), Offset(railX, y), Size(railW, railW), CornerRadius(railW * 0.25f))
    }
}

private fun DrawScope.drawPanel(at: Offset, box: Size, accent: Color) {
    val r = CornerRadius(box.height * 0.06f)
    drawRoundRect(Color(0xFF0F2A22), at, box, r)
    val left = at.x + box.width * 0.08f
    val w = box.width * 0.84f
    drawRoundRect(Color(0xFFB45309), Offset(left, at.y + box.height * 0.24f), Size(w * 0.85f, box.height * 0.05f), CornerRadius(4f))
    drawRoundRect(Color(0xFF4B5563), Offset(left, at.y + box.height * 0.33f), Size(w * 0.55f, box.height * 0.04f), CornerRadius(4f))
    drawRoundRect(Color(0xFF1F3A32), Offset(left, at.y + box.height * 0.44f), Size(w, box.height * 0.34f), CornerRadius(8f))
    drawCircle(accent, radius = box.height * 0.06f, center = Offset(left + w / 2, at.y + box.height * 0.61f))
    for (k in 0..3) {
        val tw = (w - 3 * 6f) / 4
        drawRoundRect(Color(0xFF374151), Offset(left + k * (tw + 6f), at.y + box.height * 0.84f), Size(tw, box.height * 0.06f), CornerRadius(4f))
    }
}
