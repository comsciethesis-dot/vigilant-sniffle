package com.vedit.engine.render.text

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import com.vedit.core.model.text.TextAlign
import com.vedit.core.model.text.TextStyle
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * What to lay out: the words, their style, and the width at which lines wrap, all in reference units
 * (a canvas whose short side is [TextStyle.REFERENCE_SHORT_SIDE] px). Layout depends on nothing else,
 * so the preview and the export get the same line breaks and proportions at any size (TXT-12).
 */
data class TextSpec(val text: String, val style: TextStyle, val wrapWidth: Int)

/** A laid-out text: its box in reference units (text, padding for the box, room for outline and shadow) and its lines. */
class TextBlock internal constructor(
    internal val layout: StaticLayout,
    internal val paint: TextPaint,
    internal val spec: TextSpec,
    /** Width and height of the whole box in reference units. */
    val width: Float,
    val height: Float,
    private val margin: Float,
    private val pad: Float,
) {
    val lineCount: Int get() = layout.lineCount

    /** Character offset where each line ends (exclusive), for checking line breaks. */
    val lineEnds: List<Int> get() = (0 until layout.lineCount).map { layout.getLineEnd(it) }

    /**
     * Draws the block at [scale] pixels per reference unit into a new premultiplied ARGB bitmap, bottom to
     * top: box, glow, shadow, outline, letters. Every length is in reference units, so the picture is the
     * same at any scale (TXT-12).
     */
    internal fun draw(scale: Float): Bitmap {
        val w = max(1, ceil(width * scale).toInt())
        val h = max(1, ceil(height * scale).toInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        c.translate(margin, margin)
        val s = spec.style
        val size = s.size.toFloat()
        if (s.box) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(s.boxColor, s.boxOpacity) }
            val r = (s.boxRadius * size).toFloat()
            c.drawRoundRect(RectF(0f, 0f, layout.width + 2 * pad, layout.height + 2 * pad), r, r, p)
        }
        c.translate(pad, pad)
        val stroke = (s.strokeWidth * size).toFloat()
        paint.isUnderlineText = s.underline
        if (s.glow && s.glowSize > 0 && s.glowIntensity > 0) {
            // A blurred, coloured copy of the outlined letters behind everything else (M3 Part B2). The blur
            // radius is in reference units and follows the canvas scale, as every other length here.
            val radius = (s.glowSize * size).toFloat()
            paint.style = Paint.Style.FILL_AND_STROKE
            paint.strokeWidth = stroke + radius * GLOW_SPREAD
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = withAlpha(s.glowColor, s.glowIntensity)
            paint.maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
            layout.draw(c)
            paint.maskFilter = null
        }
        if (s.shadow) {
            // The shadow: the outlined shape, blurred, moved by the distance at the angle, in the shadow's
            // colour and opacity. Drawn on its own (not as a shadow layer of the letters), so see-through
            // letters (text opacity) don't sit on a solid copy of themselves.
            c.save()
            c.translate(s.shadowDx().toFloat(), s.shadowDy().toFloat())
            paint.style = if (stroke > 0) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
            paint.strokeWidth = stroke
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = withAlpha(s.shadowColor, s.shadowOpacity)
            paint.maskFilter = BlurMaskFilter(max(MIN_BLUR, (s.shadowBlur * size).toFloat()), BlurMaskFilter.Blur.NORMAL)
            layout.draw(c)
            paint.maskFilter = null
            c.restore()
        }
        if (stroke > 0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = s.strokeColor.toInt()
            layout.draw(c)
        }
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(s.color, s.textOpacity)
        layout.draw(c)
        return bmp
    }

    internal companion object {
        /** How far the glow spreads before it is blurred, as a share of its radius. */
        const val GLOW_SPREAD = 0.5f
        /** BlurMaskFilter needs a radius above 0. */
        const val MIN_BLUR = 0.01f
    }

    private fun withAlpha(argb: Long, opacity: Double): Int {
        val a = (((argb ushr 24) and 0xFF) * opacity.coerceIn(0.0, 1.0)).toInt()
        return (a shl 24) or (argb and 0xFFFFFF).toInt()
    }
}

