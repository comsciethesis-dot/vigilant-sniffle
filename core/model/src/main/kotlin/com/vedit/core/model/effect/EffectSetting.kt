package com.vedit.core.model.effect

import kotlin.math.roundToInt

/**
 * One typed, keyframable setting of a video effect (FX-01, KF-05). A setting is stored as one or more numbers
 * in the effect's value map ([keys]); every key is interpolated between keyframes with the keyframe's easing.
 *
 * - [Number]: a value in [Number.min]..[Number.max] (one key, the setting's id).
 * - [Angle]: degrees 0..360 (one key); interpolated by its raw value.
 * - [Colour]: red, green and blue in 0..1 (keys `id.r`, `id.g`, `id.b`), interpolated per channel.
 * - [Choice]: an option index (one key, `id#`); held, never blended: it changes exactly at the next keyframe.
 * - [Point]: a place on the canvas, x and y in 0..1 from the top-left (keys `id.x`, `id.y`).
 */
sealed class EffectSetting {
    abstract val id: String
    abstract val label: String
    abstract val keys: List<String>
    abstract val defaults: Map<String, Double>

    /** [value] for storage key [key] kept in this setting's range. */
    abstract fun clamp(key: String, value: Double): Double

    data class Number(
        override val id: String,
        override val label: String,
        val min: Double,
        val max: Double,
        val default: Double,
        /** Shown after the value: "%", "°" or "". */
        val unit: String = "%",
        /** Whole numbers only (for example a count of mirror segments). */
        val whole: Boolean = false,
    ) : EffectSetting() {
        init {
            require(min < max && default in min..max) { "$id: default $default outside $min..$max" }
        }
        override val keys get() = listOf(id)
        override val defaults get() = mapOf(id to default)
        override fun clamp(key: String, value: Double): Double {
            val v = if (value.isFinite()) value.coerceIn(min, max) else default
            return if (whole) v.roundToInt().toDouble() else v
        }
    }

    data class Angle(override val id: String, override val label: String, val default: Double) : EffectSetting() {
        init {
            require(default in MIN..MAX) { "$id: default angle $default outside $MIN..$MAX" }
        }
        override val keys get() = listOf(id)
        override val defaults get() = mapOf(id to default)
        override fun clamp(key: String, value: Double): Double = if (value.isFinite()) value.coerceIn(MIN, MAX) else default

        companion object {
            const val MIN = 0.0
            const val MAX = 360.0
        }
    }

    data class Colour(override val id: String, override val label: String, val default: Int) : EffectSetting() {
        override val keys get() = listOf("$id.r", "$id.g", "$id.b")
        override val defaults get() = mapOf(
            "$id.r" to ((default shr 16) and 0xFF) / 255.0,
            "$id.g" to ((default shr 8) and 0xFF) / 255.0,
            "$id.b" to (default and 0xFF) / 255.0,
        )
        override fun clamp(key: String, value: Double): Double = if (value.isFinite()) value.coerceIn(0.0, 1.0) else defaults[key] ?: 0.0
    }

    data class Choice(override val id: String, override val label: String, val options: List<String>, val default: Int) : EffectSetting() {
        init {
            require(options.size >= 2 && default in options.indices) { "$id: bad choice" }
        }
        val key: String get() = "$id$STEP_MARK"
        override val keys get() = listOf(key)
        override val defaults get() = mapOf(key to default.toDouble())
        override fun clamp(key: String, value: Double): Double =
            if (value.isFinite()) value.roundToInt().coerceIn(0, options.lastIndex).toDouble() else default.toDouble()
    }

    data class Point(override val id: String, override val label: String, val defaultX: Double, val defaultY: Double) : EffectSetting() {
        init {
            require(defaultX in 0.0..1.0 && defaultY in 0.0..1.0) { "$id: default point outside the canvas" }
        }
        override val keys get() = listOf("$id.x", "$id.y")
        override val defaults get() = mapOf("$id.x" to defaultX, "$id.y" to defaultY)
        override fun clamp(key: String, value: Double): Double = if (value.isFinite()) value.coerceIn(0.0, 1.0) else defaults[key] ?: 0.5
    }

    companion object {
        /** Storage keys ending with this are held between keyframes instead of blended (choices). */
        const val STEP_MARK = "#"

        fun isStepKey(key: String): Boolean = key.endsWith(STEP_MARK)
    }
}
