package com.vedit.feature.editor

import com.vedit.core.ui.FitText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.audio.AudioGain
import com.vedit.core.ui.TextInputDialog
import kotlin.math.roundToLong

const val VOLUME_PANEL_TAG = "volume-panel"
const val FADE_PANEL_TAG = "fade-panel"
const val RULER_VOLUME = "Volume"
const val RULER_FADE_IN = "Fade in"
const val RULER_FADE_OUT = "Fade out"
const val VOLUME_DONE = "Close Volume"
const val FADE_DONE = "Close Fade"

/** Volume in percent: 0% is silence, 100% as recorded, up to 1000%. */
val VOLUME_SCALE = RulerScale(step = 5.0, majorEvery = 10, spacing = 6.dp, default = 100.0, range = 0.0..AudioGain.MAX_VOLUME * 100, quantum = 1.0)

/** Fade length in seconds, from none up to half the clip ([max]). */
fun fadeScale(max: Double) = RulerScale(step = 0.1, majorEvery = 10, spacing = 10.dp, default = 0.0, range = 0.0..max, quantum = 0.1)

/**
 * Volume (AUD-03, KF-04), in place of the toolbar like Transform › Advanced: one tick ruler from 0% to 1000%
 * (100% marked), the value on the right (tap to type), Reset and a check mark. A drag is one undo step when the
 * finger lifts. When the sound has volume keyframes, every input goes into the keyframe at the playhead; the
 * diamond in the control row adds or removes one there.
 */
@Composable
internal fun VolumePanel(vm: EditorViewModel) {
    val a = vm.audio
    // Subscribed so the value follows a drag, undo, a typed value and the playhead (keyframes).
    val live by a.liveVolume.collectAsStateWithLifecycle()
    // Read (not only collected) so this panel recomposes after every edit, undo and selection change.
    val followManifest = vm.session?.manifest?.collectAsStateWithLifecycle()?.value
    val followView = vm.view.collectAsStateWithLifecycle().value
    val percent = (live ?: a.volumeShown()) * 100
    var typing by remember { mutableStateOf(false) }
    BackHandler { a.close() }
    Column(Modifier.testTag(VOLUME_PANEL_TAG).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().height(RULER_HEIGHT * 2), verticalArrangement = Arrangement.Center) {
            TickRuler(RULER_VOLUME, percent, "${percent.roundToLong()}%", VOLUME_SCALE,
                onDrag = { a.previewVolume(it / 100) }, onRelease = a::commitVolume, onType = { typing = true })
        }
        HorizontalDivider()
        PanelFooter("Volume", VOLUME_DONE, onReset = a::resetVolume, onDone = a::close)
    }
    if (typing) TextInputDialog(
        title = RULER_VOLUME, label = "Percent, 0 to 1000", initial = "${percent.roundToLong()}", confirmLabel = "Set",
        onConfirm = { text -> typing = false; parsePercent(text)?.let { a.setVolume(it / 100) } },
        onDismiss = { typing = false },
        validate = { text ->
            val n = parsePercent(text)
            when {
                n == null -> "Enter a number"
                n !in VOLUME_SCALE.range!! -> "Between 0 and 1000"
                else -> null
            }
        },
    )
}

/**
 * Fade (AUD-03), in place of the toolbar: Fade in and Fade out rulers in seconds, each up to half the clip,
 * with Reset (no fades) and a check mark. The timeline shows them as corner ramps.
 */
@Composable
internal fun FadePanel(vm: EditorViewModel) {
    val a = vm.audio
    // Read (not only collected) so this panel recomposes after every edit, undo and selection change.
    val followManifest = vm.session?.manifest?.collectAsStateWithLifecycle()?.value
    val followView = vm.view.collectAsStateWithLifecycle().value
    val clip = a.soundClips().firstOrNull() ?: return
    val max = clip.durationUs / 2 / 1_000_000.0
    val scale = fadeScale(max)
    var dragIn by remember { mutableStateOf<Double?>(null) }
    var dragOut by remember { mutableStateOf<Double?>(null) }
    var typing by remember { mutableStateOf<String?>(null) }
    val fadeIn = dragIn ?: (clip.fadeInHeardUs / 1_000_000.0)
    val fadeOut = dragOut ?: (clip.fadeOutHeardUs / 1_000_000.0)
    BackHandler { a.close() }
    Column(Modifier.testTag(FADE_PANEL_TAG).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().height(RULER_HEIGHT * 2), verticalArrangement = Arrangement.Center) {
            TickRuler(RULER_FADE_IN, fadeIn, seconds(fadeIn), scale, onDrag = { dragIn = it },
                onRelease = { dragIn?.let { a.setFades(fadeInUs = micros(it)) }; dragIn = null }, onType = { typing = RULER_FADE_IN })
            TickRuler(RULER_FADE_OUT, fadeOut, seconds(fadeOut), scale, onDrag = { dragOut = it },
                onRelease = { dragOut?.let { a.setFades(fadeOutUs = micros(it)) }; dragOut = null }, onType = { typing = RULER_FADE_OUT })
        }
        HorizontalDivider()
        PanelFooter(FADE_TOOL, FADE_DONE, onReset = { a.setFades(0, 0) }, onDone = a::close)
    }
    typing?.let { label ->
        TextInputDialog(
            title = label, label = "Seconds, up to ${seconds(max)}", initial = tenths(if (label == RULER_FADE_IN) fadeIn else fadeOut), confirmLabel = "Set",
            onConfirm = { text ->
                typing = null
                val s = parseSeconds(text) ?: return@TextInputDialog
                if (label == RULER_FADE_IN) a.setFades(fadeInUs = micros(s)) else a.setFades(fadeOutUs = micros(s))
            },
            onDismiss = { typing = null },
            validate = { text ->
                val s = parseSeconds(text)
                when {
                    s == null -> "Enter a number of seconds"
                    s < 0 -> "Can't be negative"
                    s > max + 1e-9 -> "At most ${seconds(max)} (half the clip)"
                    else -> null
                }
            },
        )
    }
}

/** Reset on the left, the title, and the check mark that closes the panel, keeping the changes. */
@Composable
internal fun PanelFooter(title: String, doneLabel: String, onReset: () -> Unit, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onReset, modifier = Modifier.width(104.dp).height(48.dp)) {
            Icon(Icons.Outlined.RestartAlt, contentDescription = null, Modifier.size(20.dp))
            Spacer(Modifier.width(4.dp))
            FitText(ADVANCED_RESET, fontSize = 13.sp)
        }
        Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface)
        IconButton(onClick = onDone, modifier = Modifier.padding(end = 4.dp).width(104.dp)) {
            Icon(Icons.Outlined.Check, contentDescription = doneLabel, tint = RULER_TEAL)
        }
    }
}

private fun parsePercent(text: String): Double? = text.trim().replace(',', '.').removeSuffix("%").trim().toDoubleOrNull()?.takeIf { it.isFinite() }
private fun parseSeconds(text: String): Double? = text.trim().replace(',', '.').removeSuffix("s").trim().toDoubleOrNull()?.takeIf { it.isFinite() }
private fun micros(seconds: Double): Long = (seconds * 1_000_000).roundToLong()
private fun seconds(s: Double): String = "${tenths(s)}s"
