package dev.echo.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.widget.FrameLayout
import java.text.SimpleDateFormat
import java.util.Calendar

internal class IdleStandbyView(context: Context) : FrameLayout(context) {
    private data class Frame(
        val style: IdleStyle, val bitmap: Bitmap, val title: String, val artist: String,
        val source: String, val ink: Int,
    ) {
        var gradient: Shader? = null
        var layout: IdleLayout? = null
    }

    private val layers = IdleLayers<Frame>()
    private var geometry = IdleLayout(0, 0)
    private val sleeve = RectF()
    private val clip = Path()
    private val full = RectF()
    private val panel = RectF()
    private val destination = RectF()
    private val warmFilter = LightingColorFilter(0xffff9158.toInt(), 0)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        geometry = IdleLayout(w, h)
        full.set(0f, 0f, w.toFloat(), h.toFloat())
        with(geometry) {
            val top = (h - panelSide) / 2f
            panel.set(panelLeft, top, w.toFloat(), top + panelSide)
            sleeve.set(sleeveLeft, sleeveTop, sleeveLeft + cover, sleeveTop + cover)
            clip.rewind()
            clip.addRoundRect(sleeve, 5 * unit, 5 * unit, Path.Direction.CW)
        }
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val fade = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 450
        addUpdateListener {
            opacity = (it.animatedValue as Float) * 255
            if (opacity >= 255) layers.finishFade()
            invalidate()
        }
    }
    private var opacity = 255f
    private var night = false
    private var time = ""
    private var date = ""
    private var minute = 0
    private var hour = 0
    private var drift = 0 to 0
    private val tick = Runnable { updateClock() }

    init { setWillNotDraw(false) }

    fun render(style: IdleStyle, nightMode: Boolean, bitmap: Bitmap?, title: String, artist: String, source: IdleSource) {
        night = nightMode
        val old = layers.current
        val next = if (style == IdleStyle.CLOCK || bitmap == null) null else Frame(
            style, bitmap, title, artist,
            if (source == IdleSource.FAVORITES) "FROM YOUR FAVORITES" else "MOST LISTENED",
            if (old?.bitmap === bitmap) old.ink else accent(bitmap),
        )
        if (next == null || next != old) {
            fade.cancel()
            layers.show(style == IdleStyle.CLOCK, next)
            if (isAttachedToWindow && layers.outgoing != null && ValueAnimator.areAnimatorsEnabled()) {
                opacity = 0f
                fade.start()
            } else layers.finishFade()
        }
        updateClock()
    }

    private fun updateClock() {
        val now = Calendar.getInstance()
        val locale = resources.configuration.locales[0]
        time = DateFormat.getTimeFormat(context).format(now.time)
        date = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEMMMd"), locale).format(now.time)
        minute = now.get(Calendar.MINUTE)
        hour = now.get(Calendar.HOUR)
        drift = idleDrift(now.timeInMillis / 60000)
        contentDescription = layers.current?.takeUnless { it.style == IdleStyle.WALLPAPER }
            ?.let { "$date, $time, ${it.source}, ${it.title}, ${it.artist}" } ?: "$date, $time"
        invalidate()
        removeCallbacks(tick)
        if (isAttachedToWindow) postDelayed(tick, 60000L - now.timeInMillis % 60000L)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateClock()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        fade.cancel()
        layers.finishFade()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val layout = geometry
        val frame = layers.current
        val previous = layers.outgoing
        if (frame == null) {
            drawDial(canvas)
        } else if (previous == null) {
            drawFrame(canvas, layout, frame)
        } else {
            drawFrame(canvas, layout, previous)
            val save = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), opacity.toInt())
            drawFrame(canvas, layout, frame)
            canvas.restoreToCount(save)
        }
        if (night) canvas.drawColor(0x99000000.toInt())
    }

    private fun drawFrame(c: Canvas, layout: IdleLayout, frame: Frame) = with(layout) {
        val u = unit
        val w = width.toFloat()
        val h = height.toFloat()
        val photo = frame.style == IdleStyle.WALLPAPER
        val mural = frame.style == IdleStyle.MURAL || photo
        c.drawColor(0xff08090d.toInt())
        if (wide && frame.style == IdleStyle.MURAL) {
            drawWideMural(c, layout, frame)
            return@with
        }
        if (mural) artwork(c, frame.bitmap, full)
        if (frame.layout !== layout) {
            frame.layout = layout
            frame.gradient = if (mural) LinearGradient(0f, 0f, 0f, h,
                intArrayOf(0xc009090f.toInt(), 0x0009090f, 0x0009090f, 0xfc08090d.toInt()),
                floatArrayOf(0f, .47f, .49f, .98f), Shader.TileMode.CLAMP)
            else RadialGradient(w / 2, h * .56f, 82 * u,
                (frame.ink and 0xffffff) or 0x48000000, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        paint.shader = frame.gradient
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        if (!mural) artwork(c, frame.bitmap, sleeve)

        val x = if (mural) w / 2 else clockX
        val y = when { !mural -> clockTop; wide -> h - 51 * u; else -> 20 * u }
        val ink = if (night) warm else frame.ink
        val paper = if (night) warm else ivory
        val save = c.save()
        c.translate(drift.first * u, drift.second * u)
        text.setShadowLayer(1.5f * u, 0f, .4f * u, Color.BLACK)
        label(c, date, x, y + 5 * u, 5 * u, 80 * u, paper, centered = true)
        label(c, time, x, y + 34 * u, 30 * u, 80 * u, if (mural) paper else ink, light, -.065f, true)
        if (photo) {
            text.clearShadowLayer()
            c.restoreToCount(save)
            return@with
        }
        val left = if (mural) (w - 80 * u) / 2 else sleeveLeft
        val top = if (mural) h - 39 * u else sleeveTop + cover + 5 * u
        val span = if (mural) 80 * u else cover
        label(c, frame.source, left, top + 3.5f * u, 3.2f * u, span, ink, Typeface.DEFAULT_BOLD, .14f)
        label(c, frame.title, left, top + 11.5f * u, 6.4f * u, span, paper, Typeface.DEFAULT_BOLD, -.035f)
        label(c, frame.artist, left, top + 18 * u, 4.4f * u, span, if (night) warm else 0xffcec9c7.toInt())
        text.clearShadowLayer()
        c.restoreToCount(save)
    }

    private fun drawWideMural(c: Canvas, layout: IdleLayout, frame: Frame) = with(layout) {
        val u = panelSide / 100f
        val ink = if (night) warm else frame.ink
        val paper = if (night) warm else ivory
        if (frame.layout !== layout) {
            frame.layout = layout
            frame.gradient = RadialGradient(panelLeft, height * .42f, panelLeft * 1.2f,
                (ink and 0xffffff) or 0x60000000, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        paint.shader = frame.gradient
        c.drawRect(full, paint)
        paint.shader = null
        artwork(c, frame.bitmap, panel)
        val x = infoX + drift.first * u
        val y = height / 2f + drift.second * u
        val left = x - infoWidth / 2f
        label(c, date, left, y - 30 * u, 5 * u, infoWidth, paper)
        label(c, time, x, y - 3 * u, 32 * u, infoWidth, paper, light, -.055f, true)
        paint.color = ink
        c.drawRoundRect(left, y + 6 * u, left + 10 * u, y + 6.7f * u, u, u, paint)
        paint.color = Color.WHITE
        label(c, frame.source, left, y + 19 * u, 3.1f * u, infoWidth, ink, Typeface.DEFAULT_BOLD, .12f)
        label(c, frame.title, left, y + 29 * u, 7.5f * u, infoWidth, paper, Typeface.DEFAULT_BOLD, -.025f)
        label(c, frame.artist, left, y + 37 * u, 5 * u, infoWidth, if (night) warm else 0xffc7c5cc.toInt())
    }

    private fun artwork(c: Canvas, bitmap: Bitmap, bounds: RectF) {
        val sx = bounds.width() / bitmap.width
        val sy = bounds.height() / bitmap.height
        val scale = if (bounds === panel) minOf(sx, sy) else maxOf(sx, sy)
        val save = c.save()
        if (bounds === sleeve) c.clipPath(clip)
        c.translate(bounds.centerX(), bounds.centerY())
        c.scale(scale, scale)
        val halfW = bitmap.width / 2f
        val halfH = bitmap.height / 2f
        if (night) paint.colorFilter = warmFilter
        destination.set(-halfW, -halfH, halfW, halfH)
        c.drawBitmap(bitmap, null, destination, paint)
        paint.colorFilter = null
        c.restoreToCount(save)
    }

    private fun drawDial(c: Canvas) {
        c.drawColor(0xff030304.toInt())
        val wide = geometry.wide
        val u = (if (wide) geometry.panelSide else width.toFloat()) / 100f
        val x = (if (wide) panel.centerX() else width / 2f) + drift.first * u
        val y = height / 2f + drift.second * u
        val ink = if (night) warm else 0xffe4b08d.toInt()
        val save = c.save()
        c.translate(x, y)
        paint.strokeWidth = .45f * u
        repeat(60) { i ->
            val major = i % 5 == 0
            paint.color = ink
            paint.alpha = when { i == minute -> 255; major -> 130; else -> 48 }
            c.drawLine(0f, -45 * u, 0f, (if (major) -42f else -43.5f) * u, paint)
            if (i == minute) c.drawCircle(0f, -40 * u, .95f * u, paint)
            c.rotate(6f)
        }
        paint.alpha = 255
        if (wide) {
            paint.strokeCap = Paint.Cap.ROUND
            c.rotate(hour * 30f + minute * .5f)
            paint.strokeWidth = 2 * u
            c.drawLine(0f, 0f, 0f, -22 * u, paint)
            c.rotate(minute * 6f - (hour * 30f + minute * .5f))
            paint.strokeWidth = u
            c.drawLine(0f, 4 * u, 0f, -34 * u, paint)
            c.drawCircle(0f, 0f, 1.8f * u, paint)
            paint.strokeCap = Paint.Cap.BUTT
        }
        c.restoreToCount(save)
        val center = if (wide) geometry.infoX + drift.first * u else x
        val span = if (wide) geometry.infoWidth else 75.6f * u
        label(c, date, center, y - 12 * u, 5 * u, span, if (night) ink else ivory, centered = true)
        label(c, time, center, y + 15 * u, 33 * u, span, ink, light, -.065f, true)
    }

    private fun label(
        c: Canvas, value: String, x: Float, baseline: Float, size: Float, span: Float, color: Int,
        face: Typeface = Typeface.DEFAULT, tracking: Float = 0f, centered: Boolean = false,
    ) {
        text.typeface = face
        text.letterSpacing = tracking
        text.color = color
        text.textSize = size
        text.textAlign = if (centered) Paint.Align.CENTER else Paint.Align.LEFT
        if (centered) text.textSize *= minOf(1f, span / text.measureText(value))
        val line = if (centered) value else TextUtils.ellipsize(value, text, span, TextUtils.TruncateAt.END).toString()
        c.drawText(line, x, baseline, text)
    }

    // A small fixed sample keeps work independent of decoded artwork dimensions.
    fun accent(bitmap: Bitmap): Int {
        if (bitmap.config == Bitmap.Config.HARDWARE) return warm
        var red = 0
        var green = 0
        var blue = 0
        for (x in 1..9 step 2) for (y in 1..9 step 2) {
            val pixel = bitmap.getPixel(bitmap.width * x / 10, bitmap.height * y / 10)
            red += Color.red(pixel)
            green += Color.green(pixel)
            blue += Color.blue(pixel)
        }
        val hsv = FloatArray(3)
        Color.RGBToHSV(red / 25, green / 25, blue / 25, hsv)
        hsv[1] = hsv[1].coerceAtMost(.31f)
        hsv[2] = 1f
        return Color.HSVToColor(hsv)
    }

    private companion object {
        val warm = 0xffff985c.toInt()
        val ivory = 0xfffff8ef.toInt()
    }
}
