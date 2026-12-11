package com.vedit.engine.render

import com.vedit.engine.render.text.TextRenderer
import android.content.ComponentCallbacks2
import android.content.Context
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.vedit.core.model.VLog
import com.vedit.core.model.perf.Heat
import com.vedit.core.model.perf.PreviewResolution
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.render.gl.EglCore
import com.vedit.engine.render.plan.AdaptiveScale
import com.vedit.engine.render.plan.CanvasPlacement
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.plan.EffectMemory
import com.vedit.engine.render.plan.PixelRect
import com.vedit.engine.render.plan.KeepUpMeter
import com.vedit.engine.render.plan.LayerProblem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What to draw: the timeline and the media it uses. */
data class RenderSnapshot(
    val timeline: Timeline,
    val project: RenderProject,
    /** One frame of the project's rate, for adaptive resolution (PRV-07). */
    val frameNanos: Long = 1_000_000_000L / 30,
)

/** What the preview is showing, for the editor's overlays. */
data class PreviewStatus(
    /** Timeline time of the frame on screen, or null before the first one. */
    val shownUs: Long? = null,
    val problems: List<LayerProblem> = emptyList(),
    /** Set when the preview itself can't work (no GL context, a GL failure), with the reason. */
    val error: String? = null,
    /** Playback is dropping frames or needs more decoding than the device can do. */
    val cantKeepUp: Boolean = false,
    val toneMapped: Boolean = false,
    /** During playback one side of a transition holds a still so the preview keeps up (FX-08, [TransitionHold]). */
    val simplified: Boolean = false,
    /** The share of the preview size frames are composed at (PRV-07, PRV-10). */
    val renderScale: Float = 1f,
    /** Frames dropped in the last second of playback (PRV-10). */
    val droppedPerSecond: Int = 0,
    /** Pictures in the frame decoded from proxy files (PRV-08, PRV-10). */
    val proxied: Int = 0,
)

/**
 * The editor's live preview (PRV-01, PRV-03, DEV-05). One render thread owns the GL context, the
 * [Compositor] and its decoders. Requests are coalesced: the newest time always wins, so a slow frame
 * drops the frames behind it instead of building a queue. All GL resources are released when the
 * window goes away (the app goes to the background) and recreated when it comes back.
 */
class PreviewRenderer(context: Context, private val budget: () -> DecodeBudget) {
    private val resolver = context.applicationContext.contentResolver
    private val text = TextRenderer.get(context)
    /** Graphics memory effects may use, from physical RAM (FX-01). */
    private val effectMemory = EffectMemory.measure(context)
    private val thread = HandlerThread("VeditRender").apply { start() }
    private val handler = Handler(thread.looper)
    private val callbackThread = HandlerThread("VeditFrames").apply { start() }
    private val callbacks = Handler(callbackThread.looper)
    private val _status = MutableStateFlow(PreviewStatus())
    val status: StateFlow<PreviewStatus> = _status.asStateFlow()

    // Render thread only.
    private var egl: EglCore? = null
    private var compositor: Compositor? = null
    private var window: EGLSurface? = null
    private var windowW = 0
    private var windowH = 0
    /** Where the canvas goes in the window: fit and centred (PRV-01), recomputed for every frame. */
    private var canvasRect = PixelRect(0, 0, 0, 0)
    private var lastDrawn: Request? = null
    private val meter = KeepUpMeter()
    private val adaptive = AdaptiveScale()
    private var resolution = PreviewResolution.AUTO
    private var heat = Heat.NORMAL

    private data class Request(val snapshot: RenderSnapshot, val timeUs: Long, val playing: Boolean)

    private val lock = Any()
    private var pending: Request? = null
    private var posted = false
    private var lastRequestedUs = Long.MIN_VALUE

    private val target = object : RenderTarget {
        override val width get() = windowW
        override val height get() = windowH
        override val viewport get() = canvasRect
        override fun makeCurrent() { egl!!.makeCurrent(window!!) }
    }

    /** The preview's surface is ready (SurfaceHolder.surfaceCreated / surfaceChanged). */
    fun attach(surface: Surface, width: Int, height: Int) = handler.post {
        try {
            val e = egl ?: EglCore().also { egl = it }
            window?.let { e.makeDefaultCurrent(); e.releaseSurface(it) }
            window = e.createWindowSurface(surface)
            windowW = width
            windowH = height
            if (compositor == null) compositor = Compositor(e, resolver, callbacks, budget(), text, effectMemory)
            lastDrawn = null
            drawLatest()
        } catch (t: Throwable) {
            fail("The preview could not start OpenGL ES 3: ${t.message ?: t.javaClass.simpleName}", t)
        }
    }

    /**
     * The preview area changed size (divider drag, rotation, full screen): redraw the current frame at
     * once, even while paused, with the canvas re-fitted and centred. The window's buffer can follow the
     * new size a frame late, so the frame is drawn again shortly after with the size EGL then reports.
     */
    fun resize(width: Int, height: Int) {
        handler.post {
            windowW = width
            windowH = height
            lastDrawn = null
            drawLatest()
        }
        handler.postDelayed({ lastDrawn = null; drawLatest() }, RESIZE_REDRAW_MS)
    }

