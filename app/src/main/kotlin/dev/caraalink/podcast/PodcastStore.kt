package dev.caraalink.podcast

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Subscriptions and where each started episode was left, in their own preferences file, so
 * "Continue" picks up mid-episode on the next drive.
 */
class PodcastStore(context: Context) {

    private val prefs = context.getSharedPreferences("podcast", Context.MODE_PRIVATE)

    fun subscriptions(): List<Show> = decodeShows(prefs.getString(KEY_SUBS, null))

    fun isSubscribed(id: Long): Boolean = subscriptions().any { it.id == id }

    /** Returns whether the show is subscribed now. */
    @Synchronized
    fun toggleSubscription(show: Show): Boolean {
        val subs = subscriptions()
        val next = if (subs.any { it.id == show.id }) subs.filter { it.id != show.id } else subs + show
        prefs.edit().putString(KEY_SUBS, JSONArray().apply { next.forEach { put(it.toJson()) } }.toString()).apply()
        return next.any { it.id == show.id }
    }

    /** Episodes started and not finished, most recent first. */
    fun inProgress(): List<Progress> = decodeProgress(prefs.getString(KEY_PROGRESS, null)).filter { !it.played }

    fun progress(episodeId: String): Progress? = decodeProgress(prefs.getString(KEY_PROGRESS, null)).firstOrNull { it.episode.id == episodeId }

    @Synchronized
    fun save(episode: Episode, positionMs: Long, durationMs: Long, nowMs: Long) {
        val list = decodeProgress(prefs.getString(KEY_PROGRESS, null))
        prefs.edit().putString(KEY_PROGRESS, encodeProgress(withProgress(list, episode, positionMs, durationMs, nowMs))).apply()
    }

    data class Progress(val episode: Episode, val positionMs: Long, val played: Boolean, val atMs: Long)

    companion object {
        private const val KEY_SUBS = "subscriptions"
        private const val KEY_PROGRESS = "progress"
        const val MAX_PROGRESS = 30
        /** Past this share of an episode it counts as heard. */
        const val PLAYED_FRACTION = 0.95

        fun withProgress(list: List<Progress>, episode: Episode, positionMs: Long, durationMs: Long, nowMs: Long): List<Progress> {
            val played = durationMs > 0 && positionMs >= durationMs * PLAYED_FRACTION
            val entry = Progress(episode, if (played) 0 else positionMs, played, nowMs)
            return (listOf(entry) + list.filter { it.episode.id != episode.id }).take(MAX_PROGRESS)
        }

        fun encodeProgress(list: List<Progress>): String = JSONArray().apply {
            list.forEach { put(JSONObject().put("ep", it.episode.toJson()).put("pos", it.positionMs).put("done", it.played).put("at", it.atMs)) }
        }.toString()

        fun decodeProgress(json: String?): List<Progress> {
            val arr = json?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val ep = o.optJSONObject("ep")?.let(Episode::fromJson) ?: return@mapNotNull null
                Progress(ep, o.optLong("pos"), o.optBoolean("done"), o.optLong("at"))
            }
        }

        fun decodeShows(json: String?): List<Show> {
            val arr = json?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(Show::fromJson) }
        }
    }
}
