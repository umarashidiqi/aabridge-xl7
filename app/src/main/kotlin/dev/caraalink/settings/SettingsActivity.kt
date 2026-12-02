package dev.caraalink.settings

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

class SettingsActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) =
        super.attachBaseContext(dev.caraalink.LocaleWrap.wrap(newBase))
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(android.R.id.content, RootPreferenceFragment())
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
