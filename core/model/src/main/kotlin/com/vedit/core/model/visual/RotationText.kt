package com.vedit.core.model.visual

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * How an unbounded rotation is written (M3 Part C2), CapCut-style. Pure and unit-tested.
 *
 * - [readout]: the Rotate ruler's value, whole turns and the angle left over: "63°", "1x 0°", "6x 63°",
 *   "-1x 90°". Tenths of a degree show only when there are some ("45.5°").
 * - [live]: the angle shown on the preview while twisting: "450.0°".
 * - [parse]: what the owner types: a plain number of degrees ("2223", "-450", "12,5"), or the readout's
 *   own form ("6x 63", "-1x 90°").
 */
object RotationText {
    fun readout(deg: Double): String {
        val tenths = (abs(deg) * 10).roundToLong()
        if (tenths == 0L) return "0°"
        val turns = tenths / 3600
        val rest = degrees(tenths % 3600)
        val sign = if (deg < 0) "-" else ""
        return if (turns == 0L) "$sign$rest°" else "$sign${turns}x $rest°"
    }

    fun live(deg: Double): String = String.format(Locale.ROOT, "%.1f°", deg)

    fun parse(text: String): Double? {
        val t = text.trim().replace(',', '.').removeSuffix("°").trim()
        t.toDoubleOrNull()?.let { return it.takeIf { v -> v.isFinite() } }
        val m = TURNS.matchEntire(t) ?: return null
        val turns = m.groupValues[2].toLong()
        val rest = m.groupValues[3].toDoubleOrNull() ?: return null
        if (rest >= 360.0) return null
        val value = turns * 360.0 + rest
        return if (m.groupValues[1] == "-") -value else value
    }

    private fun degrees(tenths: Long): String = if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"

    private val TURNS = Regex("""(-?)\s*(\d+)\s*[xX×]\s*(\d+(?:\.\d+)?)""")
}
