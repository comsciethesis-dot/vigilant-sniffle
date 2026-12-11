package com.vedit.engine.render.plan

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.effect.VideoEffect
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.EffectEdits
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** FX-02 "Apply to": which layers each effect changes, in which order; layers above an Effects track are never touched. */
class EffectPlanTest {
    private val fm = FrameMath(FrameRate.FPS_30)
    private val canvas = Resolution(1080, 1920)
    private val aspect = canvas.width.toDouble() / canvas.height

    private fun item(id: String, type: MediaType, w: Int, h: Int, durationUs: Long?) = MediaItem(
        id, "content://test/$id", "$id.mp4", type,
        MediaMetadata(container = "MP4", durationUs = durationUs, width = w, height = h, frameRate = 30.0, rotationDegrees = 0, sizeBytes = 1),
        Fingerprint(1, durationUs, id, id), 0,
    )

    private val media = listOf(
        item("base", MediaType.VIDEO, 1080, 1920, 10_000_000),
        item("logo", MediaType.IMAGE, 400, 400, null),
        item("cover", MediaType.VIDEO, 1080, 1920, 10_000_000),
    ).associateBy { it.id }

    private fun EditResult.ok(): Timeline = (this as EditResult.Applied).timeline
    private fun Timeline.track(kind: TrackKind) = tracks.first { it.kind == kind }
    private fun Timeline.trackOfMedia(mediaId: String) = tracks.first { tr -> tr.clips.any { it.mediaId == mediaId } }

    /** Bottom to top: the full-screen video (main track), a logo, an Effects track with [effectId], a title. */
    private fun stack(effectId: String = "blur"): Pair<Timeline, String> {
        var t = ClipPlacement.addMedia(Timeline(), fm, MediaSource("base", MediaType.VIDEO, 10_000_000, true), 0).ok()
        t = ClipPlacement.addOverlay(t, fm, MediaSource("logo", MediaType.IMAGE, null, false), 0).ok()
        t = TextEdits.addText(t, fm, 0, "Title").ok()
        t = EffectEdits.add(t, fm, 0, effectId).ok()
        return t to t.track(TrackKind.EFFECT).clips.single().id
    }

    private fun Timeline.withEffect(clipId: String, f: (VideoEffect) -> VideoEffect) = copy(
        tracks = tracks.map { tr -> tr.copy(clips = tr.clips.map { if (it.id == clipId) it.copy(videoEffect = f(it.videoEffect!!)) else it }) },
    )

    private fun plan(t: Timeline, timeUs: Long = 1_000_000): Pair<List<DrawItem>, EffectFramePlan> {
        val active = EffectPlanner.active(t, timeUs, aspect)
        val revealing = EffectPlanner.revealing(t, active)
        val pictures = FramePlanner.plan(t, media, canvas, timeUs, revealing = revealing).layers
        val items = DrawOrder.of(t, pictures, TextPlanner.plan(t, timeUs), canvas.width, canvas.height, revealing)
        return items to EffectPlanner.plan(t, active, items)
    }

    @Test fun allLayersBelowAppliesAfterEverythingUnderItsTrackAndBeforeTheTitle() {
        val (t, fx) = stack()
        val (items, p) = plan(t)
        assertEquals(3, items.size)
        assertEquals("base, logo, then the effect, then the title", listOf(2), p.canvas.map { it.first })
        assertEquals(fx, p.canvas.single().second.clipId)
        assertTrue(p.layers.isEmpty())
        assertTrue("the title above is drawn after the effect", items[2] is DrawItem.Words)
    }

    @Test fun mainTrackOnlyChangesTheMainTracksPictureAlone() {
        val (t0, fx) = stack()
        val t = EffectEdits.setTarget(t0, fx, EffectTarget.MAIN_TRACK).ok()
        val (_, p) = plan(t)
        assertTrue(p.canvas.isEmpty())
        assertEquals(setOf(t.trackOfMedia("base").id), p.layers.keys)
        assertEquals(fx, p.layers.values.single().single().clipId)
    }

