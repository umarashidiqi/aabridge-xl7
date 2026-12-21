package dev.caraalink.ui

import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.wireless.HotspotStatus

/** The colour of Home's status chip: neutral on the way, orange to act, teal while searching, green when live. */
enum class ChipTone { NEUTRAL, ALERT, SEARCH, LIVE }

/** Home's one main button. */
enum class HomeCta { OPEN_AA, CONNECT, DISCONNECT }

/**
 * What Home's hero card says in a state, as resource ids only: the chip ([step] fills "Step n of 3"),
 * the title, the line under it (with the car's name when [bodyNamesCar]) and the main button.
 */
data class HomeCopy(
    val chip: Int,
    val step: Int?,
    val chipTone: ChipTone,
    val title: Int,
    val body: Int,
    val bodyNamesCar: Boolean,
    val cta: HomeCta,
)

fun homeCopy(
    state: HomeState,
    hotspotStatus: HotspotStatus,
    mode: AppSettings.CarMode,
    phoneScreen: Boolean,
): HomeCopy {
    val portsBusy = hotspotStatus == HotspotStatus.PORTS_BUSY
    return when (state) {
        HomeState.NEEDS_TAP -> HomeCopy(
            R.string.home_step_n, 1, ChipTone.ALERT,
            R.string.home_needs_tap_title, R.string.home_needs_tap_body, false, HomeCta.OPEN_AA,
        )
        HomeState.READY -> HomeCopy(
            R.string.home_step_n, 2, ChipTone.NEUTRAL,
            R.string.home_hotspot_title, R.string.home_ready_body_v8, true, HomeCta.CONNECT,
        )
        HomeState.NOT_FOUND -> HomeCopy(
            R.string.home_chip_not_found, null, ChipTone.ALERT,
            if (portsBusy) R.string.home_ports_busy_title else R.string.home_not_found_title,
            if (portsBusy) R.string.home_ports_busy_body else R.string.home_not_found_body,
            false, HomeCta.CONNECT,
        )
        HomeState.WAITING_HOTSPOT -> HomeCopy(
            R.string.home_step_n, 3, ChipTone.SEARCH,
            R.string.home_hotspot_waiting_title,
            when (hotspotStatus) {
                HotspotStatus.IDLE, HotspotStatus.SEARCHING -> R.string.home_hotspot_searching
                HotspotStatus.GREETED -> R.string.home_hotspot_greeted
                HotspotStatus.SILENT -> R.string.home_hotspot_silent
                HotspotStatus.NOT_FOUND -> R.string.home_hotspot_not_found
                HotspotStatus.PORTS_BUSY -> R.string.home_ports_busy_body
                HotspotStatus.HOTSPOT_OFF -> R.string.home_hotspot_off
            },
            false, HomeCta.DISCONNECT,
        )
        HomeState.CONNECTED -> {
            val (body, names) = when {
                phoneScreen -> R.string.home_phone_on to true
                mode == AppSettings.CarMode.PHONE -> R.string.phone_screen_waiting_body to false
                mode == AppSettings.CarMode.APPS -> R.string.home_apps_on to true
                else -> R.string.home_connected_on to true
            }
            HomeCopy(R.string.ring_connected, null, ChipTone.LIVE, R.string.ring_connected, body, names, HomeCta.DISCONNECT)
        }
    }
}
