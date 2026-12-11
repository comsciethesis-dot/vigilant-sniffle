package com.vedit.core.model.transition

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** docs/TRANSITIONS.md lists every transition with its exact name, tab, description and settings, as the app has them. */
class TransitionsDocFileTest {
    private fun setting(s: TransitionSetting): String =
        if (s.isChoice) "${s.label}: ${s.options.joinToString(", ")} (default ${s.options[s.default.toInt()]})"
        else "${s.label}: ${s.min.toInt()} to ${s.max.toInt()}${s.unit} (default ${s.default.toInt()}${s.unit})"

    private fun table(): String = buildString {
        appendLine("| Transition | Tab | What it does | Settings |")
        appendLine("|---|---|---|---|")
        for (d in TransitionRegistry.ALL) {
            appendLine("| ${d.name} | ${d.group.label} | ${d.description} | ${d.settings.joinToString(" · ") { setting(it) }.ifEmpty { "None" }} |")
        }
    }

    @Test fun docsListEveryTransitionAsTheAppDoes() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "docs/TRANSITIONS.md") }.firstOrNull { it.exists() }
        val expected = table()
        if (System.getenv("WRITE_TRANSITIONS_TABLE") != null) File("build/transitions-table.md").apply { parentFile.mkdirs(); writeText(expected) }
        assertTrue("docs/TRANSITIONS.md not found", file != null)
        assertTrue("docs/TRANSITIONS.md's table is out of date: rerun with WRITE_TRANSITIONS_TABLE=1 and paste build/transitions-table.md", file!!.readText().contains(expected))
    }
}
