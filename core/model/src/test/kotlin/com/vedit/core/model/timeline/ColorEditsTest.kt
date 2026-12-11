package com.vedit.core.model.timeline

import com.vedit.core.model.color.ColorDefs
import com.vedit.core.model.color.ColorKeys
import com.vedit.core.model.color.ColorPresets
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.preset.EffectPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** COL-01..COL-07, KF-05 (colour), PRV-09, VID-11: colour clips are effect clips with their own edits. */
class ColorEditsTest {
    private fun Timeline.colour(id: String = ColorDefs.ADJUST_ID): List<Clip> = allClips().map { it.second }.filter { it.videoEffect?.effectId == id }.toList()

    @Test fun aClipsAdjustButtonAddsOneAdjustOverItAndThenReopensIt() {
        var t = sampleTimeline()
        val main = t.clipsOn("Video 1")[0]
        val r = ColorEdits.openOnClip(t, main.id, ColorDefs.ADJUST_ID).applied()
        t = r.timeline.valid()
        val c = t.colour().single()
        assertEquals(setOf(c.id), r.selection)
        assertEquals(main.startUs to main.endUs, c.startUs to c.endUs)
        assertEquals(EffectTarget.MAIN_TRACK, c.videoEffect!!.target)
        val again = ColorEdits.openOnClip(t, main.id, ColorDefs.ADJUST_ID).applied()
        assertSame("nothing added the second time", t, again.timeline)
        assertEquals(setOf(c.id), again.selection)
        assertTrue(ColorEdits.openOnClip(t, t.clipsOn("Audio 2")[0].id, ColorDefs.ADJUST_ID).refusal().contains("video or photo"))
        assertTrue(ColorEdits.openOnClip(t, main.id, "blur").refusal().contains("Unknown"))
    }

    @Test fun aChromaKeyIsAppliedBeforeTheGradeWhicheverIsAddedFirst() {
        for (keyFirst in listOf(true, false)) {
            var t = sampleTimeline()
            val main = t.clipsOn("Video 1")[0]
            val order = if (keyFirst) listOf(ColorDefs.CHROMA_ID, ColorDefs.ADJUST_ID) else listOf(ColorDefs.ADJUST_ID, ColorDefs.CHROMA_ID)
            for (id in order) t = ColorEdits.openOnClip(t, main.id, id).ok().valid()
            val key = t.tracks.indexOf(t.trackOf(t.colour(ColorDefs.CHROMA_ID).single().id))
            val adjust = t.tracks.indexOf(t.trackOf(t.colour().single().id))
            assertTrue("key first=$keyFirst: the chroma key's track is lower (applies first)", key > adjust)
        }
    }

    @Test fun colourSettingsAreKeyframedLikeEffectSettings() {
        var t = EffectEdits.add(sampleTimeline(), fm25, 0, ColorDefs.ADJUST_ID).ok()
        val id = t.colour().single().id
        t = KeyframeEdits.add(t, fm25, id, 0).ok()
        t = EffectEdits.setValuesAt(t, fm25, id, f(50), mapOf(ColorKeys.TEMPERATURE to 80.0, ColorKeys.curveY(com.vedit.core.model.color.CurveChannel.MASTER, 2) to 70.0)).ok().valid()
        val c = t.colour().single()
        assertEquals(2, c.keyframes.size)
        assertEquals(40.0, c.valuesAt(f(25)).params[ColorKeys.TEMPERATURE]!!, 1e-9)
        assertEquals(60.0, c.valuesAt(f(25)).params[ColorKeys.curveY(com.vedit.core.model.color.CurveChannel.MASTER, 2)]!!, 1e-9)
        // The filter choice holds until the next keyframe.
        t = ColorEdits.setFilter(t, fm25, id, f(50), 3).ok()
        assertEquals(0.0, t.colour().single().valuesAt(f(49)).params[ColorKeys.PRESET_KEY]!!, 0.0)
        assertEquals(3.0, t.colour().single().valuesAt(f(50)).params[ColorKeys.PRESET_KEY]!!, 0.0)
    }

    @Test fun aLutIsSetRemovedAndKeptBySplitAndDuplicate() {
        var t = EffectEdits.add(sampleTimeline(), fm25, 0, ColorDefs.ADJUST_ID).ok()
        val id = t.colour().single().id
        t = ColorEdits.setLut(t, id, "lut1").ok()
        assertEquals("lut1", t.colour().single().videoEffect!!.lutId)
        t = ClipEdits.split(t, fm25, f(30), listOf(id)).ok().valid()
        assertEquals(listOf("lut1", "lut1"), t.colour().map { it.videoEffect!!.lutId })
        t = ColorEdits.setLut(t, id, null).ok()
        assertNull(t.clip(id)!!.videoEffect!!.lutId)
        val chroma = EffectEdits.add(t, fm25, f(300), ColorDefs.CHROMA_ID).applied()
        assertTrue(ColorEdits.setLut(chroma.timeline, chroma.selection!!.single(), "x").refusal().contains("Adjust"))
    }

    @Test fun resetPutsATabsSettingsBack() {
        var t = EffectEdits.add(sampleTimeline(), fm25, 0, ColorDefs.ADJUST_ID).ok()
        val id = t.colour().single().id
        t = EffectEdits.setValuesAt(t, fm25, id, 0, mapOf(ColorKeys.EXPOSURE to 30.0, ColorKeys.CONTRAST to 20.0, ColorKeys.HIGHLIGHTS to 10.0)).ok()
        t = ColorEdits.resetAt(t, fm25, id, 0, ColorKeys.BASIC).ok()
        val v = t.colour().single().videoEffect!!.values
        assertEquals(0.0, v[ColorKeys.EXPOSURE]!!, 0.0)
        assertEquals(0.0, v[ColorKeys.CONTRAST]!!, 0.0)
        assertEquals(10.0, v[ColorKeys.HIGHLIGHTS]!!, 0.0)
    }

    @Test fun beforeAfterRemovesOnlyTheGrading() {
        var t = sampleTimeline()
        assertSame(t, ColorEdits.withoutGrading(t))
        val main = t.clipsOn("Video 1")[0]
        t = ColorEdits.openOnClip(t, main.id, ColorDefs.ADJUST_ID).ok()
        t = ColorEdits.openOnClip(t, main.id, ColorDefs.CHROMA_ID).ok()
        t = EffectEdits.add(t, fm25, f(300), "blur").ok()
        val before = ColorEdits.withoutGrading(t)
        assertTrue(before.colour().isEmpty())
        assertEquals(1, before.colour(ColorDefs.CHROMA_ID).size)
        assertEquals(1, before.colour("blur").size)
    }

    @Test fun aSavedColourPresetBringsItsLut() {
        val values = ColorDefs.ADJUST.defaults + (ColorKeys.SATURATION to 40.0) + (ColorKeys.PRESET_KEY to ColorPresets.BUILT_IN.size.toDouble())
        val p = EffectPreset("Adjust 1", ColorDefs.ADJUST_ID, values, lutId = "lutX")
        val r = PresetEdits.applyEffect(sampleTimeline(), fm25, p, 0).applied()
        val c = r.timeline.clip(r.selection!!.single())!!
        assertEquals("lutX", c.videoEffect!!.lutId)
        assertEquals(40.0, c.videoEffect!!.values[ColorKeys.SATURATION]!!, 0.0)
    }
}
