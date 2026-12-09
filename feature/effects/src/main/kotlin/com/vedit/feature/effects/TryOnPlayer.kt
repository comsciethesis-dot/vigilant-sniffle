package com.vedit.feature.effects

import android.content.Context
import android.view.Surface
import com.vedit.engine.render.PreviewRenderer
import com.vedit.engine.render.PreviewStatus
import com.vedit.engine.render.RenderSnapshot
import com.vedit.engine.render.plan.DecodeBudget
import kotlinx.coroutines.flow.StateFlow

/**
 * Draws the try-on timeline ([TryOn]) into a surface with the editor's [PreviewRenderer], so the effect looks exactly
 * as it will in the editor and the export. The picture loops; there is no sound (the Studio shows only the picture).
 */
class TryOnPlayer(context: Context) {
    private val renderer = PreviewRenderer(context) { DecodeBudget.FALLBACK }
    val status: StateFlow<PreviewStatus> = renderer.status

    fun attach(surface: Surface, width: Int, height: Int) = renderer.attach(surface, width, height)
    fun resize(width: Int, height: Int) = renderer.resize(width, height)
    fun detach() = renderer.detach()

    /** Draws [snapshot] at [timeUs]; [playing] lets the renderer read ahead. */
    fun show(snapshot: RenderSnapshot, timeUs: Long, playing: Boolean = true) = renderer.show(snapshot, timeUs, playing)

    fun shutdown() = renderer.shutdown()
}
