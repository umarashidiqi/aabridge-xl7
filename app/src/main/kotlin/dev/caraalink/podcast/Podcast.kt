package dev.caraalink.podcast

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import org.json.JSONObject
import java.security.MessageDigest

/** A podcast as Apple's directory lists it; [id] is its collection id there. */
data class Show(val id: Long, val title: String, val author: String, val artwork: String, val feedUrl: String) {
    val mediaId: String get() = SHOW_PREFIX + id

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("author", author).put("art", artwork).put("feed", feedUrl)

    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(mediaId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(author)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST)
                .apply { if (artwork.startsWith("http")) setArtworkUri(Uri.parse(artwork)) }
                .build(),
        )
        .build()

    companion object {
        const val SHOW_PREFIX = "show:"

        fun fromJson(o: JSONObject): Show? {
            val feed = o.optString("feed")
            if (feed.isBlank()) return null
            return Show(o.optLong("id"), o.optString("title"), o.optString("author"), o.optString("art"), feed)
        }
    }
}

/** One episode from a show's RSS feed. [id] is a short hash of the audio URL, stable across fetches. */
data class Episode(
    val title: String,
    val audioUrl: String,
    val durationSec: Int,
    val publishedMs: Long,
    val artwork: String,
    val show: Show,
) {
    val id: String get() = EPISODE_PREFIX + hash(audioUrl)

    fun toJson(): JSONObject = JSONObject()
        .put("title", title).put("url", audioUrl).put("dur", durationSec).put("pub", publishedMs)
        .put("art", artwork).put("show", show.toJson())

    /** [positionMs] fills the progress line in Android Auto; [played] marks an episode heard to the end. */
    fun toMediaItem(positionMs: Long = 0, played: Boolean = false): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(show.title)
            .setAlbumTitle(show.title)
            .setSubtitle(show.title)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .apply {
                val art = artwork.ifBlank { show.artwork }
                if (art.startsWith("http")) setArtworkUri(Uri.parse(art))
                if (durationSec > 0) {
                    // Android Auto's progress bar on a browse item (androidx.media.utils.MediaConstants).
                    val fraction = if (played) 1.0 else (positionMs / 1000.0 / durationSec).coerceIn(0.0, 1.0)
                    setExtras(android.os.Bundle().apply {
                        putInt(COMPLETION_STATUS, if (played) 2 else if (positionMs > 0) 1 else 0)
                        putDouble(COMPLETION_PERCENTAGE, fraction)
                    })
                }
            }
            .build()
        return MediaItem.Builder().setMediaId(id).setUri(audioUrl).setMediaMetadata(meta).build()
    }

    companion object {
        const val EPISODE_PREFIX = "ep:"
        private const val COMPLETION_STATUS = "android.media.extra.PLAYBACK_STATUS"
        private const val COMPLETION_PERCENTAGE = "androidx.media.MediaItem.Extras.COMPLETION_PERCENTAGE"

        fun hash(url: String): String =
            MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

        fun fromJson(o: JSONObject): Episode? {
            val url = o.optString("url")
            val show = o.optJSONObject("show")?.let(Show::fromJson) ?: return null
            if (url.isBlank()) return null
            return Episode(o.optString("title"), url, o.optInt("dur"), o.optLong("pub"), o.optString("art"), show)
        }
    }
}
