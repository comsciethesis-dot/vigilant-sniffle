package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.ai.CaptionCue
import com.vedit.core.model.ai.Silences
import com.vedit.core.model.text.anim.WordTime

/**
 * Auto captions (AI-03): recognised speech of clip [clipId] as cues on a new subtitle track named [name], with the
 * word times the model measured. Source times become timeline times through the clip (its trim and speed); cues
 * outside the clip are dropped, the rest are cut to it and snapped to frames. Like imported SRT (TXT-10), cues that
 * would overlap go on a further track, so nothing is lost or retimed. One edit, undone in one step.
 */
object CaptionEdits {
    fun add(t: Timeline, fm: FrameMath, clipId: String, cues: List<CaptionCue>, name: String): EditResult {
        val clip = t.clip(clipId) ?: return rejected("The clip is no longer there.")
        val gen = t.ids()
        val lanes = ArrayList<MutableList<Clip>>()
        for (c in cues.sortedBy { it.startUs }) {
            val a = Silences.toTimeline(clip, c.startUs).coerceIn(clip.startUs, clip.endUs)
            val b = Silences.toTimeline(clip, c.endUs).coerceIn(clip.startUs, clip.endUs)
            val s = fm.nearestFrame(a)
            val e = maxOf(fm.nearestFrame(b), s + 1)
            if (b <= a) continue
            val startUs = fm.timeOf(s)
            val endUs = fm.timeOf(e)
            val words = c.words.map { w ->
                val ws = (Silences.toTimeline(clip, w.startUs) - startUs).coerceIn(0, endUs - startUs)
                val we = (Silences.toTimeline(clip, w.endUs) - startUs).coerceIn(ws, endUs - startUs)
                WordTime(ws, we)
            }
            val cue = Clip(gen.clip(), "", ClipKind.SUBTITLE, startUs, endUs, text = c.text, wordTimes = words.ifEmpty { null })
            val lane = lanes.firstOrNull { l -> l.last().endUs <= cue.startUs } ?: ArrayList<Clip>().also { lanes += it }
            lane += cue
        }
        if (lanes.isEmpty()) return rejected("No speech was recognised in this clip.")
        var result = t
        for ((i, lane) in lanes.withIndex().reversed()) {
            val trackName = if (i == 0) name else "$name (${i + 1})"
            val (withTrack, track) = result.withNewTrack(TrackKind.SUBTITLE, gen, trackName)
            result = withTrack.replaceTracks(mapOf(track.id to track.copy(clips = lane)))
        }
        return applied(gen.commit(result))
    }
}
