package com.vedit.feature.editor

import android.Manifest
import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.ui.VeditTheme
import com.vedit.engine.audio.record.MicInput
import com.vedit.engine.audio.record.MicStamp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * AUD-07 at the GT 50 Pro's size: Audio › Record with a fake microphone. With the permission, the big button
 * records, the take grows on the timeline and lands as a WAV in the project's recordings folder at the playhead,
 * one undo step, with Re-record. Refused, the panel says so and offers the app's settings. The fake gives no
 * timestamps, so the take is placed uncompensated; the delay compensation is tested in VoiceoverRecorderTest.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorRecordTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    /** What the system permission dialog answers. */
    private var allow = true
    private var asked = 0
    private var serviceStarts = 0
    private var serviceEnds = 0
    private var plays = 0

    /** A microphone giving a quiet tone, without timestamps. */
    private class TestMic : MicInput {
        override val sampleRate = 48_000
        @Volatile var released = false
        private var n = 0L
        override fun start() = Unit
        override fun read(buf: ShortArray): Int {
            Thread.sleep(10)
            for (i in buf.indices) buf[i] = (Math.sin(n++ * 0.13) * 3000).toInt().toShort()
            return buf.size
        }
        override fun stamp(): MicStamp? = null
        override val silenced = false
        override fun release() { released = true }
    }

    private val registryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                asked++
                if (allow) shadowOf(context as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
                dispatchResult(requestCode, allow)
            }
        }
    }

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        vm.voiceover.micFactory = { TestMic() }
        vm.voiceover.service = { serviceStarts++; Unit } to { serviceEnds++; Unit }
        // Real playback keeps Robolectric's frame clock busy forever; the test checks the video is asked to play.
        vm.voiceover.playVideo = { plays++ }
        compose.setContent { CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) { VeditTheme { EditorScreen({}, {}, {}, vm) } } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        val song = session.manifest.value.timeline.allClips().map { it.second }.single { it.mediaId == "s1" }.id
        assertTrue(vm.edit { t, _ -> ClipEdits.delete(t, setOf(song)) })
        compose.waitForIdle()
    }

    @After fun tearDown() {
        if (vm.voiceover.recording) { vm.voiceover.stop(); waitFor { !vm.voiceover.recording } }
        graph.close()
    }

    /**
     * While recording, the live take changes on every tick of the clock, so with the clock advancing on its own
     * the UI is never idle and every node lookup would wait forever. The clock is held between [startRecording]
     * and [stopped]; a frame is drawn on request ([frame]), and the ticks run in [waitFor].
     */
    private fun startRecording(button: SemanticsMatcher = hasContentDescription(RECORD_START)) {
        compose.mainClock.autoAdvance = false
        compose.onNode(button and hasClickAction()).performClick()
        frame()
    }

    private fun frame() { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle() }

    /** Stops with the big button and waits for the take; the clock runs freely again. */
    private fun stopped(done: () -> Boolean = { vm.voiceover.lastTake.value != null }) {
        frame()
        compose.onNodeWithContentDescription(RECORD_STOP).performClick()
        waitFor { !vm.voiceover.recording && done() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun openRecord() {
        tool("Audio")
        tool("Record")
        compose.onNodeWithTag(RECORD_PANEL_TAG).assertExists()
    }

    private fun takes() = session.manifest.value.timeline.allClips().map { it.second }.filter { c -> c.kind == ClipKind.AUDIO && c.linkId == null }.toList()

    @Test fun withPermissionTheBigButtonRecordsAndTheTakeLandsAtThePlayhead() {
        val playhead = session.frameMath.timeOf(45) // 1.5 s, inside the video
        vm.setPlayhead(playhead); vm.settlePlayhead()
        openRecord()
        compose.onNodeWithText(MIC_REASON).assertExists()
        startRecording()
        assertEquals("asked once, with the reason shown", 1, asked)
        assertTrue(vm.voiceover.recording)
        assertEquals(1, serviceStarts)
        assertEquals("the video is played", 1, plays)
        assertFalse("the video plays muted", vm.playback.monitor)
        // It grows on the timeline while recording.
        waitFor { (vm.voiceover.live.value?.frames ?: 0) > 48_000 }
        frame()
        val growing = checkNotNull(vm.voiceover.live.value?.placement)
        assertEquals(playhead, growing.startUs)
        compose.onNodeWithContentDescription(RECORD_STOP).assertExists()

        stopped()
        assertFalse(vm.voiceover.recording)
        assertNull(vm.voiceover.live.value)
        assertEquals(1, serviceEnds)
        assertTrue("the sound is heard again", vm.playback.monitor)
        val take = takes().single()
        assertEquals("exactly where recording started", playhead, take.startUs)
        assertTrue("about a second or more: ${take.durationUs}", take.durationUs >= 900_000)
        assertEquals(setOf(take.id), vm.view.value.selection)
        val item = session.manifest.value.media.single { it.id == take.mediaId }
        val file = File(android.net.Uri.parse(item.uri).path!!)
        assertEquals(File(session.let { graph.repo.recordingsDir(it.id) }, file.name), file)
        assertTrue(file.isFile && file.length() > 44 + 96_000)
        assertEquals("WAV", item.metadata.container)

        // Re-record: the take is replaced by a new one from the same place.
        startRecording(hasText(RE_RECORD))
        assertTrue(vm.voiceover.recording)
        assertTrue("the first take is gone", takes().none { it.id == take.id })
        waitFor { (vm.voiceover.live.value?.frames ?: 0) > 24_000 }
        stopped { vm.voiceover.lastTake.value != null && takes().isNotEmpty() }
        assertEquals(playhead, takes().single().startUs)
        // Undo: the second take, then the delete of the first.
        vm.undo(); compose.waitForIdle()
        assertTrue(takes().isEmpty())
        vm.undo(); compose.waitForIdle()
        assertEquals(take.id, takes().single().id)

        compose.onNodeWithContentDescription(RECORD_DONE).performClick(); compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasTestTag(RECORD_PANEL_TAG)).fetchSemanticsNodes().size)
    }

    @Test fun hearVideoTurnsTheSoundOnWhileRecording() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        openRecord()
        compose.onNodeWithContentDescription(HEAR_VIDEO).performClick(); compose.waitForIdle()
        startRecording()
        assertEquals("already allowed: not asked", 0, asked)
        assertTrue(vm.playback.monitor)
        stopped()
    }

    @Test fun refusedThePanelSaysSoAndOffersTheAppSettings() {
        allow = false
        openRecord()
        compose.onNodeWithContentDescription(RECORD_START).performClick(); compose.waitForIdle()
        assertEquals(1, asked)
        assertFalse(vm.voiceover.recording)
        assertEquals(0, serviceStarts)
        compose.onNodeWithText(MIC_REFUSED).assertExists()
        compose.onNode(hasText(OPEN_SETTINGS) and hasClickAction()).performClick(); compose.waitForIdle()
        val started = shadowOf(context as Application).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, started.action)
        assertEquals("package:${context.packageName}", started.dataString)
        assertTrue(takes().isEmpty())
    }
}
