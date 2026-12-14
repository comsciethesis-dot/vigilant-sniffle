package com.vedit.core.project

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaBin
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MarkerEdits
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import java.io.File
import java.nio.file.Files

/** Deterministic clock and ids for tests. */
class TestEnv {
    val root: File = Files.createTempDirectory("vedit-test").toFile()
    var now = 1_700_000_000_000L
    private var nextId = 1
    val clock: () -> Long = { now }
    val ids: () -> String = { "p${nextId++}" }

    fun store(writer: AtomicFileWriter = AtomicFileWriter()) = ProjectStore(root, ManifestCodec(), writer, clock, ids)
    fun backups(store: ProjectStore) = BackupManager(store, AtomicFileWriter(), clock)
}

fun sampleMedia(n: Int): MediaItem = MediaItem(
    id = "m$n",
    uri = "content://com.android.providers.media.documents/document/video%3A$n",
    displayName = "clip$n.mp4",
    type = MediaType.VIDEO,
    metadata = MediaMetadata(
        container = "MP4", mimeType = "video/mp4", videoCodec = "video/avc", audioCodec = "audio/mp4a-latm",
        durationUs = 5_000_000L + n, width = 1920, height = 1080, frameRate = 30.0, rotationDegrees = 90,
        bitrate = 12_000_000, audioSampleRate = 48_000, audioChannels = 2, sizeBytes = 1_000_000L + n,
    ),
    fingerprint = Fingerprint(1_000_000L + n, 5_000_000L + n, "head$n", "tail$n"),
    importedAtMs = 1_700_000_000_000L + n,
    favorite = n % 2 == 0,
    binId = if (n == 1) "b1" else null,
)

val sampleSettings: ProjectSettings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 1080, FrameRate.FPS_29_97)

fun ProjectStore.addMedia(id: String, vararg items: MediaItem): ProjectManifest {
    val m = loadOrThrow(id)
    return save(m.copy(media = m.media + items, bins = listOf(MediaBin("b1", "B-roll"))))
}

/** The v1 manifest fixture, written by the Milestone 1 codec (schema 1, no timeline). */
fun v1Fixture(): String =
    checkNotNull(TestEnv::class.java.getResource("/fixtures/manifest-v1.json")) { "fixture missing" }.readText()

/**
 * A timeline with at least [clips] clips: linked video and sound, photos and songs, some split,
 * spread over as many video and audio tracks as overlaps need, with markers and in/out points.
 */
fun bigTimeline(clips: Int, fm: FrameMath = FrameMath(sampleSettings.frameRate)): Timeline {
    var t = Timeline()
    var at = 0L
    var n = 0
    while (t.clipCount < clips) {
        val source = when (n % 4) {
            0 -> MediaSource("m1", MediaType.VIDEO, 5_000_001, hasAudio = true)
            1 -> MediaSource("p$n", MediaType.IMAGE, null, hasAudio = false)
            2 -> MediaSource("s$n", MediaType.AUDIO, 3_000_000, hasAudio = true)
            else -> MediaSource("m2", MediaType.VIDEO, 5_000_002, hasAudio = false)
        }
        val r = ClipPlacement.addMedia(t, fm, source, at) as EditResult.Applied
        t = r.timeline
        if (n % 5 == 0) {
            val id = r.selection!!.first()
            val c = t.clip(id)!!
            t = (ClipEdits.split(t, fm, (c.startUs + c.endUs) / 2, listOf(id)) as EditResult.Applied).timeline
        }
        if (n % 7 == 0) t = (MarkerEdits.addMarker(t, fm, at, "Marker $n") as EditResult.Applied).timeline
        at += if (n % 3 == 0) 1_000_000 else 4_000_000
        n++
    }
    t = (MarkerEdits.setIn(t, fm, 2_000_000) as EditResult.Applied).timeline
    return (MarkerEdits.setOut(t, fm, at) as EditResult.Applied).timeline
}

/**
 * [root] (a v6 manifest) without what v6 added: each clip's `keyframes` and its look's `scaleX` and `scaleY`,
 * with `schemaVersion` 5, so tests of earlier steps can compare with what the format 5 encoder wrote.
 */
