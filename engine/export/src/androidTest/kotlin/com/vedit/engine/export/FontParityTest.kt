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
import com.vedit.core.model.text.BundledFonts
import com.vedit.core.model.text.TextDirection
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.text.anim.TextAnimation
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.TextAnimEdits
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.VisualEdits
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.text.TextRenderer
import com.vedit.engine.render.text.TextSpec
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * TXT-15 on a device or emulator: three text layers in different bundled fonts, one a variable font at weight 800 with
 * a gradient and strikethrough, one right to left, one animated, export the same picture Compositor.renderFrame draws
 * (PSNR ≥ 30 dB at 3 times), at two resolutions and frame rates; and every one of the 150 fonts draws on the device.
 */
@RunWith(AndroidJUnit4::class)
class FontParityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "font-test").apply { deleteRecursively(); mkdirs() }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun Timeline.applied(r: EditResult): Timeline = (r as? EditResult.Applied)?.timeline ?: error("refused: ${(r as EditResult.Rejected).reason}")

    private fun background(): Map<String, MediaItem> {
        val file = File(dir, "bg.png")
        val bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawRect(0f, 0f, 1280f, 720f, Paint().apply { shader = LinearGradient(0f, 0f, 1280f, 720f, 0xFF204060.toInt(), 0xFF806040.toInt(), Shader.TileMode.CLAMP) })
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val item = MediaItem("bg", Uri.fromFile(file).toString(), file.name, MediaType.IMAGE,
            MediaMetadata(container = "PNG", durationUs = null, width = 1280, height = 720, sizeBytes = file.length()), Fingerprint(file.length(), null, "a", "b"), 0)
        return mapOf("bg" to item)
    }

    private fun timeline(fm: FrameMath): Timeline {
        var t = Timeline(listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("bg", "bg", ClipKind.IMAGE, 0, 2_000_000)))))
        fun add(text: String, style: TextStyle, y: Double, anim: TextAnimation? = null) {
            val added = TextEdits.addText(t, fm, 0, text, style) as EditResult.Applied
            t = added.timeline
            val id = added.selection!!.single()
            t = t.applied(TextEdits.setTiming(t, fm, id, 0, 2_000_000))
            t = t.applied(VisualEdits.setVisual(t, listOf(id)) { it.copy(y = y, rotation = if (anim == null) 0.0 else 8.0) })
            if (anim != null) t = t.applied(TextAnimEdits.setForClips(t, listOf(id)) { anim })
        }
        add("Montserrat 800", TextStyle(fontId = "montserrat", weight = 800, size = 100.0, strikethrough = true, gradient = true,
            gradientColors = listOf(0xFFFFEA00, 0xFFFF6D00, 0xFFD50000), gradientAngle = 30.0, strokeWidth = 0.05), -0.3)
        add("مرحبا Hello", TextStyle(fontId = "notosans", direction = TextDirection.RTL, size = 90.0, color = 0xFF00E5FF, shadow = true), 0.0)
        add("Great Vibes", TextStyle(fontId = "greatvibes", size = 110.0, color = 0xFFFFFFFF, glow = true), 0.3,
            TextAnimation(inId = "in.fade_in", inUs = 600_000, loopId = "loop.heartbeat"))
        return t
    }

    @Test fun fontsWeightsGradientAndDirectionExportWhatRenderFrameDrawsAtTwoSizes() {
        check(ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30), "fonts-720p30.mp4")
        check(ProjectSettings.of(AspectRatio.PORTRAIT_9_16, 720, FrameRate.FPS_25), "fonts-portrait25.mp4")
    }

    private fun check(settings: ProjectSettings, name: String) {
        val fm = FrameMath(settings.frameRate)
        val media = background()
        val t = timeline(fm)
        val out = File(dir, name)
        export(settings, t, media, out)
        val times = listOf(fm.timeOf(5), fm.timeOf(20), fm.timeOf(40))
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "$name: fonts PSNR at $time µs: %.2f dB".format(psnr))
                assertTrue("$name: PSNR at $time µs is $psnr dB", psnr >= 30.0)
            }
        }
        val plain = ParityHarness.render(context, media, settings.resolution, Timeline(listOf(t.tracks.last())), listOf(times[1])).single()
        assertTrue("text visible", ParityHarness.psnr(plain, expected[1]) < 30.0)
    }

    @Test fun everyBundledFontDrawsOnTheDevice() {
        val r = TextRenderer.get(context)
        val start = System.nanoTime()
        for (f in BundledFonts.ALL) {
            val bmp = r.render(TextSpec("Ag 12", TextStyle(fontId = f.id, size = 60.0), 2000), 1f)
            var ink = 0
            val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
            for (p in px) if ((p ushr 24) > 128) ink++
            bmp.recycle()
            assertTrue("${f.name} drew nothing", ink > 50)
        }
        Log.i(TAG, "150 fonts loaded and drawn in %.0f ms".format((System.nanoTime() - start) / 1e6))
    }

    private fun export(settings: ProjectSettings, t: Timeline, media: Map<String, MediaItem>, out: File) {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        val job = ExportJob("p", "Fonts", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
    }

    private companion object {
        const val TAG = "FontParityTest"
    }
}
