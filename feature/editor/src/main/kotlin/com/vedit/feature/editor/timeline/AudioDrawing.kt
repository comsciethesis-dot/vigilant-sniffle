package com.vedit.feature.editor.timeline

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.vedit.core.model.audio.AudioGain
import com.vedit.core.model.timeline.Clip
import com.vedit.engine.media.timeline.Waveform

/** The volume line over a waveform (KF-04). */
internal val VOLUME_LINE = Color(0xFFFFC107)
private val FADE_SHADE = Color.Black.copy(alpha = 0.42f)

/**
 * MED-15, AUD-03: one bar per few pixels, the loudest peak in the source time under it, scaled by the clip's
 * gain there (volume, keyframes and fades), so the waveform gets taller or shorter with the volume. Above full
 * height it is capped, as the mixer clips the sound.
 */
internal fun DrawScope.drawWave(s: TimelineScene, clip: Clip, wave: Waveform, visL: Float, visR: Float, top: Float, h: Float, color: Color) {
    val step = 3 * s.dp / 2
    val mid = top + h / 2
    val half = h / 2 - 2 * s.dp
    var x = visL
    while (x < visR) {
        val t = s.axis.time(x)
        val from = clip.sourceTimeAt(t)
        val to = clip.sourceTimeAt(s.axis.time(x + step))
        val p = (wave.peak(from, maxOf(to, from + 1)) * clip.gainAt(t).toFloat()).coerceAtMost(1f)
        if (p > 0.004f) drawLine(color, Offset(x, mid - p * half), Offset(x, mid + p * half), step * 0.7f)
        x += step
    }
}

/** AUD-03: fades as corner ramps, the fade curve from silence (bottom) to full (top) with the silent part shaded. */
internal fun DrawScope.drawFades(s: TimelineScene, clip: Clip, l: Float, r: Float, top: Float, h: Float) {
    val inW = s.axis.widthOf(clip.fadeInHeardUs)
    val outW = s.axis.widthOf(clip.fadeOutHeardUs)
    if (inW > 0.5f) ramp(s, l, l + inW, top, h, rising = true)
    if (outW > 0.5f) ramp(s, r - outW, r, top, h, rising = false)
}

private fun DrawScope.ramp(s: TimelineScene, x0: Float, x1: Float, top: Float, h: Float, rising: Boolean) {
    val line = Path()
    val n = 16
    for (i in 0..n) {
        val p = i.toDouble() / n
        val g = AudioGain.fadeCurve(if (rising) p else 1 - p).toFloat()
        val x = x0 + (x1 - x0) * p.toFloat()
        val y = top + h * (1 - g)
        if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
    }
    val shade = Path().apply { addPath(line); lineTo(x1, top); lineTo(x0, top); close() }
    drawPath(shade, FADE_SHADE)
    drawPath(line, Color.White.copy(alpha = 0.9f), style = Stroke(1.5f * s.dp))
}

/**
 * KF-04: a thin line showing the volume along a clip with volume keyframes, on a dB scale: the bottom is
 * silence ([AudioGain.FLOOR_DB] and below), the top 1000%; 100% sits three quarters of the way up.
 */
internal fun DrawScope.drawVolumeLine(s: TimelineScene, clip: Clip, visL: Float, visR: Float, top: Float, h: Float) {
    val step = 3 * s.dp
    val path = Path()
    var x = visL
    var first = true
    while (x <= visR + step) {
        val xx = minOf(x, visR)
        val y = top + 2 * s.dp + (h - 4 * s.dp) * (1 - volumeLevel(clip.volumeAt(s.axis.time(xx))))
        if (first) path.moveTo(xx, y) else path.lineTo(xx, y)
        first = false
        if (xx >= visR) break
        x += step
    }
    drawPath(path, VOLUME_LINE, style = Stroke(1.5f * s.dp))
}

/** Height of [volume] on the volume line, 0 (silent) to 1 (1000%). */
internal fun volumeLevel(volume: Double): Float {
    val top = AudioGain.toDb(AudioGain.MAX_VOLUME)
    val db = maxOf(AudioGain.toDb(volume), AudioGain.FLOOR_DB)
    return ((db - AudioGain.FLOOR_DB) / (top - AudioGain.FLOOR_DB)).toFloat().coerceIn(0f, 1f)
}
