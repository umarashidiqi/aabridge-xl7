package dev.caraalink.settings

import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import dev.caraalink.ui.AdvancedScreen
import dev.caraalink.ui.theme.AaBridgeTheme

/** Settings › Advanced (ui/AdvancedScreen.kt), its own activity because Settings and the guides open it. */
class SettingsActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) =
        super.attachBaseContext(dev.caraalink.LocaleWrap.wrap(newBase))

    // AA has no mid-session resolution/DPI renegotiation (confirmed --
    // see claude/roadmap.md): the only way a changed setting here takes
    // effect on an already-running AA session is a full reconnect,
    // which CarSession arms dev.caraalink.aa.AaReconnectBus to do.
    private val videoSettingKeys = setOf(
        "video_frame_rate", "aa_auto_crop", "aa_full_apps", "video_downscale_720p",
        "aa_dev_head_unit", "aa_nav_status",
    )
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in videoSettingKeys) {
            val reconnect = dev.caraalink.aa.AaReconnectBus.onVideoSettingsChanged
            if (reconnect != null) {
                Toast.makeText(this, "Menyambung ulang Android Auto dengan pengaturan baru…", Toast.LENGTH_SHORT).show()
                reconnect()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AaBridgeTheme { AdvancedScreen(onBack = { finish() }) } }
    }

    override fun onResume() {
        super.onResume()
        PreferenceManager.getDefaultSharedPreferences(this).registerOnSharedPreferenceChangeListener(prefsListener)
    }

    override fun onPause() {
        PreferenceManager.getDefaultSharedPreferences(this).unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onPause()
    }
}
