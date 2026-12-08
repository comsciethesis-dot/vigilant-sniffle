package com.vedit.feature.editor.timeline

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Slides things to their new places instead of jumping (drag-and-drop, M3 Part C): rows opening a gap,
 * main-track clips stepping aside. Each item is drawn at its place plus [offset], which starts at the
 * distance it just jumped and springs back to zero. Places are given as doubles (microseconds or pixels)
 * so long timelines keep their precision; offsets are small.
 */
class Slides(private val scope: CoroutineScope) {
    private val offsets = HashMap<String, Animatable<Float, AnimationVector1D>>()
    private val places = HashMap<String, Double>()

    /** Records where every item is now. With [animate] off, items jump (ordinary edits, undo, plain drags). */
    fun update(now: Map<String, Double>, animate: Boolean) {
        for ((id, place) in now) {
            val before = places.put(id, place) ?: continue
            val a = offsets[id]
            if (before == place && (animate || a == null || a.value == 0f)) continue
            val anim = a ?: Animatable(0f).also { offsets[id] = it }
            val start = if (animate) anim.value + (before - place).toFloat() else 0f
            // Undispatched: the jump back is in place before this frame draws, so nothing flickers.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                anim.snapTo(start)
                if (start != 0f) anim.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
            }
        }
        places.keys.retainAll(now.keys)
        offsets.keys.retainAll(now.keys)
    }

    /** How far [id] is drawn from its place, in the unit its place was given in. */
    fun offset(id: String): Float = offsets[id]?.value ?: 0f
}
