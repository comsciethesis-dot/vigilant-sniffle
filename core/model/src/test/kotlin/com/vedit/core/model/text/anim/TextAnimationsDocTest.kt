package com.vedit.core.model.text.anim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * docs/TEXT_ANIMATIONS.md lists every preset with its one-line description, in the panel's order, and must
 * match the presets in the code. Run with VEDIT_WRITE_DOCS=1 to write it again after changing a preset.
 */
class TextAnimationsDocTest {
    private fun docFile(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return File(requireNotNull(dir) { "project root not found" }, "docs/TEXT_ANIMATIONS.md")
    }

    @Test fun theDocListsEveryPresetWithItsDescription() {
        val expected = generate()
        val file = docFile()
        if (System.getenv("VEDIT_WRITE_DOCS") == "1") file.writeText(expected)
        assertTrue("docs/TEXT_ANIMATIONS.md is missing", file.isFile)
        assertEquals("docs/TEXT_ANIMATIONS.md is out of date: run the test with VEDIT_WRITE_DOCS=1", expected, file.readText())
        assertTrue(TextAnimPresets.ALL.all { it.description.isNotBlank() && !it.description.contains('\n') })
    }

    private fun generate(): String = buildString {
        appendLine("# Text animations (TXT-07, TXT-13)")
        appendLine()
        appendLine("The 236 presets of the text panel's Animations tab, in the panel's order, with what each one does: the basic")
        appendLine("set of TXT-07 first (148), then the effect-heavy set of TXT-13 (88: glitches, pixels, colour splits, rainbow")
        appendLine("tints, wavy distortion, neon and TV looks), from Glitch In, Glitch Out and Glitch on. In plays from the start of")
        appendLine("the text for its In length, Out ends at its end, Loop runs for the whole")
        appendLine("text at the chosen speed, and Captions spread the words over the whole text. All four can be combined; see")
        appendLine("docs/EDITOR.md, \"Text animations\". This file is generated from the presets' own descriptions and a test checks it.")
        for (tab in AnimTab.entries) {
            val list = TextAnimPresets.of(tab)
            appendLine()
            appendLine("## ${tab.label} (${list.size})")
            appendLine()
            list.forEachIndexed { i, p -> appendLine("${i + 1}. **${p.name}** (`${p.id}`, by ${p.unit.name.lowercase()}): ${p.description}") }
        }
    }
}
