package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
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
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.ui.theme.Dash

/**
 * The driver's phone apps on the car, on a display Shizuku's shell owns, so the phone's own screen
 * stays free (appdisplay/). [appScreen] is the app on the car now, if any. Only with the feature on.
 */
@Composable
fun AppsOnCar(appScreen: String?) {
    val context = LocalContext.current
    if (!dev.caraalink.settings.AppSettings.carAppsOn(context)) return
    val status by AppDisplayClient.status.collectAsState()
    LaunchedEffect(Unit) { AppDisplayClient.refresh(context) }
    Text(stringResource(R.string.apps_on_car_title), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(Dash.Space.xs))
    when (status) {
        AppDisplayClient.Status.READY -> {
            // Three fit on a phone; the car's panel and rail offer the rest.
            val apps = remember { AppDisplayClient.carApps(context).take(3) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dash.Space.sm)) {
                for (pkg in apps) {
                    GlassButton(AppDisplayClient.label(context, pkg), if (pkg == appScreen) Dash.Accent else Dash.Text, modifier = Modifier.weight(1f)) {
                        send(context, UsbLinkForegroundService.ACTION_SHOW_APP, pkg)
                    }
                }
                if (appScreen != null) {
                    GlassButton(stringResource(R.string.apps_on_car_back), Dash.Orange, modifier = Modifier.weight(1f)) {
                        send(context, UsbLinkForegroundService.ACTION_HIDE_APP, null)
                    }
                }
            }
        }
        AppDisplayClient.Status.NEEDS_PERMISSION ->
            GlassButton(stringResource(R.string.apps_on_car_allow), Dash.Amber) { AppDisplayClient.requestPermission() }
        AppDisplayClient.Status.NOT_RUNNING, AppDisplayClient.Status.NOT_INSTALLED ->
            GlassButton(
                stringResource(if (status == AppDisplayClient.Status.NOT_RUNNING) R.string.apps_on_car_start else R.string.apps_on_car_install),
                Dash.Amber,
            ) { AppDisplayClient.openShizuku(context) }
        AppDisplayClient.Status.CONNECTING ->
            Text(stringResource(R.string.apps_on_car_connecting), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(Dash.Space.md))
}

private fun send(context: Context, action: String, pkg: String?) {
    context.startService(
        Intent(context, UsbLinkForegroundService::class.java).setAction(action)
            .apply { pkg?.let { putExtra(UsbLinkForegroundService.EXTRA_PACKAGE, it) } },
    )
}

/**
 * Settings → Android Auto display: the feature's switch, where Shizuku stands with the one thing to do next,
 * and which apps the car offers (ticked in the order they are shown on the car).
 */
@Composable
fun CarAppsSettings() {
    val context = LocalContext.current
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
    LaunchedEffect(Unit) { AppDisplayClient.refresh(context) }
    Spacer(Modifier.height(Dash.Space.md))
    val (line, action) = when (status) {
        AppDisplayClient.Status.READY -> R.string.car_apps_status_ready to null
        AppDisplayClient.Status.CONNECTING -> R.string.apps_on_car_connecting to null
        AppDisplayClient.Status.NEEDS_PERMISSION -> R.string.car_apps_status_permission to R.string.apps_on_car_allow
        AppDisplayClient.Status.NOT_RUNNING -> R.string.car_apps_status_stopped to R.string.car_apps_open_shizuku
        AppDisplayClient.Status.NOT_INSTALLED -> R.string.car_apps_status_missing to R.string.car_apps_get_shizuku
    }
    Text(
        stringResource(line),
        color = if (status == AppDisplayClient.Status.READY) Dash.Accent else Dash.Amber,
        style = MaterialTheme.typography.bodyMedium,
    )
    if (action != null) {
        Spacer(Modifier.height(Dash.Space.sm))
        GlowButton(stringResource(action), {
            if (status == AppDisplayClient.Status.NEEDS_PERMISSION) AppDisplayClient.requestPermission()
            else AppDisplayClient.openShizuku(context)
        })
    }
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
