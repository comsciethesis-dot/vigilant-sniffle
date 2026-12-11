package com.vedit.core.model.color

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** COL-01..COL-05: the CPU reference of the grade, which the GPU shader follows. */
class ColorMathTest {
    private fun grade(vararg v: Pair<String, Double>) = ColorGrade.of(mapOf(*v))
    private fun tables(g: ColorGrade) = g.curves.map { ToneCurve.table(it) }
    private fun apply(rgb: DoubleArray, g: ColorGrade) = ColorMath.apply(rgb, g, tables(g))

    private val samples = listOf(
        doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(1.0, 1.0, 1.0), doubleArrayOf(0.5, 0.5, 0.5),
        doubleArrayOf(0.8, 0.3, 0.1), doubleArrayOf(0.1, 0.6, 0.9), doubleArrayOf(0.25, 0.75, 0.4),
    )

    @Test fun theDefaultGradeChangesNothing() {
        val g = grade()
        assertTrue(ColorGrade.isNeutral(emptyMap()))
        for (s in samples) assertArrayEquals(s, apply(s, g), 1e-12)
    }

    @Test fun exposureOfPlusFiftyIsOneStopInLinearLight() {
        val out = apply(doubleArrayOf(0.2, 0.2, 0.2), grade(ColorKeys.EXPOSURE to 50.0))
        assertEquals(ColorMath.toLinear(0.2) * 2, ColorMath.toLinear(out[0]), 1e-9)
        val dark = apply(doubleArrayOf(0.8, 0.8, 0.8), grade(ColorKeys.EXPOSURE to -100.0))
        assertEquals(ColorMath.toLinear(0.8) / 4, ColorMath.toLinear(dark[0]), 1e-9)
    }

