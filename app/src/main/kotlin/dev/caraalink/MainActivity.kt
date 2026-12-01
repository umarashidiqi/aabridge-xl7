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
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.AboutScreen
import dev.caraalink.ui.CustomizeScreen
import dev.caraalink.ui.HelpScreen
import dev.caraalink.ui.HomeScreen
import dev.caraalink.ui.SettingsScreen
import dev.caraalink.ui.SetupScreen
import dev.caraalink.ui.theme.AaBridgeTheme

enum class Screen { SETUP, HOME, SETTINGS, HELP, ABOUT, CUSTOMIZE }

/** The phone app: one Compose activity. */
class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"
        /** From the phone screen notification: open Home and show Android's screen-share prompt. */
        const val EXTRA_ASK_PHONE_SCREEN = "ask_phone_screen"
    }

    private val askPhoneScreen = mutableStateOf(false)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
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
        val firstScreen = if (AppSettings.setupComplete(this)) Screen.HOME else Screen.SETUP
        if (intent?.getBooleanExtra(EXTRA_ASK_PHONE_SCREEN, false) == true) askPhoneScreen.value = true
        setContent {
            AaBridgeTheme {
                var screen by rememberSaveable { mutableStateOf(firstScreen) }
                var fromSettings by rememberSaveable { mutableStateOf(false) }
                val back = {
                    screen = if (fromSettings && (screen == Screen.HELP || screen == Screen.ABOUT || screen == Screen.CUSTOMIZE)) Screen.SETTINGS else Screen.HOME
                    if (screen == Screen.HOME) fromSettings = false
                }
                // The notification lands on Home whatever screen was open.
                if (askPhoneScreen.value && screen != Screen.SETUP) screen = Screen.HOME
                BackHandler(enabled = screen != Screen.HOME && screen != Screen.SETUP) { back() }
                when (screen) {
                    Screen.SETUP -> SetupScreen(onDone = { screen = Screen.HOME })
                    Screen.HOME -> HomeScreen(
                        onOpenSettings = { screen = Screen.SETTINGS },
                        askPhoneScreen = askPhoneScreen.value,
                        onPhoneScreenAsked = { askPhoneScreen.value = false },
                    )
                    Screen.SETTINGS -> SettingsScreen(
                        onBack = back,
                        onHelp = { fromSettings = true; screen = Screen.HELP },
                        onAbout = { fromSettings = true; screen = Screen.ABOUT },
                        onCustomize = { fromSettings = true; screen = Screen.CUSTOMIZE },
                    )
                    Screen.CUSTOMIZE -> CustomizeScreen(onBack = back)
                    Screen.HELP -> HelpScreen(onBack = back, onRunSetup = { fromSettings = false; screen = Screen.SETUP })
                    Screen.ABOUT -> AboutScreen(onBack = back)
                }
            }
        }
    }
}
