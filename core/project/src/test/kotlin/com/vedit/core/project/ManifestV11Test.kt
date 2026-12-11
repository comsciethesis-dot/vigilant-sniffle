package com.vedit.core.project

import com.vedit.core.model.FrameMath
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.TransitionEdits
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** M5 Part B: manifest v11 (transitions, FX-08) and the v10 → v11 migration, on a v10 fixture written by the 0.5.0-m5a code. */
class ManifestV11Test {
    private val codec = ManifestCodec()

    private fun v10Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v10.json")) { "fixture missing" }.readText()

    private fun EditResult.t(): Timeline = (this as? EditResult.Applied)?.timeline ?: error((this as EditResult.Rejected).reason)

    @Test fun v10FixtureOpensUnchangedWithNoTransitions() {
        val v10Json = ManifestCodec.json.parseToJsonElement(v10Fixture()).jsonObject
        assertEquals(10, (v10Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v10Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertTrue(m.timeline.tracks.all { it.transitions.isEmpty() })
        assertTrue("the fixture has an effect clip", m.timeline.allClips().any { it.second.isEffect })
        val v11Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v11 field is added", v10Json, stripV11(v11Json))
        assertEquals("the migration writes exactly what the v11 code writes", stripV12(v11Json), Migrations.v10ToV11(v10Json))
    }

    @Test fun aV10FileThatAlreadyHasTransitionsIsRefused() {
        val v10Json = ManifestCodec.json.parseToJsonElement(v10Fixture()).jsonObject
        val bad = Migrations.v10ToV11(v10Json) + ("schemaVersion" to JsonPrimitive(10))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v10 file with transitions is not a real v10 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(10, e.fromVersion)
        }
    }

    @Test fun transitionsRoundTripAndCrossfadesAreNeverSaved() {
        val m = codec.decode(v10Fixture())
        val fm = FrameMath(m.settings.frameRate)
        val video = m.timeline.tracks.first { it.kind == TrackKind.VIDEO }
        val a = Clip("ta", "m-video", ClipKind.IMAGE, 0, 2_000_000)
        val b = Clip("tb", "m-video", ClipKind.IMAGE, 2_000_000, 4_000_000)
        val track = video.copy(id = "tv", name = "T", clips = listOf(a, b), transitions = emptyList())
        var t = m.timeline.copy(tracks = listOf(track) + m.timeline.tracks)
        t = TransitionEdits.set(t, fm, "ta", "wipe").t()
        t = TransitionEdits.setEasing(t, "ta", Easing.EASE_OUT).t()
        t = TransitionEdits.setValue(t, "ta", "direction", 3.0).t()
        val changed = m.copy(timeline = t)
        val text = codec.encode(changed)
        assertTrue(text.contains("\"typeId\": \"wipe\""))
        assertTrue("crossfade is runtime only", !text.contains("crossfade\":"))
        val back = codec.decode(text)
        assertEquals(changed.copy(schemaVersion = ManifestCodec.CURRENT_SCHEMA_VERSION), back)
        val tr = back.timeline.track("tv")!!.transitions.single()
        assertEquals(Easing.EASE_OUT, tr.easing)
        assertEquals(3.0, tr.values["direction"]!!, 0.0)
    }
}
