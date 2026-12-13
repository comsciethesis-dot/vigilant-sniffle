package com.vedit.core.model.timeline

import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.keyframe.Keyframes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** FX-01, FX-02, KF-05: adding, replacing, keyframing and editing effect clips; each change is one edit (one undo step). */
class EffectEditsTest {
    private fun Timeline.effectClips(): List<Clip> = allClips().map { it.second }.filter { it.isEffect }.toList()
    private fun Timeline.only(): Clip = effectClips().single()

    @Test fun addPutsAThreeSecondClipAtThePlayheadOnANewEffectsTrackAboveTheVideo() {
        val t0 = sampleTimeline()
        val r = EffectEdits.add(t0, fm25, f(10) + 3, "vhs").applied()
        val t = r.timeline.valid()
        val c = t.only()
        assertEquals(setOf(c.id), r.selection)
        assertEquals(f(10), c.startUs)
        assertEquals(f(10 + 75), c.endUs)
        assertEquals("vhs", c.videoEffect!!.effectId)
        assertEquals(EffectTarget.ALL_BELOW, c.videoEffect!!.target)
        assertEquals(40.0, c.videoEffect!!.values["noise"]!!, 0.0)
        val fxTrack = t.trackOf(c.id)!!
        assertEquals(TrackKind.EFFECT, fxTrack.kind)
        assertEquals("Effects 1", fxTrack.name)
        assertEquals("directly above the top video track", t.tracks.indexOfFirst { it.kind == TrackKind.VIDEO } - 1, t.tracks.indexOf(fxTrack))
        // A second effect at the same time goes on a new track above the first, so it stacks on top.
        val t2 = EffectEdits.add(t, fm25, f(20), "blur").ok().valid()
        val second = t2.effectClips().first { it.videoEffect!!.effectId == "blur" }
        assertTrue(t2.tracks.indexOf(t2.trackOf(second.id)) < t2.tracks.indexOfFirst { it.id == fxTrack.id })
        // Later, after the first ends, the first track has room again.
        val t3 = EffectEdits.add(t2, fm25, f(200), "grain").ok().valid()
        assertEquals(fxTrack.id, t3.trackOf(t3.effectClips().first { it.videoEffect!!.effectId == "grain" }.id)!!.id)
    }

    @Test fun addEndsWithTheClipUnderThePlayheadWhenThatIsSooner() {
        val t = EffectEdits.add(sampleTimeline(), fm25, f(240), "blur").ok().valid()
        val c = t.only()
        assertEquals(f(240), c.startUs)
        assertEquals("the first video ends at frame 250", f(250), c.endUs)
        // On an empty timeline: three seconds.
        assertEquals(3_000_000L, EffectEdits.add(Timeline(), fm25, 0, "blur").ok().only().durationUs)
        assertTrue(EffectEdits.add(Timeline(), fm25, 0, "no_such").refusal().isNotBlank())
    }

    @Test fun addOnClipSpansTheClipAndAppliesToItsLayerOnly() {
        var t = sampleTimeline()
        val main = t.clipsOn("Video 1")[1]
        t = EffectEdits.addOnClip(t, main.id, "blur").ok().valid()
        val c = t.only()
        assertEquals(main.startUs to main.endUs, c.startUs to c.endUs)
        assertEquals(EffectTarget.MAIN_TRACK, c.videoEffect!!.target)
        assertEquals(t.tracks.indexOf(t.named("Video 1")) - 1, t.tracks.indexOf(t.trackOf(c.id)))
        // On an overlay's track: One layer, that track.
        t = t.add(photo("p1"), 30)
        val overlay = t.tracks.first { it.kind == TrackKind.VIDEO && it.name != "Video 1" }.clips.first()
        val t2 = EffectEdits.addOnClip(t, overlay.id, "grain").ok().valid()
        val fx = t2.effectClips().first { it.videoEffect!!.effectId == "grain" }.videoEffect!!
        assertEquals(EffectTarget.ONE_LAYER, fx.target)
        assertEquals(t.trackOf(overlay.id)!!.id, fx.targetTrackId)
        assertTrue(EffectEdits.addOnClip(t, t.clipsOn("Audio 2").first().id, "blur").refusal().contains("video, photo or colour"))
    }

