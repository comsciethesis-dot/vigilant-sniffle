package com.vedit.core.model.docs

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * QA-08: docs/COMPLETION_REPORT.md carries the counts and the open items exactly as FEATURES.md has
 * them, so the report can't drift from the feature list. Rerun with WRITE_COMPLETION_TABLES=1 and paste
 * build/completion-tables.md into the report after FEATURES.md changes.
 */
class FeatureReportTest {
    private data class Row(val id: String, val name: String, val milestone: String, val priority: String, val status: String)

    private fun repoFile(path: String): File? =
        generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, path) }.firstOrNull { it.exists() }

    private fun rows(features: String): List<Row> = features.lines()
        .filter { Regex("^\\| [A-Z]+-[0-9]+ \\|").containsMatchIn(it) }
        .map { line -> line.split('|').map { it.trim() }.let { c -> Row(c[1], c[2], c[3], c[4], c[5]) } }

    private fun tables(rows: List<Row>): String = buildString {
        val statuses = STATUSES.filter { s -> rows.any { it.status == s } }
        appendLine("| Status | Features |")
        appendLine("|---|---|")
        for (s in statuses) appendLine("| $s | ${rows.count { it.status == s }} |")
        appendLine("| **Total** | **${rows.size}** |")
        appendLine()
        appendLine("| Milestone | " + statuses.joinToString(" | ") + " |")
        appendLine("|---|" + statuses.joinToString("") { "---|" })
        for (m in rows.map { it.milestone }.distinct().sortedWith(compareBy({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it }))) {
            appendLine("| $m | " + statuses.joinToString(" | ") { s -> rows.count { it.milestone == m && it.status == s }.toString() } + " |")
        }
        appendLine()
        appendLine("| ID | Feature | M | Priority | Status |")
        appendLine("|---|---|---|---|---|")
        for (r in rows.filter { it.status in OPEN }.sortedWith(compareBy({ OPEN.indexOf(it.status) }, { it.id }))) {
            appendLine("| ${r.id} | ${r.name} | ${r.milestone} | ${r.priority} | ${r.status} |")
        }
    }

    @Test fun reportMatchesTheFeatureList() {
        val features = checkNotNull(repoFile("FEATURES.md")) { "FEATURES.md not found" }
        val rows = rows(features.readText())
        assertTrue("FEATURES.md rows: ${rows.size}", rows.size > 200)
        assertTrue("unknown status: ${rows.filter { it.status !in STATUSES }}", rows.all { it.status in STATUSES })
        val expected = tables(rows)
        if (System.getenv("WRITE_COMPLETION_TABLES") != null) File("build/completion-tables.md").apply { parentFile.mkdirs(); writeText(expected) }
        val report = checkNotNull(repoFile("docs/COMPLETION_REPORT.md")) { "docs/COMPLETION_REPORT.md not found" }
        assertTrue(
            "docs/COMPLETION_REPORT.md's tables are out of date: rerun with WRITE_COMPLETION_TABLES=1 and paste build/completion-tables.md",
            report.readText().contains(expected),
        )
    }

    private companion object {
        val STATUSES = listOf("VERIFIED", "TESTED", "IMPLEMENTED", "IN PROGRESS", "NOT STARTED", "BLOCKED", "DROPPED")
        val OPEN = listOf("BLOCKED", "IN PROGRESS", "NOT STARTED", "DROPPED")
    }
}
