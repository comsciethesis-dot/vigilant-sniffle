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
        val until = c.sourceInUs + c.sourceNeedFor(c.durationUs) + MARGIN_US
        return c.sourceInUs to (c.sourceDurationUs?.let { minOf(until, it) } ?: until)
    }

    /**
     * [clipId] shows media [mediaId], a cut-out whose frame 0 is the source's frame at [firstFrameUs] and which lasts
     * [durationUs]. Refused, with the lengths, when the cut-out doesn't cover what the clip shows.
     *
     * Phone recordings often have their first frame stamped a few milliseconds after 0 (and a trimmed clip may start
     * between two frames), while the decoder still shows that frame from the clip's start. So a cut-out whose first
     * frame comes less than one of its frames ([frameUs]) after the clip's start covers it: the clip then starts at
     * the cut-out's frame 0, which is the same picture the original showed there.
     */
    fun show(t: Timeline, fm: FrameMath, clipId: String, mediaId: String, firstFrameUs: Long, durationUs: Long, frameUs: Long = 0): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind != ClipKind.VIDEO || clip.frozen) return rejected("Only a moving video clip can show a video cut-out.")
        t.lockedReason(t.trackIdsOf(listOf(clipId)))?.let { return rejected(it) }
        val lateUs = firstFrameUs - clip.sourceInUs
        val inUs = if (lateUs in 1 until frameUs) 0L else clip.sourceInUs - firstFrameUs
        if (inUs < 0) return rejected("The cut-out starts after the clip does (at ${seconds(firstFrameUs)} of the source).")
        // A tracked pose (FX-16) keeps pointing at the same moments: the cut-out's time 0 is the source's firstFrameUs.
        val pose = clip.pose?.let { it.copy(offsetUs = it.offsetUs + firstFrameUs) }
        val shown = clip.copy(mediaId = mediaId, sourceInUs = inUs, sourceDurationUs = durationUs, stabilization = null, bodyMatte = false, pose = pose)
        fm.maxFramesFrom(shown)?.let { max ->
            if (fm.frames(shown) > max) {
                return rejected("The cut-out is too short: the clip needs ${seconds(inUs + clip.sourceNeedFor(clip.durationUs))} of it, it has ${seconds(durationUs)}.")
            }
        }
        return applied(ClipEdits.mapClips(t, setOf(clipId)) { shown }, setOf(clipId))
    }

    /**
     * Body effects (FX-15): like [show], but the clip keeps drawing its whole picture; the cut-out's alpha only tells body
     * effects where the person is (`Clip.bodyMatte`).
     */
    fun showForBody(t: Timeline, fm: FrameMath, clipId: String, mediaId: String, firstFrameUs: Long, durationUs: Long, frameUs: Long = 0): EditResult {
        val r = show(t, fm, clipId, mediaId, firstFrameUs, durationUs, frameUs)
        if (r !is EditResult.Applied) return r
        return applied(ClipEdits.mapClips(r.timeline, setOf(clipId)) { it.copy(bodyMatte = true) }, setOf(clipId))
    }

    private fun seconds(us: Long): String = String.format(java.util.Locale.ROOT, "%.2f s", us / 1e6)
}
