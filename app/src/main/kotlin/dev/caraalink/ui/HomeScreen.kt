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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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

/**
 * A small "Supporter" pill in the accent, styled like [StatusPill], once this phone has donated. The word
 * never wraps: where it does not fit (a narrow phone, a large system font) the heart shows alone.
 */
@Composable
fun SupporterBadge(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (!Donation.enabled || !remember { Donation.isUnlocked(context) }) return
    val color = Dash.Accent
    val label = stringResource(R.string.supporter_badge)
    // The version line's own size, so the pill sits in the line instead of pushing it apart.
    val style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    val labelWidth = with(LocalDensity.current) { remember(label, style, this) { measurer.measure(label, style).size.width.toDp() } }
    BoxWithConstraints(modifier) {
        // The padding (7 + 9) and the heart with its gap (10 + 4) around the word.
        val withLabel = maxWidth >= labelWidth + 30.dp
        Row(
            Modifier
                .clip(CircleShape)
                .background(color.copy(alpha = 0.12f))
                .border(1.dp, color.copy(alpha = 0.45f), CircleShape)
                .padding(start = 7.dp, end = if (withLabel) 9.dp else 7.dp, top = if (withLabel) 0.dp else 4.dp, bottom = if (withLabel) 0.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Favorite, contentDescription = label, tint = color, modifier = Modifier.size(10.dp))
            if (withLabel) {
                Spacer(Modifier.width(4.dp))
                Text(label, color = color, style = style, maxLines = 1, softWrap = false)
            }
        }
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
    val idle = state == HomeState.READY || state == HomeState.NOT_FOUND
    // Landscape gives the modes their own column; upright, everything fits one screen.
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // Holiday decorations sit behind everything and never change the status colours.
    val festive = rememberFestiveDay()
    // On an ordinary day, the sky of the hour instead: a wash of colour and the greeting. The sun or moon
    // in the corner stays off here, where the weather pill sits.
    val sky = rememberSky(festive)
    Box(Modifier.fillMaxSize().homeBackdrop().festiveGlow(festive).skyGlow(sky)) {
    FestiveDecoration(festive, Modifier.matchParentSize())
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        if (festive != null) Spacer(Modifier.height(FestiveBand))
        // The greeting, and what keeps a drive alive with the screen off: it decides whether the connection holds.
        val intro: @Composable () -> Unit = {
            GreetingBlock(festive, sky, ready = state == HomeState.READY, Modifier.padding(top = 10.dp))
            if (idle) BackgroundNote(Modifier.padding(top = 8.dp))
            LinkTroubleNotes(Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(10.dp))
        }
        val hero: @Composable (Modifier) -> Unit = { heroModifier ->
            HeroCard(heroModifier) {
                HomeHero(state, tone, connection, mode)
                HomeActions(
                    state = state,
                    askPhone = state == HomeState.CONNECTED && phoneMode && !connection.phoneScreen,
                    onAskPhone = askPrompt,
                    onNeedDonation = onNeedDonation,
                )
                if (state == HomeState.CONNECTED) NowPlaying(connection)
            }
        }
        // What the car shows, and the picture before connecting.
        val carScreen: @Composable () -> Unit = {
            HomeSectionTitle(painterResource(R.drawable.ic_grid), stringResource(R.string.home_mode_title))
            HomeModes(mode) { picked ->
                mode = picked
                setCarMode(context, picked)
            }
            if (idle) {
                Spacer(Modifier.height(8.dp))
                QualityRow()
            }
        }
        if (landscape) {
            Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = PAGE), horizontalArrangement = Arrangement.spacedBy(Dash.Space.lg)) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    HomeHeader(festive)
                    intro()
                    hero(Modifier.weight(1f).padding(bottom = 12.dp))
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    carScreen()
                }
            }
        } else {
            // The hero card takes what the rest leaves, so a tall phone sees everything without scrolling.
            // On a shorter one it keeps HERO_MIN, room for the dial, and the page scrolls a little instead.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val density = LocalDensity.current
                var above by remember { mutableStateOf(0.dp) }
                var below by remember { mutableStateOf(0.dp) }
                val heroHeight = maxOf(maxHeight - above - below, HERO_MIN)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PAGE)) {
                    Column(Modifier.onSizeChanged { above = with(density) { it.height.toDp() } }) {
                        HomeHeader(festive)
                        intro()
                    }
                    hero(Modifier.height(heroHeight))
                    Column(Modifier.onSizeChanged { below = with(density) { it.height.toDp() } }) {
                        Spacer(Modifier.height(12.dp))
                        carScreen()
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }
    }
}

