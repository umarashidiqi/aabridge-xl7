package dev.caraalink.wireless

/**
 * How far the hotspot search got. Shown on the waiting screen, because the two failures need
 * different actions from the driver: NOT_FOUND means the car never answered on our network,
 * GREETED means it did and is being asked to dial in (so the phone side is doing its job).
 */
enum class HotspotStatus {
    /** Nothing attempted yet. */
    IDLE,

    /** Looking for the car on the network we hand out (mDNS, then a /24 sweep). */
    SEARCHING,

    /** Found the car and sent CarbitLink's "connect back to me"; waiting for it to dial in. */
    GREETED,

    /**
     * The car took the hello's connection but never answered: it is there but busy. Seen while another
     * device shared the hotspot; it answered as soon as that device left.
     */
    SILENT,

    /** Nothing answered on our network: the car is on the hotspot but not reachable. */
    NOT_FOUND,

    /** Another app holds every port the car dials, so it would reach that app instead of us. */
    PORTS_BUSY,

    /** The phone's hotspot is off (a battery saver or its own timer turned it off), so the car cannot reach us. */
    HOTSPOT_OFF,
}
