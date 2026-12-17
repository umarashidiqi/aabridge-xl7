package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.text.TextUtils
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dev.caraalink.R
import dev.caraalink.car.MusicLibrary
import dev.caraalink.radio.RadioService

/**
 * The dashboard's Radio tab: AA Bridge's own radio (RadioService, the one Android Auto's Radio shows) and
 * the phone's songs, browsed through a media3 MediaBrowser. Chips for the top folders, then the folder's
 * stations or songs; a tap plays (songs as a list, so next and previous, also from the steering wheel,
 * move through them), and the star on the playing station keeps it in Favourites. What plays shows on the
 * dashboard's "now playing" card like any phone player. The connection lives while the tab is shown.
 */
@SuppressLint("ViewConstructor")
class RadioTab(context: Context) : LinearLayout(context) {

    private val main = ContextCompat.getMainExecutor(context)
    private var future: ListenableFuture<MediaBrowser>? = null
    private var browser: MediaBrowser? = null
    private val chips = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val chipViews = HashMap<String, TextView>()
    private val back = label(13f, Glass.GREEN_TEXT, 700).apply {
        setPadding(dp(10), dp(6), dp(10), dp(2))
        visibility = GONE
        isClickable = true
        setOnClickListener { goBack() }
    }
    private val rows = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(4), 0, dp(4), dp(6))
    }
    /** The folders opened below a chip (Categories → Dangdut), for "‹ Back". */
    private val path = ArrayList<MediaItem>()
    private var shown: List<MediaItem> = emptyList()
    private var favorites: Set<String> = emptySet()
    private var favoritesId: String? = null
    private val art = LruCache<String, Bitmap>(40)

    private val events = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = drawRows()
        override fun onIsPlayingChanged(isPlaying: Boolean) = drawRows()
    }

    init {
        orientation = VERTICAL
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
            setPadding(dp(6), dp(4), dp(6), dp(2))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(back)
        addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(rows)
        }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        note(R.string.radio_tab_loading)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val f = MediaBrowser.Builder(context, SessionToken(context, ComponentName(context, RadioService::class.java))).buildAsync()
        future = f
        f.addListener({
            val b = runCatching { f.get() }.getOrNull() ?: return@addListener note(R.string.radio_tab_failed)
            if (future !== f) return@addListener b.release()
            browser = b
            b.addListener(events)
            loadRoot(b)
        }, main)
    }

    override fun onDetachedFromWindow() {
        browser?.removeListener(events)
        future?.let { MediaBrowser.releaseFuture(it) }
        future = null
        browser = null
        super.onDetachedFromWindow()
    }

    // ---- Browsing ----

    private fun loadRoot(b: MediaBrowser) {
        val root = b.getLibraryRoot(null)
        root.addListener({
            val rootId = runCatching { root.get().value?.mediaId }.getOrNull() ?: return@addListener note(R.string.radio_tab_failed)
            children(b, rootId) { folders ->
                chips.removeAllViews()
                chipViews.clear()
                folders.forEach { folder -> chips.addView(chip(folder)) }
                favoritesId = folders.firstOrNull()?.mediaId
                // Favourites when there are any, else what is popular.
                val first = folders.firstOrNull()
                if (first == null) return@children note(R.string.radio_tab_failed)
                children(b, first.mediaId) { favs ->
                    favorites = favs.map { it.mediaId }.toSet()
                    if (favs.isNotEmpty()) openTop(first) else openTop(folders.firstOrNull { it.mediaId == POPULAR } ?: first)
                }
            }
        }, main)
    }

    private fun children(b: MediaBrowser, id: String, then: (List<MediaItem>) -> Unit) {
        val f: ListenableFuture<LibraryResult<com.google.common.collect.ImmutableList<MediaItem>>> = b.getChildren(id, 0, 300, null)
        f.addListener({
            val list = runCatching { f.get().value }.getOrNull()
            if (list == null) note(R.string.radio_tab_failed) else then(list)
        }, main)
    }

    /** A top folder from its chip: the path starts again there. */
    private fun openTop(folder: MediaItem) {
        path.clear()
        open(folder)
    }

    private fun open(folder: MediaItem) {
        val b = browser ?: return
        path += folder
        chipViews.forEach { (id, v) -> lightChip(v, id == path.first().mediaId) }
        back.visibility = if (path.size > 1) VISIBLE else GONE
        back.text = "‹  " + context.getString(R.string.radio_tab_back)
        note(R.string.radio_tab_loading)
        children(b, folder.mediaId) { items ->
            if (path.lastOrNull() !== folder) return@children
            shown = items
            if (folder.mediaId == favoritesId) favorites = items.map { it.mediaId }.toSet()
            drawRows()
        }
    }

    private fun goBack() {
        if (path.size < 2) return
        path.removeAt(path.size - 1)
        val up = path.removeAt(path.size - 1)
        open(up)
    }

    private fun play(item: MediaItem) {
        val b = browser ?: return
        if (MusicLibrary.idOf(item.mediaId) != null) {
            // The whole folder as a list, so next and previous move through the songs.
            val songs = shown.filter { MusicLibrary.idOf(it.mediaId) != null }
            b.setMediaItems(songs, songs.indexOfFirst { it.mediaId == item.mediaId }.coerceAtLeast(0), 0)
        } else {
            b.setMediaItem(item)
        }
        b.prepare()
        b.play()
    }

    /** The playing station in or out of Favourites (RadioService's own star button). */
    private fun toggleFavorite() {
        val b = browser ?: return
        val result = b.sendCustomCommand(SessionCommand(RadioService.FAVORITE_ACTION, Bundle.EMPTY), Bundle.EMPTY)
        result.addListener({
            val favId = favoritesId ?: return@addListener
            children(b, favId) { favs ->
                favorites = favs.map { it.mediaId }.toSet()
                if (path.lastOrNull()?.mediaId == favId) shown = favs
                drawRows()
            }
        }, main)
    }

    // ---- Drawing ----

    private fun drawRows() {
        rows.removeAllViews()
        if (shown.isEmpty()) {
            val folder = path.lastOrNull()?.mediaId
            return note(if (folder == favoritesId) R.string.radio_tab_no_favorites else R.string.radio_tab_empty)
        }
        val playingId = browser?.currentMediaItem?.mediaId
        shown.forEach { item -> rows.addView(row(item, item.mediaId == playingId)) }
    }

    private fun row(item: MediaItem, playing: Boolean) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), dp(6), dp(6), dp(6))
        if (playing) background = CardDrawable(dp(12).toFloat(), 0f, fill = Glass.alpha(Glass.GREEN, 50))
        isClickable = true
        val folder = item.mediaMetadata.isBrowsable == true
        setOnClickListener { if (folder) open(item) else play(item) }
        val song = MusicLibrary.idOf(item.mediaId) != null
        addView(artwork(item, folder, song), LayoutParams(dp(36), dp(36)))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(label(14f, if (playing) Glass.GREEN_TEXT else Glass.TEXT, 700).apply {
                text = item.mediaMetadata.title
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            item.mediaMetadata.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                addView(label(12f, Glass.MUTED, 600).apply {
                    text = sub
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(2), 0, 0)
                })
            }
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        // The star only on the station that plays: RadioService keeps the one on air.
        if (playing && !song && !folder) {
            val fav = item.mediaId in favorites
            addView(ImageView(context).apply {
                setImageResource(if (fav) R.drawable.ic_star else R.drawable.ic_star_border)
                imageTintList = ColorStateList.valueOf(if (fav) Glass.AMBER else Glass.TEXT)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                contentDescription = context.getString(if (fav) R.string.radio_fav_remove else R.string.radio_fav_add)
                isClickable = true
                setOnClickListener { toggleFavorite() }
            }, LayoutParams(dp(38), dp(38)))
        }
    }

    private fun artwork(item: MediaItem, folder: Boolean, song: Boolean) = FrameLayout(context).apply {
        background = CardDrawable(dp(9).toFloat(), dp(1).toFloat())
        clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: android.view.View, outline: android.graphics.Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, dp(9).toFloat())
        }
        val image = ImageView(context).apply {
            setImageResource(if (song) R.drawable.ic_music_note else R.drawable.ic_radio)
            imageTintList = ColorStateList.valueOf(Glass.GREEN_TEXT)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val url = item.mediaMetadata.artworkUri?.toString()?.takeIf { !folder && it.startsWith("http") } ?: return@apply
        art.get(url)?.let { return@apply show(image, it) }
        Thread({
            val bmp = runCatching {
                val conn = java.net.URL(url).openConnection().apply { connectTimeout = 4000; readTimeout = 4000 }
                conn.getInputStream().use { BitmapFactory.decodeStream(it) }
            }.getOrNull() ?: return@Thread
            art.put(url, bmp)
            post { show(image, bmp) }
        }, "radio-logo").apply { isDaemon = true }.start()
    }

    private fun show(image: ImageView, bmp: Bitmap) {
        image.imageTintList = null
        image.setPadding(0, 0, 0, 0)
        image.setImageBitmap(bmp)
    }

    private fun chip(folder: MediaItem) = label(13f, Glass.MUTED, 700).apply {
        text = folder.mediaMetadata.title
        setPadding(dp(12), dp(6), dp(12), dp(6))
        isClickable = true
        setOnClickListener { openTop(folder) }
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
        chipViews[folder.mediaId] = this
        lightChip(this, false)
    }

    private fun lightChip(v: TextView, on: Boolean) {
        v.setTextColor(if (on) Glass.TEXT else Glass.MUTED)
        v.background = CardDrawable(dp(14).toFloat(), dp(1).toFloat(), fill = if (on) Glass.alpha(Glass.GREEN, 70) else Glass.CARD)
    }

    private fun note(text: Int) {
        rows.removeAllViews()
        rows.addView(label(13f, Glass.MUTED, 600).apply {
            setText(text)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        })
    }

    private fun label(sp: Float, color: Int, weight: Int) = TextView(context).apply {
        textSize = sp
        setTextColor(color)
        typeface = Glass.font(context, weight)
        includeFontPadding = false
    }

    private companion object {
        /** RadioService's Popular folder, opened first until there are favourites. */
        const val POPULAR = "folder:popular"
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}
