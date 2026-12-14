package dev.caraalink.car

/**
 * What the panel's info pill shows, under the prayer time: one thing at a time, the most pressing
 * first. [TripMonitor] fills [alert] and [weather] from the network; the panel adds the rest.
 */
object PanelInfo {

    enum class Kind { ALERT, ODD_EVEN, SERVICE, WEATHER }

    data class Item(val kind: Kind, val text: String)

    /** The latest BMKG warning where the car is, until it expires. */
    @Volatile var alert: WeatherAlert? = null
    @Volatile var weather: Weather.Now? = null

    /** A BMKG warning, then odd-even, then upkeep due, then the weather. */
    fun pick(alert: Item?, oddEven: Item?, service: Item?, weather: Item?): Item? = alert ?: oddEven ?: service ?: weather

    /** The warning while it is in force, else null. */
    fun activeAlert(nowMs: Long): WeatherAlert? = alert?.takeIf { nowMs < it.expiresMs }

    /** The weather while it is fresh, else null. */
    fun freshWeather(nowMs: Long): Weather.Now? = weather?.takeIf { nowMs - it.atMs < Weather.STALE_MS }
}
