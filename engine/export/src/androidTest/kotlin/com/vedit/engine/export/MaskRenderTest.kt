package com.vedit.engine.export

import android.content.Context
import android.graphics.Bitmap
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
import com.vedit.core.model.PackedAlpha
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.VisualEdits
import com.vedit.core.model.visual.ClipMask
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.MaskMath
import com.vedit.core.model.visual.MaskShape
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.text.TextRenderer
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Milestone 8 Part A on a device or emulator: shape masks (VID-12) drawn by the layer shaders match [MaskMath], a masked
 * overlay exports what the preview draws, and a packed-alpha video (AI-06) shows its picture only where its alpha is.
 */
@RunWith(AndroidJUnit4::class)
class MaskRenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "mask-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)

    @After fun tearDown() { dir.deleteRecursively() }

    private fun item(id: String, file: File, type: MediaType, durationUs: Long?, w: Int, h: Int, packed: PackedAlpha? = null) = MediaItem(
        id, Uri.fromFile(file).toString(), file.name, type,
        MediaMetadata(container = file.extension.uppercase(), durationUs = durationUs, width = w, height = h, sizeBytes = file.length(), packedAlpha = packed),
        Fingerprint(file.length(), durationUs, "a", "b"), 0,
    )

    private fun solid(file: File, rgb: Int) {
        val bmp = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).apply { eraseColor(rgb or (0xFF shl 24)) }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    /** White over black, each mask: the grey level at a grid of points is the CPU coverage, within 4 of 255. */
    @Test fun maskShadersMatchTheCpuReference() {
        val white = File(dir, "white.png").also { solid(it, 0xFFFFFF) }
        val black = File(dir, "black.png").also { solid(it, 0x000000) }
        val media = listOf(item("w", white, MediaType.IMAGE, null, 64, 36), item("k", black, MediaType.IMAGE, null, 64, 36)).associateBy { it.id }
        val w = settings.resolution.width
        val h = settings.resolution.height
        val masks = listOf(
            ClipMask(MaskShape.CIRCLE, width = 0.5, height = 0.7, feather = 0.1, x = 0.1),
            ClipMask(MaskShape.RECTANGLE, width = 0.8, height = 0.5, rotation = 30.0, roundness = 0.5, feather = 0.05, invert = true),
            ClipMask(MaskShape.LINEAR, rotation = 45.0, feather = 0.2, y = 0.1),
            ClipMask(MaskShape.MIRROR, height = 0.3, rotation = -20.0, feather = 0.0),
        )
        val failures = mutableListOf<String>()
        for (mask in masks) {
            val t = Timeline(listOf(
                Track("top", TrackKind.VIDEO, "Video 2", listOf(Clip("w", "w", ClipKind.IMAGE, 0, 1_000_000, visual = ClipVisual(mask = mask)))),
                Track("bottom", TrackKind.VIDEO, "Video 1", listOf(Clip("k", "k", ClipKind.IMAGE, 0, 1_000_000))),
            ))
            val frame = ParityHarness.render(context, media, settings.resolution, t, listOf(0L)).single()
            var worst = 0
            for (gy in 0 until 9) for (gx in 0 until 16) {
                val x = (gx + 0.5) * w / 16
                val y = (gy + 0.5) * h / 9
                val px = x.toInt()
                val py = y.toInt()
                val want = (255 * MaskMath.coverage(mask, (px + 0.5) / w, (py + 0.5) / h, w.toDouble(), h.toDouble())).roundToInt()
                val got = (frame.getPixel(px, py) shr 8) and 0xFF
                val d = abs(got - want)
                worst = maxOf(worst, d)
                if (d > 4) failures += "${mask.shape} at ($px, $py): GPU $got, CPU $want"
            }
            Log.i(TAG, "Mask ${mask.shape}: worst difference $worst of 255")
        }
        assertTrue(failures.take(20).joinToString("\n"), failures.isEmpty())
    }

    /** A masked, turned overlay video exports what the preview draws (PSNR ≥ 30 dB at three times). */
    @Test fun maskedOverlayExportsWhatThePreviewDraws() {
        val base = File(dir, "base.mp4").also { ExportFixtures.h264Mp4(it, 640, 360, 30, 60, seed = 0) }
        val over = File(dir, "over.mp4").also { ExportFixtures.h264Mp4(it, 480, 480, 30, 60, seed = 1) }
        val media = listOf(item("v1", base, MediaType.VIDEO, 2_000_000, 640, 360), item("v2", over, MediaType.VIDEO, 2_000_000, 480, 480)).associateBy { it.id }
        var t = Timeline(listOf(Track("t1", TrackKind.VIDEO, "Video 1", listOf(Clip("c1", "v1", ClipKind.VIDEO, 0, 2_000_000, 0, 2_000_000)))))
        val added = ClipPlacement.addOverlay(t, fm, MediaSource("v2", MediaType.VIDEO, 2_000_000, false), 0) as EditResult.Applied
        t = added.timeline
        val overlayId = added.selection.orEmpty().single()
        t = (VisualEdits.setVisual(t, listOf(overlayId)) {
            it.copy(scale = 0.7, rotation = 15.0, x = 0.1, mask = ClipMask(MaskShape.CIRCLE, width = 0.8, height = 0.6, rotation = 20.0, feather = 0.15))
        } as EditResult.Applied).timeline
        val out = File(dir, "mask.mp4")
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        val job = ExportJob("p", "Mask", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
        val times = listOf(fm.timeOf(10), fm.timeOf(30), fm.timeOf(50))
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "Masked overlay PSNR at $time µs: %.2f dB".format(psnr))
                assertTrue("PSNR at $time µs is $psnr dB", psnr >= 30.0)
            }
        }
    }

    /**
     * AI-06: a packed-alpha video (red picture; alpha white on its left half, black on its right) over blue shows red
     * on the left and blue on the right, in both packings.
     */
    @Test fun packedAlphaVideoShowsItsPictureOnlyWhereItsAlphaIs() {
        val blue = File(dir, "blue.png").also { solid(it, 0x2040E0) }
        for (layout in PackedAlpha.entries) {
            // Picture 320 × 180 (landscape) packed below, or 180 × 320 (portrait) packed to the right.
            val (pw, ph) = if (layout == PackedAlpha.BELOW) 320 to 180 else 180 to 320
            val (cw, ch) = if (layout == PackedAlpha.BELOW) pw to ph * 2 else pw * 2 to ph
            val file = File(dir, "packed-$layout.mp4")
            ExportFixtures.yuvMp4(file, cw, ch, 30, 30) { p, x, y, _ ->
                val full = if (p == 0) 1 else 2
                val inMatte = if (layout == PackedAlpha.BELOW) y * full >= ph else x * full >= pw
                val mx = if (layout == PackedAlpha.RIGHT) x * full - pw else x * full
                when {
                    !inMatte -> when (p) { 0 -> 81; 1 -> 90; else -> 240 } // BT.601/709-ish red
                    p == 0 -> if (mx < pw / 2) 235 else 16
                    else -> 128
                }
            }
            val media = listOf(item("p", file, MediaType.VIDEO, 1_000_000, pw, ph, layout), item("b", blue, MediaType.IMAGE, null, 64, 36)).associateBy { it.id }
            val t = Timeline(listOf(
                Track("top", TrackKind.VIDEO, "Video 2", listOf(Clip("p", "p", ClipKind.VIDEO, 0, 1_000_000, 0, 1_000_000))),
                Track("bottom", TrackKind.VIDEO, "Video 1", listOf(Clip("b", "b", ClipKind.IMAGE, 0, 1_000_000))),
            ))
            val frame = ParityHarness.render(context, media, settings.resolution, t, listOf(fm.timeOf(5))).single()
            // The picture is fitted in the canvas, centred: sample a quarter in from each side of the picture's box.
            val boxW = if (layout == PackedAlpha.BELOW) settings.resolution.width.toDouble() else settings.resolution.height * pw.toDouble() / ph
            val cx = settings.resolution.width / 2.0
            val cy = settings.resolution.height / 2
            val left = frame.getPixel((cx - boxW / 4).toInt(), cy)
            val right = frame.getPixel((cx + boxW / 4).toInt(), cy)
            Log.i(TAG, "Packed $layout: left %06X, right %06X".format(left and 0xFFFFFF, right and 0xFFFFFF))
            val lr = (left shr 16) and 0xFF; val lb = left and 0xFF
            val rr = (right shr 16) and 0xFF; val rb = right and 0xFF
            assertTrue("$layout left should be the red picture: %06X".format(left and 0xFFFFFF), lr > 150 && lb < 100)
            assertTrue("$layout right should be the blue below: %06X".format(right and 0xFFFFFF), abs(rr - 0x20) <= 12 && abs(rb - 0xE0) <= 12)
        }
    }

    private companion object {
        const val TAG = "MaskRenderTest"
    }
}
