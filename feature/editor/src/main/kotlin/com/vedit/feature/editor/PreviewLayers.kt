package com.vedit.feature.editor

import com.vedit.core.model.Resolution
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.HitLayer
import com.vedit.core.model.visual.LayerGeometry
import com.vedit.core.model.visual.VisualGeometry
import com.vedit.engine.render.text.FontUnavailable
import com.vedit.engine.render.text.TextRenderer
import com.vedit.engine.render.text.TextSpec

/**
 * Where clips land on the canvas, as the compositor draws them, for tap-to-select and on-preview
 * gestures. Pictures use their recorded size; text uses the same layout as the renderer (TXT-12).
 */
internal class PreviewLayers(private val vm: EditorViewModel) {
    private val text get() = TextRenderer.get(vm.context)

    /** Places [clip] for any look on [canvas], or null when its size isn't known (or its font is unusable). */
    fun geometryOf(t: Timeline, clip: Clip, canvas: Resolution): ((ClipVisual) -> LayerGeometry)? {
        if (clip.isText) {
            val track = t.trackOf(clip.id) ?: return null
            val style = if (clip.kind == ClipKind.SUBTITLE) track.textStyle ?: TextStyle.SUBTITLE_DEFAULT else clip.textStyle ?: TextStyle()
            val words = clip.text?.takeIf { it.isNotBlank() } ?: return null
            val block = try {
                text.block(TextSpec(words, style, TextRenderer.wrapWidth(canvas.width, canvas.height)))
            } catch (e: FontUnavailable) {
                return null
            }
            val k = TextRenderer.canvasScale(canvas.width, canvas.height)
            return { v -> VisualGeometry.box(block.width * k, block.height * k, canvas.width, canvas.height, v) }
        }
        val (w, h) = vm.visual.pictureSize(clip) ?: return null
        return { v -> VisualGeometry.layer(w, h, canvas.width, canvas.height, v) }
    }

    /** The look the preview shows for [clip] now: a gesture's, a cue's track height, or its own. */
    fun lookOf(t: Timeline, clip: Clip): ClipVisual =
        if (clip.kind == ClipKind.SUBTITLE) ClipVisual(y = t.trackOf(clip.id)?.subtitleY ?: 0.0)
        else vm.visual.lookOf(clip.id) ?: clip.visualAt(vm.view.value.playheadUs)

    /** Every clip drawn at [timeUs], bottom to top, as the compositor stacks them (text above pictures). */
    fun at(t: Timeline, timeUs: Long, canvas: Resolution): List<HitLayer> = t.tracks.asReversed().asSequence()
        .filter { (it.kind == TrackKind.VIDEO || it.kind.isText) && !it.hidden }
        .mapNotNull { track -> track.clips.firstOrNull { it.covers(timeUs) } }
        .mapNotNull { clip -> geometryOf(t, clip, canvas)?.let { HitLayer(clip.id, it(lookOf(t, clip))) } }
        .toList()
}
