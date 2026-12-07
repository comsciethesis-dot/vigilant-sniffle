package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail

/** 25 fps: frames are exactly 40 000 µs, which keeps expected values readable. */
val fm25 = FrameMath(FrameRate.FPS_25)
val fmNtsc = FrameMath(FrameRate.FPS_29_97)

/** Frame [n] at 25 fps, in microseconds. */
fun f(n: Long): Long = fm25.timeOf(n)

fun videoWithSound(id: String = "v1", seconds: Long = 10) = MediaSource(id, MediaType.VIDEO, seconds * 1_000_000, hasAudio = true)
fun silentVideo(id: String = "v2", seconds: Long = 10) = MediaSource(id, MediaType.VIDEO, seconds * 1_000_000, hasAudio = false)
fun song(id: String = "a1", seconds: Long = 30) = MediaSource(id, MediaType.AUDIO, seconds * 1_000_000, hasAudio = true)
fun photo(id: String = "p1") = MediaSource(id, MediaType.IMAGE, null, hasAudio = false)

fun EditResult.ok(): Timeline = when (this) {
    is EditResult.Applied -> timeline
    is EditResult.Rejected -> { fail("expected the edit to apply, but it was refused: $reason"); error("unreachable") }
}

fun EditResult.applied(): EditResult.Applied = this as? EditResult.Applied ?: run { fail("refused: ${(this as EditResult.Rejected).reason}"); error("") }

fun EditResult.refusal(): String = when (this) {
    is EditResult.Rejected -> reason
    is EditResult.Applied -> { fail("expected a refusal, but the edit applied"); error("unreachable") }
}

fun Timeline.valid(fm: FrameMath = fm25): Timeline {
    val problems = TimelineValidator.problems(this, fm)
    assertTrue("invariants broken: $problems", problems.isEmpty())
    return this
}

fun Timeline.add(source: MediaSource, atFrame: Long, fm: FrameMath = fm25): Timeline =
    ClipPlacement.addMedia(this, fm, source, fm.timeOf(atFrame)).ok().valid(fm)

fun Timeline.named(name: String): Track = tracks.first { it.name == name }

fun Timeline.clipsOn(name: String): List<Clip> = named(name).clips

/** Start and end frames of each clip on track [name], at 25 fps. */
fun Timeline.spans(name: String): List<Pair<Long, Long>> = clipsOn(name).map { fm25.frameOf(it.startUs) to fm25.frameOf(it.endUs) }

fun assertSpans(t: Timeline, track: String, vararg expected: Pair<Long, Long>) =
    assertEquals("clips on $track", expected.toList(), t.spans(track))

/**
 * A timeline with "Video 1" (video+linked audio of v1 at frames 0–250, then silent v2 at 250–500)
 * and "Audio 1" with v1's sound, plus "Audio 2" holding a song from frame 100.
 */
fun sampleTimeline(): Timeline {
    var t = Timeline()
    t = t.add(videoWithSound("v1"), 0)
    t = t.add(silentVideo("v2"), 250)
    t = t.add(song("a1"), 100)
    return t
}
