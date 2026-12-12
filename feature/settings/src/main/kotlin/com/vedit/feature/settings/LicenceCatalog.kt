package com.vedit.feature.settings

import android.content.res.AssetManager

/** One row of `assets/licences/libraries.tsv`: the Maven [match] it covers, a readable [name], its SPDX [licence] and [notice]. */
data class LicensedLibrary(val match: String, val name: String, val licence: String, val notice: String?)

/** A licence and the libraries under it, with its full [text]. */
data class LicenceGroup(val licence: String, val title: String, val libraries: List<LicensedLibrary>, val text: String)

/** A bundled font and its licence text. */
data class FontLicence(val font: String, val text: String)

/** The open-source licences of everything in the APK (QA-07), read from the app's assets. */
object LicenceCatalog {
    const val DIR = "licences"
    const val TABLE = "$DIR/libraries.tsv"
    private const val FONTS = "fonts"

    val TITLES = mapOf(
        "Apache-2.0" to "Apache License 2.0",
        "MIT" to "MIT License",
        "BSD-3-Clause" to "BSD 3-Clause License",
        "BSD-2-Clause" to "BSD 2-Clause License",
    )

    /** Parses the table; blank lines and lines starting with `#` are skipped. A malformed row is an error, never skipped. */
    fun parse(tsv: String): List<LicensedLibrary> = tsv.lines().withIndex()
        .filter { (_, l) -> l.isNotBlank() && !l.startsWith("#") }
        .map { (i, l) ->
            val c = l.split('\t')
            require(c.size == 4 && c.all { it.isNotBlank() }) { "$TABLE line ${i + 1}: expected 4 tab-separated columns" }
            require(c[2] in TITLES) { "$TABLE line ${i + 1}: unknown licence ${c[2]}" }
            LicensedLibrary(c[0], c[1], c[2], c[3].takeUnless { it == "-" })
        }

    /** Libraries grouped by licence, most used first; each licence's text comes from `licences/<SPDX>.txt`. */
    fun groups(libraries: List<LicensedLibrary>, text: (String) -> String): List<LicenceGroup> =
        libraries.groupBy { it.licence }.entries.sortedByDescending { it.value.size }
            .map { (id, libs) -> LicenceGroup(id, TITLES.getValue(id), libs, text(id)) }

    fun load(assets: AssetManager): Pair<List<LicenceGroup>, List<FontLicence>> {
        fun read(path: String) = assets.open(path).bufferedReader().use { it.readText() }
        val groups = groups(parse(read(TABLE))) { read("$DIR/$it.txt") }
        val fonts = (assets.list(FONTS) ?: emptyArray()).filter { it.startsWith("OFL-") && it.endsWith(".txt") }.sorted()
            .map { FontLicence(fontName(it), read("$FONTS/$it")) }
        return groups to fonts
    }

    private fun fontName(file: String): String = when (val id = file.removePrefix("OFL-").removeSuffix(".txt")) {
        "lato" -> "Lato"; "anton" -> "Anton"; "bebasneue" -> "Bebas Neue"; "abrilfatface" -> "Abril Fatface"
        "pacifico" -> "Pacifico"; "spacemono" -> "Space Mono"; else -> id
    }
}