/** A v8 (or later) manifest's JSON without the v8 fields (clip sound, keyframe volume, solo), as format 7. */
fun stripV8(newer: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val root = stripV9(newer)
    val tl = obj(root.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr) - "solo"
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c ->
            val clip = obj(c) - "volume" - "fadeInUs" - "fadeOutUs" - "channels"
            val kfs = (clip["keyframes"] as? kotlinx.serialization.json.JsonArray)?.map { k ->
                val kf = obj(k)
                kotlinx.serialization.json.JsonObject(kf + ("values" to kotlinx.serialization.json.JsonObject(obj(kf.getValue("values")) - "volume")))
            }
            kotlinx.serialization.json.JsonObject(if (kfs != null) clip + ("keyframes" to kotlinx.serialization.json.JsonArray(kfs)) else clip)
        }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(root + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(7)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

/** A v9 (or later) manifest's JSON without the v9 fields (clip effects, master sound), as format 8. */
fun stripV9(newer: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val root = stripV10(newer)
    val tl = obj(root.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c -> kotlinx.serialization.json.JsonObject(obj(c) - "effects") }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(root - "master" + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(8)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

/** A v7 (or later) manifest's JSON without the v7 fields (text animations), as format 6. */
fun stripV7(newer: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val root = stripV8(newer)
    val tl = obj(root.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr) - "animation"
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c -> kotlinx.serialization.json.JsonObject(obj(c) - "animation") }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(root + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(6)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

fun stripV6(newer: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val root = stripV7(newer)
    val tl = obj(root.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c ->
            val clip = obj(c) - "keyframes"
            val visual = clip["visual"]?.let { kotlinx.serialization.json.JsonObject(obj(it) - "scaleX" - "scaleY") }
            kotlinx.serialization.json.JsonObject(if (visual != null) clip + ("visual" to visual) else clip)
        }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(root + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(5)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

/** A v10 (or later) manifest's JSON without the v10 fields (clip video effects, keyframed effect settings), as format 9. */
/** A v11 manifest as the v10 code wrote it: tracks without `transitions` (FX-08). */
/** A v12 manifest (or newer) as v11 wrote it: no `lutId` on video effects (COL-06). */
/** A v14 (or later) manifest's JSON without the v14 fields (masks, packed alpha), as format 13. */
/** A v18 (or later) manifest's JSON without the v18 field (clip stabilization, VID-16), as format 17. */
/** A v21 (or later) manifest as v20 wrote it: settings without `backgroundColor`, format 20 (PRJ-22). */
/** A v22 manifest as v21 wrote it: clips without `lasting`, format 21 (TXT-14). */
/** A v24 manifest as v23 wrote it: clips without `color`, format 23 (PRJ-23). Only for projects without colour clips. */
fun stripV24(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 24) stripV25(newer0) else newer0
    val tl = obj(newer.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c -> kotlinx.serialization.json.JsonObject(obj(c) - "color") }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(23)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}
/** A v25 manifest as v24 wrote it: clips without `bodyMatte`, format 24 (FX-15). */
fun stripV25(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 25) stripV26(newer0) else newer0
    val tl = obj(newer.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c -> kotlinx.serialization.json.JsonObject(obj(c) - "bodyMatte") }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(24)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}
/** A v26 manifest as v25 wrote it: clips without `pose`, format 25 (FX-16). */
fun stripV26(newer: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val tl = obj(newer.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c -> kotlinx.serialization.json.JsonObject(obj(c) - "pose") }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(25)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

/** A v23 manifest as v22 wrote it: text styles without weight, strikethrough, direction and gradient, format 22 (TXT-15). */
fun stripV23(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 23) stripV24(newer0) else newer0
    val fields = listOf("weight", "strikethrough", "direction", "gradient", "gradientColors", "gradientAngle")
    fun style(e: kotlinx.serialization.json.JsonElement?): kotlinx.serialization.json.JsonElement? =
        if (e is kotlinx.serialization.json.JsonObject) kotlinx.serialization.json.JsonObject(e - fields) else e
    fun withStyle(o: kotlinx.serialization.json.JsonObject) =
        if ("textStyle" in o) kotlinx.serialization.json.JsonObject(o + ("textStyle" to style(o["textStyle"])!!)) else o
    val tl = obj(newer.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c -> withStyle(obj(c)) }
        withStyle(kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips))))
    }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(22)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

fun stripV22(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 22) stripV23(newer0) else newer0
    val tl = obj(newer.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c -> kotlinx.serialization.json.JsonObject(obj(c) - "lasting") }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(21)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

fun stripV21(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 21) stripV22(newer0) else newer0
    val settings = kotlinx.serialization.json.JsonObject(newer.getValue("settings") as kotlinx.serialization.json.JsonObject - "backgroundColor")
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(20)) + ("settings" to settings))
}

