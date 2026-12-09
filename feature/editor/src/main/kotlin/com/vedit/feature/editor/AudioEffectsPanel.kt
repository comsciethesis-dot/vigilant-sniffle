package com.vedit.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.audio.AudioEffects
import com.vedit.core.model.audio.EqPreset
import com.vedit.core.model.audio.ReverbRoom
import com.vedit.core.ui.TextInputDialog
import kotlin.math.abs
import kotlin.math.roundToLong

const val AUDIO_FX_PANEL_TAG = "audio-effects-panel"
const val AUDIO_FX_DONE = "Close Audio effects"
const val DUCKING_SWITCH = "Lower other sounds while this plays"
const val NORMALIZE_BUTTON = "Normalize to −14 LUFS"
const val RULER_BASS = "Bass"
const val RULER_MIDDLE = "Middle"
const val RULER_TREBLE = "Treble"
const val RULER_PITCH = "Pitch"
const val RULER_AMOUNT = "Amount"
const val RULER_DELAY = "Delay"

fun effectsTabTag(t: EffectsTab) = "fx-tab-${t.label}"

val EQ_SCALE = RulerScale(step = 0.5, majorEvery = 6, spacing = 8.dp, default = 0.0, range = -AudioEffects.EQ_LIMIT_DB..AudioEffects.EQ_LIMIT_DB, quantum = 0.5)
val PITCH_SCALE = RulerScale(step = 1.0, majorEvery = 6, spacing = 14.dp, default = 0.0, range = -AudioEffects.PITCH_LIMIT..AudioEffects.PITCH_LIMIT, quantum = 1.0)
val AMOUNT_SCALE = RulerScale(step = 1.0, majorEvery = 10, spacing = 6.dp, default = 0.0, range = 0.0..100.0, quantum = 1.0)
val DELAY_SCALE = RulerScale(step = 10.0, majorEvery = 10, spacing = 6.dp, default = AudioEffects.DEFAULT_ECHO_MS, range = AudioEffects.ECHO_MIN_MS..AudioEffects.ECHO_MAX_MS, quantum = 10.0)
val DUCKING_SCALE = RulerScale(step = 0.5, majorEvery = 6, spacing = 8.dp, default = AudioEffects.DEFAULT_DUCKING_DB, range = AudioEffects.DUCKING_MAX_DB..AudioEffects.DUCKING_MIN_DB, quantum = 0.5)

/** One ruler of a tab: its value, how it reads, what typing it asks for, and the edit it makes. */
private class FxRuler(
    val label: String,
    val scale: RulerScale,
    val value: Double,
    val format: (Double) -> String,
    val typeLabel: String,
    val apply: (Double) -> Unit,
)

/**
 * Audio effects (AUD-08..AUD-13), in place of the toolbar like Transform › Advanced: tabs for Equalizer, Pitch,
 * Reverb, Echo, Even out, Ducking and Normalize, with tick rulers (tap the value to type), preset chips, then Reset
 * (the tab's default) and a check mark. Every change is one undo step; a ruler drag is one when the finger lifts.
 */
