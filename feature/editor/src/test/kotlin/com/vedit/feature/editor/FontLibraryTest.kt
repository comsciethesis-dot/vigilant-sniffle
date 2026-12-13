package com.vedit.feature.editor

import com.vedit.core.model.text.BundledFonts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** TXT-15: the Fonts tab's filters, search and sort, and the favourite/recent store. */
class FontLibraryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val all = BUNDLED_ENTRIES + listOf(FontEntry("u-1", "Zeta Hand", null, imported = true), FontEntry("u-2", "alpha mono", null, imported = true))

    @Test fun everyGroupShowsItsFifteenFontsInTheOwnersOrder() {
        for (f in FontFilter.entries) {
            val c = f.category ?: continue
            val shown = filterFonts(all, f, "")
            assertEquals(f.label, 15, shown.size)
            assertEquals(BundledFonts.inCategory(c).map { it.id }, shown.map { it.id })
        }
        assertEquals(152, filterFonts(all, FontFilter.ALL, "").size)
        assertEquals(listOf("u-1", "u-2"), filterFonts(all, FontFilter.MY_FONTS, "").map { it.id })
    }

    @Test fun searchFavouritesRecentAndAToZ() {
        assertEquals(listOf("Roboto", "Roboto Condensed", "Roboto Slab"), filterFonts(all, FontFilter.ALL, " ROBOTO ").map { it.name })
        assertEquals("favourites in the list's order", listOf("lato", "orbitron"), filterFonts(all, FontFilter.FAVORITES, "", favorites = setOf("orbitron", "lato")).map { it.id })
        assertEquals("recent keeps its own order", listOf("rye", "u-2", "inter"), filterFonts(all, FontFilter.RECENT, "", recent = listOf("rye", "u-2", "inter", "gone")).map { it.id })
        val az = filterFonts(all, FontFilter.ALL, "", alphabetical = true).map { it.name }
        assertEquals(az.sortedWith(String.CASE_INSENSITIVE_ORDER), az)
        assertEquals("Abril Fatface", az.first())
        assertTrue(az.indexOf("alpha mono") < az.indexOf("Anton"))
    }

    @Test fun favouritesAndRecentFontsSurviveAndABrokenFileIsSetAside() {
        val file = File(tmp.root, FontLibraryStore.FILE_NAME)
        val a = FontLibraryStore(file)
        assertTrue(a.toggleFavorite("inter"))
        assertTrue(a.toggleFavorite("rye"))
        assertTrue(a.toggleFavorite("inter"))
        for (i in 0 until 20) a.used("f$i")
        a.used("f5")
        val b = FontLibraryStore(file).load()
        assertEquals(listOf("rye"), b.favorites)
        assertEquals(FontLibraryStore.MAX_RECENT, b.recent.size)
        assertEquals("f5", b.recent.first())
        assertEquals(b.recent.size, b.recent.toSet().size)
        assertTrue(FontLibraryStore(file).forget("rye"))
        assertTrue(FontLibraryStore(file).load().favorites.isEmpty())
        file.writeText("{not json")
        assertTrue(FontLibraryStore(file).load().favorites.isEmpty())
        assertTrue(File(tmp.root, "${FontLibraryStore.FILE_NAME}.bad").isFile)
    }
}