/**
 * Text layout and rasterising (TXT-01..TXT-04, TXT-12), shared by the preview, the export and the
 * editor's hit-testing. Text is laid out with Android's [StaticLayout] in reference units, then drawn
 * into a bitmap at the pixel scale it is shown at, so it is sharp at the export resolution. Layouts are
 * cached by [TextSpec] (content, style and wrap width): a style change is a different key, so it is laid
 * out again. Thread-safe.
 */
class TextRenderer(val fonts: FontRegistry) {
    private val blocks = object : LruCache<TextSpec, TextBlock>(MAX_BLOCKS) {}
    /** How many layouts were made (cache misses); for tests. */
    @Volatile var layoutsMade = 0
        private set

    /** The laid-out [spec]; throws [FontUnavailable] if its font can't be used. */
    @Synchronized
    fun block(spec: TextSpec): TextBlock {
        blocks.get(spec)?.let { return it }
        val s = spec.style
        val font = fonts.choose(s.fontId, s.bold)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            typeface = font.typeface
            textSize = s.size.toFloat()
            letterSpacing = s.letterSpacing.toFloat()
            isFakeBoldText = font.syntheticBold
            textSkewX = if (s.italic) -0.22f else 0f
            hinting = Paint.HINTING_OFF
            isUnderlineText = s.underline
        }
        val text = s.textCase.apply(spec.text)
        val desired = ceil(StaticLayout.getDesiredWidth(text, paint)).toInt()
        val width = max(1, min(desired, spec.wrapWidth))
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(when (s.align) { TextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL; TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER; TextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE })
            .setLineSpacing(0f, s.lineSpacing.toFloat())
            .setIncludePad(true)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
        val size = s.size.toFloat()
        val pad = if (s.box) (s.boxPadding * size).toFloat() else 0f
        val stroke = (s.strokeWidth * size).toFloat() / 2
        val shadow = if (s.shadow) (s.shadowBlur * size + max(abs(s.shadowDx()), abs(s.shadowDy()))).toFloat() else 0f
        // The glow: its blur radius plus the spread before blurring.
        val glow = if (s.glow && s.glowSize > 0 && s.glowIntensity > 0) (s.glowSize * size * (1 + TextBlock.GLOW_SPREAD)).toFloat() else 0f
        val margin = ceil(stroke + max(shadow, glow)).toFloat() + 2f
        val block = TextBlock(layout, paint, spec, layout.width + 2 * pad + 2 * margin, layout.height + 2 * pad + 2 * margin, margin, pad)
        layoutsMade++
        blocks.put(spec, block)
        return block
    }

    /** A bitmap of [spec] at about [scale] pixels per reference unit (see [rasterScale]). The caller recycles it. */
    @Synchronized
    fun render(spec: TextSpec, scale: Float): Bitmap = block(spec).draw(scale)

    companion object {
        private const val MAX_BLOCKS = 128
        /** Largest bitmap side; keeps a huge zoom from running out of memory (the texture is then stretched). */
        const val MAX_SIDE = 4096

        /**
         * The scale text is rasterised at for a wanted [scale]: rounded up to the next quarter power of two,
         * so a pinch doesn't redraw every frame, and never smaller than shown (sharp text), within [MAX_SIDE].
         */
        fun rasterScale(scale: Float, width: Float, height: Float): Float {
            val q = 2.0.pow(ceil(log2(max(scale, 1e-3f).toDouble()) * 4) / 4).toFloat()
            val limit = MAX_SIDE / max(width, height)
            return min(q, limit)
        }

        /** Lines wrap at 90% of the canvas width (in reference units of that canvas). */
        fun wrapWidth(canvasWidth: Int, canvasHeight: Int): Int =
            (0.9 * canvasWidth * TextStyle.REFERENCE_SHORT_SIDE / min(canvasWidth, canvasHeight)).toInt()

        /** Canvas pixels per reference unit. */
        fun canvasScale(canvasWidth: Int, canvasHeight: Int): Double = min(canvasWidth, canvasHeight).toDouble() / TextStyle.REFERENCE_SHORT_SIDE

        @Volatile private var shared: TextRenderer? = null

        /** The app's one renderer, with the bundled fonts and the imported-fonts folder `files/fonts`. */
        fun get(context: Context): TextRenderer = shared ?: synchronized(this) {
            shared ?: TextRenderer(FontRegistry(context.applicationContext.assets, File(context.applicationContext.filesDir, "fonts"))).also { shared = it }
        }
    }
}
