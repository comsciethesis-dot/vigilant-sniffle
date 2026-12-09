package com.vedit.engine.render.plan

import com.vedit.core.model.timeline.Timeline

/** One thing the compositor draws: a picture (video or photo) or a text clip or cue. */
sealed interface DrawItem {
    val clipId: String
    val trackId: String

    data class Picture(val layer: VisualLayer) : DrawItem {
        override val clipId get() = layer.clipId
        override val trackId get() = layer.trackId
    }

    data class Words(val layer: TextLayer) : DrawItem {
        override val clipId get() = layer.clipId
        override val trackId get() = layer.trackId
    }
}

/**
 * The stacking order of a frame (M3 Part B2, layer order): pictures and text follow the track order, so a
 * text track may sit under a video track and an overlay may cover a title. Pure and shared by preview and
 * export. Text under a picture that hides everything below it ([VisualLayer.hidesBelow]) is not drawn,
 * as pictures under it aren't.
 */
object DrawOrder {
    /** [pictures] and [texts] (each bottom to top) merged bottom to top by their tracks' order in [t]. */
    fun of(t: Timeline, pictures: List<VisualLayer>, texts: List<TextLayer>, canvasWidth: Int, canvasHeight: Int, revealing: Set<String> = emptySet()): List<DrawItem> {
        val index = t.tracks.withIndex().associate { (i, track) -> track.id to i }
        fun at(item: DrawItem) = index[item.trackId] ?: Int.MAX_VALUE
        // The topmost picture that hides everything below it; nothing under its track is drawn.
        val cover = pictures.filter { it.trackId !in revealing && it.hidesBelow(canvasWidth, canvasHeight) }.minOfOrNull { index[it.trackId] ?: Int.MAX_VALUE }
        val items = pictures.map { DrawItem.Picture(it) } +
            texts.map { DrawItem.Words(it) }.filter { cover == null || at(it) < cover }
        // Upper tracks come first in the timeline, so a larger index is drawn earlier.
        return items.sortedByDescending(::at)
    }
}
