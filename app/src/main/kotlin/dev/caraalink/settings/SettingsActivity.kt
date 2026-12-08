package dev.caraalink.settings

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroup
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.caraalink.R
import dev.caraalink.ui.SubScreenHeader
import dev.caraalink.ui.theme.AaBridgeTheme

class SettingsActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) =
        super.attachBaseContext(dev.caraalink.LocaleWrap.wrap(newBase))
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The same back arrow and title as every other sub-page, above the preference list.
        val header = ComposeView(this).apply {
            setContent {
                AaBridgeTheme { SubScreenHeader(getString(R.string.settings_advanced), onBack = { finish() }) }
            }
        }
        val list = FrameLayout(this).apply { id = R.id.settings_container }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.caraalink_background))
            addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)
        // Clear of the status and navigation bars, whether or not the window draws behind them.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(R.id.settings_container, RootPreferenceFragment())
                .commit()
        }
    }

    class RootPreferenceFragment : PreferenceFragmentCompat() {

        // AA has no mid-session resolution/DPI renegotiation (confirmed --
        // see claude/roadmap.md): the only way a changed setting here takes
        // effect on an already-running AA session is a full reconnect,
        // which CarSession arms dev.caraalink.aa.AaReconnectBus to do.
        private val videoSettingKeys = setOf(
            "video_frame_rate", "aa_auto_crop", "video_downscale_720p",
            "aa_dev_head_unit", "aa_nav_status",
        )
        private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in videoSettingKeys) {
                val reconnect = dev.caraalink.aa.AaReconnectBus.onVideoSettingsChanged
                if (reconnect != null) {
                    Toast.makeText(requireContext(), "Menyambung ulang Android Auto dengan pengaturan baru…", Toast.LENGTH_SHORT).show()
                    reconnect()
                }
            }
        }

        override fun onResume() {
            super.onResume()
            preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(prefsListener)
        }

        override fun onPause() {
            preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(prefsListener)
            super.onPause()
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(dev.caraalink.R.xml.root_preferences, rootKey)
            // No row has an icon, so drop the icon column AndroidX keeps on the left of every row.
            fun flatten(p: Preference) {
                p.isIconSpaceReserved = false
                if (p is PreferenceGroup) for (i in 0 until p.preferenceCount) flatten(p.getPreference(i))
            }
            flatten(preferenceScreen)

            findPreference<Preference>("steering_test")?.setOnPreferenceClickListener {
                startActivity(android.content.Intent(requireContext(), SteeringTestActivity::class.java))
                true
            }
            findPreference<Preference>("check_for_updates_now")?.setOnPreferenceClickListener {
                dev.caraalink.update.UpdateChecker.checkNow(requireContext(), manual = true)
                true
            }
        }
    }
}
