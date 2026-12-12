package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundSyncEditsTest {
    private val fm = FrameMath(FrameRate(30, 1))

    private fun audio(id: String, start: Long, length: Long, sourceIn: Long = 0, speed: Int = 100, link: String? = null) =
        Clip(id = id, mediaId = "m-$id", kind = ClipKind.AUDIO, startUs = start, endUs = start + length, sourceInUs = sourceIn, sourceDurationUs = 60_000_000, speedPercent = speed, linkId = link)

    private fun timeline(vararg tracks: List<Clip>) = Timeline(
        tracks = tracks.mapIndexed { i, clips -> Track(id = "a$i", kind = TrackKind.AUDIO, name = "Audio ${i + 1}", clips = clips) },
        nextId = 100,
    )

    private fun Timeline.after(r: EditResult): Timeline = (r as? EditResult.Applied ?: error("rejected: $r")).timeline

    @Test fun beatsBecomeMarkersOnlyInsideTheClipAtItsSpeed() {
        // Clip at 2 s shows source 10 s.. at 200%: source 10.5 s is at 2.25 s.
        val t = timeline(listOf(audio("c", 2_000_000, 3_000_000, sourceIn = 10_000_000, speed = 200)))
        val beats = listOf(9_000_000L, 10_500_000L, 11_000_000L, 15_900_000L, 17_000_000L)
        val out = t.after(SoundSyncEdits.beatMarkers(t, fm, "c", beats))
        assertEquals(listOf(fm.snap(2_250_000), 2_500_000L, fm.snap(4_950_000)), out.markers.map { it.timeUs })
        assertTrue(out.markers.all { it.label == SoundSyncEdits.BEAT_LABEL })
        // Again: every frame already has one.
        assertTrue(SoundSyncEdits.beatMarkers(out, fm, "c", beats) is EditResult.Rejected)
        assertTrue(SoundSyncEdits.beatMarkers(t, fm, "c", listOf(1_000L)) is EditResult.Rejected)
    }

    @Test fun alignMovesTheOtherClipByTheLag() {
        val t = timeline(listOf(audio("ref", 1_000_000, 20_000_000, sourceIn = 500_000)), listOf(audio("mic", 0, 20_000_000, sourceIn = 2_000_000)))
        // The mic's file at 2 s + y sounds like the reference file at 0.5 s + y + 3 s.
        val out = t.after(SoundSyncEdits.align(t, fm, "ref", "mic", 500_000, 2_000_000, 3_000_000))
        assertEquals(4_000_000L, out.clip("mic")!!.startUs)
        assertEquals(1_000_000L, out.clip("ref")!!.startUs)
    }

    @Test fun alignRefusesSpeedChangesAndStartsBeforeZero() {
        val t = timeline(listOf(audio("ref", 0, 5_000_000)), listOf(audio("mic", 1_000_000, 5_000_000, speed = 150)))
        assertTrue(SoundSyncEdits.align(t, fm, "ref", "mic", 0, 0, 0) is EditResult.Rejected)
        val u = timeline(listOf(audio("ref", 0, 5_000_000)), listOf(audio("mic", 1_000_000, 5_000_000)))
        assertTrue(SoundSyncEdits.align(u, fm, "ref", "mic", 0, 0, -1_000_000) is EditResult.Rejected)
    }

    @Test fun theAudioOnlyClipMoves() {
        val video = audio("v", 0, 1, link = "L")
        val mic = audio("m", 5, 1)
        assertEquals(video to mic, SoundSyncEdits.mover(mic, video))
        assertEquals(video to mic, SoundSyncEdits.mover(video, mic))
    }
}
