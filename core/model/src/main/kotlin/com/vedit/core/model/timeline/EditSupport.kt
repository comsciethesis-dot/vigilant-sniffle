package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

/**
 * Outcome of one edit. An edit is a pure function `Timeline → EditResult`: either the new timeline,
 * or the reason the edit was refused (shown to the owner as-is). The input timeline is never changed.
 */
sealed interface EditResult {
    /** [selection], when not null, is the clip selection the edit suggests afterwards (for example pasted clips). */
    data class Applied(val timeline: Timeline, val selection: Set<String>? = null) : EditResult

    data class Rejected(val reason: String) : EditResult
}

internal fun applied(t: Timeline, selection: Set<String>? = null): EditResult = EditResult.Applied(t, selection)
internal fun rejected(reason: String): EditResult = EditResult.Rejected(reason)

/** Hands out fresh ids from [Timeline.nextId]; call [commit] to store the advanced counter. */
internal class IdGen(private var next: Long) {
    fun track(): String = "t${next++}"
    fun clip(): String = "c${next++}"
    fun link(): String = "l${next++}"
    fun marker(): String = "k${next++}"
    fun group(): String = "g${next++}"
    fun commit(t: Timeline): Timeline = t.copy(nextId = next)
}

internal fun Timeline.ids(): IdGen = IdGen(nextId)

/** Reason to refuse editing clips on any of [trackIds], or null if none of them is locked. */
internal fun Timeline.lockedReason(trackIds: Collection<String>): String? {
    val locked = tracks.firstOrNull { it.id in trackIds && it.locked } ?: return null
    return "Track \"${locked.name}\" is locked. Unlock it to edit its clips."
}

/** Track ids holding any of [clipIds]. */
internal fun Timeline.trackIdsOf(clipIds: Collection<String>): Set<String> =
    tracks.filter { t -> t.clips.any { it.id in clipIds } }.map { it.id }.toSet()

internal fun Timeline.replaceTracks(changed: Map<String, Track>): Timeline =
    copy(tracks = tracks.map { changed[it.id] ?: it })

internal fun Track.sorted(): Track = copy(clips = clips.sortedWith(compareBy({ it.startUs }, { it.id })))

/** The first clip on this track (other than [ignore]) that overlaps `[startUs, endUs)`, or null. */
internal fun Track.overlapping(startUs: Long, endUs: Long, ignore: Set<String> = emptySet()): Clip? =
    clips.firstOrNull { it.id !in ignore && it.startUs < endUs && startUs < it.endUs }

/** Removes link ids that no longer join at least two clips. */
/** Ends track groups (TL-07) that have fewer than two tracks left. */
internal fun Timeline.normalizeGroups(): Timeline {
    val counts = tracks.mapNotNull { it.groupId }.groupingBy { it }.eachCount()
    if (counts.values.all { it >= 2 }) return this
    return copy(tracks = tracks.map { if (it.groupId != null && counts[it.groupId]!! < 2) it.copy(groupId = null) else it })
}

internal fun Timeline.normalizeLinks(): Timeline {
    val counts = HashMap<String, Int>()
    allClips().forEach { (_, c) -> c.linkId?.let { counts[it] = (counts[it] ?: 0) + 1 } }
    if (counts.values.all { it >= 2 }) return this
    return copy(tracks = tracks.map { t ->
        if (t.clips.none { c -> c.linkId != null && counts[c.linkId]!! < 2 }) t
        else t.copy(clips = t.clips.map { c -> if (c.linkId != null && counts[c.linkId]!! < 2) c.copy(linkId = null) else c })
    })
}

/** Frame index helpers on clips. */
internal fun FrameMath.startFrame(c: Clip): Long = frameOf(c.startUs)
internal fun FrameMath.endFrame(c: Clip): Long = frameOf(c.endUs)
internal fun FrameMath.frames(c: Clip): Long = frameOf(c.endUs) - frameOf(c.startUs)

/** The clip moved to start at frame [startFrame], keeping its length in frames and its animation. */
internal fun FrameMath.placeAt(c: Clip, startFrame: Long): Clip {
    val n = frames(c)
    return canonicalKeyframes(c.copy(startUs = timeOf(startFrame), endUs = timeOf(startFrame + n)))
}

/** The clip shifted by [deltaFrames] frames, keeping its animation. */
internal fun FrameMath.shift(c: Clip, deltaFrames: Long): Clip =
    if (deltaFrames == 0L) c else canonicalKeyframes(c.copy(startUs = timeOf(frameOf(c.startUs) + deltaFrames), endUs = timeOf(frameOf(c.endUs) + deltaFrames)))

/**
 * [c] with each keyframe offset put on the frame grid counted from the clip's start: frame `k` of the clip is
 * at `timeOf(startFrame + k) − startUs`. Moving a clip changes that by up to 1 µs, so every edit that moves a
 * clip calls this, and keyframes always land exactly on the frame times the preview and export draw.
 * Two keyframes on one frame keep the first.
 */
internal fun FrameMath.canonicalKeyframes(c: Clip): Clip {
    if (c.keyframes.isEmpty()) return c
    val kfs = c.keyframes.map { it.copy(offsetUs = timeOf(nearestFrame(c.startUs + it.offsetUs)) - c.startUs) }
        .distinctBy { it.offsetUs }.sortedBy { it.offsetUs }
    return if (kfs == c.keyframes) c else c.copy(keyframes = kfs)
}

