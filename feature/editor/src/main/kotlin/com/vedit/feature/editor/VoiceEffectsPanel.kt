package com.vedit.feature.editor

import com.vedit.core.ui.FitText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.MoodBad
import androidx.compose.material.icons.outlined.Museum
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.audio.VoicePreset
import com.vedit.core.ui.TextInputDialog
import kotlin.math.roundToLong

const val VOICE_PANEL_TAG = "voice-effects-panel"
const val VOICE_GRID = "Voice effects"
const val VOICE_DONE = "Close Voice effects"
const val RULER_STRENGTH = "Strength"

/** The test tag and description of a voice effect tile; None for null. */
fun voiceTileLabel(preset: VoicePreset?) = "Voice effect ${preset?.label ?: "None"}"

/** Strength in percent of the effect, 0 (dry) to 100. */
val STRENGTH_SCALE = RulerScale(step = 1.0, majorEvery = 10, spacing = 6.dp, default = 100.0, range = 0.0..100.0, quantum = 1.0)

/**
 * Voice effects (AUD-17), in place of the toolbar, in the style of the text Animations panel: tiles 4 per row with an
 * icon and the full name, None first, a white outline on the chosen one. Tapping a tile applies it and plays the clip
 * from the playhead. Under the grid, the Strength ruler (tap the value to type), then Reset (None) and a check mark.
 */
@Composable
internal fun VoiceEffectsPanel(vm: EditorViewModel) {
    val fx = vm.soundFx
    // Read (not only collected) so this panel recomposes after every edit, undo and selection change.
    val followManifest = vm.session?.manifest?.collectAsStateWithLifecycle()?.value
    val followView = vm.view.collectAsStateWithLifecycle().value
    val current = fx.current()
    var drag by remember { mutableStateOf<Double?>(null) }
    var typing by remember { mutableStateOf(false) }
    BackHandler { vm.audio.close() }
    Column(Modifier.testTag(VOICE_PANEL_TAG).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(4), modifier = Modifier.fillMaxWidth().height(GRID_HEIGHT).semantics { contentDescription = VOICE_GRID },
            contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(listOf<VoicePreset?>(null) + VoicePreset.entries, key = { it?.name ?: "none" }) { p ->
                VoiceTile(p, selected = current.voice == p) { fx.chooseVoice(p) }
            }
        }
        HorizontalDivider()
        Box(Modifier.fillMaxWidth().height(RULER_HEIGHT), contentAlignment = Alignment.Center) {
            if (current.voice != null) {
                val percent = drag ?: (current.voiceStrength * 100)
                TickRuler(RULER_STRENGTH, percent, "${percent.roundToLong()}%", STRENGTH_SCALE,
                    onDrag = { drag = it }, onRelease = { drag?.let { fx.setStrength(it / 100) }; drag = null }, onType = { typing = true })
            } else {
                Text("Choose a voice effect to set its strength.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HorizontalDivider()
        PanelFooter(VOICE_EFFECTS_TOOL, VOICE_DONE, onReset = { fx.chooseVoice(null) }, onDone = vm.audio::close)
    }
    if (typing) TextInputDialog(
        title = RULER_STRENGTH, label = "Percent, 0 to 100", initial = "${(current.voiceStrength * 100).roundToLong()}", confirmLabel = "Set",
        onConfirm = { text -> typing = false; parseNumber(text)?.let { fx.setStrength(it / 100) } },
        onDismiss = { typing = false },
        validate = { text ->
            val n = parseNumber(text)
            when {
                n == null -> "Enter a number"
                n !in STRENGTH_SCALE.range!! -> "Between 0 and 100"
                else -> null
            }
        },
    )
}

@Composable
private fun VoiceTile(preset: VoicePreset?, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = "Apply", role = Role.Button, onClick = onClick)
            .testTag(voiceTileLabel(preset))
            .semantics(mergeDescendants = true) {
                contentDescription = voiceTileLabel(preset)
                if (selected) stateDescription = "selected"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.6f).background(TILE_BG, shape)
                .border(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent, shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(voiceIcon(preset), contentDescription = null, Modifier.size(26.dp), tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FitText(
            preset?.label ?: "None", fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, textAlign = TextAlign.Center,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
        )
    }
}

private fun voiceIcon(p: VoicePreset?): ImageVector = when (p) {
    null -> Icons.Outlined.Block
    VoicePreset.CHIPMUNK -> Icons.Outlined.Pets
    VoicePreset.DEEP -> Icons.Outlined.RecordVoiceOver
    VoicePreset.MONSTER -> Icons.Outlined.MoodBad
    VoicePreset.ROBOT -> Icons.Outlined.SmartToy
    VoicePreset.TELEPHONE -> Icons.Outlined.Phone
    VoicePreset.MEGAPHONE -> Icons.Outlined.Campaign
    VoicePreset.OLD_RADIO -> Icons.Outlined.Radio
    VoicePreset.UNDERWATER -> Icons.Outlined.Waves
    VoicePreset.ECHO -> Icons.Outlined.Hearing
    VoicePreset.SMALL_ROOM -> Icons.Outlined.MeetingRoom
    VoicePreset.HALL -> Icons.Outlined.Museum
    VoicePreset.CAVE -> Icons.Outlined.Landscape
}

internal fun parseNumber(text: String): Double? =
    text.trim().replace(',', '.').replace('−', '-').trimEnd('%').removeSuffix("dB").removeSuffix("ms").trim().toDoubleOrNull()?.takeIf { it.isFinite() }

private val TILE_BG = Color(0xFF2C2C2C)
private val GRID_HEIGHT = 176.dp
