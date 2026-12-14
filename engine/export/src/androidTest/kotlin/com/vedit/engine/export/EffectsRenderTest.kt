package com.vedit.engine.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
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
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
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
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * M5 Part A acceptance on a device or emulator: every one of the 63 effects renders through Compositor.renderFrame,
 * visibly changes a detailed test frame and differs from every other effect; 15 effects (one with Strength keyframed
 * 0 → 100) export what renderFrame draws (YUV 4:2:0 PSNR ≥ 30 dB at 3 times each); and a 4K export with 3 stacked effects
 * completes within the measured graphics memory budget.
 */
@RunWith(AndroidJUnit4::class)
class EffectsRenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "effects-test").apply { deleteRecursively(); mkdirs() }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun Timeline.applied(r: EditResult): Timeline = (r as? EditResult.Applied)?.timeline ?: error("refused: ${(r as EditResult.Rejected).reason}")

    private fun background(lengthUs: Long) = Timeline(listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("bg", "bg", ClipKind.IMAGE, 0, lengthUs)))), nextId = 10)

    /** [count] back-to-back clips of the same picture, so an effect added at each start ends with its clip. */
    private fun backgroundOf(count: Int, eachUs: Long) = Timeline(
        listOf(Track("v", TrackKind.VIDEO, "Video 1", List(count) { Clip("bg$it", "bg", ClipKind.IMAGE, eachUs * it, eachUs * (it + 1)) })),
        nextId = 100,
    )

    @Test fun allEffectsRenderChangeTheTestFrameAndDifferFromEachOther() {
        val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 360, FrameRate.FPS_30)
        val fm = FrameMath(settings.frameRate)
        val media = testFrame(960, 540)
        val base = background(2_000_000)
        // Twelve moments across the clip, so effects that come in bursts (Glitch) show at least once.
        val times = (0 until 12).map { fm.timeOf(fm.frameOf(40_000L + it * 160_000L)) }
        val plain = ParityHarness.render(context, media, settings.resolution, base, listOf(times[0])).single()
        val frames = HashMap<String, List<Bitmap>>()
        // Body effects (FX-15) need a person matte: BodyEffectsRenderTest.
        for (def in EffectRegistry.LIBRARY) {
            val t = base.applied(EffectEdits.add(base, fm, 0, def.id))
            val got = ParityHarness.render(context, media, settings.resolution, t, times)
            val change = got.minOf { ParityHarness.psnr(plain, it) }
            Log.i(TAG, "${def.id}: strongest change %.2f dB from the plain frame".format(change))
            assertTrue("${def.name} changes the test frame visibly (best $change dB)", change < VISIBLE_DB)
            // Pairs are compared at a quarter of the size: 1,326 pairs at full size would take too long.
            frames[def.id] = got.map { Bitmap.createScaledBitmap(it, 160, 90, true) }
        }
        val ids = EffectRegistry.LIBRARY.map { it.id }
        var closest = Triple("", "", 0.0)
        for (i in ids.indices) for (j in i + 1 until ids.size) {
            val a = frames.getValue(ids[i])
            val b = frames.getValue(ids[j])
            val diff = times.indices.minOf { ParityHarness.psnr(a[it], b[it]) }
            if (diff > closest.third) closest = Triple(ids[i], ids[j], diff)
            assertTrue("${ids[i]} and ${ids[j]} look different ($diff dB)", diff < DIFFERENT_DB)
        }
        Log.i(TAG, "Most alike pair: ${closest.first} and ${closest.second}, %.2f dB".format(closest.third))
    }

    @Test fun fifteenEffectsExportWhatRenderFrameDrawsIncludingKeyframedStrength() {
        // 720p: the smallest export size offered, so the export is the size renderFrame draws here.
        val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
        val fm = FrameMath(settings.frameRate)
        val media = testFrame(960, 540)
        val clipUs = fm.timeOf(18) // 0.6 s each
        // An effect lasts 3 s or until the end of the clip under the playhead, so 0.6 s clips keep all 15 on one track.
        var t = backgroundOf(PARITY.size, clipUs)
        val clips = ArrayList<Clip>()
        for ((i, id) in PARITY.withIndex()) {
            val r = EffectEdits.add(t, fm, clipUs * i, id) as EditResult.Applied
            t = r.timeline
            clips += t.clip(r.selection!!.single())!!
        }
        assertTrue("all on one effects track", clips.map { t.trackOf(it.id)!!.id }.toSet().size == 1)
        assertEquals("every group", com.vedit.core.model.effect.EffectGroup.LIBRARY.toSet(), PARITY.map { EffectRegistry.byId(it)!!.group }.toSet())
        // Vignette: Strength keyframed from 0 at its start to 100 at its last frame.
        val vig = clips[PARITY.indexOf("vignette")]
        t = t.applied(KeyframeEdits.add(t, fm, vig.id, vig.startUs))
        t = t.applied(EffectEdits.setValuesAt(t, fm, vig.id, vig.startUs, mapOf("strength" to 0.0)))
        val vigEnd = vig.endUs - fm.timeOf(1)
        t = t.applied(EffectEdits.setValuesAt(t, fm, vig.id, vigEnd, mapOf("strength" to 100.0)))
        assertEquals(listOf(0.0, 100.0), t.clip(vig.id)!!.keyframes.map { it.values.params.getValue("strength") })

        val out = File(dir, "effects.mp4")
        export(settings, t, media, out)
        val times = clips.flatMap { c -> listOf(c.startUs + fm.timeOf(2), c.startUs + fm.timeOf(9), c.endUs - fm.timeOf(2)) }
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                // Judged on what a 4:2:0 export can hold (see ParityHarness.psnrYuv420); RGB PSNR is logged beside it.
                val psnr = ParityHarness.psnrYuv420(expected[i], got)
                val rgb = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "${PARITY[i / 3]} PSNR at $time µs: %.2f dB (YUV 4:2:0), %.2f dB (RGB)".format(psnr, rgb))
                assertTrue("${PARITY[i / 3]} at $time µs: PSNR $psnr dB (YUV 4:2:0), $rgb dB (RGB)", psnr >= 30.0)
            }
        }
        // The keyframed Strength really changes the picture from the start of the clip to its end.
        val v = PARITY.indexOf("vignette") * 3
        val grow = ParityHarness.psnr(expected[v], expected[v + 2])
        Log.i(TAG, "Vignette strength 0 → 100: %.2f dB between start and end".format(grow))
        assertTrue("keyframed strength changes the picture ($grow dB)", grow < VISIBLE_DB)
    }

    /** FX-12: eight effects of the second set export what renderFrame draws (YUV 4:2:0 PSNR ≥ 30 dB at 3 times each). */
    @Test fun secondSetEffectsExportWhatRenderFrameDraws() {
        val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
        val fm = FrameMath(settings.frameRate)
        val media = testFrame(960, 540)
        val clipUs = fm.timeOf(18)
        val ids = listOf("duotone", "emboss", "letterbox", "double_vision", "posterize", "glass_tiles", "thermal", "fog")
        var t = backgroundOf(ids.size, clipUs)
        val clips = ArrayList<Clip>()
        for ((i, id) in ids.withIndex()) {
            val r = EffectEdits.add(t, fm, clipUs * i, id) as EditResult.Applied
            t = r.timeline
            clips += t.clip(r.selection!!.single())!!
        }
        val out = File(dir, "effects-2.mp4")
        export(settings, t, media, out)
        val times = clips.flatMap { c -> listOf(c.startUs + fm.timeOf(2), c.startUs + fm.timeOf(9), c.endUs - fm.timeOf(2)) }
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnrYuv420(expected[i], got)
                val rgb = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "${ids[i / 3]} PSNR at $time µs: %.2f dB (YUV 4:2:0), %.2f dB (RGB)".format(psnr, rgb))
                assertTrue("${ids[i / 3]} at $time µs: PSNR $psnr dB (YUV 4:2:0), $rgb dB (RGB)", psnr >= 30.0)
            }
        }
    }

    /**
     * FX-14: Style effects put on clips (Style › Video effects: an effect clip over each clip, on its layer only) export
     * what renderFrame draws (YUV 4:2:0 PSNR ≥ 30 dB at 3 times each), including the multi-pass ones.
     */
    @Test fun styleEffectsOnClipsExportWhatRenderFrameDraws() {
        val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
        val fm = FrameMath(settings.frameRate)
        val media = testFrame(960, 540)
        val clipUs = fm.timeOf(18)
        val ids = listOf("teal_orange", "comic", "watercolor", "pixel_drip", "hex_mosaic", "crt", "shockwave", "bokeh", "light_rays", "film_burn")
        var t = backgroundOf(ids.size, clipUs)
        val clips = ArrayList<Clip>()
        for ((i, id) in ids.withIndex()) {
            val r = EffectEdits.addOnClip(t, "bg$i", id) as EditResult.Applied
            t = r.timeline
            clips += t.clip(r.selection!!.single())!!
        }
        clips.forEachIndexed { i, c -> assertEquals(clipUs * i, c.startUs); assertEquals(clipUs * (i + 1), c.endUs) }
        val out = File(dir, "effects-style.mp4")
        export(settings, t, media, out)
        val times = clips.flatMap { c -> listOf(c.startUs + fm.timeOf(2), c.startUs + fm.timeOf(9), c.endUs - fm.timeOf(2)) }
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnrYuv420(expected[i], got)
                val rgb = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "Style ${ids[i / 3]} PSNR at $time µs: %.2f dB (YUV 4:2:0), %.2f dB (RGB)".format(psnr, rgb))
                assertTrue("${ids[i / 3]} at $time µs: PSNR $psnr dB (YUV 4:2:0), $rgb dB (RGB)", psnr >= 30.0)
            }
        }
    }

    @Test fun a4kExportWithThreeStackedEffectsCompletes() {
        val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 2160, FrameRate.FPS_30)
        val fm = FrameMath(settings.frameRate)
        val media = testFrame(1920, 1080)
        var t = background(2_000_000)
        for (id in listOf("lens_blur", "glitch", "snow")) t = t.applied(EffectEdits.add(t, fm, 0, id))
        assertEquals(3, t.tracks.count { it.kind == TrackKind.EFFECT })
        // The 4K frames themselves, through renderFrame with all three effects, whether or not an encoder can take them.
        val frames = ParityHarness.render(context, media, settings.resolution, t, listOf(fm.timeOf(5), fm.timeOf(40)))
        frames.forEach { assertEquals(3840, it.width); assertEquals(2160, it.height) }
        Log.i(TAG, "4K frames with three stacked effects rendered: ${frames.size}")
        frames.forEach { it.recycle() }
        val decision = EncoderSupport.choose(settings.resolution, settings.frameRate)
        if (decision !is EncoderDecision.Use) Log.i(TAG, "4K export skipped: ${(decision as? EncoderDecision.Refuse)?.reason}")
        assumeTrue("This device has no 4K H.264 encoder: ${(decision as? EncoderDecision.Refuse)?.reason}", decision is EncoderDecision.Use)
        val budget = EffectMemory.measure(context)
        Log.i(TAG, "4K export, effect memory budget ${budget / (1024 * 1024)} MB")
        val out = File(dir, "effects-4k.mp4")
        export(settings, t, media, out, budget)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            assertEquals("3840", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH))
            assertEquals("2160", r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT))
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            assertTrue("duration $ms ms", ms in 1_900..2_100)
        }
    }

    /** A detailed picture: a gradient, a checkerboard, colour bars, circles and fine lines. */
    private fun testFrame(w: Int, h: Int): Map<String, MediaItem> {
        val file = File(dir, "frame-$w.png")
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF2050B0.toInt(), 0xFFF0A040.toInt(), Shader.TileMode.CLAMP)
        })
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cell = w / 24f
        for (y in 0 until 6) for (x in 0 until 8) if ((x + y) % 2 == 0) {
            p.color = 0xFFF0F0F0.toInt(); c.drawRect(x * cell, h * 0.55f + y * cell, (x + 1) * cell, h * 0.55f + (y + 1) * cell, p)
        }
        val bars = intArrayOf(0xFFE03030.toInt(), 0xFF30C040.toInt(), 0xFF3050E0.toInt(), 0xFFF0E040.toInt(), 0xFF30D0D0.toInt(), 0xFFD040D0.toInt())
        bars.forEachIndexed { i, col -> p.color = col; c.drawRect(w * 0.4f + i * w * 0.08f, h * 0.08f, w * 0.4f + (i + 1) * w * 0.08f, h * 0.4f, p) }
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(w * 0.2f, h * 0.28f, h * 0.16f, p)
        p.color = 0xFF101010.toInt(); c.drawCircle(w * 0.78f, h * 0.72f, h * 0.14f, p)
        p.strokeWidth = 2f
        for (i in 0 until 30) { p.color = if (i % 2 == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt(); c.drawLine(w * 0.45f + i * 6f, h * 0.5f, w * 0.45f + i * 6f, h * 0.95f, p) }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val item = MediaItem("bg", Uri.fromFile(file).toString(), file.name, MediaType.IMAGE,
            MediaMetadata(container = "PNG", durationUs = null, width = w, height = h, sizeBytes = file.length()), Fingerprint(file.length(), null, "bg-a", "bg-b"), 0)
        return mapOf("bg" to item)
    }

    private fun export(settings: ProjectSettings, t: Timeline, media: Map<String, MediaItem>, out: File, memory: Long = EffectMemory.measure(context)) {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> error(d.reason)
        }
        val job = ExportJob("p", "Effects", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder,
            DecodeBudget.FALLBACK, effectMemoryBytes = memory)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
        assertTrue("export written", out.length() > 0)
    }

    private companion object {
        const val TAG = "EffectsRenderTest"
        /** At least one of the sampled frames differs from the plain frame by more than this (lower PSNR = more change). */
        const val VISIBLE_DB = 40.0
        /** Two effects differ by more than this on at least one sampled frame. */
        const val DIFFERENT_DB = 45.0
        /** Every group: Basic 3, Lens 3, Retro, Glitch 2, Motion, Distort 2, Split, Light, Party. */
        val PARITY = listOf(
            "blur", "vignette", "bloom", "lens_blur", "zoom_blur", "fisheye", "light_leaks", "rgb_split",
            "pixelate", "zoom_pulse", "swirl", "kaleidoscope", "split_4", "rainbow_light", "snow", "oil_paint",
        )
    }
}
