package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.MediaType

/**
 * Replace clip (TL-14): the selected video or photo clip shows another file, keeping its place, length,
 * speed and look. A video's linked sound is replaced by the new file's sound (or removed when the new
 * file has none). Refused when the new file is shorter than the clip needs at its speed, with the
 * lengths, rather than silently shortening the clip.
 */
object ReplaceEdits {
    fun replace(t: Timeline, fm: FrameMath, clipId: String, source: MediaSource): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind == ClipKind.AUDIO) return rejected("Replace works on video, photo and colour clips.")
        if (source.type == MediaType.AUDIO) return rejected("Pick a video or photo to replace this clip.")
        val group = t.withLinked(listOf(clipId))
        t.lockedReason(t.trackIdsOf(group))?.let { return rejected(it) }
        val kind = if (source.type == MediaType.IMAGE) ClipKind.IMAGE else ClipKind.VIDEO
        val replaced = clip.copy(
            mediaId = source.mediaId, kind = kind, sourceInUs = 0, bodyMatte = false, pose = null,
            sourceDurationUs = if (kind == ClipKind.IMAGE) null else source.durationUs,
            speedPercent = if (kind == ClipKind.IMAGE) Speed.NORMAL else clip.speedPercent,
            speedCurve = if (kind == ClipKind.IMAGE) null else clip.speedCurve,
            stabilization = null,
            frozen = false,
            // A colour clip (PRJ-23) replaced by a file becomes that file's clip.
            color = null,
        )
        fm.maxFramesFrom(replaced)?.let { max ->
            if (fm.frames(replaced) > max) {
                return rejected("The new file is too short: the clip needs ${seconds(replaced.sourceNeedFor(clip.durationUs))} of video, the file has ${seconds(source.durationUs ?: 0)}. Trim the clip first.")
            }
        }
        val sounds = group.mapNotNull { t.clip(it) }.filter { it.kind == ClipKind.AUDIO }
        val keepSound = kind == ClipKind.VIDEO && source.hasAudio
        val tracks = t.tracks.map { tr ->
            if (tr.clips.none { it.id in group }) return@map tr
            tr.copy(clips = tr.clips.mapNotNull { c ->
                when {
                    c.id == clipId -> replaced
                    c in sounds && keepSound -> c.copy(mediaId = source.mediaId, sourceInUs = 0, sourceDurationUs = source.durationUs)
                    c in sounds -> null
                    else -> c
                }
            })
        }
        return applied(t.copy(tracks = tracks).normalizeLinks(), setOf(clipId))
    }

    private fun seconds(us: Long): String = "%.1f s".format(us / 1e6)
}
