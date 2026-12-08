package com.vedit.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vedit.core.model.text.anim.AnimTab
import com.vedit.core.model.text.anim.TextAnimPresets
import com.vedit.core.model.text.anim.TextAnimation
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

const val ANIM_DURATION_BAR = "In and Out length"
const val ANIM_SPEED = "Loop speed"

/** Teal for the In part of the duration bar and red for the Out part (CapCut-style). */
internal val IN_TEAL = Color(0xFF1DE9B6)
internal val OUT_RED = Color(0xFFFF5252)

/** The bottom of the Animations tab: the highlight colour on Captions, then the duration bar or the speed slider. */
@Composable
internal fun AnimationBottomBar(vm: EditorViewModel, tab: AnimTab?, anim: TextAnimation) {
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        if (tab == AnimTab.CAPTIONS && TextAnimPresets.byId(anim.captionId)?.usesHighlight == true) HighlightColours(vm, anim.highlightColor)
        if (tab == AnimTab.LOOP) {
            if (anim.loopId != null) SpeedSlider(vm, anim.loopSpeed)
            else BarHint("Choose a Loop animation to set its speed.")
        } else if (anim.inId != null || anim.outId != null) {
            DurationBar(vm, anim, vm.animations.clipUs())
        } else {
            BarHint("Choose an In or Out animation to set its length.")
        }
    }
}

@Composable
private fun BarHint(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Seconds with one decimal ("0.5s"). */
internal fun seconds(us: Long): String = String.format(Locale.ROOT, "%.1fs", us / 1_000_000.0)

/**
 * The duration bar: the whole text's length; a teal part from the left is the In and a red part from the
 * right is the Out, each dragged from its inner end. The value shows while dragging; letting go records
 * both as one undo step. In plus Out can't exceed the text, and each is at least 0.1 s.
 */
@Composable
private fun DurationBar(vm: EditorViewModel, anim: TextAnimation, clipUs: Long) {
    if (clipUs <= 0) return
    var inUs by remember { mutableStateOf(anim.inUs) }
    var outUs by remember { mutableStateOf(anim.outUs) }
    var dragging by remember { mutableStateOf<AnimTab?>(null) }
    LaunchedEffect(anim, clipUs) {
        if (dragging == null) { val (i, o) = anim.effectiveDurations(clipUs); inUs = if (anim.inId != null) i else anim.inUs; outUs = if (anim.outId != null) o else anim.outUs }
    }
    val hasIn = anim.inId != null
    val hasOut = anim.outId != null
    fun usAt(x: Float, width: Float) = (x / width * clipUs).roundToLong().coerceIn(0L, clipUs)
    fun clampIn(us: Long) = us.coerceIn(TextAnimation.MIN_US, (clipUs - if (hasOut) outUs else 0L).coerceAtLeast(TextAnimation.MIN_US))
    fun clampOut(us: Long) = us.coerceIn(TextAnimation.MIN_US, (clipUs - if (hasIn) inUs else 0L).coerceAtLeast(TextAnimation.MIN_US))
    val label = listOfNotNull("In ${seconds(inUs)}".takeIf { hasIn }, "Out ${seconds(outUs)}".takeIf { hasOut }).joinToString(" · ")
    val step = 100_000L
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(18.dp)) {
            val d = dragging
            Text(
                when (d) { AnimTab.IN -> "In ${seconds(inUs)}"; AnimTab.OUT -> "Out ${seconds(outUs)}"; else -> "" },
                Modifier.weight(1f), fontSize = 12.sp, color = if (d == AnimTab.OUT) OUT_RED else IN_TEAL,
            )
            Text(seconds(clipUs), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(
            Modifier.fillMaxWidth().height(TOUCH)
                .pointerInput(clipUs, hasIn, hasOut) {
                    detectHorizontalDragGestures(
                        onDragStart = { o ->
                            val w = size.width.toFloat()
                            val inX = inUs.toFloat() / clipUs * w
                            val outX = (clipUs - outUs).toFloat() / clipUs * w
                            dragging = when {
                                hasIn && hasOut -> if (abs(o.x - inX) <= abs(o.x - outX)) AnimTab.IN else AnimTab.OUT
                                hasIn -> AnimTab.IN
                                else -> AnimTab.OUT
                            }
                        },
                        onDragEnd = { dragging = null; vm.animations.setDurations(inUs, outUs) },
                        onDragCancel = { dragging = null; vm.animations.setDurations(inUs, outUs) },
                    ) { change, _ ->
                        val us = usAt(change.position.x, size.width.toFloat())
                        when (dragging) {
                            AnimTab.IN -> inUs = clampIn(us)
                            AnimTab.OUT -> outUs = clampOut(clipUs - us)
                            else -> Unit
                        }
                    }
                }
                .semantics {
                    contentDescription = ANIM_DURATION_BAR
                    stateDescription = label
                    customActions = listOfNotNull(
                        CustomAccessibilityAction("Longer In") { vm.animations.setDurations(clampIn(inUs + step), outUs); true }.takeIf { hasIn },
                        CustomAccessibilityAction("Shorter In") { vm.animations.setDurations(clampIn(inUs - step), outUs); true }.takeIf { hasIn },
                        CustomAccessibilityAction("Longer Out") { vm.animations.setDurations(inUs, clampOut(outUs + step)); true }.takeIf { hasOut },
                        CustomAccessibilityAction("Shorter Out") { vm.animations.setDurations(inUs, clampOut(outUs - step)); true }.takeIf { hasOut },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            val track = MaterialTheme.colorScheme.surfaceContainerHighest
            Canvas(Modifier.fillMaxWidth().height(20.dp)) {
                val w = size.width
                val h = size.height
                val r = CornerRadius(h / 2, h / 2)
                drawRoundRect(track, cornerRadius = r)
                if (hasIn) {
                    val x = inUs.toFloat() / clipUs * w
                    drawRoundRect(IN_TEAL, size = Size(x, h), cornerRadius = r)
                    drawCircle(Color.White, h * 0.6f, Offset(x, h / 2))
                }
                if (hasOut) {
                    val x = (clipUs - outUs).toFloat() / clipUs * w
                    drawRoundRect(OUT_RED, topLeft = Offset(x, 0f), size = Size(w - x, h), cornerRadius = r)
                    drawCircle(Color.White, h * 0.6f, Offset(x, h / 2))
                }
            }
        }
    }
}

/** Loop speed, Slow (0.5×) to Fast (2×); one undo step when let go. */
@Composable
private fun SpeedSlider(vm: EditorViewModel, speed: Double) {
    var current by remember { mutableFloatStateOf(speed.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(speed) { if (!dragging) current = speed.toFloat() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text("Slow", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(String.format(Locale.ROOT, "%.1f×", current), Modifier.weight(1f), fontSize = 12.sp, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text("Fast", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = current, valueRange = TextAnimation.MIN_SPEED.toFloat()..TextAnimation.MAX_SPEED.toFloat(),
            onValueChange = { dragging = true; current = it },
            onValueChangeFinished = { dragging = false; vm.animations.setSpeed(current.toDouble()) },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = ANIM_SPEED },
        )
    }
}

/** The colour of Highlight Box, Simple Karaoke and Word Highlight. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HighlightColours(vm: EditorViewModel, current: Long) {
    Column(Modifier.fillMaxWidth()) {
        Text("Highlight colour", Modifier.padding(horizontal = 16.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            for ((name, argb) in TEXT_COLOURS) {
                ColourDot("Highlight $name", Color(argb.toInt()), (current and 0xFFFFFF) == (argb and 0xFFFFFF)) { vm.animations.setHighlight(argb) }
            }
        }
    }
}
