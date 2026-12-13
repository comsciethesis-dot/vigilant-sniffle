package com.vedit.feature.editor.timeline

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.vedit.core.model.FrameMath
import com.vedit.core.model.MediaItem
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.transition.Transitions
import com.vedit.engine.media.timeline.FilmstripLayout
import com.vedit.engine.media.timeline.Waveform
import kotlin.math.roundToInt

data class TimelineColors(
    val background: Color,
    val rowEven: Color,
    val rowOdd: Color,
    val ruler: Color,
    val tick: Color,
    val text: Color,
    val video: Color,
    val image: Color,
    val audio: Color,
    val missing: Color,
    val wave: Color,
    val waveMuted: Color,
    val selection: Color,
    val linked: Color,
    val playhead: Color,
    val snap: Color,
    val marker: Color,
    val markerSelected: Color,
    val inOut: Color,
    val error: Color,
)

/** A strip ready to draw: its layout and the sprite as an [ImageBitmap]. */
class StripImage(val layout: FilmstripLayout, val image: ImageBitmap)

/** A rejected move shown where the owner tried to drop the clip. */
data class Ghost(val trackId: String, val startUs: Long, val endUs: Long)

/** Everything one frame of the timeline needs. Sizes are pixels. */
class TimelineScene(
    val timeline: Timeline,
    val fm: FrameMath,
    val axis: TimeAxis,
    val rows: TrackRows,
    val rulerHeight: Float,
    val scrollY: Float,
    val selection: Set<String>,
    val linked: Set<String>,
    val selectedMarkerId: String?,
    val media: Map<String, MediaItem>,
    val missing: Set<String>,
    val waveforms: Map<String, Waveform>,
    val strips: Map<String, StripImage>,
    val photos: Map<String, ImageBitmap>,
    val ghost: Ghost?,
    val snapUs: Long?,
    val colors: TimelineColors,
    val text: TextMeasurer,
    val dp: Float,
    /** The diamond to highlight: the selected keyframe, or the one being dragged (KF-06). */
    val keyframe: Pair<String, Long>? = null,
    /** A clip lifted for drag-and-drop: drawn under the finger; its would-be place is an outline. */
    val lifted: LiftedClip? = null,
    /** How far each row (by track id, pixels) and clip (by id, microseconds) is drawn from its place while sliding. */
    val rowShift: (String) -> Float = { 0f },
    val clipShiftUs: (String) -> Float = { 0f },
    /** Audio clips that are not heard (muted track, outside the solo, 0%, or a muted main track): grey waveforms (TL-05). */
    val silent: Set<String> = emptySet(),
)

/** The lifted clip, its track (for its look), and its top-left corner in track content coordinates. */
class LiftedClip(val clip: Clip, val track: Track, val left: Float, val top: Float)