/** The page's side margin. */
private val PAGE = 18.dp
/** The hero card's least height: the dial at its smallest, the words and the button. */
private val HERO_MIN = 330.dp

/** The app's tile, "AA Bridge" with the car and version under it, and the weather on the right. */
@Composable
private fun HomeHeader(festive: FestiveDay?) {
    val context = LocalContext.current
    val now = rememberNow()
    val weather = remember(now) { dev.caraalink.car.PanelInfo.freshWeather(System.currentTimeMillis()) }
    val wide = LocalConfiguration.current.screenWidthDp >= 360
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppTile()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val brand = stringResource(R.string.home_brand)
                Text(
                    buildAnnotatedString {
                        // "AA" in the accent, "Bridge" in white, as on the tile.
                        if (brand.startsWith("AA")) {
                            withStyle(SpanStyle(color = Dash.Emerald)) { append("AA") }
                            append(brand.removePrefix("AA"))
                        } else append(brand)
                    },
                    color = Dash.Text,
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
                    maxLines = 1,
                )
                if (wide) SupporterBadge(Modifier.padding(start = 8.dp).weight(1f, fill = false))
            }
            Text(
                "${AppSettings.carName(context)} • v${dev.caraalink.BuildConfig.VERSION_NAME}",
                color = Dash.HomeMuted,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        WeatherPill(weather, Modifier.padding(start = 8.dp))
    }
}

/** The app's mark: the car on a rounded tile in the accent gradient, with a soft glow. */
@Composable
private fun AppTile() {
    val shape = RoundedCornerShape(15.dp)
    Box(
        Modifier
            .size(48.dp)
            .shadow(24.dp, shape, ambientColor = Dash.Accent.copy(alpha = 0.35f), spotColor = Dash.Accent.copy(alpha = 0.35f))
            .clip(shape)
            .background(Brush.linearGradient(listOf(Dash.Accent, Dash.Teal))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = Dash.OnEmerald, modifier = Modifier.size(24.dp))
    }
}

/** The dial, the chip with the step, the title and what to do now. */
@Composable
private fun ColumnScope.HomeHero(state: HomeState, tone: Tone, connection: ConnectionSnapshot, mode: AppSettings.CarMode) {
    val carName = AppSettings.carName(LocalContext.current)
    val copy = homeCopy(state, connection.hotspotStatus, mode, connection.phoneScreen)
    // The dial takes what the words and button leave, up to DIAL: on a short phone or with a large system
    // font it shrinks, and goes rather than pushing the button out of sight.
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val dial = minOf(maxHeight, DIAL)
        if (dial >= MIN_DIAL) HeroRing(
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
            caption = null,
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
            iconTint = Dash.Text,
            iconSize = 34.dp,
        )
    }
    Spacer(Modifier.height(6.dp))
    StateChip(if (copy.step != null) stringResource(copy.chip, copy.step) else stringResource(copy.chip), copy.chipTone)
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(copy.title),
        style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
        color = Dash.Text,
        textAlign = TextAlign.Center,
        maxLines = 2,
    )
    Spacer(Modifier.height(4.dp))
    Text(
        if (copy.bodyNamesCar) stringResource(copy.body, carName) else stringResource(copy.body),
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
        color = Dash.HomeBody,
        textAlign = TextAlign.Center,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 310.dp),
    )
    if (state == HomeState.WAITING_HOTSPOT) {
        // A head unit with a manual address field can be pointed straight at us.
        connection.hotspotAddress?.let {
            Spacer(Modifier.height(Dash.Space.xs))
            Text(stringResource(R.string.home_hotspot_address, it), style = MaterialTheme.typography.bodySmall, color = Dash.HomeMuted, textAlign = TextAlign.Center)
        }
    }
    Spacer(Modifier.height(12.dp))
}

private val DIAL = 112.dp
/** Below this the dial says nothing a glance can read; the chip and words carry the state alone. */
private val MIN_DIAL = 84.dp

