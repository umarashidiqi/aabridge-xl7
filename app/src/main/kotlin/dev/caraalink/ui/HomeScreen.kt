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
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Settings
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
import dev.caraalink.service.BackgroundGuard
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
    // Checked once right away (a local port bind, well under a millisecond) so Home does not open on
    // "server is off" and flash orange before the first poll comes back.
    var running by remember { mutableStateOf(runCatching { AndroidAutoServer.isRunning() }.getOrDefault(false)) }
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

/** A small "Supporter" pill in the accent, styled like [StatusPill], once this phone has donated. */
@Composable
fun SupporterBadge(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (!Donation.enabled || !remember { Donation.isUnlocked(context) }) return
    val color = Dash.Accent
    Row(
        modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.45f), CircleShape)
            .padding(start = 7.dp, end = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Favorite, contentDescription = null, tint = color, modifier = Modifier.size(10.dp))
        Spacer(Modifier.width(4.dp))
        // The version line's own size, so the pill sits in the line instead of pushing it apart.
        Text(
            stringResource(R.string.supporter_badge),
            color = color,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        )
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
                .putExtra(UsbLinkForegroundService.EXTRA_MODE, mode.key),
        )
    }
}

@Composable
fun HomeScreen(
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
    // Only Android Auto needs its server: the phone screen and the apps without Android Auto do not.
    val noServer = mode != AppSettings.CarMode.AA
    val state = homeState(serverRunning, carConnected, connection.wireless, noServer)
    val askPrompt = rememberPhoneScreenPrompt()
    // Ask as soon as the car waits for it, or when the driver came here from the notification.
    LaunchedEffect(connection.needsPhoneConsent, askPhoneScreen) {
        if (askPhoneScreen) onPhoneScreenAsked()
        if (connection.needsPhoneConsent && !connection.phoneScreen) askPrompt()
    }
    val tone = when (state) {
        HomeState.NEEDS_TAP, HomeState.NOT_FOUND -> Tone.Alert
        HomeState.CONNECTED, HomeState.WAITING_HOTSPOT -> Tone.Live
        HomeState.READY -> Tone.Idle
    }
    // Landscape gives the controls their own column; stacked, they left the status a sliver.
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // Holiday decorations sit behind everything and never change the status colours.
    val festive = rememberFestiveDay()
    // On an ordinary day, the sky of the hour instead: a lighter touch than a holiday.
    val sky = rememberSky(festive)
    Box(Modifier.fillMaxSize().dashGlow(tone.glow).festiveGlow(festive).skyGlow(sky)) {
    FestiveDecoration(festive, Modifier.matchParentSize())
    SkyAmbience(sky, Modifier.matchParentSize())
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        if (festive != null) Spacer(Modifier.height(FestiveBand))
        HomeHeader(state, festive, sky)
        val statusPane: @Composable ColumnScope.() -> Unit = {
            HomeStatus(state, tone, connection, mode, festive)
        }
        val controlPane: @Composable ColumnScope.() -> Unit = {
            HomeControls(
                state = state,
                tone = tone,
                steps = homeSteps(state, serverRunning, noServer, carConnected, connection),
                mode = mode,
                askPhone = state == HomeState.CONNECTED && phoneMode && !connection.phoneScreen,
                onAskPhone = askPrompt,
                onMode = { i ->
                    mode = AppSettings.CarMode.entries[i]
                    setCarMode(context, mode)
                },
                onNeedDonation = onNeedDonation,
            )
        }
        if (landscape) {
            Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Dash.Space.lg), horizontalArrangement = Arrangement.spacedBy(Dash.Space.lg)) {
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, content = statusPane)
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = Dash.Space.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    content = controlPane,
                )
            }
        } else {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = Dash.Space.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = statusPane,
            )
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Dash.Space.lg).padding(bottom = Dash.Space.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = controlPane,
            )
        }
    }
    }
}

