package com.vedit.core.model.timeline

import com.vedit.core.model.audio.AudioEffects
import com.vedit.core.model.audio.AudioGain
import com.vedit.core.model.audio.ChannelMode
import com.vedit.core.model.effect.VideoEffect
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.keyframe.Keyframe
import com.vedit.core.model.keyframe.Keyframes
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.text.anim.TextAnimation
import com.vedit.core.model.transition.Crossfade
import com.vedit.core.model.transition.Transition
import com.vedit.core.model.visual.ClipVisual
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * Video tracks hold video and image clips; audio tracks hold audio clips. Text tracks hold text clips
 * (TXT-01) and subtitle tracks hold timed cues (TXT-08); both are shown above the video tracks.
 */
@Serializable
enum class TrackKind {
    VIDEO, AUDIO, TEXT, SUBTITLE,
    /** Effects tracks (FX-01, FX-02, schema v10) hold effect clips; they sit among the layers and change what is below. */
    EFFECT;

    /** Text and subtitle tracks: drawn over every video track. */
    val isText: Boolean get() = this == TEXT || this == SUBTITLE

    /**
     * Layers: video, text, subtitle and effects tracks. They stack in any order above the audio tracks and can be
     * hidden (a hidden effects track changes nothing).
     */
    val isVisual: Boolean get() = this != AUDIO
}

@Serializable
enum class ClipKind(val trackKind: TrackKind) {
    VIDEO(TrackKind.VIDEO),
    IMAGE(TrackKind.VIDEO),
    AUDIO(TrackKind.AUDIO),
    TEXT(TrackKind.TEXT),
    SUBTITLE(TrackKind.SUBTITLE),
    /** A video effect over a span of time (FX-01): no media, a [Clip.videoEffect]. Schema v10. */
    EFFECT(TrackKind.EFFECT),
    /**
     * A solid colour (PRJ-23): no media, a [Clip.color], drawn like a photo that fills the canvas, so it can be moved,
     * scaled, masked, keyed and given effects like one. Schema v24.
     */
    COLOR(TrackKind.VIDEO),
}

/**
 * A clip on the timeline (TL-01). Times are microseconds; [startUs] and [endUs] are always project
 * frame boundaries. The clip shows the source from [sourceInUs] onwards at [speedPercent] (VID-09): one
 * second of timeline shows `speedPercent / 100` seconds of source. Integer maths only.
 *
 * Source bound: `sourceInUs + ceil(FrameMath.maxSpanUs(frames) × speed) <= sourceDurationUs`, so a clip
 * never reads past the end of its source wherever it is placed. Still images and freeze frames
 * ([frozen], VID-10) have no source length to respect.
 */
