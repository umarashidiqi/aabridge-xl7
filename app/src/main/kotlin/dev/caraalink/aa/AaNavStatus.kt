package dev.caraalink.aa

/**
 * The next step Android Auto's navigation announces: the road and how far it is, which way to go when
 * it says, and how far and how long to the destination when it says.
 */
data class NextTurn(
    val road: String?,
    val distance: String?,
    val maneuver: Maneuver? = null,
    /** Which exit to take at a [Maneuver.ROUNDABOUT], when known. */
    val exit: Int? = null,
    val arriveInSec: Int? = null,
    val remainingMeters: Int? = null,
) {
    fun line(): String? = listOfNotNull(distance, road?.takeIf { it.isNotBlank() }).joinToString(" · ").ifEmpty { null }
}

/** The handful of arrows the side panel draws; finer kinds (sharp, ramp, fork) fold into these. */
enum class Maneuver { LEFT, RIGHT, SLIGHT_LEFT, SLIGHT_RIGHT, KEEP_LEFT, KEEP_RIGHT, U_TURN, ROUNDABOUT, STRAIGHT, DESTINATION }

/**
 * The navigation status service (aap_protobuf/service/navigationstatus, opencardev/aasdk newdev).
 * Message ids (NavigationStatusMessageId):
 * - 32771 NAVIGATION_STATUS: NavigationStatus { required status = 1 (UNAVAILABLE 0, ACTIVE 1, INACTIVE 2, REROUTING 3) }
 * - 32772 TURN_EVENT (deprecated): NavigationNextTurnEvent { required string road = 1; turn_side = 2 (LEFT 1,
 *   RIGHT 2); event = 3 (NextTurnEnum); bytes image = 4; turn_number = 5 }
 * - 32773 DISTANCE_EVENT (deprecated): NavigationNextTurnDistanceEvent { required int32 distance_meters = 1; ... }
 * - 32774 NAVIGATION_STATE: NavigationState { repeated NavigationStep steps = 1 }, NavigationStep { maneuver = 1;
 *   road = 2 }, NavigationManeuver { type = 1 (the Car App Library's Maneuver.TYPE_*); roundabout_exit_number = 2 },
 *   NavigationRoad { optional string name = 1 }
 * - 32775 CURRENT_POSITION: NavigationCurrentPosition { step_distance = 1; repeated destination_distances = 2 },
 *   NavigationStepDistance { distance = 1 }, NavigationDestinationDistance { distance = 1;
 *   estimated_time_at_arrival = 2; time_to_arrival_seconds = 3 },
 *   NavigationDistance { optional int32 meters = 1; optional string display_value = 2; display_units = 3 }
 * Both the old and the new pair are read, since which one a given Android Auto sends is not known yet.
 */
object AaNavStatus {
    const val MSG_STATUS = 32771
    const val MSG_TURN_EVENT = 32772
    const val MSG_DISTANCE_EVENT = 32773
    const val MSG_STATE = 32774
    const val MSG_CURRENT_POSITION = 32775
    private const val STATUS_ACTIVE = 1L
    private const val STATUS_REROUTING = 3L

    /** DistanceUnits display_units -> suffix; anything else falls back to meters. */
    private val unitSuffix = mapOf(1L to "m", 2L to "km", 3L to "km", 4L to "mi", 5L to "mi", 6L to "ft", 7L to "yd")

