package dev.caraalink.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import dev.caraalink.BuildConfig
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash

/**
 * Settings › Advanced, after the owner's redesign: video presets (Manual opens the fine controls; fit and crop live on the Android Auto look page), the
 * Android Auto audio route, reminders while driving, what happens after the drive, the experiments, and the
 * debug tools folded away. Every row reads and writes the same preference key the old XML screen used,
 * so nothing that reads them changes.
 */
@Composable
fun AdvancedScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    // The Home screen's dark green, as the reference.
    Surface(Modifier.fillMaxSize().homeBackdrop(), color = Color.Transparent, contentColor = Dash.Text) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            LargeHeader(stringResource(R.string.settings_advanced), onBack)
            Column(
                Modifier.weight(1f).fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 640.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    stringResource(R.string.adv_intro),
                    color = Dash.HomeMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 4.dp),
                )

                SettingsSection(R.string.adv_sec_video, R.string.adv_sec_video_sub)
                VideoCard(context, prefs)

                SettingsSection(R.string.adv_sec_audio, R.string.adv_sec_audio_sub)
                SettingsGroup {
                    ChoiceRow(
                        prefs, "aa_audio_route", "phone_direct", R.string.adv_audio,
                        R.array.aa_audio_route_entries, R.array.aa_audio_route_values,
                        valueAsHint = true,
                    )
                }

                SettingsSection(R.string.adv_sec_trip, R.string.adv_sec_trip_sub)
                SettingsGroup {
                    SwitchRow(prefs, "trip_voice", true, R.string.adv_voice, R.string.adv_voice_hint)
                    Line()
                    SwitchRow(prefs, "phone_limit_driving", false, R.string.adv_limit, R.string.adv_limit_hint)
                    Line()
                    ChoiceRow(prefs, "rest_reminder_hours", "4", R.string.adv_rest, R.array.rest_hours_entries, R.array.rest_hours_values, hint = R.string.adv_rest_hint, indent = true)
                    Line(indent = true)
                    SwitchRow(prefs, "phone_health_alerts", false, R.string.adv_health, R.string.adv_health_hint, indent = true)
                    Line(indent = true)
                    SwitchRow(prefs, "bmkg_alerts", true, R.string.adv_bmkg, R.string.adv_bmkg_hint, indent = true)
                    Line()
                    SwitchRow(prefs, "service_reminders", true, R.string.adv_service, R.string.adv_service_hint)
                    Line()
                    SwitchRow(prefs, "upkeep_notify", true, R.string.adv_upkeep, R.string.adv_upkeep_hint)
                }

                SettingsSection(R.string.adv_sec_after, R.string.adv_sec_after_sub)
                SettingsGroup {
                    SwitchRow(prefs, "parking_spot_enabled", true, R.string.adv_parking, R.string.adv_parking_hint)
                    Line()
                    SwitchRow(prefs, "hotspot_reminder_enabled", true, R.string.adv_hotspot, R.string.adv_hotspot_hint)
                }

                SettingsSection(R.string.adv_sec_exp, R.string.adv_sec_exp_sub)
                WarningBanner(stringResource(R.string.adv_exp_warning))
                Spacer(Modifier.height(10.dp))
                SettingsGroup {
                    SwitchRow(prefs, "aa_dev_head_unit", false, R.string.adv_dev_head_unit, R.string.adv_dev_head_unit_hint)
                    Line()
                    SwitchRow(prefs, "aa_nav_status", false, R.string.adv_nav_status, R.string.adv_nav_status_hint)
                }

                Spacer(Modifier.height(14.dp))
                DebugTools(prefs)

                Footer()
            }
        }
    }
}

