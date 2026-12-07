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

/**
 * What the side panel shows beyond [NowPlaying]: the album, its cover and where the song is. Kept apart
 * from [NowPlaying] because the position changes every status message and the cover is a byte array,
 * and [NowPlaying] is compared with == to decide when the notification, widget and Home refresh.
 */
data class MediaExtras(
    val album: String? = null,
    /** The cover exactly as the phone sent it (PNG or JPEG), or null when it sent none. */
    val art: ByteArray? = null,
    val durationSec: Int? = null,
    val positionSec: Int? = null,
) {
    /** [art] by content, so a resent identical cover does not count as a new one. */
    val artKey: Int get() = art?.contentHashCode() ?: 0

    companion object {
        /**
         * [current] updated with one message. MediaPlaybackMetadata { album = 3; album_art = 4 (bytes);
         * duration_seconds = 6 }, MediaPlaybackStatus { playback_seconds = 3 } (aasdk newdev). A new
         * song resets the position, a song without a cover clears the old one.
         */
        fun apply(current: MediaExtras, messageId: Int, body: ByteArray): MediaExtras {
            val fields = runCatching { AaProtobuf.parse(body) }.getOrNull() ?: return current
            return when (messageId) {
                AaMediaStatus.MSG_STATUS -> fields.firstOrNull { it.number == 3 && it.bytes == null }
                    ?.let { current.copy(positionSec = it.varint.toInt()) } ?: current
                AaMediaStatus.MSG_METADATA -> MediaExtras(
                    album = fields.firstOrNull { it.number == 3 }?.let(AaProtobuf::utf8)?.takeIf { it.isNotBlank() },
                    art = fields.firstOrNull { it.number == 4 }?.bytes?.takeIf { it.isNotEmpty() },
                    durationSec = fields.firstOrNull { it.number == 6 && it.bytes == null }?.varint?.toInt()?.takeIf { it > 0 },
                    positionSec = null,
                )
                else -> current
            }
        }
    }
}
