package com.vedit.core.model.timeline

import com.vedit.core.model.text.SrtCue
import com.vedit.core.model.text.anim.AnimTab
import com.vedit.core.model.text.anim.TextAnimation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TXT-07: animations as undoable edits; split, duplicate, subtitle tracks and keyframes. */
class TextAnimEditsTest {
    private val all = TextAnimation(
        inId = "in.fade_in", inUs = 400_000, outId = "out.slide_down_out", outUs = 600_000,
        loopId = "loop.donut", loopSpeed = 1.5, captionId = "cap.simple_karaoke",
    )

    private fun textTimeline(): Pair<Timeline, String> {
        val t = TextEdits.addText(Timeline(), fm25, f(0)).ok()
        return t to t.tracks[0].clips[0].id
    }

    @Test fun settingAnimationsIsAnEditAndNoneStoresNothing() {
        val (t0, id) = textTimeline()
        val t1 = TextAnimEdits.setForClips(t0, listOf(id)) { all }.ok().valid()
        assertEquals(all, t1.clip(id)!!.animation)
        // The original timeline is untouched: undo is a snapshot of it.
        assertNull(t0.clip(id)!!.animation)
        var t2 = t1
        for (tab in AnimTab.entries) t2 = TextAnimEdits.setForClips(t2, listOf(id)) { it.with(tab, null) }.ok()
        assertNull(t2.clip(id)!!.animation)
        assertTrue(TextAnimEdits.setForClips(sampleTimeline(), listOf(sampleTimeline().tracks[0].clips[0].id)) { all }.refusal().contains("text clip"))
    }

    @Test fun splitKeepsInOnTheFirstPartOutOnTheSecondAndLoopAndCaptionsOnBoth() {
        val (t0, id) = textTimeline()
        var t = TextAnimEdits.setForClips(t0, listOf(id)) { all }.ok()
        t = ClipEdits.split(t, fm25, f(30), listOf(id)).ok().valid()
        val (a, b) = t.tracks[0].clips
        assertEquals(all.copy(outId = null), a.animation)
        assertEquals(all.copy(inId = null), b.animation)
        assertEquals("loop.donut", b.animation!!.loopId)
        assertEquals("cap.simple_karaoke", a.animation!!.captionId)
        // A text with only an In leaves the second half with no animation at all.
        var only = TextAnimEdits.setForClips(t0, listOf(id)) { TextAnimation(inId = "in.fade_in") }.ok()
        only = ClipEdits.split(only, fm25, f(30), listOf(id)).ok().valid()
        assertEquals("in.fade_in", only.tracks[0].clips[0].animation!!.inId)
        assertNull(only.tracks[0].clips[1].animation)
    }

    @Test fun duplicateCopiesTheAnimations() {
        val (t0, id) = textTimeline()
        val t = TextAnimEdits.setForClips(t0, listOf(id)) { all }.ok()
        val d = ClipPlacement.duplicate(t, fm25, listOf(id)).ok().valid()
        val texts = d.allClips().map { it.second }.filter { it.kind == ClipKind.TEXT }.toList()
        assertEquals(2, texts.size)
        assertTrue(texts.all { it.animation == all })
    }

    @Test fun subtitleAnimationsAreTrackWide() {
        val cues = listOf(SrtCue(0, 1000, "One"), SrtCue(2000, 3000, "Two"))
        val t0 = TextEdits.importCues(Timeline(), fm25, cues, "S").ok()
        val track = t0.tracks[0].id
        val t = TextAnimEdits.setForTrack(t0, track) { it.copy(captionId = "cap.word_highlight", highlightColor = 0xFF00FF00) }.ok().valid()
        assertEquals("cap.word_highlight", t.tracks[0].animation!!.captionId)
        assertTrue(t.tracks[0].clips.all { it.animation == null })
        assertTrue(TextAnimEdits.setForTrack(sampleTimeline(), sampleTimeline().tracks[0].id) { all }.refusal().contains("subtitle"))
    }

    @Test fun animationsNeverTouchKeyframes() {
        val (plain, id) = textTimeline()
        var t0 = KeyframeEdits.add(plain, fm25, id, f(5)).ok()
        t0 = KeyframeEdits.setVisualAt(t0, fm25, listOf(id), f(40)) { it.copy(x = 0.3, opacity = 0.5) }.ok()
        val keyed = t0.clip(id)!!.keyframes
        assertEquals(2, keyed.size)
        val t = TextAnimEdits.setForClips(t0, listOf(id)) { all }.ok()
        assertEquals(keyed, t.clip(id)!!.keyframes)
        assertEquals(t0.clip(id)!!.visual, t.clip(id)!!.visual)
    }

    @Test fun inPlusOutIsNeverLongerThanTheClip() {
        val a = TextAnimation(inId = "in.fade_in", inUs = 2_000_000, outId = "out.fade_out", outUs = 1_000_000)
        for (clip in listOf(3_000_000L, 2_999_999L, 1_000_000L, 333_333L, 1L, 0L)) {
            val (i, o) = a.effectiveDurations(clip)
            assertTrue("$clip: $i + $o", i + o <= clip && i >= 0 && o >= 0)
        }
        assertEquals(2_000_000L to 1_000_000L, a.effectiveDurations(5_000_000))
        assertEquals(1_000_000L to 500_000L, a.effectiveDurations(1_500_000))
        // A None Out takes no room.
        assertEquals(2_000_000L to 0L, a.copy(outId = null).effectiveDurations(5_000_000))
        // Dragging the bar is limited by the other end.
        assertEquals(2_000_000L, a.withIn(9_000_000, 3_000_000).inUs)
        assertEquals(1_000_000L, a.withOut(9_000_000, 3_000_000).outUs)
        assertEquals(TextAnimation.MIN_US, a.withIn(0, 3_000_000).inUs)
    }
}
