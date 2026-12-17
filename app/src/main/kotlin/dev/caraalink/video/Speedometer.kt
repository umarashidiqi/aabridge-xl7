package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.TypedValue
import android.view.View

/**
 * A speed dial for the dashboard: a 240° arc from 0 to [MAX_KMH], filled to the GPS speed, the number in
 * the middle and "km/h" under it. Null speed (no fresh fix) shows a dash. Redraws only when the value changes.
 */
@SuppressLint("ViewConstructor")
class Speedometer(context: Context) : View(context) {

    private var kmh: Int? = null
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Glass.EDGE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Glass.TEXT
        textAlign = Paint.Align.CENTER
        typeface = Glass.font(context, 700)
    }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Glass.MUTED
        textAlign = Paint.Align.CENTER
        typeface = Glass.font(context, 600)
    }
    private val arc = RectF()

    fun setSpeed(value: Int?) {
        if (value == kmh) return
        kmh = value
        contentDescription = value?.let { "$it km/h" }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        val stroke = size * 0.08f
        track.strokeWidth = stroke
        fill.strokeWidth = stroke
        fill.color = Glass.GREEN
        val cx = width / 2f
        val cy = height / 2f + size * 0.06f
        val r = size / 2f - stroke
        arc.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(arc, START, SWEEP, false, track)
        val shown = kmh
        if (shown != null && shown > 0) {
            canvas.drawArc(arc, START, SWEEP * (shown.coerceAtMost(MAX_KMH) / MAX_KMH.toFloat()), false, fill)
        }
        number.textSize = size * 0.34f
        canvas.drawText(shown?.toString() ?: "–", cx, cy + number.textSize * 0.32f, number)
        unit.textSize = size * 0.12f
        canvas.drawText("km/h", cx, cy + r * 0.72f, unit)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fallback = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 96f, resources.displayMetrics).toInt()
        val w = resolveSize(fallback, widthMeasureSpec)
        val h = resolveSize(fallback, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    companion object {
        const val MAX_KMH = 160
        private const val START = 150f
        private const val SWEEP = 240f
    }
}
