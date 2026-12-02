package dev.caraalink.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.media.projection.MediaProjectionManager
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.caraalink.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.donation.Donation
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import dev.caraalink.wireless.HotspotStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SERVER_POLL_MS = 2_000L

/** True while the screen is resumed: polls the head unit server every 2 s. */
@Composable
fun rememberServerRunning(): Boolean {
    var running by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                running = withContext(Dispatchers.IO) { AndroidAutoServer.isRunning() }
                delay(SERVER_POLL_MS)
            }
        }
    }
    return running
}

@Composable
private fun rememberConnection(): ConnectionSnapshot {
    var snapshot by remember { mutableStateOf(ConnectionStateHolder.snapshot) }
    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        val listener: (ConnectionSnapshot) -> Unit = { s -> main.post { snapshot = s } }
        ConnectionStateHolder.addListener(listener)
        onDispose { ConnectionStateHolder.removeListener(listener) }
    }
    return snapshot
}

/** The wordmark on screens without the settings gear. */
@Composable
fun BrandBar(modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
        Text(
            stringResource(R.string.app_name).uppercase(),
            color = Dash.Accent,
            style = MaterialTheme.typography.labelSmall,
        )
        Byline()
    }
}

/** Opens the session's listening ports and waits for the car to dial in over this phone's own hotspot. */
fun startHotspot(context: Context) {
    val intent = Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_START_HOTSPOT)
    context.startForegroundService(intent)
}

private fun stopLink(context: Context) {
    context.startService(Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_STOP))
}

/** Sends the driver's answer to Android's screen-share prompt to the service, which owns the projection. */
@Composable
private fun rememberPhoneScreenPrompt(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK || result.data == null) return@rememberLauncherForActivityResult
        context.startForegroundService(
            Intent(context, UsbLinkForegroundService::class.java)
                .setAction(UsbLinkForegroundService.ACTION_PHONE_SCREEN_START)
                .putExtra(UsbLinkForegroundService.EXTRA_RESULT_CODE, result.resultCode)
                .putExtra(UsbLinkForegroundService.EXTRA_RESULT_DATA, result.data),
        )
    }
    return { launcher.launch(context.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()) }
}

/** Saves the mode, and switches the car over now if one is connected. */
private fun setCarMode(context: Context, mode: AppSettings.CarMode) {
    AppSettings.setCarMode(context, mode)
    if (ConnectionStateHolder.snapshot.phase.isCarConnected()) {
        context.startService(
            Intent(context, UsbLinkForegroundService::class.java)
                .setAction(UsbLinkForegroundService.ACTION_SET_MODE)
                .putExtra(UsbLinkForegroundService.EXTRA_MODE, if (mode == AppSettings.CarMode.PHONE) "phone" else "aa"),
        )
    }
}

