package com.vedit.core.model.ai

import com.vedit.core.model.text.anim.EstimatedWordTiming
import com.vedit.core.model.text.anim.MeasuredWordTiming
import com.vedit.core.model.text.anim.WordTime
import com.vedit.core.model.timeline.CaptionEdits
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.add
import com.vedit.core.model.timeline.clipsOn
import com.vedit.core.model.timeline.f
import com.vedit.core.model.timeline.fm25
import com.vedit.core.model.timeline.ok
import com.vedit.core.model.timeline.valid
import com.vedit.core.model.timeline.videoWithSound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI-03: captions land on a subtitle track at the clip's timeline times, with word times the caption presets use. */
class CaptionEditsTest {
    private fun cue(a: Long, b: Long, text: String) = CaptionCue(a, b, text, SpeechText.estimate(text, a, b))

    @Test
    fun cuesFollowTheClipsTrimAndSpeed() {
        // The video sits at frame 50 (2 s) and starts 1 s into its source.
        var t = Timeline().add(videoWithSound("v", 10), 50)
        val v = t.clipsOn("Video 1").single()
        t = t.copy(tracks = t.tracks.map { tr -> tr.copy(clips = tr.clips.map { if (it.id == v.id) it.copy(sourceInUs = 1_000_000, endUs = it.endUs - 1_000_000) else it }) })
        val r = CaptionEdits.add(t, fm25, v.id, listOf(cue(2_000_000, 3_000_000, "one two"), cue(500_000, 1_500_000, "before"), cue(100_000, 900_000, "outside"), cue(2_500_000, 4_000_000, "overlap")), "Captions").ok().valid()
        val main = r.clipsOn("Captions")
        // "before" starts before the clip's source: cut to the clip's start; "outside" is not in the clip at all.
        assertEquals(listOf("before", "one two"), main.map { it.text })
        assertEquals(f(50), main[0].startUs)
        assertEquals(3_000_000L, main[1].startUs)
        assertEquals(listOf("overlap"), r.clipsOn("Captions (2)").map { it.text })
        val words = main[1].wordTimes!!
        assertEquals(2, words.size)
        assertEquals(0L, words[0].startUs)
        assertEquals(1_000_000L, words.last().endUs)
        assertTrue(CaptionEdits.add(t, fm25, v.id, emptyList(), "Captions") is EditResult.Rejected)
    }

    @Test
    fun measuredTimesAreUsedOnlyWhileTheyFit() {
        val times = listOf(WordTime(0, 300_000), WordTime(300_000, 1_000_000))
        val m = MeasuredWordTiming.of(times)
        assertEquals(times, m.timings(listOf(3, 5), 1_000_000))
        // Another word count, or a shorter cue: the estimate.
        assertEquals(EstimatedWordTiming.timings(listOf(3, 5, 2), 1_000_000), m.timings(listOf(3, 5, 2), 1_000_000))
        assertEquals(EstimatedWordTiming.timings(listOf(3, 5), 500_000), m.timings(listOf(3, 5), 500_000))
        assertTrue(MeasuredWordTiming.of(null) === EstimatedWordTiming)
    }

    @Test
    fun splittingACueDropsItsWordTimes() {
        var t = Timeline().add(videoWithSound("v", 4), 0)
        val v = t.clipsOn("Video 1").single()
        t = CaptionEdits.add(t, fm25, v.id, listOf(cue(0, 2_000_000, "a b c")), "Captions").ok()
        val c = t.clipsOn("Captions").single()
        val split = ClipEdits.split(t, fm25, 1_000_000, setOf(c.id)).ok()
        split.clipsOn("Captions").forEach { assertNull(it.wordTimes) }
    }
}