@Composable
internal fun AudioEffectsPanel(vm: EditorViewModel) {
    val sfx = vm.soundFx
    // Read (not only collected) so this panel recomposes after every edit, undo and selection change.
    val followManifest = vm.session?.manifest?.collectAsStateWithLifecycle()?.value
    val followView = vm.view.collectAsStateWithLifecycle().value
    val tab by sfx.tab.collectAsStateWithLifecycle()
    val fx = sfx.current()
    var typing by remember { mutableStateOf<FxRuler?>(null) }
    BackHandler { vm.audio.close() }
    Column(Modifier.testTag(AUDIO_FX_PANEL_TAG).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().height(48.dp).horizontalScroll(rememberScrollState())) {
            for (t in EffectsTab.entries) {
                val selected = t == tab
                Box(
                    Modifier.fillMaxHeight().padding(horizontal = 4.dp).selectable(selected, role = Role.Tab) { sfx.showTab(t) }.testTag(effectsTabTag(t)).padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        t.label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (selected) Box(Modifier.align(Alignment.BottomCenter).size(28.dp, 2.dp).background(RULER_TEAL))
                }
            }
        }
        HorizontalDivider()
        Column(Modifier.fillMaxWidth().height(CONTENT_HEIGHT), verticalArrangement = Arrangement.Center) {
            val type = { r: FxRuler -> typing = r }
            when (tab) {
                EffectsTab.EQUALIZER -> {
                    Chips(EqPreset.entries.map { it.label to it.matches(fx) }) { i -> val p = EqPreset.entries[i]; sfx.applyEqPreset(p.bassDb, p.middleDb, p.trebleDb) }
                    Ruler(FxRuler(RULER_BASS, EQ_SCALE, fx.bassDb, ::db, "dB, −12 to +12") { v -> sfx.set { it.copy(bassDb = v) } }, type)
                    Ruler(FxRuler(RULER_MIDDLE, EQ_SCALE, fx.middleDb, ::db, "dB, −12 to +12") { v -> sfx.set { it.copy(middleDb = v) } }, type)
                    Ruler(FxRuler(RULER_TREBLE, EQ_SCALE, fx.trebleDb, ::db, "dB, −12 to +12") { v -> sfx.set { it.copy(trebleDb = v) } }, type)
                }
                EffectsTab.PITCH -> {
                    Ruler(FxRuler(RULER_PITCH, PITCH_SCALE, fx.pitchSemitones, ::semitones, "Semitones, −12 to +12") { v -> sfx.set { it.copy(pitchSemitones = v) } }, type)
                    Hint("Semitones: +12 is an octave higher, −12 an octave lower. The speed and length stay the same.")
                }
                EffectsTab.REVERB -> {
                    Chips(ReverbRoom.entries.map { it.label to (fx.reverbAmount > 0 && fx.reverbRoom == it) }) { i -> sfx.setReverbRoom(ReverbRoom.entries[i]) }
                    Ruler(FxRuler(RULER_AMOUNT, AMOUNT_SCALE, fx.reverbAmount * 100, ::percent, "Percent, 0 to 100") { v -> sfx.set { it.copy(reverbAmount = v / 100) } }, type)
                    Hint("The reverb rings on for a moment after the clip ends.")
                }
                EffectsTab.ECHO -> {
                    Ruler(FxRuler(RULER_DELAY, DELAY_SCALE, fx.echoDelayMs, ::millis, "Milliseconds, 50 to 1000") { v -> sfx.set { it.copy(echoDelayMs = v) } }, type)
                    Ruler(FxRuler(RULER_AMOUNT, AMOUNT_SCALE, fx.echoAmount * 100, ::percent, "Percent, 0 to 100") { v -> sfx.set { it.copy(echoAmount = v / 100) } }, type)
                    Hint("Delay is the time between repeats; more Amount gives louder and more repeats.")
                }
                EffectsTab.EVEN_OUT -> {
                    Ruler(FxRuler(RULER_AMOUNT, AMOUNT_SCALE, fx.evenOut * 100, ::percent, "Percent, 0 to 100") { v -> sfx.set { it.copy(evenOut = v / 100) } }, type)
                    Hint("Brings quiet and loud parts closer together (at 100%, a 24 dB difference becomes about 5 dB), then makes up the level.")
                }
                EffectsTab.DUCKING -> {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(fx.ducking, role = Role.Switch) { sfx.setDucking(it) }.testTag(DUCKING_SWITCH).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(DUCKING_SWITCH, Modifier.weight(1f), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                        Switch(checked = fx.ducking, onCheckedChange = null)
                    }
                    Ruler(FxRuler(RULER_AMOUNT, DUCKING_SCALE, fx.duckingDb, ::db, "dB, −24 to −3") { v -> sfx.set { it.copy(duckingDb = v) } }, type)
                    Hint("While this clip sounds, every other sound goes down by the Amount, and comes back in pauses of about a second.")
                }
                EffectsTab.NORMALIZE -> NormalizeTab(vm)
            }
        }
        HorizontalDivider()
        PanelFooter(AUDIO_EFFECTS_TOOL, AUDIO_FX_DONE, onReset = { sfx.resetTab() }, onDone = vm.audio::close)
    }
    typing?.let { r ->
        val range = r.scale.range!!
        TextInputDialog(
            title = r.label, label = r.typeLabel, initial = r.format(r.value).filter { it.isDigit() || it == '.' || it == '-' || it == '−' || it == '+' }, confirmLabel = "Set",
            onConfirm = { text -> typing = null; parseNumber(text)?.let { r.apply((it / r.scale.quantum).roundToLong() * r.scale.quantum) } },
            onDismiss = { typing = null },
            validate = { text ->
                val n = parseNumber(text)
                when {
                    n == null -> "Enter a number"
                    n < range.start - 1e-9 || n > range.endInclusive + 1e-9 -> "Between ${trim(range.start)} and ${trim(range.endInclusive)}"
                    else -> null
                }
            },
        )
    }
}

@Composable
private fun Ruler(r: FxRuler, onType: (FxRuler) -> Unit) {
    var drag by remember(r.label) { mutableStateOf<Double?>(null) }
    val v = drag ?: r.value
    TickRuler(r.label, v, r.format(v), r.scale, onDrag = { drag = it }, onRelease = { drag?.let(r.apply); drag = null }, onType = { onType(r) })
}

@Composable
private fun Chips(items: List<Pair<String, Boolean>>, onClick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { i, (label, selected) ->
            FilterChip(selected = selected, onClick = { onClick(i) }, label = { Text(label) }, modifier = Modifier.heightIn(min = 48.dp))
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), fontSize = 12.sp, lineHeight = 15.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Normalize (AUD-10): measures the clip and sets its volume so it plays at −14 LUFS; one undoable volume change. */
@Composable
private fun NormalizeTab(vm: EditorViewModel) {
    val measuring by vm.soundFx.measuring.collectAsStateWithLifecycle()
    val volume = vm.audio.soundClips().firstOrNull()?.volume ?: 1.0
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "Sets the volume so the clip measures −14 LUFS (ITU-R BS.1770), about as loud as social media videos. " +
                "It is a normal volume change: Undo takes it back.",
            fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = vm.soundFx::normalize, enabled = !measuring, modifier = Modifier.heightIn(min = 48.dp).testTag(NORMALIZE_BUTTON)) {
            Text(NORMALIZE_BUTTON)
        }
        Spacer(Modifier.height(8.dp))
        if (measuring) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text("Measuring the clip's loudness…", fontSize = 13.sp)
        } else Text("Volume now: ${Math.round(volume * 100)}%", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun db(v: Double) = if (abs(v) < 1e-9) "0 dB" else "${if (v > 0) "+" else "−"}${trim(abs(v))} dB"
private fun semitones(v: Double) = if (abs(v) < 1e-9) "0" else "${if (v > 0) "+" else "−"}${trim(abs(v))}"
private fun percent(v: Double) = "${v.roundToLong()}%"
private fun millis(v: Double) = "${v.roundToLong()} ms"
private fun trim(v: Double): String = if (v == Math.rint(v)) "${v.toLong()}" else "%.1f".format(v)

private val CONTENT_HEIGHT = RULER_HEIGHT * 3 + 60.dp
