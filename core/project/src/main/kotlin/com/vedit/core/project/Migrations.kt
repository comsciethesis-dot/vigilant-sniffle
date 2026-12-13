package com.vedit.core.project

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * All real migration steps, in order: one function per version step, each with a fixture test
 * (CLAUDE.md). Steps work on the raw JSON and spell out what they write, so they never change when
 * the Kotlin classes change later.
 */
object Migrations {
    val ALL: List<Migration> = listOf(
        Migration(1, ::v1ToV2),
        Migration(2, ::v2ToV3),
        Migration(3, ::v3ToV4),
        Migration(4, ::v4ToV5),
        Migration(5, ::v5ToV6),
        Migration(6, ::v6ToV7),
        Migration(7, ::v7ToV8),
        Migration(8, ::v8ToV9),
        Migration(9, ::v9ToV10),
        Migration(10, ::v10ToV11),
        Migration(11, ::v11ToV12),
        Migration(12, ::v12ToV13),
        Migration(13, ::v13ToV14),
        Migration(14, ::v14ToV15),
        Migration(15, ::v15ToV16),
        Migration(16, ::v16ToV17),
        Migration(17, ::v17ToV18),
        Migration(18, ::v18ToV19),
        Migration(19, ::v19ToV20),
        Migration(20, ::v20ToV21),
        Migration(21, ::v21ToV22),
        Migration(22, ::v22ToV23),
        Migration(23, ::v23ToV24),
        Migration(24, ::v24ToV25),
        Migration(25, ::v25ToV26),
    )

