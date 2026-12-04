package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import dev.caraalink.R
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.link.CarKeys

/**
 * The panel beside Android Auto in split mode: the time, the next turn and what is playing, with
 * previous / play-pause / next. Plain views fed by [ConnectionStateHolder], nothing that renders on
 * its own, so the split costs the phone almost nothing beyond what Android Auto already does.
 */
@SuppressLint("ViewConstructor")
class SidePanel(context: Context) : FrameLayout(context) {

    private val home = LinearLayout(context)

    private val turn = label(22f, ACCENT, bold = true)
    private val song = label(22f, TEXT, bold = true)
    private val artist = label(18f, MUTED)
    private val playPause = button("⏯", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)

    private val listener: (ConnectionSnapshot) -> Unit = { snapshot -> post { show(snapshot) } }

    init {
        setBackgroundColor(BACKGROUND)
        home.orientation = LinearLayout.VERTICAL
        home.gravity = Gravity.CENTER
        home.setPadding(dp(20), dp(16), dp(20), dp(16))
        addView(home, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        home.addView(TextClock(context).apply {
            format12Hour = "h:mm"
            format24Hour = "HH:mm"
            textSize = 56f
            setTextColor(TEXT)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        home.addView(turn, spaced(dp(12)))
        home.addView(song, spaced(dp(24)))
        home.addView(artist, spaced(dp(4)))
        home.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(button("⏮", KeyEvent.KEYCODE_MEDIA_PREVIOUS))
            addView(playPause, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(16); marginEnd = dp(16) })
            addView(button("⏭", KeyEvent.KEYCODE_MEDIA_NEXT))
        }, spaced(dp(20)))
        show(ConnectionStateHolder.snapshot)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ConnectionStateHolder.addListener(listener)
        show(ConnectionStateHolder.snapshot)
    }

    override fun onDetachedFromWindow() {
        ConnectionStateHolder.removeListener(listener)
        super.onDetachedFromWindow()
    }

    private fun show(snapshot: ConnectionSnapshot) {
        val next = snapshot.nextTurn?.line()
        turn.text = next.orEmpty()
        turn.visibility = if (next == null) View.GONE else View.VISIBLE
        val playing = snapshot.nowPlaying
        val title = playing?.title?.takeIf { it.isNotBlank() }
        song.text = title ?: context.getString(R.string.panel_nothing_playing)
        song.setTextColor(if (title == null) MUTED else TEXT)
        val by = playing?.artist?.takeIf { it.isNotBlank() }
        artist.text = by.orEmpty()
        artist.visibility = if (by == null) View.GONE else View.VISIBLE
        playPause.text = if (playing?.playing == true) "⏸" else "▶"
    }

    private fun label(size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun button(glyph: String, keyCode: Int) = TextView(context).apply {
        text = glyph
        textSize = 28f
        setTextColor(TEXT)
        gravity = Gravity.CENTER
        minWidth = dp(72)
        minHeight = dp(72)
        background = GradientDrawable().apply { setColor(SURFACE); cornerRadius = dp(36).toFloat() }
        isClickable = true
        setOnClickListener { CarKeys.press(context, keyCode) }
    }

    private fun spaced(top: Int) =
        LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = top }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private companion object {
        // The phone's O21 dashboard palette, as on CarStatusPresentation.
        val BACKGROUND = Color.parseColor("#0A0E12")
        val SURFACE = Color.parseColor("#121A20")
        val ACCENT = Color.parseColor("#5EEAD4")
        val MUTED = Color.parseColor("#8AA3A8")
        val TEXT = Color.parseColor("#E8F1F2")
    }
}
