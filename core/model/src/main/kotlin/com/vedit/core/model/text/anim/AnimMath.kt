package com.vedit.core.model.text.anim

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/** Easing curves for text animations: progress 0..1 to eased progress, exactly 0 at 0 and 1 at 1. */
enum class Ease {
    LINEAR, OUT_QUAD, OUT_CUBIC, OUT_QUART, OUT_EXPO, IN_OUT_SINE, IN_OUT_CUBIC, OUT_BACK, OUT_BACK_STRONG,
    OUT_BOUNCE, OUT_ELASTIC, IN_QUAD, IN_CUBIC, IN_QUART, IN_EXPO, IN_BACK, STEP;

    fun of(q: Double): Double {
        if (q <= 0.0) return 0.0
        if (q >= 1.0) return 1.0
        return when (this) {
            LINEAR -> q
            OUT_QUAD -> 1 - (1 - q) * (1 - q)
            OUT_CUBIC -> 1 - (1 - q).pow(3)
            OUT_QUART -> 1 - (1 - q).pow(4)
            OUT_EXPO -> (1 - 2.0.pow(-10 * q)) / EXPO_SPAN
            IN_OUT_SINE -> -(cos(PI * q) - 1) / 2
            IN_OUT_CUBIC -> if (q < 0.5) 4 * q * q * q else 1 - (-2 * q + 2).pow(3) / 2
            OUT_BACK -> back(q, 1.70158)
            OUT_BACK_STRONG -> back(q, 3.2)
            OUT_BOUNCE -> bounce(q)
            OUT_ELASTIC -> 2.0.pow(-10 * q) * sin((q * 10 - 0.75) * (2 * PI / 3)) + 1
            IN_QUAD -> q * q
            IN_CUBIC -> q * q * q
            IN_QUART -> q * q * q * q
            IN_EXPO -> (2.0.pow(10 * q - 10) - EXPO_FLOOR) / EXPO_SPAN
            IN_BACK -> 2.70158 * q * q * q - 1.70158 * q * q
            STEP -> 1.0
        }
    }

    private companion object {
        /** The exponential curves are rescaled to meet 0 and 1 exactly, so they don't jump at their ends. */
        val EXPO_FLOOR = 2.0.pow(-10)
        val EXPO_SPAN = 1 - 2.0.pow(-10)
    }

    private fun back(q: Double, c1: Double): Double {
        val c3 = c1 + 1
        val x = q - 1
        return 1 + c3 * x * x * x + c1 * x * x
    }

    private fun bounce(q: Double): Double {
        val n1 = 7.5625
        val d1 = 2.75
        var x = q
        return when {
            x < 1 / d1 -> n1 * x * x
            x < 2 / d1 -> { x -= 1.5 / d1; n1 * x * x + 0.75 }
            x < 2.5 / d1 -> { x -= 2.25 / d1; n1 * x * x + 0.9375 }
            else -> { x -= 2.625 / d1; n1 * x * x + 0.984375 }
        }
    }
}

/**
 * Seeded randomness for the random-looking presets (Random, Shuffle, Rain Down, Jitter, Shake…): a pure
 * hash of (seed, a, b), so every playback and the export draw the same thing.
 */
object AnimRandom {
    /** A number in [0, 1) from the seed and two integers (SplitMix64 finaliser). */
    fun unit(seed: Int, a: Int, b: Int = 0): Double {
        var z = seed.toLong() * -0x61c8864680b583ebL + a.toLong() * 0x2545F4914F6CDD1DL + b.toLong() * 0x9E3779B97F4A7C15uL.toLong() + 0x632BE59BD9B4E019L
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        z = z xor (z ushr 31)
        return (z ushr 11).toDouble() / (1L shl 53).toDouble()
    }

    /** A number in [-1, 1). */
    fun signed(seed: Int, a: Int, b: Int = 0): Double = unit(seed, a, b) * 2 - 1

    /** Smooth noise in [-1, 1] along [x] (cosine-interpolated values at whole numbers). */
    fun smooth(seed: Int, channel: Int, x: Double): Double {
        val i = floor(x)
        val f = x - i
        val w = (1 - cos(PI * f)) / 2
        val a = signed(seed, i.toInt(), channel)
        val b = signed(seed, i.toInt() + 1, channel)
        return a + (b - a) * w
    }

    /** Stepped noise in [-1, 1]: a new value at every whole number of [x]. */
    fun stepped(seed: Int, channel: Int, x: Double): Double = signed(seed, floor(x).toInt(), channel)

    /** A random order of 0 until [n]: position of each index. */
    fun order(seed: Int, n: Int, salt: Int): IntArray {
        val idx = (0 until n).sortedBy { unit(seed, it, salt) }
        val pos = IntArray(n)
        idx.forEachIndexed { p, i -> pos[i] = p }
        return pos
    }
}

internal fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

internal fun clamp01(x: Double): Double = x.coerceIn(0.0, 1.0)
