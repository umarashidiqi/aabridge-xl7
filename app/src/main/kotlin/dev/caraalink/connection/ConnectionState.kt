package dev.caraalink.connection

import dev.caraalink.aa.NextTurn
import dev.caraalink.aa.NowPlaying
import dev.caraalink.wireless.HotspotStatus

/** Lifecycle state of the link to the head unit, shared by the foreground service and the UI. */
enum class ConnectionPhase {
    DISCONNECTED,
    ATTACHED,
    STREAMING,
    RECONNECTING,
    ERROR,
}

enum class CarLink { NONE, HOTSPOT, USB }

/** Hotspot progress for Home; IDLE once connected or when nothing is happening. */
enum class WirelessPhase { IDLE, NOT_FOUND, WAITING_HOTSPOT }

data class ConnectionSnapshot(
    val phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val lastError: String? = null,
    val carName: String? = null,
    val link: CarLink = CarLink.NONE,
    val wireless: WirelessPhase = WirelessPhase.IDLE,
    /**
     * Our own address on the hotspot, e.g. `192.168.43.1`. Shown while waiting, because a head
     * unit that has to be pointed at an address by hand needs to know which one.
     */
    val hotspotAddress: String? = null,
    /** How far the hotspot search got; the waiting screen words the failure differently per value. */
    val hotspotStatus: HotspotStatus = HotspotStatus.IDLE,
    /** The address that answered on our hotspot, once one has. */
    val hotspotPeer: String? = null,
    /** The car shows the phone's own screen instead of Android Auto. */
    val phoneScreen: Boolean = false,
    /** Phone screen mode is waiting on the driver to answer Android's screen-share prompt. */
    val needsPhoneConsent: Boolean = false,
    /** Package of the phone app on the car's shell display (appdisplay/), or null. */
    val appScreen: String? = null,
    /** What Android Auto is playing, from its media playback status channel. */
    val nowPlaying: NowPlaying? = null,
    /** Android Auto's next navigation step, when Settings asked for it (AppSettings.aaNavStatus). */
    val nextTurn: NextTurn? = null,
) {
    /** The next turn while navigating, else the song while playing; one line for the notification and widget. */
    fun driveLine(): String? = nextTurn?.line() ?: nowPlaying?.takeIf { it.playing }?.line()?.let { "♪ $it" }
}

/**
 * Process-wide holder for [ConnectionSnapshot]. No persistence, no
 * cross-process IPC — just a shared in-memory spot so the service and the UI
 * agree on current state without wiring a bound-service interface for what's
 * still an early scaffold.
 */
object ConnectionStateHolder {
    @Volatile
    var snapshot: ConnectionSnapshot = ConnectionSnapshot()
        private set

    private val listeners = mutableListOf<(ConnectionSnapshot) -> Unit>()

    /** A car is on the line, by any link and in any mode (not only while video streams). */
    val inCar: Boolean
        get() = snapshot.phase != ConnectionPhase.DISCONNECTED && snapshot.phase != ConnectionPhase.ERROR

    @Synchronized
    fun update(transform: (ConnectionSnapshot) -> ConnectionSnapshot) {
        snapshot = transform(snapshot)
        listeners.toList().forEach { it(snapshot) }
    }

    @Synchronized
    fun addListener(listener: (ConnectionSnapshot) -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun removeListener(listener: (ConnectionSnapshot) -> Unit) {
        listeners.remove(listener)
    }
}
