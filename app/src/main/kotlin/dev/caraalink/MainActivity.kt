package dev.caraalink

import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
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
import dev.caraalink.ui.SettingsScreen
import dev.caraalink.ui.SetupScreen
import dev.caraalink.ui.theme.AaBridgeTheme

enum class Screen { SETUP, HOME, SETTINGS, GUIDE_CONNECT, GUIDE_FERMATA, GUIDE_FAQ, ABOUT, CUSTOMIZE, DONATE }

/** The phone app: one Compose activity. */
class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"
        /** From the phone screen notification: open Home and show Android's screen-share prompt. */
        const val EXTRA_ASK_PHONE_SCREEN = "ask_phone_screen"
    }

    private val askPhoneScreen = mutableStateOf(false)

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
        if (intent.getBooleanExtra(EXTRA_ASK_PHONE_SCREEN, false)) askPhoneScreen.value = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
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
        // Installed before setup asked for Bluetooth: ask once here, for the steering-wheel keys.
        if (savedInstanceState == null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
            AppSettings.setupComplete(this) &&
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 7)
        }
        if (savedInstanceState == null) startUsbIfAttached(intent)
        val carConnected = { ConnectionStateHolder.snapshot.phase.isCarConnected() }
        val firstScreen = when {
            !AppSettings.setupComplete(this) -> Screen.SETUP
            Donation.mustDonate(this, carConnected()) -> Screen.DONATE
            else -> Screen.HOME
        }
        if (intent?.getBooleanExtra(EXTRA_ASK_PHONE_SCREEN, false) == true) askPhoneScreen.value = true
        setContent {
            AaBridgeTheme {
                var screen by rememberSaveable { mutableStateOf(firstScreen) }
                var fromSettings by rememberSaveable { mutableStateOf(false) }
                val back = {
                    screen = if (fromSettings && screen != Screen.HOME && screen != Screen.SETTINGS && screen != Screen.SETUP && screen != Screen.DONATE) Screen.SETTINGS else Screen.HOME
                    if (screen == Screen.HOME) fromSettings = false
                }
                // The notification lands on Home whatever screen was open.
                if (askPhoneScreen.value && screen != Screen.SETUP && screen != Screen.DONATE) screen = Screen.HOME
                // Back on the donation screen leaves the app, as on Home.
                // Back leaves a donation page that was opened by choice (Settings → Dukung), not the gate.
                val gated = screen == Screen.DONATE && Donation.mustDonate(this@MainActivity, carConnected())
                BackHandler(enabled = screen != Screen.HOME && screen != Screen.SETUP && !gated) { back() }
                when (screen) {
                    Screen.SETUP -> SetupScreen(onDone = { screen = Screen.HOME })
                    Screen.DONATE -> DonateScreen(onUnlocked = { screen = Screen.HOME })
                    Screen.HOME -> HomeScreen(
                        onOpenSettings = { screen = Screen.SETTINGS },
                        onNeedDonation = { screen = Screen.DONATE },
                        askPhoneScreen = askPhoneScreen.value,
                        onPhoneScreenAsked = { askPhoneScreen.value = false },
                    )
                    Screen.SETTINGS -> SettingsScreen(
                        onBack = back,
                        onGuide = { guide ->
                            fromSettings = true
                            screen = when (guide) {
                                Guide.CONNECT -> Screen.GUIDE_CONNECT
                                Guide.FERMATA -> Screen.GUIDE_FERMATA
                                Guide.FAQ -> Screen.GUIDE_FAQ
                            }
                        },
                        onAbout = { fromSettings = true; screen = Screen.ABOUT },
                        onCustomize = { fromSettings = true; screen = Screen.CUSTOMIZE },
                        onRunSetup = { fromSettings = false; screen = Screen.SETUP },
                        onDonate = { fromSettings = false; screen = Screen.DONATE },
                    )
                    Screen.GUIDE_CONNECT -> GuideScreen(Guide.CONNECT, onBack = back)
                    Screen.GUIDE_FERMATA -> GuideScreen(Guide.FERMATA, onBack = back)
                    Screen.GUIDE_FAQ -> GuideScreen(Guide.FAQ, onBack = back)
                    Screen.CUSTOMIZE -> CustomizeScreen(onBack = back)
                    Screen.ABOUT -> AboutScreen(onBack = back)
                }
            }
        }
    }
}