    /**
     * FX-16: v25 → v26 adds `pose` to every clip, null: no clip of a v25 project has a tracked pose, so it opens exactly
     * as it was. A v25 file whose clips already have the field is refused.
     */
    fun v25ToV26(v25: JsonObject): JsonObject {
        val tl = v25["timeline"] as? JsonObject ?: error("a format 25 project has no timeline")
        val tracks = (tl["tracks"] as? JsonArray ?: JsonArray(emptyList())).map { tr ->
            val t = tr as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require("pose" !in c) { "a format 25 clip already has pose" }
                JsonObject(c + ("pose" to JsonNull))
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        return JsonObject(v25 + ("schemaVersion" to JsonPrimitive(26)) + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * FX-15: v24 → v25 adds `bodyMatte` to every clip, false: no clip of a v24 project is set up for body effects, so it
     * opens exactly as it was. A v24 file whose clips already have the field is refused.
     */
    fun v24ToV25(v24: JsonObject): JsonObject {
        val tl = v24["timeline"] as? JsonObject ?: error("a format 24 project has no timeline")
        val tracks = (tl["tracks"] as? JsonArray ?: JsonArray(emptyList())).map { tr ->
            val t = tr as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require("bodyMatte" !in c) { "a format 24 clip already has bodyMatte" }
                JsonObject(c + ("bodyMatte" to JsonPrimitive(false)))
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        return JsonObject(v24 + ("schemaVersion" to JsonPrimitive(25)) + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * PRJ-23: v23 → v24 turns the project's canvas colour (`settings.backgroundColor`, PRJ-22) into a colour clip, so it
     * shows on the timeline and can be trimmed or deleted, and sets the canvas back to opaque black. A black canvas
     * (every project before PRJ-22, and most after) changes nothing but the version. Otherwise the project keeps its
     * look exactly:
     * - no clip on any video track: a 5 s colour clip (snapped to the project's frames) on the bottom video track,
     *   made first when there is none;
     * - otherwise: a new video track below the bottom one ("Video N"), holding one colour clip from 0 to the end of the
     *   last clip, so the colour is still behind everything, as it was.
     * A v23 file that already has a clip of kind COLOR is refused.
     */
    fun v23ToV24(v23: JsonObject): JsonObject {
        val settings = v23["settings"] as? JsonObject ?: error("a format 23 project has no settings")
        val bg = (settings["backgroundColor"] as? JsonPrimitive)?.content?.toLongOrNull()?.toInt() ?: BLACK
        val tl = v23["timeline"] as? JsonObject ?: error("a format 23 project has no timeline")
        fun clipsOf(t: JsonObject): JsonArray = (t["clips"] as? JsonArray).orEmpty()
        val old = (tl["tracks"] as? JsonArray).orEmpty().map { it as JsonObject }
        require(old.none { t -> clipsOf(t).any { ((it as JsonObject)["kind"] as? JsonPrimitive)?.content == "COLOR" } }) {
            "a format 23 project already has a colour clip"
        }
        // Every clip gets `color`, null: only colour clips have one.
        val tracks = old.map { t -> JsonObject(t + ("clips" to JsonArray(clipsOf(t).map { JsonObject((it as JsonObject) + ("color" to JsonNull)) }))) }
        val bumped = v23 + ("schemaVersion" to JsonPrimitive(24))
        if ((bg or BLACK) == BLACK) return JsonObject(bumped + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
        val rate = settings["frameRate"] as? JsonObject ?: error("a format 23 project has no frame rate")
        val fm = com.vedit.core.model.FrameMath(com.vedit.core.model.FrameRate(
            (rate["numerator"] as JsonPrimitive).content.toInt(), (rate["denominator"] as JsonPrimitive).content.toInt()))
        var next = (tl["nextId"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 1L
        fun colourClip(endUs: Long) = JsonObject(mapOf(
            "id" to JsonPrimitive("c${next++}"), "mediaId" to JsonPrimitive(""), "kind" to JsonPrimitive("COLOR"),
            "startUs" to JsonPrimitive(0L), "endUs" to JsonPrimitive(endUs), "color" to JsonPrimitive(bg or BLACK),
        ))
        val video = tracks.withIndex().filter { (it.value["kind"] as? JsonPrimitive)?.content == "VIDEO" }
        val pictures = video.sumOf { clipsOf(it.value).size }
        val end = tracks.maxOfOrNull { t -> clipsOf(t).maxOfOrNull { ((it as JsonObject)["endUs"] as JsonPrimitive).content.toLong() } ?: 0L } ?: 0L
        val fiveSecondsOrMore = fm.timeOf(fm.nearestFrame(maxOf(end, FIVE_SECONDS_US)).coerceAtLeast(1))
        val newTracks: List<JsonObject> = if (pictures == 0 && video.isNotEmpty()) {
            val bottom = video.last().index
            val c = colourClip(fiveSecondsOrMore)
            tracks.mapIndexed { i, t -> if (i == bottom) JsonObject(t + ("clips" to JsonArray(listOf(c)))) else t }
        } else {
            val names = tracks.mapNotNull { (it["name"] as? JsonPrimitive)?.content }.toSet()
            var n = video.size + 1
            while ("Video $n" in names) n++
            val trackId = "t${next++}"
            val track = JsonObject(mapOf(
                "id" to JsonPrimitive(trackId), "kind" to JsonPrimitive("VIDEO"), "name" to JsonPrimitive("Video $n"),
                "clips" to JsonArray(listOf(colourClip(if (pictures == 0) fiveSecondsOrMore else end))),
            ))
            // Below the bottom video track; with none, above the first audio track (or last).
            val firstAudio = tracks.indexOfFirst { (it["kind"] as? JsonPrimitive)?.content == "AUDIO" }
            val at = video.lastOrNull()?.index?.plus(1) ?: if (firstAudio >= 0) firstAudio else tracks.size
            tracks.take(at) + track + tracks.drop(at)
        }
        return JsonObject(bumped + ("settings" to JsonObject(settings + ("backgroundColor" to JsonPrimitive(BLACK)))) +
            ("timeline" to JsonObject(tl + ("tracks" to JsonArray(newTracks)) + ("nextId" to JsonPrimitive(next)))))
    }

    private const val BLACK: Int = 0xFF000000.toInt()
    private const val FIVE_SECONDS_US = 5_000_000L
    private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())

    /**
     * TXT-15: v22 → v23 adds to every text style (a text clip's own, a subtitle track's) the font weight, strikethrough,
     * text direction and gradient fill, written out as the values v22 drew: weight 400 (with Bold on top, as before),
     * no strikethrough, direction from the text, no gradient. A v22 project opens exactly as it was. A v22 file whose
     * styles already have any of the fields is refused.
     */
    fun v22ToV23(v22: JsonObject): JsonObject {
        val tl = v22["timeline"] as? JsonObject ?: error("a format 22 project has no timeline")
        val tracks = (tl["tracks"] as? JsonArray ?: JsonArray(emptyList())).map { tr ->
            val t = tr as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                if ("textStyle" in c) JsonObject(c + ("textStyle" to styleV23(c["textStyle"]))) else c
            }
            val withClips = t + ("clips" to JsonArray(clips))
            JsonObject(if ("textStyle" in t) withClips + ("textStyle" to styleV23(t["textStyle"])) else withClips)
        }
        return JsonObject(v22 + ("schemaVersion" to JsonPrimitive(23)) + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
    }

    private fun styleV23(style: kotlinx.serialization.json.JsonElement?): kotlinx.serialization.json.JsonElement {
        if (style == null || style is JsonNull) return JsonNull
        val s = style as? JsonObject ?: error("a text style is not an object")
        require(V23_STYLE_FIELDS.none { it in s }) { "a format 22 text style already has format 23 fields" }
        return JsonObject(s + mapOf(
            "weight" to JsonPrimitive(400),
            "strikethrough" to JsonPrimitive(false),
            "direction" to JsonPrimitive("AUTO"),
            "gradient" to JsonPrimitive(false),
            "gradientColors" to JsonArray(listOf(JsonPrimitive(0xFFFFEB3B), JsonPrimitive(0xFFFF4081))),
            "gradientAngle" to JsonPrimitive(0.0),
        ))
    }

    private val V23_STYLE_FIELDS = listOf("weight", "strikethrough", "direction", "gradient", "gradientColors", "gradientAngle")

    /**
     * TXT-14: v21 → v22 lets a text clip last the whole video: every clip gets `lasting` false, so a v21 project opens
     * exactly as it was. A v21 file whose clips already have the field is refused.
     */
    fun v21ToV22(v21: JsonObject): JsonObject {
        val tl = v21["timeline"] as? JsonObject ?: error("a format 21 project has no timeline")
        val tracks = (tl["tracks"] as? JsonArray ?: JsonArray(emptyList())).map { tr ->
            val t = tr as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require("lasting" !in c) { "a format 21 clip already has lasting text" }
                JsonObject(c + ("lasting" to JsonPrimitive(false)))
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        return JsonObject(v21 + ("schemaVersion" to JsonPrimitive(22)) + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * PRJ-22: v20 → v21 gives the project a canvas colour: `settings.backgroundColor`, opaque black (-16777216), the
     * colour every older project was drawn on. A v20 project opens exactly as it was. A v20 file that already has the
     * field is refused.
     */
    fun v20ToV21(v20: JsonObject): JsonObject {
        val settings = v20["settings"] as? JsonObject ?: error("a format 20 project has no settings")
        require("backgroundColor" !in settings) { "a format 20 project already has a background colour" }
        val withColour = JsonObject(settings + ("backgroundColor" to JsonPrimitive(0xFF000000.toInt())))
        return JsonObject(v20 + ("schemaVersion" to JsonPrimitive(21)) + ("settings" to withColour))
    }

    /**
     * Backlog item 2 Part B (KF-11): v19 → v20 lets a keyframe key only some properties, each with its own easing: every
     * keyframe gets `only` null (it keys everything, as before) and `channelEasing` empty (every property uses its easing).
     * A v19 project opens exactly as it was. A v19 file whose keyframes already have either field is refused.
     */
    fun v19ToV20(v19: JsonObject): JsonObject {
        val tl = v19["timeline"] as? JsonObject ?: error("a format 19 project has no timeline")
        val tracks = (tl["tracks"] as? JsonArray ?: JsonArray(emptyList())).map { tr ->
            val t = tr as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                val kfs = (c["keyframes"] as? JsonArray ?: JsonArray(emptyList())).map { k ->
                    val kf = k as JsonObject
                    require("only" !in kf && "channelEasing" !in kf) { "a format 19 keyframe already keys single properties" }
                    JsonObject(kf + ("only" to JsonNull) + ("channelEasing" to JsonObject(emptyMap())))
                }
                JsonObject(c + ("keyframes" to JsonArray(kfs)))
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        return JsonObject(v19 + ("schemaVersion" to JsonPrimitive(20)) + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * Backlog item 2 (KF-09): v18 → v19 lets keyframes overshoot: the easing `OVERSHOOT` and custom curves whose control
     * points have y outside 0..1. Nothing is added, so a v18 project opens exactly as it was; the version step only makes
     * older app versions refuse a v19 project instead of misreading its curves. A v18 file that already uses either is
     * refused.
     */
    fun v18ToV19(v18: JsonObject): JsonObject {
        val tl = v18["timeline"] as? JsonObject ?: error("a format 18 project has no timeline")
        for (tr in tl["tracks"] as? JsonArray ?: JsonArray(emptyList())) {
            for (clip in (tr as JsonObject)["clips"] as? JsonArray ?: JsonArray(emptyList())) {
                for (k in (clip as JsonObject)["keyframes"] as? JsonArray ?: JsonArray(emptyList())) {
                    val kf = k as JsonObject
                    require((kf["easing"] as? JsonPrimitive)?.content != "OVERSHOOT") { "a format 18 keyframe already overshoots" }
                    val curve = kf["curve"] as? JsonObject
                    if (curve != null) for (key in listOf("y1", "y2")) {
                        val y = (curve[key] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                        require(y in 0.0..1.0) { "a format 18 curve already overshoots" }
                    }
                }
            }
        }
        return JsonObject(v18 + ("schemaVersion" to JsonPrimitive(19)))
    }

    /**
     * M8 Part D: v17 → v18 adds stabilization (VID-16): every clip gets `stabilization` null. A v17 project has none, so
     * it opens exactly as it was. A v17 file whose clips already have the field is refused.
     */
    fun v17ToV18(v17: JsonObject): JsonObject {
        val tl = v17["timeline"] as? JsonObject ?: error("a format 17 project has no timeline")
        val tracks = (tl["tracks"] as? JsonArray ?: JsonArray(emptyList())).map { tr ->
            val t = tr as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require("stabilization" !in c) { "a format 17 clip is already stabilized" }
                JsonObject(c + ("stabilization" to JsonNull))
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        return JsonObject(v17 + ("schemaVersion" to JsonPrimitive(18)) + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * M8 Part C: v16 → v17 adds track groups (TL-07): every track gets `groupId` null. A v16 project has none, so it
     * opens exactly as it was. A v16 file whose tracks already have the field is refused.
     */
    fun v16ToV17(v16: JsonObject): JsonObject {
        val tl = v16["timeline"] as? JsonObject ?: error("a format 16 project has no timeline")
        val tracks = (tl["tracks"] as? JsonArray ?: JsonArray(emptyList())).map { tr ->
            val t = tr as JsonObject
            require("groupId" !in t) { "a format 16 track is already grouped" }
            JsonObject(t + ("groupId" to JsonNull))
        }
        return JsonObject(v16 + ("schemaVersion" to JsonPrimitive(17)) + ("timeline" to JsonObject(tl + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * M8 Part B2: v15 → v16 adds reversed copies (VID-15): every media item's `metadata` gets `reversedFrom` null. A v15
     * project has none, so it opens exactly as it was. A v15 file that already has the field is refused.
     */
    fun v15ToV16(v15: JsonObject): JsonObject {
        val media = (v15["media"] as? JsonArray ?: JsonArray(emptyList())).map { item ->
            val i = item as JsonObject
            val meta = i["metadata"] as? JsonObject ?: error("a format 15 media item has no metadata")
            require("reversedFrom" !in meta) { "a format 15 media item is already marked as reversed" }
            JsonObject(i + ("metadata" to JsonObject(meta + ("reversedFrom" to JsonNull))))
        }
        return JsonObject(v15 + ("schemaVersion" to JsonPrimitive(16)) + ("media" to JsonArray(media)))
    }

    /**
     * M8 Part B: v14 → v15 adds speed ramps (VID-14): every clip gets `speedCurve` null. A v14 project has none, so it
     * opens exactly as it was. A v14 file whose clips already have the field is refused.
     */
    fun v14ToV15(v14: JsonObject): JsonObject {
        val timeline = v14["timeline"] as? JsonObject ?: error("a format 14 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require("speedCurve" !in c) { "a format 14 clip already has a speed curve" }
                JsonObject(c + ("speedCurve" to JsonNull))
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        return JsonObject(v14 + ("schemaVersion" to JsonPrimitive(15)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * M8 Part A: v13 → v14 adds shape masks to clips (VID-12) and packed-alpha videos (AI-06): every clip's `visual` gets
     * `mask` null and every media item's `metadata` gets `packedAlpha` null. A v13 project has neither, so it opens
     * exactly as it was. A v13 file that already has either field is refused.
     */
    fun v13ToV14(v13: JsonObject): JsonObject {
        val timeline = v13["timeline"] as? JsonObject ?: error("a format 13 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                val visual = c["visual"] as? JsonObject
                if (visual == null) c else {
                    require("mask" !in visual) { "a format 13 clip already has a mask" }
                    JsonObject(c + ("visual" to JsonObject(visual + ("mask" to JsonNull))))
                }
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        val media = (v13["media"] as? JsonArray ?: JsonArray(emptyList())).map { item ->
            val i = item as JsonObject
            val meta = i["metadata"] as? JsonObject ?: error("a format 13 media item has no metadata")
            require("packedAlpha" !in meta) { "a format 13 media item already has packed alpha" }
            JsonObject(i + ("metadata" to JsonObject(meta + ("packedAlpha" to JsonNull))))
        }
        return JsonObject(v13 + ("schemaVersion" to JsonPrimitive(14)) + ("media" to JsonArray(media)) +
            ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * M7 Part B: v12 → v13 adds measured word times to subtitle cues (AI-03): every clip gets `wordTimes` null. A v12
     * project has none, so it opens exactly as it was. A v12 file whose clips already have the field is refused.
     */
    fun v12ToV13(v12: JsonObject): JsonObject {
        val timeline = v12["timeline"] as? JsonObject ?: error("a format 12 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require("wordTimes" !in c) { "a format 12 clip already has word times" }
                JsonObject(c + ("wordTimes" to JsonNull))
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        return JsonObject(v12 + ("schemaVersion" to JsonPrimitive(13)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * M5 Part C: v11 → v12 adds a LUT to colour clips (COL-06): every clip's `videoEffect`, where there is one, gets `lutId`
     * null. Colour clips are new effect ids that v11 can't contain, so a v11 project opens exactly as it was. A v11 file whose
     * video effects already have the field is refused.
     */
    fun v11ToV12(v11: JsonObject): JsonObject {
        val timeline = v11["timeline"] as? JsonObject ?: error("a format 11 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                val fx = c["videoEffect"]
                if (fx is JsonObject) {
                    require("lutId" !in fx) { "a format 11 video effect already has a LUT" }
                    JsonObject(c + ("videoEffect" to JsonObject(fx + ("lutId" to JsonNull))))
                } else c
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        return JsonObject(v11 + ("schemaVersion" to JsonPrimitive(12)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * M5 Part B: v10 → v11 adds transitions (FX-08): every track gets `transitions` empty. A v10 project has no
     * transitions, so it opens exactly as it was. A v10 file whose tracks already have the field is refused.
     */
    fun v10ToV11(v10: JsonObject): JsonObject {
        val timeline = v10["timeline"] as? JsonObject ?: error("a format 10 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            require("transitions" !in t) { "a format 10 track already has transitions" }
            JsonObject(t + ("transitions" to JsonArray(emptyList())))
        }
        return JsonObject(v10 + ("schemaVersion" to JsonPrimitive(11)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * M5 Part A: v9 → v10 adds video effects (FX-01): every clip gets `videoEffect` null (only effect clips, new in v10, have
     * one) and every keyframe's values get `params` empty (effect settings, KF-05). Effects tracks and effect clips are new
     * kinds that v9 files can't contain, so a v9 project opens exactly as it was. A v9 file that already has either field
     * is refused.
     */
    fun v9ToV10(v9: JsonObject): JsonObject {
        val timeline = v9["timeline"] as? JsonObject ?: error("a format 9 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require("videoEffect" !in c) { "a format 9 clip already has a video effect" }
                val kfs = (c["keyframes"] as? JsonArray)?.map { k ->
                    val kf = k as JsonObject
                    val values = kf["values"] as? JsonObject ?: error("a keyframe has no values")
                    require("params" !in values) { "a format 9 keyframe already has effect settings" }
                    JsonObject(kf + ("values" to JsonObject(values + ("params" to JsonObject(emptyMap())))))
                }
                JsonObject((if (kfs == null) c else c + ("keyframes" to JsonArray(kfs))) + ("videoEffect" to JsonNull))
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        return JsonObject(v9 + ("schemaVersion" to JsonPrimitive(10)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * M4 Part B: v8 → v9 adds audio effects (AUD-08..AUD-13, voice effects) to every clip and the master sound
     * (AUD-10: export loudness) to the project. Every clip gets effects that change nothing (no voice effect at
     * 100% strength, a flat equalizer, no pitch, no reverb or echo, no Even out, ducking off at −12 dB); the project
     * gets loudness Off, never measured. That is exactly what v8 played. A v8 file that already has either is refused.
     */
    fun v8ToV9(v8: JsonObject): JsonObject {
        require("master" !in v8) { "a format 8 project already has a master sound" }
        val timeline = v8["timeline"] as? JsonObject ?: error("a format 8 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require("effects" !in c) { "a format 8 clip already has effects" }
                JsonObject(c + ("effects" to NO_EFFECTS_V9))
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        val master = JsonObject(mapOf("loudness" to JsonPrimitive("OFF"), "measuredLufs" to JsonNull))
        return JsonObject(
            v8 + ("schemaVersion" to JsonPrimitive(9)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))) +
                ("master" to master),
        )
    }

    /** Version 9's "no effects", spelled out (field order as the v9 classes write it). */
    private val NO_EFFECTS_V9 = JsonObject(
        linkedMapOf(
            "voice" to JsonNull,
            "voiceStrength" to JsonPrimitive(1.0),
            "bassDb" to JsonPrimitive(0.0),
            "middleDb" to JsonPrimitive(0.0),
            "trebleDb" to JsonPrimitive(0.0),
            "pitchSemitones" to JsonPrimitive(0.0),
            "reverbRoom" to JsonPrimitive("ROOM"),
            "reverbAmount" to JsonPrimitive(0.0),
            "echoDelayMs" to JsonPrimitive(300.0),
            "echoAmount" to JsonPrimitive(0.0),
            "evenOut" to JsonPrimitive(0.0),
            "ducking" to JsonPrimitive(false),
            "duckingDb" to JsonPrimitive(-12.0),
        ),
    )

    /**
     * M4 Part A: v7 → v8 adds clip sound (AUD-03, AUD-04, AUD-06) and solo (TL-05). Every clip gets volume 1
     * (100%), no fades and Stereo channels; every keyframe's values get volume 1; every track gets `solo: false`.
     * That is exactly what v7 played. Text animations are not touched. A v7 file that already has any of these
     * fields is refused.
     */
    fun v7ToV8(v7: JsonObject): JsonObject {
        val timeline = v7["timeline"] as? JsonObject ?: error("a format 7 project has no timeline")
        val clipFields = listOf("volume", "fadeInUs", "fadeOutUs", "channels")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            require("solo" !in t) { "a format 7 track already has solo" }
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require(clipFields.none { it in c }) { "a format 7 clip already has sound settings" }
                val keyframes = (c["keyframes"] as? JsonArray ?: JsonArray(emptyList())).map { k ->
                    val kf = k as JsonObject
                    val values = kf["values"] as? JsonObject ?: error("a keyframe has no values")
                    require("volume" !in values) { "a format 7 keyframe already has a volume" }
                    JsonObject(kf + ("values" to JsonObject(values + ("volume" to JsonPrimitive(1.0)))))
                }
                JsonObject(
                    c + ("keyframes" to JsonArray(keyframes)) + ("volume" to JsonPrimitive(1.0)) + ("fadeInUs" to JsonPrimitive(0)) +
                        ("fadeOutUs" to JsonPrimitive(0)) + ("channels" to JsonPrimitive("STEREO")),
                )
            }
            JsonObject(t + ("clips" to JsonArray(clips)) + ("solo" to JsonPrimitive(false)))
        }
        return JsonObject(v7 + ("schemaVersion" to JsonPrimitive(8)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * M3 Part D: v6 → v7 adds text animations (TXT-07). Every clip and every track gets `animation: null`
     * (none), which is what v6 drew. A v6 file that already has the field is refused.
     */
    fun v6ToV7(v6: JsonObject): JsonObject {
        val timeline = v6["timeline"] as? JsonObject ?: error("a format 6 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            require("animation" !in t) { "a format 6 track already has animations" }
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require("animation" !in c) { "a format 6 clip already has animations" }
                JsonObject(c + ("animation" to JsonNull))
            }
            JsonObject(t + ("clips" to JsonArray(clips)) + ("animation" to JsonNull))
        }
        return JsonObject(v6 + ("schemaVersion" to JsonPrimitive(7)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * M3 Part C: v5 → v6 adds keyframes (KF-01) and the scale X/Y stretch (KF-03). Every clip gets an empty
     * `keyframes` list and every clip look gets `scaleX` and `scaleY` of 1, which is what v5 drew. A v5 file
     * that already has any of these fields is refused.
     */
    fun v5ToV6(v5: JsonObject): JsonObject {
        val timeline = v5["timeline"] as? JsonObject ?: error("a format 5 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require("keyframes" !in c) { "a format 5 clip already has keyframes" }
                val visual = c["visual"] as? JsonObject ?: error("a clip has no look")
                require("scaleX" !in visual && "scaleY" !in visual) { "a format 5 clip look already has scale X/Y" }
                // Keys in the order the v6 encoder writes them: scaleX and scaleY right after scale.
                val look = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
                for ((k, v) in visual) {
                    look[k] = v
                    if (k == "scale") { look["scaleX"] = JsonPrimitive(1.0); look["scaleY"] = JsonPrimitive(1.0) }
                }
                require("scaleX" in look) { "a clip look has no scale" }
                JsonObject(c + ("visual" to JsonObject(look)) + ("keyframes" to JsonArray(emptyList())))
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        return JsonObject(v5 + ("schemaVersion" to JsonPrimitive(6)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))))
    }

    /** PRJ-13: v1 → v2 adds an empty timeline. Everything else is kept exactly as it was. */
    fun v1ToV2(v1: JsonObject): JsonObject {
        require(!v1.containsKey("timeline")) { "a format 1 project already has a timeline" }
        val emptyTimeline = JsonObject(
            mapOf(
                "tracks" to JsonArray(emptyList()),
                "markers" to JsonArray(emptyList()),
                "inUs" to JsonNull,
                "outUs" to JsonNull,
                "nextId" to JsonPrimitive(1),
            ),
        )
        return JsonObject(v1 + ("schemaVersion" to JsonPrimitive(2)) + ("timeline" to emptyTimeline))
    }

    /**
     * M3 Part A: v2 → v3 gives every clip its speed (VID-09), freeze flag (VID-10) and look (VID-02..VID-08),
     * written out explicitly as the values v2 meant: normal speed, keep pitch, not frozen, and the picture
     * fitted and centred at full size and opacity, uncropped, unflipped, no background, normal blend.
     */
    fun v2ToV3(v2: JsonObject): JsonObject {
        val timeline = v2["timeline"] as? JsonObject ?: error("a format 2 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require(!c.containsKey("visual")) { "a format 2 clip already has a look" }
                JsonObject(c + mapOf(
                    "speedPercent" to JsonPrimitive(100),
                    "keepPitch" to JsonPrimitive(true),
                    "frozen" to JsonPrimitive(false),
                    "visual" to DEFAULT_VISUAL_V3,
                ))
            }
            JsonObject(t + ("clips" to JsonArray(clips)))
        }
        return JsonObject(v2 + ("schemaVersion" to JsonPrimitive(3)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))))
    }

    /**
     * M3 Part B: v3 → v4 adds text (TXT-01..TXT-11): every clip gets `text` and `textStyle` (null: a media
     * clip), every track gets `textStyle` (null) and `subtitleY` (0.36), and the project an empty `fonts`
     * list. A format 3 file can't hold text, so one that already has these fields is refused.
     */
    fun v3ToV4(v3: JsonObject): JsonObject {
        require(!v3.containsKey("fonts")) { "a format 3 project already has fonts" }
        val timeline = v3["timeline"] as? JsonObject ?: error("a format 3 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            require(!t.containsKey("textStyle")) { "a format 3 track already has a text style" }
            val kind = (t["kind"] as? JsonPrimitive)?.content
            require(kind == "VIDEO" || kind == "AUDIO") { "a format 3 track is of kind $kind" }
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                require(!c.containsKey("text")) { "a format 3 clip already has text" }
                JsonObject(c + mapOf("text" to JsonNull, "textStyle" to JsonNull))
            }
            JsonObject(t + mapOf("clips" to JsonArray(clips), "textStyle" to JsonNull, "subtitleY" to JsonPrimitive(0.36)))
        }
        return JsonObject(v3 + ("schemaVersion" to JsonPrimitive(4)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))) + ("fonts" to JsonArray(emptyList())))
    }

    /**
     * M3 Part B2: v4 → v5 adds to every text style (a text clip's own, a subtitle track's) the text opacity,
     * underline, letter case, glow, shadow opacity and angle, and the box padding, written out as the values
     * v4 drew: opaque letters, no underline, as typed, no glow, padding 0.3. A v4 shadow was offset by
     * `shadowOffset` both right and down with the colour's own alpha; v5 has a distance and an angle, so the
     * same shadow is distance `shadowOffset × √2` at 45° with opacity 1. A v4 file that already has the new
     * fields is refused.
     */
    fun v4ToV5(v4: JsonObject): JsonObject {
        val timeline = v4["timeline"] as? JsonObject ?: error("a format 4 project has no timeline")
        val tracks = (timeline["tracks"] as? JsonArray ?: error("the timeline has no track list")).map { track ->
            val t = track as JsonObject
            val clips = (t["clips"] as? JsonArray ?: JsonArray(emptyList())).map { clip ->
                val c = clip as JsonObject
                JsonObject(c + ("textStyle" to styleV5(c["textStyle"])))
            }
            JsonObject(t + mapOf("clips" to JsonArray(clips), "textStyle" to styleV5(t["textStyle"])))
        }
        return JsonObject(v4 + ("schemaVersion" to JsonPrimitive(5)) + ("timeline" to JsonObject(timeline + ("tracks" to JsonArray(tracks)))))
    }

    private fun styleV5(style: kotlinx.serialization.json.JsonElement?): kotlinx.serialization.json.JsonElement {
        if (style == null || style is JsonNull) return JsonNull
        val s = style as? JsonObject ?: error("a text style is not an object")
        require(V5_STYLE_FIELDS.none { it in s }) { "a format 4 text style already has format 5 fields" }
        val offset = (s["shadowOffset"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: error("a text style has no shadow offset")
        return JsonObject(s + mapOf(
            "shadowOffset" to JsonPrimitive(offset * kotlin.math.sqrt(2.0)),
            "textOpacity" to JsonPrimitive(1.0),
            "underline" to JsonPrimitive(false),
            "textCase" to JsonPrimitive("AS_TYPED"),
            "shadowOpacity" to JsonPrimitive(1.0),
            "shadowAngle" to JsonPrimitive(45.0),
            "boxPadding" to JsonPrimitive(0.3),
            "glow" to JsonPrimitive(false),
            "glowColor" to JsonPrimitive(0xFFFFEB3B),
            "glowIntensity" to JsonPrimitive(0.7),
            "glowSize" to JsonPrimitive(0.2),
        ))
    }

    private val V5_STYLE_FIELDS = listOf("textOpacity", "underline", "textCase", "shadowOpacity", "shadowAngle", "boxPadding", "glow", "glowColor", "glowIntensity", "glowSize")

    /** The default look as format 3 writes it; spelled out so the step never follows later class changes. */
    private val DEFAULT_VISUAL_V3 = JsonObject(mapOf(
        "x" to JsonPrimitive(0.0), "y" to JsonPrimitive(0.0), "scale" to JsonPrimitive(1.0), "rotation" to JsonPrimitive(0.0),
        "flipH" to JsonPrimitive(false), "flipV" to JsonPrimitive(false),
        "crop" to JsonObject(mapOf("left" to JsonPrimitive(0.0), "top" to JsonPrimitive(0.0), "right" to JsonPrimitive(1.0), "bottom" to JsonPrimitive(1.0))),
        "opacity" to JsonPrimitive(1.0), "fit" to JsonPrimitive("FIT"), "background" to JsonPrimitive("NONE"),
        "backgroundColor" to JsonPrimitive(0xFF000000), "blend" to JsonPrimitive("NORMAL"),
    ))
}
