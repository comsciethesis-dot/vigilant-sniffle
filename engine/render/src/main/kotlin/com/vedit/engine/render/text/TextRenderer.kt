package com.vedit.engine.render.text

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.util.LruCache
import com.vedit.core.model.text.TextAlign
import com.vedit.core.model.text.TextDirection
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.text.anim.PieceUnit
import com.vedit.core.model.text.anim.TextPieces
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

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
        drawBox(c)
        drawBack(c)
        drawFront(c)
        return bmp
    }

    /** The text before animation, as a [Spannable] whose [HideSpan]s pick the characters drawn (see [only]). */
    internal val spannable: Spannable get() = layout.text as Spannable

    /** Left and top of the text inside the block (margin plus box padding), in reference units. */
    internal val textLeft: Float get() = margin + pad
    internal val marginRef: Float get() = margin

    /** The box in block coordinates (reference units), or null when the style has none. */
    internal val boxRect: RectF? get() = if (spec.style.box) RectF(margin, margin, margin + layout.width + 2 * pad, margin + layout.height + 2 * pad) else null

    /** The box's corner radius in reference units. */
    internal val boxRadius: Float get() = (spec.style.boxRadius * spec.style.size).toFloat()

    /** True if the style draws anything behind the letters (glow, shadow or outline). */
    internal val hasBack: Boolean get() {
        val s = spec.style
        return (s.glow && s.glowSize > 0 && s.glowIntensity > 0) || s.shadow || s.strokeWidth > 0
    }

    /**
     * Runs [draw] with only characters [start]..[end] visible (M3 Part D): the others are laid out as before
     * but drawn fully transparent, so a piece keeps its exact place, shaping and kerning.
     */
    internal fun only(start: Int, end: Int, draw: () -> Unit) {
        val text = spannable
        val before = HideSpan()
        val after = HideSpan()
        if (start > 0) text.setSpan(before, 0, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (end < text.length) text.setSpan(after, end, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        try { draw() } finally {
            text.removeSpan(before)
            text.removeSpan(after)
        }
    }

    /** The box, on a canvas in block reference units. */
    internal fun drawBox(c: Canvas) {
        val s = spec.style
        val r = boxRect ?: return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(s.boxColor, s.boxOpacity) }
        c.drawRoundRect(r, boxRadius, boxRadius, p)
    }

    /** Glow, shadow and outline, bottom to top, on a canvas in block reference units. */
    internal fun drawBack(c: Canvas) {
        val s = spec.style
        val size = s.size.toFloat()
        c.save()
        c.translate(textLeft, textLeft)
        val stroke = (s.strokeWidth * size).toFloat()
        paint.isUnderlineText = s.underline
        paint.isStrikeThruText = s.strikethrough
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
        c.restore()
    }

    /**
     * The letters themselves (and their underline and strikethrough), on a canvas in block reference units: in the
     * text colour, or the gradient across the text's own box (TXT-15), so preview, export and animated pieces share it.
     */
    internal fun drawFront(c: Canvas) {
        val s = spec.style
        c.save()
        c.translate(textLeft, textLeft)
        paint.isUnderlineText = s.underline
        paint.isStrikeThruText = s.strikethrough
        paint.style = Paint.Style.FILL
        if (s.gradient && s.gradientColors.size >= 2) {
            paint.color = withAlpha(0xFFFFFFFF, s.textOpacity)
            paint.shader = gradient(s, layout.width.toFloat(), layout.height.toFloat())
        } else {
            paint.color = withAlpha(s.color, s.textOpacity)
        }
        try { layout.draw(c) } finally { paint.shader = null }
        c.restore()
    }

    internal companion object {
        /** How far the glow spreads before it is blurred, as a share of its radius. */
        const val GLOW_SPREAD = 0.5f
        /** BlurMaskFilter needs a radius above 0. */
        const val MIN_BLUR = 0.01f
    }

    /** A linear gradient through the centre of a [w]×[h] box at the style's angle, reaching its corners. */
    private fun gradient(s: TextStyle, w: Float, h: Float): LinearGradient {
        val a = Math.toRadians(s.gradientAngle)
        val dx = cos(a).toFloat()
        val dy = sin(a).toFloat()
        val half = (abs(w * dx) + abs(h * dy)) / 2f
        val cx = w / 2f
        val cy = h / 2f
        val colours = IntArray(s.gradientColors.size) { s.gradientColors[it].toInt() }
        return LinearGradient(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half, colours, null, Shader.TileMode.CLAMP)
    }

    private fun withAlpha(argb: Long, opacity: Double): Int {
        val a = (((argb ushr 24) and 0xFF) * opacity.coerceIn(0.0, 1.0)).toInt()
        return (a shl 24) or (argb and 0xFFFFFF).toInt()
    }
}

