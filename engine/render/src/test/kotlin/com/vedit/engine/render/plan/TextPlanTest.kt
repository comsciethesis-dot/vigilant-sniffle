package com.vedit.engine.render.plan

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.text.SrtCue
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackEdits
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.visual.ClipVisual
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** TXT-01, TXT-08, TXT-09: which text the compositor draws, and with what style and place. */
class TextPlanTest {
    private val fm = FrameMath(FrameRate.FPS_30)
    private fun EditResult.ok(): Timeline = (this as EditResult.Applied).timeline

    @Test fun textAndCuesUnderThePlayheadBottomToTopWithTheirStyles() {
        var t = TextEdits.addText(Timeline(), fm, 0, "Title", TextStyle(size = 100.0)).ok()
        t = TextEdits.importCues(t, fm, listOf(SrtCue(0, 1500, "Hello"), SrtCue(2000, 3000, "World")), "Subs").ok()
        val subs = t.tracks.first { it.kind == TrackKind.SUBTITLE }
        t = TextEdits.setSubtitleY(t, subs.id, 0.4).ok()
        val at1s = TextPlanner.plan(t, 1_000_000)
        assertEquals(listOf("Title", "Hello"), at1s.map { it.text }) // the subtitle track was added on top
        val cue = at1s.last()
        assertEquals(ClipKind.SUBTITLE, cue.kind)
        assertEquals(TextStyle.SUBTITLE_DEFAULT, cue.style)
        assertEquals(ClipVisual(y = 0.4), cue.visual)
        assertEquals(100.0, at1s.first().style.size, 0.0)
        assertEquals(listOf("Title"), TextPlanner.plan(t, 1_700_000).map { it.text })
        assertTrue(TextPlanner.plan(t, 3_500_000).isEmpty())
        val hidden = TrackEdits.setHidden(t, subs.id, true).ok()
        assertEquals(listOf("Title"), TextPlanner.plan(hidden, 1_000_000).map { it.text })
    }
}
