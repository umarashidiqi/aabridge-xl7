package dev.caraalink.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.TypedValue
import kotlin.math.roundToInt

/**
 * The widget's coloured parts drawn as bitmaps in the chosen accent ([dev.caraalink.ui.theme.AccentPalette]):
 * a home screen widget can only show the app's fixed drawables or a bitmap, and the XML ones were green.
 */
object WidgetArt {

    enum class State { READY, CONNECTING, LIVE }

    private fun px(context: Context, dp: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, context.resources.displayMetrics).roundToInt()

    private fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)

    /** The small dial around the car icon: a glow, a faint track and the accent arc (a third when ready, whole otherwise). */
    fun ring(context: Context, state: State, main: Int, end: Int, light: Int): Bitmap {
        val size = px(context, 56f)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = size / 2f
        val glowA = if (state == State.READY) 0x26 else 0x55
        c.drawCircle(cx, cx, cx, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, cx, cx, alpha(main, glowA), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        })
        val stroke = px(context, 3.5f).toFloat()
        val inset = px(context, 5f) + stroke / 2
        val oval = RectF(inset, inset, size - inset, size - inset)
        c.drawArc(oval, 0f, 360f, false, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = stroke; color = alpha(main, 0x29)
        })
        val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND
            shader = if (state == State.READY) {
                SweepGradient(cx, cx, intArrayOf(alpha(main, 0), alpha(main, 0x80), light), floatArrayOf(0f, 0.5f, 1f))
            } else {
                SweepGradient(cx, cx, intArrayOf(end, main, end), floatArrayOf(0f, 0.5f, 1f))
            }.apply { setLocalMatrix(Matrix().apply { setRotate(-90f, cx, cx) }) }
        }
        if (state == State.READY) c.drawArc(oval, -90f, 300f, false, arc) else c.drawArc(oval, -90f, 360f, false, arc)
        val inner = px(context, 12f).toFloat()
        c.drawCircle(cx, cx, cx - inner, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x0FFFFFFF })
        c.drawCircle(cx, cx, cx - inner, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; color = 0x1FFFFFFF })
        return bmp
    }

    /** The round button: the accent gradient to connect, glass to disconnect. */
    fun button(context: Context, active: Boolean, main: Int, end: Int): Bitmap {
        val size = px(context, 48f)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = size / 2f
        if (active) {
            c.drawCircle(r, r, r - 1, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x0FFFFFFF })
            c.drawCircle(r, r, r - 1, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f; color = 0x1FFFFFFF })
        } else {
            c.drawCircle(r, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, size.toFloat(), size.toFloat(), 0f, end, main, Shader.TileMode.CLAMP)
            })
        }
        return bmp
    }

    /** A soft glow of [color] behind the dial; stretched to the widget's height. */
    fun glow(context: Context, color: Int, strength: Int): Bitmap {
        val size = px(context, 140f)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val r = size / 2f
        Canvas(bmp).drawCircle(r * 0.6f, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(r * 0.6f, r, r, alpha(color, strength), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        })
        return bmp
    }

    /** The status pill sized for [text] at [textSp]: [color] at 12% with a 45% hairline. */
    fun pill(context: Context, text: String, textSp: Float, color: Int): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSp, context.resources.displayMetrics)
            isFakeBoldText = true
        }
        val w = (paint.measureText(text) + px(context, 15f)).roundToInt().coerceAtLeast(1)
        val h = (paint.fontMetrics.let { it.descent - it.ascent } + px(context, 2f)).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rect = RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f)
        val rad = h / 2f
        c.drawRoundRect(rect, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = alpha(color, 0x1F) })
        c.drawRoundRect(rect, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; this.color = alpha(color, 0x73) })
        return bmp
    }
}