    @Test fun settingKeyframesInterpolateWithTheKeyframesEasing() {
        var t = EffectEdits.add(sampleTimeline(), fm25, 0, "blur").ok()
        val id = t.only().id
        t = EffectEdits.setValuesAt(t, fm25, id, 0, mapOf("strength" to 0.0)).ok()
        t = KeyframeEdits.add(t, fm25, id, 0).ok()
        t = EffectEdits.setValuesAt(t, fm25, id, f(50), mapOf("strength" to 100.0)).ok().valid()
        val c = t.only()
        assertEquals(2, c.keyframes.size)
        assertEquals(50.0, c.valuesAt(f(25)).params["strength"]!!, 1e-9)
        t = KeyframeEdits.setEasing(t, id, 0, Easing.EASE_IN).ok()
        val eased = t.only()
        val expected = 100.0 * com.vedit.core.model.keyframe.BezierCurve.EASE_IN.progress(0.5)
        assertEquals(expected, eased.valuesAt(f(25)).params["strength"]!!, 1e-9)
        assertTrue(expected < 40.0)
        // The editor reads the keyframe's own value on it, and the animated value between.
        assertEquals(100.0, EffectEdits.valuesAt(fm25, eased, f(50))["strength"]!!, 0.0)
        assertEquals(expected, EffectEdits.valuesAt(fm25, eased, f(25))["strength"]!!, 1e-9)
    }

    @Test fun choicesHoldUntilTheNextKeyframeAndColoursBlendPerChannel() {
        var t = EffectEdits.add(sampleTimeline(), fm25, 0, "vignette").ok()
        val id = t.only().id
        t = KeyframeEdits.add(t, fm25, id, 0).ok()
        t = EffectEdits.setValuesAt(t, fm25, id, f(50), mapOf("colour.r" to 1.0, "colour.g" to 0.5)).ok()
        val mid = t.only().valuesAt(f(25)).params
        assertEquals(0.5, mid["colour.r"]!!, 1e-9)
        assertEquals(0.25, mid["colour.g"]!!, 1e-9)
        assertEquals(0.0, mid["colour.b"]!!, 1e-9)
        var g = EffectEdits.add(sampleTimeline(), fm25, 0, "grain").ok()
        val gid = g.only().id
        g = KeyframeEdits.add(g, fm25, gid, 0).ok()
        g = EffectEdits.setValuesAt(g, fm25, gid, f(50), mapOf("type#" to 1.0)).ok()
        assertEquals(0.0, g.only().valuesAt(f(49)).params["type#"]!!, 0.0)
        assertEquals(1.0, g.only().valuesAt(f(50)).params["type#"]!!, 0.0)
    }

    @Test fun splitKeepsSettingsKeyframesAndSeedAndTheEffectTimeCarriesOn() {
        var t = EffectEdits.add(sampleTimeline(), fm25, 0, "camera_shake").ok()
        val id = t.only().id
        t = KeyframeEdits.add(t, fm25, id, 0).ok()
        t = EffectEdits.setValuesAt(t, fm25, id, f(60), mapOf("strength" to 90.0, "speed" to 10.0)).ok()
        val before = t.only()
        t = ClipEdits.split(t, fm25, f(30), setOf(id)).ok().valid()
        val (left, right) = t.effectClips().sortedBy { it.startUs }
        assertEquals(before.videoEffect!!.seed, right.videoEffect!!.seed)
        assertEquals(f(30), right.videoEffect!!.timeOffsetUs)
        for (us in listOf(0L, f(10), f(29))) assertEquals(before.valuesAt(us), left.valuesAt(us))
        for (us in listOf(f(30), f(45), f(60), f(70))) assertEquals(before.valuesAt(us).params["strength"]!!, right.valuesAt(us).params["strength"]!!, 1e-9)
        // The drive at a moment is identical before and after the split.
        val aspect = 16.0 / 9
        for (us in listOf(f(5), f(31), f(55))) {
            val a = com.vedit.core.model.effect.EffectRegistry.driveAt(before, us, aspect)!!.second
            val clip = if (us < f(30)) left else right
            val b = com.vedit.core.model.effect.EffectRegistry.driveAt(clip, us, aspect)!!.second
            assertTrue("drive at $us", a.p.contentEquals(b.p))
        }
    }

    @Test fun duplicateCopiesAndTrimKeepsSettings() {
        var t = EffectEdits.add(sampleTimeline(), fm25, 0, "wave").ok()
        val id = t.only().id
        t = EffectEdits.setValuesAt(t, fm25, id, 0, mapOf("strength" to 80.0)).ok()
        t = EffectEdits.setTarget(t, id, EffectTarget.MAIN_TRACK).ok()
        val dup = ClipPlacement.duplicate(t, fm25, setOf(id)).ok().valid()
        val copy = dup.effectClips().first { it.id != id }
        assertEquals(t.only().videoEffect, copy.videoEffect)
        assertEquals(t.only().endUs, copy.startUs)
        val trimmed = TrimEdits.trim(t, fm25, id, ClipEdge.HEAD, f(10)).ok().valid().only()
        assertEquals(80.0, trimmed.videoEffect!!.values["strength"]!!, 0.0)
        assertEquals(EffectTarget.MAIN_TRACK, trimmed.videoEffect!!.target)
        assertEquals("the effect's time stays with the content", f(10), trimmed.videoEffect!!.timeOffsetUs)
        val tail = TrimEdits.trim(t, fm25, id, ClipEdge.TAIL, f(40)).ok().valid().only()
        assertEquals(t.only().videoEffect, tail.videoEffect)
    }

