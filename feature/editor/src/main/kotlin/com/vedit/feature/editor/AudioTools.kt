package com.vedit.feature.editor

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.CallSplit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicVideo
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material.icons.outlined.SurroundSound
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.vedit.core.model.audio.ChannelMode

/** Audio › (M4 Part A): Add audio, Extract (only a video's sound) and, when it works, Record. */
@Composable
internal fun AudioLevelTools(h: ToolbarHandlers) {
    Tool(Icons.Outlined.LibraryMusic, "Add audio", onClick = h.onAddAudio)
    Tool(Icons.Outlined.MusicVideo, "Extract", onClick = h.onExtractSound)
    h.onRecord?.let { Tool(Icons.Outlined.GraphicEq, "Record", onClick = it) }
}

/** Sound tools of a selected clip with sound (video or audio): Volume, Fade, Channels, and Extract audio on a video. */
@Composable
internal fun AudioClipTools(vm: EditorViewModel) {
    val a = vm.audio
    if (a.soundClips().isEmpty()) return
    Tool(Icons.AutoMirrored.Outlined.VolumeUp, "Volume") { a.open(SoundPanel.VOLUME) }
    Tool(Icons.Outlined.Audiotrack, FADE_TOOL) { a.open(SoundPanel.FADE) }
    Tool(Icons.Outlined.SurroundSound, "Channels") { vm.visual.open(ClipLevel.CHANNELS) }
    if (a.selectedVideo() != null) Tool(Icons.Outlined.CallSplit, "Extract audio", onClick = a::extract)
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
