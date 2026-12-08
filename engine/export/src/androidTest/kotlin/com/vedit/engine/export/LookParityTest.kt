package com.vedit.engine.export

import com.vedit.engine.render.text.TextRenderer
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
import com.vedit.core.model.visual.BlendMath
import com.vedit.core.model.visual.BlendMode
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.CropRect
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.plan.DecodeBudget
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * M3 Part A on a device or emulator: an overlay with transform, crop and opacity exports the same picture
 * the preview draws (PSNR ≥ 30 dB), and each blend mode's shader matches the CPU reference [BlendMath].
 */
@RunWith(AndroidJUnit4::class)
class LookParityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "look-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)

    @After fun tearDown() { dir.deleteRecursively() }

    private fun item(id: String, file: File, type: MediaType, durationUs: Long?, w: Int, h: Int) = MediaItem(
        id, Uri.fromFile(file).toString(), file.name, type,
        MediaMetadata(container = file.extension.uppercase(), durationUs = durationUs, width = w, height = h, sizeBytes = file.length()),
        Fingerprint(file.length(), durationUs, "a", "b"), 0,
    )

    private fun Timeline.applied(r: EditResult): Timeline = (r as? EditResult.Applied)?.timeline ?: error("refused: ${(r as EditResult.Rejected).reason}")

    /** Acceptance 7: overlay at 50% scale, rotated, cropped, 60% opacity; export vs preview at 3 times. */
    @Test fun transformedOverlayExportsWhatThePreviewDraws() {
        val base = File(dir, "base.mp4").also { ExportFixtures.h264Mp4(it, 640, 360, 30, 60, seed = 0) }
        val over = File(dir, "over.mp4").also { ExportFixtures.h264Mp4(it, 480, 480, 30, 60, seed = 1) }
        val media = listOf(item("v1", base, MediaType.VIDEO, 2_000_000, 640, 360), item("v2", over, MediaType.VIDEO, 2_000_000, 480, 480)).associateBy { it.id }
        var t = Timeline(listOf(Track("t1", TrackKind.VIDEO, "Video 1", listOf(Clip("c1", "v1", ClipKind.VIDEO, 0, 2_000_000, 0, 2_000_000)))))
        val added = ClipPlacement.addOverlay(t, fm, MediaSource("v2", MediaType.VIDEO, 2_000_000, false), 0) as EditResult.Applied
        t = added.timeline
        val overlayId = added.selection.orEmpty().single()
        t = t.applied(VisualEdits.setVisual(t, listOf(overlayId)) {
            it.copy(scale = 0.5, rotation = 25.0, x = 0.12, y = -0.08, crop = CropRect(0.1, 0.05, 0.85, 0.9), opacity = 0.6)
        })
        Log.i(TAG, "Overlay look: ${t.clip(overlayId)!!.visual}")
        val out = File(dir, "look.mp4")
        export(t, media, out)
        val times = listOf(fm.timeOf(10), fm.timeOf(30), fm.timeOf(50))
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "Overlay PSNR at $time µs: %.2f dB".format(psnr))
                assertTrue("PSNR at $time µs is $psnr dB", psnr >= 30.0)
            }
        }
    }

    /** Acceptance 6: every blend mode, drawn by the GPU, against the CPU formulas, on solid colours at 100% and 50%. */
    @Test fun blendShadersMatchTheCpuReference() {
        val pairs = listOf(0x3C8CD2 to 0xD2783C, 0x808080 to 0x40C020, 0xF0E0D0 to 0x102030)
        val failures = mutableListOf<String>()
        for ((n, pair) in pairs.withIndex()) {
            val (backdrop, source) = pair
            val bFile = File(dir, "b$n.png").also { solid(it, backdrop) }
            val sFile = File(dir, "s$n.png").also { solid(it, source) }
            val media = listOf(item("b", bFile, MediaType.IMAGE, null, 64, 36), item("s", sFile, MediaType.IMAGE, null, 64, 36)).associateBy { it.id }
            for (mode in BlendMode.entries) for (opacity in listOf(1.0, 0.5)) {
                val t = Timeline(listOf(
                    Track("top", TrackKind.VIDEO, "Video 2", listOf(Clip("s", "s", ClipKind.IMAGE, 0, 1_000_000, visual = ClipVisual.DEFAULT.copy(blend = mode, opacity = opacity)))),
                    Track("bottom", TrackKind.VIDEO, "Video 1", listOf(Clip("b", "b", ClipKind.IMAGE, 0, 1_000_000))),
                ))
                val frame = ParityHarness.render(context, media, settings.resolution, t, listOf(0L)).single()
                val got = frame.getPixel(frame.width / 2, frame.height / 2) and 0xFFFFFF
                val want = BlendMath.composite(mode, backdrop, source, opacity)
                val worst = intArrayOf(16, 8, 0).maxOf { abs(((got shr it) and 0xFF) - ((want shr it) and 0xFF)) }
                Log.i(TAG, "Blend $mode at $opacity: %06X over %06X -> GPU %06X, CPU %06X".format(source, backdrop, got, want))
                if (worst > 3) failures += "$mode @$opacity: %06X over %06X gave %06X, expected %06X".format(source, backdrop, got, want)
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun solid(file: File, rgb: Int) {
        val bmp = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).apply { eraseColor(rgb or (0xFF shl 24)) }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    private fun export(t: Timeline, media: Map<String, MediaItem>, out: File) {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        val job = ExportJob("p", "Look", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
    }

    private companion object {
        const val TAG = "LookParityTest"
    }
}
