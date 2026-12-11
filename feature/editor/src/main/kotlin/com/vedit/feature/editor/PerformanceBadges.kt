package com.vedit.feature.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.perf.Heat
import kotlin.math.roundToInt

/** The text of the rendering status label (PRV-10). Pure, unit-tested. */
object RenderingStatus {
    fun label(playing: Boolean, fps: Int, renderScale: Float, proxied: Int, dropped: Int): String {
        val parts = ArrayList<String>(4)
        parts += if (playing) "$fps fps" else "Paused"
        if (renderScale < 0.999f) parts += "${(renderScale * 100).roundToInt()}% size"
        if (proxied > 0) parts += "$proxied from prox${if (proxied == 1) "y" else "ies"}"
        if (playing && dropped > 0) parts += "$dropped dropped"
        return parts.joinToString(" · ")
    }

    /** The heat badge (DEV-06), or null when the phone is normal. */
    fun heat(h: Heat): String? = when (h) {
        Heat.NORMAL -> null
        Heat.WARM -> "Phone warm · preview lowered"
        Heat.HOT -> "Phone hot · preview lowered, exports pause"
        Heat.CRITICAL -> "Phone very hot · playback stopped"
    }
}

/** Heat (DEV-06) and proxy making (PRV-08) over the preview's lower left corner; nothing when neither applies. */
@Composable
internal fun PerformanceBadges(vm: EditorViewModel) {
    val heat by vm.performance.heat.collectAsStateWithLifecycle()
    val proxy by vm.performance.proxyState.collectAsStateWithLifecycle()
    RenderingStatus.heat(heat)?.let { Badge(it, if (heat == Heat.WARM) Color(0xFFFFD54F) else Color(0xFFFF8A65)) }
    val current = proxy.current
    if (current != null) {
        val more = if (proxy.queued > 0) " (+${proxy.queued})" else ""
        Badge(proxy.waiting?.let { "Proxy: $it" } ?: "Making proxy$more · ${(proxy.fraction * 100).toInt()}%", Color(0xFFB0BEC5))
    }
    // Copying media into the project (MED-16).
    vm.mediaCopy.progress.collectAsStateWithLifecycle().value?.let { c ->
        Badge(if (c.total == 0) "Copying media…" else "Copying media ${c.index + 1} of ${c.total} · ${(c.fraction * 100).toInt()}%", Color(0xFFB0BEC5))
    }
}
