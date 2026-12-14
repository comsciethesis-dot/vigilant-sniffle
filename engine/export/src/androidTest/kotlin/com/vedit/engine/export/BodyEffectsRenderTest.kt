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
import com.vedit.core.model.effect.EffectGroup
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.EffectEdits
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

/**
 * FX-15 on a real GL ES driver: a clip with a person matte (`bodyMatte`: a packed-alpha video whose alpha is the person)
 * draws its whole picture; body effects read the matte (Color Pop keeps the person in colour and greys the rest,
 * Background Colour replaces only the background); without a matte a body effect changes nothing; and every body effect
 * exports what renderFrame draws. The "person" is the left half of a red picture.
 */
@RunWith(AndroidJUnit4::class)
class BodyEffectsRenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "body-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)

    @After fun tearDown() { dir.deleteRecursively() }

    /** 320 × 180 red picture packed below its alpha: white (the person) on the left half, black on the right. */
    private fun packedMedia(seconds: Int = 1): Map<String, MediaItem> {
        val (pw, ph) = 320 to 180
        val file = File(dir, "person.mp4")
        ExportFixtures.yuvMp4(file, pw, ph * 2, 30, 30 * seconds) { p, x, y, _ ->
            val full = if (p == 0) 1 else 2
            when {
                y * full < ph -> when (p) { 0 -> 81; 1 -> 90; else -> 240 }
                p == 0 -> if (x * full < pw / 2) 235 else 16
                else -> 128
            }
        }
        val item = MediaItem(
            "p", Uri.fromFile(file).toString(), file.name, MediaType.VIDEO,
            MediaMetadata(container = "MP4", durationUs = seconds * 1_000_000L, width = pw, height = ph, sizeBytes = file.length(), packedAlpha = PackedAlpha.BELOW),
            Fingerprint(file.length(), seconds * 1_000_000L, "a", "b"), 0,
        )
        return mapOf("p" to item)
    }

    private fun timeline(bodyMatte: Boolean, untilUs: Long = 1_000_000) = Timeline(
        listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("c", "p", ClipKind.VIDEO, 0, untilUs, 0, untilUs, bodyMatte = bodyMatte)))),
        nextId = 100,
    )

    private fun withEffect(t: Timeline, id: String): Timeline = (EffectEdits.addOnClip(t, "c", id) as EditResult.Applied).timeline

    /** Pixels a quarter in from each side of the fitted picture (it fills the 16:9 canvas). */
    private fun sides(frame: Bitmap): Pair<Int, Int> {
        val w = frame.width
        val y = frame.height / 2
        return frame.getPixel(w / 4, y) to frame.getPixel(w * 3 / 4, y)
    }

    private fun r(c: Int) = (c shr 16) and 0xFF
    private fun g(c: Int) = (c shr 8) and 0xFF
    private fun b(c: Int) = c and 0xFF

    @Test fun aBodyMatteClipShowsItsWholePictureAndBodyEffectsReadTheMatte() {
        val media = packedMedia()
        val at = listOf(fm.timeOf(5))
        val plain = ParityHarness.render(context, media, settings.resolution, timeline(true), at).single()
        val (pl, pr) = sides(plain)
        Log.i(TAG, "Body matte clip: left %06X, right %06X".format(pl and 0xFFFFFF, pr and 0xFFFFFF))
        assertTrue("whole picture: both sides red", r(pl) > 150 && b(pl) < 100 && r(pr) > 150 && b(pr) < 100)

        val pop = ParityHarness.render(context, media, settings.resolution, withEffect(timeline(true), "color_pop"), at).single()
        val (cl, cr) = sides(pop)
        Log.i(TAG, "Color Pop: left %06X, right %06X".format(cl and 0xFFFFFF, cr and 0xFFFFFF))
        assertTrue("the person stays red", r(cl) > 150 && b(cl) < 100)
        assertTrue("the background turns grey", abs(r(cr) - g(cr)) <= 12 && abs(g(cr) - b(cr)) <= 12)

        val bg = ParityHarness.render(context, media, settings.resolution, withEffect(timeline(true), "background_colour"), at).single()
        val (bl, br) = sides(bg)
        Log.i(TAG, "Background Colour: left %06X, right %06X".format(bl and 0xFFFFFF, br and 0xFFFFFF))
        assertTrue("the person stays red", r(bl) > 150 && b(bl) < 100)
        assertTrue("the background is the colour #1E88E5", abs(r(br) - 0x1E) <= 14 && abs(g(br) - 0x88) <= 14 && abs(b(br) - 0xE5) <= 14)
    }

    /** Without a person matte a body effect is not drawn (the clip shows as it is) and the frame says why. */
    @Test fun withoutAMatteABodyEffectChangesNothing() {
        val red = File(dir, "red.mp4")
        ExportFixtures.yuvMp4(red, 320, 180, 30, 30) { p, _, _, _ -> when (p) { 0 -> 81; 1 -> 90; else -> 240 } }
        val media = mapOf("p" to MediaItem(
            "p", Uri.fromFile(red).toString(), red.name, MediaType.VIDEO,
            MediaMetadata(container = "MP4", durationUs = 1_000_000L, width = 320, height = 180, sizeBytes = red.length()),
            Fingerprint(red.length(), 1_000_000L, "a", "b"), 0,
        ))
        val at = listOf(fm.timeOf(5))
        val plain = ParityHarness.render(context, media, settings.resolution, timeline(false), at).single()
        val reasons = mutableListOf<String>()
        val fx = ParityHarness.render(context, media, settings.resolution, withEffect(timeline(false), "background_colour"), at, allowProblems = true) { _, report ->
            reasons += report.problems.map { it.reason }
        }.single()
        assertEquals(listOf("Body effects need the person found first: apply them from the video clip's Style › Body effects."), reasons)
        val psnr = ParityHarness.psnr(plain, fx)
        Log.i(TAG, "Body effect without a matte: %.2f dB from the plain frame".format(psnr))
        assertTrue("nothing drawn without a matte ($psnr dB)", psnr > 45.0)
    }

    /** Every body effect, one after another on a 6 s body-matte clip, exports what renderFrame draws (YUV PSNR ≥ 30 dB). */
    @Test fun everyBodyEffectExportsWhatRenderFrameDraws() {
        // The matte effects (FX-15); the pose effects (FX-16) have their own test.
        val body = EffectRegistry.inGroup(EffectGroup.BODY).filter { it.needsBody }
        assertEquals(12, body.size)
        val each = fm.timeOf(15)
        val media = packedMedia()
        // Twelve half-second body-matte clips of the same video, each with one body effect over it.
        var t = Timeline(
            listOf(Track("v", TrackKind.VIDEO, "Video 1", body.indices.map { i -> Clip("c$i", "p", ClipKind.VIDEO, each * i, each * (i + 1), 0, 1_000_000, bodyMatte = true) })),
            nextId = 100,
        )
        for ((i, def) in body.withIndex()) t = (EffectEdits.addOnClip(t, "c$i", def.id) as EditResult.Applied).timeline
        val out = File(dir, "body.mp4")
        export(t, media, out)
        val times = body.indices.map { i -> each * i + fm.timeOf(7) }
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnrYuv420(expected[i], got)
                Log.i(TAG, "${body[i].id} PSNR at $time µs: %.2f dB (YUV 4:2:0)".format(psnr))
                assertTrue("${body[i].id} at $time µs: PSNR $psnr dB", psnr >= 30.0)
            }
        }
    }

    private fun export(t: Timeline, media: Map<String, MediaItem>, out: File) {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> error(d.reason)
        }
        val job = ExportJob("p", "Body", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder,
            DecodeBudget.FALLBACK, effectMemoryBytes = EffectMemory.measure(context))
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
        assertTrue("export written", out.length() > 0)
    }

    private companion object {
        const val TAG = "BodyEffectsRenderTest"
    }
}
