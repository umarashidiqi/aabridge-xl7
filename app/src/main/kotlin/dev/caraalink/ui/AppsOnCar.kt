package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.caraalink.R
import dev.caraalink.appdisplay.AppDisplayClient
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.ui.theme.Dash

/**
 * Trial: Google Maps, Chrome or YouTube on the car on a display Shizuku's shell owns, so the
 * phone's own screen stays free (appdisplay/). [appScreen] is the app on the car now, if any.
 */
@Composable
fun AppsOnCar(appScreen: String?) {
    val context = LocalContext.current
    val status by AppDisplayClient.status.collectAsState()
    LaunchedEffect(Unit) { AppDisplayClient.refresh(context) }
    Text(stringResource(R.string.apps_on_car_title), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(Dash.Space.xs))
    when (status) {
        AppDisplayClient.Status.READY -> {
            val apps = remember { AppDisplayClient.installedApps(context) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dash.Space.sm)) {
                for (pkg in apps) {
                    GlassButton(appLabel(context, pkg), if (pkg == appScreen) Dash.Accent else Dash.Text, modifier = Modifier.weight(1f)) {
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
        AppDisplayClient.Status.NOT_RUNNING ->
            GlassButton(stringResource(R.string.apps_on_car_start), Dash.Amber) { AppDisplayClient.refresh(context) }
        AppDisplayClient.Status.NOT_INSTALLED ->
            GlassButton(stringResource(R.string.apps_on_car_install), Dash.Amber) { AppDisplayClient.refresh(context) }
        AppDisplayClient.Status.CONNECTING ->
            Text(stringResource(R.string.apps_on_car_connecting), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(Dash.Space.md))
}

private fun appLabel(context: Context, pkg: String): String =
    runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }
        .getOrDefault(pkg)

private fun send(context: Context, action: String, pkg: String?) {
    context.startService(
        Intent(context, UsbLinkForegroundService::class.java).setAction(action)
            .apply { pkg?.let { putExtra(UsbLinkForegroundService.EXTRA_PACKAGE, it) } },
    )
}
