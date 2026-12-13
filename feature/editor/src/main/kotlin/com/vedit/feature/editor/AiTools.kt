package com.vedit.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.NoiseAware
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vedit.ai.runtime.AiJobState
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.CaptionLanguages
import com.vedit.core.model.timeline.AudioEdits
import com.vedit.core.model.timeline.Timeline
import java.util.Locale

const val CAPTIONS_TOOL = "Auto captions"
const val PAUSES_TOOL = "Cut pauses"
const val NOISE_TOOL = "Reduce noise"
const val READ_ALOUD_TOOL = "Read aloud"
const val REMOVE_BACKGROUND_TOOL = "Remove background"

/** The AI tools of a selected clip with sound (AI-03, AI-04, AI-10); each shows only when its models are imported. */
@Composable
internal fun AiSoundTools(vm: EditorViewModel, view: EditorView, timeline: Timeline) {
    val models by vm.ai.models.collectAsState()
    if (models.isEmpty() || AudioEdits.soundClips(timeline, view.selection).isEmpty()) return
    val ai = vm.ai
    if (ai.has(AiTask.SPEECH_TO_TEXT, AiTask.VOICE_ACTIVITY)) Tool(Icons.Outlined.ClosedCaption, CAPTIONS_TOOL) { ai.captionsTool() }
    if (ai.has(AiTask.VOICE_ACTIVITY)) Tool(Icons.Outlined.Compress, PAUSES_TOOL) { ai.findPauses() }
    if (ai.has(AiTask.SPEECH_ENHANCEMENT)) Tool(Icons.Outlined.NoiseAware, NOISE_TOOL) { ai.reduceNoise() }
}

/** Read aloud (AI-08) on a selected text clip or caption, when a text-to-speech model is imported. */
@Composable
internal fun AiTextTools(vm: EditorViewModel) {
    val models by vm.ai.models.collectAsState()
    if (models.any { it.task == AiTask.TEXT_TO_SPEECH }) Tool(Icons.Outlined.Campaign, READ_ALOUD_TOOL) { vm.ai.readAloud() }
}

/** Remove background on a selected photo (AI-05) or video clip (AI-06), when an image segmentation model is imported. */
@Composable
internal fun AiPhotoTools(vm: EditorViewModel, photoSelected: Boolean, videoSelected: Boolean) {
    val models by vm.ai.models.collectAsState()
    if ((photoSelected || videoSelected) && models.any { it.task == AiTask.IMAGE_SEGMENTATION }) Tool(Icons.Outlined.HideImage, REMOVE_BACKGROUND_TOOL) { vm.ai.removeBackground() }
}

/** Pause lengths offered when cutting pauses (AI-04). */
val PAUSE_LENGTHS_US: List<Long> = listOf(400_000L, 700_000L, 1_000_000L, 2_000_000L)

/** The Cut pauses level (AI-04): the pauses found, by minimum length, and Cut. False when [level] isn't it. */
@Composable
internal fun AiLevelTools(vm: EditorViewModel, level: ClipLevel): Boolean {
    if (level == ClipLevel.CAPTIONS) { CaptionLanguageTools(vm); return true }
    if (level != ClipLevel.PAUSES) return false
    val p by vm.ai.pauses.collectAsState()
    val found = p ?: return true
    for (len in PAUSE_LENGTHS_US) {
        Tool(Icons.Outlined.Timer, "Over ${pauseSeconds(len)}", selected = found.minUs == len) { vm.ai.setPauseLength(len) }
    }
    val n = found.gaps.size
    if (n > 0) Tool(Icons.Outlined.ContentCut, "Cut $n (${pauseSeconds(found.totalUs)})", onClick = vm.ai::cutPauses)
    else Text("No pauses this long", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
    return true
}

/** The Auto captions level (AI-03) with a multilingual Whisper: one tool per language; the last one used is marked. */
@Composable
private fun CaptionLanguageTools(vm: EditorViewModel) {
    val settings by vm.settingsRepository.settings.collectAsState(initial = null)
    val last = settings?.captionLanguage
    for (lang in CaptionLanguages.ALL) {
        Tool(Icons.Outlined.Translate, lang.label, selected = last != null && CaptionLanguages.byCode(last) == lang) { vm.ai.captions(lang.code) }
    }
}

private fun pauseSeconds(us: Long): String = "%.1f s".format(Locale.ROOT, us / 1e6)

/** An AI job in the editor: what it is doing, how far, and Cancel. */
@Composable
internal fun AiJobBanner(job: AiJobState, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val pct = job.fraction?.let { " ${(it * 100).toInt()}%" }.orEmpty()
    val text = "${job.text}$pct"
    Row(
        modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium).padding(start = 12.dp, end = 4.dp)
            .semantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val f = job.fraction
        if (f != null) CircularProgressIndicator(progress = { f }, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        else CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(text, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onCancel) { Text("Cancel") }
    }
}
