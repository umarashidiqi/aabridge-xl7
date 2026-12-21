package dev.caraalink

import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.setValue
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.donation.Donation
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.DonateScreen
import dev.caraalink.ui.isCarConnected
import dev.caraalink.ui.AboutScreen
import dev.caraalink.ui.CustomizeScreen
import dev.caraalink.ui.Guide
import dev.caraalink.ui.GuideScreen
import dev.caraalink.ui.HomeScreen
import dev.caraalink.ui.LogScreen
import dev.caraalink.ui.MainTabs
import dev.caraalink.ui.SettingsScreen
import dev.caraalink.ui.SetupScreen
import dev.caraalink.ui.StatusScreen
import dev.caraalink.ui.startHotspot
import dev.caraalink.ui.theme.AaBridgeTheme

enum class Screen { SETUP, HOME, SETTINGS, GUIDE_CONNECT, GUIDE_APPS, GUIDE_FERMATA, GUIDE_RADIO, GUIDE_FAQ, ABOUT, CUSTOMIZE, CAR_APPS, DONATE, LOGS, TRIP_BOOK, STATUS, CHANGELOG }

/** The phone app: one Compose activity. */
class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: android.content.Context) =
        super.attachBaseContext(dev.caraalink.LocaleWrap.wrap(newBase))

    companion object {
        private const val TAG = "MainActivity"
        /** From the phone screen notification: open Home and show Android's screen-share prompt. */
        const val EXTRA_ASK_PHONE_SCREEN = "ask_phone_screen"
        /** From the home-screen shortcut: connect over the hotspot as soon as the app opens. */
        const val ACTION_CONNECT = "dev.caraalink.action.CONNECT"
        /** From the upkeep reminder: open the Status tab. */
        const val EXTRA_OPEN_STATUS = "open_status"
    }

    /** Long-press-the-icon shortcut. Dynamic, so its intent targets this build's own package. */
    private fun publishConnectShortcut() {
        val intent = android.content.Intent(this, MainActivity::class.java).setAction(ACTION_CONNECT)
        val shortcut = androidx.core.content.pm.ShortcutInfoCompat.Builder(this, "connect")
            .setShortLabel(getString(R.string.shortcut_connect_short))
            .setLongLabel(getString(R.string.shortcut_connect_long))
            .setIcon(androidx.core.graphics.drawable.IconCompat.createWithResource(this, R.drawable.ic_car))
            .setIntent(intent)
            .build()
        runCatching { androidx.core.content.pm.ShortcutManagerCompat.addDynamicShortcuts(this, listOf(shortcut)) }
    }

    /** The "Sambungkan" shortcut: start the hotspot session, unless setup or a donation comes first. */
    private fun connectFromShortcut(intent: android.content.Intent?) {
        if (intent?.action != ACTION_CONNECT) return
        if (!AppSettings.setupComplete(this)) return
        if (Donation.mustDonate(this, ConnectionStateHolder.snapshot.phase.isCarConnected())) return
        startHotspot(this)
    }

    private val askPhoneScreen = mutableStateOf(false)
    private val openStatus = mutableStateOf(false)

    /**
     * Plugging the phone into the car opens AA Bridge with the accessory (manifest filter, the
     * same Carbit identity CarbitLink's own app matches). Start the cable session from here.
     * Reopened from recents, the intent is old: the cable may be long gone.
     */
    private fun startUsbIfAttached(intent: android.content.Intent?) {
        if (intent?.action != android.hardware.usb.UsbManager.ACTION_USB_ACCESSORY_ATTACHED) return
        if (intent.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        @Suppress("DEPRECATION")
        val accessory = intent.getParcelableExtra<android.hardware.usb.UsbAccessory>(android.hardware.usb.UsbManager.EXTRA_ACCESSORY) ?: return
        Log.i(TAG, "USB accessory attached: ${accessory.manufacturer}/${accessory.model}")
        // The same gate as the Connect button: before a new connection, never during one.
        if (Donation.mustDonate(this, ConnectionStateHolder.snapshot.phase.isCarConnected())) {
            Log.i(TAG, "USB: donation due -- showing the donation page instead of connecting")
            return
        }
        startForegroundService(
            android.content.Intent(this, dev.caraalink.service.UsbLinkForegroundService::class.java)
                .setAction(dev.caraalink.service.UsbLinkForegroundService.ACTION_START_USB)
                .putExtra(android.hardware.usb.UsbManager.EXTRA_ACCESSORY, accessory),
        )
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        startUsbIfAttached(intent)
        connectFromShortcut(intent)
        if (intent.getBooleanExtra(EXTRA_ASK_PHONE_SCREEN, false)) askPhoneScreen.value = true
        if (intent.getBooleanExtra(EXTRA_OPEN_STATUS, false)) openStatus.value = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Before super.onCreate: the splash (animated dial) hands over to the app theme here.
        installSplashScreen().setOnExitAnimationListener { splash ->
            // Leave softly: the dial grows a little as it fades, the page fades out over Home.
            runCatching {
                splash.iconView.animate().scaleX(1.12f).scaleY(1.12f).alpha(0f).setDuration(260L).start()
            }
            splash.view.animate().alpha(0f).setDuration(320L).withEndAction { splash.remove() }.start()
        }
        super.onCreate(savedInstanceState)
        // The app is always dark, so the system bar icons stay light even in the phone's light mode.
        enableEdgeToEdge(
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        Log.i(TAG, "onCreate: launch intent action=${intent?.action}")
        dev.caraalink.diagnostics.CrashMarker.consumeLastCrash(this)?.let { summary ->
            Toast.makeText(this, getString(R.string.restarted_after_crash, summary), Toast.LENGTH_LONG).show()
        }
        dev.caraalink.update.UpdateChecker.checkIfDue(this)
        if (savedInstanceState == null) Donation.syncTrial(this)
        if (savedInstanceState == null) startUsbIfAttached(intent)
        if (savedInstanceState == null) connectFromShortcut(intent)
        if (savedInstanceState == null) publishConnectShortcut()
        val carConnected = { ConnectionStateHolder.snapshot.phase.isCarConnected() }
        val firstScreen = when {
            !AppSettings.setupComplete(this) -> Screen.SETUP
            Donation.mustDonate(this, carConnected()) -> Screen.DONATE
            else -> Screen.HOME
        }
        if (intent?.getBooleanExtra(EXTRA_ASK_PHONE_SCREEN, false) == true) askPhoneScreen.value = true
        if (savedInstanceState == null && intent?.getBooleanExtra(EXTRA_OPEN_STATUS, false) == true) openStatus.value = true
        // Show "what's new" once after an update, then remember this version so it does not repeat.
        val showWhatsNew = savedInstanceState == null &&
            AppSettings.shouldShowWhatsNew(AppSettings.lastSeenVersionCode(this), BuildConfig.VERSION_CODE)
        if (savedInstanceState == null) AppSettings.setLastSeenVersionCode(this, BuildConfig.VERSION_CODE)
        setContent {
            AaBridgeTheme {
                var whatsNew by rememberSaveable { mutableStateOf(showWhatsNew) }
                var screen by rememberSaveable { mutableStateOf(firstScreen) }
                var fromSettings by rememberSaveable { mutableStateOf(false) }
                if (whatsNew) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { whatsNew = false },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { whatsNew = false }) {
                                androidx.compose.material3.Text(stringResource(R.string.whats_new_ok))
                            }
                        },
                        // After an update that mattered, a quiet way to give (again): Saweria for a donor,
                        // the donation page (with its back arrow) for everyone else.
                        dismissButton = if (!Donation.enabled) null else {
                            {
                                val donor = Donation.isUnlocked(this@MainActivity)
                                androidx.compose.material3.TextButton(onClick = {
                                    whatsNew = false
                                    if (donor) {
                                        Toast.makeText(this@MainActivity, R.string.donate_again_thanks, Toast.LENGTH_SHORT).show()
                                        Donation.openSaweria(this@MainActivity)
                                    } else if (screen != Screen.SETUP) {
                                        fromSettings = false
                                        screen = Screen.DONATE
                                    }
                                }) {
                                    androidx.compose.material3.Text(stringResource(if (donor) R.string.whats_new_support_again else R.string.settings_support))
                                }
                            }
                        },
                        title = { androidx.compose.material3.Text(stringResource(R.string.whats_new_title)) },
                        text = {
                            androidx.compose.material3.Text(
                                stringResource(R.string.whats_new),
                                Modifier.verticalScroll(rememberScrollState()),
                            )
                        },
                    )
                }
                val back = {
                    // Apps on the car is a page of the Android Auto look page: Back returns there.
                    screen = if (screen == Screen.CAR_APPS) Screen.CUSTOMIZE
                    else if (fromSettings && screen != Screen.HOME && screen != Screen.SETTINGS && screen != Screen.SETUP) Screen.SETTINGS else Screen.HOME
                    if (screen == Screen.HOME) fromSettings = false
                }
                // The notification lands on Home whatever screen was open.
                if (askPhoneScreen.value && screen != Screen.SETUP && screen != Screen.DONATE) screen = Screen.HOME
                // The upkeep reminder lands on the Status tab, unless setup or a donation comes first.
                if (openStatus.value) {
                    if (screen != Screen.SETUP && screen != Screen.DONATE) { screen = Screen.STATUS; fromSettings = false }
                    openStatus.value = false
                }
                // Back on the donation screen leaves the app, as on Home.
                // Back leaves a donation page that was opened by choice (Settings → Dukung), not the gate.
                val gated = screen == Screen.DONATE && Donation.mustDonate(this@MainActivity, carConnected())
                BackHandler(enabled = screen != Screen.HOME && screen != Screen.SETUP && !gated) { back() }
                when (screen) {
                    Screen.SETUP -> SetupScreen(onDone = { screen = Screen.HOME })
                    // A back arrow when the page was opened by choice; none at the gate.
                    Screen.DONATE -> DonateScreen(onBack = if (gated) null else back, onUnlocked = {
                        dev.caraalink.ui.theme.AccentPalette.apply(this@MainActivity)
                        screen = Screen.HOME
                    })
                    Screen.HOME, Screen.STATUS, Screen.SETTINGS -> MainTabs(screen, onTab = { screen = it; fromSettings = false }) {
                        when (screen) {
                            Screen.HOME -> HomeScreen(
                                onNeedDonation = { screen = Screen.DONATE },
                                askPhoneScreen = askPhoneScreen.value,
                                onPhoneScreenAsked = { askPhoneScreen.value = false },
                            )
                            Screen.STATUS -> StatusScreen()
                            // A tab of the bottom bar: no back arrow; Back still goes Home.
                            else -> SettingsScreen(
                                onBack = null,
                                onGuide = { guide ->
                                    fromSettings = true
                                    screen = when (guide) {
                                        Guide.CONNECT -> Screen.GUIDE_CONNECT
                                        Guide.APPS -> Screen.GUIDE_APPS
                                        Guide.FERMATA -> Screen.GUIDE_FERMATA
                                        Guide.RADIO -> Screen.GUIDE_RADIO
                                        Guide.FAQ -> Screen.GUIDE_FAQ
                                    }
                                },
                                onAbout = { fromSettings = true; screen = Screen.ABOUT },
                                onCustomize = { fromSettings = true; screen = Screen.CUSTOMIZE },
                                onTripBook = { fromSettings = true; screen = Screen.TRIP_BOOK },
                                onLogs = { fromSettings = true; screen = Screen.LOGS },
                                onChangelog = { fromSettings = true; screen = Screen.CHANGELOG },
                                onRunSetup = { fromSettings = false; screen = Screen.SETUP },
                                onDonate = { fromSettings = true; screen = Screen.DONATE },
                            )
                        }
                    }
                    Screen.GUIDE_CONNECT -> GuideScreen(Guide.CONNECT, onBack = back)
                    Screen.GUIDE_APPS -> GuideScreen(Guide.APPS, onBack = back)
                    Screen.GUIDE_FERMATA -> GuideScreen(Guide.FERMATA, onBack = back)
                    Screen.GUIDE_RADIO -> GuideScreen(Guide.RADIO, onBack = back)
                    Screen.GUIDE_FAQ -> GuideScreen(Guide.FAQ, onBack = back)
                    Screen.CUSTOMIZE -> CustomizeScreen(
                        onBack = back,
                        onDonate = { fromSettings = true; screen = Screen.DONATE },
                        onCarApps = { fromSettings = true; screen = Screen.CAR_APPS },
                    )
                    Screen.CAR_APPS -> dev.caraalink.ui.CarAppsScreen(onBack = back)
                    Screen.TRIP_BOOK -> dev.caraalink.ui.TripBookScreen(
                        onBack = back,
                        onDonate = { fromSettings = true; screen = Screen.DONATE },
                        onStatus = { fromSettings = false; screen = Screen.STATUS },
                    )
                    Screen.ABOUT -> AboutScreen(onBack = back)
                    Screen.LOGS -> LogScreen(onBack = back)
                    Screen.CHANGELOG -> dev.caraalink.ui.ChangelogScreen(onBack = back)
                }
            }
        }
    }
}
