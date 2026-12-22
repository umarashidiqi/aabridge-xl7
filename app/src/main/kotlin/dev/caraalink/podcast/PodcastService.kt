package dev.caraalink.podcast

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dev.caraalink.BuildConfig
import dev.caraalink.MainActivity
import dev.caraalink.R
import dev.caraalink.diagnostics.DiagnosticLogger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * The Podcast app in Android Auto's launcher: Indonesia's top podcasts, subscriptions, search, and
 * "Continue" for episodes left halfway, each resuming where it stopped. Built like [dev.caraalink.radio.RadioService];
 * sound plays on the phone and reaches the car over Bluetooth. Needs Android Auto's Unknown sources,
 * like Radio.
 */
class PodcastService : MediaLibraryService() {

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private lateinit var store: PodcastStore
    private val client by lazy { PodcastClient(BuildConfig.VERSION_NAME) }
    private val io = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor { Thread(it, "Podcast") })
    private val main by lazy { ContextCompat.getMainExecutor(this) }
    private val handler = Handler(Looper.getMainLooper())

    /** Every show and episode handed to Android Auto, so a bare media id can be resolved. */
    private val shows = ConcurrentHashMap<Long, Show>()
    private val episodes = ConcurrentHashMap<String, Episode>()
    private val searchResults = ConcurrentHashMap<String, List<Show>>()
    /** Lists that change slowly, kept for a few hours so Android Auto opens them at once. */
    private val slowLists = ConcurrentHashMap<String, Pair<Long, List<MediaItem>>>()
    /** Each show's episodes, kept as data so their progress is read fresh on every browse. */
    private val episodeLists = ConcurrentHashMap<Long, Pair<Long, List<Episode>>>()

    private fun logger() = DiagnosticLogger(this, "podcast")

    /** Saves where the playing episode is, every few seconds while it plays. */
    private val saver = object : Runnable {
        override fun run() {
            saveProgress()
            if (player.isPlaying) handler.postDelayed(this, SAVE_EVERY_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        store = PodcastStore(this)
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                /* handleAudioFocus= */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(15_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        player.addListener(PlayerEvents())
        val openApp = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Radio's session lives in the same process; each needs its own id.
        session = MediaLibrarySession.Builder(this, player, Callback()).setId("podcast").setSessionActivity(openApp).build()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_podcast) })
        updateSubscribeButton()
        logger().log("podcast service started")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        saveProgress()
        handler.removeCallbacks(saver)
        session.release()
        player.release()
        io.shutdown()
        super.onDestroy()
    }

    // ---- The browse tree ----

    private fun folder(id: String, title: Int): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(getString(title))
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS)
                .build(),
        )
        .build()

    private fun rootFolders() = listOf(
        folder(FOLDER_CONTINUE, R.string.podcast_continue),
        folder(FOLDER_SUBS, R.string.podcast_subscriptions),
        folder(FOLDER_TOP, R.string.podcast_top),
    )

    private fun cached(key: String, load: () -> List<MediaItem>): List<MediaItem> {
        val now = System.currentTimeMillis()
        slowLists[key]?.let { (at, list) -> if (now - at < SLOW_LIST_MS && list.isNotEmpty()) return list }
        return load().also { slowLists[key] = now to it }
    }

    private fun showItems(list: List<Show>): List<MediaItem> {
        list.forEach { shows[it.id] = it }
        return list.map { it.toMediaItem() }
    }

    private fun episodeItems(list: List<Episode>): List<MediaItem> {
        list.forEach { episodes[it.id] = it }
        return list.map { ep ->
            val p = store.progress(ep.id)
            ep.toMediaItem(p?.positionMs ?: 0, p?.played == true)
        }
    }

    private fun showFor(mediaId: String): Show? {
        val id = mediaId.removePrefix(Show.SHOW_PREFIX).toLongOrNull() ?: return null
        return shows[id] ?: store.subscriptions().firstOrNull { it.id == id }?.also { shows[id] = it }
    }

    private fun episodeFor(mediaId: String): Episode? =
        episodes[mediaId] ?: store.progress(mediaId)?.episode?.also { episodes[mediaId] = it }

    /** Runs on [io]. */
    private fun children(parentId: String): List<MediaItem>? = when {
        parentId == ROOT -> rootFolders()
        parentId == FOLDER_CONTINUE -> store.inProgress().map { p ->
            episodes[p.episode.id] = p.episode
            p.episode.toMediaItem(p.positionMs)
        }
        parentId == FOLDER_SUBS -> showItems(store.subscriptions())
        parentId == FOLDER_TOP -> cached(FOLDER_TOP) { showItems(client.top()) }
        parentId.startsWith(Show.SHOW_PREFIX) -> showFor(parentId)?.let { show ->
            val now = System.currentTimeMillis()
            val list = episodeLists[show.id]?.takeIf { now - it.first < SLOW_LIST_MS }?.second
                ?: client.episodes(show).also { episodeLists[show.id] = now to it }
            episodeItems(list)
        }
        else -> null
    }

    private fun page(items: List<MediaItem>, page: Int, pageSize: Int): ImmutableList<MediaItem> {
        if (pageSize <= 0 || pageSize == Int.MAX_VALUE) return ImmutableList.copyOf(items)
        val from = page.toLong() * pageSize
        if (from >= items.size) return ImmutableList.of()
        return ImmutableList.copyOf(items.subList(from.toInt(), minOf(items.size, from.toInt() + pageSize)))
    }

    // ---- Progress and the subscribe button ----

    private fun currentEpisode(): Episode? = player.currentMediaItem?.mediaId?.let(::episodeFor)

    private fun saveProgress() {
        val ep = currentEpisode() ?: return
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: (ep.durationSec * 1000L)
        store.save(ep, player.currentPosition, duration, System.currentTimeMillis())
    }

    private fun updateSubscribeButton() {
        val ep = currentEpisode()
        if (ep == null) {
            session.setCustomLayout(ImmutableList.of())
            return
        }
        val subscribed = store.isSubscribed(ep.show.id)
        val button = CommandButton.Builder()
            .setDisplayName(getString(if (subscribed) R.string.podcast_unsubscribe else R.string.podcast_subscribe))
            .setIconResId(if (subscribed) R.drawable.ic_star else R.drawable.ic_star_border)
            .setSessionCommand(SUBSCRIBE_COMMAND)
            .build()
        session.setCustomLayout(ImmutableList.of(button))
    }

    private inner class PlayerEvents : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            currentEpisode()?.let { logger().log("podcast play '${it.title}' (${it.show.title}) from ${player.currentPosition / 1000}s") }
            updateSubscribeButton()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            handler.removeCallbacks(saver)
            if (isPlaying) handler.postDelayed(saver, SAVE_EVERY_MS) else saveProgress()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) saveProgress()
        }

        override fun onPlayerError(error: PlaybackException) {
            logger().log("podcast error on ${player.currentMediaItem?.mediaId}: ${error.errorCodeName} ${error.message}")
        }
    }

    // ---- Session callback ----

    private inner class Callback : MediaLibrarySession.Callback {

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(SUBSCRIBE_COMMAND).build(),
                )
                .build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != SUBSCRIBE_ACTION) {
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            val ep = currentEpisode() ?: return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE))
            store.toggleSubscription(ep.show)
            updateSubscribeButton()
            this@PodcastService.session.notifyChildrenChanged(FOLDER_SUBS, store.subscriptions().size, null)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val extras = Bundle().apply {
                putBoolean(CONTENT_STYLE_SUPPORTED, true)
                putInt(CONTENT_STYLE_BROWSABLE_HINT, CONTENT_STYLE_LIST)
                putInt(CONTENT_STYLE_PLAYABLE_HINT, CONTENT_STYLE_LIST)
                putBoolean(SEARCH_SUPPORTED, true)
            }
            val root = MediaItem.Builder()
                .setMediaId(ROOT)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(getString(R.string.podcast_label))
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                        .build(),
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, LibraryParams.Builder().setExtras(extras).build()))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = io.submit<LibraryResult<ImmutableList<MediaItem>>> {
            try {
                val items = children(parentId) ?: return@submit LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                logger().log("podcast browse $parentId: ${items.size} items")
                LibraryResult.ofItemList(page(items, page, pageSize), params)
            } catch (e: Exception) {
                logger().log("podcast browse $parentId failed: $e")
                LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO)
            }
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val item = episodeFor(mediaId)?.toMediaItem()
                ?: showFor(mediaId)?.toMediaItem()
                ?: rootFolders().firstOrNull { it.mediaId == mediaId }
            return Futures.immediateFuture(
                if (item != null) LibraryResult.ofItem(item, null) else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE),
            )
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            io.execute {
                val found = runCatching { client.search(query) }
                    .onFailure { logger().log("podcast search failed: $it") }
                    .getOrDefault(emptyList())
                found.forEach { shows[it.id] = it }
                searchResults[query] = found
                main.execute { session.notifySearchResultChanged(browser, query, found.size, params) }
            }
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = io.submit<LibraryResult<ImmutableList<MediaItem>>> {
            try {
                val found = searchResults[query] ?: client.search(query).also { searchResults[query] = it }
                LibraryResult.ofItemList(page(showItems(found), page, pageSize), params)
            } catch (e: Exception) {
                LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO)
            }
        }

        /**
         * Android Auto sends only a media id (or, for "play … on Podcast", a search query); the audio
         * URL and where the episode was left are filled in here.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = io.submit<MediaSession.MediaItemsWithStartPosition> {
            val resolved = mediaItems.mapNotNull { item ->
                when {
                    item.mediaId.isNotEmpty() -> episodeFor(item.mediaId)
                    else -> item.requestMetadata.searchQuery?.let { q ->
                        runCatching { client.search(q, limit = 1).firstOrNull()?.let { client.episodes(it, limit = 1).firstOrNull() } }.getOrNull()
                            ?.also { episodes[it.id] = it }
                    }
                }
            }
            val first = resolved.firstOrNull()
            val resume = first?.let { store.progress(it.id) }?.takeIf { !it.played }?.positionMs ?: 0L
            MediaSession.MediaItemsWithStartPosition(
                resolved.map { it.toMediaItem() },
                0,
                if (startPositionMs != C.TIME_UNSET && startPositionMs > 0) startPositionMs else resume,
            )
        }

        /** "Resume" from Android Auto or the car: the episode played last, where it stopped. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            // Media3 makes this service the phone's media-button receiver, so without this a play key from
            // anywhere (earbuds, a watch, a Bluetooth speaker) started the last episode on the phone by itself,
            // even after a restart. Only Android Auto or a connected car may resume it.
            if (controller.packageName != ANDROID_AUTO && !dev.caraalink.connection.ConnectionStateHolder.inCar) {
                logger().log("podcast resume from ${controller.packageName} ignored: not in the car")
                return Futures.immediateFailedFuture(UnsupportedOperationException("not in the car"))
            }
            val last = store.inProgress().firstOrNull()
                ?: return Futures.immediateFailedFuture(UnsupportedOperationException("nothing played yet"))
            episodes[last.episode.id] = last.episode
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(listOf(last.episode.toMediaItem()), 0, last.positionMs))
        }
    }

    companion object {
        private const val ROOT = "root"
        private const val ANDROID_AUTO = "com.google.android.projection.gearhead"
        private const val FOLDER_CONTINUE = "folder:continue"
        private const val FOLDER_SUBS = "folder:subscriptions"
        private const val FOLDER_TOP = "folder:top"
        private const val SLOW_LIST_MS = 6 * 60 * 60 * 1000L
        private const val SAVE_EVERY_MS = 15_000L

        private const val SUBSCRIBE_ACTION = "dev.caraalink.podcast.SUBSCRIBE"
        private val SUBSCRIBE_COMMAND = SessionCommand(SUBSCRIBE_ACTION, Bundle.EMPTY)

        // Android Auto's browse hints (androidx.media.utils.MediaConstants).
        private const val CONTENT_STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
        private const val CONTENT_STYLE_BROWSABLE_HINT = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val CONTENT_STYLE_PLAYABLE_HINT = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        private const val CONTENT_STYLE_LIST = 1
        private const val SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED"
    }
}
