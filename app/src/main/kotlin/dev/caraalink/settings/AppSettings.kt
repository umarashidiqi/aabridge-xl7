package dev.caraalink.settings

import android.content.Context
import androidx.preference.PreferenceManager
import dev.caraalink.aa.AaLook

/**
 * Typed reads over the preferences the Advanced screen (ui/AdvancedScreen.kt) writes.
 * Nothing in the capture/protocol pipeline consumes these yet — they're wired
 * up as that code lands (see claude/roadmap.md Phase 2/3). Keys here must
 * stay in sync with ui/AdvancedScreen.kt.
 */
object AppSettings {

    enum class AaAudioRoute { BT_PREFERRED, DEVICE_ONLY, PHONE_DIRECT }
    enum class AaFillMode { FIT, FILL }
    /** What the car shows: Android Auto, or the phone's own screen. */
    /** What the car shows: Android Auto, the phone's own screen, or phone apps beside AA Bridge's own panels. */
    enum class CarMode(val key: String) { AA("aa"), PHONE("phone"), APPS("apps") }

    /** How the APPS mode lays the car screen out (video/AppsHomePresentation.kt). */
    /** The car without Android Auto; the layout button goes through them in this order. */
    enum class AppsLayout(val key: String) { DASHBOARD("dashboard"), TWO("two"), PANEL("panel"), FULL("full") }

