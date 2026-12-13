package com.vedit.engine.render.text

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.text.BundledFonts
import com.vedit.core.model.text.TextDirection
import com.vedit.core.model.text.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** TXT-15: the 150 bundled fonts, weights, strikethrough, direction, gradient text, and imported-font management. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FontLibraryRenderTest {
    private lateinit var context: Context
    private lateinit var dir: File

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dir = File(context.filesDir, "fonts-lib-test").apply { deleteRecursively(); mkdirs() }
    }

    private fun renderer() = TextRenderer(FontRegistry(context.assets, dir))
    private val wrap = TextRenderer.wrapWidth(1080, 1920)

    @Test fun everyBundledFontFileAndLicenceIsInTheAssets() {
        val files = context.assets.list(FontRegistry.ASSET_DIR)!!.toSet()
        for (f in BundledFonts.ALL) {
            assertTrue("${f.name}: ${f.regular}", f.regular in files)
            f.bold?.let { assertTrue("${f.name}: $it", it in files) }
            assertTrue("${f.name}: ${f.licenceFile}", f.licenceFile in files)
        }
    }

    @Test fun everyBundledFontLaysOutInItsOwnShapes() {
        val r = renderer()
        val pictures = HashMap<Int, MutableList<String>>()
        for (f in BundledFonts.ALL) {
            val spec = TextSpec("Quick Fox 123", TextStyle(fontId = f.id, size = 80.0), wrap)
            assertTrue("${f.name} has a width", r.block(spec).width > 0f)
            val bmp = r.render(spec, 1f)
            val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
            pictures.getOrPut(31 * px.contentHashCode() + bmp.width) { mutableListOf() } += f.name
            bmp.recycle()
        }
        // Every font draws its own picture: none is a renamed copy of another, none fell back to a system font.
        val same = pictures.values.filter { it.size > 1 }
        assertTrue("fonts drawing the same picture: $same", same.isEmpty())
    }

    @Test fun aVariableFontGetsHeavierWithWeightAndAStaticOneUsesItsBoldFile() {
        val r = renderer()
        fun ink(style: TextStyle): Int {
            val bmp = r.render(TextSpec("Weight", style, wrap), 1f)
            var n = 0
            val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
            for (p in px) if ((p ushr 24) > 128) n++
            bmp.recycle()
            return n
        }
        val thin = ink(TextStyle(fontId = "montserrat", weight = 100))
        val regular = ink(TextStyle(fontId = "montserrat", weight = 400))
        val black = ink(TextStyle(fontId = "montserrat", weight = 900))
        assertTrue("thin $thin < regular $regular < black $black", thin < regular && regular < black)
        val choice = r.fonts.choose("poppins", bold = true)
        assertFalse("Poppins has a bold file", choice.syntheticBold)
        assertTrue("Anton has no bold face", r.fonts.choose("anton", bold = true).syntheticBold)
    }

    @Test fun strikethroughGradientAndDirectionChangeThePictureButNotTheSize() {
        val r = renderer()
        val base = TextStyle(size = 80.0, color = 0xFFFFFFFF)
        fun pic(s: TextStyle, text: String = "Gradient"): Bitmap = r.render(TextSpec(text, s, wrap), 1f)
        val plain = pic(base)
        val struck = pic(base.copy(strikethrough = true))
        val grad = pic(base.copy(gradient = true, gradientColors = listOf(0xFFFF0000, 0xFF0000FF)))
        assertEquals(plain.width, struck.width); assertEquals(plain.height, struck.height)
        assertFalse(plain.sameAs(struck))
        assertFalse(plain.sameAs(grad))
        // The gradient runs left (red) to right (blue) across the letters.
        fun avg(b: Bitmap, x0: Int, x1: Int): Pair<Double, Double> {
            var red = 0.0; var blue = 0.0; var n = 0
            for (x in x0 until x1) for (y in 0 until b.height) {
                val p = b.getPixel(x, y)
                if ((p ushr 24) > 200) { red += (p shr 16) and 0xFF; blue += p and 0xFF; n++ }
            }
            return red / maxOf(1, n) to blue / maxOf(1, n)
        }
        val (lr, lb) = avg(grad, 0, grad.width / 4)
        val (rr, rb) = avg(grad, grad.width * 3 / 4, grad.width)
        assertTrue("left is red ($lr, $lb), right is blue ($rr, $rb)", lr > lb && rb > rr)
        // Right to left with Left alignment still sits on the left: same box, different order of the words.
        val ltr = r.block(TextSpec("one two", base.copy(direction = TextDirection.LTR), wrap))
        val rtl = r.block(TextSpec("one two", base.copy(direction = TextDirection.RTL), wrap))
        assertEquals(ltr.width, rtl.width, 0.5f)
    }

    @Test fun importsAreCheckedForDuplicatesAndCanBeRenamedAndDeleted() {
        val reg = FontRegistry(context.assets, dir)
        val first = context.assets.open("fonts/Anton-Regular.ttf").use { reg.import(it, "MyAnton.ttf") }
        assertFalse(first.duplicate)
        val again = context.assets.open("fonts/Anton-Regular.ttf").use { reg.import(it, "Other name.ttf") }
        assertTrue(again.duplicate)
        assertEquals(first.font.id, again.font.id)
        assertEquals(1, reg.imported().size)
        val bytes = reg.fileOf(first.font.id)!!.readBytes()
        assertTrue(reg.rename(first.font.id, "  Poster  "))
        assertEquals("Poster", reg.imported().single().name)
        assertTrue("renaming never touches the font file", bytes.contentEquals(reg.fileOf(first.font.id)!!.readBytes()))
        assertFalse(reg.rename(first.font.id, "   "))
        assertTrue(reg.delete(first.font.id))
        assertNull(reg.fileOf(first.font.id))
        assertTrue(reg.imported().isEmpty())
        assertFalse("a bundled font can't be deleted", reg.delete("lato"))
    }
}
