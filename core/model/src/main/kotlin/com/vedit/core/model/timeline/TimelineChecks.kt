package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

/** Checks of the timeline's invariants. Used by tests after every edit, and when a project is opened. */
object TimelineValidator {
    fun problems(t: Timeline, fm: FrameMath): List<String> = buildList {
        // Visual tracks (video, text, subtitles) stack in any order (M3 Part B2); audio tracks come after them all.
        val firstAudio = t.tracks.indexOfFirst { it.kind == TrackKind.AUDIO }
        if (firstAudio >= 0 && t.tracks.drop(firstAudio).any { it.kind.isVisual }) add("a video, text, subtitle or effects track is below an audio track")
        val trackIds = t.tracks.map { it.id }
        if (trackIds.size != trackIds.toSet().size) add("duplicate track ids")
        val clipIds = t.allClips().map { it.second.id }.toList()
        if (clipIds.size != clipIds.toSet().size) add("duplicate clip ids")
        val markerIds = t.markers.map { it.id }
        if (markerIds.size != markerIds.toSet().size) add("duplicate marker ids")
        val maxId = (trackIds + clipIds + markerIds + t.allClips().mapNotNull { it.second.linkId }.toList())
            .mapNotNull { it.drop(1).toLongOrNull() }.maxOrNull() ?: 0
        if (t.nextId <= maxId) add("nextId ${t.nextId} is not above the highest id $maxId")
        for (track in t.tracks) {
            var previousEnd = Long.MIN_VALUE
            for (c in track.clips) {
                if (c.kind.trackKind != track.kind) add("${c.id} (${c.kind}) is on ${track.kind} track ${track.id}")
                if (c.startUs < 0) add("${c.id} starts before 0")
                if (c.endUs <= c.startUs) add("${c.id} is empty")
                if (!fm.isBoundary(c.startUs) || !fm.isBoundary(c.endUs)) add("${c.id} is not on frame boundaries")
                if (c.startUs < previousEnd) add("${c.id} overlaps the previous clip or is out of order on ${track.id}")
                previousEnd = c.endUs
                if (c.kind == ClipKind.IMAGE && c.sourceInUs != 0L) add("${c.id} is an image with a source offset")
                if (c.speedPercent !in Speed.MIN_PERCENT..Speed.MAX_PERCENT) add("${c.id} has speed ${c.speedPercent}%")
                if (!c.isMoving && c.speedPercent != Speed.NORMAL) add("${c.id} is a still with a speed change")
                if (c.frozen && c.kind != ClipKind.VIDEO) add("${c.id} is a freeze frame but not a video")
                c.speedCurve?.let { r ->
                    if (!c.isMoving) add("${c.id} is a still with a speed ramp")
                    if (c.speedPercent != Speed.NORMAL) add("${c.id} has a speed ramp and a speed of ${c.speedPercent}%")
                    if (!SpeedCurves.valid(r)) add("${c.id} has an invalid speed ramp")
                }
                if (c.isText != (c.text != null)) add("${c.id} has text but is not a text clip or cue, or the other way round")
                if (c.kind == ClipKind.TEXT && c.textStyle == null) add("${c.id} is a text clip without a style")
                if (c.isText && c.sourceInUs != 0L) add("${c.id} is text with a source offset")
                if (c.sourceInUs < 0) add("${c.id} starts before its source")
                if (c.keyframes.zipWithNext().any { (a, b) -> a.offsetUs >= b.offsetUs }) add("${c.id} has keyframes out of order or on one frame")
                if (c.keyframes.any { !fm.isBoundary(c.startUs + it.offsetUs) }) add("${c.id} has a keyframe off the frame grid")
                if (c.keyframes.isNotEmpty() && c.kind == ClipKind.SUBTITLE) add("${c.id} is a subtitle cue with keyframes")
                if (c.lasting && c.kind != ClipKind.TEXT) add("${c.id} lasts the whole video but is not a text clip")
                if (c.isColor != (c.color != null)) add("${c.id} is a colour clip without a colour, or the other way round")
                if (c.isColor && (c.mediaId.isNotEmpty() || c.sourceInUs != 0L)) add("${c.id} is a colour clip with media or a source offset")
                if (c.isEffect != (c.videoEffect != null)) add("${c.id} is an effect clip without an effect, or the other way round")
                c.stabilization?.let { st ->
                    if (c.kind != ClipKind.VIDEO || c.frozen) add("${c.id} is stabilized but is not a playing video clip")
                    if (!st.isValid) add("${c.id} has unusable stabilization data")
                }
                val limit = fm.maxFramesFrom(c)
                if (limit != null && fm.frames(c) > limit) add("${c.id} reads past the end of its source")
            }
        }
        val linkSizes = t.allClips().mapNotNull { it.second.linkId }.groupingBy { it }.eachCount()
        linkSizes.filter { it.value < 2 }.keys.forEach { add("link $it has only one clip") }
        t.tracks.mapNotNull { it.groupId }.groupingBy { it }.eachCount().filter { it.value < 2 }.keys.forEach { add("track group $it has only one track") }
        t.markers.forEach { if (!fm.isBoundary(it.timeUs) || it.timeUs < 0) add("marker ${it.id} is not on a frame") }
        val i = t.inUs
        val o = t.outUs
        if (i != null && o != null && i >= o) add("in point is not before out point")
    }
}

/** Re-aligning the timeline after the project frame rate changes. */
object Conform {
    /**
     * Moves every clip edge, marker and in/out point to the nearest frame boundary of [to]. Clips that
     * would read past their source are shortened by the remainder of one frame. Refused, with the reason,
     * if any clip would become shorter than one frame of the new rate.
     */
    fun toFrameRate(t: Timeline, from: FrameMath, to: FrameMath): EditResult {
        if (from == to) return applied(t)
        val tracks = t.tracks.map { track ->
            track.copy(clips = track.clips.map { c ->
                val start = to.nearestFrame(c.startUs)
                var end = to.nearestFrame(c.endUs)
                to.maxFramesFrom(c)?.let { max -> end = minOf(end, start + max) }
                if (end <= start) {
                    return rejected("A clip on \"${track.name}\" is shorter than one frame at ${to.rate.label} fps, so the frame rate cannot be changed. Lengthen or delete that clip first.")
                }
                to.canonicalKeyframes(c.copy(startUs = to.timeOf(start), endUs = to.timeOf(end)))
            })
        }
        val markers = t.markers.map { it.copy(timeUs = to.snap(it.timeUs)) }.distinctBy { it.timeUs }
        val inUs = t.inUs?.let { to.snap(it) }
        val outUs = t.outUs?.let { to.snap(it) }
        val keepInOut = inUs == null || outUs == null || inUs < outUs
        return applied(t.copy(tracks = tracks, markers = markers, inUs = inUs.takeIf { keepInOut }, outUs = outUs.takeIf { keepInOut }))
    }
}