/** Where Android Auto navigates, else what plays, as a pill under the button. */
@Composable
private fun NowPlaying(connection: ConnectionSnapshot) {
    val turn = connection.nextTurn
    val song = connection.nowPlaying
    when {
        turn?.road != null || turn?.distance != null -> {
            Spacer(Modifier.height(12.dp))
            NowPlayingPill(rememberVectorPainter(Icons.Rounded.Place), turn?.road ?: turn?.distance ?: "", turn?.distance.takeIf { turn?.road != null }, playing = false, bars = false)
        }
        song != null && (song.title != null || song.artist != null) -> {
            Spacer(Modifier.height(12.dp))
            NowPlayingPill(painterResource(R.drawable.ic_music_note), song.title ?: song.artist ?: "", song.artist.takeIf { song.title != null }, song.playing)
        }
    }
}

/**
 * What keeps a drive alive with the screen off, as a card with its button. Read again each time Home
 * comes back, so it goes once the driver has fixed it in Settings.
 */
@Composable
private fun BackgroundNote(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val fix = rememberBackgroundFix() ?: return
    Box(modifier) {
        ActionNote(
            painterResource(R.drawable.ic_power), stringResource(R.string.home_background_title),
            stringResource(if (fix == BackgroundFix.BATTERY) R.string.home_background_body else R.string.home_background_autostart),
            stringResource(R.string.home_background_allow), Dash.Amber,
        ) {
            if (fix == BackgroundFix.BATTERY) {
                BackgroundGuard.askUnrestricted(context)
            } else {
                AppSettings.setAutostartOpened(context)
                BackgroundGuard.openAutostart(context)
            }
        }
    }
}

/**
 * What a reconnect does not fix, above the connect button the driver reaches for: Android Auto's head unit
 * server stuck (it needs Stop and Start), or a USB cable that keeps dropping (a 2026-12-22 drive had both).
 */
