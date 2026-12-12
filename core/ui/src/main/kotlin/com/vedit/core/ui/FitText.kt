package com.vedit.core.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * A short label in a fixed space (a ruler's name, a tab, a tile, a compact button). It follows the phone's
 * font size up to [fontSize] scaled, and only when a word would otherwise be broken in two or cut off, or the
 * text would need more than [maxLines] lines, it is set smaller, never below [minFontSize] (UI-09). Text that
 * fits is drawn exactly as a plain [Text] would draw it.
 */
@Composable
fun FitText(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit,
    color: Color = Color.Unspecified,
    maxLines: Int = 1,
    textAlign: TextAlign? = null,
    fontWeight: FontWeight? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    minFontSize: TextUnit = 7.sp,
) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val base = LocalTextStyle.current.copy(fontWeight = fontWeight, textAlign = textAlign ?: LocalTextStyle.current.textAlign)
        val maxWidth = constraints.maxWidth
        val scale = remember(text, fontSize, lineHeight, maxLines, maxWidth, density, base) {
            if (maxWidth == Constraints.Infinity) return@remember 1f
            val wrap = maxLines > 1
            var s = 1f
            while (fontSize.value * s > minFontSize.value) {
                val style = base.copy(fontSize = fontSize * s, lineHeight = if (lineHeight.isSpecified) lineHeight * s else base.lineHeight)
                val r = measurer.measure(text, style, maxLines = maxLines, softWrap = wrap, constraints = Constraints(maxWidth = maxWidth))
                val widest = if (wrap) r.multiParagraph.intrinsics.minIntrinsicWidth else r.multiParagraph.intrinsics.maxIntrinsicWidth
                if (widest <= maxWidth + 0.5f && !r.multiParagraph.didExceedMaxLines) break
                s -= 0.05f
            }
            s.coerceAtLeast(minFontSize.value / fontSize.value)
        }
        Text(
            text, color = color, fontSize = fontSize * scale, lineHeight = if (lineHeight.isSpecified) lineHeight * scale else TextUnit.Unspecified,
            maxLines = maxLines, softWrap = maxLines > 1, textAlign = textAlign, fontWeight = fontWeight,
        )
    }
}
