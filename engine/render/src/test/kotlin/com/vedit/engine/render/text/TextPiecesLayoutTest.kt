package com.vedit.engine.render.text

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.text.anim.AnimTab
import com.vedit.core.model.text.anim.PieceUnit
import com.vedit.core.model.text.anim.TextAnimPresets
import com.vedit.core.model.text.anim.TextAnimation
import com.vedit.core.model.text.anim.TextAnimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** TXT-07: text cut into grapheme pieces from the real layout, and drawn piece by piece. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextPiecesLayoutTest {
    private lateinit var renderer: TextRenderer
    private val wrap = TextRenderer.wrapWidth(1080, 1920)

    @Before fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dir = File(context.filesDir, "fonts-pieces").apply { deleteRecursively(); mkdirs() }
        renderer = TextRenderer(FontRegistry(context.assets, dir))
    }

    @Test fun letterByLetterKeepsTheEmojiWhole() {
        val text = "Mabuhay! 🎬"
        val spec = TextSpec(text, TextStyle(size = 96.0), wrap)
        val pieces = renderer.pieces(spec, PieceUnit.LETTER, 1080.0, 1920.0)
        val chunks = pieces.pieces.map { text.substring(it.start, it.end) }
        assertEquals(listOf("M", "a", "b", "u", "h", "a", "y", "!", " ", "🎬"), chunks)
        assertEquals(2, pieces.wordCount)
        assertEquals(listOf(8, 1), pieces.wordWeights)
        // Letters go left to right within the block.
        val xs = pieces.pieces.map { it.box.x }
        assertEquals(xs.sorted(), xs)
        assertTrue(pieces.pieces.all { it.box.right <= pieces.block.w + 1e-3 })
        // Joined emoji, flags and combining marks are one piece each too.
        val joined = "👨‍👩‍👧 🇵🇭 é"
        val jp = renderer.pieces(TextSpec(joined, TextStyle(size = 96.0), wrap), PieceUnit.LETTER, 1080.0, 1920.0)
        assertEquals(listOf("👨‍👩‍👧", " ", "🇵🇭", " ", "é"), jp.pieces.map { joined.substring(it.start, it.end) })
    }

    @Test fun wrappedLinesAndLineBreaksBecomeLinesNotPieces() {
        val spec = TextSpec("hello world\nsecond line", TextStyle(size = 96.0), wrap)
        val pieces = renderer.pieces(spec, PieceUnit.WORD, 1080.0, 1920.0)
        assertEquals(2, pieces.lineCount)
        assertEquals(listOf("hello ", "world", "second ", "line"), pieces.pieces.map { "hello world\nsecond line".substring(it.start, it.end) })
        assertEquals(listOf(0, 0, 1, 1), pieces.wordLines)
        assertTrue(pieces.lines[1].y > pieces.lines[0].y)
    }

    @Test fun theAtlasHoldsEachPieceAloneAndTheWholeTextMatchesThePlainDrawing() {
        val style = TextStyle(size = 96.0, strokeWidth = 0.08, shadow = true, box = true)
        val spec = TextSpec("AB", style, wrap)
        val pieces = renderer.pieces(spec, PieceUnit.LETTER, 1080.0, 1920.0)
        val atlas = renderer.atlas(spec, pieces, 1f)
        assertNotNull("outline and shadow go in the back atlas", atlas.back)
        val a = atlas.slots[0]!!
        val b = atlas.slots[1]!!
        assertTrue(ink(atlas.front, a) > 50)
        assertTrue(ink(atlas.front, b) > 50)
        // The A's cell overlaps where the B is, but only the A is drawn in it: its right edge has no ink.
        val block = renderer.block(spec)
        val bLeft = ((pieces.pieces[1].box.x + 0.15 * 96 - pieces.pieces[0].cell.x) * atlas.scale).toInt()
        if (bLeft < a.w) assertEquals(0, ink(atlas.front, AtlasSlot(a.x + bLeft, a.y, a.w - bLeft, a.h)))
        // Front and back of both letters together are the plain picture without the box.
        val plain = Bitmap.createBitmap(kotlin.math.ceil(block.width).toInt(), kotlin.math.ceil(block.height).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(plain).also { block.drawBack(it); block.drawFront(it) }
        val rebuilt = Bitmap.createBitmap(plain.width, plain.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(rebuilt)
        for (bmp in listOf(atlas.back!!, atlas.front)) for ((i, p) in pieces.pieces.withIndex()) {
            val s = atlas.slots[i] ?: continue
            c.drawBitmap(bmp, android.graphics.Rect(s.x, s.y, s.x + s.w, s.y + s.h), android.graphics.RectF(p.cell.x.toFloat(), p.cell.y.toFloat(), (p.cell.x + s.w).toFloat(), (p.cell.y + s.h).toFloat()), null)
        }
        assertTrue("pieces put together look like the text (${diff(plain, rebuilt)})", diff(plain, rebuilt) < 6.0)
        atlas.recycle()
    }

    @Test fun every148PresetEvaluatesOnARealLayoutAndBuildsItsAtlas() {
        val spec = TextSpec("Hello 🎬 world\nABC 123", TextStyle(size = 80.0, glow = true, underline = true), wrap)
        for (p in TextAnimPresets.ALL) {
            val anim = TextAnimation().with(p.tab, p.id)
            val unit = TextAnimator.unitFor(anim)!!
            val pieces = renderer.pieces(spec, unit, 1080.0, 1920.0)
            val mid = when (p.tab) { AnimTab.IN -> 200_000L; AnimTab.OUT -> 2_800_000L; else -> 1_300_000L }
            val frame = TextAnimator.evaluate(anim, pieces, mid, 3_000_000, seed = 7)
            assertEquals(p.name, pieces.pieces.size, frame.pieces.size)
            if (p.tab != AnimTab.LOOP) assertFalse("${p.name} moves at $mid", frame.normal)
        }
        for (unit in PieceUnit.entries) {
            val pieces = renderer.pieces(spec, unit, 1080.0, 1920.0)
            val atlas = renderer.atlas(spec, pieces, 0.5f)
            assertEquals(pieces.pieces.size, atlas.slots.size)
            assertTrue("$unit has ink", ink(atlas.front, AtlasSlot(0, 0, atlas.width, atlas.height)) > 100)
            atlas.recycle()
        }
    }

    private fun ink(bmp: Bitmap, s: AtlasSlot): Int {
        var n = 0
        for (y in s.y until minOf(bmp.height, s.y + s.h)) for (x in s.x until minOf(bmp.width, s.x + s.w)) if ((bmp.getPixel(x, y) ushr 24) > 40) n++
        return n
    }

    /** Mean absolute difference of the alpha channel. */
    private fun diff(a: Bitmap, b: Bitmap): Double {
        var sum = 0L
        for (y in 0 until a.height) for (x in 0 until a.width) sum += kotlin.math.abs((a.getPixel(x, y) ushr 24) - (b.getPixel(x, y) ushr 24))
        return sum.toDouble() / (a.width * a.height)
    }
}