@Composable
private fun LinkTroubleNotes(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val aaStuck by dev.caraalink.link.LinkTrouble.aaStuck.collectAsState()
    val usbFlaky by dev.caraalink.link.LinkTrouble.usbFlaky.collectAsState()
    if (aaStuck) {
        Box(modifier) {
            ActionNote(
                painterResource(R.drawable.ic_refresh), stringResource(R.string.home_aa_stuck_title),
                stringResource(R.string.home_aa_stuck_body), stringResource(R.string.home_aa_stuck_open), Dash.Amber,
                bodyLines = 4,
            ) { dev.caraalink.aa.AndroidAutoServer.openSettings(context) }
        }
    }
    if (usbFlaky) {
        Box(modifier) {
            ActionNote(
                painterResource(R.drawable.ic_usb), stringResource(R.string.home_usb_flaky_title),
                stringResource(R.string.home_usb_flaky_body), stringResource(R.string.home_usb_flaky_hotspot), Dash.Amber,
                bodyLines = 4,
            ) {
                // Over the hotspot instead, unless something is connected already.
                if (dev.caraalink.connection.ConnectionStateHolder.snapshot.link == dev.caraalink.connection.CarLink.NONE) startHotspot(context)
            }
        }
    }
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

/**
 * The one action that moves things on, and under it the cable hint and the hotspot settings; the
 * donation gate only before a new connection, never during one. Send log lives on Status.
 */
@Composable
private fun HomeActions(state: HomeState, askPhone: Boolean, onAskPhone: () -> Unit, onNeedDonation: () -> Unit) {
    val context = LocalContext.current
    val idle = state == HomeState.READY || state == HomeState.NOT_FOUND
    // Cancelled the prompt: one tap asks again.
    if (askPhone) {
        PillCtaButton(stringResource(R.string.phone_screen_ask), painterResource(R.drawable.ic_phone_android), CtaStyle.LIVE, onClick = onAskPhone)
        Spacer(Modifier.height(Dash.Space.sm))
    }
    when (state) {
        HomeState.NEEDS_TAP -> PillCtaButton(stringResource(R.string.open_aa), painterResource(R.drawable.ic_open_in_new), CtaStyle.ALERT) {
            AndroidAutoServer.openSettings(context)
        }
        // The button waits for the car over the hotspot, so no cable icon on it.
        HomeState.READY, HomeState.NOT_FOUND -> PillCtaButton(stringResource(R.string.home_connect_car), painterResource(R.drawable.ic_link), CtaStyle.LIVE) {
            if (Donation.mustDonate(context, carConnected = false)) onNeedDonation() else startHotspot(context)
        }
        HomeState.WAITING_HOTSPOT, HomeState.CONNECTED -> PillCtaButton(stringResource(R.string.home_disconnect), painterResource(R.drawable.ic_link_off), CtaStyle.QUIET) {
            stopLink(context)
        }
    }
    if (idle || state == HomeState.WAITING_HOTSPOT) {
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            // The cable needs no button: plugging it in opens AA Bridge and connects.
            if (idle) {
                Text(
                    stringResource(R.string.home_usb_hint_v8),
                    color = Dash.HomeMuted,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    modifier = Modifier.weight(1f).padding(start = 6.dp),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Text(
                stringResource(R.string.home_hotspot_settings) + " ›",
                color = Dash.EmeraldLight,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) { openHotspotSettings(context) }
                    .heightIn(min = 40.dp)
                    .wrapContentHeight()
                    .padding(horizontal = 8.dp),
            )
            if (!idle) Spacer(Modifier.weight(1f))
        }
    }
}

/** What the car shows, as three cards; the apps without Android Auto get a dot while their service is off. */
@Composable
private fun HomeModes(mode: AppSettings.CarMode, onMode: (AppSettings.CarMode) -> Unit) {
    val context = LocalContext.current
    val apps by dev.caraalink.appdisplay.AppDisplayClient.status.collectAsState()
    LaunchedEffect(Unit) { dev.caraalink.appdisplay.AppDisplayClient.refresh(context) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Same order as AppSettings.CarMode: AA, phone, apps.
        listOf(
            Triple(R.drawable.ic_car, R.string.mode_aa, R.string.mode_aa_sub),
            Triple(R.drawable.ic_phone_android, R.string.mode_phone, R.string.mode_phone_sub),
            Triple(R.drawable.ic_grid, R.string.mode_apps, R.string.mode_apps_sub),
        ).forEachIndexed { i, (icon, label, sub) ->
            val card = AppSettings.CarMode.entries[i]
            // Without Android Auto needs Android 11 (Wireless debugging): on 10 it says so instead of failing later.
            val unavailable = card == AppSettings.CarMode.APPS && !dev.caraalink.appdisplay.AppDisplayClient.supported
            ModeCard(
                painterResource(icon), stringResource(label), stringResource(if (unavailable) R.string.mode_apps_needs_android11 else sub),
                selected = card == mode,
                attention = card == AppSettings.CarMode.APPS && mode == card && apps != dev.caraalink.appdisplay.AppDisplayClient.Status.READY,
                modifier = Modifier.weight(1f),
            ) {
                when {
                    unavailable -> android.widget.Toast.makeText(
                        context, context.getString(R.string.car_apps_needs_android11, android.os.Build.VERSION.RELEASE), android.widget.Toast.LENGTH_LONG,
                    ).show()
                    card != mode -> onMode(card)
                }
            }
        }
    }
}

/** The picture before connecting; it writes the Advanced video keys, read at the next connect. */
@Composable
private fun QualityRow() {
    val context = LocalContext.current
    var quality by remember { mutableStateOf(AppSettings.quality(context)) }
    val smooth = quality == AppSettings.Quality.SMOOTH
    QualityCard(
        title = stringResource(R.string.home_video_quality),
        hint = stringResource(if (smooth) R.string.quality_smooth_hint else R.string.quality_clear_hint),
        options = listOf(stringResource(R.string.quality_smooth), stringResource(R.string.quality_clear)),
        selected = if (smooth) 0 else 1,
        onSelect = { i ->
            quality = if (i == 0) AppSettings.Quality.SMOOTH else AppSettings.Quality.CLEAR
            AppSettings.setQuality(context, quality)
        },
    )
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
internal fun shareLogs(context: Context, scope: kotlinx.coroutines.CoroutineScope) {
    scope.launch {
        runCatching { withContext(Dispatchers.IO) { DiagnosticLogger(context, "app").shareAllLogsIntent() } }
            .onSuccess { context.startActivity(Intent.createChooser(it, null)) }
            .onFailure { Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show() }
    }
}
