package com.vedit.feature.editor

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.FrameMath
import com.vedit.core.model.audio.ChannelMode
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.DropEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.ui.VeditTheme
import com.vedit.engine.audio.mix.AudioMixPlan
import com.vedit.feature.editor.timeline.MAIN_SPEAKER_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * M4 Part A at the GT 50 Pro's size (1208×2644 px): the Audio sub-toolbar, the Volume and Fade panels on a
 * selected video (which edit its linked sound), the keyframe diamond keying the volume, Channels, Extract audio,
 * the main track's speaker button and solo. The sample's song is deleted so the video's sound is the only sound.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorAudioTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private lateinit var fm: FrameMath
    private lateinit var videoId: String

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        fm = FrameMath(session.manifest.value.settings.frameRate)
        val song = clips().single { it.mediaId == "s1" }.id
        assertTrue(vm.edit { t, _ -> ClipEdits.delete(t, setOf(song)) })
        videoId = clips().single { it.kind == ClipKind.VIDEO }.id
        compose.waitForIdle()
        waitFor { vm.offline.value == null }
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private fun clips(): List<Clip> = timeline.allClips().map { it.second }.toList()
    private fun video(): Clip = checkNotNull(timeline.clip(videoId))
    /** The video's own sound: the audio clip linked to it. */
    private fun sound(): Clip = clips().single { it.kind == ClipKind.AUDIO && it.linkId != null && it.linkId == video().linkId }

    private fun tools(): List<String> = compose.onAllNodes(hasTestTag(TOOL_LABEL_TAG) and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)), useUnmergedTree = true)
        .fetchSemanticsNodes().map { n -> n.config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text } }

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun readout(label: String): String =
        compose.onNodeWithTag(rulerValueTag(label)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text }

    private fun dragRuler(label: String, dx: Float) {
        val node = compose.onNodeWithTag(rulerTag(label))
        val w = node.fetchSemanticsNode().size.width.toFloat()
        val h = node.fetchSemanticsNode().size.height.toFloat()
        val start = Offset(w / 2, h / 2)
        node.performTouchInput { down(start); for (i in 1..10) moveTo(start + Offset(dx * i / 10, 0f)) }
        compose.waitForIdle()
        node.performTouchInput { up() }
        compose.waitForIdle()
    }

    private fun type(label: String, value: String) {
        compose.onNodeWithTag(rulerValueTag(label)).performClick(); compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement(value)
        compose.onNode(hasText("Set") and hasClickAction()).performClick(); compose.waitForIdle()
    }

    private fun gone(tag: String) = assertEquals(0, compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size)

    @Test fun audioOpensItsSubToolbarWithAddAudioExtractAndRecord() {
        assertTrue("Audio is on the main level", "Audio" in tools())
        tool("Audio")
        assertEquals(listOf("Add audio", "Extract", "Record"), tools())
        compose.onNodeWithContentDescription(TOOLBAR_BACK).performClick(); compose.waitForIdle()
        assertTrue("Audio" in tools())
        assertFalse("Add audio" in tools())
    }

    @Test fun aSelectedVideoShowsVolumeFadeChannelsAndExtractAudio() {
        vm.actions.select(videoId); compose.waitForIdle()
        val t = tools()
        for (label in listOf("Volume", FADE_TOOL, "Channels", "Extract audio")) assertTrue("$label in $t", label in t)
        // An audio clip has Volume and Fade, but nothing to extract.
        vm.actions.select(sound().id); compose.waitForIdle()
        val a = tools()
        assertTrue("Volume" in a && FADE_TOOL in a)
        assertFalse("Extract audio" in a)
    }

    @Test fun volumeRulerTypedValueAndResetStayAndEachIsOneUndoStep() {
        vm.actions.select(videoId); compose.waitForIdle()
        tool("Volume")
        compose.onNodeWithTag(VOLUME_PANEL_TAG).assertExists()
        assertEquals("100%", readout(RULER_VOLUME))
        // Dragging left brings larger values in from the right.
        dragRuler(RULER_VOLUME, -300f)
        assertNull(vm.audio.liveVolume.value)
        assertTrue("louder: ${sound().volume}", sound().volume > 1.2)
        assertEquals("${Math.round(sound().volume * 100)}%", readout(RULER_VOLUME))
        type(RULER_VOLUME, "50")
        assertEquals(0.5, sound().volume, 0.0)
        assertEquals("50%", readout(RULER_VOLUME))
        assertEquals("the video's own clip keeps no volume of its own", 1.0, video().volume, 0.0)
        type(RULER_VOLUME, "0")
        assertEquals(0.0, sound().volume, 0.0)
        assertTrue("0% is not heard", sound().id in AudioMixPlan.silentClips(timeline))
        compose.onNode(hasText(ADVANCED_RESET) and hasClickAction()).performClick(); compose.waitForIdle()
        assertEquals(1.0, sound().volume, 0.0)
        vm.undo(); compose.waitForIdle()
        assertEquals(0.0, sound().volume, 0.0)
        vm.undo(); compose.waitForIdle()
        assertEquals(0.5, sound().volume, 0.0)
        // The check mark closes the panel and the value stays, also after the autosave.
        compose.onNodeWithContentDescription(VOLUME_DONE).performClick(); compose.waitForIdle()
        gone(VOLUME_PANEL_TAG)
        compose.mainClock.advanceTimeBy(3_000); compose.waitForIdle()
        assertEquals(0.5, sound().volume, 0.0)
        assertTrue("Volume" in tools())
    }

    @Test fun fadePanelSetsFadesUpToHalfTheClipAndResetClearsThem() {
        vm.actions.select(videoId); compose.waitForIdle()
        tool(FADE_TOOL)
        compose.onNodeWithTag(FADE_PANEL_TAG).assertExists()
        assertEquals("0s", readout(RULER_FADE_IN))
        dragRuler(RULER_FADE_IN, -300f)
        assertTrue("fade in: ${sound().fadeInUs}", sound().fadeInUs > 200_000)
        assertEquals("on the frame grid", sound().fadeInUs, fm.timeOf(fm.nearestFrame(sound().fadeInUs)))
        type(RULER_FADE_OUT, "1.5")
        assertEquals(1_500_000.0, sound().fadeOutUs.toDouble(), 20_000.0)
        assertEquals("1.5s", readout(RULER_FADE_OUT))
        // More than half the 8 s clip is refused by the dialog.
        compose.onNodeWithTag(rulerValueTag(RULER_FADE_IN)).performClick(); compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("5")
        compose.onNode(hasText("At most 4s (half the clip)")).assertExists()
        compose.onNode(hasText("Cancel") and hasClickAction()).performClick(); compose.waitForIdle()
        compose.onNode(hasText(ADVANCED_RESET) and hasClickAction()).performClick(); compose.waitForIdle()
        assertEquals(0L, sound().fadeInUs); assertEquals(0L, sound().fadeOutUs)
        vm.undo(); compose.waitForIdle()
        assertTrue(sound().fadeInUs > 0 && sound().fadeOutUs > 0)
        compose.onNodeWithContentDescription(FADE_DONE).performClick(); compose.waitForIdle()
        gone(FADE_PANEL_TAG)
        assertTrue(sound().fadeOutUs > 0)
    }

    @Test fun theDiamondKeysTheVolumeWhileTheVolumePanelIsOpen() {
        vm.actions.select(videoId); compose.waitForIdle()
        tool("Volume")
        compose.onNodeWithContentDescription("Add keyframe").performClick(); compose.waitForIdle()
        assertEquals("the sound gets the keyframe", 1, sound().keyframes.size)
        assertTrue("not the picture", video().keyframes.isEmpty())
        // At 2 s, a typed 0% goes into a new keyframe there: a 100% → 0% ramp, silent at the second keyframe.
        vm.setPlayhead(2_000_000); vm.settlePlayhead(); compose.waitForIdle()
        type(RULER_VOLUME, "0")
        assertEquals(2, sound().keyframes.size)
        assertEquals(0.0, sound().gainAt(2_000_000), 0.0)
        val mid = sound().gainAt(1_000_000)
        assertTrue("dB ramp: quieter than linear halfway ($mid)", mid > 0.0 && mid < 0.5)
        compose.onNodeWithContentDescription("Remove keyframe").assertExists()
        // Reset writes 100% into the keyframe at the playhead.
        compose.onNode(hasText(ADVANCED_RESET) and hasClickAction()).performClick(); compose.waitForIdle()
        assertEquals(1.0, sound().keyframes.last().values.volume, 0.0)
        // Without the panel the diamond keys the video's picture again.
        compose.onNodeWithContentDescription(VOLUME_DONE).performClick(); compose.waitForIdle()
        compose.onNodeWithContentDescription("Add keyframe").performClick(); compose.waitForIdle()
        assertEquals(1, video().keyframes.size)
        assertEquals(2, sound().keyframes.size)
    }

    @Test fun channelsAndExtractAudio() {
        vm.actions.select(videoId); compose.waitForIdle()
        tool("Channels")
        assertEquals(ChannelMode.entries.map { it.label }, tools())
        tool("Left only")
        assertEquals(ChannelMode.LEFT, sound().channels)
        compose.onNodeWithContentDescription(TOOLBAR_BACK).performClick(); compose.waitForIdle()
        val own = sound().id
        tool("Extract audio")
        val extracted = clips().single { it.kind == ClipKind.AUDIO && it.linkId == null }
        assertEquals(setOf(extracted.id), vm.view.value.selection)
        assertEquals(video().startUs, extracted.startUs); assertEquals(video().endUs, extracted.endUs)
        assertEquals(video().sourceInUs, extracted.sourceInUs)
        assertEquals("it keeps the sound's settings", ChannelMode.LEFT, extracted.channels)
        assertEquals("the video's own sound is muted", 0.0, checkNotNull(timeline.clip(own)).volume, 0.0)
        val tracks = timeline.tracks
        assertEquals("directly below the video tracks", TrackKind.AUDIO, tracks[tracks.indexOfFirst { it.kind == TrackKind.AUDIO }].kind)
        assertEquals(timeline.trackOf(extracted.id)!!.id, tracks.first { it.kind == TrackKind.AUDIO }.id)
        vm.undo(); compose.waitForIdle()
        assertEquals(1.0, checkNotNull(timeline.clip(own)).volume, 0.0)
        assertTrue(clips().none { it.kind == ClipKind.AUDIO && it.linkId == null })
    }

    @Test fun theMainTrackSpeakerMutesItsClipSound() {
        val speaker = compose.onNodeWithTag(MAIN_SPEAKER_TAG)
        speaker.assertExists()
        compose.onNode(hasContentDescription("Mute clip audio")).assertExists()
        speaker.performClick(); compose.waitForIdle()
        val main = checkNotNull(DropEdits.mainTrack(timeline))
        assertTrue(main.muted)
        assertTrue("the video's sound is not heard", sound().id in AudioMixPlan.silentClips(timeline))
        compose.onNode(hasContentDescription("Unmute clip audio")).assertExists()
        compose.onNodeWithTag(MAIN_SPEAKER_TAG).performClick(); compose.waitForIdle()
        assertFalse(checkNotNull(DropEdits.mainTrack(timeline)).muted)
        assertTrue(sound().id !in AudioMixPlan.silentClips(timeline))
    }

    @Test fun soloFromTheTrackMenuAndMuteWins() {
        val audioTrack = timeline.trackOf(sound().id)!!
        compose.onNodeWithContentDescription("${audioTrack.name} options").performClick(); compose.waitForIdle()
        compose.onNode(hasText("Solo") and hasClickAction()).performClick(); compose.waitForIdle()
        assertTrue(timeline.track(audioTrack.id)!!.solo)
        assertTrue(sound().id !in AudioMixPlan.silentClips(timeline))
        compose.onNodeWithContentDescription("${audioTrack.name} options").performClick(); compose.waitForIdle()
        compose.onNode(hasText("Mute") and hasClickAction()).performClick(); compose.waitForIdle()
        assertTrue("mute wins over solo", sound().id in AudioMixPlan.silentClips(timeline))
        compose.onNodeWithContentDescription("${audioTrack.name} options").performClick(); compose.waitForIdle()
        compose.onNode(hasText("Stop solo") and hasClickAction()).performClick(); compose.waitForIdle()
        assertFalse(timeline.track(audioTrack.id)!!.solo)
    }
}
