package com.vedit.core.project

import com.vedit.core.model.FrameMath
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.EffectEdits
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * M5 Part A: manifest v10 (effects tracks, effect clips, keyframed effect settings) and the v9 → v10 migration, on a
 * v9 fixture written by the 0.4.0-m4b code (audio effects, master loudness, text keyframes and animations).
 */
class ManifestV10Test {
    private val codec = ManifestCodec()

    private fun v9Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v9.json")) { "fixture missing" }.readText()

    private fun EditResult.t(): Timeline = (this as? EditResult.Applied)?.timeline ?: error((this as EditResult.Rejected).reason)

    @Test fun v9FixtureOpensUnchangedWithNoEffects() {
        val v9Json = ManifestCodec.json.parseToJsonElement(v9Fixture()).jsonObject
        assertEquals(9, (v9Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v9Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        val clips = m.timeline.allClips().map { it.second }.toList()
        assertTrue("every clip has no video effect", clips.all { it.videoEffect == null })
        assertTrue("keyframes have no effect settings", clips.flatMap { it.keyframes }.all { it.values.params.isEmpty() })
        assertTrue("the fixture has keyframes", clips.any { it.keyframes.isNotEmpty() })
        assertFalse(m.timeline.tracks.any { it.kind == TrackKind.EFFECT })

        val v10Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v10 fields are added", v9Json, stripV10(v10Json))
        assertEquals("the migration writes exactly what the v10 code writes", stripV11(v10Json), Migrations.v9ToV10(v9Json))
    }

    @Test fun aV9FileThatAlreadyHasVideoEffectsIsRefused() {
        val v9Json = ManifestCodec.json.parseToJsonElement(v9Fixture()).jsonObject
        val bad = Migrations.v9ToV10(v9Json) + ("schemaVersion" to JsonPrimitive(9))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v9 file with video effects is not a real v9 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(9, e.fromVersion)
        }
    }

    @Test fun effectClipsWithKeyframedSettingsAndApplyToRoundTrip() {
        val m = codec.decode(v9Fixture())
        val fm = FrameMath(m.settings.frameRate)
        var t = EffectEdits.add(m.timeline, fm, 0, "vhs").t()
        val fxId = t.allClips().first { it.second.isEffect }.second.id
        t = KeyframeEdits.add(t, fm, fxId, 0).t()
        t = EffectEdits.setValuesAt(t, fm, fxId, fm.timeOf(30), mapOf("strength" to 100.0)).t()
        val video = t.tracks.firstOrNull { it.kind == TrackKind.VIDEO && it.clips.isNotEmpty() }
        if (video != null) t = EffectEdits.setTarget(t, fxId, EffectTarget.ONE_LAYER, video.id).t()
        val changed = m.copy(timeline = t)
        val back = codec.decode(codec.encode(changed))
        assertEquals(changed.copy(schemaVersion = ManifestCodec.CURRENT_SCHEMA_VERSION), back)
        val clip = back.timeline.clip(fxId)!!
        assertEquals(ClipKind.EFFECT, clip.kind)
        assertEquals(2, clip.keyframes.size)
        assertEquals(100.0, clip.keyframes.last().values.params["strength"]!!, 0.0)
    }

    @Test fun anUnknownEffectLoadsAsADisabledClipAndKeepsItsSettings() {
        val m = codec.decode(v9Fixture())
        val fm = FrameMath(m.settings.frameRate)
        val t = EffectEdits.add(m.timeline, fm, 0, "blur").t()
        val text = codec.encode(m.copy(timeline = t)).replace("\"effectId\": \"blur\"", "\"effectId\": \"future_hologram\"")
        val back = codec.decode(text)
        val clip = back.timeline.allClips().map { it.second }.first { it.isEffect }
        assertTrue(clip.videoEffect!!.disabled)
        assertEquals("future_hologram", clip.videoEffect!!.effectId)
        assertNull(clip.videoEffect!!.def)
        assertEquals(50.0, clip.videoEffect!!.values["strength"]!!, 0.0)
        // Saved again, the id is still there for a version that knows it.
        assertTrue(codec.encode(back).contains("future_hologram"))
    }
}
