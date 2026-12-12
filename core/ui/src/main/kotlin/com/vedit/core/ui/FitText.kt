package com.vedit.core.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * A short label in a fixed space (a ruler's name, a tab, a tile, a compact button). It follows the phone's
 * font size up to [fontSize] scaled, and only when a word would otherwise be broken in two or cut off, or the
 * text would need more than [maxLines] lines, it is set smaller, never below [minFontSize] (UI-09).
 *
 * It measures and draws the text itself, so it answers intrinsic size queries (inside a TabRow, for
 * example), and it reports its text and layout to accessibility services and tests like a [androidx.compose.material3.Text].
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
    val measurer = rememberTextMeasurer()
    val c = if (color == Color.Unspecified) LocalContentColor.current else color
    val base = LocalTextStyle.current.merge(
        TextStyle(color = c, fontSize = fontSize, fontWeight = fontWeight, lineHeight = lineHeight, textAlign = textAlign ?: TextAlign.Unspecified),
    )
    val last = remember { arrayOfNulls<TextLayoutResult>(1) }
    val policy = remember(text, base, maxLines, minFontSize, measurer) { FitPolicy(text, base, maxLines, minFontSize, measurer, last) }
    Layout(
        modifier = modifier
            .semantics {
                this.text = AnnotatedString(text)
                getTextLayoutResult { list -> last[0]?.let { list.add(it); true } ?: false }
            }
            .drawBehind { last[0]?.let { drawText(it) } },
        measurePolicy = policy,
    )
}

private class FitPolicy(
    private val text: String,
    private val base: TextStyle,
    private val maxLines: Int,
    private val minFontSize: TextUnit,
    private val measurer: TextMeasurer,
    private val last: Array<TextLayoutResult?>,
) : MeasurePolicy {
    private val wrap = maxLines > 1

    private fun style(scale: Float) = base.copy(
        fontSize = base.fontSize * scale,
        lineHeight = if (base.lineHeight.isSpecified) base.lineHeight * scale else base.lineHeight,
    )

    /** The largest size, stepping down 5% at a time, at which every word is whole and the lines are within [maxLines]. */
    private fun fit(maxWidth: Int): TextLayoutResult {
        var scale = 1f
        val floor = (minFontSize.value / base.fontSize.value).coerceAtMost(1f)
        while (true) {
            val r = measurer.measure(text, style(scale), maxLines = maxLines, softWrap = wrap, constraints = Constraints(maxWidth = maxWidth))
            if (maxWidth == Constraints.Infinity) return r
            val widest = if (wrap) r.multiParagraph.intrinsics.minIntrinsicWidth else r.multiParagraph.intrinsics.maxIntrinsicWidth
            if ((widest <= maxWidth && !r.multiParagraph.didExceedMaxLines) || scale - 0.05f < floor) return r
            scale -= 0.05f
        }
    }

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val r = fit(constraints.maxWidth)
        last[0] = r
        val w = constraints.constrainWidth(r.size.width)
        val h = constraints.constrainHeight(r.size.height)
        return layout(w, h) {}
    }

    private fun full() = measurer.measure(text, style(1f), maxLines = maxLines, softWrap = wrap)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = full().multiParagraph.intrinsics.maxIntrinsicWidth.toInt() + 1
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
        (if (wrap) full().multiParagraph.intrinsics.minIntrinsicWidth else full().multiParagraph.intrinsics.maxIntrinsicWidth).toInt() + 1
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = fit(width).size.height
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = fit(width).size.height
}
