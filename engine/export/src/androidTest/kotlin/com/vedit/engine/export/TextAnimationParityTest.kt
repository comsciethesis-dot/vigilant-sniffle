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
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.text.anim.AnimTab
import com.vedit.core.model.text.anim.TextAnimPresets
import com.vedit.core.model.text.anim.TextAnimation
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.LastingText
import com.vedit.core.model.timeline.TextAnimEdits
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.text.AnimTilePreviews
import com.vedit.engine.render.text.TextRenderer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * M3 Part D acceptance 4 on an emulator: 12 text animations covering every family (fade, wipe, slide, zoom,
 * flip with perspective, letter by letter, word by word, Donut, blur, shake, karaoke, and In + Loop + Out
 * together) export the same picture Compositor.renderFrame draws (PSNR ≥ 30 dB at 3 times each), and so do
 * seven TXT-13 presets covering its new effects; all 236
 * presets draw through renderFrame without errors and differ from the still text mid-animation; the GPU
 * tiles draw.
 */
@RunWith(AndroidJUnit4::class)
class TextAnimationParityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "anim-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)

    @After fun tearDown() { dir.deleteRecursively() }

    private fun Timeline.applied(r: EditResult): Timeline = (r as? EditResult.Applied)?.timeline ?: error("refused: ${(r as EditResult.Rejected).reason}")

    /** Twelve one-second texts, one after another, each with one family's animation. */
    private val cases: List<Pair<String, TextAnimation>> = listOf(
        "fade" to TextAnimation(inId = "in.fade_in", inUs = 600_000),
        "wipe" to TextAnimation(inId = "in.wipe_right", inUs = 600_000),
        "slide" to TextAnimation(outId = "out.slide_down_out", outUs = 600_000),
        "zoom" to TextAnimation(inId = "in.zoom_in", inUs = 600_000),
        "flip" to TextAnimation(inId = "in.flip_up", inUs = 800_000),
        "letters" to TextAnimation(inId = "in.letter_by_letter", inUs = 800_000),
        "words" to TextAnimation(captionId = "cap.word_by_word"),
        "donut" to TextAnimation(loopId = "loop.donut"),
        "blur" to TextAnimation(inId = "in.blur_in", inUs = 700_000),
        "shake" to TextAnimation(loopId = "loop.shake"),
        "karaoke" to TextAnimation(captionId = "cap.simple_karaoke", highlightColor = 0xFF00E5FF),
        "combined" to TextAnimation(inId = "in.bounce_in", inUs = 300_000, loopId = "loop.heartbeat", outId = "out.fade_out", outUs = 300_000),
    )

    /** One text per TXT-13 effect: glitch, pixels, RGB split, wave, tint, and a letter preset with tint. */
    private val fxCases: List<Pair<String, TextAnimation>> = listOf(
        "glitch" to TextAnimation(inId = "in.glitch_in", inUs = 800_000),
        "pixel" to TextAnimation(inId = "in.pixel_in", inUs = 800_000),
        "rgb" to TextAnimation(loopId = "loop.rgb_split"),
        "wavy" to TextAnimation(loopId = "loop.wavy"),
        "rainbow" to TextAnimation(loopId = "loop.rainbow"),
        "tv" to TextAnimation(outId = "out.tv_off", outUs = 800_000),
        "disco" to TextAnimation(loopId = "loop.disco"),
    )

    private fun background(): Map<String, MediaItem> {
        val file = File(dir, "bg.png")
        val bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawRect(0f, 0f, 1280f, 720f, Paint().apply { shader = LinearGradient(0f, 0f, 1280f, 720f, 0xFF3060C0.toInt(), 0xFFE09040.toInt(), Shader.TileMode.CLAMP) })
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val item = MediaItem("bg", Uri.fromFile(file).toString(), file.name, MediaType.IMAGE,
            MediaMetadata(container = "PNG", durationUs = null, width = 1280, height = 720, sizeBytes = file.length()), Fingerprint(file.length(), null, "a", "b"), 0)
        return mapOf("bg" to item)
    }

    private fun timeline(texts: List<Pair<String, TextAnimation?>>, seconds: Long): Timeline {
        val end = seconds * 1_000_000
        var t = Timeline(listOf(Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("bg", "bg", ClipKind.IMAGE, 0, end)))))
        val style = TextStyle(size = 120.0, bold = true, color = 0xFFFFFFFF, strokeWidth = 0.06, strokeColor = 0xFF000000, shadow = true)
        texts.forEachIndexed { i, (text, anim) ->
            val start = i * 1_000_000L
            val added = TextEdits.addText(t, fm, start, text, style) as EditResult.Applied
            t = added.timeline
            val id = added.selection!!.single()
            t = t.applied(TextEdits.setTiming(t, fm, id, start, start + 1_000_000))
            if (anim != null) t = t.applied(TextAnimEdits.setForClips(t, listOf(id)) { anim })
        }
        return t
    }

    @Test fun twelveFamiliesExportWhatRenderFrameDraws() = exportMatchesRenderFrame(cases, "anim.mp4")

    /** TXT-13: the new picture effects (glitch slices, pixels, RGB split, wave, tint) export what renderFrame draws. */
    @Test fun effectHeavyPresetsExportWhatRenderFrameDraws() = exportMatchesRenderFrame(fxCases, "anim-fx.mp4")

    private fun exportMatchesRenderFrame(cases: List<Pair<String, TextAnimation>>, fileName: String) {
        val media = background()
        val t = timeline(cases.map { (name, a) -> "Hello $name 🎬" to a }, cases.size.toLong())
        val out = File(dir, fileName)
        export(t, media, out)
        // Three frames inside each text: early, middle and late (whole frames at 30 fps).
        val times = cases.indices.flatMap { i -> listOf(5L, 15L, 25L).map { f -> fm.timeOf(i * 30L + f) } }
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        var worst = 99.0
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnr(expected[i], got)
                val name = cases[i / 3].first
                Log.i(TAG, "Animation $name PSNR at $time µs: %.2f dB".format(psnr))
                worst = minOf(worst, psnr)
                assertTrue("$name: PSNR at $time µs is $psnr dB", psnr >= 30.0)
            }
        }
        Log.i(TAG, "Lowest PSNR over ${times.size} frames: %.2f dB".format(worst))
    }

    /**
     * TXT-14: a lasting text (In, Loop and Out animations) set on a 1 s text over a 3 s video runs from the first to the
     * last frame, and the export shows what renderFrame draws at its start, middle and end.
     */
    @Test fun lastingTextExportsForTheWholeVideo() {
        val media = background()
        val anim = TextAnimation(inId = "in.fade_in", inUs = 500_000, loopId = "loop.heartbeat", outId = "out.fade_out", outUs = 500_000)
        var t = timeline(listOf("Lasting 🎬" to anim), 3)
        val id = t.allClips().single { it.second.kind == ClipKind.TEXT }.second.id
        t = LastingText.settle(t, t.applied(LastingText.setLasting(t, fm, id, true)), fm)
        val clip = t.clip(id)!!
        assertEquals(0L, clip.startUs)
        assertEquals(3_000_000L, clip.endUs)
        val out = File(dir, "lasting.mp4")
        export(t, media, out)
        val times = listOf(10L, 45L, 80L).map { fm.timeOf(it) }
        val expected = ParityHarness.render(context, media, settings.resolution, t, times)
        val withoutText = ParityHarness.render(context, media, settings.resolution, timeline(emptyList(), 3), times)
        MediaMetadataRetriever().apply { setDataSource(out.path) }.use { r ->
            times.forEachIndexed { i, time ->
                val got = r.getFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false)
                val psnr = ParityHarness.psnr(expected[i], got)
                Log.i(TAG, "Lasting text PSNR at $time µs: %.2f dB".format(psnr))
                assertTrue("lasting text: PSNR at $time µs is $psnr dB", psnr >= 30.0)
                assertTrue("the text shows at $time µs", ParityHarness.psnr(withoutText[i], got) < 40.0)
            }
        }
    }

    @Test fun everyPresetDrawsThroughRenderFrameAndMoves() {
        val media = background()
        var failures = 0
        for (p in TextAnimPresets.ALL) {
            val anim = when (p.tab) {
                AnimTab.IN -> TextAnimation(inId = p.id, inUs = 800_000)
                AnimTab.OUT -> TextAnimation(outId = p.id, outUs = 800_000)
                AnimTab.LOOP -> TextAnimation(loopId = p.id)
                AnimTab.CAPTIONS -> TextAnimation(captionId = p.id)
            }
            val t = timeline(listOf("ABC 123" to anim), 1)
            val still = timeline(listOf("ABC 123" to null), 1)
            // Several moments across the 1 s clip: a caption word, for example, is back at its normal look once its pop ends.
            val times = listOf(3, 8, 14, 20, 26).map { fm.timeOf(it.toLong()) }
            val moving = ParityHarness.render(context, media, settings.resolution, t, times)
            val plain = ParityHarness.render(context, media, settings.resolution, still, times)
            val psnr = moving.indices.minOf { ParityHarness.psnr(moving[it], plain[it]) }
            Log.i(TAG, "${p.id}: %.2f dB from the still text (most different of ${times.size} moments)".format(psnr))
            // Some moment differs from the still text (loops may pass through it, so only log those).
            if (p.tab != AnimTab.LOOP && psnr >= 60.0) { failures++; Log.e(TAG, "${p.id} looks still at every moment $times") }
        }
        assertEquals("presets that did not move", 0, failures)
    }

    @Test fun theGpuTilesDraw() = runBlocking {
        val tiles = AnimTilePreviews(TextRenderer.get(context))
        for (id in listOf(null, "in.fade_in", "loop.donut", "cap.simple_karaoke", "in.glitch_in")) {
            val tab = TextAnimPresets.byId(id)?.tab ?: AnimTab.IN
            val f = tiles.frames(id, tab)
            assertTrue("$id has frames", f.frames.isNotEmpty())
            val px = IntArray(AnimTilePreviews.WIDTH * AnimTilePreviews.HEIGHT)
            val last = f.frames.last()
            last.getPixels(px, 0, last.width, 0, 0, last.width, last.height)
            // Bright letters (white, or the yellow karaoke highlight) on the dark tile.
            assertTrue("$id tile has its text", px.count { ((it shr 16) and 0xFF) > 200 && ((it shr 8) and 0xFF) > 180 } > 50)
            if (id != null) assertTrue("$id tile moves", !f.frames.first().sameAs(f.frames[f.frames.size / 2]))
        }
    }

    private fun export(t: Timeline, media: Map<String, MediaItem>, out: File) {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        val job = ExportJob("p", "Anim", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
    }

    private companion object {
        const val TAG = "TextAnimationParityTest"
    }
}
