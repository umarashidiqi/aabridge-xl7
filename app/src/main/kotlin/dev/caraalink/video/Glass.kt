package dev.caraalink.video

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * The side panel's look: dark cards with a hairline edge over a deep violet night, green for what
 * moves you along (speed, the turn, play) and amber for the prayer time. Nothing here redraws faster
 * than [GlassBackdrop.FRAME_MS], so the Android Auto video beside it keeps the GPU.
 */
object Glass {
    val TEXT = Color.parseColor("#F7F5FC")
    val MUTED = Color.parseColor("#A9A3C2")
    val FAINT = Color.parseColor("#A9A3C2")
    /** Secondary lines a step brighter than [MUTED]: the weather, app names. */
    val SOFT = Color.parseColor("#C9C4DC")
    /** The accent ([dev.caraalink.ui.theme.AccentPalette]); green unless a donor picked another. */
    val GREEN: Int get() = dev.caraalink.ui.theme.AccentPalette.current.mainArgb
    val TEAL: Int get() = dev.caraalink.ui.theme.AccentPalette.current.endArgb
    val GREEN_TEXT: Int get() = dev.caraalink.ui.theme.AccentPalette.current.lightArgb
    val AMBER = Color.parseColor("#FDBA74")
    /** Cards: white 5% over the backdrop, with a white 9% hairline. */
    val CARD = Color.argb(13, 255, 255, 255)
    val EDGE = Color.argb(23, 255, 255, 255)

    /** The darkest of the car's backgrounds; the theme's colour is mixed into it for the rest. */
    val NIGHT = Color.parseColor("#0B0A13")

    /** The night with a share of the theme's colour: the top of the sky, the middle, a solid card. */
    fun skyTop(): Int = mix(NIGHT, GREEN, 0.22f)
    fun skyMiddle(): Int = mix(NIGHT, GREEN, 0.09f)
    fun solid(): Int = mix(NIGHT, GREEN, 0.12f)

    /** Icons and text on an accent fill: near black, with a hint of green on the green theme. */
    val ON_ACCENT: Int get() = SidePanel.ON_GREEN

    fun mix(from: Int, to: Int, t: Float): Int = Color.rgb(
        (Color.red(from) + (Color.red(to) - Color.red(from)) * t).toInt(),
        (Color.green(from) + (Color.green(to) - Color.green(from)) * t).toInt(),
        (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).toInt(),
    )

    private val fonts = HashMap<Int, Typeface>()

    /**
     * Plus Jakarta Sans at [weight]. It is a variable font, and Typeface.create(base, weight) only fakes
     * bold on one, so the weight is set as a font variation, which needs the file on disk; copied to the
     * cache once. The system font at [weight] if anything fails.
     */
    @Synchronized
    fun font(context: Context, weight: Int): Typeface = fonts.getOrPut(weight) {
        runCatching {
            val file = java.io.File(context.cacheDir, "plus_jakarta_sans.ttf")
            if (!file.exists()) {
                context.resources.openRawResource(dev.caraalink.R.font.plus_jakarta_sans).use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
            }
            Typeface.Builder(file).setFontVariationSettings("'wght' $weight").build()
        }.getOrNull() ?: Typeface.create(Typeface.DEFAULT, weight, false)
    }

    /** [color] with its alpha replaced by [alpha] (0-255). */
    fun alpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

    /** Green to teal, left to right, across [width]. */
    fun greenShader(width: Float) = LinearGradient(0f, 0f, width, 0f, GREEN, TEAL, Shader.TileMode.CLAMP)
}

/**
 * A rounded card: [fill] with a 1px [edge]. [glow] adds a soft halo of the edge colour around it (the
 * prayer pill); the shape's own colours are fixed at construction.
 */
class CardDrawable(
    private val radius: Float,
    private val stroke: Float,
    fill: Int = Glass.CARD,
    edge: Int = Glass.EDGE,
    private val glow: Float = 0f,
) : Drawable() {
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        color = edge
        if (glow > 0f) setShadowLayer(glow, 0f, 0f, edge)
    }
    private val rect = RectF()

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        rect.set(bounds)
        rect.inset(stroke / 2 + glow, stroke / 2 + glow)
    }

    override fun draw(canvas: Canvas) {
        val r = minOf(radius, rect.height() / 2)
        canvas.drawRoundRect(rect, r, r, body)
        canvas.drawRoundRect(rect, r, r, line)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A rounded square or circle filled green to teal, with a green glow when [glow] > 0 (play, the turn arrow). */
class GreenDrawable(private val radius: Float, private val glow: Float = 0f) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        rect.set(bounds)
        rect.inset(glow, glow)
        paint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, Glass.TEAL, Glass.GREEN, Shader.TileMode.CLAMP)
        if (glow > 0f) paint.setShadowLayer(glow, 0f, glow / 4, Glass.alpha(Glass.GREEN, 150))
    }

    override fun draw(canvas: Canvas) {
        val r = minOf(radius, rect.height() / 2)
        canvas.drawRoundRect(rect, r, r, paint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A thin rounded line filled green: how far the song has played, or how much of the route is done. */
@SuppressLint("ViewConstructor")
class GlassProgress(context: Context, var thickness: Float) : View(context) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(26, 255, 255, 255) }
    private val done = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    var fraction = 0f
        set(value) {
            val v = value.coerceIn(0f, 1f)
            if (v != field) { field = v; invalidate() }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), thickness.toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        done.shader = Glass.greenShader(w.toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, r, r, track)
        if (fraction > 0f) {
            rect.right = (width * fraction).coerceAtLeast(height.toFloat())
            canvas.drawRoundRect(rect, r, r, done)
        }
    }
}

