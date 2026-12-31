package com.sundek.starfieldnextgen.render

import android.opengl.GLES20
import android.opengl.GLES31
import android.util.Log

internal fun createProgram(vertexSource: String, fragmentSource: String): Int {
    val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
    val fragmentShader = try {
        compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
    } catch (error: RuntimeException) {
        GLES20.glDeleteShader(vertexShader)
        throw error
    }
    return linkShaders(vertexShader, fragmentShader)
}

internal fun createComputeProgram(source: String) =
    linkShaders(compileShader(GLES31.GL_COMPUTE_SHADER, source))

private fun linkShaders(vararg shaders: Int): Int {
    val program = GLES20.glCreateProgram()
    for (shader in shaders) GLES20.glAttachShader(program, shader)
    GLES20.glLinkProgram(program)
    val linkStatus = IntArray(1)
    GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
    for (shader in shaders) GLES20.glDeleteShader(shader)
    if (linkStatus[0] == 0) {
        val log = GLES20.glGetProgramInfoLog(program)
        GLES20.glDeleteProgram(program)
        Log.e("StarfieldGL", "Program link failed: $log")
        throw RuntimeException("OpenGL program link failed: $log")
    }
    return program
}

private fun compileShader(type: Int, source: String): Int {
    val shader = GLES20.glCreateShader(type)
    GLES20.glShaderSource(shader, source)
    GLES20.glCompileShader(shader)
    val compileStatus = IntArray(1)
    GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0)
    if (compileStatus[0] == 0) {
        val log = GLES20.glGetShaderInfoLog(shader)
        GLES20.glDeleteShader(shader)
        Log.e("StarfieldGL", "Shader compile failed: $log")
        throw RuntimeException("OpenGL shader compile failed: $log")
    }
    return shader
}
