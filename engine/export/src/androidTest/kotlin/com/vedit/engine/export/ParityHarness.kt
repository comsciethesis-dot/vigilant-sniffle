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
import com.vedit.core.model.proxy.ProxyRef
import com.vedit.engine.render.Compositor
import com.vedit.engine.render.FrameReport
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
    fun render(
        context: Context,
        media: Map<String, MediaItem>,
        canvas: Resolution,
        timeline: Timeline,
        times: List<Long>,
        lutDir: java.io.File? = null,
        /** Preview-only proxies (PRV-08). */
        proxies: Map<String, ProxyRef> = emptyMap(),
        /** The project's canvas colour (PRJ-22). Before the two lambdas, so a trailing lambda is still [after]. */
        background: Int = 0xFF000000.toInt(),
        /** True when a test expects the frame to report problems (it then checks them itself, through [after]). */
        allowProblems: Boolean = false,
        /** Set up the compositor before drawing (for example its render scale, PRV-07). */
        configure: (Compositor) -> Unit = {},
        /** Runs after each frame is read back (for example a memory trim, QA-04); receives that frame's report. */
        after: (Compositor, FrameReport) -> Unit = { _, _ -> },
    ): List<Bitmap> {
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
        c.project = RenderProject(media, canvas, emptyMap(), lutDir, proxies, background)
        configure(c)
        try {
            return times.map { t ->
                val report = c.renderFrame(timeline, t, target, 1f)
                if (!allowProblems) assertTrue("${report.problems}", report.problems.isEmpty())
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
                after(c, report)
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

    /**
     * PSNR over what an H.264 4:2:0 export can hold: BT.709 luma at full size and Cb, Cr averaged over 2×2 blocks,
     * for both pictures, all samples weighted equally (the usual YUV 4:2:0 PSNR). Per-pixel colour detail, such as
     * RGB Split's red and blue fringes on fine lines, is lost by chroma subsampling in every export, so plain RGB
     * PSNR scores it as a mismatch; this measure still drops well below 30 dB when the picture itself differs.
     */
    fun psnrYuv420(a: Bitmap, b: Bitmap): Double {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        val w = a.width
        val h = a.height
        val pa = IntArray(w * h).also { a.getPixels(it, 0, w, 0, 0, w, h) }
        val pb = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
        val cw = (w + 1) / 2
        val ch = (h + 1) / 2
        val cbA = DoubleArray(cw * ch); val crA = DoubleArray(cw * ch)
        val cbB = DoubleArray(cw * ch); val crB = DoubleArray(cw * ch)
        val n = IntArray(cw * ch)
        var se = 0.0
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val k = (y / 2) * cw + x / 2
            val ya = luma(pa[i]); val yb = luma(pb[i])
            se += (ya - yb) * (ya - yb)
            cbA[k] += ((pa[i] and 0xFF) - ya) / 1.8556; crA[k] += (((pa[i] shr 16) and 0xFF) - ya) / 1.5748
            cbB[k] += ((pb[i] and 0xFF) - yb) / 1.8556; crB[k] += (((pb[i] shr 16) and 0xFF) - yb) / 1.5748
            n[k]++
        }
        for (k in n.indices) {
            val dcb = (cbA[k] - cbB[k]) / n[k]
            val dcr = (crA[k] - crB[k]) / n[k]
            se += dcb * dcb + dcr * dcr
        }
        val mse = se / (w * h + 2 * cw * ch)
        return if (mse == 0.0) 99.0 else 10 * log10(255.0 * 255.0 / mse)
    }

    private fun luma(p: Int): Double =
        0.2126 * ((p shr 16) and 0xFF) + 0.7152 * ((p shr 8) and 0xFF) + 0.0722 * (p and 0xFF)
}
