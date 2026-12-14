package com.vedit.core.project

import com.vedit.core.model.CanvasColor
import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.DropEdits
import com.vedit.core.model.timeline.TimelineValidator
import com.vedit.core.model.timeline.TrackKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** PRJ-23: manifest v24 (colour clips) and the v23 → v24 migration of the canvas colour, on a v23 fixture with an orange canvas. */
class ManifestV24Test {
    private val codec = ManifestCodec()

    private fun v23Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v23.json")) { "fixture missing" }.readText()
    private fun v23Json(): JsonObject = ManifestCodec.json.parseToJsonElement(v23Fixture()).jsonObject
    private val orange = CanvasColor.rgb(255, 85, 0)

    @Test fun anOrangeCanvasBecomesAColourTrackBelowEverythingAndTheCanvasTurnsBlack() {
        val before = codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), black(v23Json())))
        val m = codec.decode(v23Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertEquals(CanvasColor.BLACK, m.settings.backgroundColor)
        // The old tracks are unchanged and in place; one new video track is added below the old bottom video track.
        val old = before.timeline.tracks
        val new = m.timeline.tracks
        assertEquals(old.size + 1, new.size)
        val main = DropEdits.mainTrack(m.timeline)!!
        assertEquals(old.indexOfLast { it.kind == TrackKind.VIDEO } + 1, new.indexOf(main))
        assertEquals(old, new - main)
        assertEquals("Video 3", main.name)
        val colour = main.clips.single()
        assertEquals(ClipKind.COLOR, colour.kind)
        assertEquals(orange, colour.color)
        assertEquals(0L, colour.startUs)
        assertEquals(before.timeline.durationUs, colour.endUs)
        assertEquals("", colour.mediaId)
        assertEquals(emptyList<String>(), TimelineValidator.problems(m.timeline, FrameMath(m.settings.frameRate)))
        // What the migration writes reads back as exactly this project (the new clip and track leave defaults out).
        assertEquals(m, codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), Migrations.v23ToV24(v23Json()))))
    }

    @Test fun aBlackCanvasOnlyChangesTheVersion() {
        val v23 = black(v23Json())
        val m = codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), v23))
        assertTrue(m.timeline.allClips().none { it.second.kind == ClipKind.COLOR })
        val v24Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("only the v24 field is added", v23, stripV24(v24Json))
        assertEquals("the migration writes exactly what the v24 code writes", stripV25(v24Json), Migrations.v23ToV24(v23))
    }

    @Test fun anEmptyProjectOnAColourGetsAFiveSecondColourClipOnItsMainTrack() {
        val emptied = withTracks(v23Json()) { tracks -> tracks.map { JsonObject(it + ("clips" to JsonArray(emptyList()))) } }
        val m = codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), emptied))
        val main = DropEdits.mainTrack(m.timeline)!!
        assertEquals("Video 1", main.name)
        val colour = main.clips.single()
        assertEquals(orange, colour.color)
        val fm = FrameMath(m.settings.frameRate)
        assertEquals(fm.timeOf(fm.nearestFrame(5_000_000)), colour.endUs)
        assertEquals(1, m.timeline.clipCount)
        assertEquals(emptyList<String>(), TimelineValidator.problems(m.timeline, fm))
    }

    @Test fun aProjectWithNoVideoTrackGetsOneBelowItsOtherLayers() {
        val noVideo = withTracks(v23Json()) { tracks -> tracks.filter { (it["kind"] as JsonPrimitive).content !in setOf("VIDEO", "AUDIO") } }
        val m = codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), noVideo))
        val main = DropEdits.mainTrack(m.timeline)!!
        assertEquals(m.timeline.tracks.size - 1, m.timeline.tracks.indexOf(main))
        assertEquals(orange, main.clips.single().color)
        assertEquals(emptyList<String>(), TimelineValidator.problems(m.timeline, FrameMath(m.settings.frameRate)))
    }

    @Test fun aV23FileWithAColourClipIsRefused() {
        val bad = Migrations.v23ToV24(v23Json()) + ("schemaVersion" to JsonPrimitive(23))
        try {
            codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), JsonObject(bad)))
            fail("a v23 file with a colour clip is not a real v23 file")
        } catch (e: ManifestException.MigrationFailed) {
            assertEquals(23, e.fromVersion)
        }
    }

    @Test fun colourClipsRoundTrip() {
        val m = codec.decode(v23Fixture())
        val back = codec.decode(codec.encode(m))
        assertEquals(m, back)
    }

    private fun black(v23: JsonObject): JsonObject {
        val s = v23.getValue("settings").jsonObject
        return JsonObject(v23 + ("settings" to JsonObject(s + ("backgroundColor" to JsonPrimitive(CanvasColor.BLACK)))))
    }

    private fun withTracks(v23: JsonObject, change: (List<JsonObject>) -> List<JsonObject>): JsonObject {
        val tl = v23.getValue("timeline").jsonObject
        val tracks = change((tl.getValue("tracks") as JsonArray).map { it.jsonObject })
        return JsonObject(v23 + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
    }
}
