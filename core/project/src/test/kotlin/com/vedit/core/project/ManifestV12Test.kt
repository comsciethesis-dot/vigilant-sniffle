package com.vedit.core.project

import com.vedit.core.model.FrameMath
import com.vedit.core.model.color.ColorDefs
import com.vedit.core.model.color.ColorKeys
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.ColorEdits
import com.vedit.core.model.timeline.EffectEdits
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.Timeline
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** M5 Part C: manifest v12 (a LUT on colour clips, COL-06) and the v11 → v12 migration, on a v11 fixture in the 0.5.0-m5b format. */
class ManifestV12Test {
    private val codec = ManifestCodec()

    private fun v11Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v11.json")) { "fixture missing" }.readText()

    private fun EditResult.t(): Timeline = (this as? EditResult.Applied)?.timeline ?: error((this as EditResult.Rejected).reason)

    @Test fun v11FixtureOpensUnchangedWithNoLuts() {
        val v11Json = ManifestCodec.json.parseToJsonElement(v11Fixture()).jsonObject
        assertEquals(11, (v11Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v11Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        val effects = m.timeline.allClips().mapNotNull { it.second.videoEffect }.toList()
        assertTrue("the fixture has an effect clip", effects.isNotEmpty())
        assertTrue(effects.all { it.lutId == null })
        val v12Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v12 field is added", v11Json, stripV12(v12Json))
        assertEquals("the migration writes exactly what the v12 code writes", stripV13(v12Json), Migrations.v11ToV12(v11Json))
    }

    @Test fun aV11FileThatAlreadyHasALutIsRefused() {
        val v11Json = ManifestCodec.json.parseToJsonElement(v11Fixture()).jsonObject
        val bad = Migrations.v11ToV12(v11Json) + ("schemaVersion" to JsonPrimitive(11))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v11 file with a LUT is not a real v11 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(11, e.fromVersion)
        }
    }

    @Test fun colourClipsWithALutKeyframesAndAChromaKeyRoundTrip() {
        val m = codec.decode(v11Fixture())
        val fm = FrameMath(m.settings.frameRate)
        var t = m.timeline
        val add = EffectEdits.add(t, fm, 0, ColorDefs.ADJUST_ID) as EditResult.Applied
        t = add.timeline
        val id = add.selection!!.single()
        t = ColorEdits.setLut(t, id, "abc123").t()
        t = KeyframeEdits.add(t, fm, id, 0).t()
        t = EffectEdits.setValuesAt(t, fm, id, 0, mapOf(ColorKeys.EXPOSURE to 40.0, ColorKeys.curveY(com.vedit.core.model.color.CurveChannel.RED, 2) to 70.0)).t()
        val key = EffectEdits.add(t, fm, 0, ColorDefs.CHROMA_ID) as EditResult.Applied
        t = key.timeline
        val changed = m.copy(timeline = t)
        val text = codec.encode(changed)
        assertTrue(text.contains("\"lutId\": \"abc123\""))
        val back = codec.decode(text)
        assertEquals(changed.copy(schemaVersion = ManifestCodec.CURRENT_SCHEMA_VERSION), back)
        val clip = back.timeline.clip(id)!!
        assertEquals("abc123", clip.videoEffect!!.lutId)
        assertEquals(40.0, clip.keyframes.single().values.params[ColorKeys.EXPOSURE]!!, 0.0)
        assertNull(back.timeline.clip(key.selection!!.single())!!.videoEffect!!.lutId)
    }
}