/** "AA Bridge • Offline", the car and version, and the holiday greeting; Settings is in the bottom bar. */
@Composable
private fun HomeHeader(state: HomeState, festive: FestiveDay?, sky: dev.caraalink.ui.theme.DayPart?) {
    val (status, statusColor) = when (state) {
        HomeState.NEEDS_TAP, HomeState.NOT_FOUND -> R.string.home_pill_offline to Dash.Orange
        // Ready and Live stay green whatever the accent, like a dashboard lamp.
        HomeState.READY -> R.string.home_pill_ready to StatusGreen
        HomeState.WAITING_HOTSPOT -> R.string.home_pill_connecting to Dash.Teal
        HomeState.CONNECTED -> R.string.home_pill_live to StatusGreen
    }
    Column(Modifier.fillMaxWidth().padding(start = Dash.Space.lg, end = Dash.Space.lg, top = Dash.Space.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppTile()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.home_brand),
                        color = Dash.Text,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold),
                        maxLines = 1,
                    )
                    SupporterBadge(Modifier.padding(start = 8.dp))
                }
                // "● Ready · Suzuki XL7 · v1.19.1": the state in its colour, then the car and the version.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(statusColor, CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(status).removePrefix("● ").removePrefix("• "),
                        color = statusColor,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                        maxLines = 1,
                    )
                    Text(
                        "  •  ${AppSettings.carName(LocalContext.current)}  •  v${dev.caraalink.BuildConfig.VERSION_NAME}",
                        color = Dash.Muted,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(Dash.Space.sm))
        GreetingCard(festive, sky)
    }
}

private val StatusGreen = androidx.compose.ui.graphics.Color(0xFF4ADE80)

/** The app's mark: the car on a rounded tile in the accent gradient, with a soft glow. */
@Composable
private fun AppTile() {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .size(48.dp)
            .shadow(12.dp, shape, ambientColor = Dash.Accent, spotColor = Dash.Accent)
            .clip(shape)
            .background(Brush.linearGradient(listOf(Dash.Accent, Dash.Teal))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = Dash.OnAccent, modifier = Modifier.size(24.dp))
    }
}

