package com.vedit.feature.editor

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.view.Choreographer
import com.vedit.core.model.FrameMath
import com.vedit.core.model.MediaItem
import com.vedit.core.model.VLog
import com.vedit.core.model.perf.Heat
import com.vedit.core.model.perf.PreviewResolution
import com.vedit.core.model.proxy.ProxyRef
import com.vedit.core.project.ProjectManifest
import com.vedit.engine.audio.AudioPlayer
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.audio.clock.PlaybackClock
import com.vedit.engine.audio.clock.SystemPlaybackClock
import com.vedit.engine.audio.mix.AudioMixPlan
import com.vedit.engine.render.PreviewRenderer
import com.vedit.engine.render.PreviewStatus
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.RenderSnapshot
import com.vedit.engine.render.codec.PlaybackCheck
import com.vedit.engine.render.codec.PlaybackSupport
import com.vedit.engine.render.plan.DecodeBudget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything playback needs to know about the open project. */
data class PlaybackInputs(
    val manifest: ProjectManifest,
    /** Unreadable media with the reason (MED-09). */
    val missing: Map<String, String>,
    /** Runtime codec checks by media id (DEV-04). */
    val checks: Map<String, PlaybackCheck>,
    /** The LUT library (COL-06). */
    val lutDir: java.io.File? = null,
    /** Before/after held down (PRV-09): the preview draws without Adjust clips. The export never reads this. */
    val beforeGrading: Boolean = false,
    /** Proxy files by media id (PRV-08): the preview decodes these instead; export never sees them. */
    val proxies: Map<String, ProxyRef> = emptyMap(),
) {
    val media: Map<String, MediaItem> = manifest.media.associateBy { it.id }

    /** Media whose picture can't be shown, with the reason. */
    val pictureUnavailable: Map<String, String> =
        missing.mapValues { OFFLINE } +
            checks.mapNotNull { (id, c) -> c.pictureProblem?.let { id to it } }.filter { it.first !in missing }

    /** Media whose sound can't be played. */
    val soundUnavailable: Set<String> = missing.keys + checks.filterValues { it.soundProblem != null }.keys

    fun render() = RenderSnapshot(
        if (beforeGrading) com.vedit.core.model.timeline.ColorEdits.withoutGrading(manifest.timeline) else manifest.timeline,
        RenderProject(media, manifest.settings.resolution, pictureUnavailable, lutDir, proxies, manifest.settings.backgroundColor),
        1_000_000_000L * manifest.settings.frameRate.denominator / manifest.settings.frameRate.numerator,
    )
    fun audio() = AudioSnapshot(manifest.timeline, media, soundUnavailable, manifest.master.gainDb)

    companion object {
        /** The picture reason for an offline file; the preview shows [OfflineNotice] for these instead. */
        const val OFFLINE = "the file was renamed, moved or deleted"
    }
}

/**
 * Preview playback in the editor (PRV-01..PRV-05, AUD-01, DEV-04, DEV-05). While paused, the frame
 * under the playhead is drawn whenever it or the project changes. While playing, the master clock is
 * the audio output's (or the system clock when nothing on the timeline can be heard); on every display
 * refresh the frame for the clock's time is requested, so the picture follows the sound.
 */