    @Test fun replaceKeepsSharedSettingsAndResetsTheRest() {
        var t = EffectEdits.add(sampleTimeline(), fm25, 0, "vhs").ok()
        val id = t.only().id
        t = EffectEdits.setValuesAt(t, fm25, id, 0, mapOf("strength" to 20.0, "noise" to 90.0)).ok()
        t = EffectEdits.setTarget(t, id, EffectTarget.MAIN_TRACK).ok()
        t = KeyframeEdits.add(t, fm25, id, 0).ok()
        t = EffectEdits.replace(t, id, "glitch").ok().valid()
        val c = t.only()
        assertEquals("glitch", c.videoEffect!!.effectId)
        assertEquals(20.0, c.videoEffect!!.values["strength"]!!, 0.0)
        assertEquals("Speed starts at its default", 50.0, c.videoEffect!!.values["speed"]!!, 0.0)
        assertNull(c.videoEffect!!.values["noise"])
        assertEquals(EffectTarget.MAIN_TRACK, c.videoEffect!!.target)
        assertEquals(setOf("strength", "speed"), c.keyframes.single().values.params.keys)
        assertEquals(20.0, c.keyframes.single().values.params["strength"]!!, 0.0)
    }

    @Test fun applyToOffersOnlyLayersBelowAndRefusesOthers() {
        var t = sampleTimeline().add(photo("p1"), 30)
        val overlayTrack = t.tracks.first { it.kind == TrackKind.VIDEO && it.name != "Video 1" }
        t = EffectEdits.add(t, fm25, 0, "blur").ok()
        val id = t.only().id
        assertEquals(listOf(overlayTrack.id, t.named("Video 1").id), EffectEdits.layersBelow(t, id).map { it.id })
        t = EffectEdits.setTarget(t, id, EffectTarget.ONE_LAYER, overlayTrack.id).ok()
        assertEquals(overlayTrack.id, t.only().videoEffect!!.targetTrackId)
        t = TextEdits.addText(t, fm25, 0).ok()
        val textTrack = t.tracks.first { it.kind == TrackKind.TEXT }
        assertTrue("text above the effect can't be chosen", EffectEdits.setTarget(t, id, EffectTarget.ONE_LAYER, textTrack.id).refusal().contains("below"))
        assertTrue(EffectEdits.setTarget(t, id, EffectTarget.ONE_LAYER, null).refusal().isNotBlank())
        t = EffectEdits.setTarget(t, id, EffectTarget.ALL_BELOW).ok()
        assertNull(t.only().videoEffect!!.targetTrackId)
    }

    @Test fun eachChangeIsOneUndoStep() {
        var t = sampleTimeline()
        var h = UndoHistory(t)
        t = EffectEdits.add(t, fm25, 0, "blur").ok(); h = h.record(t)
        val id = t.only().id
        t = EffectEdits.setValuesAt(t, fm25, id, 0, mapOf("strength" to 10.0)).ok(); h = h.record(t)
        t = EffectEdits.replace(t, id, "grain").ok(); h = h.record(t)
        h = h.undo()
        assertEquals("blur", h.present.only().videoEffect!!.effectId)
        assertEquals(10.0, h.present.only().videoEffect!!.values["strength"]!!, 0.0)
        h = h.undo()
        assertEquals(50.0, h.present.only().videoEffect!!.values["strength"]!!, 0.0)
        h = h.undo()
        assertTrue(h.present.effectClips().isEmpty())
        assertNotEquals(h.present, h.redo().present)
    }

    @Test fun keyframesUnderEffectsMatchTheModelInterpolation() {
        var t = EffectEdits.add(sampleTimeline(), fm25, 0, "zoom_blur").ok()
        val id = t.only().id
        t = KeyframeEdits.add(t, fm25, id, 0).ok()
        t = EffectEdits.setValuesAt(t, fm25, id, f(40), mapOf("centre.x" to 0.9)).ok()
        val c = t.only()
        assertEquals(Keyframes.valuesAt(c.keyframes, f(20))!!.params["centre.x"]!!, 0.7, 1e-9)
    }
}
