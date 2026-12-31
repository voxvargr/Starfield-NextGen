package com.sundek.starfieldnextgen.render

import android.opengl.GLES20 as GL
import com.sundek.starfieldnextgen.settings.StarfieldPrefs
import java.nio.ByteBuffer
import java.util.Random

/** Fainter stars between the bright arm associations. Positions stay on the GPU
 * so crossing a dense disk doesn't require rebuilding a large point list per frame. */
internal class ArmStarLayer {
    private val buffer = IntArray(1)
    private var program = 0
    private var sample = 0
    private var view = 0
    private var flight = 0

    fun init() {
        program = createProgram(VERTEX, STAR_FRAGMENT_SHADER)
        sample = GL.glGetAttribLocation(program, "a_Sample")
        view = GL.glGetUniformLocation(program, "u_View")
        flight = GL.glGetUniformLocation(program, "u_Flight")
        // Four normalized 16-bit values per star. Keep this independent of the
        // scene RNG so cloud positions and subsequent encounters stay unchanged.
        val bytes = ByteArray(StarfieldPrefs.MAX_STAR_COUNT * SAMPLES_PER_STAR * 8)
        Random(0x51a71L).nextBytes(bytes)
        val data = ByteBuffer.allocateDirect(bytes.size)
        data.put(bytes).flip()
        GL.glGenBuffers(1, buffer, 0)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, buffer[0])
        GL.glBufferData(GL.GL_ARRAY_BUFFER, bytes.size, data, GL.GL_STATIC_DRAW)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, 0)
    }

    fun draw(
        distance: Float, seed: Float, light: Float, starCount: Int,
        width: Int, height: Int, size: Float
    ) {
        if (light < 0.008f || starCount == 0 || program == 0) return
        val scale = minOf(width, height).toFloat() / GalaxyFlight.FOV
        GL.glUseProgram(program)
        GL.glUniform3f(view, scale / width, scale / height, size)
        GL.glUniform3f(flight, distance, seed, light)
        GL.glBlendFunc(GL.GL_SRC_ALPHA, GL.GL_ONE)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, buffer[0])
        GL.glEnableVertexAttribArray(sample)
        GL.glVertexAttribPointer(sample, 4, GL.GL_UNSIGNED_SHORT, true, 0, 0)
        GL.glDrawArrays(GL.GL_POINTS, 0, starCount * SAMPLES_PER_STAR)
        GL.glDisableVertexAttribArray(sample)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, 0)
    }

    fun release() {
        GL.glDeleteBuffers(1, buffer, 0)
        buffer[0] = 0
        if (program != 0) GL.glDeleteProgram(program)
        program = 0
    }

    private companion object {
        // Most of the volume is outside the frustum at any given instant.
        const val SAMPLES_PER_STAR = 10
        const val VERTEX = """
            attribute vec4 a_Sample;
            uniform vec3 u_View;
            uniform vec3 u_Flight;
            varying vec4 v_Color;
            void main() {
                // Translate the volume once per encounter. Only camera depth
                // varies with time, in the same disk radii as ArmField.
                vec3 p = fract(a_Sample.xyz + u_Flight.y * vec3(3.7, 5.3, 7.9));
                float z = u_Flight.x + p.z * 4.3 - 1.15;
                vec2 xy = (p.xy - 0.5) * 1.66 * u_View.xy;
                gl_Position = vec4(xy, z > 1.9 ? z + 1.0 : 0.06, z);
                float power = a_Sample.w * a_Sample.w;
                float fade = smoothstep(0.06, 0.25, z) * (1.0 - smoothstep(1.1, 1.9, z));
                gl_PointSize = clamp(u_View.z * (0.0034 + 0.0044 * power) / max(z, 0.12), 2.0, 12.0);
                float warm = smoothstep(0.55, 0.91, fract(a_Sample.w * 13.0));
                vec3 tint = mix(vec3(0.65, 0.80, 1.0), vec3(1.0, 0.88, 0.73), warm);
                v_Color = vec4(tint, u_Flight.z * fade * (0.48 + 0.76 * power));
            }
        """
    }
}
