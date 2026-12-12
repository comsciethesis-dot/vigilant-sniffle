package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

/**
 * Video background removal (AI-06): a video clip shows its own cut-out, a packed-alpha video the AI engine made of the
 * clip's part of its source. Only the picture changes: the clip keeps its place, length, speed and look, and its linked
 * sound keeps playing from the original file. Undo brings the original picture back.
 */
object CutoutEdits {
    /** A little more than the clip needs, so a frame rounded at the end is never missing. */
    const val MARGIN_US = 100_000L

    /** The source range to cut out for [c]: from where it starts to just past what it shows, within its source. */
    fun sourceRange(c: Clip): Pair<Long, Long> {
        val until = c.sourceInUs + Speed.sourceSpanCeil(c.durationUs, c.speedPercent) + MARGIN_US
        return c.sourceInUs to (c.sourceDurationUs?.let { minOf(until, it) } ?: until)
    }

    /**
     * [clipId] shows media [mediaId], a cut-out whose frame 0 is the source's frame at [firstFrameUs] and which lasts
     * [durationUs]. Refused, with the lengths, when the cut-out doesn't cover what the clip shows.
     */
    fun show(t: Timeline, fm: FrameMath, clipId: String, mediaId: String, firstFrameUs: Long, durationUs: Long): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind != ClipKind.VIDEO || clip.frozen) return rejected("Only a moving video clip can show a video cut-out.")
        t.lockedReason(t.trackIdsOf(listOf(clipId)))?.let { return rejected(it) }
        val inUs = clip.sourceInUs - firstFrameUs
        if (inUs < 0) return rejected("The cut-out starts after the clip does (at ${seconds(firstFrameUs)} of the source).")
        val shown = clip.copy(mediaId = mediaId, sourceInUs = inUs, sourceDurationUs = durationUs)
        fm.maxFramesFrom(shown)?.let { max ->
            if (fm.frames(shown) > max) {
                return rejected("The cut-out is too short: the clip needs ${seconds(inUs + Speed.sourceSpanCeil(clip.durationUs, clip.speedPercent))} of it, it has ${seconds(durationUs)}.")
            }
        }
        return applied(ClipEdits.mapClips(t, setOf(clipId)) { shown }, setOf(clipId))
    }

    private fun seconds(us: Long): String = String.format(java.util.Locale.ROOT, "%.2f s", us / 1e6)
}
