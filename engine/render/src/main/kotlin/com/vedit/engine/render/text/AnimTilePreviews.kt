package com.vedit.engine.render.text

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.opengl.GLES30
import android.util.LruCache
import com.vedit.core.model.VLog
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.transition.TransitionRegistry
import com.vedit.core.model.text.anim.AnimTab
import com.vedit.core.model.text.anim.PieceUnit
import com.vedit.core.model.text.anim.TextAnimPresets
import com.vedit.core.model.text.anim.TextAnimation
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.Transform3D
import com.vedit.core.model.visual.VisualGeometry
import com.vedit.engine.render.effects.EffectTileScene
import com.vedit.engine.render.gl.EglCore
import com.vedit.engine.render.gl.RenderTexture
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext

/** A tile's moving picture: [frames] shown [frameMs] apart, in a loop. One frame for None. */
class TileFrames(val frames: List<Bitmap>, val frameMs: Long)

/** Where the Effects panel and Effects Studio get effect tiles from (the GPU renderer in the app, a stand-in in tests). */
interface EffectTileSource {
    /** The moving tile of effect [effectId]; [large] for Effects Studio. Throws if it can't be drawn. */
    suspend fun effectFrames(effectId: String, large: Boolean = false): TileFrames
}

/** Where the Transitions panel gets its tiles from (the GPU renderer in the app, a stand-in in tests). */
interface TransitionTileSource {
    /** The moving tile of transition [typeId] with its default settings. Throws if it can't be drawn. */
    suspend fun transitionFrames(typeId: String): TileFrames
}

/** Where the Animations panel gets its tile previews from (the GPU renderer in the app, a stand-in in tests). */
interface AnimTileSource {
    /** The tile of preset [presetId] ([tab]'s None when null). Throws if it can't be drawn. */
    suspend fun frames(presetId: String?, tab: AnimTab): TileFrames
}

/**
 * The panel's tile previews (TXT-07): "ABC123" ("ABC 123" for word and caption presets, which need two words)
 * animated by each preset, drawn by the same [AnimatedTextDrawer] as Compositor.renderFrame, on its own GL
 * context and thread, read back into small bitmaps and cached (least recently used beyond [maxBytes]). Tiles
 * ask only while they are on screen, so off-screen tiles cost nothing. The same renderer, thread and cache draw
 * the effect tiles (FX-03): the built-in sample scene with each effect ([EffectTileScene]).
 */
