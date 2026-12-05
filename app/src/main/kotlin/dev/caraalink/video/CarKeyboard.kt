package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * An on-screen keyboard drawn on the car panel. The phone's own keyboard cannot open on the car's
 * virtual display, so web pages in [WebPanel] get their text from this one instead.
 *
 * It keeps the field's whole text in [buffer] and hands all of it to [onText] on every key, so the
 * page only ever needs "set the value" rather than per-key events.
 */
@SuppressLint("ViewConstructor")
class CarKeyboard(
    context: Context,
    private val onText: (String) -> Unit,
    private val onEnter: () -> Unit,
    private val onClose: () -> Unit,
) : LinearLayout(context) {

    private val buffer = StringBuilder()
    private var shift = false
    private val letterKeys = mutableListOf<TextView>()

    init {
        orientation = VERTICAL
        setBackgroundColor(BACKGROUND)
        setPadding(dp(4), dp(4), dp(4), dp(4))
        ROWS.forEach { row -> addView(row(row.map { ch -> charKey(ch) })) }
        addView(row(listOf(
            key("⇧", 1.5f) { shift = !shift; relabel() },
            key("⌫", 1.5f) { if (buffer.isNotEmpty()) { buffer.setLength(buffer.length - 1); onText(buffer.toString()) } },
            key("␣", 4f) { type(' ') },
            key("⏎", 1.5f, ACCENT) { onEnter() },
            key("✕", 1.5f) { onClose() },
        )))
    }

    /** Starts editing a field that already holds [text]. */
    fun begin(text: String) {
        buffer.setLength(0)
        buffer.append(text)
    }

    private fun type(ch: Char) {
        buffer.append(ch)
        onText(buffer.toString())
    }

    private fun charKey(ch: Char): TextView = key(ch.toString(), 1f) {
        type(if (shift) ch.uppercaseChar() else ch)
        if (shift) { shift = false; relabel() }
    }.also { if (ch.isLetter()) letterKeys += it }

    private fun relabel() = letterKeys.forEach { key ->
        key.text = if (shift) key.text.toString().uppercase() else key.text.toString().lowercase()
    }

    private fun row(keys: List<TextView>) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        keys.forEach { addView(it) }
    }

    private fun key(label: String, weight: Float, color: Int = SURFACE, onTap: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 20f
        setTextColor(TEXT)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(8).toFloat() }
        isClickable = true
        setOnClickListener { onTap() }
        layoutParams = LayoutParams(0, dp(52), weight).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private companion object {
        val ROWS = listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm.-")
        val BACKGROUND = Color.parseColor("#0A0E12")
        val SURFACE = Color.parseColor("#1C2B34")
        val ACCENT = Color.parseColor("#0D9488")
        val TEXT = Color.parseColor("#E8F1F2")
    }
}