/** A v20 manifest as v19 wrote it: keyframes without `only` and `channelEasing`, format 19 (KF-11). */
fun stripV20(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 20) stripV21(newer0) else newer0
    val tl = obj(newer.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c ->
            val clip = obj(c)
            val kfs = (clip["keyframes"] as? kotlinx.serialization.json.JsonArray)?.map { k -> kotlinx.serialization.json.JsonObject(obj(k) - "only" - "channelEasing") }
            if (kfs == null) clip else kotlinx.serialization.json.JsonObject(clip + ("keyframes" to kotlinx.serialization.json.JsonArray(kfs)))
        }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(19)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

fun stripV18(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 19) stripV20(newer0) else newer0
    val tl = obj(newer.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c -> kotlinx.serialization.json.JsonObject(obj(c) - "stabilization") }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(17)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

fun stripV17(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 17) stripV18(newer0) else newer0
    val tl = obj(newer.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr -> kotlinx.serialization.json.JsonObject(obj(tr) - "groupId") }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(16)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

fun stripV16(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 16) stripV17(newer0) else newer0
    val media = (newer.getValue("media") as kotlinx.serialization.json.JsonArray).map { m ->
        val item = obj(m)
        kotlinx.serialization.json.JsonObject(item + ("metadata" to kotlinx.serialization.json.JsonObject(obj(item.getValue("metadata")) - "reversedFrom")))
    }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(15)) + ("media" to kotlinx.serialization.json.JsonArray(media)))
}

fun stripV15(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 15) stripV16(newer0) else newer0
    val tl = obj(newer.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c -> kotlinx.serialization.json.JsonObject(obj(c) - "speedCurve") }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(14)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

fun stripV14(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 14) stripV15(newer0) else newer0
    val tl = obj(newer.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c ->
            val clip = obj(c)
            val visual = clip["visual"]?.let { kotlinx.serialization.json.JsonObject(obj(it) - "mask") }
            kotlinx.serialization.json.JsonObject(if (visual != null) clip + ("visual" to visual) else clip)
        }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    val media = (newer.getValue("media") as kotlinx.serialization.json.JsonArray).map { m ->
        val item = obj(m)
        kotlinx.serialization.json.JsonObject(item + ("metadata" to kotlinx.serialization.json.JsonObject(obj(item.getValue("metadata")) - "packedAlpha")))
    }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(13)) +
        ("media" to kotlinx.serialization.json.JsonArray(media)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

fun stripV13(newer0: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val newer = if ((newer0["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 13) stripV14(newer0) else newer0
    val tl = obj(newer.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c -> kotlinx.serialization.json.JsonObject(obj(c) - "wordTimes") }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(newer + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(12)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

fun stripV12(newer: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val root = if ((newer["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 12) stripV13(newer) else newer
    val tl = obj(root.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c ->
            val clip = obj(c)
            val fx = clip["videoEffect"]
            if (fx is kotlinx.serialization.json.JsonObject) kotlinx.serialization.json.JsonObject(clip + ("videoEffect" to kotlinx.serialization.json.JsonObject(fx - "lutId"))) else clip
        }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(root + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(11)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

fun stripV11(newer: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val root = if ((newer["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 11) stripV12(newer) else newer
    val tl = obj(root.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr -> kotlinx.serialization.json.JsonObject(obj(tr) - "transitions") }
    return kotlinx.serialization.json.JsonObject(root + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(10)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}

fun stripV10(newer: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
    fun obj(e: kotlinx.serialization.json.JsonElement) = e as kotlinx.serialization.json.JsonObject
    val root = if ((newer["schemaVersion"] as kotlinx.serialization.json.JsonPrimitive).content.toInt() > 10) stripV11(newer) else newer
    val tl = obj(root.getValue("timeline"))
    val tracks = (tl.getValue("tracks") as kotlinx.serialization.json.JsonArray).map { tr ->
        val t = obj(tr)
        val clips = (t.getValue("clips") as kotlinx.serialization.json.JsonArray).map { c ->
            val clip = obj(c) - "videoEffect"
            val kfs = (clip["keyframes"] as? kotlinx.serialization.json.JsonArray)?.map { k ->
                val kf = obj(k)
                kotlinx.serialization.json.JsonObject(kf + ("values" to kotlinx.serialization.json.JsonObject(obj(kf.getValue("values")) - "params")))
            }
            kotlinx.serialization.json.JsonObject(if (kfs == null) clip else clip + ("keyframes" to kotlinx.serialization.json.JsonArray(kfs)))
        }
        kotlinx.serialization.json.JsonObject(t + ("clips" to kotlinx.serialization.json.JsonArray(clips)))
    }
    return kotlinx.serialization.json.JsonObject(root + ("schemaVersion" to kotlinx.serialization.json.JsonPrimitive(9)) +
        ("timeline" to kotlinx.serialization.json.JsonObject(tl + ("tracks" to kotlinx.serialization.json.JsonArray(tracks)))))
}
