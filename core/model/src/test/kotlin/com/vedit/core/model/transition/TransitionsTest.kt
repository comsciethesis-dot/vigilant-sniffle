package com.vedit.core.model.transition

import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.TransitionEdits
import com.vedit.core.model.timeline.add
import com.vedit.core.model.timeline.f
import com.vedit.core.model.timeline.fm25
import com.vedit.core.model.timeline.named
import com.vedit.core.model.timeline.ok
import com.vedit.core.model.timeline.refusal
import com.vedit.core.model.timeline.sampleTimeline
import com.vedit.core.model.timeline.silentVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** FX-08: where transitions apply, their timing, footage past the clips' edges, held frames and pruning. */
class TransitionsTest {
    private fun video(id: String, start: Long, end: Long, sourceIn: Long = 0, sourceDur: Long = 10_000_000, speed: Int = 100) =
        Clip(id, "m$id", ClipKind.VIDEO, start, end, sourceInUs = sourceIn, sourceDurationUs = sourceDur, speedPercent = speed)

    private fun track(vararg clips: Clip, transitions: List<Transition> = emptyList()) =
        Track("t1", TrackKind.VIDEO, "Video 1", clips.toList(), transitions = transitions)

    @Test fun theSpanIsCentredOnTheCutAndTheProgressIsEased() {
        val a = video("a", 0, 2_000_000)
        val b = video("b", 2_000_000, 4_000_000)
        val tr = Transition("a", "b", "crossfade", 1_000_000, Easing.LINEAR)
        val track = track(a, b, transitions = listOf(tr))
        val p = Transitions.placed(track).single()
        assertEquals(1_500_000, p.startUs)
        assertEquals(2_500_000, p.endUs)
        assertNull(Transitions.active(track, 1_499_999))
        assertEquals(0.0, Transitions.active(track, 1_500_000)!!.progress, 1e-9)
        assertEquals(0.5, Transitions.active(track, 2_000_000)!!.progress, 1e-9)
        assertNull(Transitions.active(track, 2_500_000))
        val eased = track(a, b, transitions = listOf(tr.copy(easing = Easing.EASE_IN)))
        assertTrue("ease in starts slowly", Transitions.active(eased, 1_750_000)!!.progress < 0.25)
        assertEquals(1_500_000, Transitions.visibleFromUs(track, b))
        assertEquals(0, Transitions.visibleFromUs(track, a))
    }

    @Test fun onlyTouchingPicturesOnVideoTracksWithinHalfOfEachClip() {
        val a = video("a", 0, 1_000_000)
        val b = video("b", 1_000_000, 4_000_000)
        assertEquals(1_000_000, Transitions.maxDurationUs(a, b))
        val tooLong = Transition("a", "b", "crossfade", 1_040_000)
        assertNull(Transitions.place(track(a, b), tooLong))
        val gap = video("b", 1_040_000, 4_000_000)
        assertNull(Transitions.nextTouching(track(a, gap), "a"))
        val audio = Track("t2", TrackKind.AUDIO, "Audio", listOf(a.copy(kind = ClipKind.AUDIO), b.copy(kind = ClipKind.AUDIO)))
        assertNull(Transitions.nextTouching(audio, "a"))
        val unknown = Transition("a", "b", "future_warp", 500_000)
        assertNotNull("kept, so a newer version can show it", Transitions.place(track(a, b), unknown))
        assertNull("but drawn as a plain cut", Transitions.active(track(a, b, transitions = listOf(unknown)), 1_000_000))
    }

    @Test fun footagePastTheEdgesIsUsedAndTheEdgeFrameHeldWhereThereIsNone() {
        // a shows source 0–2 s of a 10 s file: 8 s spare after it. b starts at source 0: nothing before it.
        val a = video("a", 0, 2_000_000)
        val b = video("b", 2_000_000, 4_000_000)
        val p = PlacedTransition(Transition("a", "b", "crossfade", 1_000_000), a, b)
        assertEquals(0L to 500_000L, Transitions.held(p))
        assertEquals("runs on past its end", 2_400_000, Transitions.sourceUs(a, 2_400_000))
        assertEquals("holds its first frame", 0, Transitions.sourceUs(b, 1_600_000))
        // Trimmed: b starts 3 s into its source, so it has footage before the cut; a ends at its file's end.
        val a2 = video("a", 0, 2_000_000, sourceIn = 8_000_000)
        val b2 = video("b", 2_000_000, 4_000_000, sourceIn = 3_000_000)
        assertEquals(500_000L to 0L, Transitions.held(PlacedTransition(Transition("a", "b", "crossfade", 1_000_000), a2, b2)))
        assertEquals(2_600_000, Transitions.sourceUs(b2, 1_600_000))
        assertEquals("never past the source's end", 9_999_999, Transitions.sourceUs(a2, 2_400_000))
        // Double speed: 0.5 s of timeline needs 1 s of source.
        val fast = video("b", 2_000_000, 4_000_000, sourceIn = 600_000, speed = 200)
        assertEquals(300_000, Transitions.spareBeforeUs(fast))
        // Photos never hold.
        val photo = Clip("p", "mp", ClipKind.IMAGE, 2_000_000, 4_000_000)
        assertEquals(0L to 0L, Transitions.held(PlacedTransition(Transition("a", "p", "crossfade", 1_000_000), a, photo)))
    }

