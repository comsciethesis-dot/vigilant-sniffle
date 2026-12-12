package com.vedit.engine.render.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.view.Surface

/**
 * One OpenGL ES 3 context (PRV-01). The config is recordable, so Part C can draw into an encoder's
 * input surface with the same context and the same [com.vedit.engine.render.Compositor].
 * Every call must come from the thread that created it.
 */
class EglCore {
    val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    val context: EGLContext
    private val pbuffer: EGLSurface

    init {
        check(display != EGL14.EGL_NO_DISPLAY) { "No EGL display" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed: 0x${Integer.toHexString(EGL14.eglGetError())}" }
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) && count[0] > 0) { "No RGBA8888 OpenGL ES 3 EGL config" }
        config = configs[0]!!
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "OpenGL ES 3 context not created: 0x${Integer.toHexString(EGL14.eglGetError())}" }
        pbuffer = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        makeCurrent(pbuffer)
    }

    /** The GL extensions of this context, read once it is current. */
    val extensions: Set<String> by lazy { (GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: "").split(' ').filter { it.isNotBlank() }.toSet() }

    /** GL_MAX_TEXTURE_SIZE; a driver answering nothing (0) gets the OpenGL ES 3.0 guaranteed minimum, 2048. */
    val maxTextureSize: Int by lazy {
        val n = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
        if (n > 0) n else 2048
    }

    fun createWindowSurface(surface: Surface): EGLSurface {
        val s = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(s != EGL14.EGL_NO_SURFACE) { "Window surface not created: 0x${Integer.toHexString(EGL14.eglGetError())}" }
        return s
    }

    /** An offscreen surface of [width]×[height] (parity tests, offscreen checks). */
    fun createPbufferSurface(width: Int, height: Int): EGLSurface {
        val s = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE), 0)
        check(s != EGL14.EGL_NO_SURFACE) { "Pbuffer surface not created: 0x${Integer.toHexString(EGL14.eglGetError())}" }
        return s
    }

    /** The size EGL reports for [surface] right now: the buffer actually drawn into. */
    fun surfaceSize(surface: EGLSurface): Pair<Int, Int> {
        val v = IntArray(1)
        EGL14.eglQuerySurface(display, surface, EGL14.EGL_WIDTH, v, 0)
        val w = v[0]
        EGL14.eglQuerySurface(display, surface, EGL14.EGL_HEIGHT, v, 0)
        return w to v[0]
    }

    fun makeCurrent(surface: EGLSurface) {
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed: 0x${Integer.toHexString(EGL14.eglGetError())}" }
    }

    /** Back to the internal 1×1 surface, so a window surface can be destroyed. */
    fun makeDefaultCurrent() = makeCurrent(pbuffer)

    fun swap(surface: EGLSurface): Boolean = EGL14.eglSwapBuffers(display, surface)

    /** For encoder surfaces (export): the timestamp the encoder gives this frame. */
    fun setPresentationTime(surface: EGLSurface, nanos: Long) = EGLExt.eglPresentationTimeANDROID(display, surface, nanos)

    fun releaseSurface(surface: EGLSurface) {
        EGL14.eglDestroySurface(display, surface)
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, pbuffer)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(display)
    }

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}