@Serializable
data class Clip(
    val id: String,
    /** The project media item this clip shows. */
    val mediaId: String,
    val kind: ClipKind,
    val startUs: Long,
    val endUs: Long,
    /** Offset into the source where the clip begins; always 0 for images. */
    val sourceInUs: Long = 0,
    /** Length of the source media when the clip was made, or null for still images. */
    val sourceDurationUs: Long? = null,
    /** Clips that share a link id move, trim, split and delete together (TL-25). */
    val linkId: String? = null,
    /** Speed in percent of normal (VID-09): 25..400. Always 100 for photos and freeze frames. Schema v3. */
    val speedPercent: Int = 100,
    /** With a speed change, the sound keeps its pitch (time-stretched) instead of rising or falling. Schema v3. */
    val keepPitch: Boolean = true,
    /** A freeze frame (VID-10): a video clip that shows the source frame at [sourceInUs] for its whole length. Schema v3. */
    val frozen: Boolean = false,
    /** Position, scale, rotation, crop, flip, opacity, fit, background and blend (VID-02..VID-08). Schema v3. */
    val visual: ClipVisual = ClipVisual.DEFAULT,
    /** The words of a text clip or subtitle cue (TXT-01, TXT-08); null for media clips. Schema v4. */
    val text: String? = null,
    /** A text clip's look (TXT-03, TXT-04); null for media clips and subtitle cues (their track has one). Schema v4. */
    val textStyle: TextStyle? = null,
    /**
     * Animation of [visual]'s position, scale, scale X/Y, rotation, opacity and crop (KF-01, KF-03), sorted by
     * offset from [startUs], one per frame at most. Empty: the clip keeps [visual]. Schema v6.
     */
    val keyframes: List<Keyframe> = emptyList(),
    /**
     * A text clip's In, Out, Loop and Captions animations (TXT-07), drawn on top of [visual] and its keyframes;
     * null for none and for media clips and cues (their track has them). Schema v7.
     */
    val animation: TextAnimation? = null,
    /** Sound volume of an audio clip, 1.0 = 100%, 0..10 (AUD-03); with volume keyframes they decide instead. Schema v8. */
    val volume: Double = 1.0,
    /** Fade in and fade out of an audio clip in timeline microseconds (AUD-03); each acts on at most half the clip. Schema v8. */
    val fadeInUs: Long = 0,
    val fadeOutUs: Long = 0,
    /** How an audio clip's two channels are heard (AUD-06). Schema v8. */
    val channels: ChannelMode = ChannelMode.STEREO,
    /** An audio clip's effects (AUD-08..AUD-13, voice effects); [AudioEffects.NONE] for none. Schema v9. */
    val effects: AudioEffects = AudioEffects.NONE,
    /** An effect clip's video effect (FX-01); null for every other clip. Its settings are animated by [keyframes] (KF-05). Schema v10. */
    val videoEffect: VideoEffect? = null,
    /**
     * When each word of a subtitle cue is spoken, from the cue's start, as speech recognition measured it (AI-03);
     * null when not measured. Caption animations use them while they still fit the text ([com.vedit.core.model.text.anim.MeasuredWordTiming]).
     * Schema v13.
     */
    val wordTimes: List<com.vedit.core.model.text.anim.WordTime>? = null,
    /**
     * A speed ramp (VID-14) on a moving clip: when set it replaces [speedPercent] (which is then 100) for the
     * clip's mapping from timeline to source ([sourceOffsetAt]). Schema v15.
     */
    val speedCurve: SpeedCurve? = null,
    /** Stabilization (VID-16): the measured shake of the source cancelled by a moving crop, turn and zoom. Schema v18. */
    val stabilization: com.vedit.core.model.visual.Stabilization? = null,
    /**
     * Lasting text (TXT-14): a text clip that is shown for the whole video. It starts at 0 and ends where the last
     * other clip ends, kept so after every edit by [LastingText.settle]. Only text clips. Schema v22.
     */
    val lasting: Boolean = false,
    /** A colour clip's colour (PRJ-23), opaque ARGB; null for every other clip. Schema v24. */
    val color: Int? = null,
    /**
     * Body effects (FX-15): the clip shows a packed-alpha copy of its video (AI-06) whose alpha is the person found by the
     * segmenter, but draws its whole picture; the alpha only tells body effects where the person is. Schema v24.
     */
    val bodyMatte: Boolean = false,
    /** Pose effects (FX-16): the person's tracked body points for this clip's video, or null when not tracked. Schema v25. */
    val pose: PoseRef? = null,
    /**
     * A transition's sound crossfade on this clip (FX-09). Never saved: [com.vedit.core.model.transition.TransitionAudio]
     * sets it on the copy of the timeline the mixer plays.
     */
    @Transient val crossfade: Crossfade? = null,
) {
    val durationUs: Long get() = endUs - startUs

    /**
     * [keyframes] as the animation engine's property tracks (KF-09), built once per clip (a clip is immutable) instead
     * of once per frame. Not saved and not part of equality: it is derived from [keyframes].
     */
    val motion: com.vedit.core.model.animation.LayerTracks by lazy {
        com.vedit.core.model.animation.LayerTracks.of(keyframes, KeyValues.of(visual, volume, videoEffect?.values.orEmpty()))
    }

    /** The fade in that is heard: [fadeInUs], at most half the clip (a trim can make the clip shorter than its fades). */
    val fadeInHeardUs: Long get() = fadeInUs.coerceIn(0, durationUs / 2)
    val fadeOutHeardUs: Long get() = fadeOutUs.coerceIn(0, durationUs / 2)

    /** The volume at timeline time [timeUs] (AUD-03, AUD-04): [volume], or the volume keyframes' value there. */
    fun volumeAt(timeUs: Long): Double =
        if (keyframes.isEmpty()) volume else Keyframes.volumeAt(keyframes, timeUs - startUs, volume)

    /**
     * The gain the mixer applies at timeline time [timeUs]: [volumeAt] times the fades ([AudioGain.fadeCurve]).
     * Preview and export both use this, through the shared mixer.
     */
    fun gainAt(timeUs: Long): Double {
        var g = volumeAt(timeUs)
        if (g == 0.0) return 0.0
        val fin = fadeInHeardUs
        if (fin > 0 && timeUs < startUs + fin) g *= AudioGain.fadeCurve((timeUs - startUs).toDouble() / fin)
        val fout = fadeOutHeardUs
        if (fout > 0 && timeUs > endUs - fout) g *= AudioGain.fadeCurve((endUs - timeUs).toDouble() / fout)
        crossfade?.let { g *= it.gainAt(timeUs) }
        return g
    }

    /** True if the clip reads its source as time passes (not a photo or freeze frame). */
    val isMoving: Boolean get() = (kind == ClipKind.VIDEO || kind == ClipKind.AUDIO) && !frozen

    /** Text clips and subtitle cues: no media file. */
    val isText: Boolean get() = kind.trackKind.isText

    /**
     * The clip's look at timeline time [timeUs] (KF-01): [visual] with the animated values at that time, or
     * [visual] itself when the clip has no keyframes. The preview and the export both draw this.
     */
    fun visualAt(timeUs: Long): ClipVisual =
        if (keyframes.isEmpty()) visual else motion.valuesAt(timeUs - startUs)!!.applyTo(visual)

    /**
     * What the renderer draws at [timeUs]: [visualAt] plus stabilization (VID-16), which moves and shrinks the crop
     * window and turns the picture inside the clip's box, for the source frame shown then. [pictureAspect] is the
     * upright picture's width over its height; null when it is not known, and then only the window move applies.
     * Edits work on [visualAt], so the correction is never baked into the look.
     */
    fun shownAt(timeUs: Long, pictureAspect: Double?): ClipVisual {
        val look = visualAt(timeUs)
        val s = stabilization ?: return look
        if (!isMoving || kind != ClipKind.VIDEO) return look
        return if (pictureAspect == null) s.shiftOnly(look, sourceTimeAt(timeUs)) else s.applyTo(look, sourceTimeAt(timeUs), pictureAspect)
    }

    /** The animated values at [timeUs]: the look's ([visualAt] without the rest of the look) and the volume. */
    fun valuesAt(timeUs: Long): KeyValues =
        if (keyframes.isEmpty()) KeyValues.of(visual, volume, videoEffect?.values.orEmpty()) else motion.valuesAt(timeUs - startUs)!!

    /** An effect clip (FX-01). */
    val isEffect: Boolean get() = kind == ClipKind.EFFECT

    /** A colour clip (PRJ-23): no media file. */
    val isColor: Boolean get() = kind == ClipKind.COLOR

    /** True if the clip covers [timeUs] (start inclusive, end exclusive). */
    fun covers(timeUs: Long): Boolean = timeUs >= startUs && timeUs < endUs

    /** Source time shown at timeline time [timeUs]: `sourceIn + (t − start) × speed`, rounded down. */
    fun sourceTimeAt(timeUs: Long): Long = when {
        frozen -> sourceInUs
        !isMoving -> 0
        else -> sourceInUs + sourceOffsetAt(timeUs - startUs)
    }

    /** Source microseconds past [sourceInUs] shown [offsetUs] into the clip (rounded down; negative before it), at its speed or ramp. */
    fun sourceOffsetAt(offsetUs: Long): Long =
        speedCurve?.let { SpeedCurves.sourceFloor(it, offsetUs) } ?: Speed.sourceSpan(offsetUs, speedPercent)

    /** Source microseconds needed to show the first [offsetUs] of the clip (rounded up). */
    fun sourceNeedFor(offsetUs: Long): Long =
        speedCurve?.let { SpeedCurves.sourceCeil(it, offsetUs) } ?: Speed.sourceSpanCeil(offsetUs, speedPercent)

    /** The longest span from the clip's start whose source need fits in [sourceUs]. */
    fun offsetWithin(sourceUs: Long): Long =
        speedCurve?.let { SpeedCurves.offsetWithin(it, sourceUs) } ?: Speed.timelineWithin(sourceUs, speedPercent)

    /** The offset into the clip where it shows [sourceUs] past [sourceInUs] (rounded down). */
    fun offsetOfSource(sourceUs: Long): Long =
        speedCurve?.let { SpeedCurves.offsetOf(it, sourceUs) } ?: Math.floorDiv(Math.multiplyExact(sourceUs, 100L), speedPercent.toLong())

    /** Speed in percent at the clip's first and last frame (its ramp's edges, or its constant speed). */
    val startPercent: Int get() = speedCurve?.startPercent ?: speedPercent
    val endPercent: Int get() = speedCurve?.let { Math.round(SpeedCurves.percentAt(it, durationUs)).toInt() } ?: speedPercent
}

