package com.vedit.engine.export

import android.content.ComponentCallbacks2
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.proxy.Proxies
import com.vedit.core.model.proxy.ProxyQuality
import com.vedit.core.model.proxy.ProxyRef
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.engine.export.proxy.ProxyMaker
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * Milestone 6 Part A on a device: proxy files (PRV-08) keep every frame time and look like the original in the
 * preview, a damaged proxy falls back to the original, adaptive resolution (PRV-07) composes smaller, and memory
 * trims between frames (QA-04, DEV-05) change nothing in what is drawn. Figures are logged under PerformanceRenderTest.
 */
@RunWith(AndroidJUnit4::class)
class PerformanceRenderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "perf-test").apply { deleteRecursively(); mkdirs() }
    private val canvas = Resolution(1280, 720)
    private lateinit var source: File
    private lateinit var item: MediaItem
    private lateinit var timeline: Timeline

    @Before fun setUp() {
        source = File(dir, "source.mp4").also { ExportFixtures.h264Mp4(it, 1280, 720, 30, 45, seed = 2) }
        item = MediaItem(
            "v", Uri.fromFile(source).toString(), "source.mp4", MediaType.VIDEO,
            MediaMetadata(container = "MP4", durationUs = 1_500_000, width = 1280, height = 720, frameRate = 30.0, sizeBytes = source.length()),
            Fingerprint(source.length(), 1_500_000, "h", "t"), 0,
        )
        timeline = Timeline(listOf(Track("t1", TrackKind.VIDEO, "Video 1", listOf(Clip("c1", "v", ClipKind.VIDEO, 0, 1_500_000, 0, 1_500_000)))))
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun makeProxy(cancelAfter: Double? = null): File {
        val out = File(dir, Proxies.fileName(item.fingerprint, ProxyQuality.LOW))
        var progress = 0.0
        ProxyMaker(context.contentResolver, item, ProxyQuality.LOW, out, { cancelAfter != null && progress >= cancelAfter }, { 0 }) { f, _ -> progress = f }.run()
        return out
    }

    private fun videoPts(file: File): Pair<MediaFormat, List<Long>> {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(file.path)
            val tracks = (0 until ex.trackCount).map { ex.getTrackFormat(it) }
            assertEquals("one track, no sound", 1, tracks.size)
            ex.selectTrack(0)
            val pts = ArrayList<Long>()
            while (ex.sampleTime >= 0) { pts += ex.sampleTime; ex.advance() }
            return tracks[0] to pts.sorted()
        } finally {
            ex.release()
        }
    }

    @Test fun proxyIsSmallerAndKeepsEveryFrameTime() {
        val proxy = makeProxy()
        assertTrue(proxy.isFile)
        assertFalse("no partial file left", File(proxy.path + ProxyMaker.PART).exists())
        val (format, pts) = videoPts(proxy)
        assertEquals(960, format.getInteger(MediaFormat.KEY_WIDTH))
        assertEquals(540, format.getInteger(MediaFormat.KEY_HEIGHT))
        val ex = MediaExtractor().apply { setDataSource(source.path) }
        val sourcePts = ArrayList<Long>()
        ex.selectTrack(0)
        while (ex.sampleTime >= 0) { sourcePts += ex.sampleTime; ex.advance() }
        ex.release()
        assertEquals("every frame of the original, at the same time", sourcePts.sorted(), pts)
        Log.i(TAG, "proxy 960×540: ${proxy.length()} bytes for ${pts.size} frames; source ${source.length()} bytes")
    }

    @Test fun previewFromTheProxyLooksLikeTheOriginal() {
        val proxy = makeProxy()
        val times = listOf(0L, 500_000L, 1_000_000L, 1_466_666L)
        val original = ParityHarness.render(context, mapOf("v" to item), canvas, timeline, times)
        var proxied = 0
        val fromProxy = ParityHarness.render(context, mapOf("v" to item), canvas, timeline, times,
            proxies = mapOf("v" to ProxyRef(Uri.fromFile(proxy).toString(), 960, 540))) { _, r -> proxied += r.proxied }
        assertEquals("every frame came from the proxy", times.size, proxied)
        times.indices.forEach { i ->
            val db = ParityHarness.psnr(original[i], fromProxy[i])
            Log.i(TAG, "proxy vs original at ${times[i]} µs: %.2f dB".format(db))
            assertTrue("frame ${times[i]}: %.2f dB".format(db), db >= 30.0)
        }
    }

    @Test fun aDamagedProxyFallsBackToTheOriginal() {
        val junk = File(dir, "junk.mp4").apply { writeBytes(ByteArray(4096) { it.toByte() }) }
        val times = listOf(0L, 700_000L)
        val original = ParityHarness.render(context, mapOf("v" to item), canvas, timeline, times)
        val fallback = ParityHarness.render(context, mapOf("v" to item), canvas, timeline, times,
            proxies = mapOf("v" to ProxyRef(Uri.fromFile(junk).toString(), 960, 540))) { _, r -> assertEquals(0, r.proxied) }
        times.indices.forEach { assertEquals(99.0, ParityHarness.psnr(original[it], fallback[it]), 0.0) }
    }

    @Test fun cancellingAProxyLeavesNoFile() {
        try {
            makeProxy(cancelAfter = 0.3)
            fail("expected the proxy to be cancelled")
        } catch (e: CancellationException) {
            assertTrue("nothing left in ${dir.list()?.toList()}", dir.listFiles()!!.none { it.name != "source.mp4" })
        }
    }

    @Test fun adaptiveResolutionComposesSmallerButTheSameFrame() {
        val times = listOf(300_000L, 900_000L)
        val full = ParityHarness.render(context, mapOf("v" to item), canvas, timeline, times)
        val half = ParityHarness.render(context, mapOf("v" to item), canvas, timeline, times, configure = { it.renderScale = 0.5f }) { _, r ->
            assertEquals(0.5f, r.renderScale)
        }
        times.indices.forEach { i ->
            val db = ParityHarness.psnr(full[i], half[i])
            Log.i(TAG, "half-size compose vs full at ${times[i]} µs: %.2f dB".format(db))
            assertNotEquals("composed smaller", 99.0, db, 0.0)
            assertTrue("same picture: %.2f dB".format(db), db >= 25.0)
        }
    }

    @Test fun memoryTrimsBetweenFramesChangeNothing() {
        // QA-04: what PreviewRenderer.onTrimMemory does at TRIM_MEMORY_RUNNING_CRITICAL (and on going to the
        // background): every decoder, texture and buffer cache is dropped, then the next frame decodes again.
        assertTrue(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL > 0)
        val times = (0 until 10).map { it * 140_000L }
        val plain = ParityHarness.render(context, mapOf("v" to item), canvas, timeline, times)
        val trimmed = ParityHarness.render(context, mapOf("v" to item), canvas, timeline, times) { c, _ -> c.releaseCaches() }
        times.indices.forEach { i -> assertEquals("frame at ${times[i]}", 99.0, ParityHarness.psnr(plain[i], trimmed[i]), 0.0) }
        Log.i(TAG, "QA-04: ${times.size} frames with a full cache trim after each are identical to untrimmed frames")
    }

    private companion object {
        const val TAG = "PerformanceRenderTest"
    }
}
