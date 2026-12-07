package com.vedit.engine.render.gl

import android.opengl.GLES11Ext
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** A compiled shader program that draws one textured quad (a layer) onto the canvas. */
internal class LayerProgram(fragment: String, private val textureTarget: Int) {
    private val program: Int = link(Shaders.VERTEX, fragment)
    private val aPos = GLES30.glGetAttribLocation(program, "aPos")
    private val uRect = GLES30.glGetUniformLocation(program, "uRect")
    private val uTexMatrix = GLES30.glGetUniformLocation(program, "uTexMatrix")
    private val uTex = GLES30.glGetUniformLocation(program, "uTex")
    private val uTransfer = GLES30.glGetUniformLocation(program, "uTransfer")
    private val uFullRange = GLES30.glGetUniformLocation(program, "uFullRange")

    /**
     * Draws [texture] into the NDC rectangle [left], [top], [right], [bottom]; [texMatrix] maps the
     * quad's (x right, y down) unit coordinates to texture coordinates.
     */
    fun draw(texture: Int, left: Float, top: Float, right: Float, bottom: Float, texMatrix: FloatArray, transfer: Int = 0, fullRange: Boolean = false) {
        GLES30.glUseProgram(program)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(textureTarget, texture)
        GLES30.glUniform1i(uTex, 0)
        GLES30.glUniform4f(uRect, left, top, right, bottom)
        GLES30.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0)
        if (uTransfer >= 0) GLES30.glUniform1i(uTransfer, transfer)
        if (uFullRange >= 0) GLES30.glUniform1i(uFullRange, if (fullRange) 1 else 0)
        GLES30.glEnableVertexAttribArray(aPos)
        GLES30.glVertexAttribPointer(aPos, 2, GLES30.GL_FLOAT, false, 0, QUAD)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(aPos)
        GLES30.glBindTexture(textureTarget, 0)
    }

    fun release() = GLES30.glDeleteProgram(program)

    companion object {
        private val QUAD: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)); position(0) }

        fun external(fragment: String) = LayerProgram(fragment, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        fun texture2d(fragment: String) = LayerProgram(fragment, GLES30.GL_TEXTURE_2D)

        private fun compile(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(shader)
                GLES30.glDeleteShader(shader)
                throw IllegalStateException("Shader compile failed: $log")
            }
            return shader
        }

        private fun link(vertex: String, fragment: String): Int {
            val vs = compile(GLES30.GL_VERTEX_SHADER, vertex)
            val fs = compile(GLES30.GL_FRAGMENT_SHADER, fragment)
            val program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vs)
            GLES30.glAttachShader(program, fs)
            GLES30.glLinkProgram(program)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES30.glGetProgramInfoLog(program)
                GLES30.glDeleteProgram(program)
                throw IllegalStateException("Shader link failed: $log")
            }
            return program
        }
    }
}
