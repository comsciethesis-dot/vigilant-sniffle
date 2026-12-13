package com.vedit.core.model.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TXT-15: the owner's 150 fonts in ten groups, ids kept for old projects, and how weights are drawn. */
class BundledFontsTest {
    @Test fun oneHundredFiftyFontsInTenGroupsOfFifteenInTheOwnersOrder() {
        assertEquals(150, BundledFonts.ALL.size)
        assertEquals(150, BundledFonts.ALL.map { it.id }.toSet().size)
        assertEquals(150, BundledFonts.ALL.map { it.regular }.toSet().size)
        for (c in BundledFonts.Category.entries) assertEquals(c.label, 15, BundledFonts.inCategory(c).size)
        assertEquals(BundledFonts.Category.entries, BundledFonts.ALL.map { it.category }.distinct())
        assertEquals("Montserrat", BundledFonts.ALL.first().name)
        assertEquals("Changa", BundledFonts.ALL.last().name)
        for (name in listOf("Bebas Neue", "Playfair Display", "Great Vibes", "Orbitron", "Press Start 2P", "Slabo 27px", "GFS Didot", "Exo 2")) {
            assertNotNull(name, BundledFonts.ALL.firstOrNull { it.name == name })
        }
    }

    @Test fun theSixFontsOfEarlierVersionsKeepTheirIds() {
        for (id in listOf("lato", "anton", "bebas", "abril", "pacifico", "spacemono")) assertNotNull(id, BundledFonts.byId(id))
        assertEquals(BundledFonts.DEFAULT, "lato")
        assertEquals("Lato-Bold.ttf", BundledFonts.byId("lato")!!.bold)
    }

    @Test fun proprietaryFontsAreOpenLookAlikesNamedHonestly() {
        val stand = BundledFonts.ALL.filter { it.standsFor != null }.associate { it.standsFor!! to it.name }
        assertEquals(setOf("Impact", "Arial", "Helvetica"), stand.keys)
        for ((orig, name) in stand) assertTrue(name, name.contains("$orig style") && !name.startsWith(orig))
        assertTrue(BundledFonts.ALL.none { it.name == "Impact" || it.name == "Arial" || it.name == "Helvetica" })
    }

    @Test fun weightsMapToTheAxisTheBoldFileOrADrawnBold() {
        val mont = BundledFonts.byId("montserrat")!!
        assertEquals(FontFace(false, 400, false), FontFace.of(mont, 400, bold = false))
        assertEquals(FontFace(false, 700, false), FontFace.of(mont, 400, bold = true))
        assertEquals(FontFace(false, 900, false), FontFace.of(mont, 900, bold = true))
        assertEquals("clamped to the font's range", 100, FontFace.of(mont, 50, false).axisWeight)
        val lato = BundledFonts.byId("lato")!!
        assertEquals("as before v23: Bold uses the bold file", FontFace(true, null, false), FontFace.of(lato, 400, bold = true))
        assertEquals(FontFace(false, null, false), FontFace.of(lato, 500, bold = false))
        val anton = BundledFonts.byId("anton")!!
        assertEquals("as before v23: no bold face, drawn bold", FontFace(false, null, true), FontFace.of(anton, 400, bold = true))
        assertTrue(FontFace.imported(700, false).syntheticBold)
        assertFalse(FontFace.imported(400, false).syntheticBold)
        assertNull(BundledFonts.byId("impact"))
    }

    @Test fun gradientColoursAndWeightAreKeptInRange() {
        val s = TextStyle(weight = 5000, gradientColors = listOf(0xFF000000), gradientAngle = -90.0).clamped()
        assertEquals(TextStyle.MAX_WEIGHT, s.weight)
        assertEquals(2, s.gradientColors.size)
        assertEquals(270.0, s.gradientAngle, 1e-9)
        assertEquals(TextStyle.MAX_GRADIENT_COLORS, TextStyle(gradientColors = List(9) { 0xFFFFFFFF }).clamped().gradientColors.size)
    }
}