/** The dial, what is going on in one line, and what Android Auto plays or where it navigates. */
@Composable
private fun ColumnScope.HomeStatus(state: HomeState, tone: Tone, connection: ConnectionSnapshot, mode: AppSettings.CarMode, festive: FestiveDay?) {
    val context = LocalContext.current
    val carName = AppSettings.carName(context)
    // The dial takes what the words and controls leave, up to 264 dp: on a short screen (or with a large
    // system font) it shrinks instead of pushing the title and the now-playing pill out of sight.
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        val dial = minOf(maxHeight, maxWidth * 0.78f, 264.dp)
        if (dial >= 96.dp) HeroRing(
            tone = tone,
            icon = when (state) {
                HomeState.NEEDS_TAP -> painterResource(R.drawable.ic_power)
                HomeState.NOT_FOUND -> rememberVectorPainter(Icons.Rounded.Warning)
                else -> painterResource(R.drawable.ic_car)
            },
            label = stringResource(
                when (state) {
                    HomeState.READY -> R.string.ring_ready
                    HomeState.WAITING_HOTSPOT -> R.string.ring_connecting
                    HomeState.CONNECTED -> R.string.ring_connected
                    HomeState.NEEDS_TAP -> R.string.ring_needs_tap
                    HomeState.NOT_FOUND -> R.string.ring_not_found
                },
            ),
            caption = if (state == HomeState.NEEDS_TAP) stringResource(R.string.hero_tap) else null,
            progress = when (state) {
                HomeState.NEEDS_TAP -> 1f / 3
                HomeState.READY, HomeState.NOT_FOUND -> 2f / 3
                else -> 0f
            },
            spinning = state == HomeState.WAITING_HOTSPOT,
            pulse = when (state) {
                HomeState.NEEDS_TAP -> Pulse.INVITE
                HomeState.READY -> Pulse.CALM
                HomeState.WAITING_HOTSPOT -> Pulse.SEARCH
                HomeState.NOT_FOUND -> Pulse.WARN
                HomeState.CONNECTED -> Pulse.LIVE
            },
            done = state == HomeState.CONNECTED,
            size = dial,
        )
    }
    Spacer(Modifier.height(Dash.Space.md))
    val portsBusy = connection.hotspotStatus == HotspotStatus.PORTS_BUSY
    val title = when (state) {
        HomeState.READY -> stringResource(R.string.home_ready_title)
        HomeState.NEEDS_TAP -> stringResource(R.string.home_needs_tap_title)
        HomeState.CONNECTED -> stringResource(R.string.ring_connected)
        HomeState.WAITING_HOTSPOT -> stringResource(R.string.home_hotspot_waiting_title)
        HomeState.NOT_FOUND -> stringResource(if (portsBusy) R.string.home_ports_busy_title else R.string.home_not_found_title)
    }
    val subtitle = when (state) {
        HomeState.NEEDS_TAP -> stringResource(R.string.home_step_of, 1, stringResource(R.string.home_step_server_off))
        HomeState.READY -> stringResource(R.string.home_step_of, 2, stringResource(R.string.home_step_hotspot))
        HomeState.NOT_FOUND -> stringResource(if (portsBusy) R.string.home_ports_busy_body else R.string.home_not_found_body)
        HomeState.WAITING_HOTSPOT -> when (connection.hotspotStatus) {
            HotspotStatus.SEARCHING -> stringResource(R.string.home_hotspot_searching)
            HotspotStatus.GREETED -> stringResource(R.string.home_hotspot_greeted)
            HotspotStatus.SILENT -> stringResource(R.string.home_hotspot_silent)
            HotspotStatus.NOT_FOUND -> stringResource(R.string.home_hotspot_not_found)
            HotspotStatus.PORTS_BUSY -> stringResource(R.string.home_ports_busy_body)
            HotspotStatus.HOTSPOT_OFF -> stringResource(R.string.home_hotspot_off)
            HotspotStatus.IDLE -> stringResource(R.string.home_step_of, 3, stringResource(R.string.home_step_waiting))
        }
        HomeState.CONNECTED -> when {
            connection.phoneScreen -> stringResource(R.string.home_phone_on, carName)
            mode == AppSettings.CarMode.PHONE -> stringResource(R.string.phone_screen_waiting_body)
            mode == AppSettings.CarMode.APPS -> stringResource(R.string.home_apps_on, carName)
            else -> stringResource(R.string.home_connected_on, carName)
        }
    }
    Text(title, style = MaterialTheme.typography.headlineMedium, color = Dash.Text, textAlign = TextAlign.Center)
    Spacer(Modifier.height(Dash.Space.sm))
    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Dash.Muted, textAlign = TextAlign.Center)
    if (state == HomeState.WAITING_HOTSPOT) {
        // A head unit with a manual address field can be pointed straight at us.
        connection.hotspotAddress?.let {
            Spacer(Modifier.height(Dash.Space.xs))
            Text(stringResource(R.string.home_hotspot_address, it), style = MaterialTheme.typography.bodySmall, color = Dash.Muted, textAlign = TextAlign.Center)
        }
    }
    // The cable needs no button and no hotspot: plugging in opens AA Bridge and connects.
    if (state == HomeState.READY || state == HomeState.NOT_FOUND) {
        Spacer(Modifier.height(Dash.Space.md))
        // What keeps the drive alive with the screen off comes first, before the holiday card and the tip.
        when (rememberBackgroundFix()) {
            BackgroundFix.BATTERY -> InfoNote(
                painterResource(R.drawable.ic_power), stringResource(R.string.home_background_battery), Dash.Amber,
            ) { BackgroundGuard.askUnrestricted(context) }
            BackgroundFix.AUTOSTART -> InfoNote(
                painterResource(R.drawable.ic_power), stringResource(R.string.home_background_autostart), Dash.Amber,
            ) {
                AppSettings.setAutostartOpened(context)
                BackgroundGuard.openAutostart(context)
            }
            // On a holiday the tribute card takes the tip's place, until the driver closes it.
            null -> if (!FestiveCard(festive)) InfoNote(painterResource(R.drawable.ic_usb), stringResource(R.string.home_usb_short))
        }
    }
    if (state == HomeState.CONNECTED) {
        val turn = connection.nextTurn
        val song = connection.nowPlaying
        when {
            turn?.road != null || turn?.distance != null -> {
                Spacer(Modifier.height(Dash.Space.lg))
                NowPlayingPill(rememberVectorPainter(Icons.Rounded.Place), turn?.road ?: turn?.distance ?: "", turn?.distance.takeIf { turn?.road != null }, playing = false, bars = false)
            }
            song != null && (song.title != null || song.artist != null) -> {
                Spacer(Modifier.height(Dash.Space.lg))
                NowPlayingPill(painterResource(R.drawable.ic_music_note), song.title ?: song.artist ?: "", song.artist.takeIf { song.title != null }, song.playing)
            }
        }
    }
    Spacer(Modifier.height(Dash.Space.md))
}

