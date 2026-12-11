package com.vedit.engine.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.color.ColorDefs
import com.vedit.core.model.color.ColorGrade
import com.vedit.core.model.color.ColorKeys
import com.vedit.core.model.color.ColorMath
import com.vedit.core.model.color.CubeLut
import com.vedit.core.model.color.CurveChannel
import com.vedit.core.model.color.HueBand
import com.vedit.core.model.color.ToneCurve
import com.vedit.core.model.color.Wheel
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.ColorEdits
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.EffectEdits
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.plan.EffectMemory
import com.vedit.engine.render.text.TextRenderer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.pow

/**
 * M5 Part C acceptance (COL-08, VID-11) on a device or emulator: what `Compositor.renderFrame` draws with a full grade (basic and
 * tone sliders, HSL, wheels, curves and a LUT) matches the CPU reference `ColorMath` on 24 colour patches; a chroma key shows the
 * layer below through the key colour only; and an export with a keyframed grade and a LUT matches renderFrame (YUV 4:2:0 PSNR
 * ≥ 30 dB).
 */
@RunWith(AndroidJUnit4::class)
class ColorRenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "colour-test").apply { deleteRecursively(); mkdirs() }
    private val lutDir = File(dir, "luts").apply { mkdirs() }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun Timeline.applied(r: EditResult): Timeline = (r as? EditResult.Applied)?.timeline ?: error("refused: ${(r as EditResult.Rejected).reason}")

    private val patches: List<Int> = listOf(
        0xFF000000, 0xFF202020, 0xFF606060, 0xFFA0A0A0, 0xFFE0E0E0, 0xFFFFFFFF,
        0xFFD9A080, 0xFFC08060, 0xFF8A5A40, 0xFFE03030, 0xFF30C040, 0xFF3050E0,
        0xFFF0E040, 0xFF30D0D0, 0xFFD040D0, 0xFFF08020, 0xFF80F020, 0xFF2080F0,
        0xFF00FF00, 0xFF0000FF, 0xFF406020, 0xFF204060, 0xFF603020, 0xFF90B0D0,
    ).map { it.toInt() }

    /** A 6×4 grid of solid patches. */
    private fun patchPicture(w: Int, h: Int, id: String = "bg", colours: List<Int> = patches): Map<String, MediaItem> {
        val file = File(dir, "$id-$w.png")
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint()
        colours.forEachIndexed { i, col -> p.color = col; c.drawRect(w * (i % 6) / 6f, h * (i / 6) / 4f, w * (i % 6 + 1) / 6f, h * (i / 6 + 1) / 4f, p) }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val item = MediaItem(id, Uri.fromFile(file).toString(), file.name, MediaType.IMAGE,
            MediaMetadata(container = "PNG", durationUs = null, width = w, height = h, sizeBytes = file.length()), Fingerprint(file.length(), null, "$id-a", "$id-b"), 0)
        return mapOf(id to item)
    }

    /** A warm, slightly crushed 17-point LUT written into the library as `warm.cube`. */
    private fun warmLut(): CubeLut {
        val n = 17
        val text = buildString {
            append("TITLE \"Warm test\"\nLUT_3D_SIZE $n\n")
            for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
                val rr = (r / (n - 1.0)).pow(0.85); val gg = g / (n - 1.0); val bb = 0.9 * (b / (n - 1.0)).pow(1.1)
                append("%.6f %.6f %.6f\n".format(java.util.Locale.ROOT, rr, gg, bb))
            }
        }
        File(lutDir, "warm.cube").writeText(text)
        return CubeLut.parse(text)
    }

    private val grade: Map<String, Double> = mapOf(
        ColorKeys.EXPOSURE to 20.0, ColorKeys.BRIGHTNESS to 15.0, ColorKeys.CONTRAST to 25.0, ColorKeys.SATURATION to 20.0,
        ColorKeys.TEMPERATURE to 30.0, ColorKeys.TINT to -10.0, ColorKeys.HIGHLIGHTS to -30.0, ColorKeys.SHADOWS to 25.0,
        ColorKeys.WHITES to 10.0, ColorKeys.BLACKS to -10.0,
        ColorKeys.sat(HueBand.GREEN) to -40.0, ColorKeys.hue(HueBand.GREEN) to 30.0, ColorKeys.light(HueBand.RED) to 30.0,
        ColorKeys.wheelX(Wheel.LIFT) to -20.0, ColorKeys.wheelY(Wheel.LIFT) to 10.0, ColorKeys.wheelLuma(Wheel.LIFT) to 5.0,
        ColorKeys.wheelLuma(Wheel.GAMMA) to 10.0, ColorKeys.wheelX(Wheel.GAIN) to 15.0, ColorKeys.wheelLuma(Wheel.GAIN) to -5.0,
        ColorKeys.curveY(CurveChannel.RED, 2) to 60.0, ColorKeys.curveX(CurveChannel.MASTER, 1) to 25.0, ColorKeys.curveY(CurveChannel.MASTER, 1) to 20.0,
        ColorKeys.LUT_AMOUNT to 70.0,
    )

    private fun background(lengthUs: Long, id: String = "bg") = Timeline(listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("c-$id", id, ClipKind.IMAGE, 0, lengthUs)))), nextId = 10)

    private fun graded(t0: Timeline, fm: FrameMath, values: Map<String, Double>): Pair<Timeline, String> {
        val r = EffectEdits.add(t0, fm, 0, ColorDefs.ADJUST_ID) as EditResult.Applied
        val id = r.selection!!.single()
        var t = r.timeline.applied(EffectEdits.setValuesAt(r.timeline, fm, id, 0, values))
        t = t.applied(ColorEdits.setLut(t, id, "warm"))
        return t to id
    }

    @Test fun renderFrameMatchesTheCpuReferenceOnEveryPatch() {
        val changed = comparePatches("full grade", grade)
        assertTrue("the grade changes most patches ($changed)", changed >= 18)
    }

    /** The LUT alone and the sliders alone, so a mismatch points at one part of the shader. */
    @Test fun eachPartOfTheGradeMatchesTheCpuReference() {
        val failures = ArrayList<String>()
        fun part(label: String, values: Map<String, Double>) { try { comparePatches(label, values) } catch (e: AssertionError) { failures += e.message.orEmpty() } }
        part("LUT only", mapOf(ColorKeys.LUT_AMOUNT to 100.0))
        part("HSL only", grade.filterKeys { it.startsWith("hsl.") })
        part("wheels only", grade.filterKeys { it.startsWith("lift.") || it.startsWith("gamma.") || it.startsWith("gain.") })
        part("curves only", grade.filterKeys { it.startsWith("curve.") })
        part("sliders only", grade.filterKeys { !it.startsWith("hsl.") && !it.startsWith("lift.") && !it.startsWith("gamma.") && !it.startsWith("gain.") && !it.startsWith("curve.") && it != ColorKeys.LUT_AMOUNT })
        part("no LUT", grade + (ColorKeys.LUT_AMOUNT to 0.0))
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** Grades the patch picture with [values] (and the warm LUT), compares every patch with ColorMath, logs each and returns how many changed visibly. */
    private fun comparePatches(label: String, values: Map<String, Double>): Int {
        val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 360, FrameRate.FPS_30)
        val fm = FrameMath(settings.frameRate)
        val (w, h) = settings.resolution.width to settings.resolution.height
        val media = patchPicture(w, h)
        val lut = warmLut()
        val base = background(1_000_000)
        val (t, _) = graded(base, fm, values)
        // The grade's input is what renderFrame draws without it (the photo as decoded and drawn), so only the grade is judged.
        val plain = ParityHarness.render(context, media, settings.resolution, base, listOf(fm.timeOf(3)), lutDir).single()
        val frame = ParityHarness.render(context, media, settings.resolution, t, listOf(fm.timeOf(3)), lutDir).single()
        val g = ColorGrade.of(ColorDefs.ADJUST.defaults + values)
        val tables = g.curves.map { ToneCurve.table(it) }
        var worst = 0.0
        var changed = 0
        val failures = ArrayList<String>()
        fun rgb(px: Int) = doubleArrayOf(((px shr 16) and 0xFF) / 255.0, ((px shr 8) and 0xFF) / 255.0, (px and 0xFF) / 255.0)
        patches.forEachIndexed { i, col ->
            val x = (w * (i % 6 + 0.5) / 6).toInt(); val y = (h * (i / 6 + 0.5) / 4).toInt()
            val src = rgb(plain.getPixel(x, y))
            val drawn = (0..2).maxOf { abs(src[it] - rgb(col)[it]) } * 255
            val want = ColorMath.apply(src, g, tables, lut)
            val got = rgb(frame.getPixel(x, y))
            val err = (0..2).maxOf { abs(want[it] - got[it]) } * 255
            if ((0..2).any { abs(want[it] - src[it]) * 255 > 8 }) changed++
            worst = maxOf(worst, err)
            val line = "$label, patch $i #%06X (drawn %.2f/255 from the file): CPU %s, GPU %s, error %.2f/255".format(col and 0xFFFFFF, drawn, want.joinToString { "%.3f".format(it) }, got.joinToString { "%.3f".format(it) }, err)
            Log.i(TAG, line)
            if (err > MAX_ERROR) failures += line
        }
        Log.i(TAG, "$label vs ColorMath: worst %.2f/255 over ${patches.size} patches; $changed changed visibly".format(worst))
        assertTrue("$label: GPU differs from ColorMath by more than $MAX_ERROR/255:\n" + failures.joinToString("\n"), failures.isEmpty())
        return changed
    }

    @Test fun aChromaKeyShowsTheLayerBelowThroughTheKeyColourOnly() {
        val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 360, FrameRate.FPS_30)
        val fm = FrameMath(settings.frameRate)
        val (w, h) = settings.resolution.width to settings.resolution.height
        val below = patchPicture(w, h, "below", List(24) { 0xFFE02020.toInt() })
        // Green screen with a skin-coloured and a blue patch on it.
        val fg = patchPicture(w, h, "fg", List(24) { i -> when (i) { 7 -> 0xFFD9A080.toInt(); 10 -> 0xFF3050E0.toInt(); else -> 0xFF10E020.toInt() } })
        var t = Timeline(listOf(
            Track("o", TrackKind.VIDEO, "Video 2", listOf(Clip("c-fg", "fg", ClipKind.IMAGE, 0, 1_000_000))),
            Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("c-below", "below", ClipKind.IMAGE, 0, 1_000_000))),
        ), nextId = 10)
        t = t.applied(ColorEdits.openOnClip(t, "c-fg", ColorDefs.CHROMA_ID))
        val frame = ParityHarness.render(context, below + fg, settings.resolution, t, listOf(fm.timeOf(3))).single()
        fun at(i: Int) = frame.getPixel((w * (i % 6 + 0.5) / 6).toInt(), (h * (i / 6 + 0.5) / 4).toInt()) and 0xFFFFFF
        Log.i(TAG, "Chroma key: green → #%06X, skin → #%06X, blue → #%06X".format(at(0), at(7), at(10)))
        for (i in listOf(0, 5, 18, 23)) assertClose("green patch $i shows the red layer below", 0xE02020, at(i))
        assertClose("skin stays", 0xD9A080, at(7))
        assertClose("blue stays", 0x3050E0, at(10))
    }

    @Test fun anExportWithAKeyframedGradeAndALutMatchesRenderFrame() {
        val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
        val fm = FrameMath(settings.frameRate)
        val media = patchPicture(1280, 720)
        warmLut()
        var (t, id) = graded(background(fm.timeOf(30)), fm, grade)
        // Exposure keyframed from −50 at the start to +50 at the last frame (KF-05 for colour).
        val clip = t.clip(id)!!
        t = t.applied(KeyframeEdits.add(t, fm, id, clip.startUs))
        t = t.applied(EffectEdits.setValuesAt(t, fm, id, clip.startUs, mapOf(ColorKeys.EXPOSURE to -50.0)))
        t = t.applied(EffectEdits.setValuesAt(t, fm, id, clip.endUs - fm.timeOf(1), mapOf(ColorKeys.EXPOSURE to 50.0)))
        val out = File(dir, "colour.mp4")
        export(settings, t, media, out)
        val times = listOf(fm.timeOf(2), fm.timeOf(15), fm.timeOf(28))
        val expected = ParityHarness.render(context, media, settings.resolution, t, times, lutDir)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnrYuv420(expected[i], got)
                val rgb = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "Colour export PSNR at $time µs: %.2f dB (YUV 4:2:0), %.2f dB (RGB)".format(psnr, rgb))
                assertTrue("colour at $time µs: PSNR $psnr dB (YUV 4:2:0), $rgb dB (RGB)", psnr >= 30.0)
            }
        }
        val move = ParityHarness.psnr(expected[0], expected[2])
        Log.i(TAG, "Keyframed exposure −50 → +50: %.2f dB between start and end".format(move))
        assertTrue("keyframed exposure changes the picture ($move dB)", move < 30.0)
    }

    private fun assertClose(what: String, want: Int, got: Int) {
        val d = intArrayOf(16, 8, 0).maxOf { abs(((want shr it) and 0xFF) - ((got shr it) and 0xFF)) }
        assertTrue("$what: want #%06X, got #%06X".format(want, got), d <= 6)
    }

    private fun export(settings: ProjectSettings, t: Timeline, media: Map<String, MediaItem>, out: File) {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> error(d.reason)
        }
        val job = ExportJob("p", "Colour", t, settings, RenderProject(media, settings.resolution, emptyMap(), lutDir), AudioSnapshot(t, media, emptySet()), plan, encoder,
            DecodeBudget.FALLBACK, effectMemoryBytes = EffectMemory.measure(context))
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
        assertTrue("export written", out.length() > 0)
        assertEquals(true, out.isFile)
    }

    private companion object {
        const val TAG = "ColorRenderTest"
        /** 8-bit textures, byte curve tables and a half-float LUT: a few levels of 255 at most. */
        const val MAX_ERROR = 4.0
    }
}
