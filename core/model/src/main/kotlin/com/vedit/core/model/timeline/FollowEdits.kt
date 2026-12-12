package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.ai.Silences
import com.vedit.core.model.ai.SpotPath
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.keyframe.Keyframe
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.FitMode
import com.vedit.core.model.visual.LayerGeometry
import com.vedit.core.model.visual.StabilizePath
import com.vedit.core.model.visual.VisualGeometry
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Turning a measured path into position keyframes, so the existing keyframe engine draws it in preview and export:
 * an overlay that follows a tracked spot (VID-18), and a clip that pans to keep its subject in view (AI-12). The
 * path is thinned to the fewest keyframes that stay within [TOLERANCE] of every measured place. Pure.
 */
object FollowEdits {
    /** Largest gap allowed between the keyframes' straight lines and the measured places, in canvas fractions. */
    const val TOLERANCE = 0.0015

    /** Canvas sizes and the video's upright picture size, for placing picture points on the canvas. */
    data class Frame(val pictureWidth: Int, val pictureHeight: Int, val canvasWidth: Int, val canvasHeight: Int)

    /**
     * Overlay [overlayId] follows the spot [path] in video clip [videoId] (source times and picture fractions of its
     * file): from the first tracked frame it keeps the distance it has from the spot there. Refused when the overlay
     * already has keyframes in that stretch (they would be overwritten).
     */
    fun follow(t: Timeline, fm: FrameMath, overlayId: String, videoId: String, path: SpotPath, frame: Frame): EditResult {
        val overlay = t.clip(overlayId) ?: return rejected("That clip no longer exists.")
        val video = t.clip(videoId) ?: return rejected("The video clip no longer exists.")
        if (overlay.id == video.id) return rejected("Pick a different clip to follow the spot.")
        if (!overlay.kind.trackKind.isVisual || overlay.kind == ClipKind.SUBTITLE || overlay.isEffect) return rejected("Only a picture, video or text clip can follow a spot.")
        val points = path.timesUs.indices.mapNotNull { i ->
            val at = fm.snap(Silences.toTimeline(video, path.timesUs[i]))
            if (at < maxOf(overlay.startUs, video.startUs) || at >= minOf(overlay.endUs, video.endUs)) return@mapNotNull null
            val g = VisualGeometry.layer(frame.pictureWidth, frame.pictureHeight, frame.canvasWidth, frame.canvasHeight, video.shownAt(at))
            val p = canvasOf(g, path.xs[i] / 100_000.0, path.ys[i] / 100_000.0)
            Triple(at, p.first / frame.canvasWidth - 0.5, p.second / frame.canvasHeight - 0.5)
        }.distinctBy { it.first }
        if (points.size < 2) return rejected("The spot was tracked for less than two frames while the clip is on screen.")
        val first = points.first().first
        val last = points.last().first
        if (overlay.keyframes.any { overlay.startUs + it.offsetUs in first..last }) {
            return rejected("\"${overlay.text ?: "This clip"}\" already has keyframes there. Remove them first, then follow the spot again.")
        }
        val start = overlay.visualAt(first)
        val ox = start.x - points.first().second
        val oy = start.y - points.first().third
        val placed = points.map { (at, x, y) -> Triple(at, x + ox, y + oy) }
        return applied(withPositions(t, overlay, thin(placed)))
    }