/** Draws the timeline (TL-17): tracks and clips, then the ruler, markers, in/out and the playhead. */
fun DrawScope.drawTimeline(s: TimelineScene) {
    drawRect(s.colors.background)
    clipRect(top = s.rulerHeight) {
        translate(top = s.rulerHeight - s.scrollY) {
            s.rows.rows.forEachIndexed { i, row ->
                val top = row.top + s.rowShift(row.trackId)
                if (top + row.height < s.scrollY || top > s.scrollY + size.height) return@forEachIndexed
                drawRect(if (i % 2 == 0) s.colors.rowEven else s.colors.rowOdd, Offset(0f, top), Size(size.width, row.height))
                val track = s.timeline.track(row.trackId) ?: return@forEachIndexed
                for (clip in track.clips) {
                    val shift = s.clipShiftUs(clip.id) * (s.axis.pxPerSecond / 1_000_000.0).toFloat()
                    val l = s.axis.x(clip.startUs) + shift
                    val r = s.axis.x(clip.endUs) + shift
                    if (r < 0f || l > size.width) continue
                    if (clip.id == s.lifted?.clip?.id) {
                        drawDropSpot(s, l, r, top + 2 * s.dp, row.height - 4 * s.dp)
                    } else {
                        drawClip(s, track, clip, l, r, top + 2 * s.dp, row.height - 4 * s.dp)
                    }
                }
                // Transitions (FX-08): a white bow-tie over the cut, as wide as the transition.
                for (p in Transitions.placed(track)) {
                    val l = s.axis.x(p.startUs)
                    val r = s.axis.x(p.endUs)
                    if (r < 0f || l > size.width) continue
                    drawTransitionMark(s, l, r, top + 2 * s.dp, row.height - 4 * s.dp)
                }
                // A tappable button on every other cut between touching pictures (FX-08), as in CapCut.
                if (s.lifted == null) for (b in CutButtons.of(track, s.selection)) {
                    if (b.hasTransition) continue
                    val x = s.axis.x(b.cutUs)
                    if (x < -12 * s.dp || x > size.width + 12 * s.dp) continue
                    drawCutButton(s, x, top + row.height / 2)
                }
                if (track.locked) drawLocked(s, top, row.height)
            }
            s.ghost?.let { g ->
                s.rows.row(g.trackId)?.let { row ->
                    val l = s.axis.x(g.startUs)
                    drawRoundRect(s.colors.error, Offset(l, row.top + 2 * s.dp), Size(s.axis.x(g.endUs) - l, row.height - 4 * s.dp),
                        CornerRadius(4 * s.dp), style = Stroke(2 * s.dp))
                }
            }
            s.lifted?.let { drawLifted(s, it) }
        }
    }
    drawRuler(s)
    s.snapUs?.let { t ->
        val x = s.axis.x(t)
        drawLine(s.colors.snap, Offset(x, 0f), Offset(x, size.height), 1.5f * s.dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * s.dp, 4 * s.dp)))
    }
    val px = s.axis.centerX
    drawLine(s.colors.playhead, Offset(px, 0f), Offset(px, size.height), 2 * s.dp)
    val head = Path().apply {
        moveTo(px - 6 * s.dp, 0f); lineTo(px + 6 * s.dp, 0f); lineTo(px, 8 * s.dp); close()
    }
    drawPath(head, s.colors.playhead)
}