/** Preset chip, Lancar | Jernih | Manual, what it adds up to, and under Manual the keys themselves. */
@Composable
private fun VideoCard(context: Context, prefs: SharedPreferences) {
    var preset by remember { mutableStateOf(AppSettings.preset(context)) }
    // Manual stays open after a tap even while the values still match a preset.
    var manual by remember { mutableStateOf(preset == null) }
    var version by remember { mutableStateOf(0) }
    fun changed() {
        preset = AppSettings.preset(context)
        version++
    }
    val selected = when {
        manual -> 2
        preset == AppSettings.Quality.SMOOTH -> 0
        else -> 1
    }
    val names = listOf(stringResource(R.string.quality_smooth), stringResource(R.string.quality_clear), stringResource(R.string.quality_manual))
    SettingsGroup {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.adv_preset), color = Dash.Text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.adv_preset_hint), color = Dash.HomeMuted, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp))
                }
                val chip = if (manual || preset == null) names[2] else names[selected]
                Text(
                    chip,
                    color = Dash.Emerald,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Dash.Emerald.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            SegmentedPicker(
                options = names.map { Segment(null, it) },
                selected = selected,
                height = 46.dp,
                onSelect = { i ->
                    if (i == 2) {
                        manual = true
                    } else {
                        manual = false
                        AppSettings.setQuality(context, if (i == 0) AppSettings.Quality.SMOOTH else AppSettings.Quality.CLEAR)
                        changed()
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            // Read again whenever a value changes, so the line always says what will be sent.
            val summary = version.let {
                val cap = AppSettings.lightStream(context) || AppSettings.videoDownscale720p(context)
                val fps = if (AppSettings.lightStream(context)) 30 else AppSettings.frameRate(context)
                val kbps = if (AppSettings.lightStream(context)) 2500 else AppSettings.videoBitrateKbps(context)
                val tail = when (if (manual) null else preset) {
                    AppSettings.Quality.SMOOTH -> R.string.adv_video_smooth
                    AppSettings.Quality.CLEAR -> R.string.adv_video_clear
                    null -> R.string.adv_video_manual
                }
                stringResource(
                    R.string.adv_video_summary,
                    stringResource(if (cap) R.string.adv_video_720 else R.string.adv_video_full),
                    fps, AppSettings.mbpsLabel(kbps), stringResource(tail),
                )
            }
            Text(summary, color = Dash.HomeBody, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp))
        }
        AnimatedVisibility(manual) {
            Column {
                Line(full = true)
                ChoiceRow(prefs, "video_frame_rate", "30", R.string.adv_fps, R.array.frame_rate_entries, R.array.frame_rate_values, onChange = ::changed)
                Line()
                BitrateRow(prefs, onChange = ::changed)
                Line()
                SwitchRow(prefs, "video_downscale_720p", true, R.string.adv_720, R.string.adv_720_hint, onChange = ::changed)
                Line()
                SwitchRow(prefs, "video_light_stream", false, R.string.adv_light, R.string.adv_light_hint, onChange = ::changed)
            }
        }
    }
}

/** A switch row bound to one preference key. */
@Composable
private fun SwitchRow(
    prefs: SharedPreferences,
    key: String,
    default: Boolean,
    title: Int,
    hint: Int? = null,
    indent: Boolean = false,
    onChange: () -> Unit = {},
) {
    var on by remember { mutableStateOf(prefs.getBoolean(key, default)) }
    ToggleRow(stringResource(title), hint?.let { stringResource(it) }, on, indent = indent) {
        on = it
        prefs.edit().putBoolean(key, it).apply()
        onChange()
    }
}

/**
 * One of a list, picked from a drop-down at the row's end. [valueAsHint]: the chosen value is the row's
 * second line and [action] ("Ubah") sits at the end, as the reference's audio row; otherwise the value
 * itself is at the end ("Setiap 4 jam").
 */
