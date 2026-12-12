package com.vedit.core.project

import com.vedit.core.model.PackedAlpha
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.visual.ClipMask
import com.vedit.core.model.visual.MaskShape
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** M8 Part A: manifest v14 (clip masks, VID-12; packed-alpha videos, AI-06) and the v13 → v14 migration, on a v13 fixture in the 0.7.2-m7c format. */
class ManifestV14Test {
    private val codec = ManifestCodec()

    private fun v13Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v13.json")) { "fixture missing" }.readText()

    @Test fun v13FixtureOpensUnchangedWithNoMasks() {
        val v13Json = ManifestCodec.json.parseToJsonElement(v13Fixture()).jsonObject
        assertEquals(13, (v13Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v13Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertTrue(m.timeline.allClips().all { it.second.visual.mask == null })
        assertTrue(m.media.all { it.metadata.packedAlpha == null })
        val v14Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v14 fields are added", v13Json, stripV14(v14Json))
        assertEquals("the migration writes exactly what the v14 code wrote", stripV15(v14Json), Migrations.v13ToV14(v13Json))
    }

    @Test fun aV13FileThatAlreadyHasAMaskIsRefused() {
        val v13Json = ManifestCodec.json.parseToJsonElement(v13Fixture()).jsonObject
        val bad = Migrations.v13ToV14(v13Json) + ("schemaVersion" to JsonPrimitive(13))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v13 file with masks is not a real v13 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(13, e.fromVersion)
        }
    }

    @Test fun masksAndPackedAlphaRoundTrip() {
        val m = codec.decode(v13Fixture())
        val clip = m.timeline.allClips().first { it.second.kind == ClipKind.VIDEO }.second
        val mask = ClipMask(MaskShape.RECTANGLE, x = 0.1, y = -0.2, width = 0.5, height = 0.3, rotation = 15.0, feather = 0.1, roundness = 0.4, invert = true)
        val t = m.timeline.copy(tracks = m.timeline.tracks.map { tr -> tr.copy(clips = tr.clips.map { if (it.id == clip.id) it.copy(visual = it.visual.copy(mask = mask)) else it }) })
        val media = m.media.mapIndexed { i, it -> if (i == 0) it.copy(metadata = it.metadata.copy(packedAlpha = PackedAlpha.RIGHT)) else it }
        val changed = m.copy(timeline = t, media = media)
        val back = codec.decode(codec.encode(changed))
        assertEquals(changed.copy(schemaVersion = ManifestCodec.CURRENT_SCHEMA_VERSION), back)
        assertEquals(mask, back.timeline.clip(clip.id)!!.visual.mask)
        assertEquals(PackedAlpha.RIGHT, back.media[0].metadata.packedAlpha)
    }
}