@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    onNeedDonation: () -> Unit = {},
    askPhoneScreen: Boolean = false,
    onPhoneScreenAsked: () -> Unit = {},
) {
    val context = LocalContext.current
    val serverRunning = rememberServerRunning()
    val connection = rememberConnection()
    val carConnected = connection.phase.isCarConnected()
    var mode by remember { mutableStateOf(AppSettings.carMode(context)) }
    val phoneMode = mode == AppSettings.CarMode.PHONE
    val state = homeState(serverRunning, carConnected, connection.wireless, phoneMode)
    val askPrompt = rememberPhoneScreenPrompt()
    // Ask as soon as the car waits for it, or when the driver came here from the notification.
    LaunchedEffect(connection.needsPhoneConsent, askPhoneScreen) {
        if (askPhoneScreen) onPhoneScreenAsked()
        if (connection.needsPhoneConsent && !connection.phoneScreen) askPrompt()
    }
    val carName = stringResource(R.string.car_model)
    val alert = state == HomeState.NEEDS_TAP || state == HomeState.NOT_FOUND
    Column(
        Modifier
            .fillMaxSize()
            .dashGlow(
                when {
                    alert -> Dash.GlowAmber
                    state == HomeState.READY -> Dash.GlowIdle
                    else -> Dash.GlowAccent
                },
            )
            .systemBarsPadding(),
    ) {
        DashTopBar(onOpenSettings)
        // Landscape gives the controls their own column; stacked, they left the status a sliver.
        val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        val statusPane: @Composable ColumnScope.() -> Unit = {
                Spacer(Modifier.height(12.dp))
                val car = painterResource(R.drawable.ic_car)
                val warning = rememberVectorPainter(Icons.Rounded.Warning)
                when (state) {
                    HomeState.READY -> StatusRing(RingMode.IDLE, car, stringResource(R.string.ring_ready))
                    HomeState.WAITING_HOTSPOT -> StatusRing(RingMode.SPIN, car, stringResource(R.string.ring_connecting))
                    HomeState.CONNECTED -> StatusRing(RingMode.FULL, car, stringResource(R.string.ring_connected))
                    HomeState.NEEDS_TAP -> StatusRing(RingMode.ALERT, painterResource(R.drawable.ic_touch_app), stringResource(R.string.ring_needs_tap))
                    HomeState.NOT_FOUND -> StatusRing(RingMode.ALERT, warning, stringResource(R.string.ring_not_found))
                }
                Spacer(Modifier.height(16.dp))
                val title = when (state) {
                    HomeState.READY -> stringResource(R.string.home_ready_title)
                    HomeState.NEEDS_TAP -> stringResource(R.string.home_needs_tap_title)
                    HomeState.CONNECTED -> carName
                    HomeState.WAITING_HOTSPOT -> stringResource(R.string.home_hotspot_waiting_title)
                    HomeState.NOT_FOUND -> stringResource(R.string.home_not_found_title)
                }
                val body = when (state) {
                    HomeState.READY -> R.string.home_ready_body
                    HomeState.NEEDS_TAP -> R.string.home_needs_tap_body
                    HomeState.CONNECTED -> when {
                        connection.phoneScreen -> R.string.phone_screen_on_body
                        phoneMode -> R.string.phone_screen_waiting_body
                        else -> R.string.home_connected_body
                    }
                    HomeState.WAITING_HOTSPOT -> R.string.home_hotspot_waiting_body
                    HomeState.NOT_FOUND -> R.string.home_not_found_body
                }
                Text(title, style = MaterialTheme.typography.headlineMedium, color = Dash.Text, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(body), style = MaterialTheme.typography.bodyLarge, color = Dash.Muted, textAlign = TextAlign.Center)
                if (state == HomeState.WAITING_HOTSPOT) {
                    Spacer(Modifier.height(8.dp))
                    val status = when (connection.hotspotStatus) {
                        HotspotStatus.SEARCHING -> R.string.home_hotspot_searching
                        HotspotStatus.GREETED -> R.string.home_hotspot_greeted
                        HotspotStatus.NOT_FOUND -> R.string.home_hotspot_not_found
                        HotspotStatus.IDLE -> null
                    }
                    status?.let {
                        Text(
                            stringResource(it),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (connection.hotspotStatus == HotspotStatus.NOT_FOUND) Dash.Amber else Dash.Muted,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        stringResource(R.string.home_hotspot_waiting_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Dash.Muted,
                        textAlign = TextAlign.Center,
                    )
                    // A head unit with a manual address field can be pointed straight at us.
                    connection.hotspotAddress?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.home_hotspot_address, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = Dash.Muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                if (state == HomeState.NEEDS_TAP) {
                    Spacer(Modifier.height(20.dp))
                    MenuHint(stringResource(R.string.menu_start_server))
                }
                if (state == HomeState.CONNECTED) {
                    connection.driveLine()?.let {
                        Spacer(Modifier.height(16.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = Dash.Accent, textAlign = TextAlign.Center)
                    }
                }
                Spacer(Modifier.height(Dash.Space.md))
        }
        val controlPane: @Composable ColumnScope.() -> Unit = {
                // After a drive: how it went, so "it stuttered" comes with numbers. Kept in this fixed
                // part, not the scrolling one above, so it is never pushed off a short screen.
                if (state == HomeState.READY) {
                    sessionLine(context, remember(carConnected) { dev.caraalink.diagnostics.PerfStats.lastSession(context) })?.let {
                        Text(
                            stringResource(R.string.last_session_title) + ": " + it,
                            style = MaterialTheme.typography.bodySmall,
                            color = Dash.Muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(bottom = Dash.Space.sm),
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dash.Space.xl, Alignment.CenterHorizontally)) {
                    Telltale(painterResource(R.drawable.ic_server), stringResource(R.string.tile_server),
                        // The phone screen mode does not use Android Auto, so a stopped server is no fault there.
                        when { serverRunning -> Lamp.ON; phoneMode -> Lamp.OFF; else -> Lamp.ALERT })
                    // Over the cable the middle lamp is the cable, not a hotspot nobody turned on.
                    val usb = connection.link == dev.caraalink.connection.CarLink.USB
                    Telltale(
                        painterResource(R.drawable.ic_wifi),
                        stringResource(if (usb) R.string.tile_usb else R.string.tile_hotspot),
                        if (carConnected || state == HomeState.WAITING_HOTSPOT) Lamp.ON else Lamp.OFF,
                    )
                    Telltale(painterResource(R.drawable.ic_car), stringResource(R.string.tile_car), if (carConnected) Lamp.ON else Lamp.OFF)
                }
                Spacer(Modifier.height(16.dp))
                ModeToggle(
                    stringResource(R.string.mode_aa),
                    stringResource(R.string.mode_phone),
                    selected = if (phoneMode) 1 else 0,
                    onSelect = { i ->
                        mode = if (i == 1) AppSettings.CarMode.PHONE else AppSettings.CarMode.AA
                        setCarMode(context, mode)
                    },
                )
                Spacer(Modifier.height(12.dp))
                // Cancelled the prompt: one tap asks again.
                if (state == HomeState.CONNECTED && phoneMode && !connection.phoneScreen) {
                    GlowButton(stringResource(R.string.phone_screen_ask), askPrompt)
                    Spacer(Modifier.height(4.dp))
                }
                HomeActions(state, onNeedDonation)
                SendLogsLink()
        }
        if (landscape) {
            Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Dash.Space.lg), horizontalArrangement = Arrangement.spacedBy(Dash.Space.lg)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, content = statusPane)
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = Dash.Space.md, bottom = Dash.Space.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    content = controlPane,
                )
            }
        } else {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Dash.Space.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = statusPane,
            )
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Dash.Space.lg).padding(bottom = Dash.Space.md),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = controlPane,
            )
        }
    }
}

