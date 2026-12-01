package dev.caraalink

import android.content.Context
import android.content.res.Configuration
import androidx.preference.PreferenceManager
import java.util.Locale

/**
 * Per-app language. The default UI is Indonesian; a user can force Indonesian or English in Settings.
 * Each activity wraps its base context here in attachBaseContext, so the whole UI follows the choice
 * on every Android version, without depending on the system per-app-language service.
 */
object LocaleWrap {

    /** The locale for a stored language tag, or null to follow the system. */
    fun localeFor(lang: String?): Locale? = when (lang) {
        "en" -> Locale.ENGLISH
        "in" -> Locale("in") // Android's tag for Indonesian
        else -> null
    }

    fun wrap(base: Context): Context {
        val lang = PreferenceManager.getDefaultSharedPreferences(base).getString("app_lang", "system")
        val locale = localeFor(lang) ?: return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