class PlaybackController(context: Context, private val scope: CoroutineScope) {
    private val support = PlaybackSupport(context.applicationContext.contentResolver)
    private val _budget = MutableStateFlow(DecodeBudget.FALLBACK)
    /** The decoder budget measured for this device (DEV-01); [DecodeBudget.FALLBACK] until measured. */
    val budget: StateFlow<DecodeBudget> = _budget.asStateFlow()
    private val _budgetReady = MutableStateFlow(false)
    /** True once [budget] was measured (or the device reported nothing and the fallback stays). */
    val budgetReady: StateFlow<Boolean> = _budgetReady.asStateFlow()
    private val renderer = PreviewRenderer(context) { _budget.value }
    private val audio = AudioPlayer(context)
    private val choreographer by lazy { Choreographer.getInstance() }
    private val trim = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            renderer.onTrimMemory(level)
            // Fonts not used by a laid-out text load again when next needed (TXT-15).
            @Suppress("DEPRECATION")
            if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) com.vedit.engine.render.text.TextRenderer.get(appContext).fonts.trim()
        }
        override fun onConfigurationChanged(newConfig: Configuration) = Unit
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
    }
    private val appContext = context.applicationContext

    val status: StateFlow<PreviewStatus> = renderer.status
    /** Sound that failed while playing, by media id. */
    val soundProblems: StateFlow<Map<String, String>> = audio.problems
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()
    private val _checks = MutableStateFlow<Map<String, PlaybackCheck>>(emptyMap())
    val checks: StateFlow<Map<String, PlaybackCheck>> = _checks.asStateFlow()
    private val checkedUris = HashMap<String, String>()

    private val inputsState = MutableStateFlow<PlaybackInputs?>(null)
    private var inputs: PlaybackInputs?
        get() = inputsState.value
        set(value) { inputsState.value = value }

    /** What the preview is showing now: the project, missing media and codec checks (used by export). */
    val currentInputs: PlaybackInputs? get() = inputs

    /** The inputs, once the project has reached playback (the export sheet can open before that). */
    suspend fun awaitInputs(): PlaybackInputs = inputsState.filterNotNull().first()
    /** The decoder budget measured for this device (DEV-01). */
    val decodeBudget: DecodeBudget get() = _budget.value
    @Volatile private var clock: PlaybackClock? = null
    private var endUs = 0L
    private var loopFromUs = 0L
    var loop = false
    private var onPosition: (Long) -> Unit = {}
    private var once = false
    private var onRangeEnd: (() -> Unit)? = null

    init {
        appContext.registerComponentCallbacks(trim)
        scope.launch(Dispatchers.IO) {
            _budget.value = runCatching { support.measureBudget() }.getOrDefault(DecodeBudget.FALLBACK)
            _budgetReady.value = true
        }
    }

    /** Runs the codec checks for media not checked yet (DEV-04), off the main thread. */
    suspend fun check(items: List<MediaItem>, missing: Set<String>) {
        val todo = items.filter { it.id !in missing && checkedUris[it.id] != it.uri }
        if (todo.isEmpty()) return
        val results = withContext(Dispatchers.IO) { todo.associate { it.id to support.check(it) } }
        todo.forEach { checkedUris[it.id] = it.uri }
        _checks.value = _checks.value + results
        if (results.isNotEmpty()) renderer.clearFailures()
    }

    /** Settings › Preview resolution (PRV-07). */
    fun setResolution(r: PreviewResolution) = renderer.setResolution(r)

    /** How hot the phone is (DEV-06). */
    fun setHeat(h: Heat) = renderer.setHeat(h)

    /** The preview's measured speed (Settings › Show preview speed). */
    fun framesPerSecond(): Int = renderer.framesPerSecond()
    fun attach(surface: android.view.Surface, width: Int, height: Int) = renderer.attach(surface, width, height)
    fun resize(width: Int, height: Int) = renderer.resize(width, height)
    fun detach() = renderer.detach()

    /** The project or what is unavailable changed. While paused, the frame at [playheadUs] is redrawn. */
    fun update(next: PlaybackInputs, playheadUs: Long) {
        inputs = next
        if (_playing.value) audio.update(next.audio()) else renderer.show(next.render(), shownAt(next, playheadUs), playing = false)
    }

    /** Draws the frame at [timeUs] while paused (seeking, stepping, scrubbing: PRV-03). */
    fun seek(timeUs: Long) {
        if (_playing.value) return
        inputs?.let { renderer.show(it.render(), shownAt(it, timeUs), playing = false) }
    }

    /** With the playhead at the very end of the timeline, the last frame stays on screen (CapCut-style). */
    private fun shownAt(i: PlaybackInputs, timeUs: Long): Long {
        val end = i.manifest.timeline.durationUs
        if (end <= 0 || timeUs < end) return timeUs
        val fm = FrameMath(i.manifest.settings.frameRate)
        return fm.timeOf((fm.frameOf(end) - 1).coerceAtLeast(0))
    }

    /**
     * Starts playing from [fromUs] (PRV-02). Stops at the out point or the end of the timeline, or with
     * [loop] (PRV-04) starts again from the in point or the start. [position] receives each frame's time.
     */
    fun play(fromUs: Long, position: (Long) -> Unit) = play(fromUs, null, null, position)

    /**
     * Plays [fromUs]..[untilUs] once, ignoring loop and the in and out points (a text animation tapped in
     * the panel, TXT-07); [onEnd] runs when it reached the end (not when paused before).
     */
    fun play(fromUs: Long, untilUs: Long?, onEnd: (() -> Unit)?, position: (Long) -> Unit) {
        val i = inputs ?: return
        val t = i.manifest.timeline
        val fm = FrameMath(i.manifest.settings.frameRate)
        loopFromUs = t.inUs ?: 0L
        endUs = untilUs?.coerceAtMost(t.durationUs) ?: t.outUs?.takeIf { it > fromUs } ?: t.durationUs
        if (endUs <= 0) return
        val start = if (untilUs == null && fromUs >= endUs - fm.timeOf(1)) loopFromUs else fromUs
        once = untilUs != null
        onRangeEnd = onEnd
        onPosition = position
        startClock(i, start)
        _playing.value = true
        choreographer.postFrameCallback(frame)
    }

    private fun startClock(i: PlaybackInputs, fromUs: Long) {
        clock = if (AudioMixPlan.hasAudibleAudio(i.manifest.timeline, i.soundUnavailable)) audio.start(i.audio(), fromUs)
        else SystemPlaybackClock(fromUs, System.nanoTime())
    }

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!_playing.value) return
            val i = inputs ?: return pause()
            val fm = FrameMath(i.manifest.settings.frameRate)
            var now = clock?.positionUs(System.nanoTime()) ?: return pause()
            // If the sound output itself failed, keep playing the picture on the system clock.
            if (AudioPlayer.OUTPUT_KEY in audio.problems.value && clock !is SystemPlaybackClock) {
                audio.stop()
                clock = SystemPlaybackClock(now, System.nanoTime())
            }
            if (now >= endUs) {
                if (loop && !once) {
                    audio.stop()
                    startClock(i, loopFromUs)
                    now = loopFromUs
                } else {
                    val last = fm.timeOf((fm.frameOf(endUs) - 1).coerceAtLeast(0))
                    onPosition(last)
                    renderer.show(i.render(), last, playing = false)
                    val end = onRangeEnd
                    pause()
                    end?.invoke()
                    return
                }
            }
            val frameUs = fm.timeOf(fm.frameOf(now))
            onPosition(frameUs)
            renderer.show(i.render(), frameUs, playing = true)
            choreographer.postFrameCallback(this)
        }
    }

    /** The timeline time heard at system time [nanos] while playing (AUD-07); null when not playing or not known yet. */
    fun timelineAt(nanos: Long): Long? = clock?.timelineAt(nanos)

    /** Whether the timeline's sound is heard while playing; off while recording without earphones (AUD-07). */
    var monitor: Boolean
        get() = audio.monitor
        set(value) { audio.monitor = value }

    fun pause() {
        if (!_playing.value) return
        _playing.value = false
        once = false
        onRangeEnd = null
        choreographer.removeFrameCallback(frame)
        audio.stop()
        clock = null
    }

    /** The app went to the background (DEV-05): stop, and free decoders, GL and the sound output. */
    fun onBackground() {
        pause()
        renderer.releaseAll()
    }

    fun shutdown() {
        pause()
        runCatching { appContext.unregisterComponentCallbacks(trim) }
        renderer.shutdown()
        VLog.i(TAG, "Playback shut down")
    }

    private companion object {
        const val TAG = "Playback"
    }
}
