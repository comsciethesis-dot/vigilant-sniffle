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
import com.vedit.core.model.keyframe.BezierCurve
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.keyframe.KeyChannel
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.text.TextRenderer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * M3 Part C acceptance 4 on a device or emulator: an overlay photo and a text clip, each animating position,
 * scale, rotation and opacity with keyframes, export the same pictures Compositor.renderFrame draws
 * (PSNR ≥ 30 dB at 5 times: exactly on keyframes and between them), and the animation really moves.
 */
@RunWith(AndroidJUnit4::class)
class KeyframeParityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "keyframe-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)

    @After fun tearDown() { dir.deleteRecursively() }

    private fun Timeline.applied(r: EditResult): Timeline = (r as? EditResult.Applied)?.timeline ?: error("refused: ${(r as EditResult.Rejected).reason}")

    @Test fun animatedOverlayAndTextExportWhatRenderFrameDraws() {
        val media = image("bg", 1280, 720, gradient = true) + image("ov", 640, 360, gradient = false)
        var t = Timeline(listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("bg", "bg", ClipKind.IMAGE, 0, 2_000_000)))), nextId = 10)
        t = t.applied(ClipPlacement.addOverlay(t, fm, MediaSource("ov", MediaType.IMAGE, null, false), 0, 2_000_000))
        val ov = t.allClips().map { it.second }.single { it.mediaId == "ov" }.id
        val added = TextEdits.addText(t, fm, 0, "Keyframes", TextStyle(size = 110.0, bold = true, color = 0xFFFFFFFF, box = true, boxColor = 0xFF1E88E5)) as EditResult.Applied
        t = added.timeline
        val text = added.selection!!.single()
        t = t.applied(TextEdits.setTiming(t, fm, text, 0, 2_000_000))

        // The overlay: three keyframes (frames 0, 30, 59), easing in-out out of the first.
        t = t.applied(KeyframeEdits.add(t, fm, ov, 0))
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(ov), fm.timeOf(30)) { it.copy(x = 0.25, y = -0.2, scale = 0.8, scaleX = 1.3, rotation = 35.0, opacity = 0.6) })
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(ov), fm.timeOf(59)) { it.copy(x = -0.3, y = 0.15, scale = 1.1, scaleX = 1.0, rotation = -25.0, opacity = 0.9) })
        t = t.applied(KeyframeEdits.setEasing(t, ov, 0, Easing.EASE_IN_OUT))
        // The text fades in and grows (frames 0 → 40), moving and turning, with ease out.
        t = t.applied(KeyframeEdits.add(t, fm, text, 0))
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(text), 0) { it.copy(opacity = 0.0, scale = 0.5, y = 0.3) })
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(text), fm.timeOf(40)) { it.copy(opacity = 1.0, scale = 1.3, y = -0.1, x = 0.1, rotation = 15.0) })
        t = t.applied(KeyframeEdits.setEasing(t, text, 0, Easing.EASE_OUT))
        assertEquals(3, t.clip(ov)!!.keyframes.size)
        assertEquals(2, t.clip(text)!!.keyframes.size)

        val out = File(dir, "keyframes.mp4")
        export(t, media, out)
        // On keyframes (30, 40) and between them (15, 35, 50).
        val frames = listOf(15, 30, 35, 40, 50)
        val times = frames.map { fm.timeOf(it.toLong()) }
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "Keyframes PSNR at frame ${frames[i]} ($time µs): %.2f dB".format(psnr))
                assertTrue("PSNR at frame ${frames[i]} is $psnr dB", psnr >= 30.0)
            }
        }
        // The animation moves the picture: frames 15 and 50 differ clearly.
        val motion = ParityHarness.psnr(expected[0], expected[4])
        Log.i(TAG, "Frame 15 vs frame 50: %.2f dB".format(motion))
        assertTrue("the clips move ($motion dB)", motion < 30.0)
    }

    /**
     * M3 Part C2 acceptance 4: an overlay spinning from 0 to 720° (unbounded rotation, two full turns) with a
     * zoom change and Mirror on exports what renderFrame draws (PSNR ≥ 30 dB at 4 times, one of them between
     * the keyframes past 360°), and the spin really turns the picture.
     */
    @Test fun spinningMirroredOverlayExportsWhatRenderFrameDraws() {
        val media = image("bg", 1280, 720, gradient = true) + image("ov", 640, 360, gradient = false)
        var t = Timeline(listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("bg", "bg", ClipKind.IMAGE, 0, 2_000_000)))), nextId = 10)
        t = t.applied(ClipPlacement.addOverlay(t, fm, MediaSource("ov", MediaType.IMAGE, null, false), 0, 2_000_000))
        val ov = t.allClips().map { it.second }.single { it.mediaId == "ov" }.id
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(ov), 0) { it.copy(flipH = true) }) // Mirror (not animated)
        t = t.applied(KeyframeEdits.add(t, fm, ov, 0))
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(ov), fm.timeOf(50)) { it.copy(rotation = 720.0, scale = 0.9) })
        val kfs = t.clip(ov)!!.keyframes
        assertEquals(listOf(0.0, 720.0), kfs.map { it.values.rotation })
        assertTrue(t.clip(ov)!!.visual.flipH)

        val out = File(dir, "spin.mp4")
        export(t, media, out)
        // Frame 10 (144°), 25 (360°), 33 (475.2°: between the keyframes, past one turn), 50 (720°, on the keyframe).
        val frames = listOf(10, 25, 33, 50)
        val times = frames.map { fm.timeOf(it.toLong()) }
        assertEquals(475.2, t.clip(ov)!!.visualAt(times[2]).rotation, 0.01)
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "Spin PSNR at frame ${frames[i]} ($time µs, ${t.clip(ov)!!.visualAt(time).rotation}°): %.2f dB".format(psnr))
                assertTrue("PSNR at frame ${frames[i]} is $psnr dB", psnr >= 30.0)
            }
        }
        // 144° and 475.2° (= 115.2° on screen) are different pictures: the overlay really turns.
        val motion = ParityHarness.psnr(expected[0], expected[2])
        Log.i(TAG, "Frame 10 vs frame 33: %.2f dB".format(motion))
        assertTrue("the overlay turns ($motion dB)", motion < 30.0)
    }

    /**
     * Backlog item 2 (KF-09): an overlay that slides in with Overshoot (passing its end position and settling back) and
     * shrinks with a custom anticipation curve (y below 0) exports what renderFrame draws (PSNR ≥ 30 dB), including at the
     * frame of the furthest overshoot, and that frame really lies past the keyframe.
     */
    @Test fun overshootingCurvesExportWhatRenderFrameDraws() {
        val media = image("bg", 1280, 720, gradient = true) + image("ov", 640, 360, gradient = false)
        var t = Timeline(listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("bg", "bg", ClipKind.IMAGE, 0, 2_000_000)))), nextId = 10)
        t = t.applied(ClipPlacement.addOverlay(t, fm, MediaSource("ov", MediaType.IMAGE, null, false), 0, 2_000_000))
        val ov = t.allClips().map { it.second }.single { it.mediaId == "ov" }.id
        t = t.applied(KeyframeEdits.add(t, fm, ov, 0))
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(ov), 0) { it.copy(x = -0.3, scale = 0.9, opacity = 0.5) })
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(ov), fm.timeOf(40)) { it.copy(x = 0.2, scale = 0.6, opacity = 1.0) })
        t = t.applied(KeyframeEdits.setEasing(t, ov, 0, Easing.OVERSHOOT))
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(ov), fm.timeOf(59)) { it.copy(x = 0.2, scale = 1.0, opacity = 1.0) })
        t = t.applied(KeyframeEdits.setEasing(t, ov, fm.timeOf(40), Easing.CUSTOM, BezierCurve(0.4, -0.8, 0.6, 1.0)))
        val clip = t.clip(ov)!!
        val peak = (1L..39L).maxBy { clip.visualAt(fm.timeOf(it)).x }
        val dip = (41L..58L).minBy { clip.visualAt(fm.timeOf(it)).scale }
        assertTrue("x overshoots past 0.2 at frame $peak", clip.visualAt(fm.timeOf(peak)).x > 0.22)
        assertTrue("scale pulls back below 0.6 at frame $dip", clip.visualAt(fm.timeOf(dip)).scale < 0.58)
        assertTrue("opacity stays at most 1", (0L..59L).all { clip.visualAt(fm.timeOf(it)).opacity <= 1.0 })

        val out = File(dir, "overshoot.mp4")
        export(t, media, out)
        val frames = listOf(10L, peak, 40L, dip, 59L).distinct()
        val times = frames.map { fm.timeOf(it) }
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnr(expected[i], got)
                val v = clip.visualAt(time)
                Log.i(TAG, "Overshoot PSNR at frame ${frames[i]} ($time µs, x %.3f, scale %.3f): %.2f dB".format(v.x, v.scale, psnr))
                assertTrue("PSNR at frame ${frames[i]} is $psnr dB", psnr >= 30.0)
            }
        }
        // The overshoot is visible: the peak frame differs from the keyframe frame where x is back at 0.2.
        val seen = ParityHarness.psnr(expected[frames.indexOf(peak)], expected[frames.indexOf(40L)])
        Log.i(TAG, "Overshoot peak vs keyframe: %.2f dB".format(seen))
        assertTrue("the overshoot shows ($seen dB)", seen < 40.0)
    }

    /**
     * Backlog item 2 Part B (KF-11): position keyed at frames 0 and 40, rotation at frames 20 and 59 with its own
     * Overshoot, scale never keyed. Exports what renderFrame draws (PSNR ≥ 30 dB), and each property follows its own keys.
     */
    @Test fun perPropertyKeyframesExportWhatRenderFrameDraws() {
        val media = image("bg", 1280, 720, gradient = true) + image("ov", 640, 360, gradient = false)
        var t = Timeline(listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("bg", "bg", ClipKind.IMAGE, 0, 2_000_000)))), nextId = 10)
        t = t.applied(ClipPlacement.addOverlay(t, fm, MediaSource("ov", MediaType.IMAGE, null, false), 0, 2_000_000))
        val ov = t.allClips().map { it.second }.single { it.mediaId == "ov" }.id
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(ov), 0) { it.copy(x = -0.3, scale = 0.7) })
        t = t.applied(KeyframeEdits.toggleChannel(t, fm, ov, 0, KeyChannel.POSITION))
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(ov), fm.timeOf(40)) { it.copy(x = 0.3) })
        t = t.applied(KeyframeEdits.toggleChannel(t, fm, ov, fm.timeOf(20), KeyChannel.ROTATION))
        t = t.applied(KeyframeEdits.setVisualAt(t, fm, listOf(ov), fm.timeOf(59)) { it.copy(rotation = 60.0) })
        t = t.applied(KeyframeEdits.setEasing(t, ov, fm.timeOf(20), Easing.OVERSHOOT, channel = KeyChannel.ROTATION))
        val clip = t.clip(ov)!!
        assertEquals(listOf(setOf(KeyChannel.POSITION), setOf(KeyChannel.ROTATION), setOf(KeyChannel.POSITION), setOf(KeyChannel.ROTATION)), clip.keyframes.map { it.only })
        assertEquals(0.0, clip.visualAt(fm.timeOf(10)).rotation, 0.0)
        assertEquals(0.3, clip.visualAt(fm.timeOf(50)).x, 1e-9)
        assertTrue("rotation overshoots before frame 59", (21L..58L).any { clip.visualAt(fm.timeOf(it)).rotation > 60.0 })
        assertTrue("scale never moves", (0L..59L).all { clip.visualAt(fm.timeOf(it)).scale == 0.7 })

        val out = File(dir, "per-property.mp4")
        export(t, media, out)
        val frames = listOf(10L, 30L, 45L, 55L)
        val times = frames.map { fm.timeOf(it) }
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnr(expected[i], got)
                val v = clip.visualAt(time)
                Log.i(TAG, "Per-property PSNR at frame ${frames[i]} (x %.3f, rotation %.1f): %.2f dB".format(v.x, v.rotation, psnr))
                assertTrue("PSNR at frame ${frames[i]} is $psnr dB", psnr >= 30.0)
            }
        }
    }

    private fun image(id: String, w: Int, h: Int, gradient: Boolean): Map<String, MediaItem> {
        val file = File(dir, "$id.png")
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (gradient) {
            Canvas(bmp).drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF3060C0.toInt(), 0xFFE09040.toInt(), Shader.TileMode.CLAMP)
            })
        } else {
            bmp.eraseColor(0xFFD02020.toInt())
            Canvas(bmp).drawRect(0f, 0f, w / 2f, h / 2f, Paint().apply { color = 0xFF20D040.toInt() })
        }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val item = MediaItem(id, Uri.fromFile(file).toString(), file.name, MediaType.IMAGE,
            MediaMetadata(container = "PNG", durationUs = null, width = w, height = h, sizeBytes = file.length()), Fingerprint(file.length(), null, "$id-a", "$id-b"), 0)
        return mapOf(id to item)
    }

    private fun export(t: Timeline, media: Map<String, MediaItem>, out: File) {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        val job = ExportJob("p", "Keyframes", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
    }

    private companion object {
        const val TAG = "KeyframeParityTest"
    }
}
