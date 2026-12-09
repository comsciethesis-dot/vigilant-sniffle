package com.vedit.feature.editor

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.audio.AudioEffects
import com.vedit.core.model.audio.LoudnessTarget
import com.vedit.core.model.audio.ReverbRoom
import com.vedit.core.model.audio.VoicePreset
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.ui.VeditTheme
import com.vedit.engine.audio.mix.ClipSource
import com.vedit.engine.audio.mix.ClipSourceOpener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.sin

/**
 * M4 Part B at the GT 50 Pro's size (1208×2644 px): Voice effects and Audio effects on a selected video's sound —
 * the tiles, None and Strength, every Audio effects tab, the Ducking switch, Normalize, one undo step per change —
 * and the export sheet's Loudness option.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorAudioEffectsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private lateinit var videoId: String
    private val played = mutableListOf<Pair<Long, Long>>()

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        val song = clips().single { it.mediaId == "s1" }.id
        assertTrue(vm.edit { t, _ -> ClipEdits.delete(t, setOf(song)) })
        videoId = clips().single { it.kind == ClipKind.VIDEO }.id
        compose.waitForIdle()
        waitFor { vm.offline.value == null }
        vm.soundFx.player = { from, until, onEnd -> played += from to until; onEnd() }
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private fun clips(): List<Clip> = timeline.allClips().map { it.second }.toList()
    private fun sound(): Clip = clips().single { it.kind == ClipKind.AUDIO && it.linkId != null && it.linkId == timeline.clip(videoId)!!.linkId }
    private fun fx(): AudioEffects = sound().effects
    private fun undoSteps() = session.history.value.past.size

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

    private fun tile(p: VoicePreset?): SemanticsNodeInteraction {
        compose.onNode(hasContentDescription(VOICE_GRID)).performScrollToNode(hasTestTag(voiceTileLabel(p)))
        compose.waitForIdle()
        return compose.onNodeWithTag(voiceTileLabel(p))
    }

    private fun selected(p: VoicePreset?): Boolean =
        tile(p).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription) == "selected"

    private fun tab(t: EffectsTab) { compose.onNodeWithTag(effectsTabTag(t)).performScrollTo().performClick(); compose.waitForIdle() }

    @Test fun soundClipsGetVoiceEffectsAndAudioEffectsNextToVolumeFadeAndChannels() {
        vm.actions.select(videoId); compose.waitForIdle()
        val t = tools()
        val at = t.indexOf("Channels")
        assertEquals(t.toString(), listOf("Volume", FADE_TOOL, "Channels", VOICE_EFFECTS_TOOL, AUDIO_EFFECTS_TOOL), t.subList(at - 2, at + 3))
        vm.actions.select(sound().id); compose.waitForIdle()
        assertTrue(VOICE_EFFECTS_TOOL in tools() && AUDIO_EFFECTS_TOOL in tools())
    }

    @Test fun voiceEffectTilesApplyAndPlayStrengthIsARulerAndNoneRemovesIt() {
        vm.actions.select(videoId); compose.waitForIdle()
        tool(VOICE_EFFECTS_TOOL)
        compose.onNodeWithTag(VOICE_PANEL_TAG).assertExists()
        compose.capture("m4b-voice-effects")
        // None first and chosen; 12 presets with their full names.
        assertTrue(selected(null))
        for (p in VoicePreset.entries) tile(p).assertExists()
        compose.onNodeWithText("Choose a voice effect to set its strength.").assertExists()
        // Tapping a tile applies it (one undo step) and plays the clip from the playhead.
        val steps = undoSteps()
        tile(VoicePreset.ROBOT).performClick(); compose.waitForIdle()
        assertEquals(VoicePreset.ROBOT, fx().voice)
        assertEquals(steps + 1, undoSteps())
        assertTrue(selected(VoicePreset.ROBOT))
        assertTrue(!selected(null))
        val clip = sound()
        assertEquals(1, played.size)
        assertEquals(clip.endUs, played.single().second)
        assertTrue(played.single().first in clip.startUs until clip.endUs)
        // Strength: a ruler from 0 to 100%, one undo step when the finger lifts.
        assertEquals("100%", readout(RULER_STRENGTH))
        dragRuler(RULER_STRENGTH, 300f)
        val strength = fx().voiceStrength
        assertTrue("strength $strength", strength in 0.05..0.95)
        assertEquals(steps + 2, undoSteps())
        assertEquals("${Math.round(strength * 100)}%", readout(RULER_STRENGTH))
        // Another tile, then None removes it; undo brings it back.
        tile(VoicePreset.CAVE).performClick(); compose.waitForIdle()
        assertEquals(VoicePreset.CAVE, fx().voice)
        tile(null).performClick(); compose.waitForIdle()
        assertNull(fx().voice)
        assertEquals(2, played.size) // None plays nothing
        vm.undo(); compose.waitForIdle()
        assertEquals(VoicePreset.CAVE, fx().voice)
    }

    @Test fun everyAudioEffectsTabEditsTheSoundAndResetRestoresIt() {
        vm.actions.select(videoId); compose.waitForIdle()
        tool(AUDIO_EFFECTS_TOOL)
        compose.onNodeWithTag(AUDIO_FX_PANEL_TAG).assertExists()
        for (t in EffectsTab.entries) compose.onNodeWithTag(effectsTabTag(t)).assertExists()
        compose.capture("m4b-audio-effects-equalizer")

        // Equalizer: preset chips and three rulers.
        tab(EffectsTab.EQUALIZER)
        for (r in listOf(RULER_BASS, RULER_MIDDLE, RULER_TREBLE)) compose.onNodeWithTag(rulerTag(r)).assertExists()
        compose.onNodeWithText("Bass boost").performClick(); compose.waitForIdle()
        assertEquals(6.0, fx().bassDb, 0.0)
        assertEquals("+6 dB", readout(RULER_BASS))
        compose.onNodeWithText("Clear voice").performScrollTo().performClick(); compose.waitForIdle()
        assertEquals(Triple(-4.0, 3.0, 2.0), Triple(fx().bassDb, fx().middleDb, fx().trebleDb))
        val steps = undoSteps()
        dragRuler(RULER_TREBLE, -200f)
        assertTrue("treble ${fx().trebleDb}", fx().trebleDb > 2.0)
        assertEquals(steps + 1, undoSteps())
        compose.onNodeWithText(ADVANCED_RESET).performClick(); compose.waitForIdle()
        assertEquals(Triple(0.0, 0.0, 0.0), Triple(fx().bassDb, fx().middleDb, fx().trebleDb))

        // Pitch: whole semitones, −12 to +12.
        tab(EffectsTab.PITCH)
        dragRuler(RULER_PITCH, -150f)
        assertTrue("pitch ${fx().pitchSemitones}", fx().pitchSemitones >= 1.0 && fx().pitchSemitones == Math.rint(fx().pitchSemitones))
        compose.capture("m4b-audio-effects-pitch")

        // Reverb: a room chip gives it a moderate amount; the Amount ruler sets it.
        tab(EffectsTab.REVERB)
        compose.onNodeWithText("Hall").performClick(); compose.waitForIdle()
        assertEquals(ReverbRoom.HALL, fx().reverbRoom)
        assertEquals(0.4, fx().reverbAmount, 1e-9)
        dragRuler(RULER_AMOUNT, -120f)
        assertTrue(fx().reverbAmount > 0.4)

        // Echo: Delay in milliseconds and Amount.
        tab(EffectsTab.ECHO)
        assertEquals("300 ms", readout(RULER_DELAY))
        dragRuler(RULER_DELAY, -120f)
        assertTrue(fx().echoDelayMs > 300.0)
        dragRuler(RULER_AMOUNT, -120f)
        assertTrue(fx().echoAmount > 0.0)

        // Even out: one ruler.
        tab(EffectsTab.EVEN_OUT)
        dragRuler(RULER_AMOUNT, -200f)
        assertTrue(fx().evenOut > 0.0)
        compose.capture("m4b-audio-effects-even-out")

        // Normalize: its button.
        tab(EffectsTab.NORMALIZE)
        compose.onNodeWithTag(NORMALIZE_BUTTON).assertExists()
    }

    @Test fun theDuckingSwitchAndItsAmount() {
        vm.actions.select(videoId); compose.waitForIdle()
        tool(AUDIO_EFFECTS_TOOL)
        tab(EffectsTab.DUCKING)
        compose.capture("m4b-audio-effects-ducking")
        compose.onNodeWithText(DUCKING_SWITCH).assertExists()
        assertEquals(false, fx().ducking)
        assertEquals("−12 dB", readout(RULER_AMOUNT))
        val steps = undoSteps()
        compose.onNodeWithTag(DUCKING_SWITCH).performClick(); compose.waitForIdle()
        assertEquals(true, fx().ducking)
        assertEquals(steps + 1, undoSteps())
        dragRuler(RULER_AMOUNT, 150f)
        assertTrue("ducking ${fx().duckingDb}", fx().duckingDb < -12.0 && fx().duckingDb >= -24.0)
        compose.onNodeWithText(ADVANCED_RESET).performClick(); compose.waitForIdle()
        assertEquals(false, fx().ducking)
        assertEquals(-12.0, fx().duckingDb, 0.0)
    }

    @Test fun normalizeMeasuresTheClipAndChangesItsVolumeAsOneUndoStep() {
        // The clip's sound: a 1 kHz tone at 0.05 (about −26 LUFS).
        vm.soundFx.opener = {
            ClipSourceOpener { _, _, _, _ ->
                object : ClipSource {
                    var n = 0L
                    override fun mixInto(out: FloatArray, offset: Int, frames: Int, temp: FloatArray) {
                        for (k in 0 until frames) {
                            val v = (0.05 * sin(2 * Math.PI * 1_000 * (n + k) / 48_000)).toFloat()
                            out[(offset + k) * 2] += v; out[(offset + k) * 2 + 1] += v
                        }
                        n += frames
                    }
                    override fun close() {}
                }
            }
        }
        vm.actions.select(videoId); compose.waitForIdle()
        tool(AUDIO_EFFECTS_TOOL)
        tab(EffectsTab.NORMALIZE)
        compose.capture("m4b-audio-effects-normalize")
        val steps = undoSteps()
        compose.onNodeWithTag(NORMALIZE_BUTTON).performClick()
        waitFor { !vm.soundFx.measuring.value && sound().volume != 1.0 }
        compose.waitForIdle()
        val volume = sound().volume
        assertTrue("volume $volume", volume in 3.0..6.0)
        assertEquals(steps + 1, undoSteps())
        compose.onNodeWithText("Volume now: ${Math.round(volume * 100)}%").assertExists()
        vm.undo(); compose.waitForIdle()
        assertEquals(1.0, sound().volume, 0.0)
    }

    /** Scrolls the export sheet to the node where it can (the sheet doesn't always expose a scroll action). */
    private fun SemanticsNodeInteraction.shown(): SemanticsNodeInteraction {
        runCatching { performScrollTo() }
        return assertExists()
    }

    @Test fun theExportSheetHasALoudnessOption() {
        compose.onNodeWithText("Export").performClick()
        compose.waitForIdle()
        waitFor { vm.export.setup.value != null && vm.export.choices.value != null }
        compose.waitForIdle()
        compose.onNodeWithText(EXPORT_LOUDNESS).shown()
        for (t in LoudnessTarget.entries) compose.onNodeWithText(t.label).shown()
        assertEquals(LoudnessTarget.OFF, session.manifest.value.master.loudness)
        compose.onNodeWithText(LoudnessTarget.SOCIAL.label).shown().performSemanticsAction(SemanticsActions.OnClick); compose.waitForIdle()
        assertEquals(LoudnessTarget.SOCIAL, session.manifest.value.master.loudness)
        compose.onNodeWithText("Measured when you export", substring = true).shown()
        compose.capture("m4b-export-loudness")
        compose.onNodeWithText(LoudnessTarget.OFF.label).performScrollTo().performClick(); compose.waitForIdle()
        assertNotEquals(LoudnessTarget.SOCIAL, session.manifest.value.master.loudness)
    }
}
