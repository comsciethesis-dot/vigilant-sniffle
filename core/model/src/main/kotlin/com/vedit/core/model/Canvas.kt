package com.vedit.core.model

import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind

/**
 * The project canvas and the "Original" aspect ratio (PRJ-01, UI-05). Pure, so the rules are unit-tested.
 *
 * An Original project takes the shape of the first video or photo added to it: the displayed shape,
 * after the file's rotation (a portrait phone video stored as 1920×1080 with 90° rotation gives 9:16).
 * The resolution class (short side) and frame rate never change with the shape.
 */
object CanvasRules {
    /** Shapes within this fraction of a preset snap to it, so 1920×1088 gives 16:9, not 30:17. */
    private const val PRESET_TOLERANCE = 0.01

    /** Displayed aspect ratio of [item], or null if it has no picture or no recorded size. */
    fun aspectOf(item: MediaItem): AspectRatio? {
        if (item.type == MediaType.AUDIO) return null
        val w = item.metadata.width ?: return null
        val h = item.metadata.height ?: return null
        if (w <= 0 || h <= 0) return null
        val r = ((item.metadata.rotationDegrees % 360) + 360) % 360
        val sideways = r == 90 || r == 270
        return reduce(if (sideways) h else w, if (sideways) w else h)
    }

    /** [width]:[height] in lowest terms, or the preset it is within 1% of. */
    fun reduce(width: Int, height: Int): AspectRatio {
        require(width > 0 && height > 0) { "Size must be positive: ${width}x$height" }
        val ratio = width.toDouble() / height
        AspectRatio.PRESETS.firstOrNull { p -> kotlin.math.abs(p.width.toDouble() / p.height / ratio - 1.0) <= PRESET_TOLERANCE }?.let { return it }
        val g = gcd(width, height)
        return AspectRatio(width / g, height / g)
    }

    /**
     * The first video or photo on the timeline: the earliest start, and at the same start the topmost
     * track. Null if the timeline has no picture whose shape is known.
     */
    fun firstVisual(t: Timeline, media: Map<String, MediaItem>): MediaItem? =
        t.tracks.withIndex().filter { it.value.kind == TrackKind.VIDEO }
            .flatMap { (index, track) -> track.clips.filter { it.kind != ClipKind.AUDIO }.map { Triple(it.startUs, index, it.mediaId) } }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .firstNotNullOfOrNull { (_, _, id) -> media[id]?.takeIf { aspectOf(it) != null } }

    /**
     * Settings after a timeline edit from [before] to [after]: an Original project whose timeline had no
     * picture takes the shape of the first one added. Anything else keeps its settings.
     */
    fun afterEdit(settings: ProjectSettings, before: Timeline, after: Timeline, media: Map<String, MediaItem>): ProjectSettings {
        if (!settings.originalAspect) return settings
        if (firstVisual(before, media) != null) return settings
        val first = firstVisual(after, media) ?: return settings
        return settings.withAspect(aspectOf(first)!!, original = true)
    }

    /**
     * The owner picked a shape in the Aspect ratio tool: [aspect], or Original when null. Original takes
     * the shape of the first picture on the timeline now, or keeps the current shape until one is added.
     */
    fun choose(settings: ProjectSettings, aspect: AspectRatio?, t: Timeline, media: Map<String, MediaItem>): ProjectSettings {
        if (aspect != null) return settings.withAspect(aspect, original = false)
        val first = firstVisual(t, media)?.let { aspectOf(it) } ?: settings.aspectRatio
        return settings.withAspect(first, original = true)
    }

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}

/** What one undo step restores: the timeline and the canvas settings it was edited on. */
data class ProjectState(val timeline: Timeline, val settings: ProjectSettings)
