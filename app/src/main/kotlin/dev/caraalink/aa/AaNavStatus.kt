package dev.caraalink.aa

/** The next step Android Auto's navigation announces: the road and how far it is. */
data class NextTurn(val road: String?, val distance: String?) {
    fun line(): String? = listOfNotNull(distance, road?.takeIf { it.isNotBlank() }).joinToString(" · ").ifEmpty { null }
}

/**
 * The navigation status service (aap_protobuf/service/navigationstatus, opencardev/aasdk newdev).
 * Message ids (NavigationStatusMessageId):
 * - 32771 NAVIGATION_STATUS: NavigationStatus { required status = 1 (UNAVAILABLE 0, ACTIVE 1, INACTIVE 2, REROUTING 3) }
 * - 32772 TURN_EVENT (deprecated): NavigationNextTurnEvent { required string road = 1; ... }
 * - 32773 DISTANCE_EVENT (deprecated): NavigationNextTurnDistanceEvent { required int32 distance_meters = 1; ... }
 * - 32774 NAVIGATION_STATE: NavigationState { repeated NavigationStep steps = 1 }, NavigationStep { road = 2 },
 *   NavigationRoad { optional string name = 1 }
 * - 32775 CURRENT_POSITION: NavigationCurrentPosition { step_distance = 1 }, NavigationStepDistance { distance = 1 },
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
            MSG_TURN_EVENT -> base.copy(road = fields.firstOrNull { it.number == 1 }?.let(AaProtobuf::utf8))
            MSG_DISTANCE_EVENT -> fields.firstOrNull { it.number == 1 }?.let { base.copy(distance = meters(it.varint.toInt())) } ?: current
            MSG_STATE -> {
                val step = fields.firstOrNull { it.number == 1 }?.bytes?.let(::parseOrNull) ?: return current
                val road = step.firstOrNull { it.number == 2 }?.bytes?.let(::parseOrNull)
                    ?.firstOrNull { it.number == 1 }?.let(AaProtobuf::utf8)
                base.copy(road = road)
            }
            MSG_CURRENT_POSITION -> {
                val distance = fields.firstOrNull { it.number == 1 }?.bytes?.let(::parseOrNull)
                    ?.firstOrNull { it.number == 1 }?.bytes?.let(::parseOrNull) ?: return current
                base.copy(distance = display(distance) ?: base.distance)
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

    private fun meters(m: Int): String = if (m >= 1000) "%.1f km".format(java.util.Locale.US, m / 1000.0) else "$m m"

    private fun parseOrNull(b: ByteArray) = runCatching { AaProtobuf.parse(b) }.getOrNull()
}
