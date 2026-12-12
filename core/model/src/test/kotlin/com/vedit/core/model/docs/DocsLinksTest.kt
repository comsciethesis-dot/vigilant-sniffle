package com.vedit.core.model.docs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** QA-06: every relative link in README.md and docs/ points to a file that exists and, with `#anchor`, to a heading in it. */
class DocsLinksTest {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "FEATURES.md").exists() }

    /** GitHub's heading anchor: lower case, punctuation other than '-' and '_' dropped, spaces to '-'. */
    private fun anchor(heading: String): String =
        heading.trim().lowercase().replace(Regex("[^\\p{L}\\p{N} _-]"), "").replace(' ', '-')

    private fun anchors(file: File): Set<String> = file.readLines()
        .filter { it.startsWith("#") }.map { anchor(it.trimStart('#')) }.toSet()

    @Test fun everyRelativeLinkResolves() {
        val docs = listOf(File(root, "README.md")) + (File(root, "docs").listFiles { f -> f.extension == "md" }?.toList() ?: emptyList())
        assertTrue(docs.size > 10)
        val broken = mutableListOf<String>()
        for (doc in docs) {
            for (m in Regex("\\]\\(([^)\\s]+)\\)").findAll(doc.readText())) {
                val link = m.groupValues[1]
                if (link.startsWith("http") || link.startsWith("mailto:") || link.startsWith("../../")) continue
                val path = link.substringBefore('#')
                val target = if (path.isEmpty()) doc else File(doc.parentFile, path).normalize()
                if (!target.exists()) { broken += "${doc.name}: $link (no file)"; continue }
                val frag = link.substringAfter('#', "")
                if (frag.isNotEmpty() && target.extension == "md" && frag !in anchors(target)) broken += "${doc.name}: $link (no heading)"
            }
        }
        assertEquals("broken links:\n" + broken.joinToString("\n"), emptyList<String>(), broken)
    }

    @Test fun anchorsFollowGitHubsRules() {
        assertEquals("look-overlays-and-speed-milestone-3-part-a", anchor(" Look, overlays and speed (Milestone 3 Part A)"))
        assertEquals("transform--advanced-milestone-3-part-c2", anchor(" Transform › Advanced (Milestone 3 Part C2)"))
    }
}
