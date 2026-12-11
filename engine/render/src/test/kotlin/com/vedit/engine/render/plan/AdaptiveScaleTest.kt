package com.vedit.engine.render.plan

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.perf.Heat
import com.vedit.core.model.perf.PreviewResolution
import com.vedit.core.model.proxy.ProxyRef
import com.vedit.core.model.timeline.ClipKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** PRV-07 adaptive preview resolution, PRV-08 proxy decode load, PRV-10 dropped frames. */
class AdaptiveScaleTest {
    private val s = 1_000_000_000L
    private val frame = s / 60

    @Test fun dropsOneStepPerSecondOnlyWhenComposingIsSlow() {
        val a = AdaptiveScale()
        a.onFrame(0, behind = true, composeNanos = frame, frameNanos = frame)
        assertEquals(0.75f, a.level)
        a.onFrame(s / 2, behind = true, composeNanos = frame, frameNanos = frame)
        assertEquals("at most one step a second", 0.75f, a.level)
        a.onFrame(s, behind = true, composeNanos = frame, frameNanos = frame)
        assertEquals(0.5f, a.level)
        a.onFrame(2 * s, behind = true, composeNanos = frame, frameNanos = frame)
        a.onFrame(3 * s, behind = true, composeNanos = frame, frameNanos = frame)
        assertEquals("never below the smallest level", 0.35f, a.level)
    }

    @Test fun decodingBoundPlaybackKeepsFullSize() {
        val a = AdaptiveScale()
        for (i in 0..10) a.onFrame(i * s, behind = true, composeNanos = frame / 10, frameNanos = frame)
        assertEquals(1f, a.level)
    }

    @Test fun climbsBackAfterFourCalmSeconds() {
        val a = AdaptiveScale()
        a.onFrame(0, true, frame, frame)
        a.onFrame(s, true, frame, frame)
        assertEquals(0.5f, a.level)
        a.onFrame(3 * s, false, 0, frame)
        assertEquals("too soon", 0.5f, a.level)
        a.onFrame(5 * s, false, 0, frame)
        assertEquals(0.75f, a.level)
        a.onFrame(9 * s, false, 0, frame)
        assertEquals(1f, a.level)
        a.reset()
        assertEquals(1f, a.level)
    }

    @Test fun settingsPauseAndHeatDecideTheScale() {
        val a = AdaptiveScale()
        a.onFrame(0, true, frame, frame)
        assertEquals("paused frames are full size in Auto", 1f, a.scale(PreviewResolution.AUTO, Heat.NORMAL, playing = false))
        assertEquals(0.75f, a.scale(PreviewResolution.AUTO, Heat.NORMAL, playing = true))
        assertEquals(0.5f, a.scale(PreviewResolution.HALF, Heat.NORMAL, playing = false))
        assertEquals(1f, a.scale(PreviewResolution.FULL, Heat.NORMAL, playing = true))
        assertEquals("heat caps playback", 0.75f, a.scale(PreviewResolution.FULL, Heat.WARM, playing = true))
        assertEquals(0.5f, a.scale(PreviewResolution.AUTO, Heat.HOT, playing = true))
        assertEquals(1f / 3, a.scale(PreviewResolution.THIRD, Heat.HOT, playing = true))
        assertEquals("heat doesn't change a paused frame", 1f, a.scale(PreviewResolution.FULL, Heat.HOT, playing = false))
    }

    private fun layer(id: String, w: Int, h: Int, fps: Double) = VisualLayer(
        id, "t", MediaItem(id, "content://x/$id", id, MediaType.VIDEO,
            MediaMetadata(container = "MP4", durationUs = 1, width = w, height = h, frameRate = fps, sizeBytes = 1), Fingerprint(1, 1, id, id), 0),
        ClipKind.VIDEO, 0, 0, 1, null, true,
    )

    @Test fun proxiesLetTwoUhd60VideosFitTheGt50ProBudget() {
        val budget = DecodeBudget(3840L * 2160 * 60, 4)
        val two = listOf(layer("a", 3840, 2160, 60.0), layer("b", 3840, 2160, 60.0))
        assertTrue(DecodeLoads.of(two).exceeds(budget))
        val proxies = mapOf("a" to ProxyRef("file:///p/a.mp4", 1280, 720), "b" to ProxyRef("file:///p/b.mp4", 1280, 720))
        val load = DecodeLoads.of(two, proxies)
        assertEquals(2L * 1280 * 720 * 60, load.pixelsPerSecond)
        assertFalse(load.exceeds(budget))
        assertFalse("four 4K60 videos from proxies fit too", DecodeLoads.of(two + listOf(layer("c", 3840, 2160, 60.0), layer("d", 3840, 2160, 60.0)),
            proxies + mapOf("c" to ProxyRef("u", 1280, 720), "d" to ProxyRef("u", 1280, 720))).exceeds(budget))
    }

    @Test fun keepUpMeterCountsDroppedFrames() {
        val m = KeepUpMeter()
        for (i in 0 until 60) m.onRequested(i * frame)
        for (i in 0 until 45) m.onDrawn(i * frame)
        assertEquals(15, m.droppedPerSecond(59 * frame))
        assertEquals(0, m.droppedPerSecond(5 * s))
    }
}