/** Speed maths (VID-09): source time for timeline time and back, integer and exact. */
object Speed {
    const val MIN_PERCENT = 25
    const val MAX_PERCENT = 400
    const val NORMAL = 100

    /** Source microseconds shown in [timelineUs] of timeline at [percent], rounded down. */
    fun sourceSpan(timelineUs: Long, percent: Int): Long = Math.floorDiv(Math.multiplyExact(timelineUs, percent.toLong()), 100L)

    /** Source microseconds needed to show [timelineUs] of timeline, rounded up. */
    fun sourceSpanCeil(timelineUs: Long, percent: Int): Long = -Math.floorDiv(-Math.multiplyExact(timelineUs, percent.toLong()), 100L)

    /** The longest timeline span whose source need ([sourceSpanCeil]) fits in [sourceUs]. */
    fun timelineWithin(sourceUs: Long, percent: Int): Long = Math.floorDiv(Math.multiplyExact(sourceUs, 100L), percent.toLong())

    fun label(percent: Int): String {
        val whole = percent / 100
        val frac = percent % 100
        return if (frac == 0) "${whole}x" else "$whole.${frac.toString().padStart(2, '0').trimEnd('0')}x"
    }
}

/** One timeline track. [clips] are sorted by start and never overlap. */
@Serializable
data class Track(
    val id: String,
    val kind: TrackKind,
    val name: String,
    val clips: List<Clip> = emptyList(),
    /** Locked tracks refuse every clip edit (TL-04). */
    val locked: Boolean = false,
    /** Hidden video tracks are skipped by the preview (TL-04). */
    val hidden: Boolean = false,
    /**
     * Muted audio tracks are silent in preview and export (TL-04). On the main video track it mutes the sound
     * linked to its clips, CapCut's "Mute clip audio" (TL-05, M4).
     */
    val muted: Boolean = false,
    /** A subtitle track's style, shared by all its cues (TXT-09). Schema v4. */
    val textStyle: TextStyle? = null,
    /** Where a subtitle track's cues sit: their centre's offset below the canvas centre, in canvas heights (TXT-09). Schema v4. */
    val subtitleY: Double = DEFAULT_SUBTITLE_Y,
    /** A subtitle track's animations, applied to every cue (TXT-07). Schema v7. */
    val animation: TextAnimation? = null,
    /** Solo (TL-05): while any audio track is soloed, only soloed tracks are heard; mute still wins. Schema v8. */
    val solo: Boolean = false,
    /** Transitions at the cuts between this video track's clips (FX-08), by their clips. Schema v11. */
    val transitions: List<Transition> = emptyList(),
    /** Track group (TL-07): tracks with the same id lock, hide, mute and solo together. Null: not grouped. Schema v17. */
    val groupId: String? = null,
) {
    companion object {
        const val DEFAULT_SUBTITLE_Y = 0.36
    }
}