private fun DrawScope.drawClip(s: TimelineScene, track: Track, clip: Clip, l: Float, r: Float, top: Float, h: Float) {
    val item = s.media[clip.mediaId]
    val missing = !clip.isText && !clip.isEffect && !clip.isColor && (clip.mediaId in s.missing || item == null)
    val base = when {
        missing -> s.colors.missing
        clip.isEffect -> EFFECT_CLIP
        // A colour clip (PRJ-23) is a bar of its own colour.
        clip.isColor -> Color(clip.color ?: 0xFF000000.toInt())
        clip.kind == ClipKind.TEXT -> TEXT_CLIP
        clip.kind == ClipKind.SUBTITLE -> SUBTITLE_CLIP
        clip.kind == ClipKind.VIDEO -> s.colors.video
        clip.kind == ClipKind.IMAGE -> s.colors.image
        else -> s.colors.audio
    }
    val alpha = if (track.hidden) 0.35f else 1f
    val radius = CornerRadius(4 * s.dp)
    drawRoundRect(base, Offset(l, top), Size(r - l, h), radius, alpha = alpha)
    val visL = maxOf(l, 0f)
    val visR = minOf(r, size.width)
    clipRect(visL, top, visR, top + h) {
        if (!missing) when (clip.kind) {
            ClipKind.VIDEO -> s.strips[clip.mediaId]?.let { drawStrip(s, clip, it, visL, visR, top, h, alpha) }
            ClipKind.IMAGE -> s.photos[clip.mediaId]?.let { drawPhoto(it, visL, visR, l, top, h, alpha) }
            ClipKind.AUDIO -> s.waveforms[clip.mediaId]?.let { drawWave(s, clip, it, visL, visR, top, h, if (clip.id in s.silent) s.colors.waveMuted else s.colors.wave) }
            ClipKind.TEXT, ClipKind.SUBTITLE, ClipKind.EFFECT, ClipKind.COLOR -> Unit
        }
        if (clip.kind == ClipKind.AUDIO) {
            drawFades(s, clip, l, r, top, h)
            if (clip.keyframes.isNotEmpty()) drawVolumeLine(s, clip, visL, visR, top, h)
        }
        // Text clips and cues show their words (first line), like CapCut.
        val name = when {
            clip.isText -> clip.text.orEmpty().replace('\n', ' ')
            // Effect clips are purple bars with the effect's name (FX-01).
            clip.isEffect -> effectLabel(clip)
            clip.isColor -> "Colour ${com.vedit.core.model.CanvasColor.toHex(clip.color ?: 0)}"
            else -> item?.displayName ?: "Unknown media"
        }
        val label = if (missing) "Offline: $name" else name
        val maxW = (visR - visL - 8 * s.dp).roundToInt()
        if (maxW > 12 * s.dp) {
            val layout = s.text.measure(label, TextStyle(color = s.colors.text, fontSize = 11.sp), overflow = TextOverflow.Ellipsis,
                maxLines = 1, constraints = Constraints(maxWidth = maxW))
            drawRect(Color.Black.copy(alpha = 0.45f), Offset(visL + 2 * s.dp, top + 2 * s.dp), Size(layout.size.width + 4f * s.dp, layout.size.height.toFloat()))
            drawText(layout, topLeft = Offset(visL + 4 * s.dp, top + 2 * s.dp))
        }
    }
    when (clip.id) {
        in s.selection -> {
            drawRoundRect(s.colors.selection, Offset(l, top), Size(r - l, h), radius, style = Stroke(2 * s.dp))
            val hw = minOf(10 * s.dp, (r - l) / 3f)
            drawRoundRect(s.colors.selection, Offset(l, top), Size(hw, h), radius)
            drawRoundRect(s.colors.selection, Offset(r - hw, top), Size(hw, h), radius)
            drawLine(base, Offset(l + hw / 2, top + h * 0.3f), Offset(l + hw / 2, top + h * 0.7f), 1.5f * s.dp)
            drawLine(base, Offset(r - hw / 2, top + h * 0.3f), Offset(r - hw / 2, top + h * 0.7f), 1.5f * s.dp)
        }
        in s.linked -> drawRoundRect(s.colors.linked, Offset(l, top), Size(r - l, h), radius,
            style = Stroke(1.5f * s.dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * s.dp, 4 * s.dp))))
    }
    if (clip.keyframes.isNotEmpty()) drawDiamonds(s, clip, l, r, top, h)
}

/** The transition button on a cut without a transition: a small white square with a dark bar, centred on the cut. */
private fun DrawScope.drawCutButton(s: TimelineScene, x: Float, cy: Float) {
    val half = 9 * s.dp
    drawRoundRect(Color.White, Offset(x - half, cy - half), Size(2 * half, 2 * half), CornerRadius(3 * s.dp))
    drawRoundRect(Color.Black.copy(alpha = 0.55f), Offset(x - half, cy - half), Size(2 * half, 2 * half), CornerRadius(3 * s.dp), style = Stroke(1 * s.dp))
    drawLine(Color(0xFF303030), Offset(x, cy - half * 0.55f), Offset(x, cy + half * 0.55f), 2 * s.dp)
}

/** FX-08: a transition's span, lightly shaded, with a white bow-tie on the cut. */
private fun DrawScope.drawTransitionMark(s: TimelineScene, l: Float, r: Float, top: Float, h: Float) {
    val mid = top + h / 2
    val half = minOf(h / 4, maxOf((r - l) / 2, 6 * s.dp))
    val cx = (l + r) / 2
    drawRect(Color.White.copy(alpha = 0.18f), Offset(l, top), Size(r - l, h))
    val bow = Path().apply {
        moveTo(cx - half, mid - half); lineTo(cx + half, mid + half); lineTo(cx + half, mid - half); lineTo(cx - half, mid + half); close()
    }
    drawPath(bow, Color.White)
}

