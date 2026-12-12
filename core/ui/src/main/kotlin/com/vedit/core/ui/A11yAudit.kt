package com.vedit.core.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density

/**
 * The accessibility rules of UI-09, checked on a screen's merged semantics tree (CLAUDE.md "UI": content
 * descriptions on icons, touch targets of at least 48 dp; and text that still fits when the phone's font
 * size is raised). Robolectric tests in every feature module run it on their screens at 100% and 200%
 * font size; it has no Android test dependency, so it lives here once instead of in each test folder.
 *
 * - Everything that can be tapped or long-pressed has a name TalkBack can read: its own text or
 *   content description, or one merged in from its children.
 * - Everything that can be tapped is at least [MIN_TOUCH_DP] in both directions. The size is the
 *   node's whole layout, so Material's minimum interactive size counts, as it does for touches.
 * - No text is cut off without an ellipsis: a word wider than its box, or text with more lines than
 *   it may show, must at least show that it was shortened. Text that wraps onto more lines is fine.
 */
object A11yAudit {
    const val MIN_TOUCH_DP = 48f

    /** One broken rule, with what a reader needs to find the node. */
    data class Problem(val rule: String, val node: String) {
        override fun toString() = "$rule: $node"
    }

    /**
     * Every problem under [root]. Nodes for which [exempt] is true are skipped with their children
     * (for example a canvas that draws its own items); nodes with no size (off screen, not placed) too.
     */
    fun problems(root: SemanticsNode, density: Density, exempt: (SemanticsNode) -> Boolean = { false }): List<Problem> {
        val out = mutableListOf<Problem>()
        walk(root, density, exempt, out)
        return out
    }

    private fun walk(node: SemanticsNode, density: Density, exempt: (SemanticsNode) -> Boolean, out: MutableList<Problem>) {
        if (exempt(node)) return
        val c = node.config
        if (c.contains(SemanticsProperties.HideFromAccessibility)) return
        val placed = node.size.width > 0 && node.size.height > 0
        if (placed) {
            val tappable = c.contains(SemanticsActions.OnClick) || c.contains(SemanticsActions.OnLongClick)
            if (tappable && !hasName(node)) out += Problem("no name for TalkBack", describe(node, density))
            if (tappable) {
                val w = maxOf(node.size.width, node.layoutInfo.width) / density.density
                val h = maxOf(node.size.height, node.layoutInfo.height) / density.density
                if (w < MIN_TOUCH_DP - 0.5f || h < MIN_TOUCH_DP - 0.5f) {
                    out += Problem("touch target ${"%.0f".format(w)}×${"%.0f".format(h)} dp", describe(node, density))
                }
            }
            if (c.contains(SemanticsProperties.Text)) cutOff(node, density)?.let { out += Problem("text cut off without an ellipsis", "$it in ${describe(node, density)}") }
        }
        node.children.forEach { walk(it, density, exempt, out) }
    }

    private fun hasName(node: SemanticsNode): Boolean {
        val c = node.config
        val text = c.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.isNotBlank() }
        val description = c.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.isNotBlank() }
        val editable = c.contains(SemanticsProperties.EditableText)
        return text || description || editable
    }

    /** The text that overflows its box with plain clipping, with by how much, or null. */
    private fun cutOff(node: SemanticsNode, density: Density): String? {
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult) ?: return null
        val results = mutableListOf<TextLayoutResult>()
        runCatching { action.action?.invoke(results) }
        // Only width and line count: a word wider than its box (by more than rounding), or more lines than
        // allowed. Overflowing the height alone is not used: line heights round differently from the box
        // on some renderers, and it reported every label on Robolectric.
        val d = density.density
        fun needs(r: TextLayoutResult): Float =
            if (r.layoutInput.softWrap) r.multiParagraph.intrinsics.minIntrinsicWidth else r.multiParagraph.intrinsics.maxIntrinsicWidth
        val r = results.firstOrNull { r ->
            r.layoutInput.overflow == TextOverflow.Clip && (needs(r) - r.size.width > d * 0.5f || r.multiParagraph.didExceedMaxLines)
        } ?: return null
        return "\"${r.layoutInput.text.text}\" (needs ${"%.1f".format(needs(r) / d)} dp, has ${"%.1f".format(r.size.width / d)} dp, " +
            "${r.lineCount} lines, at most ${r.layoutInput.maxLines})"
    }

    private fun describe(node: SemanticsNode, density: Density): String {
        val c = node.config
        val name = c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
            ?: c.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
            ?: c.getOrNull(SemanticsProperties.TestTag)
            ?: c.getOrNull(SemanticsActions.OnClick)?.label
            ?: ancestorName(node)
        val b = node.boundsInRoot
        return "'$name' (role ${c.getOrNull(SemanticsProperties.Role) ?: "none"}) at " +
            "${(b.left / density.density).toInt()},${(b.top / density.density).toInt()} dp"
    }

    private fun ancestorName(node: SemanticsNode): String {
        var p = node.parent
        while (p != null) {
            val c = p.config
            c.getOrNull(SemanticsProperties.TestTag)?.let { return "inside tag $it" }
            c.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()?.let { return "inside $it" }
            p = p.parent
        }
        return "unnamed"
    }
}
