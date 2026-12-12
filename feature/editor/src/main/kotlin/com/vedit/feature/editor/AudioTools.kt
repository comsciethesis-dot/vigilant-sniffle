package com.vedit.feature.editor

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.CallSplit
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.MusicVideo
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material.icons.outlined.SurroundSound
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.vedit.core.model.audio.ChannelMode
import com.vedit.core.model.timeline.AudioEdits
import com.vedit.core.model.timeline.Timeline

/** Audio › (M4 Part A): Add audio, Extract (only a video's sound) and, when it works, Record. */
@Composable
internal fun AudioLevelTools(h: ToolbarHandlers) {
    Tool(Icons.Outlined.LibraryMusic, "Add audio", onClick = h.onAddAudio)
    Tool(Icons.Outlined.MusicVideo, "Extract", onClick = h.onExtractSound)
    h.onRecord?.let { Tool(Icons.Outlined.GraphicEq, "Record", onClick = it) }
}

/** Sound tools of a selected clip with sound (video or audio): Volume, Fade, Channels, Voice effects, Audio effects, Extract audio on a video, Beats; with two, Line up. */
@Composable
internal fun AudioClipTools(vm: EditorViewModel, view: EditorView, timeline: Timeline) {
    // The selection and timeline are parameters, not read from the view model, so the tools follow a new selection.
    val a = vm.audio
    val sound = AudioEdits.soundClips(timeline, view.selection)
    if (sound.isEmpty()) return
    Tool(Icons.AutoMirrored.Outlined.VolumeUp, "Volume") { a.open(SoundPanel.VOLUME) }
    Tool(Icons.Outlined.Audiotrack, FADE_TOOL) { a.open(SoundPanel.FADE) }
    Tool(Icons.Outlined.SurroundSound, "Channels") { vm.visual.open(ClipLevel.CHANNELS) }
    Tool(Icons.Outlined.RecordVoiceOver, VOICE_EFFECTS_TOOL) { a.open(SoundPanel.VOICE) }
    Tool(Icons.Outlined.Equalizer, AUDIO_EFFECTS_TOOL) { a.open(SoundPanel.EFFECTS) }
    if (AudioActions.extractable(timeline, view.selection) != null) Tool(Icons.Outlined.CallSplit, "Extract audio", onClick = a::extract)
    // Sound analysis without a model (AUD-15, AUD-16): one clip gets beat markers, two clips are lined up.
    if (sound.size == 1) Tool(Icons.Outlined.MusicNote, BEATS_TOOL) { vm.ai.markBeats() }
    if (sound.size == 2) Tool(Icons.Outlined.Sync, LINE_UP_TOOL) { vm.ai.lineUp() }
}

/** The sound sub-levels of the clip tools; false when [level] isn't one of them. */
@Composable
internal fun AudioClipLevelTools(vm: EditorViewModel, level: ClipLevel): Boolean {
    if (level != ClipLevel.CHANNELS) return false
    val current = vm.audio.soundClips().firstOrNull()?.channels ?: return true
    for (mode in ChannelMode.entries) Tool(channelIcon(mode), mode.label, selected = current == mode) { vm.audio.setChannels(mode) }
    return true
}

private fun channelIcon(mode: ChannelMode): ImageVector = if (mode == ChannelMode.STEREO) Icons.Outlined.SurroundSound else Icons.Outlined.Speaker

const val FADE_TOOL = "Fade"
const val VOICE_EFFECTS_TOOL = "Voice effects"
const val AUDIO_EFFECTS_TOOL = "Audio effects"