@Composable
private fun ChoiceRow(
    prefs: SharedPreferences,
    key: String,
    default: String,
    title: Int,
    entries: Int,
    values: Int,
    hint: Int? = null,
    indent: Boolean = false,
    valueAsHint: Boolean = false,
    action: String? = null,
    onChange: () -> Unit = {},
) {
    val names = stringArrayResource(entries)
    val keys = stringArrayResource(values)
    var value by remember { mutableStateOf(prefs.getString(key, default) ?: default) }
    var open by remember { mutableStateOf(false) }
    val name = names.getOrNull(keys.indexOf(value)) ?: value
    // A long value (the audio route, Fit/Fill) goes on the second line; the end only says "Ubah".
    val end = if (valueAsHint) action ?: stringResource(R.string.adv_change) else name
    RowFrame(
        title = stringResource(title),
        hint = if (valueAsHint) name else hint?.let { stringResource(it) },
        indent = indent,
        modifier = Modifier.clickable(role = Role.DropdownList) { open = true },
    ) {
        Box(Modifier.widthIn(max = 168.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    end,
                    color = Dash.Emerald,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = Dash.Emerald, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                names.forEachIndexed { i, n ->
                    DropdownMenuItem(
                        text = { Text(n, fontWeight = if (keys[i] == value) FontWeight.Bold else FontWeight.Normal) },
                        onClick = {
                            open = false
                            value = keys[i]
                            prefs.edit().putString(key, keys[i]).apply()
                            onChange()
                        },
                    )
                }
            }
        }
    }
}

/** The video bitrate in kbps, typed; written when it is a sensible number. */
@Composable
private fun BitrateRow(prefs: SharedPreferences, onChange: () -> Unit) {
    var text by remember { mutableStateOf(prefs.getString("video_bitrate_kbps", "6000") ?: "6000") }
    RowFrame(title = stringResource(R.string.adv_bitrate), hint = stringResource(R.string.adv_bitrate_hint), indent = false, modifier = Modifier) {
        OutlinedTextField(
            value = text,
            onValueChange = { typed ->
                text = typed.filter { it.isDigit() }.take(5)
                text.toIntOrNull()?.takeIf { it in 500..20_000 }?.let {
                    prefs.edit().putString("video_bitrate_kbps", it.toString()).apply()
                    onChange()
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Dash.Text),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Dash.Emerald, unfocusedBorderColor = Dash.CardBorder),
            modifier = Modifier.width(104.dp),
        )
    }
}

/** Test and logging switches, folded away under one row: nobody needs them on a normal day. */
@Composable
private fun DebugTools(prefs: SharedPreferences) {
    var open by remember { mutableStateOf(false) }
    SettingsGroup {
        RowFrame(
            title = stringResource(R.string.adv_debug),
            hint = stringResource(R.string.adv_debug_hint),
            indent = false,
            modifier = Modifier.clickable(role = Role.Button) { open = !open },
        ) {
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = Dash.HomeMuted,
                modifier = Modifier.size(22.dp).rotate(if (open) 180f else 0f),
            )
        }
        AnimatedVisibility(open) {
            Column {
                Line(full = true)
                ChoiceRow(prefs, "festive_preview", "auto", R.string.adv_festive_preview, R.array.festive_preview_entries, R.array.festive_preview_values, valueAsHint = true)
                Line()
                SwitchRow(prefs, "trip_fast_clock", false, R.string.adv_fast_clock, R.string.adv_fast_clock_hint)
                Line()
                SwitchRow(prefs, "debug_verbose_logging", false, R.string.adv_verbose, R.string.adv_verbose_hint)
                Line()
                SwitchRow(prefs, "debug_overlay", false, R.string.adv_overlay, R.string.adv_overlay_hint)
                Line()
                SwitchRow(prefs, "auto_save_crash_log", true, R.string.adv_crash_log, R.string.adv_crash_log_hint)
            }
        }
    }
}

/** Version with its commit. */
@Composable
private fun Footer() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.adv_version, BuildConfig.VERSION_NAME, BuildConfig.GIT_SHA.take(7)),
            color = Dash.HomeMuted,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
        )
    }
}
