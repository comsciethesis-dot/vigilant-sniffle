package com.vedit.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** QA-07: the licence table the app shows (and CI checks the APK's libraries against) is well formed and complete. */
class LicenceCatalogTest {
    private val dir = File("src/main/assets/${LicenceCatalog.DIR}")

    @Test fun theBundledTableParsesAndEveryLicenceHasItsText() {
        val libs = LicenceCatalog.parse(File("src/main/assets/${LicenceCatalog.TABLE}").readText())
        assertTrue("rows: ${libs.size}", libs.size >= 15)
        val groups = LicenceCatalog.groups(libs) { File(dir, "$it.txt").readText() }
        assertEquals("Apache-2.0", groups.first().licence)
        for (g in groups) assertTrue("${g.licence} text is empty", g.text.length > 500)
        assertTrue(groups.first { it.licence == "Apache-2.0" }.text.contains("TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION"))
        assertTrue("MIT and BSD rows name their copyright holder", libs.filter { it.licence != "Apache-2.0" }.all { it.notice != null })
    }

    @Test fun aMalformedRowIsAnErrorNotSkipped() {
        assertThrows(IllegalArgumentException::class.java) { LicenceCatalog.parse("androidx.\tAndroidX\tApache-2.0") }
        assertThrows(IllegalArgumentException::class.java) { LicenceCatalog.parse("x\tX\tGPL-3.0\t-") }
        assertEquals(1, LicenceCatalog.parse("# comment\n\nx\tX\tMIT\tCopyright X\n").size)
    }
}
