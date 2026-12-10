package dev.caraalink.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Keeps the phone's battery saver from ending a drive. A Xiaomi driver's log showed the app killed
 * again and again a few minutes after the screen went off, mid-stream and with no error, taking
 * Android Auto with it. Android's own exemption covers most phones; Xiaomi, Redmi and POCO also
 * keep a separate "Autostart" switch that their battery saver honours.
 */
object BackgroundGuard {

    /** Whether Android already lets the app run unrestricted in the background. */
    fun unrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    /** Xiaomi, Redmi and POCO phones, which have their own Autostart page. */
    fun hasAutostartPage(): Boolean = isXiaomi(Build.MANUFACTURER, Build.BRAND)

    /** Pure, for tests: Redmi and POCO phones report Xiaomi as their maker, some only as the brand. */
    fun isXiaomi(manufacturer: String?, brand: String?): Boolean =
        listOf(manufacturer, brand).any { it?.lowercase() in setOf("xiaomi", "redmi", "poco") }

    /** Android's one-question dialog; its settings list when a phone does not offer the dialog. */
    @SuppressLint("BatteryLife") // A car link that dies with the screen off is the case this exemption is for.
    fun askUnrestricted(context: Context) {
        val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        runCatching { context.startActivity(ask) }
            .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }
    }

    /**
     * MIUI's Autostart page, or the app's own settings page where it is missing (HyperOS moved it
     * there, and a Xiaomi phone on another ROM has none). Checked first: starting a page that is not
     * there does not always fail loudly enough to fall back.
     */
    fun openAutostart(context: Context) {
        val autostart = Intent().setClassName(
            "com.miui.securitycenter",
            "com.miui.permcenter.autostart.AutoStartManagementActivity",
        )
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        val target = if (autostart.resolveActivity(context.packageManager) != null) autostart else details
        runCatching { context.startActivity(target) }.onFailure { runCatching { context.startActivity(details) } }
    }
}
