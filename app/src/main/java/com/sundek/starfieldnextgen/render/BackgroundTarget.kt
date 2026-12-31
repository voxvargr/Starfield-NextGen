package com.sundek.starfieldnextgen.render

import android.opengl.GLES20
import android.util.Log
import java.nio.FloatBuffer

/** Optional half-resolution pass for soft scenery. The foreground always uses the window. */
internal class BackgroundTarget {
    private var texture = 0
    private var framebuffer = 0
    private var program = 0
    private var position = 0
    private var sampler = 0
    private var width = 0
    private var height = 0
    private var unavailable = false

    fun begin(windowWidth: Int, windowHeight: Int): Boolean {
        if (unavailable) return false
        val w = (windowWidth + 1) / 2
        val h = (windowHeight + 1) / 2
        if (w != width || h != height) {
            try {
                allocate(w, h)
            } catch (e: RuntimeException) {
                Log.w("BackgroundTarget", "Using the window for background rendering", e)
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                release()
                unavailable = true
                return false
            }
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer)
        GLES20.glViewport(0, 0, width, height)
        return true
    }

    private fun allocate(w: Int, h: Int) {
        if (program == 0) {
            program = createProgram(BACKDROP_VERTEX_SHADER, """
                precision mediump float;
                varying vec2 v_Uv;
                uniform sampler2D u_Scene;
                void main() { gl_FragColor = vec4(texture2D(u_Scene, v_Uv).rgb, 1.0); }
            """)
            position = GLES20.glGetAttribLocation(program, "a_Position")
            sampler = GLES20.glGetUniformLocation(program, "u_Scene")
            val id = IntArray(1)
            GLES20.glGenTextures(1, id, 0)
            texture = id[0]
            GLES20.glGenFramebuffers(1, id, 0)
            framebuffer = id[0]
            check(texture != 0 && framebuffer != 0)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D, texture, 0)
        check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE)
        width = w
        height = h
    }

    fun composite(windowWidth: Int, windowHeight: Int, quad: FloatBuffer, weight: Float) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, windowWidth, windowHeight)
        if (weight < 1f) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendColor(0f, 0f, 0f, weight)
            GLES20.glBlendFunc(GLES20.GL_CONSTANT_ALPHA, GLES20.GL_ONE_MINUS_CONSTANT_ALPHA)
        } else {
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(sampler, 0)
        quad.position(0)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 8, quad)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
    }

    fun release() {
        if (framebuffer != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
        if (texture != 0) GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
        if (program != 0) GLES20.glDeleteProgram(program)
        framebuffer = 0
        texture = 0
        program = 0
        width = 0
        height = 0
    }
}