/** KF-06: a diamond per keyframe along the clip's lower edge; the selected or dragged one is larger and white. */
private fun DrawScope.drawDiamonds(s: TimelineScene, clip: Clip, l: Float, r: Float, top: Float, h: Float) {
    val y = top + h - 7 * s.dp
    for (k in clip.keyframes) {
        val x = l + s.axis.widthOf(k.offsetUs)
        if (x < l - 1 || x > r + 1 || x < -8 * s.dp || x > size.width + 8 * s.dp) continue
        val on = s.keyframe == (clip.id to k.offsetUs)
        val d = (if (on) 6.5f else 4.5f) * s.dp
        val diamond = Path().apply { moveTo(x, y - d); lineTo(x + d, y); lineTo(x, y + d); lineTo(x - d, y); close() }
        drawPath(diamond, if (on) Color.White else KEYFRAME)
        drawPath(diamond, Color.Black.copy(alpha = 0.6f), style = Stroke(1 * s.dp))
    }
}

/** Where the lifted clip would land: an outline in its place. */
private fun DrawScope.drawDropSpot(s: TimelineScene, l: Float, r: Float, top: Float, h: Float) {
    drawRoundRect(s.colors.selection.copy(alpha = 0.15f), Offset(l, top), Size(r - l, h), CornerRadius(4 * s.dp))
    drawRoundRect(s.colors.selection, Offset(l, top), Size(r - l, h), CornerRadius(4 * s.dp),
        style = Stroke(1.5f * s.dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * s.dp, 4 * s.dp))))
}

/** The lifted clip: slightly larger, with a shadow, under the finger. */
private fun DrawScope.drawLifted(s: TimelineScene, lift: LiftedClip) {
    val w = s.axis.widthOf(lift.clip.durationUs)
    val h = s.rows.row(lift.track.id)?.height?.minus(4 * s.dp) ?: return
    val l = lift.left
    val top = lift.top + 2 * s.dp
    withTransform({ scale(LIFT_SCALE, LIFT_SCALE, Offset(l + w / 2, top + h / 2)) }) {
        for (i in 3 downTo 1) {
            val spread = i * 2f * s.dp
            drawRoundRect(Color.Black.copy(alpha = 0.12f), Offset(l - spread / 2, top + 3 * s.dp - spread / 2), Size(w + spread, h + spread), CornerRadius(6 * s.dp + spread))
        }
        drawClip(s.copyWithSelection(lift.clip.id), lift.track, lift.clip, l, l + w, top, h)
    }
}

private fun TimelineScene.copyWithSelection(id: String) = TimelineScene(
    timeline, fm, axis, rows, rulerHeight, scrollY, setOf(id), emptySet(), selectedMarkerId, media, missing, waveforms, strips, photos,
    null, null, colors, text, dp, keyframe, null, silent = silent,
)

private const val LIFT_SCALE = 1.06f
private val KEYFRAME = Color(0xFFFFC107)

private val TEXT_CLIP = Color(0xFFB8860B)
private val SUBTITLE_CLIP = Color(0xFF00838F)
/** Effect clips (FX-01): purple, CapCut-style. */
internal val EFFECT_CLIP = Color(0xFF7E57C2)

/** An effect clip's label: its effect's name, or why it draws nothing. */
internal fun effectLabel(clip: Clip): String {
    val fx = clip.videoEffect ?: return "Effect"
    return fx.def?.name ?: "Unknown effect (off)"
}

