package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dev.caraalink.R
import dev.caraalink.car.VideoLibrary

/**
 * A phone video in the dashboard's middle, played by AA Bridge itself (ExoPlayer into its own surface on
 * the car display), with a bar of controls: title and time, back and forward 10 s, play/pause, and ✕ back
 * to the app. Sound goes the phone's usual way, with audio focus. [release] when it leaves the screen.
 */
@SuppressLint("ViewConstructor")
class CarVideoPlayer(context: Context, private val onClose: () -> Unit) : FrameLayout(context) {

    private val player: ExoPlayer = ExoPlayer.Builder(context).build().apply {
        setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
    }
    private val title = label(15f, Glass.TEXT, 700).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val time = label(13f, Glass.MUTED, 600)
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        progressTintList = ColorStateList.valueOf(Glass.GREEN)
        progressBackgroundTintList = ColorStateList.valueOf(Glass.EDGE)
    }
    private val playPause = button(R.drawable.ic_pause) { toggle() }
    var videoTitle: String? = null
        private set

    private val tick = object : Runnable {
        override fun run() {
            val duration = player.duration.takeIf { it > 0 } ?: 0L
            val at = player.currentPosition
            time.text = "${VideoLibrary.formatDuration(at)} / ${VideoLibrary.formatDuration(duration)}"
            progress.progress = if (duration > 0) (at * 1000 / duration).toInt() else 0
            postDelayed(this, 500)
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        val surface = SurfaceView(context)
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
        player.setVideoSurfaceView(surface)
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
            }
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(190, 9, 9, 11))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(progress, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(4)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(button(R.drawable.ic_skip_previous) { seekBy(-10_000) })
                addView(playPause)
                addView(button(R.drawable.ic_skip_next) { seekBy(10_000) })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(title)
                    addView(time)
                }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
                addView(TextView(context).apply {
                    text = "✕"
                    textSize = 20f
                    setTextColor(Glass.TEXT)
                    gravity = Gravity.CENTER
                    contentDescription = context.getString(R.string.dash_video_close)
                    isClickable = true
                    setOnClickListener { onClose() }
                }, LinearLayout.LayoutParams(dp(44), dp(44)))
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }

    fun play(video: VideoLibrary.Video) {
        videoTitle = video.title
        title.text = video.title
        player.setMediaItem(MediaItem.fromUri(video.uri))
        player.prepare()
        player.play()
        removeCallbacks(tick)
        post(tick)
    }

    val isPlaying: Boolean get() = player.isPlaying

    fun toggle() {
        if (player.isPlaying) player.pause() else player.play()
    }

    private fun seekBy(ms: Long) {
        val duration = player.duration.takeIf { it > 0 } ?: return
        player.seekTo((player.currentPosition + ms).coerceIn(0, duration))
    }

    fun release() {
        removeCallbacks(tick)
        player.release()
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    private fun button(glyph: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(glyph)
        imageTintList = ColorStateList.valueOf(Glass.TEXT)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
    }

    private fun label(sp: Float, color: Int, weight: Int) = TextView(context).apply {
        textSize = sp
        setTextColor(color)
        typeface = Glass.font(context, weight)
        includeFontPadding = false
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}
