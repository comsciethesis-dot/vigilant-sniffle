package com.vedit.core.project

import com.vedit.core.model.keyframe.BezierCurve
import com.vedit.core.model.keyframe.Easing
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** Backlog item 2 (KF-09): manifest v19 (overshooting keyframe curves) and the v18 → v19 migration, on a v18 fixture. */
class ManifestV19Test {
    private val codec = ManifestCodec()

    private fun v18Fixture(): String = checkNotNull(javaClass.getResource("/fixtures/manifest-v18.json")) { "fixture missing" }.readText()

    @Test fun v18FixtureOpensUnchanged() {
        val v18Json = ManifestCodec.json.parseToJsonElement(v18Fixture()).jsonObject
        assertEquals(18, (v18Json["schemaVersion"] as JsonPrimitive).content.toInt())
        val m = codec.decode(v18Fixture())
        assertEquals(ManifestCodec.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        val c10 = m.timeline.clip("c10")!!.keyframes.first()
        assertEquals(Easing.CUSTOM, c10.easing)
        assertEquals(BezierCurve(0.25, 0.1, 0.25, 1.0), c10.curve)
        assertEquals(Easing.EASE_IN_OUT, m.timeline.clip("c17")!!.keyframes.first().easing)
        val v19Json = ManifestCodec.json.parseToJsonElement(codec.encode(m)).jsonObject
        assertEquals("nothing but the version changes", JsonObject(v18Json + ("schemaVersion" to JsonPrimitive(19))), stripV20(v19Json))
        assertEquals("the migration writes exactly what the v19 code wrote", stripV20(v19Json), Migrations.v18ToV19(v18Json))
    }

    @Test fun aV18FileThatAlreadyOvershootsIsRefused() {
        val v18Json = ManifestCodec.json.parseToJsonElement(v18Fixture()).jsonObject
        for (change in listOf<(JsonObject) -> JsonObject>(
            { kf -> JsonObject(kf + ("easing" to JsonPrimitive("OVERSHOOT"))) },
            { kf -> JsonObject(kf + ("easing" to JsonPrimitive("CUSTOM")) + ("curve" to JsonObject(mapOf("x1" to JsonPrimitive(0.3), "y1" to JsonPrimitive(1.5), "x2" to JsonPrimitive(0.6), "y2" to JsonPrimitive(1.0))))) },
        )) {
            val bad = withFirstKeyframe(v18Json, "c17", change)
            try {
                codec.decode(ManifestCodec.json.encodeToString(JsonObject.serializer(), bad))
                fail("a v18 file with an overshooting keyframe is not a real v18 file")
            } catch (e: ManifestException.MigrationFailed) {
                assertEquals(18, e.fromVersion)
            }
        }
    }

    @Test fun overshootingKeyframesRoundTrip() {
        val m = codec.decode(v18Fixture())
        val curve = BezierCurve(0.3, -0.8, 0.7, 1.9)
        val tracks = m.timeline.tracks.map { tr ->
            tr.copy(clips = tr.clips.map { c ->
                if (c.id != "c10") c else c.copy(keyframes = listOf(c.keyframes[0].copy(easing = Easing.OVERSHOOT), c.keyframes[1].copy(easing = Easing.CUSTOM, curve = curve)))
            })
        }
        val changed = m.copy(timeline = m.timeline.copy(tracks = tracks))
        val back = codec.decode(codec.encode(changed))
        assertEquals(changed, back)
        assertEquals(curve, back.timeline.clip("c10")!!.keyframes[1].curve)
    }

    private fun withFirstKeyframe(m: JsonObject, clipId: String, change: (JsonObject) -> JsonObject): JsonObject {
        val tl = m["timeline"] as JsonObject
        val tracks = (tl["tracks"] as JsonArray).map { tr ->
            val t = tr as JsonObject
            JsonObject(t + ("clips" to JsonArray((t["clips"] as JsonArray).map { c ->
                val clip = c as JsonObject
                if ((clip["id"] as JsonPrimitive).content != clipId) clip
                else {
                    val k = clip["keyframes"] as JsonArray
                    JsonObject(clip + ("keyframes" to JsonArray(listOf(change(k[0] as JsonObject)) + k.drop(1))))
                }
            })))
        }
        return JsonObject(m + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
    }
}