/** TL-24: tiles of the video's strip, each showing the source time at its left edge. */
private fun DrawScope.drawStrip(s: TimelineScene, clip: Clip, strip: StripImage, visL: Float, visR: Float, top: Float, h: Float, alpha: Float) {
    val layout = strip.layout
    val slotW = h * layout.tileWidth / layout.tileHeight
    if (slotW < 2f) return
    val clipL = s.axis.x(clip.startUs)
    var x = clipL + ((visL - clipL) / slotW).toInt() * slotW
    while (x < visR) {
        val tile = layout.tileAt(clip.sourceTimeAt(s.axis.time(x)))
        drawImage(
            strip.image,
            srcOffset = IntOffset(layout.tileLeft(tile), layout.tileTop(tile)),
            srcSize = IntSize(layout.tileWidth, layout.tileHeight),
            dstOffset = IntOffset(x.roundToInt(), top.roundToInt()),
            dstSize = IntSize(slotW.roundToInt().coerceAtLeast(1), h.roundToInt()),
            alpha = alpha,
        )
        x += slotW
    }
}

private fun DrawScope.drawPhoto(image: ImageBitmap, visL: Float, visR: Float, clipL: Float, top: Float, h: Float, alpha: Float) {
    if (image.width <= 0 || image.height <= 0) return
    val slotW = (h * image.width / image.height).coerceAtLeast(8f)
    var x = clipL + ((visL - clipL) / slotW).toInt() * slotW
    while (x < visR) {
        drawImage(image, IntOffset.Zero, IntSize(image.width, image.height), IntOffset(x.roundToInt(), top.roundToInt()),
            IntSize(slotW.roundToInt(), h.roundToInt()), alpha = alpha)
        x += slotW
    }
}

private fun DrawScope.drawLocked(s: TimelineScene, top: Float, h: Float) {
    clipRect(0f, top, size.width, top + h) {
        var x = -h
        while (x < size.width) {
            drawLine(Color.White.copy(alpha = 0.08f), Offset(x, top + h), Offset(x + h, top), 2 * s.dp)
            x += 14 * s.dp
        }
    }
}

private fun DrawScope.drawRuler(s: TimelineScene) {
    val h = s.rulerHeight
    drawRect(s.colors.ruler, size = Size(size.width, h))
    val t = s.timeline
    if (t.inUs != null || t.outUs != null) {
        val l = s.axis.x(t.inUs ?: 0L)
        val r = s.axis.x(t.outUs ?: t.durationUs)
        drawRect(s.colors.inOut.copy(alpha = 0.35f), Offset(l, 0f), Size(r - l, h))
        t.inUs?.let { drawLine(s.colors.inOut, Offset(l, 0f), Offset(l, size.height), 1.5f * s.dp) }
        t.outUs?.let { drawLine(s.colors.inOut, Offset(r, 0f), Offset(r, size.height), 1.5f * s.dp) }
    }
    val scale = RulerScale.choose(s.fm, s.axis.pxPerSecond, 72 * s.dp)
    val range = s.axis.visible(size.width)
    val style = TextStyle(color = s.colors.tick, fontSize = 10.sp)
    for (tick in scale.ticks(s.fm, range.first, range.last)) {
        val x = s.axis.x(tick)
        drawLine(s.colors.tick, Offset(x, h * 0.55f), Offset(x, h), 1f * s.dp)
        drawText(s.text, scale.label(s.fm, tick), Offset(x + 3 * s.dp, 1 * s.dp), style)
    }
    for (m in t.markers) {
        val x = s.axis.x(m.timeUs)
        if (x < -40 * s.dp || x > size.width + 40 * s.dp) continue
        val color = if (m.id == s.selectedMarkerId) s.colors.markerSelected else s.colors.marker
        val flag = Path().apply {
            moveTo(x, h); lineTo(x - 6 * s.dp, h - 10 * s.dp); lineTo(x + 6 * s.dp, h - 10 * s.dp); close()
        }
        drawPath(flag, color)
        if (m.label.isNotBlank()) {
            val layout = s.text.measure(m.label, TextStyle(color = color, fontSize = 10.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = (120 * s.dp).roundToInt()))
            drawText(layout, topLeft = Offset(x + 7 * s.dp, h - 10 * s.dp - layout.size.height / 2f))
        }
    }
    drawLine(s.colors.tick.copy(alpha = 0.4f), Offset(0f, h), Offset(size.width, h), 1f)
}
