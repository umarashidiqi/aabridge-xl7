package dev.caraalink.car

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size

/**
 * The phone's own videos, for the dashboard of the car without Android Auto: newest first, from
 * MediaStore, with a small thumbnail loaded on demand. Needs READ_MEDIA_VIDEO (or storage on Android 12
 * and older); without it the list is simply empty.
 */
object VideoLibrary {

    data class Video(val uri: Uri, val title: String, val durationMs: Long, val height: Int)

    val permission: String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun granted(context: Context): Boolean = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Up to [limit] videos, newest first; empty without permission or on any error. */
    fun list(context: Context, limit: Int = 200): List<Video> {
        if (!granted(context)) return emptyList()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.WIDTH,
        )
        return runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, projection, null, null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC",
            )?.use { c ->
                val out = ArrayList<Video>()
                while (c.moveToNext() && out.size < limit) {
                    val id = c.getLong(0)
                    out += Video(
                        uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                        title = titleOf(c.getString(1).orEmpty()),
                        durationMs = c.getLong(2),
                        // The short side, so a portrait phone video reads 1080p rather than 1920p.
                        height = shortSide(c.getInt(4), c.getInt(3)),
                    )
                }
                out
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    fun thumbnail(context: Context, video: Video, px: Int): Bitmap? =
        runCatching { context.contentResolver.loadThumbnail(video.uri, Size(px * 16 / 9, px), null) }.getOrNull()

    /** "Ignis Road Trip.mp4" -> "Ignis Road Trip". */
    internal fun titleOf(fileName: String): String = fileName.substringBeforeLast('.', fileName).ifBlank { fileName }

    /** 0:42, 4:12, 1:02:03. */
    internal fun formatDuration(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    internal fun shortSide(width: Int, height: Int): Int = if (width > 0 && height > 0) minOf(width, height) else maxOf(width, height)

    /** "1080p" for a tag beside the length; null when the height is unknown. */
    internal fun quality(height: Int): String? = height.takeIf { it > 0 }?.let { "${it}p" }
}
