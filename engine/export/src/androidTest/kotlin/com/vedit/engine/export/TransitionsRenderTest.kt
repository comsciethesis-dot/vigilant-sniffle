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
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.transition.Transition
import com.vedit.core.model.transition.TransitionRegistry
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.plan.EffectMemory
import com.vedit.engine.render.text.TextRenderer
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * M5 Part B acceptance on a device or emulator: all 30 transitions draw through Compositor.renderFrame (the shader
 * compiles on a real GL ES driver), show the outgoing picture before the transition, the incoming one after it, and
 * something visibly different from both halfway through; and 6 transitions export what renderFrame draws (YUV 4:2:0
 * PSNR ≥ 30 dB at 3 moments each).
 */
@RunWith(AndroidJUnit4::class)
class TransitionsRenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "transitions-test").apply { deleteRecursively(); mkdirs() }

    @After fun tearDown() { dir.deleteRecursively() }

    /** Photo "a" 0–2 s, photo "b" 2–4 s on the main track, with [typeId] over the cut, 1 s, linear. */
    private fun timeline(typeId: String, cutUs: Long = 2_000_000, lengthUs: Long = 2_000_000, count: Int = 2, kinds: List<String> = listOf(typeId)): Timeline {
        val clips = List(count) { i -> Clip("c$i", if (i % 2 == 0) "a" else "b", ClipKind.IMAGE, lengthUs * i, lengthUs * (i + 1)) }
        val trs = (0 until count - 1).map { i ->
            val def = TransitionRegistry.byId(kinds[i % kinds.size])!!
            Transition("c$i", "c${i + 1}", def.id, 1_000_000, Easing.LINEAR, def.defaults)
        }
        check(cutUs == lengthUs)
        return Timeline(listOf(Track("v", TrackKind.VIDEO, "Video 1", clips, transitions = trs)), nextId = 100)
    }

    @Test fun allTransitionsGoFromTheFirstPictureToTheSecond() {
        val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 360, FrameRate.FPS_30)
        val media = pictures(640, 360)
        val plain = ParityHarness.render(context, media, settings.resolution, timeline("crossfade"), listOf(500_000L, 3_500_000L))
        for (def in TransitionRegistry.ALL) {
            val t = timeline(def.id)
            // Before (1.4 s), a third in, halfway, two thirds in, after (2.6 s).
            val got = ParityHarness.render(context, media, settings.resolution, t, listOf(1_400_000L, 1_833_333L, 2_000_000L, 2_166_666L, 2_600_000L))
            val before = ParityHarness.psnr(plain[0], got[0])
            val after = ParityHarness.psnr(plain[1], got[4])
            val fromA = got.subList(1, 4).minOf { ParityHarness.psnr(plain[0], it) }
            val fromB = got.subList(1, 4).minOf { ParityHarness.psnr(plain[1], it) }
            Log.i(TAG, "${def.id}: before %.1f dB, after %.1f dB, during %.2f dB from a, %.2f dB from b".format(before, after, fromA, fromB))
            assertTrue("${def.name}: the first picture before ($before dB)", before >= SAME_DB)
            assertTrue("${def.name}: the second picture after ($after dB)", after >= SAME_DB)
            assertTrue("${def.name} changes the picture during the transition ($fromA dB from a)", fromA < VISIBLE_DB)
            assertTrue("${def.name} isn't just the second picture during the transition ($fromB dB from b)", fromB < VISIBLE_DB)
        }
    }

    @Test fun sixTransitionsExportWhatRenderFrameDraws() = exportMatches(PARITY, "transitions.mp4")

    /** FX-13: five of the second set (a wipe pattern, a slide, block, warp and blur passes) export what renderFrame draws. */
    @Test fun secondSetTransitionsExportWhatRenderFrameDraws() = exportMatches(listOf("checkerboard", "squeeze", "pixelate", "swirl", "zoom_blur"), "transitions-2.mp4")

    private fun exportMatches(ids: List<String>, fileName: String) {
        val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
        val fm = FrameMath(settings.frameRate)
        val media = pictures(960, 540)
        val t = timeline(ids.first(), count = ids.size + 1, kinds = ids)
        val out = File(dir, fileName)
        export(settings, t, media, out)
        val times = ids.indices.flatMap { i ->
            val cut = 2_000_000L * (i + 1)
            listOf(cut - 300_000, cut, cut + 300_000).map { fm.timeOf(fm.frameOf(it)) }
        }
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

    /** Two clearly different detailed pictures: "a" warm with bars and circles, "b" cool with a grid and stripes. */
    private fun pictures(w: Int, h: Int): Map<String, MediaItem> {
        fun item(id: String, draw: (Canvas, Paint) -> Unit): MediaItem {
            val file = File(dir, "$id-$w.png")
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            draw(Canvas(bmp), Paint(Paint.ANTI_ALIAS_FLAG))
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return MediaItem(id, Uri.fromFile(file).toString(), file.name, MediaType.IMAGE,
                MediaMetadata(container = "PNG", durationUs = null, width = w, height = h, sizeBytes = file.length()), Fingerprint(file.length(), null, "$id-a", "$id-b"), 0)
        }
        val a = item("a") { c, p ->
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFFB04020.toInt(), 0xFFF0C040.toInt(), Shader.TileMode.CLAMP) })
            val bars = intArrayOf(0xFFE03030.toInt(), 0xFF30C040.toInt(), 0xFF3050E0.toInt(), 0xFFF0E040.toInt())
            bars.forEachIndexed { i, col -> p.color = col; c.drawRect(w * 0.5f + i * w * 0.1f, h * 0.1f, w * 0.5f + (i + 1) * w * 0.1f, h * 0.45f, p) }
            p.color = 0xFFFFFFFF.toInt(); c.drawCircle(w * 0.22f, h * 0.3f, h * 0.18f, p)
            p.color = 0xFF101010.toInt(); c.drawCircle(w * 0.7f, h * 0.75f, h * 0.15f, p)
        }
        val b = item("b") { c, p ->
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, h.toFloat(), w.toFloat(), 0f, 0xFF103080.toInt(), 0xFF40D0C0.toInt(), Shader.TileMode.CLAMP) })
            p.color = 0xFFF0F0F0.toInt()
            val cell = w / 16f
            for (y in 0 until 4) for (x in 0 until 6) if ((x + y) % 2 == 0) c.drawRect(x * cell, h * 0.15f + y * cell, (x + 1) * cell, h * 0.15f + (y + 1) * cell, p)
            p.color = 0xFFD040D0.toInt(); c.drawRect(w * 0.6f, h * 0.55f, w * 0.9f, h * 0.9f, p)
        }
        return mapOf("a" to a, "b" to b)
    }

    private fun export(settings: ProjectSettings, t: Timeline, media: Map<String, MediaItem>, out: File) {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> error(d.reason)
        }
        val job = ExportJob("p", "Transitions", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder,
            DecodeBudget.FALLBACK, effectMemoryBytes = EffectMemory.measure(context))
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
        assertTrue("export written", out.length() > 0)
    }

    private companion object {
        const val TAG = "TransitionsRenderTest"
        /** Before and after the transition the frame is the plain picture (only rounding differs). */
        const val SAME_DB = 45.0
        /** During the transition the frame differs from each plain picture by more than this. */
        const val VISIBLE_DB = 35.0
        val PARITY = listOf("crossfade", "wipe", "push", "circle", "spin", "blur")
    }
}
