package com.vedit.feature.editor

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

const val RECORD_PANEL_TAG = "record-panel"
const val RECORD_BUTTON_TAG = "record-button"
const val RECORD_START = "Start recording"
const val RECORD_STOP = "Stop recording"
const val RECORD_DONE = "Close Record"
const val HEAR_VIDEO = "Hear video"
const val RE_RECORD = "Re-record"
const val OPEN_SETTINGS = "Open settings"
const val MIC_REASON = "The microphone is used only to record your voice into this project."
const val MIC_REFUSED = "VEDIT can't record without the microphone. You can allow it in the app's settings."
private val RECORD_RED = Color(0xFFE53935)

/**
 * Audio › Record (AUD-07), in place of the toolbar, CapCut-style: a big round button that starts and stops
 * recording at the playhead while the video plays, Hear video (for earphones), Re-record for the last take, and
 * the check mark. The first time, Android asks for the microphone with [MIC_REASON] shown; if refused, the panel
 * says so and offers the app's settings.
 */
@Composable
internal fun RecordPanel(vm: EditorViewModel) {
    val v = vm.voiceover
    val context = LocalContext.current
    fun allowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        refused = !ok
        if (ok) v.start()
    }
    // Back from the app's settings: the permission may have been allowed there.
    LifecycleResumeEffect(Unit) { granted = allowed(); if (granted) refused = false; onPauseOrDispose { } }
    val live by v.live.collectAsStateWithLifecycle()
    val hear by v.hearVideo.collectAsStateWithLifecycle()
    val last by v.lastTake.collectAsStateWithLifecycle()
    val recording = live != null || v.recording
    BackHandler { v.closePanel() }
    Column(
        Modifier.testTag(RECORD_PANEL_TAG).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val note = when {
            refused -> MIC_REFUSED
            !granted -> MIC_REASON
            recording -> elapsed(live)
            else -> "Recording starts at the playhead. The video plays along."
        }
        Text(note, Modifier.padding(horizontal = 16.dp), fontSize = 13.sp, textAlign = TextAlign.Center,
            color = if (refused) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        if (refused) {
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text(OPEN_SETTINGS) }
        }
        Row(Modifier.fillMaxWidth().height(96.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
            // Hear video: off by default so the speaker doesn't leak into the microphone; on with earphones.
            Column(
                Modifier.width(88.dp).clickable(role = Role.Switch, onClickLabel = HEAR_VIDEO) { v.setHearVideo(!hear) }
                    .semantics { contentDescription = HEAR_VIDEO; stateDescription = if (hear) "on" else "off" }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Outlined.Headphones, contentDescription = null, tint = if (hear) RULER_TEAL else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(HEAR_VIDEO, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(if (hear) "On" else "Off", fontSize = 10.sp, color = if (hear) RULER_TEAL else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(
                Modifier.testTag(RECORD_BUTTON_TAG).size(76.dp).border(3.dp, Color.White, CircleShape).padding(6.dp)
                    .background(RECORD_RED, CircleShape)
                    .clickable(role = Role.Button, onClickLabel = if (recording) RECORD_STOP else RECORD_START) {
                        when {
                            recording -> v.stop()
                            granted -> v.start()
                            else -> ask.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                    .semantics { contentDescription = if (recording) RECORD_STOP else RECORD_START; role = Role.Button },
                contentAlignment = Alignment.Center,
            ) {
                if (recording) Box(Modifier.size(24.dp).background(Color.White, RoundedCornerShape(4.dp)))
            }
            Box(Modifier.width(88.dp), contentAlignment = Alignment.Center) {
                if (!recording && last != null) {
                    TextButton(onClick = v::reRecord) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Outlined.Replay, contentDescription = null)
                            Text(RE_RECORD, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Voiceover", Modifier.weight(1f).padding(start = 16.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            IconButton(onClick = v::closePanel, modifier = Modifier.padding(end = 4.dp)) {
                Icon(Icons.Outlined.Check, contentDescription = RECORD_DONE, tint = RULER_TEAL)
            }
        }
    }
}

/** "Recording 00:03.2". */
private fun elapsed(live: LiveTake?): String {
    val tenths = live?.let { it.frames * 10 / it.sampleRate } ?: 0L
    return String.format(Locale.ROOT, "Recording %02d:%02d.%d", tenths / 600, (tenths / 10) % 60, tenths % 10)
}