    @Test fun brightnessLiftsMidtonesButKeepsBlackAndWhite() {
        val g = grade(ColorKeys.BRIGHTNESS to 60.0)
        assertTrue(apply(doubleArrayOf(0.5, 0.5, 0.5), g)[0] > 0.6)
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 0.0), apply(doubleArrayOf(0.0, 0.0, 0.0), g), 1e-12)
        assertArrayEquals(doubleArrayOf(1.0, 1.0, 1.0), apply(doubleArrayOf(1.0, 1.0, 1.0), g), 1e-12)
    }

    @Test fun contrastPivotsOnMiddleGrey() {
        val g = grade(ColorKeys.CONTRAST to 100.0)
        assertEquals(0.5, apply(doubleArrayOf(0.5, 0.5, 0.5), g)[0], 1e-12)
        assertEquals(0.1, apply(doubleArrayOf(0.3, 0.3, 0.3), g)[0], 1e-12)
        assertEquals(0.4, apply(doubleArrayOf(0.3, 0.3, 0.3), grade(ColorKeys.CONTRAST to -100.0))[0], 1e-12)
    }

    @Test fun saturationMinusHundredIsGreyWithTheSameLuma() {
        val c = doubleArrayOf(0.8, 0.3, 0.1)
        val out = apply(c, grade(ColorKeys.SATURATION to -100.0))
        val y = ColorMath.luma(0.8, 0.3, 0.1)
        assertArrayEquals(doubleArrayOf(y, y, y), out, 1e-12)
    }

    @Test fun temperatureWarmsAndTintTurnsMagenta() {
        val warm = apply(doubleArrayOf(0.5, 0.5, 0.5), grade(ColorKeys.TEMPERATURE to 60.0))
        assertTrue(warm[0] > 0.5 && warm[2] < 0.5)
        val cool = apply(doubleArrayOf(0.5, 0.5, 0.5), grade(ColorKeys.TEMPERATURE to -60.0))
        assertTrue(cool[0] < 0.5 && cool[2] > 0.5)
        val magenta = apply(doubleArrayOf(0.5, 0.5, 0.5), grade(ColorKeys.TINT to 60.0))
        assertTrue(magenta[1] < 0.5 && abs(magenta[0] - 0.5) < 1e-12)
    }

    @Test fun highlightsAndShadowsChangeTheirOwnTones() {
        val dark = doubleArrayOf(0.1, 0.1, 0.1)
        val light = doubleArrayOf(0.9, 0.9, 0.9)
        val shadows = grade(ColorKeys.SHADOWS to 100.0)
        assertTrue(apply(dark, shadows)[0] > 0.3)
        assertEquals(0.9, apply(light, shadows)[0], 1e-12)
        val highlights = grade(ColorKeys.HIGHLIGHTS to -100.0)
        assertTrue(apply(light, highlights)[0] < 0.7)
        assertEquals(0.1, apply(dark, highlights)[0], 1e-12)
    }

    @Test fun whitesAndBlacksMoveTheEnds() {
        assertEquals(1.0, apply(doubleArrayOf(0.7, 0.7, 0.7), grade(ColorKeys.WHITES to 100.0))[0], 1e-12)
        assertTrue(apply(doubleArrayOf(0.0, 0.0, 0.0), grade(ColorKeys.BLACKS to 100.0))[0] > 0.15)
        assertEquals(0.0, apply(doubleArrayOf(0.15, 0.15, 0.15), grade(ColorKeys.BLACKS to -100.0))[0], 1e-12)
    }

    @Test fun bandWeightsShareEachHueBetweenTwoNeighbours() {
        for (h in 0 until 360 step 7) {
            val w = ColorMath.bandWeights(h.toDouble())
            assertEquals(1.0, w.sum(), 1e-12)
            assertTrue(w.count { it > 0 } <= 2)
        }
        assertEquals(1.0, ColorMath.bandWeights(120.0)[HueBand.GREEN.ordinal], 1e-12)
        assertEquals(0.5, ColorMath.bandWeights(330.0)[HueBand.RED.ordinal], 1e-12)
    }

    @Test fun hslChangesOnlyItsHueRange() {
        val green = doubleArrayOf(0.2, 0.8, 0.2)
        val red = doubleArrayOf(0.8, 0.2, 0.2)
        val g = grade(ColorKeys.sat(HueBand.GREEN) to -100.0, ColorKeys.hue(HueBand.GREEN) to 50.0)
        val out = apply(green, g)
        assertEquals(out[0], out[1], 1e-9) // fully desaturated
        assertArrayEquals(red, apply(red, g), 1e-9)
        val lighter = apply(green, grade(ColorKeys.light(HueBand.GREEN) to 100.0))
        assertTrue(lighter[1] > 0.8 && lighter[0] > 0.2)
        val grey = doubleArrayOf(0.4, 0.4, 0.4)
        assertArrayEquals("greys are never changed by HSL", grey, apply(grey, grade(ColorKeys.light(HueBand.RED) to 100.0, ColorKeys.sat(HueBand.RED) to 100.0)), 1e-12)
    }

    @Test fun wheelsLiftGammaAndGain() {
        val lift = grade(ColorKeys.wheelLuma(Wheel.LIFT) to 100.0)
        assertEquals(0.25, apply(doubleArrayOf(0.0, 0.0, 0.0), lift)[0], 1e-12)
        assertEquals(1.0, apply(doubleArrayOf(1.0, 1.0, 1.0), lift)[0], 1e-12)
        val gain = grade(ColorKeys.wheelLuma(Wheel.GAIN) to -100.0)
        assertEquals(0.25, apply(doubleArrayOf(0.5, 0.5, 0.5), gain)[0], 1e-12)
        val gamma = grade(ColorKeys.wheelLuma(Wheel.GAMMA) to 100.0)
        assertTrue(apply(doubleArrayOf(0.5, 0.5, 0.5), gamma)[0] > 0.6)
        // Gain pushed towards red (angle 0): red up, green and blue down, at white.
        val red = apply(doubleArrayOf(0.6, 0.6, 0.6), grade(ColorKeys.wheelX(Wheel.GAIN) to 100.0))
        assertTrue(red[0] > 0.6 && red[1] < 0.6 && red[2] < 0.6)
    }

    @Test fun curvesMoveEachChannel() {
        val g = grade(ColorKeys.curveY(CurveChannel.RED, 2) to 75.0, ColorKeys.curveY(CurveChannel.MASTER, 4) to 50.0)
        val out = apply(doubleArrayOf(1.0, 1.0, 0.5), g)
        assertEquals(0.75, out[0], 0.01) // master 1 → 0.5 (its end point), red 0.5 → 0.75
        assertEquals(0.5, out[1], 0.01) // master 1 → 0.5
        assertEquals(0.5, out[2], 0.01) // master keeps its middle point at 0.5
    }

    @Test fun aLutAtHalfIntensityMixesHalfWay() {
        val inverse = CubeLut("inv", 2, doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(1.0, 1.0, 1.0), FloatArray(24).also { d ->
            var n = 0
            for (b in 0..1) for (gg in 0..1) for (r in 0..1) { d[n++] = 1f - r; d[n++] = 1f - gg; d[n++] = 1f - b }
        })
        val g = grade(ColorKeys.LUT_AMOUNT to 50.0)
        val out = ColorMath.apply(doubleArrayOf(0.2, 0.6, 1.0), g, tables(g), inverse)
        assertArrayEquals(doubleArrayOf(0.5, 0.5, 0.5), out, 1e-6)
    }

    @Test fun chromaKeyRemovesGreenKeepsSkinAndRemovesSpill() {
        val green = doubleArrayOf(0.0, 1.0, 0.0)
        assertEquals(0.0, ColorMath.chromaKey(doubleArrayOf(0.1, 0.9, 0.15), green, 0.4, 0.2, 0.5).first, 1e-12)
        val (skin, _) = ColorMath.chromaKey(doubleArrayOf(0.9, 0.65, 0.5), green, 0.4, 0.2, 0.5)
        assertEquals(1.0, skin, 1e-12)
        val (_, despilled) = ColorMath.chromaKey(doubleArrayOf(0.7, 0.8, 0.6), green, 0.4, 0.2, 1.0)
        assertTrue("spill removal makes a greenish edge less green", despilled[1] - despilled[0] < 0.8 - 0.7)
        val blueScreen = ColorMath.chromaKey(doubleArrayOf(0.05, 0.1, 0.9), doubleArrayOf(0.0, 0.0, 1.0), 0.4, 0.2, 0.0).first
        assertEquals(0.0, blueScreen, 1e-12)
    }
}