/** [c]'s keyframes moved [deltaUs] earlier in the clip (its content starts later, as after a head trim), on the frame grid. */
internal fun FrameMath.keyframesShifted(c: Clip, deltaUs: Long): Clip {
    // A speed ramp (VID-14) stays with the content too.
    val ramped = if (c.speedCurve == null || deltaUs == 0L) c else c.copy(speedCurve = SpeedCurves.shifted(c.speedCurve, deltaUs))
    return if (ramped.keyframes.isEmpty() || deltaUs == 0L) ramped else canonicalKeyframes(ramped.copy(keyframes = ramped.keyframes.map { it.copy(offsetUs = it.offsetUs - deltaUs) }))
}

/**
 * [c]'s source offset after skipping [frames] frames of timeline (negative: going back), at the clip's
 * speed, keeping the source bound valid. Photos stay at 0 and freeze frames keep their still.
 */
internal fun FrameMath.advanceSource(c: Clip, frames: Long, sourceInUs: Long = c.sourceInUs): Long = when {
    c.frozen -> sourceInUs
    !c.isMoving -> 0
    c.speedCurve != null && frames >= 0 -> sourceInUs + c.sourceOffsetAt(timeOf(startFrame(c) + frames) - c.startUs)
    c.speedCurve != null -> sourceInUs - Speed.sourceSpanCeil(c.startUs - timeOf(startFrame(c) + frames), c.startPercent)
    frames >= 0 -> sourceInUs + Speed.sourceSpan(minSpanUs(frames), c.speedPercent)
    else -> sourceInUs - Speed.sourceSpanCeil(maxSpanUs(-frames), c.speedPercent)
}

/**
 * Most frames a clip starting at [sourceInUs] may last without reading past its source at its speed;
 * null for no limit (photos, freeze frames, or no known source length).
 */
internal fun FrameMath.maxFramesFrom(c: Clip, sourceInUs: Long = c.sourceInUs, speedPercent: Int? = null): Long? {
    if (!c.isMoving) return null
    return c.sourceDurationUs?.let { framesWithin(if (speedPercent != null) Speed.timelineWithin(it - sourceInUs, speedPercent) else c.offsetWithin(it - sourceInUs)) }
}

/** Most frames a head trim may move [c]'s start earlier before it reads before its source; null for no limit. */
internal fun FrameMath.maxFramesBefore(c: Clip): Long? =
    if (!c.isMoving) null else framesWithin(Speed.timelineWithin(c.sourceInUs, c.startPercent))

/** Video and text tracks are searched from the bottom upwards, audio tracks from the top down. */
internal fun Timeline.placementOrder(kind: TrackKind): List<Track> =
    if (kind == TrackKind.AUDIO) tracksOf(kind) else tracksOf(kind).asReversed()

/** Name prefix of new tracks of [kind]. */
internal fun trackPrefix(kind: TrackKind): String = when (kind) {
    TrackKind.VIDEO -> "Video"
    TrackKind.AUDIO -> "Audio"
    TrackKind.TEXT -> "Text"
    TrackKind.SUBTITLE -> "Subtitles"
    TrackKind.EFFECT -> "Effects"
}

/**
 * Adds a new empty track of [kind]: text and subtitle tracks go on top of everything, video and effects tracks
 * just above the topmost video track (under text above it), audio tracks at the bottom.
 */
internal fun Timeline.withNewTrack(kind: TrackKind, gen: IdGen, name: String? = null): Pair<Timeline, Track> {
    val prefix = trackPrefix(kind)
    val used = tracks.map { it.name }.toSet()
    var n = tracksOf(kind).size + 1
    while ("$prefix $n" in used) n++
    val track = Track(gen.track(), kind, name ?: "$prefix $n", textStyle = if (kind == TrackKind.SUBTITLE) com.vedit.core.model.text.TextStyle.SUBTITLE_DEFAULT else null)
    val list = when (kind) {
        TrackKind.TEXT, TrackKind.SUBTITLE -> listOf(track) + tracks
        TrackKind.VIDEO, TrackKind.EFFECT -> (tracks.indexOfFirst { it.kind == TrackKind.VIDEO }.takeIf { it >= 0 } ?: tracks.indexOfFirst { it.kind == TrackKind.AUDIO })
            .let { i -> if (i < 0) tracks + track else tracks.take(i) + track + tracks.drop(i) }
        TrackKind.AUDIO -> tracks + track
    }
    return copy(tracks = list) to track
}

/** Adds a new empty track of [kind] at [index] in the track list (a layer: [index] must be within the layers). */
internal fun Timeline.withNewTrackAt(kind: TrackKind, index: Int, gen: IdGen): Pair<Timeline, Track> {
    val prefix = trackPrefix(kind)
    val used = tracks.map { it.name }.toSet()
    var n = tracksOf(kind).size + 1
    while ("$prefix $n" in used) n++
    val track = Track(gen.track(), kind, "$prefix $n")
    val i = index.coerceIn(0, tracks.size)
    return copy(tracks = tracks.take(i) + track + tracks.drop(i)) to track
}
