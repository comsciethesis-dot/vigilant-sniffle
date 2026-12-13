package com.vedit.feature.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vedit.core.model.CanvasColor

/**
 * The canvas colour (PRJ-22): the swatch library, then the colour as hex and as red, green and blue (0 to 255).
 * A field changes the colour as soon as it holds a whole value (six hex digits, or a number up to 255); until then
 * it shows what is typed and the colour stays as it was.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CanvasColourPicker(color: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        FlowRow(Modifier.fillMaxWidth()) {
            for (sw in CanvasColor.SWATCHES) {
                val selected = (sw.argb and 0xFFFFFF) == (color and 0xFFFFFF)
                Box(
                    Modifier.size(48.dp).clickable(onClickLabel = "Colour clip ${sw.name}") { onChange(sw.argb) }
                        .semantics { contentDescription = "Colour clip ${sw.name}"; if (selected) stateDescription = "selected" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(Color(sw.argb))
                            .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Color(CanvasColor.opaque(color))).border(1.dp, Color.Gray, CircleShape))
            HexField(color, onChange, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChannelField("R", "Red", CanvasColor.red(color), { CanvasColor.rgb(it, CanvasColor.green(color), CanvasColor.blue(color)) }, onChange, Modifier.weight(1f))
            ChannelField("G", "Green", CanvasColor.green(color), { CanvasColor.rgb(CanvasColor.red(color), it, CanvasColor.blue(color)) }, onChange, Modifier.weight(1f))
            ChannelField("B", "Blue", CanvasColor.blue(color), { CanvasColor.rgb(CanvasColor.red(color), CanvasColor.green(color), it) }, onChange, Modifier.weight(1f))
        }
    }
}

@Composable
private fun HexField(color: Int, onChange: (Int) -> Unit, modifier: Modifier) {
    var text by remember(color) { mutableStateOf(CanvasColor.toHex(color)) }
    val digits = text.trim().removePrefix("#")
    val bad = digits.length == 6 && CanvasColor.parseHex(digits) == null || digits.length > 6
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t
            val d = t.trim().removePrefix("#")
            if (d.length == 6) CanvasColor.parseHex(d)?.let(onChange)
        },
        label = { Text("Hex") },
        placeholder = { Text("#RRGGBB") },
        singleLine = true,
        isError = bad,
        supportingText = if (bad) ({ Text("Six digits 0–9 or A–F") }) else null,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
        modifier = modifier.semantics { contentDescription = "Colour clip hex colour" },
    )
}

@Composable
private fun ChannelField(label: String, name: String, value: Int, with: (Int) -> Int, onChange: (Int) -> Unit, modifier: Modifier) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    val n = text.trim().toIntOrNull()
    val bad = text.isNotBlank() && (n == null || n !in 0..255)
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t.filter { it.isDigit() }.take(3)
            text.toIntOrNull()?.takeIf { it in 0..255 }?.let { onChange(with(it)) }
        },
        label = { Text(label) },
        singleLine = true,
        isError = bad,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        modifier = modifier.semantics { contentDescription = "Colour clip $name, 0 to 255" },
    )
}