    /** The surface is going away (surfaceDestroyed): returns once GL has stopped using it. */
    fun detach() {
        val done = CountDownLatch(1)
        handler.post {
            window?.let { w -> egl?.let { it.makeDefaultCurrent(); it.releaseSurface(w) } }
            window = null
            done.countDown()
        }
        done.await(2, TimeUnit.SECONDS)
    }

    /** Shows the frame at [timeUs]. During playback this is called on every display refresh. */
    fun show(snapshot: RenderSnapshot, timeUs: Long, playing: Boolean) {
        synchronized(lock) {
            pending = Request(snapshot, timeUs, playing)
            if (playing && timeUs != lastRequestedUs) meter.onRequested(System.nanoTime())
            lastRequestedUs = timeUs
            if (!playing) meter.reset()
            if (posted) return
            posted = true
        }
        handler.post { drawLatest() }
    }

    private fun drawLatest() {
        val req = synchronized(lock) { posted = false; pending } ?: return
        val c = compositor ?: return
        val e = egl ?: return
        val w = window ?: return
        if (req == lastDrawn) return
        // The buffer EGL draws into is the truth; the size from surfaceChanged can lag behind it.
        val (bw, bh) = e.surfaceSize(w)
        if (bw > 0 && bh > 0) { windowW = bw; windowH = bh }
        if (windowW <= 0 || windowH <= 0) return
        try {
            c.project = req.snapshot.project
            val canvas = req.snapshot.project.canvas
            canvasRect = CanvasPlacement.fit(windowW, windowH, canvas.width, canvas.height)
            val scale = canvasRect.width.toFloat() / canvas.width
            // Only while playing: paused frames always show both sides of a transition in full.
            c.holdTransitions = req.playing
            c.renderScale = adaptive.scale(resolution, heat, req.playing)
            val started = System.nanoTime()
            val report = c.renderFrame(req.snapshot.timeline, req.timeUs, target, scale)
            e.swap(w)
            lastDrawn = req
            val now = System.nanoTime()
            val dropping = req.playing && synchronized(lock) { meter.onDrawn(now); meter.behind(now) }
            if (req.playing) {
                adaptive.onFrame(now, dropping, now - started - report.decodeNanos, req.snapshot.frameNanos)
                c.prepare(req.snapshot.timeline, req.timeUs, req.timeUs + PREPARE_AHEAD_US)
            }
            val behind = dropping || (req.playing && report.overBudget)
            val dropped = if (req.playing) synchronized(lock) { meter.droppedPerSecond(now) } else 0
            _status.value = PreviewStatus(
                req.timeUs, report.problems, null, behind, report.toneMapped, req.playing && report.simplified,
                report.renderScale, dropped, report.proxied,
            )
        } catch (t: Throwable) {
            fail("The preview could not draw this frame: ${t.message ?: t.javaClass.simpleName}", t)
        }
    }

    /** Preview resolution setting (SET-05, PRV-07); the current frame is redrawn with it. */
    fun setResolution(r: PreviewResolution) = handler.post { if (resolution != r) { resolution = r; lastDrawn = null; drawLatest() } }

    /** How hot the phone is (DEV-06): caps the preview resolution during playback. */
    fun setHeat(h: Heat) = handler.post { heat = h }

    /** Frames drawn in the last second of playback; 0 while paused. Never drawn into the picture or an export. */
    fun framesPerSecond(): Int = synchronized(lock) { meter.framesPerSecond(System.nanoTime()) }

    /** Memory pressure (DEV-05): drop decoders and photo textures; they come back when needed. */
    fun onTrimMemory(level: Int) {
        if (level < ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && level != ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && level != ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) return
        handler.post { compositor?.releaseCaches(); lastDrawn = null }
    }

    /** Media was relinked or the project changed: try sources that failed before again. */
    fun clearFailures() = handler.post { compositor?.clearFailures(); lastDrawn = null; drawLatest() }

    /** The app went to the background: free every decoder and the GL context (DEV-05). */
    fun releaseAll() = handler.post { releaseOnThread() }

    fun shutdown() {
        handler.post { releaseOnThread() }
        thread.quitSafely()
        callbackThread.quitSafely()
    }

    private fun releaseOnThread() {
        try {
            compositor?.release()
            window?.let { w -> egl?.let { it.makeDefaultCurrent(); it.releaseSurface(w) } }
            egl?.release()
        } catch (t: Throwable) {
            VLog.w(TAG, "Releasing the preview failed: ${t.message}")
        }
        compositor = null
        window = null
        egl = null
        lastDrawn = null
    }

    private fun fail(message: String, t: Throwable) {
        VLog.e(TAG, message, t)
        _status.value = _status.value.copy(error = message)
    }

    private companion object {
        const val TAG = "PreviewRenderer"
        const val PREPARE_AHEAD_US = 700_000L
        const val RESIZE_REDRAW_MS = 48L
    }
}