    /**
     * Video clip [clipId] fills the canvas and pans so subject [path] stays as near the centre as the picture allows
     * (AI-12). The path is smoothed (about 0.8 s) so the camera glides. Refused for turned clips and clips with keyframes.
     */
    fun reframe(t: Timeline, fm: FrameMath, clipId: String, path: SpotPath, frame: Frame): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind != ClipKind.VIDEO || !clip.isMoving) return rejected("Smart reframe works on a playing video clip.")
        if (clip.keyframes.isNotEmpty()) return rejected("This clip already has keyframes. Remove them first, then reframe it.")
        if (abs(clip.visual.rotation % 360.0) > 1e-6) return rejected("Turn the clip back to 0° first; reframing pans a straight picture.")
        val look = clip.visual.copy(fit = FitMode.FILL)
        val g = VisualGeometry.layer(frame.pictureWidth, frame.pictureHeight, frame.canvasWidth, frame.canvasHeight, look.copy(x = 0.0, y = 0.0))
        val roomX = maxOf(0.0, (g.width - frame.canvasWidth) / 2 / frame.canvasWidth)
        val roomY = maxOf(0.0, (g.height - frame.canvasHeight) / 2 / frame.canvasHeight)
        if (roomX < 1e-4 && roomY < 1e-4) return rejected("The picture already has the canvas's shape, so there is nothing to pan.")
        val samples = path.timesUs.indices.mapNotNull { i ->
            val at = fm.snap(Silences.toTimeline(clip, path.timesUs[i]))
            if (at < clip.startUs || at >= clip.endUs) null else Triple(at, path.xs[i] / 100_000.0, path.ys[i] / 100_000.0)
        }.distinctBy { it.first }
        if (samples.isEmpty()) return rejected("The subject was not found while this clip is on screen.")
        val xs = StabilizePath.smooth(DoubleArray(samples.size) { samples[it].second }, SMOOTH_SAMPLES)
        val ys = StabilizePath.smooth(DoubleArray(samples.size) { samples[it].third }, SMOOTH_SAMPLES)
        val placed = samples.indices.map { i ->
            val c = canvasOf(g, xs[i], ys[i])
            // Move the layer so the subject's canvas point comes to the centre, as far as the picture still covers.
            val x = (-(c.first / frame.canvasWidth - 0.5)).coerceIn(-roomX, roomX)
            val y = (-(c.second / frame.canvasHeight - 0.5)).coerceIn(-roomY, roomY)
            Triple(samples[i].first, x, y)
        }
        val withFill = clip.copy(visual = look.copy(x = placed.first().second, y = placed.first().third))
        val held = if (placed.first().first > clip.startUs) listOf(Triple(clip.startUs, placed.first().second, placed.first().third)) + placed else placed
        return applied(withPositions(t, withFill, thin(held)))
    }

    /** Canvas pixels of the upright-picture point ([px], [py]) (fractions) drawn by [g]. */
    private fun canvasOf(g: LayerGeometry, px: Double, py: Double): Pair<Double, Double> {
        val fu = (px - g.crop.left) / g.crop.width
        val fv = (py - g.crop.top) / g.crop.height
        val p = g.toCanvas(if (g.flipH) 1 - fu else fu, if (g.flipV) 1 - fv else fv)
        return p.x to p.y
    }

    private fun withPositions(t: Timeline, clip: Clip, points: List<Triple<Long, Double, Double>>): Timeline {
        val added = points.map { (at, x, y) ->
            val v: ClipVisual = clip.visualAt(at)
            Keyframe(at - clip.startUs, KeyValues.of(v.copy(x = x, y = y), clip.volume), Easing.LINEAR)
        }
        val kept = clip.keyframes.filter { k -> added.none { it.offsetUs == k.offsetUs } }
        val changed = clip.copy(keyframes = (kept + added).sortedBy { it.offsetUs })
        return ClipEdits.mapClips(t, setOf(clip.id)) { changed }
    }

    /** Ramer–Douglas–Peucker on (time, x, y): the measured places a straight-line path must keep. */
    fun thin(points: List<Triple<Long, Double, Double>>): List<Triple<Long, Double, Double>> {
        if (points.size <= 2) return points
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.lastIndex] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to points.lastIndex)
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            var worst = 0.0
            var at = -1
            val pa = points[a]
            val pb = points[b]
            for (i in a + 1 until b) {
                val f = (points[i].first - pa.first).toDouble() / (pb.first - pa.first)
                val d = hypot(points[i].second - (pa.second + f * (pb.second - pa.second)), points[i].third - (pa.third + f * (pb.third - pa.third)))
                if (d > worst) { worst = d; at = i }
            }
            if (worst > TOLERANCE && at > 0) {
                keep[at] = true
                stack.addLast(a to at)
                stack.addLast(at to b)
            }
        }
        return points.filterIndexed { i, _ -> keep[i] }
    }

    /** Smoothing of the subject path in samples (five a second). */
    private const val SMOOTH_SAMPLES = 4.0
}
