package com.vedit.core.model.timeline

import com.vedit.core.model.preset.EffectPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** FX-11: a saved effect is added at the playhead, over a picture clip, or replaces an effect, with its settings, in one step. */
class PresetEditsTest {
    private val preset = EffectPreset("Blur 1", "blur", mapOf("strength" to 80.0))

    private fun effectClips(t: Timeline) = t.allClips().map { it.second }.filter { it.isEffect }.toList()

    @Test fun atThePlayheadWithItsSettings() {
        val r = PresetEdits.applyEffect(sampleTimeline(), fm25, preset, f(10)).applied()
        val clip = effectClips(r.timeline).single()
        assertEquals(setOf(clip.id), r.selection)
        assertEquals("blur", clip.videoEffect!!.effectId)
        assertEquals(80.0, clip.videoEffect!!.values["strength"]!!, 0.0)
    }

    @Test fun overAPictureClipAndReplacingAnEffect() {
        val t = sampleTimeline()
        val video = t.named("Video 1").clips.first()
        val over = PresetEdits.applyEffect(t, fm25, preset, f(10), pictureClipId = video.id).ok()
        val clip = effectClips(over).single()
        assertEquals(video.startUs to video.endUs, clip.startUs to clip.endUs)
        val vhs = EffectEdits.add(t, fm25, f(10), "vhs").ok()
        val fxId = effectClips(vhs).single().id
        val replaced = PresetEdits.applyEffect(vhs, fm25, preset, f(10), effectClipId = fxId).applied()
        assertEquals(setOf(fxId), replaced.selection)
        assertEquals("blur", replaced.timeline.clip(fxId)!!.videoEffect!!.effectId)
        assertEquals(80.0, replaced.timeline.clip(fxId)!!.videoEffect!!.values["strength"]!!, 0.0)
    }

    @Test fun anUnknownEffectIsRefused() {
        assertTrue(PresetEdits.applyEffect(sampleTimeline(), fm25, EffectPreset("X 1", "future_x", emptyMap()), 0).refusal().contains("doesn't know"))
    }
}
