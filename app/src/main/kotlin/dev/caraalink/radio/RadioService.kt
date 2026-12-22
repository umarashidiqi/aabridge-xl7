package dev.caraalink.radio

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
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
 * The Radio app Android Auto shows in its launcher: Indonesian internet radio from Radio Browser,
 * with favourites, recently played, a few genres and search. Sound plays on the phone and reaches
 * the car over Bluetooth like any other media app, so the CarbitLink link is not involved at all.
 *
 * Android Auto only lists media apps from outside the Play Store when Developer settings → Unknown
 * sources is ticked; the Radio guide in Settings says so.
 */
class RadioService : MediaLibraryService() {

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private lateinit var store: RadioStore
    private val client by lazy { RadioBrowserClient(BuildConfig.VERSION_NAME) }
    private val io = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor { Thread(it, "Radio") })
    private val main by lazy { ContextCompat.getMainExecutor(this) }

    /** Every station handed to Android Auto, so a bare media id from it can be played. */
    private val known = ConcurrentHashMap<String, RadioStation>()
    private val searchResults = ConcurrentHashMap<String, List<RadioStation>>()
    /** The media id already retried once after an error, so a dead stream is not retried forever. */
    private var retriedId: String? = null

    private fun logger() = DiagnosticLogger(this, "radio")

    // Folder names in the app's language (Settings → Language), for Android Auto and the dashboard alike.
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(dev.caraalink.LocaleWrap.wrap(newBase))

    override fun onCreate() {
        super.onCreate()
        store = RadioStore(this)
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus= */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(PlayerEvents())
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, Callback()).setSessionActivity(openApp).build()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_radio) })
        updateFavoriteButton()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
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
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                .build(),
        )
        .build()

    private fun rootFolders() = listOfNotNull(
        folder(FOLDER_FAVORITES, R.string.radio_favorites),
        folder(FOLDER_CHRISTMAS, R.string.radio_christmas).takeIf { Season.isChristmas(java.time.LocalDate.now()) },
        folder(FOLDER_POPULAR, R.string.radio_popular),
        folder(FOLDER_TRAFFIC, R.string.radio_traffic),
        folder(FOLDER_CATEGORIES, R.string.radio_categories),
        folder(FOLDER_RECENT, R.string.radio_recent),
        // The phone's own music, once the driver let AA Bridge read it.
        folder(FOLDER_SONGS, R.string.radio_songs).takeIf { dev.caraalink.car.MusicLibrary.granted(this) },
    )

    /** Lists that change slowly, kept for a few hours so Android Auto opens them at once. */
    private val slowLists = ConcurrentHashMap<String, Pair<Long, List<RadioStation>>>()

    private fun cached(key: String, load: () -> List<RadioStation>): List<RadioStation> {
        val now = System.currentTimeMillis()
        slowLists[key]?.let { (at, list) -> if (now - at < SLOW_LIST_MS && list.isNotEmpty()) return list }
        return load().also { slowLists[key] = now to it }
    }

    private fun categoryFolders() = CATEGORIES.map { (tag, title) -> folder(TAG_PREFIX + tag, title) }

    /** Runs on [io]. */
    private fun children(parentId: String): List<MediaItem>? = when {
        parentId == ROOT -> rootFolders()
        parentId == FOLDER_CATEGORIES -> categoryFolders()
        parentId == FOLDER_FAVORITES -> stations(store.favorites())
        parentId == FOLDER_RECENT -> stations(store.recents())
        parentId == FOLDER_SONGS -> with(dev.caraalink.car.MusicLibrary) { list(this@RadioService).map { it.toMediaItem() } }
        parentId == FOLDER_POPULAR -> stations(popular())
        parentId == FOLDER_CHRISTMAS -> stations(cached(FOLDER_CHRISTMAS) { client.christmas() })
        parentId == FOLDER_TRAFFIC -> stations(cached(FOLDER_TRAFFIC) { client.trafficAndNews() })
        parentId.startsWith(TAG_PREFIX) -> stations(client.byTag(parentId.removePrefix(TAG_PREFIX)))
        else -> null
    }

    /** Fresh from the cache when it is under a day old, else the network, else a stale cache. */
    private fun popular(): List<RadioStation> {
        store.cachedPopularJson()?.let { cached ->
            runCatching { RadioBrowserClient.parseStations(cached) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return try {
            val json = client.popularJson()
            store.savePopularJson(json)
            RadioBrowserClient.parseStations(json)
        } catch (e: Exception) {
            val stale = store.cachedPopularJson(anyAge = true) ?: throw e
            RadioBrowserClient.parseStations(stale)
        }
    }

    private fun stations(list: List<RadioStation>): List<MediaItem> {
        list.forEach { known[it.uuid] = it }
        return list.map { it.toMediaItem() }
    }

    private fun stationFor(mediaId: String): RadioStation? {
        val uuid = mediaId.removePrefix(RadioStation.STATION_PREFIX)
        return known[uuid]
            ?: (store.favorites() + store.recents()).firstOrNull { it.uuid == uuid }?.also { known[uuid] = it }
    }

    private fun page(items: List<MediaItem>, page: Int, pageSize: Int): ImmutableList<MediaItem> {
        if (pageSize <= 0 || pageSize == Int.MAX_VALUE) return ImmutableList.copyOf(items)
        val from = page.toLong() * pageSize
        if (from >= items.size) return ImmutableList.of()
        return ImmutableList.copyOf(items.subList(from.toInt(), minOf(items.size, from.toInt() + pageSize)))
    }

    // ---- Favourite button ----

    private fun currentStation(): RadioStation? = player.currentMediaItem?.mediaId?.let(::stationFor)

    private fun updateFavoriteButton() {
        val station = currentStation()
        if (station == null) {
            session.setCustomLayout(ImmutableList.of())
            return
        }
        val fav = store.isFavorite(station.uuid)
        val button = CommandButton.Builder()
            .setDisplayName(getString(if (fav) R.string.radio_fav_remove else R.string.radio_fav_add))
            .setIconResId(if (fav) R.drawable.ic_star else R.drawable.ic_star_border)
            .setSessionCommand(FAVORITE_COMMAND)
            .build()
        session.setCustomLayout(ImmutableList.of(button))
    }

    private inner class PlayerEvents : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            retriedId = null
            val station = mediaItem?.mediaId?.let(::stationFor)
            if (station != null) {
                store.addRecent(station)
                io.execute { client.countClick(station.uuid) }
            }
            updateFavoriteButton()
        }

        /** Radio streams drop now and then; one quiet retry, then the error stays on screen. */
        override fun onPlayerError(error: PlaybackException) {
            val id = player.currentMediaItem?.mediaId
            logger().log("radio error on $id: ${error.errorCodeName} ${error.message}")
            if (id != null && retriedId != id) {
                retriedId = id
                player.prepare()
                player.play()
            }
        }
    }

    // ---- Session callback ----

    private inner class Callback : MediaLibrarySession.Callback {

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(FAVORITE_COMMAND).build(),
                )
                .build()

        /** Logged only: the steering wheel's next/previous arrive here over Bluetooth, and the log says from whom. */
        override fun onMediaButtonEvent(session: MediaSession, controller: MediaSession.ControllerInfo, intent: Intent): Boolean {
            @Suppress("DEPRECATION")
            val key = intent.getParcelableExtra<android.view.KeyEvent>(Intent.EXTRA_KEY_EVENT)
            if (key?.action == android.view.KeyEvent.ACTION_DOWN) {
                logger().log("media button ${android.view.KeyEvent.keyCodeToString(key.keyCode)} from ${controller.packageName}")
            }
            return false
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != FAVORITE_ACTION) {
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            val station = currentStation() ?: return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE))
            store.toggleFavorite(station)
            updateFavoriteButton()
            this@RadioService.session.notifyChildrenChanged(FOLDER_FAVORITES, store.favorites().size, null)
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
                        .setTitle(getString(R.string.radio_label))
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
                LibraryResult.ofItemList(page(items, page, pageSize), params)
            } catch (e: Exception) {
                logger().log("radio browse $parentId failed: $e")
                LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO)
            }
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val item = stationFor(mediaId)?.toMediaItem()
                ?: (rootFolders() + categoryFolders()).firstOrNull { it.mediaId == mediaId }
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
                    .onFailure { logger().log("radio search failed: $it") }
                    .getOrDefault(emptyList())
                found.forEach { known[it.uuid] = it }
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
                LibraryResult.ofItemList(page(stations(found), page, pageSize), params)
            } catch (e: Exception) {
                LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO)
            }
        }

        /**
         * Android Auto sends only a media id (or, for "play … on Radio", a search query); the stream
         * URL is filled in here.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = io.submit<MutableList<MediaItem>> {
            mediaItems.mapNotNull { item ->
                val song = dev.caraalink.car.MusicLibrary.idOf(item.mediaId)
                when {
                    item.localConfiguration != null -> item
                    // A song keeps the title the browser sent; only its file is filled in.
                    song != null -> item.buildUpon().setUri(dev.caraalink.car.MusicLibrary.uriOf(song)).build()
                    item.mediaId.isNotEmpty() -> stationFor(item.mediaId)?.toMediaItem()
                    else -> item.requestMetadata.searchQuery?.let { q ->
                        runCatching { client.search(q, limit = 1) }.getOrNull()?.firstOrNull()
                            ?.also { known[it.uuid] = it }?.toMediaItem()
                    }
                }
            }.toMutableList()
        }

        /** "Resume" from Android Auto or the car: the last station played. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            // Media3 makes this service the phone's media-button receiver, so without this a play key from
            // anywhere (earbuds, a watch, a Bluetooth speaker) started the last station on the phone by itself,
            // even after a restart. Only Android Auto or a connected car may resume it.
            if (controller.packageName != ANDROID_AUTO && !dev.caraalink.connection.ConnectionStateHolder.inCar) {
                logger().log("radio resume from ${controller.packageName} ignored: not in the car")
                return Futures.immediateFailedFuture(UnsupportedOperationException("not in the car"))
            }
            val last = store.recents().firstOrNull()
                ?: return Futures.immediateFailedFuture(UnsupportedOperationException("nothing played yet"))
            known[last.uuid] = last
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(listOf(last.toMediaItem()), 0, C.TIME_UNSET))
        }
    }

    companion object {
        private const val ROOT = "root"
        private const val ANDROID_AUTO = "com.google.android.projection.gearhead"
        private const val FOLDER_FAVORITES = "folder:favorites"
        private const val FOLDER_POPULAR = "folder:popular"
        private const val FOLDER_CATEGORIES = "folder:categories"
        private const val FOLDER_RECENT = "folder:recent"
        private const val FOLDER_SONGS = "folder:songs"
        private const val TAG_PREFIX = "tag:"
        private const val FOLDER_CHRISTMAS = "folder:christmas"
        private const val FOLDER_TRAFFIC = "folder:traffic"
        private const val SLOW_LIST_MS = 6 * 60 * 60 * 1000L

        /** Radio Browser tags (matched as substrings, so "islam" also finds "islamic"). */
        private val CATEGORIES = listOf(
            "pop" to R.string.radio_cat_pop,
            "dangdut" to R.string.radio_cat_dangdut,
            "news" to R.string.radio_cat_news,
            "islam" to R.string.radio_cat_religi,
            "jazz" to R.string.radio_cat_jazz,
            "rock" to R.string.radio_cat_rock,
        )

        internal const val FAVORITE_ACTION = "dev.caraalink.radio.FAVORITE"
        private val FAVORITE_COMMAND = SessionCommand(FAVORITE_ACTION, Bundle.EMPTY)

        // Android Auto's browse hints (androidx.media.utils.MediaConstants).
        private const val CONTENT_STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
        private const val CONTENT_STYLE_BROWSABLE_HINT = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val CONTENT_STYLE_PLAYABLE_HINT = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        private const val CONTENT_STYLE_LIST = 1
        private const val SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED"
    }
}
