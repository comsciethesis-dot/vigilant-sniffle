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
import com.vedit.core.model.timeline.LayerEdits
import com.vedit.core.model.timeline.LayerMove
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import org.junit.Assert.assertEquals
import org.junit.Test

/** M3 Part B2: pictures and text are drawn in track order, the same list for preview and export. */
class DrawOrderTest {
    private val fm = FrameMath(FrameRate.FPS_30)
    private val canvas = Resolution(1080, 1920)

    private fun item(id: String, type: MediaType, w: Int, h: Int, durationUs: Long?) = MediaItem(
        id, "content://test/$id", "$id.mp4", type,
        MediaMetadata(container = "MP4", durationUs = durationUs, width = w, height = h, frameRate = 30.0, rotationDegrees = 0, sizeBytes = 1),
        Fingerprint(1, durationUs, id, id), 0,
    )

    private val base = item("base", MediaType.VIDEO, 1080, 1920, 10_000_000)
    private val logo = item("logo", MediaType.IMAGE, 400, 400, null)
    private val media = listOf(base, logo).associateBy { it.id }

    private fun EditResult.ok(): Timeline = (this as EditResult.Applied).timeline

    private fun order(t: Timeline, timeUs: Long = 1_000_000): List<String> {
        val pictures = FramePlanner.plan(t, media, canvas, timeUs).layers
        return DrawOrder.of(t, pictures, TextPlanner.plan(t, timeUs), canvas.width, canvas.height).map {
            when (it) {
                is DrawItem.Picture -> media.getValue(t.clip(it.clipId)!!.mediaId!!).id
                is DrawItem.Words -> "text"
            }
        }
    }

    /** A full-screen video, a small logo overlay above it, and a title on top. */
    private fun stack(): Pair<Timeline, String> {
        var t = ClipPlacement.addMedia(Timeline(), fm, MediaSource("base", MediaType.VIDEO, 10_000_000, true), 0).ok()
        t = ClipPlacement.addOverlay(t, fm, MediaSource("logo", MediaType.IMAGE, null, false), 0).ok()
        t = TextEdits.addText(t, fm, 0, "Title").ok()
        return t to t.tracks.first { it.kind == TrackKind.TEXT }.clips.single().id
    }

    @Test fun textOnTopIsDrawnLastAndFollowsItsTrackDownTheStack() {
        val (t, text) = stack()
        assertEquals("bottom to top", listOf("base", "logo", "text"), order(t))
        val under = LayerEdits.move(t, text, LayerMove.BACKWARD).ok()
        assertEquals("the logo covers the title", listOf("base", "text", "logo"), order(under))
        val back = LayerEdits.move(t, text, LayerMove.TO_BACK).ok()
        // Under a full-screen opaque video the title is hidden, so it isn't drawn at all.
        assertEquals(listOf("base", "logo"), order(back))
    }

    @Test fun theOrderIsTheSameEveryTimeAndOnlyShowsWhatIsActive() {
        val (t, _) = stack()
        assertEquals(order(t), order(t))
        // After the 3 s title and the 5 s photo: only the video.
        assertEquals(listOf("base"), order(t, 8_000_000))
    }
}