    @Test fun oneLayerChangesOnlyTheChosenLayer() {
        val (t0, fx) = stack()
        val logoTrack = t0.trackOfMedia("logo").id
        val t = EffectEdits.setTarget(t0, fx, EffectTarget.ONE_LAYER, logoTrack).ok()
        val (_, p) = plan(t)
        assertTrue(p.canvas.isEmpty())
        assertEquals(setOf(logoTrack), p.layers.keys)
    }

    @Test fun aLayerAboveTheEffectsTrackIsNeverChanged() {
        val (t0, fx) = stack()
        val title = t0.track(TrackKind.TEXT).id
        // A stored target that ended up above the effect (layers reordered): it changes nothing.
        val t = t0.withEffect(fx) { it.copy(target = EffectTarget.ONE_LAYER, targetTrackId = title) }
        val (_, p) = plan(t)
        assertTrue(p.canvas.isEmpty())
        assertTrue(p.layers.isEmpty())
        // The edit itself refuses it.
        assertTrue(EffectEdits.setTarget(t0, fx, EffectTarget.ONE_LAYER, title) is EditResult.Rejected)
    }

    @Test fun stackedEffectsApplyLowestTrackFirst() {
        val (t0, first) = stack("blur")
        val t = EffectEdits.add(t0, fm, 0, "vhs").ok()
        val second = t.tracks.filter { it.kind == TrackKind.EFFECT }.flatMap { it.clips }.single { it.id != first }.id
        val (items, p) = plan(t)
        assertEquals(listOf(first, second), p.canvas.map { it.second.clipId })
        assertEquals("both after base and logo", listOf(2, 2), p.canvas.map { it.first })
        assertEquals(listOf("blur", "vhs"), EffectPlanner.active(t, 1_000_000, aspect).map { it.def.id })
        assertEquals(3, items.size)
    }

    @Test fun hiddenTracksDisabledEffectsAndOtherTimesDrawNothing() {
        val (t, fx) = stack()
        val hidden = t.copy(tracks = t.tracks.map { if (it.kind == TrackKind.EFFECT) it.copy(hidden = true) else it })
        assertTrue(EffectPlanner.active(hidden, 1_000_000, aspect).isEmpty())
        val disabled = t.withEffect(fx) { it.copy(effectId = "from_the_future", disabled = true) }
        assertTrue(EffectPlanner.active(disabled, 1_000_000, aspect).isEmpty())
        assertTrue("after the 3 s effect clip", EffectPlanner.active(t, 4_000_000, aspect).isEmpty())
    }

    @Test fun effectTimeContinuesFromTheClipsOffset() {
        val (t0, fx) = stack()
        val t = t0.withEffect(fx) { it.copy(timeOffsetUs = 2_000_000) }
        assertEquals(2.5, EffectPlanner.active(t, 500_000, aspect).single().seconds, 1e-9)
    }

    @Test fun aMovedLayerNoLongerHidesTheLayersBelowIt() {
        var t = ClipPlacement.addMedia(Timeline(), fm, MediaSource("base", MediaType.VIDEO, 10_000_000, true), 0).ok()
        t = ClipPlacement.addMedia(t, fm, MediaSource("cover", MediaType.VIDEO, 10_000_000, true), 0).ok()
        assertEquals("the full-screen cover hides the base", listOf("cover"), plan(t).first.map { media(t, it) })
        t = EffectEdits.add(t, fm, 0, "camera_shake").ok()
        val fx = t.track(TrackKind.EFFECT).clips.single().id
        val coverTrack = t.trackOfMedia("cover").id
        // Shaking all layers below doesn't reveal anything new (the whole canvas moves).
        assertEquals(listOf("cover"), plan(t).first.map { media(t, it) })
        t = EffectEdits.setTarget(t, fx, EffectTarget.ONE_LAYER, coverTrack).ok()
        assertEquals(setOf(coverTrack), EffectPlanner.revealing(t, EffectPlanner.active(t, 1_000_000, aspect)))
        assertEquals("shaking the cover shows the base at its edges", listOf("base", "cover"), plan(t).first.map { media(t, it) })
        // A blur doesn't move the picture, so it still hides what is below.
        val blurred = EffectEdits.replace(t, fx, "blur").ok()
        assertEquals(listOf("cover"), plan(blurred).first.map { media(t, it) })
    }

    private fun media(t: Timeline, item: DrawItem) = t.clip(item.clipId)!!.mediaId!!
}
