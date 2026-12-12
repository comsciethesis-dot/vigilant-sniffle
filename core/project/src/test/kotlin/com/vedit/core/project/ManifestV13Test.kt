package com.vedit.core.project

import com.vedit.core.model.FrameMath
import com.vedit.core.model.ai.CaptionCue
import com.vedit.core.model.ai.SpokenWord
import com.vedit.core.model.timeline.CaptionEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.text.anim.WordTime
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** M7 Part B: manifest v13 (measured word times on cues, AI-03) and the v12 → v13 migration, on a v12 fixture in the 0.7.0-m7a format. */
class ManifestV13Test {
    private val codec = ManifestCodec()

    private fun v12Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v12.json")) { "fixture missing" }.readText()

    @Test fun v12FixtureOpensUnchangedWithNoWordTimes() {
        val v12Json = ManifestCodec.json.parseToJsonElement(v12Fixture()).jsonObject
        assertEquals(12, (v12Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v12Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertTrue("the fixture has cues", m.timeline.allClips().any { it.second.kind == ClipKind.SUBTITLE })
        assertTrue(m.timeline.allClips().all { it.second.wordTimes == null })
        val v13Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v13 field is added", v12Json, stripV13(v13Json))
        assertEquals("the migration writes exactly what the v13 code writes", stripV14(v13Json), Migrations.v12ToV13(v12Json))
    }

    @Test fun aV12FileThatAlreadyHasWordTimesIsRefused() {
        val v12Json = ManifestCodec.json.parseToJsonElement(v12Fixture()).jsonObject
        val bad = Migrations.v12ToV13(v12Json) + ("schemaVersion" to JsonPrimitive(12))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v12 file with word times is not a real v12 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(12, e.fromVersion)
        }
    }

    @Test fun captionsWithWordTimesRoundTrip() {
        val m = codec.decode(v12Fixture())
        val fm = FrameMath(m.settings.frameRate)
        val clip = m.timeline.allClips().first { it.second.kind == ClipKind.VIDEO }.second
        val src = clip.sourceInUs
        val cue = CaptionCue(src + 200_000, src + 1_200_000, "hello there", listOf(SpokenWord("hello", src + 200_000, src + 600_000), SpokenWord("there", src + 600_000, src + 1_200_000)))
        val t = (CaptionEdits.add(m.timeline, fm, clip.id, listOf(cue), "Captions") as EditResult.Applied).timeline
        val added = t.allClips().map { it.second }.single { it.text == "hello there" }
        assertEquals(2, added.wordTimes!!.size)
        val changed = m.copy(timeline = t)
        val back = codec.decode(codec.encode(changed))
        assertEquals(changed.copy(schemaVersion = ManifestCodec.CURRENT_SCHEMA_VERSION), back)
        assertEquals(added.wordTimes, back.timeline.clip(added.id)!!.wordTimes)
        assertTrue(added.wordTimes!!.first() == WordTime(added.wordTimes!!.first().startUs, added.wordTimes!!.first().endUs))
    }
}
