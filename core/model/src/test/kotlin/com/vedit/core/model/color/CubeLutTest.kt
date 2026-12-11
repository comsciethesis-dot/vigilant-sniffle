package com.vedit.core.model.color

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** COL-06: reading `.cube` files; anything unusable is refused with its reason. */
class CubeLutTest {
    private fun identity(n: Int, header: String = ""): String = buildString {
        append("# made by a test\nTITLE \"Identity $n\"\n$header")
        append("LUT_3D_SIZE $n\n")
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) append("${r / (n - 1.0)} ${g / (n - 1.0)} ${b / (n - 1.0)}\n")
    }

    private fun refused(text: String, contains: String) {
        try { CubeLut.parse(text); fail("accepted") } catch (e: LutFormatException) { assertTrue(e.message, e.message!!.contains(contains)) }
    }

    @Test fun anIdentityLutReadsBackItsInput() {
        val lut = CubeLut.parse(identity(17))
        assertEquals("Identity 17", lut.title)
        assertEquals(17, lut.size)
        for (c in listOf(doubleArrayOf(0.1, 0.5, 0.9), doubleArrayOf(0.33, 0.0, 1.0))) assertArrayEquals(c, lut.sample(c), 1e-6)
    }

    @Test fun redChangesFastest() {
        val lut = CubeLut.parse("LUT_3D_SIZE 2\n0 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n")
        assertArrayEquals(doubleArrayOf(1.0, 0.0, 0.0), lut.sample(doubleArrayOf(1.0, 0.0, 0.0)), 1e-9)
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 1.0), lut.sample(doubleArrayOf(0.0, 0.0, 1.0)), 1e-9)
    }

    @Test fun domainAndWindowsLineEndingsAreRead() {
        val lut = CubeLut.parse(identity(2, "DOMAIN_MIN 0 0 0\r\nDOMAIN_MAX 2 2 2\r\n").replace("\n", "\r\n"))
        assertArrayEquals(doubleArrayOf(0.5, 0.5, 0.5), lut.sample(doubleArrayOf(1.0, 1.0, 1.0)), 1e-6)
    }

    @Test fun unusableFilesAreRefusedWithTheReason() {
        refused("LUT_1D_SIZE 4\n0 0 0\n", "1D LUT")
        refused("TITLE \"x\"\n", "LUT_3D_SIZE is missing")
        refused("LUT_3D_SIZE 2\n0 0 0\n", "has 1 colour values")
        refused("LUT_3D_SIZE 99\n", "sizes 2 to 65")
        refused("LUT_3D_SIZE 2\n0 0 x\n", "not a number")
        refused("0 0 0\nLUT_3D_SIZE 2\n", "before LUT_3D_SIZE")
        refused(identity(2) + "1 1 1\n", "more than")
        refused("LUT_3D_SIZE 2\n1 2\n", "should hold 3 numbers")
    }
}
