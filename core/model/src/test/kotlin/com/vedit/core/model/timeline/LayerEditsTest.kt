package com.vedit.core.model.timeline

import com.vedit.core.model.text.TextCase
import com.vedit.core.model.text.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** M3 Part B2, layer order: Bring forward, Send backward, Bring to front, Send to back. */
class LayerEditsTest {
    /** Text "T" (frames 0–75) on Text 1 above an overlay photo on Video 2 (0–75) above the main video. */
    private fun stack(): Triple<Timeline, String, String> {
        var t = sampleTimeline()
        t = ClipPlacement.addOverlay(t, fm25, photo("p1"), 0).ok().valid()
        val overlay = t.tracks.first { it.kind == TrackKind.VIDEO }.clips.single().id
        t = TextEdits.addText(t, fm25, 0, "T").ok().valid()
        val text = t.tracks.first().clips.single().id
        return Triple(t, text, overlay)
    }

    private fun Timeline.visualKinds() = tracks.filter { it.kind.isVisual }.map { it.kind }
    private fun Timeline.layerOf(clipId: String) = tracks.filter { it.kind.isVisual }.indexOf(trackOf(clipId))

    @Test fun textGoesUnderAnOverlayAndBackToTheFront() {
        val (t0, text, overlay) = stack()
        assertEquals(listOf(TrackKind.TEXT, TrackKind.VIDEO, TrackKind.VIDEO), t0.visualKinds())
        // Send backward: the text track is alone, so the whole track moves under the overlay's track.
        val back = LayerEdits.move(t0, text, LayerMove.BACKWARD).applied()
        val t1 = back.timeline.valid()
        assertEquals(setOf(text), back.selection)
        assertEquals(listOf(TrackKind.VIDEO, TrackKind.TEXT, TrackKind.VIDEO), t1.visualKinds())
        assertTrue(t1.layerOf(text) > t1.layerOf(overlay))
        assertEquals(t0.tracks.size, t1.tracks.size) // no track left behind
        // Bring to front: on top again.
        val t2 = LayerEdits.move(t1, text, LayerMove.TO_FRONT).ok().valid()
        assertEquals(0, t2.layerOf(text))
        assertTrue(t2.layerOf(text) < t2.layerOf(overlay))
        assertEquals(t0.tracks.map { it.id }, t2.tracks.map { it.id })
        // Already in front / behind: refused with the reason.
        assertTrue(LayerEdits.move(t2, text, LayerMove.FORWARD).refusal().contains("already in front"))
        val bottom = LayerEdits.move(t2, text, LayerMove.TO_BACK).ok().valid()
        assertEquals(bottom.tracks.count { it.kind.isVisual } - 1, bottom.layerOf(text))
        assertTrue(LayerEdits.move(bottom, text, LayerMove.TO_BACK).refusal().contains("already behind"))
        assertTrue(LayerEdits.move(bottom, text, LayerMove.BACKWARD).refusal().contains("already behind"))
    }

    @Test fun aClipSharingItsTrackGetsANewTrackBeyondTheNextLayerAndNeverOverlaps() {
        val (t0, _, overlay) = stack()
        val main = t0.tracks.last { it.kind == TrackKind.VIDEO }
        val first = main.clips.first()
        // The first main clip shares its track with v2, so Bring forward makes a video track above the overlay's.
        val t1 = LayerEdits.move(t0, first.id, LayerMove.FORWARD).ok().valid()
        assertEquals(t0.tracks.size + 1, t1.tracks.size)
        assertTrue(t1.layerOf(first.id) < t1.layerOf(overlay))
        assertEquals(TrackKind.VIDEO, t1.trackOf(first.id)!!.kind)
        assertEquals(listOf(first.id), t1.trackOf(first.id)!!.clips.map { it.id })
        // Its linked sound stays where it was, still linked.
        val sound = t1.allClips().first { (tr, c) -> tr.kind == TrackKind.AUDIO && c.linkId == first.linkId }
        assertNotNull(sound)
        // The clip kept its place in time and its look.
        assertEquals(first.copy(), t1.clip(first.id))
        // Send backward from there: the overlay's video track is adjacent, same kind, but taken at that
        // time, so a new track goes under it; the clip's own track was emptied... it was alone, so it moves.
        val t2 = LayerEdits.move(t1, first.id, LayerMove.BACKWARD).ok().valid()
        assertTrue(t2.layerOf(first.id) > t2.layerOf(overlay))
        assertEquals(t1.tracks.size, t2.tracks.size)
    }

