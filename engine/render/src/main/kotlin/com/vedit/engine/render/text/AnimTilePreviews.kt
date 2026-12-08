package com.vedit.engine.render.text

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import android.util.LruCache
import com.vedit.core.model.VLog
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.text.anim.AnimTab
import com.vedit.core.model.text.anim.PieceUnit
import com.vedit.core.model.text.anim.TextAnimPresets
import com.vedit.core.model.text.anim.TextAnimation
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.Transform3D
import com.vedit.core.model.visual.VisualGeometry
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

/** Where the Animations panel gets its tile previews from (the GPU renderer in the app, a stand-in in tests). */
interface AnimTileSource {
    /** The tile of preset [presetId] ([tab]'s None when null). Throws if it can't be drawn. */
    suspend fun frames(presetId: String?, tab: AnimTab): TileFrames
}

/**
 * The panel's tile previews (TXT-07): "ABC123" ("ABC 123" for word and caption presets, which need two words)
 * animated by each preset, drawn by the same [AnimatedTextDrawer] as Compositor.renderFrame, on its own GL
 * context and thread, read back into small bitmaps and cached (least recently used beyond [maxBytes]). Tiles
 * ask only while they are on screen, so off-screen tiles cost nothing.
 */
class AnimTilePreviews(private val renderer: TextRenderer, private val maxBytes: Int = 48 * 1024 * 1024) : AnimTileSource {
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
        val pixels: ByteBuffer = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4).order(ByteOrder.nativeOrder())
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
            g.pixels.clear()
            GLES30.glReadPixels(0, 0, WIDTH, HEIGHT, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, g.pixels)
            g.pixels.rewind()
            val argb = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            argb.copyPixelsFromBuffer(g.pixels)
            frames += argb.copy(Bitmap.Config.RGB_565, false).also { argb.recycle() }
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return TileFrames(frames, FRAME_US / 1000)
    }

    companion object {
        const val WIDTH = 180
        const val HEIGHT = 120
        private const val FRAME_US = 1_000_000L / 15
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