    /** [current] updated with one message; null once guidance stops. */
    fun apply(current: NextTurn?, messageId: Int, body: ByteArray): NextTurn? {
        val fields = runCatching { AaProtobuf.parse(body) }.getOrNull() ?: return current
        val base = current ?: NextTurn(null, null)
        return when (messageId) {
            MSG_STATUS -> {
                val status = fields.firstOrNull { it.number == 1 }?.varint
                if (status == STATUS_ACTIVE || status == STATUS_REROUTING) current else null
            }
            MSG_TURN_EVENT -> base.copy(
                road = fields.firstOrNull { it.number == 1 }?.let(AaProtobuf::utf8),
                maneuver = oldManeuver(fields.firstOrNull { it.number == 3 }?.varint, fields.firstOrNull { it.number == 2 }?.varint),
                exit = fields.firstOrNull { it.number == 5 && it.bytes == null }?.varint?.toInt()?.takeIf { it > 0 },
            )
            MSG_DISTANCE_EVENT -> fields.firstOrNull { it.number == 1 }?.let { base.copy(distance = meters(it.varint.toInt())) } ?: current
            MSG_STATE -> {
                val step = fields.firstOrNull { it.number == 1 }?.bytes?.let(::parseOrNull) ?: return current
                val road = step.firstOrNull { it.number == 2 }?.bytes?.let(::parseOrNull)
                    ?.firstOrNull { it.number == 1 }?.let(AaProtobuf::utf8)
                val maneuver = step.firstOrNull { it.number == 1 }?.bytes?.let(::parseOrNull)
                base.copy(
                    road = road,
                    maneuver = maneuver?.firstOrNull { it.number == 1 }?.let { newManeuver(it.varint) } ?: base.maneuver,
                    exit = maneuver?.firstOrNull { it.number == 2 && it.bytes == null }?.varint?.toInt()?.takeIf { it > 0 },
                )
            }
            MSG_CURRENT_POSITION -> {
                val distance = fields.firstOrNull { it.number == 1 }?.bytes?.let(::parseOrNull)
                    ?.firstOrNull { it.number == 1 }?.bytes?.let(::parseOrNull) ?: return current
                val destination = fields.firstOrNull { it.number == 2 }?.bytes?.let(::parseOrNull)
                base.copy(
                    distance = display(distance) ?: base.distance,
                    remainingMeters = destination?.firstOrNull { it.number == 1 }?.bytes?.let(::parseOrNull)
                        ?.firstOrNull { it.number == 1 && it.bytes == null }?.varint?.toInt() ?: base.remainingMeters,
                    arriveInSec = destination?.firstOrNull { it.number == 3 && it.bytes == null }?.varint?.toInt() ?: base.arriveInSec,
                )
            }
            else -> current
        }
    }

    /** Android Auto's own wording ("1.2" + km) when it sends one, else the raw meters. */
    private fun display(d: List<AaProtobuf.Field>): String? {
        val value = d.firstOrNull { it.number == 2 }?.let(AaProtobuf::utf8)?.takeIf { it.isNotBlank() }
        if (value != null) {
            val unit = unitSuffix[d.firstOrNull { it.number == 3 }?.varint]
            return if (unit != null) "$value $unit" else value
        }
        return d.firstOrNull { it.number == 1 }?.let { meters(it.varint.toInt()) }
    }

    /** NextTurnEnum + TurnSide: SLIGHT_TURN 3, TURN 4, SHARP_TURN 5, U_TURN 6, ON/OFF_RAMP 7/8, FORK 9, MERGE 10,
     *  ROUNDABOUT 11-13, STRAIGHT 14, DESTINATION 19. */
    private fun oldManeuver(event: Long?, side: Long?): Maneuver? {
        val left = side == 1L
        val right = side == 2L
        fun sided(l: Maneuver, r: Maneuver) = if (left) l else if (right) r else null
        return when (event?.toInt()) {
            3 -> sided(Maneuver.SLIGHT_LEFT, Maneuver.SLIGHT_RIGHT)
            4, 5 -> sided(Maneuver.LEFT, Maneuver.RIGHT)
            6 -> Maneuver.U_TURN
            7, 8, 9 -> sided(Maneuver.KEEP_LEFT, Maneuver.KEEP_RIGHT)
            10, 14 -> Maneuver.STRAIGHT
            11, 12, 13 -> Maneuver.ROUNDABOUT
            19 -> Maneuver.DESTINATION
            else -> null
        }
    }

    /** The Car App Library's Maneuver.TYPE_* numbers, which the new NavigationManeuver carries. */
    private fun newManeuver(type: Long): Maneuver? = when (type.toInt()) {
        3, 25 -> Maneuver.KEEP_LEFT
        4, 26 -> Maneuver.KEEP_RIGHT
        5, 13, 21 -> Maneuver.SLIGHT_LEFT
        6, 14, 22 -> Maneuver.SLIGHT_RIGHT
        7, 9, 15, 17, 23 -> Maneuver.LEFT
        8, 10, 16, 18, 24 -> Maneuver.RIGHT
        11, 12, 19, 20 -> Maneuver.U_TURN
        in 30..35, in 43..46 -> Maneuver.ROUNDABOUT
        2, 27, 28, 29, 36 -> Maneuver.STRAIGHT
        in 39..42 -> Maneuver.DESTINATION
        else -> null
    }

    private fun meters(m: Int): String = if (m >= 1000) "%.1f km".format(java.util.Locale.US, m / 1000.0) else "$m m"

    private fun parseOrNull(b: ByteArray) = runCatching { AaProtobuf.parse(b) }.getOrNull()
}
