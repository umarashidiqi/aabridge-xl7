package dev.caraalink.aa

/** What Android Auto says is playing, for the notification, the widget and Home. */
data class NowPlaying(val title: String?, val artist: String?, val playing: Boolean) {
    /** "Song – Artist", or whichever of the two is known. */
    fun line(): String? = listOfNotNull(title?.takeIf { it.isNotBlank() }, artist?.takeIf { it.isNotBlank() })
        .joinToString(" – ").ifEmpty { null }
}

/**
 * The media playback status service (aap_protobuf/service/mediaplayback, opencardev/aasdk newdev):
 * - MediaPlaybackStatusMessageId: MEDIA_PLAYBACK_STATUS = 32769, MEDIA_PLAYBACK_METADATA = 32771
 * - MediaPlaybackStatus { optional State state = 1 (STOPPED 1, PLAYING 2, PAUSED 3); ... }
 * - MediaPlaybackMetadata { optional string song = 1; optional string artist = 2; ... }
 * The phone sends both; the head unit never answers.
 */
object AaMediaStatus {
    const val MSG_STATUS = 32769
    const val MSG_METADATA = 32771
    private const val STATE_PLAYING = 2L

    /** [current] updated with one message, or unchanged for a message we do not read. */
    fun apply(current: NowPlaying?, messageId: Int, body: ByteArray): NowPlaying? {
        val fields = runCatching { AaProtobuf.parse(body) }.getOrNull() ?: return current
        val base = current ?: NowPlaying(null, null, playing = false)
        return when (messageId) {
            MSG_STATUS -> {
                val state = fields.firstOrNull { it.number == 1 }?.varint ?: return current
                base.copy(playing = state == STATE_PLAYING)
            }
            MSG_METADATA -> base.copy(
                title = fields.firstOrNull { it.number == 1 }?.let(AaProtobuf::utf8),
                artist = fields.firstOrNull { it.number == 2 }?.let(AaProtobuf::utf8),
            )
            else -> current
        }
    }
}
