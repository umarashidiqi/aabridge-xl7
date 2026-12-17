package dev.caraalink.car

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/**
 * The phone's own songs, for the Radio tab of the car without Android Auto (and Android Auto's Radio):
 * newest first, from MediaStore, played by RadioService like a station. Needs READ_MEDIA_AUDIO (or
 * storage on Android 12 and older); without it there is no songs folder.
 */
object MusicLibrary {

    data class Song(val id: Long, val title: String, val artist: String?, val durationMs: Long)

    const val SONG_PREFIX = "song:"

    val permission: String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun granted(context: Context): Boolean = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Up to [limit] songs (music only: no ringtones or recordings), newest first; empty without permission. */
    fun list(context: Context, limit: Int = 300): List<Song> {
        if (!granted(context)) return emptyList()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
        )
        return runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC",
            )?.use { c ->
                val out = ArrayList<Song>()
                while (c.moveToNext() && out.size < limit) {
                    out += Song(
                        id = c.getLong(0),
                        title = c.getString(1).orEmpty().ifBlank { "?" },
                        artist = artistOf(c.getString(2)),
                        durationMs = c.getLong(3),
                    )
                }
                out
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    /** MediaStore writes "<unknown>" for a file without an artist tag. */
    internal fun artistOf(raw: String?): String? = raw?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING }

    fun uriOf(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

    /** The song's id from a media id "song:<id>", or null for anything else (a station, a folder). */
    fun idOf(mediaId: String): Long? = mediaId.takeIf { it.startsWith(SONG_PREFIX) }?.removePrefix(SONG_PREFIX)?.toLongOrNull()

    fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(SONG_PREFIX + id)
        .setUri(uriOf(id))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setDisplayTitle(title)
                .setArtist(artist)
                .setSubtitle(listOfNotNull(artist, VideoLibrary.formatDuration(durationMs)).joinToString(" · "))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build(),
        )
        .build()
}
