package com.vedit.feature.editor

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.ui.VeditTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Diagnostic (temporary): the same dialog as `TextInputDialog`, with every measure of its text slot, text field and
 * label recorded, opened with the long Part A Volume label and with a short one. A measure loop fails the test with
 * the last measures; either way the history is printed.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class DialogMeasureProbeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val log = ArrayList<String>()
    private var count = 0

    private fun Modifier.probe(name: String) = layout { m, c ->
        count++
        val p = m.measure(c)
        if (log.size < 400) log += "#$count $name in=[${c.minWidth}..${c.maxWidth} x ${c.minHeight}..${c.maxHeight}] out=${p.width}x${p.height}"
        if (count > 3000) error("measure loop: ${log.takeLast(40).joinToString("\n")}")
        layout(p.width, p.height) { p.place(0, 0) }
    }

    private fun run(label: String) {
        log.clear(); count = 0
        var open by mutableStateOf(false)
        compose.setContent {
            VeditTheme {
                if (open) {
                    var value by remember { mutableStateOf("100") }
                    AlertDialog(
                        onDismissRequest = { open = false },
                        title = { Text("Volume") },
                        text = {
                            OutlinedTextField(
                                value = value, onValueChange = { value = it.take(100) },
                                label = { Text(label, Modifier.probe("label")) },
                                singleLine = true, isError = false, supportingText = { },
                                modifier = Modifier.fillMaxWidth().probe("field"),
                            )
                        },
                        confirmButton = { Button(onClick = { open = false }) { Text("Set") } },
                        dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
                    )
                }
            }
        }
        compose.waitForIdle()
        for (round in 1..5) {
            open = true
            compose.waitForIdle()
            compose.onNode(hasSetTextAction()).performTextReplacement("$round")
            compose.waitForIdle()
            open = false
            compose.waitForIdle()
            println("PROBE label=\"$label\" round $round: $count measures")
        }
        println("PROBE history for \"$label\":\n${log.joinToString("\n")}")
    }

    @Test fun longLabel() = run("Percent: 0 is silent, 100 as recorded, up to 1000")

    @Test fun shortLabel() = run("Percent, 0 to 1000")
}