/** A named point on the timeline (TL-21). */
@Serializable
data class Marker(val id: String, val timeUs: Long, val label: String = "")

/**
 * The project timeline, stored in the v2 manifest. Immutable: every edit is a pure function that
 * returns a new timeline. [tracks] are in display order, top to bottom: all video tracks first
 * (the upper one is drawn over the lower one), then all audio tracks. Text and subtitle tracks (schema v4)
 * come before every video track.
 */
@Serializable
data class Timeline(
    val tracks: List<Track> = emptyList(),
    val markers: List<Marker> = emptyList(),
    /** In point (TL-22), or null. */
    val inUs: Long? = null,
    /** Out point (TL-22), or null. */
    val outUs: Long? = null,
    /** Next number for generated ids ("t", "c", "l" and "k" followed by a number). */
    val nextId: Long = 1,
) {
    val isEmpty: Boolean get() = tracks.all { it.clips.isEmpty() }

    val clipCount: Int get() = tracks.sumOf { it.clips.size }

    /** End of the last clip, or 0. */
    val durationUs: Long get() = tracks.maxOfOrNull { t -> t.clips.maxOfOrNull { it.endUs } ?: 0L } ?: 0L

    fun track(id: String): Track? = tracks.firstOrNull { it.id == id }

    fun clip(id: String): Clip? {
        for (t in tracks) for (c in t.clips) if (c.id == id) return c
        return null
    }

    fun trackOf(clipId: String): Track? = tracks.firstOrNull { t -> t.clips.any { it.id == clipId } }

    fun allClips(): Sequence<Pair<Track, Clip>> = tracks.asSequence().flatMap { t -> t.clips.asSequence().map { t to it } }

    fun tracksOf(kind: TrackKind): List<Track> = tracks.filter { it.kind == kind }

    /** [ids] plus every clip linked to one of them (TL-25). Unknown ids are dropped. */
    fun withLinked(ids: Collection<String>): Set<String> {
        val known = ids.filter { clip(it) != null }.toMutableSet()
        val links = known.mapNotNull { clip(it)?.linkId }.toSet()
        if (links.isEmpty()) return known
        allClips().forEach { (_, c) -> if (c.linkId != null && c.linkId in links) known += c.id }
        return known
    }

    /** The clip shown in the preview at [timeUs]: the topmost visible video or image clip there. */
    fun topVisualClipAt(timeUs: Long): Clip? {
        for (t in tracks) {
            if (t.kind != TrackKind.VIDEO || t.hidden) continue
            t.clips.firstOrNull { it.covers(timeUs) }?.let { return it }
        }
        return null
    }

    /** Ids of every clip that uses media [mediaId]. */
    fun clipsUsing(mediaId: String): List<Clip> = allClips().filter { it.second.mediaId == mediaId }.map { it.second }.toList()
}

/**
 * Where a clip's tracked pose is (FX-16): [uri] is the [com.vedit.core.model.ai.PoseTrack] file, whose times are those
 * of the video it was tracked on; the clip's own source time plus [offsetUs] is the time in that file. The offset
 * changes when the clip switches to a copy of its video that starts elsewhere (a cut-out, AI-06 and FX-15).
 */
@Serializable
data class PoseRef(val uri: String, val offsetUs: Long = 0)