    private fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context)

    fun setupComplete(context: Context): Boolean = prefs(context).getBoolean("setup_complete", false)
    fun setSetupComplete(context: Context, value: Boolean) = prefs(context).edit().putBoolean("setup_complete", value).apply()
    fun devModeConfirmed(context: Context): Boolean = prefs(context).getBoolean("dev_mode_confirmed", false)
    fun setDevModeConfirmed(context: Context, value: Boolean) = prefs(context).edit().putBoolean("dev_mode_confirmed", value).apply()
    fun carConnectedOnce(context: Context): Boolean = prefs(context).getBoolean("car_connected_once", false)
    fun setCarConnectedOnce(context: Context) = prefs(context).edit().putBoolean("car_connected_once", true).apply()

    /** UI language: "system", "in" (Indonesia) or "en". Applied by [dev.caraalink.LocaleWrap]. */
    fun appLang(context: Context): String = prefs(context).getString("app_lang", "system") ?: "system"
    fun setAppLang(context: Context, lang: String) = prefs(context).edit().putString("app_lang", lang).apply()

    /** The app version this phone last opened, to show "what's new" once after an update. */
    fun lastSeenVersionCode(context: Context): Int = prefs(context).getInt("last_seen_version", 0)
    fun setLastSeenVersionCode(context: Context, code: Int) = prefs(context).edit().putInt("last_seen_version", code).apply()

    /** Show the what's-new dialog only after a real update, never on a fresh install (lastSeen 0). */
    fun shouldShowWhatsNew(lastSeen: Int, current: Int): Boolean = lastSeen != 0 && current > lastSeen

    /** [dev.caraalink.diagnostics.SessionSummary.encode] of the last car session. */
    fun lastSession(context: Context): String? = prefs(context).getString("last_session", null)
    fun setLastSession(context: Context, value: String) = prefs(context).edit().putString("last_session", value).apply()

    /** Auto-connect when the remembered car's Bluetooth appears (CompanionDeviceManager). Off by default. */
    fun autoConnect(context: Context): Boolean = prefs(context).getBoolean("auto_connect", false)
    fun setAutoConnect(context: Context, on: Boolean) = prefs(context).edit().putBoolean("auto_connect", on).apply()
    /** The name of the car the user associated for auto-connect, for the Settings row. */
    fun autoConnectName(context: Context): String? = prefs(context).getString("auto_connect_name", null)
    fun setAutoConnectName(context: Context, name: String?) = prefs(context).edit().putString("auto_connect_name", name).apply()

    fun frameRate(context: Context): Int =
        prefs(context).getString("video_frame_rate", "30")?.toIntOrNull() ?: 30

    fun videoBitrateKbps(context: Context): Int =
        prefs(context).getString("video_bitrate_kbps", "6000")?.toIntOrNull() ?: 6000

    /**
     * The Home one-tap picture choice. It is just the three Advanced video keys set together, so the
     * Advanced screen still fine-tunes them. The light-stream switch is the tell: on means Lancar.
     */
    enum class Quality { SMOOTH, CLEAR }

    /** The three Advanced video keys for a preset: (bitrate kbps, 720p cap, light stream). Pure, so it is testable. */
    fun qualityValues(q: Quality): Triple<String, Boolean, Boolean> =
        if (q == Quality.SMOOTH) Triple("2500", true, true) else Triple("6000", false, false)

    fun quality(context: Context): Quality = if (lightStream(context)) Quality.SMOOTH else Quality.CLEAR

    fun setQuality(context: Context, q: Quality) {
        val (bitrate, downscale, light) = qualityValues(q)
        prefs(context).edit()
            .putString("video_bitrate_kbps", bitrate)
            .putBoolean("video_downscale_720p", downscale)
            .putBoolean("video_light_stream", light)
            // Both presets run at 30 fps, so a preset picked on Home reads as that preset in Advanced too.
            .putString("video_frame_rate", PRESET_FPS)
            .apply()
    }

    /**
     * Which preset the Advanced video keys add up to, or null for Manual (fine-tuned by hand). Pure, so it
     * is testable; [presetOf] with the stored values is what the Advanced screen's chip shows.
     */
    fun presetOf(bitrate: String, downscale: Boolean, light: Boolean, fps: String): Quality? =
        Quality.entries.firstOrNull { qualityValues(it) == Triple(bitrate, downscale, light) && fps == PRESET_FPS }

    fun preset(context: Context): Quality? = presetOf(
        prefs(context).getString("video_bitrate_kbps", "6000") ?: "6000",
        videoDownscale720p(context), lightStream(context),
        prefs(context).getString("video_frame_rate", "30") ?: "30",
    )

    /** "6" or "2,5": kbps as Mbps the way the Advanced screen writes it, with a decimal comma. */
    fun mbpsLabel(kbps: Int): String =
        if (kbps % 1000 == 0) (kbps / 1000).toString() else "%d,%d".format(kbps / 1000, (kbps % 1000) / 100)

    private const val PRESET_FPS = "30"

    /** Density for a [width]x[height] video at the chosen UI size (Tampilan Android Auto). */
    fun videoDpi(context: Context, width: Int, height: Int): Int =
        AaLook.uiSizeDpi(AaLook.baseDpi(width, height), aaUiSize(context))

    fun aaUiSize(context: Context): AaLook.UiSize = AaLook.uiSize(prefs(context).getString("aa_ui_size", null))
    fun setAaUiSize(context: Context, size: AaLook.UiSize) = prefs(context).edit().putString("aa_ui_size", size.key).apply()

    fun aaTheme(context: Context): AaLook.Theme = AaLook.theme(prefs(context).getString("aa_theme", null))
    fun setAaTheme(context: Context, theme: AaLook.Theme) = prefs(context).edit().putString("aa_theme", theme.key).apply()

    /** Indonesian cars (the XL7 and Ertiga among them) are right-hand drive, so right is the default. */
    fun aaDriverRight(context: Context): Boolean = prefs(context).getString("aa_driver_side", "right") != "left"
    fun setAaDriverRight(context: Context, right: Boolean) =
        prefs(context).edit().putString("aa_driver_side", if (right) "right" else "left").apply()

    /** Car screen split: off, or Android Auto on the left or right with the side panel beside it. */
    enum class SplitMode(val key: String) { OFF("off"), AA_LEFT("left"), AA_RIGHT("right") }

    /**
     * Android Auto on the left with the panel beside it unless the driver chose otherwise. Only a choice
     * in Customize stores a value, so a driver who turned the split off keeps it off across updates, and
     * everyone who never chose gets the panel.
     */
    fun splitMode(context: Context): SplitMode =
        prefs(context).getString("split_mode", null).let { k -> SplitMode.entries.firstOrNull { it.key == k } } ?: SplitMode.AA_LEFT
    /** Choosing a split mode on the phone also brings a hidden panel back. */
    fun setSplitMode(context: Context, mode: SplitMode) =
        prefs(context).edit().putString("split_mode", mode.key).putBoolean("split_collapsed", false).apply()

    /** The driver dragged the panel away on the car screen; Android Auto has the whole screen until they bring it back. */
    fun splitCollapsed(context: Context): Boolean =
        splitMode(context) != SplitMode.OFF && prefs(context).getBoolean("split_collapsed", false)
    fun setSplitCollapsed(context: Context, collapsed: Boolean) =
        prefs(context).edit().putBoolean("split_collapsed", collapsed).apply()

    /** Next prayer time on the split panel; off unless the driver turns it on (not every driver prays). */
    fun panelPrayer(context: Context): Boolean = prefs(context).getBoolean("panel_prayer", false)
    fun setPanelPrayer(context: Context, on: Boolean) = prefs(context).edit().putBoolean("panel_prayer", on).apply()

    /** The YouTube / Spotify / Google shortcuts on the split panel; on unless the driver wants a quieter panel. */
    fun panelSites(context: Context): Boolean = prefs(context).getBoolean("panel_sites", true)
    fun setPanelSites(context: Context, on: Boolean) = prefs(context).edit().putBoolean("panel_sites", on).apply()

    /** The driver opened Xiaomi's Autostart page from Home once; whether they switched it on cannot be read back. */
    fun autostartOpened(context: Context): Boolean = prefs(context).getBoolean("autostart_opened", false)
    fun setAutostartOpened(context: Context) = prefs(context).edit().putBoolean("autostart_opened", true).apply()

    /** Share of the car screen width Android Auto gets in split mode, 0 when the split is off or the panel is hidden. */
    fun splitRatio(context: Context): Float =
        if (splitMode(context) == SplitMode.OFF || splitCollapsed(context)) 0f
        else prefs(context).getFloat("split_ratio", DEFAULT_SPLIT_RATIO).coerceIn(MIN_SPLIT_RATIO, MAX_SPLIT_RATIO)
    /**
     * The phone app's share beside the panel in the APPS mode's panel layout: the same saved share as
     * Android Auto's, kept even when Android Auto's split is off (the driver chose the panel layout), and
     * 0 while the panel is dragged away.
     */
    fun appsSplitRatio(context: Context): Float =
        if (prefs(context).getBoolean("split_collapsed", false)) 0f
        else prefs(context).getFloat("split_ratio", DEFAULT_SPLIT_RATIO).coerceIn(MIN_SPLIT_RATIO, MAX_SPLIT_RATIO)
    fun appsPanelHidden(context: Context): Boolean = prefs(context).getBoolean("split_collapsed", false)

    fun setSplitRatio(context: Context, ratio: Float) =
        prefs(context).edit().putFloat("split_ratio", ratio.coerceIn(MIN_SPLIT_RATIO, MAX_SPLIT_RATIO)).apply()

    /** The site open in the split panel, so it comes back when Android Auto restarts; null on the panel's home. */
    fun lastWebUrl(context: Context): String? = prefs(context).getString("last_web_url", null)
    fun setLastWebUrl(context: Context, url: String?) = prefs(context).edit().putString("last_web_url", url).apply()

    /** 60:40, so the panel has room for the clock and the prayer pill on one line. */
    const val DEFAULT_SPLIT_RATIO = 0.6f
    const val MIN_SPLIT_RATIO = 0.4f
    const val MAX_SPLIT_RATIO = 0.8f

    /** The two-app layout: the left panel a little wider (the map), each between a third and two thirds. */
    const val DEFAULT_TWO_RATIO = 0.55f
    const val MIN_TWO_RATIO = 0.33f
    const val MAX_TWO_RATIO = 0.67f

    fun carColor(context: Context): AaLook.Color = prefs(context).let {
        AaLook.Color(
            it.getInt("car_color_brightness", 0), it.getInt("car_color_contrast", 100),
            it.getInt("car_color_red", 100), it.getInt("car_color_green", 100), it.getInt("car_color_blue", 100),
        )
    }
    fun setCarColor(context: Context, c: AaLook.Color) = prefs(context).edit()
        .putInt("car_color_brightness", c.brightness).putInt("car_color_contrast", c.contrast)
        .putInt("car_color_red", c.red).putInt("car_color_green", c.green).putInt("car_color_blue", c.blue)
        .apply()

    /** The name Android Auto shows for this head unit. */
    /**
     * The driver's name for their car (e.g. "Ertiga"): Home, the widget, and the head-unit name Android
     * Auto shows all use it. One setting, [aaDisplayName]; "Mobil"/"Car" until it is set.
     */
    fun carName(context: Context): String = aaDisplayName(context)

    /**
     * The name to save on upgrade for someone who used the XL7-only build and never chose one: the old
     * default, so the head-unit name Android Auto knows does not change under them. Null otherwise.
     */
    fun legacyCarName(hasSavedName: Boolean, connectedBefore: Boolean): String? =
        if (!hasSavedName && connectedBefore) "Suzuki XL7" else null

    /** Keeps an XL7-era install on its old head-unit name; runs once per start, cheap. */
    fun migrateCarName(context: Context) {
        val p = prefs(context)
        legacyCarName(p.contains("aa_display_name"), carConnectedOnce(context))?.let { setAaDisplayName(context, it) }
    }

    /**
     * The driving limit and the hot-phone alerts became opt-in; Settings had saved their old "on"
     * default for anyone who opened it, so both go off once. The driver's later choice stands.
     */
    fun migrateOptInAlerts(context: Context) {
        val p = prefs(context)
        if (p.getBoolean("opt_in_alerts_done", false)) return
        p.edit()
            .putBoolean("phone_limit_driving", false)
            .putBoolean("phone_health_alerts", false)
            .putBoolean("opt_in_alerts_done", true)
            .apply()
    }

    fun aaDisplayName(context: Context): String =
        AaLook.cleanName(prefs(context).getString("aa_display_name", null), context.getString(dev.caraalink.R.string.car_default))
    fun setAaDisplayName(context: Context, name: String) {
        prefs(context).edit().putString("aa_display_name", name).apply()
        // The widget shows the car's name.
        dev.caraalink.service.ConnectWidget.refresh(context)
    }

    /** Inert: the AA audio channel negotiates 48 kHz stereo AAC itself; kept for old bug reports. */
    fun audioSampleRateHz(context: Context): Int =
        prefs(context).getString("audio_sample_rate", "48000")?.toIntOrNull() ?: 48000

    /** Inert: stereo is always requested for AA media audio. */
    fun audioStereo(context: Context): Boolean =
        prefs(context).getBoolean("audio_stereo", true)

    fun verboseLogging(context: Context): Boolean =
        prefs(context).getBoolean("debug_verbose_logging", false)

    fun debugOverlay(context: Context): Boolean =
        prefs(context).getBoolean("debug_overlay", false)

    fun autoSaveCrashLog(context: Context): Boolean =
        prefs(context).getBoolean("auto_save_crash_log", true)

    /**
     * When on (default), `AaServiceDiscovery.configFromSettings()` computes
     * `width_margin`/`height_margin` automatically from the car's real
     * reported screen size (CarScreenInfo) vs. the chosen AA resolution's
     * aspect ratio, instead of leaving it at 0 (plain letterbox/pillarbox)
     * or requiring a manually-typed debug value. The per-side-vs-total
     * semantics of the wire field are still unconfirmed (claude/roadmap.md)
     * -- turn this off if a live test shows the crop going the wrong way.
     */
    fun aaAutoCrop(context: Context): Boolean =
        prefs(context).getBoolean("aa_auto_crop", true)

    /**
     * Full-screen apps: Android Auto gets a picture no wider than 5:3, so it uses its normal layout (an app
     * fills the screen) instead of the widescreen one that keeps the map in a third of it. Bars at the sides.
     */
    fun aaFullScreenApps(context: Context): Boolean =
        prefs(context).getBoolean("aa_full_apps", false)

    /**
     * A one-tap "send AA a smaller frame" toggle. AA's own adaptive bitrate
     * is out of our control (confirmed: no bitrate field in its
     * VideoConfiguration proto at all -- see AaServiceDiscovery docs), so
     * the one lever left for blockiness is fewer pixels per frame at the
     * same bitrate.
     */
    fun videoDownscale720p(context: Context): Boolean =
        prefs(context).getBoolean("video_downscale_720p", true)

    /**
     * Send the car a smaller, cheaper stream no matter what it asks for: at most 1280x720,
     * 30 fps and 2.5 Mbps. For head units whose decoder cannot keep up with CarbitLink's own
     * 1920x720 @ 4 Mbps request; the picture is softer, but it stops stuttering.
     */
    fun lightStream(context: Context): Boolean =
        prefs(context).getBoolean("video_light_stream", false)

    /** Moves every install once onto 720p at 30 fps, which tested much faster than 1080p at 60. */
    fun applyFastVideoDefaults(context: Context) {
        val p = prefs(context)
        if (p.getBoolean("fast_video_defaults", false)) return
        p.edit().putBoolean("video_downscale_720p", true).putString("video_frame_rate", "30")
            .putBoolean("fast_video_defaults", true).apply()
    }

    /**
     * AA only offers 9 fixed resolutions (see AaServiceDiscovery), none of
     * which matches CarbitLink's own 2.67:1 panel (confirmed: 1920x720) --
     * so AA's video can never exactly fill that screen no matter which of
     * the 9 is picked. FIT (default) letterboxes/pillarboxes so nothing is
     * ever cropped; FILL scales up to cover the whole panel at the cost of
     * clipping some of AA's UI off the top/bottom or sides.
     */
    fun aaFillMode(context: Context): AaFillMode =
        when (prefs(context).getString("aa_fill_mode", "fit")) {
            "fill" -> AaFillMode.FILL
            else -> AaFillMode.FIT
        }

    fun aaAudioRoute(context: Context): AaAudioRoute =
        when (prefs(context).getString("aa_audio_route", "phone_direct")) {
            "device_only" -> AaAudioRoute.DEVICE_ONLY
            "bt_preferred" -> AaAudioRoute.BT_PREFERRED
            else -> AaAudioRoute.PHONE_DIRECT
        }

    fun carMode(context: Context): CarMode = carModeOf(prefs(context).getString("car_mode", null))
    fun setCarMode(context: Context, mode: CarMode) = prefs(context).edit().putString("car_mode", mode.key).apply()
    /** The mode saved as [key]; Android Auto for anything unknown. */
    fun carModeOf(key: String?): CarMode = CarMode.entries.firstOrNull { it.key == key } ?: CarMode.AA

    fun appsLayout(context: Context): AppsLayout = appsLayoutOf(prefs(context).getString("apps_layout", null))
    fun setAppsLayout(context: Context, layout: AppsLayout) = prefs(context).edit().putString("apps_layout", layout.key).apply()
    fun appsLayoutOf(key: String?): AppsLayout = AppsLayout.entries.firstOrNull { it.key == key } ?: AppsLayout.DASHBOARD

    /** The two-app layout's left panel share of the width, as the driver dragged the divider. */
    fun appsTwoRatio(context: Context): Float = twoRatioOf(prefs(context).getFloat("apps_two_ratio", DEFAULT_TWO_RATIO))
    fun setAppsTwoRatio(context: Context, ratio: Float) = prefs(context).edit().putFloat("apps_two_ratio", twoRatioOf(ratio)).apply()
    /** Neither panel narrower than a third of the space, so both apps stay usable. */
    fun twoRatioOf(ratio: Float): Float = if (ratio.isNaN()) DEFAULT_TWO_RATIO else ratio.coerceIn(MIN_TWO_RATIO, MAX_TWO_RATIO)
    /** Where an app tapped on the two-app layout's rail opens: the right panel, else the left. */
    fun appsOpenRight(context: Context): Boolean = prefs(context).getBoolean("apps_open_right", false)
    fun setAppsOpenRight(context: Context, right: Boolean) = prefs(context).edit().putBoolean("apps_open_right", right).apply()

    /** Saved destinations for the dashboard's Home and Work buttons; blank: no button. */
    fun navHome(context: Context): String = prefs(context).getString("nav_home", null).orEmpty()
    fun setNavHome(context: Context, address: String) = prefs(context).edit().putString("nav_home", address.trim()).apply()
    fun navWork(context: Context): String = prefs(context).getString("nav_work", null).orEmpty()
    fun setNavWork(context: Context, address: String) = prefs(context).edit().putString("nav_work", address.trim()).apply()
    /** The place's name when Home or Work came from Google Maps (the destination itself is then "lat,lng"); blank when typed. */
    fun navHomeLabel(context: Context): String = prefs(context).getString("nav_home_label", null).orEmpty()
    fun setNavHomeLabel(context: Context, label: String) = prefs(context).edit().putString("nav_home_label", label.trim()).apply()
    fun navWorkLabel(context: Context): String = prefs(context).getString("nav_work_label", null).orEmpty()
    fun setNavWorkLabel(context: Context, label: String) = prefs(context).edit().putString("nav_work_label", label.trim()).apply()

    /** The main (left) panel's app as last opened without Android Auto: the next connection starts with it. */
    fun appsMainApp(context: Context): String? = prefs(context).getString("apps_main_app", null)
    fun setAppsMainApp(context: Context, pkg: String) = prefs(context).edit().putString("apps_main_app", pkg).apply()

    /** The two-app layout's saved pairs, newest first, as "left|right". */
    fun appsPairs(context: Context): List<String> = runCatching {
        val json = org.json.JSONArray(prefs(context).getString("apps_pairs", "[]"))
        List(json.length()) { json.getString(it) }
    }.getOrDefault(emptyList())
    fun setAppsPairs(context: Context, pairs: List<String>) =
        prefs(context).edit().putString("apps_pairs", org.json.JSONArray(pairs).toString()).apply()

    /** [pair] first, once, and at most [MAX_PAIRS] kept. */
    fun addPair(pairs: List<String>, pair: String): List<String> = (listOf(pair) + pairs.filter { it != pair }).take(MAX_PAIRS)
    fun removePair(pairs: List<String>, pair: String): List<String> = pairs.filter { it != pair }
    fun pairOf(left: String, right: String) = "$left|$right"
    /** The two apps of a saved pair, or null for one that is not "left|right". */
    fun appsOfPair(pair: String): Pair<String, String>? =
        pair.split('|').takeIf { it.size == 2 && it.all(String::isNotBlank) }?.let { it[0] to it[1] }
    const val MAX_PAIRS = 4

    /** The app in the dashboard's small panel, as the driver last picked it; null: the navigation app. */
    fun appsSideApp(context: Context): String? = prefs(context).getString("apps_side_app", null)
    fun setAppsSideApp(context: Context, pkg: String) = prefs(context).edit().putString("apps_side_app", pkg).apply()

    /** The small panel's app: the driver's pick while it is still offered, else [navigation] (may be none). */
    fun sideAppOf(picked: String?, offered: List<String>, navigation: String?): String? =
        picked?.takeIf { it in offered } ?: navigation

    /** Phone apps on the car through the app's own shell service (appdisplay/). Off until the driver turns it on. */
    fun carAppsOn(context: Context): Boolean = prefs(context).getBoolean("car_apps_on", false)
    fun setCarAppsOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean("car_apps_on", on).apply()

    /** The apps offered on the car, in the driver's order; Maps, Chrome and YouTube until they pick. */
    fun carApps(context: Context): List<String> =
        prefs(context).getString("car_apps", null)?.split(',')?.filter { it.isNotBlank() }
            ?: dev.caraalink.appdisplay.AppDisplayClient.DEFAULT_APPS
    fun setCarApps(context: Context, packages: List<String>) =
        prefs(context).edit().putString("car_apps", packages.joinToString(",")).apply()

    /** On: the phone screen gives way to Android Auto once the car drives off. Off by default. */
    fun limitPhoneWhileDriving(context: Context): Boolean =
        prefs(context).getBoolean("phone_limit_driving", false)

    /** Holiday decorations on Home and the widget (ui/Festive.kt). On by default. */
    fun festiveTheme(context: Context): Boolean = prefs(context).getBoolean("festive_theme", true)
    fun setFestiveTheme(context: Context, on: Boolean) = prefs(context).edit().putBoolean("festive_theme", on).apply()
    /** Debug: "auto", or an Occasion name to show that holiday today. */
    fun festivePreview(context: Context): String = prefs(context).getString("festive_preview", "auto") ?: "auto"
    /** The holiday card the driver closed, until the next holiday (Occasions.instanceKey). */
    fun festiveDismissed(context: Context): String? = prefs(context).getString("festive_dismissed", null)
    fun setFestiveDismissed(context: Context, key: String) = prefs(context).edit().putString("festive_dismissed", key).apply()

    /** Long-drive reminders (car/TripMonitor.kt). 0 hours = no rest reminder. */
    fun restReminderHours(context: Context): Int =
        prefs(context).getString("rest_reminder_hours", "4")?.toIntOrNull() ?: 4
    /** Hot phone and low battery, spoken in the car. Off by default. */
    fun phoneHealthAlerts(context: Context): Boolean = prefs(context).getBoolean("phone_health_alerts", false)
    fun bmkgAlerts(context: Context): Boolean = prefs(context).getBoolean("bmkg_alerts", true)
    fun serviceReminders(context: Context): Boolean = prefs(context).getBoolean("service_reminders", true)
    /** The daily phone notification for upkeep coming due (car/UpkeepReminder.kt). */
    fun upkeepNotify(context: Context): Boolean = prefs(context).getBoolean("upkeep_notify", true)
    /** The weather in the panel's info pill (Open-Meteo, where the car is). */
    fun panelWeather(context: Context): Boolean = prefs(context).getBoolean("panel_weather", true)
    /** The plate the odd-even reminder checks; blank turns it off. */
    fun oddEvenPlate(context: Context): String? = prefs(context).getString("odd_even_plate", null)?.takeIf { it.isNotBlank() }
    fun setPanelWeather(context: Context, on: Boolean) = prefs(context).edit().putBoolean("panel_weather", on).apply()
    fun setOddEvenPlate(context: Context, plate: String) = prefs(context).edit().putString("odd_even_plate", plate.trim()).apply()
    fun tripVoice(context: Context): Boolean = prefs(context).getBoolean("trip_voice", true)
    /** Debug: an hour of the rest reminder is a minute. */
    fun tripFastClock(context: Context): Boolean = prefs(context).getBoolean("trip_fast_clock", false)

    /** The parking note and the hotspot reminder once the car is left (car/CarLeft.kt). */
    fun parkingSpotEnabled(context: Context): Boolean = prefs(context).getBoolean("parking_spot_enabled", true)
    fun hotspotReminderEnabled(context: Context): Boolean = prefs(context).getBoolean("hotspot_reminder_enabled", true)

    /** Where the car was last left, as "lat,lng,epochMs"; null before the first one. */
    fun lastParking(context: Context): String? = prefs(context).getString("last_parking", null)
    fun setLastParking(context: Context, lat: Double, lng: Double, atMs: Long) =
        prefs(context).edit().putString("last_parking", "$lat,$lng,$atMs").apply()

    /** Pose as Google's Desktop Head Unit, so Android Auto admits Fermata Auto's video. */
    fun devHeadUnitIdentity(context: Context): Boolean =
        prefs(context).getBoolean("aa_dev_head_unit", false)

    /** Ask Android Auto for turn-by-turn on the phone (navigation_status). Experimental, off by default. */
    fun aaNavStatus(context: Context): Boolean =
        prefs(context).getBoolean("aa_nav_status", false)

    fun updateAutoCheck(context: Context): Boolean =
        prefs(context).getBoolean("update_auto_check", true)
    fun setUpdateAutoCheck(context: Context, on: Boolean) =
        prefs(context).edit().putBoolean("update_auto_check", on).apply()
}
