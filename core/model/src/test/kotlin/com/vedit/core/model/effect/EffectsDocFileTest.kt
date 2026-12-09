package com.vedit.core.model.effect

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** docs/EFFECTS.md lists every effect with its exact name, group, description and settings, as the app shows them. */
class EffectsDocFileTest {
    /** The effects table as docs/EFFECTS.md has it, one section per group. */
    private fun table(): String = buildString {
        for (g in EffectGroup.entries) {
            appendLine("### ${g.label}")
            appendLine()
            appendLine("| Effect | What it does | Settings |")
            appendLine("|---|---|---|")
            for (d in EffectRegistry.inGroup(g)) {
                val notes = listOfNotNull("flashes at most 3 times a second".takeIf { d.flashing }, "particles".takeIf { d.particles != null })
                val what = d.description + if (notes.isEmpty()) "" else " (${notes.joinToString(", ")})"
                appendLine("| ${d.name} | $what | ${EffectDocs.settingsLine(d)} |")
            }
            appendLine()
        }
    }

    @Test fun docsListEveryEffectAsTheAppDoes() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "docs/EFFECTS.md") }.firstOrNull { it.exists() }
        val expected = table()
        if (System.getenv("WRITE_EFFECTS_TABLE") != null) File("build/effects-table.md").apply { parentFile.mkdirs(); writeText(expected) }
        assertTrue("docs/EFFECTS.md not found", file != null)
        val text = file!!.readText()
        assertTrue("docs/EFFECTS.md's effects table is out of date: rerun with WRITE_EFFECTS_TABLE=1 and paste build/effects-table.md", text.contains(expected))
    }
}
