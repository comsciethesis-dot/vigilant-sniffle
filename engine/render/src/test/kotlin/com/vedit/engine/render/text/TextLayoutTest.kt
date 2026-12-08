package com.vedit.engine.render.text

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.text.BundledFonts
import com.vedit.core.model.text.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** TXT-12 acceptance 4: layout is deterministic and the cache follows content and style. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextLayoutTest {
    private lateinit var context: Context
    private lateinit var dir: File

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dir = File(context.filesDir, "fonts-test").apply { deleteRecursively(); mkdirs() }
    }

    private fun renderer() = TextRenderer(FontRegistry(context.assets, dir))
    private val wrap = TextRenderer.wrapWidth(1080, 1920)
    private val long = "The quick brown fox jumps over the lazy dog, again and again, until the line has to wrap"

    @Test fun sameTextAndStyleGiveTheSameSizeAndLineBreaksEveryTime() {
        val spec = TextSpec(long, TextStyle(size = 90.0), wrap)
        val a = renderer().block(spec)
        val b = renderer().block(spec) // a fresh renderer: nothing shared but the inputs
        assertTrue("wraps to several lines", a.lineCount > 1)
        assertEquals(a.lineEnds, b.lineEnds)
        assertEquals(a.width, b.width, 0f)
        assertEquals(a.height, b.height, 0f)
        val r = renderer()
        val one: Bitmap = r.render(spec, 0.5f)
        val two: Bitmap = r.render(spec, 0.5f)
        assertEquals(one.width, two.width)
        assertEquals(one.height, two.height)
        assertTrue(one.sameAs(two))
    }

    @Test fun lineBreaksDoNotDependOnTheOutputScale() {
        val r = renderer()
        val spec = TextSpec(long, TextStyle(size = 80.0, letterSpacing = 0.05), wrap)
        val block = r.block(spec)
        val small = r.render(spec, 0.25f)
        val big = r.render(spec, 2f)
        // The same block drawn at 8x the scale is 8x the size (rounded up to whole pixels).
        assertEquals(kotlin.math.ceil(block.width * 2f).toInt(), big.width)
        assertEquals(kotlin.math.ceil(block.width * 0.25f).toInt(), small.width)
        assertEquals(1, r.layoutsMade)
    }

    @Test fun styleChangesMakeANewLayoutAndTheSameStyleIsCached() {
        val r = renderer()
        val base = TextSpec("Hello", TextStyle(), wrap)
        r.block(base); r.block(base)
        assertEquals(1, r.layoutsMade)
        r.block(base.copy(style = base.style.copy(color = 0xFFFF0000)))
        assertEquals(2, r.layoutsMade)
        val bigger = r.block(base.copy(style = base.style.copy(size = 144.0)))
        assertEquals(3, r.layoutsMade)
        assertTrue(bigger.width > r.block(base).width)
        val boxed = r.block(base.copy(style = base.style.copy(box = true)))
        assertTrue("the box adds padding", boxed.width > r.block(base).width)
        r.block(base.copy(text = "Hello!"))
        assertEquals(5, r.layoutsMade)
    }

    @Test fun everyBundledFontLoadsAndAnUnknownFontIsRefusedWithAReason() {
        val r = renderer()
        for (f in BundledFonts.ALL) {
            r.block(TextSpec("Abc", TextStyle(fontId = f.id), wrap))
            r.block(TextSpec("Abc", TextStyle(fontId = f.id, bold = true), wrap))
        }
        try {
            r.block(TextSpec("Abc", TextStyle(fontId = "u-0000000000000000"), wrap))
            fail("a missing imported font must be refused")
        } catch (e: FontUnavailable) {
            assertTrue(e.message!!, e.message!!.contains("Import the font file again"))
        }
    }

    @Test fun importCopiesAValidFontAndRefusesOtherFiles() {
        val reg = FontRegistry(context.assets, dir)
        val font = context.assets.open("fonts/Anton-Regular.ttf").use { reg.import(it, "Anton-Regular.ttf") }
        assertTrue(font.id.startsWith(BundledFonts.IMPORTED_PREFIX))
        assertEquals("Anton-Regular", font.name)
        assertEquals(font.name, reg.imported().single().name)
        assertNotEquals(null, reg.fileOf(font.id))
        renderer().block(TextSpec("Imported", TextStyle(fontId = font.id), wrap))
        try {
            reg.import("not a font at all".byteInputStream(), "notes.txt")
            fail("a text file must be refused")
        } catch (e: FontUnavailable) {
            assertTrue(e.message!!, e.message!!.contains("not a TrueType"))
        }
        assertEquals(1, reg.imported().size)
    }

    @Test fun emojiAreLaidOutThroughTheSystemFallback() {
        val r = renderer()
        val plain = r.block(TextSpec("Hi", TextStyle(), wrap))
        val emoji = r.block(TextSpec("Hi 😀🎉", TextStyle(), wrap))
        assertTrue("emoji take space", emoji.width > plain.width + 40)
    }

    @Test fun rasterScaleIsQuantisedNeverSmallerThanShownAndCapped() {
        val s = TextRenderer.rasterScale(0.9f, 500f, 100f)
        assertTrue(s >= 0.9f)
        assertEquals(s, TextRenderer.rasterScale(0.92f, 500f, 100f), 0f)
        assertEquals(TextRenderer.MAX_SIDE / 2000f, TextRenderer.rasterScale(8f, 2000f, 100f), 1e-6f)
    }
}
