package dev.caraalink.ui

import android.content.Intent
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.caraalink.R
import dev.caraalink.appdisplay.AppDisplayClient
import dev.caraalink.ui.theme.Dash


/**
 * Settings → Android Auto display: the feature's switch, where the shell service stands with the one thing to do next,
 * and which apps the car offers (ticked in the order they are shown on the car).
 */
@Composable
fun CarAppsSettings() {
    val context = LocalContext.current
    if (!AppDisplayClient.supported) {
        Text(
            stringResource(R.string.car_apps_needs_android11, android.os.Build.VERSION.RELEASE),
            color = Dash.Amber, style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    var on by remember { mutableStateOf(dev.caraalink.settings.AppSettings.carAppsOn(context)) }
    ChoiceRow(
        listOf(stringResource(R.string.look_prayer_off), stringResource(R.string.look_prayer_on)),
        selected = if (on) 1 else 0,
        onSelect = { i ->
            on = i == 1
            dev.caraalink.settings.AppSettings.setCarAppsOn(context, on)
            if (on) AppDisplayClient.refresh(context)
        },
    )
    if (!on) return
    val status by AppDisplayClient.status.collectAsState()
    val problem by AppDisplayClient.problem.collectAsState()
    var devOptions by remember { mutableStateOf(AppDisplayClient.developerOptionsOn(context)) }
    var usbDebugging by remember { mutableStateOf(AppDisplayClient.usbDebuggingOn(context)) }
    // The driver goes off to Settings and comes back: check again while this screen is up.
    LaunchedEffect(Unit) {
        while (true) {
            AppDisplayClient.refresh(context)
            devOptions = AppDisplayClient.developerOptionsOn(context)
            // Also picks up the driver switching Xiaomi's security option on, without restarting the service.
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AppDisplayClient.checkInput() }
            usbDebugging = AppDisplayClient.usbDebuggingOn(context)
            kotlinx.coroutines.delay(2_000)
        }
    }
    Spacer(Modifier.height(Dash.Space.md))
    val ready = status == AppDisplayClient.Status.READY
    val line = when {
        ready -> R.string.car_apps_status_ready
        status == AppDisplayClient.Status.STARTING -> R.string.car_apps_status_starting
        !devOptions -> R.string.car_apps_status_dev_options
        status == AppDisplayClient.Status.NEEDS_PAIRING -> R.string.car_apps_status_pair
        else -> R.string.car_apps_status_stopped
    }
    Text(stringResource(line), color = if (ready) Dash.Accent else Dash.Amber, style = MaterialTheme.typography.bodyMedium)
    // Ready, yet the apps would ignore every tap on the car: the phone refuses the touches, or the service
    // dies as soon as Wireless debugging goes off.
    val inputBlocked by AppDisplayClient.inputBlocked.collectAsState()
    AppDisplayClient.readyWarning(ready, inputBlocked, usbDebugging)?.let { warning ->
        Spacer(Modifier.height(Dash.Space.xs))
        Text(stringResource(warning), color = Dash.Danger, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(Dash.Space.sm))
        GlowButton(stringResource(R.string.car_apps_open_developer_options), {
            runCatching {
                context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        })
    }
    // An old error never sits under "ready".
    problem?.takeIf { !ready }?.let {
        Spacer(Modifier.height(Dash.Space.xs))
        Text(stringResource(it), color = Dash.Danger, style = MaterialTheme.typography.bodySmall)
    }
    // After a restart the service starts itself on Wi-Fi, once it has run once to allow it.
    if (status != AppDisplayClient.Status.NEEDS_PAIRING) {
        Spacer(Modifier.height(Dash.Space.xs))
        Text(
            stringResource(if (AppDisplayClient.canAutoStart(context)) R.string.car_apps_auto_on else R.string.car_apps_auto_pending),
            color = Dash.Muted, style = MaterialTheme.typography.bodySmall,
        )
    }
    when {
        ready || status == AppDisplayClient.Status.STARTING -> {}
        !devOptions -> {
            Spacer(Modifier.height(Dash.Space.sm))
            GlowButton(stringResource(R.string.car_apps_open_about), {
                context.startActivity(Intent(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
        }
        status == AppDisplayClient.Status.NEEDS_PAIRING -> {
            Spacer(Modifier.height(Dash.Space.sm))
            GlowButton(stringResource(R.string.car_apps_pair), { AppDisplayClient.beginPairing(context) })
        }
        else -> {
            Spacer(Modifier.height(Dash.Space.sm))
            GlowButton(stringResource(R.string.car_apps_start), { AppDisplayClient.start(context) })
            Spacer(Modifier.height(Dash.Space.xs))
            DashLink(stringResource(R.string.car_apps_open_wireless_debugging)) { AppDisplayClient.openWirelessDebugging(context) }
        }
    }
    // What plays on the phone, for the car without Android Auto: Android only shares it with a notification listener.
    if (!dev.caraalink.car.PhoneMedia.granted(context)) {
        Spacer(Modifier.height(Dash.Space.md))
        Text(stringResource(R.string.car_apps_media_hint), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(Dash.Space.xs))
        DashLink(stringResource(R.string.car_apps_media_allow)) {
            context.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    // The dashboard's video list reads the phone's videos.
    var videos by remember { mutableStateOf(dev.caraalink.car.VideoLibrary.granted(context)) }
    val askVideos = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { videos = it }
    if (!videos) {
        Spacer(Modifier.height(Dash.Space.xs))
        DashLink(stringResource(R.string.car_apps_videos_allow)) { askVideos.launch(dev.caraalink.car.VideoLibrary.permission) }
    }
    // The Radio tab's "Songs on the phone" reads the phone's music.
    var songs by remember { mutableStateOf(dev.caraalink.car.MusicLibrary.granted(context)) }
    val askSongs = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { songs = it }
    if (!songs) {
        Spacer(Modifier.height(Dash.Space.xs))
        DashLink(stringResource(R.string.car_apps_songs_allow)) { askSongs.launch(dev.caraalink.car.MusicLibrary.permission) }
    }
    Spacer(Modifier.height(Dash.Space.md))
    NavShortcuts()
    Spacer(Modifier.height(Dash.Space.md))
    Text(stringResource(R.string.car_apps_pick), color = Dash.Text, style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(Dash.Space.xs))
    val all = remember { AppDisplayClient.launchableApps(context) }
    var chosen by remember { mutableStateOf(dev.caraalink.settings.AppSettings.carApps(context)) }
    // Ticked apps first, in their car order, then the rest by name.
    val rows = remember(all) { all.sortedBy { (pkg, _) -> chosen.indexOf(pkg).let { if (it < 0) Int.MAX_VALUE else it } } }
    Column {
        for ((pkg, name) in rows) {
            val ticked = pkg in chosen
            Row(
                Modifier.fillMaxWidth().clickable {
                    chosen = if (ticked) chosen - pkg else chosen + pkg
                    dev.caraalink.settings.AppSettings.setCarApps(context, chosen)
                }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = ticked,
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(checkedColor = Dash.Accent, checkmarkColor = Dash.OnAccent, uncheckedColor = Dash.ControlBorder),
                )
                Spacer(Modifier.width(Dash.Space.sm))
                Text(name, color = Dash.Text, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** Home and Work for the dashboard's buttons above the map; saved as typed, blank hides the button. */
@Composable
private fun NavShortcuts() {
    val context = LocalContext.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    Text(stringResource(R.string.car_apps_nav_title), color = Dash.Text, style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(Dash.Space.xs))
    Text(stringResource(R.string.car_apps_nav_hint), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.car_apps_nav_share), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
    val s = dev.caraalink.settings.AppSettings
    for ((label, read, write) in listOf(
        Triple(R.string.car_apps_nav_home, { c: android.content.Context -> s.navHomeLabel(c).ifBlank { s.navHome(c) } },
            { c: android.content.Context, v: String -> s.setNavHome(c, v); s.setNavHomeLabel(c, "") }),
        Triple(R.string.car_apps_nav_work, { c: android.content.Context -> s.navWorkLabel(c).ifBlank { s.navWork(c) } },
            { c: android.content.Context, v: String -> s.setNavWork(c, v); s.setNavWorkLabel(c, "") }),
    )) {
        // A place shared from Google Maps shows by its name; typing over it saves the typed text instead.
        var value by remember { mutableStateOf(read(context)) }
        Spacer(Modifier.height(Dash.Space.sm))
        androidx.compose.material3.OutlinedTextField(
            value = value,
            onValueChange = { value = it.take(200); write(context, value) },
            singleLine = true,
            label = { Text(stringResource(label), color = Dash.Muted) },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { focus.clearFocus() }),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Dash.Accent,
                unfocusedBorderColor = Dash.Accent.copy(alpha = 0.35f),
                focusedTextColor = Dash.Text,
                unfocusedTextColor = Dash.Text,
                cursorColor = Dash.Accent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
