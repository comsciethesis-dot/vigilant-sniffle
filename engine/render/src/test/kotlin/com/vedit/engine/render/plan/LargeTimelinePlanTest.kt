package com.vedit.engine.render.plan

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * TL-26: planning a frame of a 500-clip project (what the preview does on every frame while playing or scrubbing)
 * stays far below one frame's time. Measured and printed.
 */
class LargeTimelinePlanTest {
    private val fm = FrameMath(FrameRate.FPS_30)

    private fun item(id: String, type: MediaType) = MediaItem(
        id, "content://x/$id", "$id", type,
        MediaMetadata(container = "MP4", durationUs = 2_000_000, width = 1920, height = 1080, frameRate = 30.0, sizeBytes = 1),
        Fingerprint(1, 2_000_000, id, id), 0,
    )

    @Test fun planningAFrameOfFiveHundredClipsIsFast() {
        var t = Timeline()
        val media = HashMap<String, MediaItem>()
        for (i in 0 until 400) {
            media["v$i"] = item("v$i", MediaType.VIDEO)
            t = (ClipPlacement.addMedia(t, fm, MediaSource("v$i", MediaType.VIDEO, 2_000_000, false), t.durationUs) as EditResult.Applied).timeline
        }
        for (i in 0 until 100) {
            media["p$i"] = item("p$i", MediaType.IMAGE)
            t = (ClipPlacement.addOverlay(t, fm, MediaSource("p$i", MediaType.IMAGE, null, false), i * 8_000_000L, 3_000_000) as EditResult.Applied).timeline
        }
        assertTrue(t.allClips().count() >= 500)
        val canvas = Resolution(1920, 1080)
        val rnd = Random(26)
        repeat(50) { FramePlanner.plan(t, media, canvas, rnd.nextLong(t.durationUs)) } // warm up
        val times = LongArray(1000) {
            val at = rnd.nextLong(t.durationUs)
            val s = System.nanoTime()
            FramePlanner.plan(t, media, canvas, at)
            FramePlanner.upcoming(t, media, canvas, at, at + 700_000)
            System.nanoTime() - s
        }.sorted()
        val p95 = times[950] / 1e6
        println("TL-26: plan + upcoming on ${t.allClips().count()} clips: p50 %.3f ms, p95 %.3f ms, max %.3f ms".format(times[500] / 1e6, p95, times.last() / 1e6))
        assertTrue("p95 %.3f ms".format(p95), p95 < 4.0)
    }
}