/** Draws the characters it covers fully transparent (they keep their place in the layout). */
internal class HideSpan : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) { tp.alpha = 0 }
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
        val font = fonts.choose(s.fontId, s.bold, s.weight)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            typeface = font.typeface
            textSize = s.size.toFloat()
            letterSpacing = s.letterSpacing.toFloat()
            isFakeBoldText = font.syntheticBold
            textSkewX = if (s.italic) -0.22f else 0f
            hinting = Paint.HINTING_OFF
            isUnderlineText = s.underline
            isStrikeThruText = s.strikethrough
        }
        // Always a Spannable, so animated pieces can hide the other characters without a new layout.
        val text = SpannableString(s.textCase.apply(spec.text))
        val desired = ceil(StaticLayout.getDesiredWidth(text, paint)).toInt()
        val width = max(1, min(desired, spec.wrapWidth))
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(alignmentOf(s))
            .setTextDirection(when (s.direction) { TextDirection.AUTO -> TextDirectionHeuristics.FIRSTSTRONG_LTR; TextDirection.LTR -> TextDirectionHeuristics.LTR; TextDirection.RTL -> TextDirectionHeuristics.RTL })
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

    /** Left and Right mean the screen's left and right in every direction (with right to left, "normal" is the right). */
    private fun alignmentOf(s: TextStyle): Layout.Alignment {
        val rtl = s.direction == TextDirection.RTL
        return when (s.align) {
            TextAlign.LEFT -> if (rtl) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
            TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextAlign.RIGHT -> if (rtl) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE
        }
    }

    private data class PieceKey(val spec: TextSpec, val unit: PieceUnit, val canvasW: Double, val canvasH: Double)
    private val pieceCache = object : LruCache<PieceKey, TextPieces>(MAX_BLOCKS) {}

    /**
     * [spec] cut into animation pieces of [unit] (M3 Part D), on a canvas [canvasW]×[canvasH] reference units.
     * Throws [FontUnavailable] if its font can't be used.
     */
    @Synchronized
    fun pieces(spec: TextSpec, unit: PieceUnit, canvasW: Double, canvasH: Double): TextPieces {
        val key = PieceKey(spec, unit, canvasW, canvasH)
        pieceCache.get(key)?.let { return it }
        return TextPieceLayout.pieces(block(spec), unit, canvasW, canvasH).also { pieceCache.put(key, it) }
    }

    /** [pieces] of [spec] rasterised into atlases at about [scale] texels per reference unit; the caller recycles them. */
    @Synchronized
    internal fun atlas(spec: TextSpec, pieces: TextPieces, scale: Float, maxSide: Int = MAX_SIDE): PieceAtlas =
        PieceAtlas.build(block(spec), pieces, scale, maxSide)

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

        /** The canvas in reference units (short side [TextStyle.REFERENCE_SHORT_SIDE]). */
        fun canvasInReference(canvasWidth: Int, canvasHeight: Int): Pair<Double, Double> {
            val k = canvasScale(canvasWidth, canvasHeight)
            return canvasWidth / k to canvasHeight / k
        }

        /** Canvas pixels per reference unit. */
        fun canvasScale(canvasWidth: Int, canvasHeight: Int): Double = min(canvasWidth, canvasHeight).toDouble() / TextStyle.REFERENCE_SHORT_SIDE

        @Volatile private var shared: TextRenderer? = null

        /** The app's one renderer, with the bundled fonts and the imported-fonts folder `files/fonts`. */
        fun get(context: Context): TextRenderer = shared ?: synchronized(this) {
            shared ?: TextRenderer(FontRegistry(context.applicationContext.assets, File(context.applicationContext.filesDir, "fonts"))).also { shared = it }
        }
    }
}
