package com.vedit.engine.export

import com.vedit.engine.render.text.TextRenderer
import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import com.vedit.core.model.MediaItem
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.render.Compositor
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.RenderTarget
import com.vedit.engine.render.gl.EglCore
import com.vedit.engine.render.plan.DecodeBudget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10

/** The preview's own drawing, read back for comparison with exports and CPU references. */
object ParityHarness {
    /** What [Compositor.renderFrame] draws at [times] into a pbuffer of the canvas's size, as top-down ARGB bitmaps. */
    fun render(context: Context, media: Map<String, MediaItem>, canvas: Resolution, timeline: Timeline, times: List<Long>): List<Bitmap> {
        val w = canvas.width
        val h = canvas.height
        val callbacks = HandlerThread("ParityFrames").apply { start() }
        val egl = EglCore()
        val surface = egl.createPbufferSurface(w, h)
        val target = object : RenderTarget {
            override val width = w
            override val height = h
            override fun makeCurrent() = egl.makeCurrent(surface)
        }
        val c = Compositor(egl, context.contentResolver, Handler(callbacks.looper), DecodeBudget.FALLBACK, TextRenderer.get(context))
        c.project = RenderProject(media, canvas, emptyMap())
        try {
            return times.map { t ->
                val report = c.renderFrame(timeline, t, target, 1f)
                assertTrue("${report.problems}", report.problems.isEmpty())
                val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
                GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
                val px = IntArray(w * h)
                for (y in 0 until h) for (x in 0 until w) {
                    val i = ((h - 1 - y) * w + x) * 4 // GL rows start at the bottom
                    val r = buf.get(i).toInt() and 0xFF
                    val g = buf.get(i + 1).toInt() and 0xFF
                    val b = buf.get(i + 2).toInt() and 0xFF
                    px[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            }
        } finally {
            c.release()
            egl.makeDefaultCurrent(); egl.releaseSurface(surface); egl.release()
            callbacks.quitSafely()
        }
    }

    fun psnr(a: Bitmap, b: Bitmap): Double {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        var se = 0.0
        val pa = IntArray(a.width * a.height).also { a.getPixels(it, 0, a.width, 0, 0, a.width, a.height) }
        val pb = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        for (i in pa.indices) for (shift in intArrayOf(16, 8, 0)) {
            val d = ((pa[i] shr shift) and 0xFF) - ((pb[i] shr shift) and 0xFF)
            se += d * d
        }
        val mse = se / (pa.size * 3)
        return if (mse == 0.0) 99.0 else 10 * log10(255.0 * 255.0 / mse)
    }
}
