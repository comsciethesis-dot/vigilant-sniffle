package com.vedit.engine.render.text

import android.graphics.Bitmap
import android.graphics.Canvas
import android.icu.text.BreakIterator
import android.text.Layout
import com.vedit.core.model.text.anim.Box
import com.vedit.core.model.text.anim.PieceUnit
import com.vedit.core.model.text.anim.TextPieces
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Cuts a laid-out text into animation pieces (M3 Part D): grapheme clusters from ICU's character break
 * iterator, so an emoji (with skin tone or ZWJ joins) or a letter with combining marks is one piece, placed
 * where Android's text layout put it. Line breaks themselves are not pieces.
 */
internal object TextPieceLayout {
    /** Room around each piece for motion blur, on top of the block margin (outline, shadow, glow). */
    const val BLUR_ROOM_EM = 0.35

    fun glyphs(block: TextBlock): List<TextPieces.Companion.Glyph> {
        val layout = block.layout
        val text = layout.text
        val left = block.textLeft.toDouble()
        val out = ArrayList<TextPieces.Companion.Glyph>()
        val it = BreakIterator.getCharacterInstance()
        it.setText(text.toString())
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            val s = start
            val e = end
            start = end
            end = it.next()
            val chunk = text.subSequence(s, e).toString()
            if (chunk.all { c -> c == '\n' || c == '\r' }) continue
            val line = layout.getLineForOffset(s)
            val h = layout.getPrimaryHorizontal(s).toDouble()
            val w = Layout.getDesiredWidth(text, s, e, block.paint).toDouble()
            val x = if (layout.isRtlCharAt(s)) h - w else h
            val top = layout.getLineTop(line).toDouble()
            val bottom = layout.getLineBottom(line).toDouble()
            val blank = chunk.codePoints().allMatch { cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp) }
            out += TextPieces.Companion.Glyph(s, e, Box(left + x, left + top, max(w, 0.0), bottom - top), line, blank)
        }
        return out
    }

    /** [block] cut at [unit]; the canvas size in reference units is given for presets that leave the screen. */
    fun pieces(block: TextBlock, unit: PieceUnit, canvasW: Double, canvasH: Double): TextPieces {
        val em = block.spec.style.size
        return TextPieces.build(
            unit, glyphs(block), Box(0.0, 0.0, block.width.toDouble(), block.height.toDouble()), em,
            block.marginRef + BLUR_ROOM_EM * em, canvasW, canvasH,
        )
    }
}

/** A piece's place in an atlas, in texels: left, top, width and height. */
internal class AtlasSlot(val x: Int, val y: Int, val w: Int, val h: Int)

/**
 * The pieces of a text rasterised into two atlases at [scale] texels per reference unit: [back] holds the
 * glow, shadow and outline of each piece (null if the style has none) and [front] the letters and underline,
 * in the same [slots] (null for a piece with nothing to draw, such as a space without underline).
 */
internal class PieceAtlas(val back: Bitmap?, val front: Bitmap, val slots: List<AtlasSlot?>, val scale: Float) {
    val width: Int get() = front.width
    val height: Int get() = front.height

    fun recycle() { back?.recycle(); front.recycle() }

    companion object {
        private const val GAP = 2
        /** Below this many texels per reference unit the letters are unreadable; give up instead. */
        private const val MIN_SCALE = 1e-3f

        /**
         * Rasterises [pieces] of [block]. Rows are packed left to right within [maxSide]; if they don't fit,
         * the scale is lowered until they do.
         */
        fun build(block: TextBlock, pieces: TextPieces, scale: Float, maxSide: Int): PieceAtlas {
            val underline = block.spec.style.underline
            val drawn = pieces.pieces.map { !it.blank || underline }
            // Every drawn piece takes at least 1 texel plus gaps, so a side this small can never fit.
            require(maxSide > 4 * GAP) { "Atlas side $maxSide is too small" }
            var k = scale
            while (k > MIN_SCALE) {
                val packed = pack(pieces, drawn, k, maxSide)
                if (packed != null) return draw(block, pieces, packed.first, packed.second, k)
                k *= 0.8f
            }
            error("${pieces.pieces.size} text pieces don't fit a $maxSide-texel atlas")
        }

        private fun pack(pieces: TextPieces, drawn: List<Boolean>, k: Float, maxSide: Int): Pair<List<AtlasSlot?>, IntArray>? {
            val slots = ArrayList<AtlasSlot?>()
            var x = GAP; var y = GAP; var rowH = 0; var widest = 1
            for ((i, p) in pieces.pieces.withIndex()) {
                if (!drawn[i]) { slots += null; continue }
                val w = max(1, ceil(p.cell.w * k).toInt())
                val h = max(1, ceil(p.cell.h * k).toInt())
                if (w + 2 * GAP > maxSide) return null
                if (x + w + GAP > maxSide) { x = GAP; y += rowH + GAP; rowH = 0 }
                slots += AtlasSlot(x, y, w, h)
                x += w + GAP
                rowH = max(rowH, h)
                widest = max(widest, x)
            }
            val height = y + rowH + GAP
            if (height > maxSide) return null
            return slots to intArrayOf(min(maxSide, widest), max(1, height))
        }

        private fun draw(block: TextBlock, pieces: TextPieces, slots: List<AtlasSlot?>, size: IntArray, k: Float): PieceAtlas {
            val front = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888)
            val back = if (block.hasBack) Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888) else null
            val fc = Canvas(front)
            val bc = back?.let { Canvas(it) }
            for ((i, p) in pieces.pieces.withIndex()) {
                val slot = slots[i] ?: continue
                block.only(p.start, p.end) {
                    fun into(c: Canvas, part: (Canvas) -> Unit) {
                        c.save()
                        c.clipRect(slot.x, slot.y, slot.x + slot.w, slot.y + slot.h)
                        c.translate(slot.x.toFloat(), slot.y.toFloat())
                        c.scale(k, k)
                        c.translate(-p.cell.x.toFloat(), -p.cell.y.toFloat())
                        part(c)
                        c.restore()
                    }
                    into(fc) { block.drawFront(it) }
                    if (bc != null) into(bc) { block.drawBack(it) }
                }
            }
            return PieceAtlas(back, front, slots, k)
        }
    }
}
