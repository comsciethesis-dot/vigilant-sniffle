package com.vedit.engine.render.plan

import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.text.anim.TextAnimation
import com.vedit.core.model.text.anim.WordTime
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.visual.ClipVisual

/** A text clip or subtitle cue to draw at a moment (TXT-01, TXT-08), stacked by its track ([DrawOrder]). */
data class TextLayer(
    val clipId: String,
    val trackId: String,
    val kind: ClipKind,
    val text: String,
    /** The clip's own style; a cue takes its track's style (TXT-09). */
    val style: TextStyle,
    /** Text clips are placed like pictures; cues sit at their track's height. */
    val visual: ClipVisual,
    /** Its animations (TXT-07): the clip's own, or for a cue its subtitle track's; null for none. */
    val animation: TextAnimation? = null,
    /** Time since the clip or cue started, and its length, in microseconds. */
    val localUs: Long = 0,
    val durationUs: Long = 0,
    /** Fixes the random-looking presets for this clip, so every run draws the same. */
    val seed: Int = 0,
    /** Word times measured by speech recognition for a cue (AI-03), or null to estimate them. */
    val wordTimes: List<WordTime>? = null,
)

/**
 * The text under the playhead (pure, shared by preview and export): one per visible text or subtitle
 * track, bottom to top. [DrawOrder] interleaves it with the pictures by track order.
 */
object TextPlanner {
    fun plan(t: Timeline, timeUs: Long): List<TextLayer> = t.tracks.asSequence()
        .filter { it.kind.isText && !it.hidden }
        .mapNotNull { track ->
            val clip = track.clips.firstOrNull { it.covers(timeUs) } ?: return@mapNotNull null
            val text = clip.text?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (clip.kind == ClipKind.SUBTITLE) {
                TextLayer(clip.id, track.id, clip.kind, text, track.textStyle ?: TextStyle.SUBTITLE_DEFAULT, ClipVisual(y = track.subtitleY),
                    track.animation, timeUs - clip.startUs, clip.endUs - clip.startUs, seedOf(clip.id), clip.wordTimes)
            } else {
                // Text clips animate like pictures (TXT-05): the look at this moment, keyframes evaluated.
                // Text animations are drawn on top of that look and never written into the keyframes.
                TextLayer(clip.id, track.id, clip.kind, text, clip.textStyle ?: TextStyle(), clip.visualAt(timeUs),
                    clip.animation, timeUs - clip.startUs, clip.endUs - clip.startUs, seedOf(clip.id))
            }
        }
        .toList()
        .asReversed()

    /** The fixed seed of a clip's random-looking animations. */
    fun seedOf(clipId: String): Int = clipId.hashCode()
}