/** What the phone still needs so its battery saver does not end a drive with the screen off. */
private enum class BackgroundFix { BATTERY, AUTOSTART }

/** Read again each time Home comes back, so the note goes away once the driver has fixed it in Settings. */
@Composable
private fun rememberBackgroundFix(): BackgroundFix? {
    val context = LocalContext.current
    var fix by remember { mutableStateOf(backgroundFix(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { fix = backgroundFix(context) }
    }
    return fix
}

private fun backgroundFix(context: Context): BackgroundFix? = when {
    !BackgroundGuard.unrestricted(context) -> BackgroundFix.BATTERY
    BackgroundGuard.hasAutostartPage() && !AppSettings.autostartOpened(context) -> BackgroundFix.AUTOSTART
    else -> null
}

/** Server → Hotspot → Car as the driver sees them; the first one not done is the one to act on. */
@Composable
private fun homeSteps(state: HomeState, serverRunning: Boolean, noServer: Boolean, carConnected: Boolean, connection: ConnectionSnapshot): List<Step> {
    val usb = connection.link == dev.caraalink.connection.CarLink.USB
    val greeted = state == HomeState.WAITING_HOTSPOT && connection.hotspotStatus == HotspotStatus.GREETED
    val server = when {
        serverRunning -> Step(painterResource(R.drawable.ic_server), stringResource(R.string.tile_server), stringResource(R.string.step_running), StepState.DONE)
        // Only Android Auto uses the server, so a stopped one is no fault in the other modes.
        noServer -> Step(painterResource(R.drawable.ic_server), stringResource(R.string.tile_server), stringResource(R.string.step_not_needed), StepState.PENDING)
        else -> Step(painterResource(R.drawable.ic_server), stringResource(R.string.tile_server), stringResource(R.string.step_off), StepState.ACTIVE)
    }
    val linkIcon = painterResource(if (usb) R.drawable.ic_usb else R.drawable.ic_wifi)
    val linkName = stringResource(if (usb) R.string.tile_usb else R.string.tile_hotspot)
    val link = when {
        carConnected -> Step(linkIcon, linkName, stringResource(if (usb) R.string.step_cable else R.string.step_linked), StepState.DONE)
        greeted -> Step(linkIcon, linkName, stringResource(R.string.step_linked), StepState.DONE)
        state == HomeState.WAITING_HOTSPOT -> Step(linkIcon, linkName, stringResource(R.string.step_searching), StepState.ACTIVE)
        state == HomeState.READY || state == HomeState.NOT_FOUND -> Step(linkIcon, linkName, stringResource(R.string.step_waiting), StepState.ACTIVE)
        else -> Step(linkIcon, linkName, stringResource(R.string.step_waiting), StepState.PENDING)
    }
    val car = when {
        carConnected -> Step(painterResource(R.drawable.ic_car), stringResource(R.string.tile_car), stringResource(R.string.step_online), StepState.DONE)
        greeted -> Step(painterResource(R.drawable.ic_car), stringResource(R.string.tile_car), stringResource(R.string.step_waiting), StepState.ACTIVE)
        else -> Step(painterResource(R.drawable.ic_car), stringResource(R.string.tile_car), stringResource(R.string.step_waiting), StepState.PENDING)
    }
    return listOf(server, link, car)
}

/** Steps, the mode, the one action that moves things on, and the footer links. */
@Composable
private fun HomeControls(
    state: HomeState,
    tone: Tone,
    steps: List<Step>,
    mode: AppSettings.CarMode,
    askPhone: Boolean,
    onAskPhone: () -> Unit,
    onMode: (Int) -> Unit,
    onNeedDonation: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val idle = state == HomeState.READY || state == HomeState.NOT_FOUND
    StepTrack(steps, tone, Modifier.padding(horizontal = Dash.Space.sm))
    Spacer(Modifier.height(Dash.Space.md))
    // Mode and picture share one row before connecting, so the dial above keeps its room.
    val aa = stringResource(R.string.mode_aa)
    val phone = stringResource(R.string.mode_phone)
    val apps = stringResource(R.string.mode_apps)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dash.Space.sm)) {
        SegmentedPicker(
            listOf(
                Segment(painterResource(R.drawable.ic_car), if (idle) stringResource(R.string.mode_aa_short) else aa, aa),
                Segment(painterResource(R.drawable.ic_phone_android), if (idle) stringResource(R.string.mode_phone_short) else phone, phone),
                Segment(painterResource(R.drawable.ic_apps), if (idle) stringResource(R.string.mode_apps_short) else apps, apps),
            ),
            // Same order as AppSettings.CarMode: AA, phone, apps.
            selected = mode.ordinal,
            onSelect = onMode,
            modifier = Modifier.weight(1.25f),
            height = 48.dp,
            accent = tone.start,
        )
        if (idle) {
            // Picture choice before connecting; it writes the Advanced video keys, read at the next connect.
            var quality by remember { mutableStateOf(AppSettings.quality(context)) }
            SegmentedPicker(
                listOf(Segment(null, stringResource(R.string.quality_smooth)), Segment(null, stringResource(R.string.quality_clear))),
                selected = if (quality == AppSettings.Quality.SMOOTH) 0 else 1,
                onSelect = { i ->
                    quality = if (i == 0) AppSettings.Quality.SMOOTH else AppSettings.Quality.CLEAR
                    AppSettings.setQuality(context, quality)
                },
                modifier = Modifier.weight(1f),
                height = 48.dp,
            )
        }
    }
    Spacer(Modifier.height(Dash.Space.md))
    // Cancelled the prompt: one tap asks again.
    if (askPhone) {
        GradientButton(stringResource(R.string.phone_screen_ask), Tone.Live, Dash.OnAccent, onClick = onAskPhone)
        Spacer(Modifier.height(Dash.Space.sm))
    }
    // The main action, with Hotspot settings and Send log as icon buttons on either side.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dash.Space.sm), verticalAlignment = Alignment.CenterVertically) {
        if (idle || state == HomeState.WAITING_HOTSPOT) {
            GlassIconButton(painterResource(R.drawable.ic_wifi), stringResource(R.string.home_hotspot_settings)) { openHotspotSettings(context) }
        }
        val main = Modifier.weight(1f)
        when (state) {
            HomeState.NEEDS_TAP -> GradientButton(stringResource(R.string.open_aa), Tone.Alert, Dash.OnAmber, painterResource(R.drawable.ic_open_in_new), main) {
                AndroidAutoServer.openSettings(context)
            }
            // The only gate: before a new connection, never during one.
            HomeState.READY, HomeState.NOT_FOUND -> GradientButton(stringResource(R.string.home_connect_car), Tone.Live, Dash.OnAccent, modifier = main) {
                if (Donation.mustDonate(context, carConnected = false)) onNeedDonation() else startHotspot(context)
            }
            HomeState.WAITING_HOTSPOT, HomeState.CONNECTED -> GlassButton(stringResource(R.string.home_disconnect), Dash.Orange, painterResource(R.drawable.ic_link_off), main) {
                stopLink(context)
            }
        }
        GlassIconButton(rememberVectorPainter(Icons.AutoMirrored.Rounded.Send), stringResource(R.string.home_send_logs)) { shareLogs(context, scope) }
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
    DashLink(stringResource(R.string.home_send_logs)) { shareLogs(context, scope) }
}

/** Zips the logs off the main thread and opens the share sheet. */
private fun shareLogs(context: Context, scope: kotlinx.coroutines.CoroutineScope) {
    scope.launch {
        runCatching { withContext(Dispatchers.IO) { DiagnosticLogger(context, "app").shareAllLogsIntent() } }
            .onSuccess { context.startActivity(Intent.createChooser(it, null)) }
            .onFailure { Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show() }
    }
}