class AnimTilePreviews(private val renderer: TextRenderer, private val maxBytes: Int = 48 * 1024 * 1024) : AnimTileSource, EffectTileSource, TransitionTileSource {
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "anim-tiles").apply { isDaemon = true } }
    private val dispatcher = thread.asCoroutineDispatcher()
    private val cache = object : LruCache<String, TileFrames>(maxBytes) {
        override fun sizeOf(key: String, value: TileFrames): Int = value.frames.sumOf { it.byteCount }
    }
    private var gl: Gl? = null

    private class Gl(renderer: TextRenderer) {
        val egl = EglCore()
        val drawer = AnimatedTextDrawer(renderer)
        val target = RenderTexture(WIDTH, HEIGHT)
        val pixels: ByteBuffer = ByteBuffer.allocateDirect(LARGE_WIDTH * LARGE_HEIGHT * 4).order(ByteOrder.nativeOrder())
        val small by lazy { EffectTileScene(WIDTH, HEIGHT) }
        val large by lazy { EffectTileScene(LARGE_WIDTH, LARGE_HEIGHT) }
    }

    override suspend fun effectFrames(effectId: String, large: Boolean): TileFrames {
        val key = "fx:$effectId:$large"
        cache.get(key)?.let { return it }
        return withContext(dispatcher) {
            cache.get(key) ?: renderEffect(effectId, large).also { cache.put(key, it) }
        }
    }

    private suspend fun renderEffect(effectId: String, large: Boolean): TileFrames {
        val def = EffectRegistry.byId(effectId) ?: error("Unknown effect $effectId")
        val g = gl ?: Gl(renderer).also { gl = it }
        g.egl.makeDefaultCurrent()
        val scene = if (large) g.large else g.small
        val w = if (large) LARGE_WIDTH else WIDTH
        val h = if (large) LARGE_HEIGHT else HEIGHT
        val count = (EFFECT_LOOP_US / FRAME_US).toInt()
        val frames = ArrayList<Bitmap>(count)
        for (i in 0 until count) {
            coroutineContext.ensureActive()
            scene.draw(def, i * FRAME_US, EFFECT_LOOP_US, SEED)
            frames += readBack(g, w, h, flip = true)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return TileFrames(frames, FRAME_US / 1000)
    }

    override suspend fun transitionFrames(typeId: String): TileFrames {
        val key = "tr:$typeId"
        cache.get(key)?.let { return it }
        return withContext(dispatcher) {
            cache.get(key) ?: renderTransition(typeId).also { cache.put(key, it) }
        }
    }

    /**
     * A transition tile (FX-08): the sample scene, then the transition into the same scene seen through Neon Edges,
     * drawn by the compositor's [com.vedit.engine.render.transitions.TransitionRenderer]; it holds a moment at each end.
     */
    private suspend fun renderTransition(typeId: String): TileFrames {
        val def = TransitionRegistry.byId(typeId) ?: error("Unknown transition $typeId")
        val g = gl ?: Gl(renderer).also { gl = it }
        g.egl.makeDefaultCurrent()
        val count = (EFFECT_LOOP_US / FRAME_US).toInt()
        val frames = ArrayList<Bitmap>(count)
        for (i in 0 until count) {
            coroutineContext.ensureActive()
            val t = i * FRAME_US
            val x = ((t - TILE_HOLD_US).toDouble() / (EFFECT_LOOP_US - 2 * TILE_HOLD_US)).coerceIn(0.0, 1.0)
            g.small.drawTransition(def, x, t)
            frames += readBack(g, WIDTH, HEIGHT, flip = true)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return TileFrames(frames, FRAME_US / 1000)
    }

    /** The bound buffer as a bitmap; [flip] turns GL's bottom row 0 into the bitmap's top row. */
    private fun readBack(g: Gl, w: Int, h: Int, flip: Boolean): Bitmap {
        g.pixels.clear()
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, g.pixels)
        g.pixels.rewind()
        val argb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        argb.copyPixelsFromBuffer(g.pixels)
        val upright = if (!flip) argb else Bitmap.createBitmap(argb, 0, 0, w, h, Matrix().apply { preScale(1f, -1f) }, false).also { argb.recycle() }
        return upright.copy(Bitmap.Config.RGB_565, false).also { upright.recycle() }
    }

    override suspend fun frames(presetId: String?, tab: AnimTab): TileFrames {
        val key = "${tab.name}:${presetId ?: "none"}"
        cache.get(key)?.let { return it }
        return withContext(dispatcher) {
            cache.get(key) ?: render(presetId, tab).also { cache.put(key, it) }
        }
    }

    private suspend fun render(presetId: String?, tab: AnimTab): TileFrames {
        val g = gl ?: Gl(renderer).also { gl = it }
        val preset = TextAnimPresets.byId(presetId)
        val anim = if (preset == null) TextAnimation() else when (tab) {
            AnimTab.IN -> TextAnimation(inId = preset.id, inUs = TRANSITION_US)
            AnimTab.OUT -> TextAnimation(outId = preset.id, outUs = TRANSITION_US)
            AnimTab.LOOP -> TextAnimation(loopId = preset.id)
            AnimTab.CAPTIONS -> TextAnimation(captionId = preset.id)
        }
        val twoWords = preset != null && (preset.unit == PieceUnit.WORD || preset.tab == AnimTab.CAPTIONS)
        val spec = TextSpec(if (twoWords) "ABC 123" else "ABC123", STYLE, TextRenderer.wrapWidth(WIDTH, HEIGHT))
        // In: plays, then holds the normal look; Out: holds, then plays and stays gone a moment.
        val durationUs = when (tab) { AnimTab.IN, AnimTab.OUT -> TRANSITION_US + HOLD_US; else -> LOOP_US }
        val count = if (preset == null) 1 else (durationUs / FRAME_US).toInt()
        val block = renderer.block(spec)
        val k = TextRenderer.canvasScale(WIDTH, HEIGHT)
        val geo = VisualGeometry.box(block.width * k, block.height * k, WIDTH, HEIGHT, ClipVisual())
        // Flipped vertically, so row 0 read back is the top of the tile.
        val base = Transform3D.multiply(Transform3D.scale(1.0, -1.0), AnimatedTextGeometry.base(geo, block.width.toDouble(), block.height.toDouble(), ClipVisual(), WIDTH, HEIGHT))
        val frames = ArrayList<Bitmap>(count)
        g.egl.makeDefaultCurrent()
        for (i in 0 until count) {
            coroutineContext.ensureActive()
            val t = when (tab) { AnimTab.OUT -> (i * FRAME_US + HOLD_US / 2).coerceAtMost(durationUs - 1); else -> i * FRAME_US }
            val a = g.drawer.evaluate(spec, anim, t, durationUs, SEED, WIDTH, HEIGHT, always = true)!!
            g.target.bind()
            GLES30.glClearColor(BG_R, BG_G, BG_B, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            g.drawer.draw(a, base, k.toFloat(), g.egl.maxTextureSize)
            frames += readBack(g, WIDTH, HEIGHT, flip = false)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return TileFrames(frames, FRAME_US / 1000)
    }

    companion object {
        const val WIDTH = 180
        const val HEIGHT = 120
        /** Effects Studio's larger tiles. */
        const val LARGE_WIDTH = 360
        const val LARGE_HEIGHT = 240
        /** Effect tiles loop over this long (Slow Zoom runs once through). */
        private const val EFFECT_LOOP_US = 2_400_000L
        private const val FRAME_US = 1_000_000L / 15
        /** Transition tiles show each picture still for this long at the loop's ends. */
        private const val TILE_HOLD_US = 400_000L
        private const val TRANSITION_US = 800_000L
        private const val HOLD_US = 600_000L
        private const val LOOP_US = 2_400_000L
        private const val SEED = 1234
        /** The tile's background, #2C2C2C. */
        private const val BG_R = 0x2C / 255f
        private const val BG_G = 0x2C / 255f
        private const val BG_B = 0x2C / 255f
        private val STYLE = TextStyle(size = 300.0, bold = true, color = 0xFFFFFFFF)

        @Volatile private var shared: AnimTilePreviews? = null

        /** The app's one tile renderer. */
        fun get(context: Context): AnimTilePreviews = shared ?: synchronized(this) {
            shared ?: AnimTilePreviews(TextRenderer.get(context)).also { shared = it; VLog.i("AnimTiles", "Tile previews ready") }
        }
    }
}