/**
 * The speedometer: a 240° arc, grey track and a green-to-teal fill up to [kmh] of [MAX_KMH]. The number
 * itself is a TextView laid over it, so this only redraws when the speed changes.
 */
class SpeedArc(context: Context, private val stroke: Float, private val ring: Boolean = false) : View(context) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = stroke; color = Color.argb(23, 255, 255, 255)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = stroke }
    private val oval = RectF()

    var kmh = 0
        set(value) {
            if (value != field) { field = value; invalidate() }
        }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (ring) {
            // A full circle in the middle; the fill starts at the top and runs clockwise.
            val d = minOf(w, h) - stroke
            val cx = w / 2f
            val cy = h / 2f
            oval.set(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2)
            fill.shader = SweepGradient(cx, cy, intArrayOf(Glass.GREEN, Glass.TEAL, Glass.GREEN), floatArrayOf(0f, 0.5f, 1f)).apply {
                setLocalMatrix(android.graphics.Matrix().apply { setRotate(-90f, cx, cy) })
            }
            return
        }
        // The arc is a circle's top 240°, sized by the height so its open ends sit at the bottom.
        val d = minOf(w.toFloat(), h * 1.5f) - stroke
        val cx = w / 2f
        val cy = stroke / 2 + d / 2
        oval.set(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2)
        fill.shader = SweepGradient(cx, cy, intArrayOf(Glass.TEAL, Glass.GREEN, Glass.GREEN, Glass.TEAL), floatArrayOf(0f, 0.4f, 0.6f, 1f)).apply {
            setLocalMatrix(android.graphics.Matrix().apply { setRotate(START - 10f, cx, cy) })
        }
    }

    override fun onDraw(canvas: Canvas) {
        val start = if (ring) -90f else START
        val sweep = if (ring) 360f else SWEEP
        canvas.drawArc(oval, start, sweep, false, track)
        val part = (kmh.toFloat() / MAX_KMH).coerceIn(0f, 1f)
        if (part > 0f) canvas.drawArc(oval, start, sweep * part, false, fill)
    }

    private companion object {
        const val START = 150f
        const val SWEEP = 240f
        const val MAX_KMH = 140f
    }
}

/**
 * Behind the panel: a deep night in the theme's colour fading to black, with one faint glow of the
 * playing song's cover colour (else the theme's) low on the right that drifts very slowly. Still when
 * animations are off. A theme picked on the phone shows within a frame.
 */
class GlassBackdrop(context: Context) : View(context) {
    private val sky = Paint()
    private val orb = Paint(Paint.ANTI_ALIAS_FLAG)
    private var palette = dev.caraalink.ui.theme.AccentPalette.current
    private var artColor: Int? = null
    private var shownArt: Int = Glass.GREEN
    private var targetArt: Int = Glass.GREEN
    private var phase = 0f
    private var lastFrame = 0L

    private val frame = object : Runnable {
        override fun run() {
            val now = android.os.SystemClock.elapsedRealtime()
            if (lastFrame != 0L) phase = (phase + (now - lastFrame) / CYCLE_MS) % 1f
            lastFrame = now
            followTheme()
            shownArt = blend(shownArt, targetArt, 0.08f)
            invalidate()
            postDelayed(this, FRAME_MS)
        }
    }

    /** The cover colour the glow drifts toward; null goes back to the theme's. */
    fun setArtColor(color: Int?) {
        artColor = color
        targetArt = color?.let(::lift) ?: Glass.GREEN
        if (!ValueAnimator.areAnimatorsEnabled()) { shownArt = targetArt; invalidate() }
    }

    /** The theme changed on the phone: a new sky, and the glow moves to its colour unless a cover sets it. */
    private fun followTheme() {
        val now = dev.caraalink.ui.theme.AccentPalette.current
        if (now == palette) return
        palette = now
        if (artColor == null) targetArt = Glass.GREEN
        paintSky()
    }

    private fun paintSky() {
        val h = height.toFloat().takeIf { it > 0f } ?: return
        sky.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(Glass.skyTop(), Glass.skyMiddle(), BOTTOM), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrame = 0L
        if (ValueAnimator.areAnimatorsEnabled()) post(frame)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frame)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        palette = dev.caraalink.ui.theme.AccentPalette.current
        if (artColor == null) { targetArt = Glass.GREEN; shownArt = targetArt }
        paintSky()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        followTheme()
        canvas.drawRect(0f, 0f, w, h, sky)
        val a = phase * 2 * Math.PI
        val x = w * (0.8f + 0.1f * sin(a).toFloat())
        val y = h * (0.75f + 0.06f * cos(a).toFloat())
        val r = maxOf(w, h * 0.6f) * 0.8f
        val c = shownArt
        orb.shader = RadialGradient(x, y, r, intArrayOf(Color.argb(46, Color.red(c), Color.green(c), Color.blue(c)), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, r, orb)
    }

    private companion object {
        const val FRAME_MS = 100L
        const val CYCLE_MS = 30_000f
        val BOTTOM = Glass.NIGHT

        /** A dark cover would glow as nothing; keep its hue and raise it to a visible brightness. */
        fun lift(color: Int): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            hsv[1] = hsv[1].coerceIn(0.35f, 0.85f)
            hsv[2] = hsv[2].coerceIn(0.65f, 0.95f)
            return Color.HSVToColor(hsv)
        }

        fun blend(from: Int, to: Int, t: Float): Int {
            if (from == to) return to
            fun ch(a: Int, b: Int) = (a + (b - a) * t).toInt().let { if (it == a && a != b) a + if (b > a) 1 else -1 else it }
            return Color.rgb(ch(Color.red(from), Color.red(to)), ch(Color.green(from), Color.green(to)), ch(Color.blue(from), Color.blue(to)))
        }
    }
}