    @Test fun editsSetChangeApplyToAllAndRemove() {
        var t = sampleTimeline().add(silentVideo("v3", 10), 500)
        val clips = t.named("Video 1").clips
        val (c1, c2) = clips
        t = TransitionEdits.set(t, fm25, c1.id, "dissolve").ok()
        var tr = TransitionEdits.at(t, c1.id)!!.transition
        assertEquals(c2.id, tr.toClipId)
        assertEquals("0.5 s on whole frames", fm25.snap(500_000), tr.durationUs)
        assertEquals(30.0, tr.values["softness"]!!, 0.0)
        t = TransitionEdits.setDuration(t, fm25, c1.id, 1_234_567).ok()
        assertEquals("on whole frames", f(31), TransitionEdits.at(t, c1.id)!!.transition.durationUs)
        t = TransitionEdits.setDuration(t, fm25, c1.id, 60_000_000).ok()
        assertEquals("at most 5 s", 5_000_000, TransitionEdits.at(t, c1.id)!!.transition.durationUs)
        t = TransitionEdits.setValue(t, c1.id, "softness", 250.0).ok()
        assertEquals(100.0, TransitionEdits.at(t, c1.id)!!.transition.values["softness"]!!, 0.0)
        assertTrue(TransitionEdits.setValue(t, c1.id, "direction", 1.0).refusal().contains("doesn't belong"))
        t = TransitionEdits.set(t, fm25, c1.id, "slide").ok()
        tr = TransitionEdits.at(t, c1.id)!!.transition
        assertEquals("the length stays", 5_000_000, tr.durationUs)
        assertEquals(mapOf("direction" to 0.0), tr.values)
        t = TransitionEdits.applyToAll(t, fm25, c1.id).ok()
        assertEquals(2, t.named("Video 1").transitions.size)
        assertTrue(t.named("Video 1").transitions.all { it.typeId == "slide" })
        val last = t.named("Video 1").clips.last()
        assertEquals(TransitionEdits.NO_NEXT, TransitionEdits.set(t, fm25, last.id, "fade").refusal())
        t = TransitionEdits.remove(t, c1.id).ok()
        assertNull(TransitionEdits.at(t, c1.id))
        assertEquals(TransitionEdits.NONE_HERE, TransitionEdits.remove(t, c1.id).refusal())
    }

    @Test fun pruneDropsTransitionsWhoseClipsNoLongerTouchAndShortensLongOnes() {
        var t = sampleTimeline()
        val (c1, c2) = t.named("Video 1").clips
        t = TransitionEdits.set(t, fm25, c1.id, "crossfade").ok()
        assertSame("nothing to change", t, Transitions.prune(t))
        // Split the incoming clip near its start: the transition is cut short to what the piece allows.
        val split = Transitions.prune(ClipEdits.split(t, fm25, c2.startUs + f(5), listOf(c2.id)).ok())
        split.named("Video 1").transitions.forEach { tr -> assertNotNull(Transitions.place(split.named("Video 1"), tr)) }
        // Delete the incoming clip: no clip after the cut, the transition goes.
        val deleted = Transitions.prune(ClipEdits.delete(t, listOf(c2.id)).ok())
        assertTrue(deleted.named("Video 1").transitions.isEmpty())
        // Too long for shorter clips: shortened.
        val long = t.copy(tracks = t.tracks.map { tr -> if (tr.transitions.isEmpty()) tr else tr.copy(transitions = tr.transitions.map { it.copy(durationUs = 30_000_000) }) })
        assertEquals(5_000_000, Transitions.prune(long).named("Video 1").transitions.single().durationUs.coerceAtMost(5_000_000))
        assertEquals(Transitions.maxDurationUs(c1, c2), Transitions.prune(long).named("Video 1").transitions.single().durationUs)
    }

    @Test fun lockedTracksRefuseTransitions() {
        var t = sampleTimeline()
        val c1 = t.named("Video 1").clips.first()
        t = t.copy(tracks = t.tracks.map { if (it.name == "Video 1") it.copy(locked = true) else it })
        assertTrue(TransitionEdits.set(t, fm25, c1.id, "fade").refusal().contains("locked"))
    }

    @Test fun everyKindHasAUniqueIdAndShaderAndValidDefaults() {
        val all = TransitionRegistry.ALL
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.shader }.toSet().size)
        assertEquals((0 until all.size).toList(), all.map { it.shader }.sorted())
        for (d in all) assertEquals(d.defaults, d.normalized(emptyMap()))
        for (g in TransitionGroup.entries) assertTrue(TransitionRegistry.inGroup(g).isNotEmpty())
        // FX-09 and FX-10 are all there.
        listOf("crossfade", "fade", "dissolve", "dip_black", "slide", "wipe", "zoom_in", "spin", "blur", "glitch", "whip_pan").forEach { assertNotNull(it, TransitionRegistry.byId(it)) }
        assertEquals(listOf("wipe", "clock_wipe"), TransitionRegistry.search("wipe").map { it.id })
    }
}
