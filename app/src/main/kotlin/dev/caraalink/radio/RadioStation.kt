package dev.caraalink.radio

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import org.json.JSONObject

/** One internet radio station, as Radio Browser lists it. [uuid] is its stable id there. */
data class RadioStation(
    val uuid: String,
    val name: String,
    val streamUrl: String,
    val favicon: String = "",
    val tags: String = "",
    val city: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
) {
    val mediaId: String get() = STATION_PREFIX + uuid

    /** City first, else the first few tags: the line under the name in Android Auto. */
    val subtitle: String
        get() = city.ifBlank { tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(3).joinToString(", ") }

    fun toJson(): JSONObject = JSONObject()
        .put("uuid", uuid).put("name", name).put("url", streamUrl).put("favicon", favicon)
        .put("tags", tags).put("city", city).put("codec", codec).put("bitrate", bitrate)

    /**
     * The station as Android Auto browses and plays it. The station name sits in `artist` too, so it
     * stays on screen when the stream's ICY title replaces `title` with the song that is playing.
     */
    fun toMediaItem(): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(name)
            .setDisplayTitle(name)
            .setArtist(name)
            .setSubtitle(subtitle)
            .setAlbumTitle(subtitle)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .apply { if (favicon.startsWith("http")) setArtworkUri(Uri.parse(favicon)) }
            .build()
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(streamUrl)
            .apply { if (codec.equals("HLS", ignoreCase = true) || streamUrl.contains(".m3u8")) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setMediaMetadata(meta)
            .build()
    }

    companion object {
        const val STATION_PREFIX = "st:"

        fun fromJson(o: JSONObject): RadioStation? {
            val uuid = o.optString("uuid")
            val url = o.optString("url")
            if (uuid.isBlank() || url.isBlank()) return null
            return RadioStation(
                uuid = uuid,
                name = o.optString("name").ifBlank { url },
                streamUrl = url,
                favicon = o.optString("favicon"),
                tags = o.optString("tags"),
                city = o.optString("city"),
                codec = o.optString("codec"),
                bitrate = o.optInt("bitrate"),
            )
        }
    }
}