    @Test fun aFreeAdjacentTrackOfTheSameKindTakesTheClip() {
        var t = sampleTimeline()
        // An overlay at frames 300–375 on Video 2; the first main clip (0–250) is free to go up onto Video 2.
        t = ClipPlacement.addOverlay(t, fm25, photo("p1"), f(300)).ok().valid()
        val upper = t.tracks.first { it.kind == TrackKind.VIDEO }
        val first = t.tracks.last { it.kind == TrackKind.VIDEO }.clips.first()
        val moved = LayerEdits.move(t, first.id, LayerMove.FORWARD).ok().valid()
        assertEquals(upper.id, moved.trackOf(first.id)!!.id)
        assertEquals(t.tracks.size, moved.tracks.size)
    }

    @Test fun lockedSubtitleAndAudioClipsAreRefused() {
        val (t0, text, _) = stack()
        val locked = TrackEdits.setLocked(t0, t0.trackOf(text)!!.id, true).ok()
        assertTrue(LayerEdits.move(locked, text, LayerMove.BACKWARD).refusal().contains("locked"))
        val audio = t0.tracks.first { it.kind == TrackKind.AUDIO }.clips.first().id
        assertTrue(LayerEdits.move(t0, audio, LayerMove.FORWARD).refusal().contains("Only video, photo and text"))
        val cues = TextEdits.addCue(t0, fm25, null, 0, "Cue").ok()
        val cue = cues.tracks.first { it.kind == TrackKind.SUBTITLE }.clips.single().id
        assertTrue(LayerEdits.move(cues, cue, LayerMove.BACKWARD).refusal().contains("subtitle"))
    }

    @Test fun movesAreUndoneByOneStep() {
        val (t0, text, _) = stack()
        val history = UndoHistory(t0).record(LayerEdits.move(t0, text, LayerMove.TO_BACK).ok())
        assertEquals(1, history.past.size)
        assertEquals(t0, history.undo().present)
    }

    @Test fun trackHeadersReorderAcrossVideoAndTextTracksButNotIntoAudio() {
        val (t0, text, _) = stack()
        val textTrack = t0.trackOf(text)!!.id
        var t = TrackEdits.move(t0, textTrack, up = false).ok().valid()
        t = TrackEdits.move(t, textTrack, up = false).ok().valid()
        assertEquals(TrackKind.TEXT, t.tracks.last { it.kind.isVisual }.kind)
        assertTrue(TrackEdits.move(t, textTrack, up = false).refusal().contains("bottom"))
        val audio = t.tracks.first { it.kind == TrackKind.AUDIO }.id
        assertTrue(TrackEdits.move(t, audio, up = true).refusal().contains("top audio"))
    }

    @Test fun draggingAHeaderMovesTheTrackWithinItsGroupInOneStep() {
        val (t0, text, overlay) = stack()
        val textTrack = t0.trackOf(text)!!.id
        // Text 1 dragged to the bottom layer: past both video tracks, still above the audio.
        val t1 = TrackEdits.moveTo(t0, textTrack, 99).ok().valid()
        assertEquals(listOf(TrackKind.VIDEO, TrackKind.VIDEO, TrackKind.TEXT), t1.visualKinds())
        assertTrue(t1.layerOf(text) > t1.layerOf(overlay))
        assertEquals(t0.tracks.filter { !it.kind.isVisual }, t1.tracks.filter { !it.kind.isVisual })
        assertEquals(1, UndoHistory(t0).record(t1).past.size)
        assertEquals(t0, TrackEdits.moveTo(t1, textTrack, 0).ok())
        assertTrue(TrackEdits.moveTo(t0, textTrack, -5).refusal().contains("already there"))
        // An audio track stays among the audio tracks.
        val audio = t0.tracks.first { it.kind == TrackKind.AUDIO }.id
        assertTrue(TrackEdits.moveTo(t0, audio, 0).refusal().contains("already there"))
    }

    @Test fun caseIsLocaleFreeAndKeepsEmoji() {
        assertEquals("HELLO 😀 WORLD", TextCase.UPPER.apply("Hello 😀 world"))
        assertEquals("hello 😀 world", TextCase.LOWER.apply("HeLLo 😀 WORLD"))
        assertEquals("Hello 😀 World\nSecond Line", TextCase.TITLE.apply("hELLO 😀 world\nsecond line"))
        assertEquals("istanbul", TextCase.LOWER.apply("ISTANBUL")) // no Turkish dotless i, whatever the phone's language
        assertEquals("as typed", TextCase.AS_TYPED.apply("as typed"))
        assertEquals(TextStyle().copy(shadowAngle = 315.0), TextStyle(shadowAngle = -45.0).clamped().copy(size = 72.0))
    }
}
