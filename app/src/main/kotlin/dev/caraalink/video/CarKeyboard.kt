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
 * page only ever needs "set the value" rather than per-key events. ?123 swaps the letters for a page
 * of symbols; @ stays on the letters page because email addresses need it most.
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
    private var symbols = false
    private val letterKeys = mutableListOf<TextView>()
    private val charRows = LinearLayout(context).apply { orientation = VERTICAL }
    private val shiftKey = key("⇧", 1.5f) { if (!symbols) { shift = !shift; relabel() } }
    private val pageKey = key("?123", 1.5f) { symbols = !symbols; buildRows() }

    init {
        orientation = VERTICAL
        setBackgroundColor(BACKGROUND)
        setPadding(dp(4), dp(4), dp(4), dp(4))
        addView(charRows, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        buildRows()
        addView(row(listOf(
            shiftKey,
            pageKey,
            charKey('@'),
            key("␣", 3f) { type(' ') },
            key("⌫", 1.5f) { if (buffer.isNotEmpty()) { buffer.setLength(buffer.length - 1); onText(buffer.toString()) } },
            key("⏎", 1.5f, ACCENT) { onEnter() },
            key("✕", 1.5f) { onClose() },
        )))
    }

    /** Fills the character rows with the letters or the symbols page. */
    private fun buildRows() {
        charRows.removeAllViews()
        letterKeys.clear()
        shift = false
        (if (symbols) SYMBOL_ROWS else ROWS).forEach { row -> charRows.addView(row(row.map { ch -> charKey(ch) })) }
        pageKey.text = if (symbols) "ABC" else "?123"
        shiftKey.alpha = if (symbols) 0.4f else 1f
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
        val SYMBOL_ROWS = listOf("1234567890", "#\$_&-+()/", "*\"':;!?,.=", "%~|\\<>[]{}")
        val BACKGROUND = Color.parseColor("#0A0E12")
        val SURFACE = Color.parseColor("#1C2B34")
        val ACCENT = Color.parseColor("#0D9488")
        val TEXT = Color.parseColor("#E8F1F2")
    }
}