/** The main and secondary actions; each state offers its own next step. */
@Composable
private fun HomeActions(state: HomeState, onNeedDonation: () -> Unit) {
    val context = LocalContext.current
    when (state) {
        HomeState.READY, HomeState.NOT_FOUND -> {
            // Picture choice before connecting; it writes the Advanced video keys, read at the next connect.
            var quality by remember { mutableStateOf(AppSettings.quality(context)) }
            ChoiceRow(
                listOf(stringResource(R.string.quality_smooth), stringResource(R.string.quality_clear)),
                selected = if (quality == AppSettings.Quality.SMOOTH) 0 else 1,
                onSelect = { i ->
                    quality = if (i == 0) AppSettings.Quality.SMOOTH else AppSettings.Quality.CLEAR
                    AppSettings.setQuality(context, quality)
                },
                modifier = Modifier.padding(bottom = 8.dp),
            )
            // The only gate: before a new connection, never during one.
            GlowButton(stringResource(R.string.home_connect_xl7), {
                if (Donation.mustDonate(context, carConnected = false)) onNeedDonation() else startHotspot(context)
            })
            Spacer(Modifier.height(4.dp))
            DashLink(stringResource(R.string.home_hotspot_settings)) { openHotspotSettings(context) }
            // The cable needs no button: plugging in opens AA Bridge and connects.
            Text(
                stringResource(R.string.home_usb_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Dash.Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        HomeState.WAITING_HOTSPOT, HomeState.CONNECTED -> DashLink(stringResource(R.string.home_disconnect)) { stopLink(context) }
        HomeState.NEEDS_TAP -> AmberButton(stringResource(R.string.open_aa), { AndroidAutoServer.openSettings(context) })
    }
}

/** Android has no public intent for the hotspot page itself; Tethering settings is one tap from it. */
private fun openHotspotSettings(context: Context) {
    val tether = Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings")
    runCatching { context.startActivity(tether) }
        .onFailure { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
}

/** Zips the logs and opens the share sheet, so a tester far away can send them over any chat app. */
@Composable
fun SendLogsLink() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Spacer(Modifier.height(4.dp))
    DashLink(stringResource(R.string.home_send_logs)) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { DiagnosticLogger(context, "app").shareAllLogsIntent() } }
                .onSuccess { context.startActivity(Intent.createChooser(it, null)) }
                .onFailure { Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show() }
        }
    }
}
