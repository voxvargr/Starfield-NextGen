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
    private var rank = 0
    private var view = 0
    private var flight = 0
    private var plane = 0

    fun init() {
        program = createProgram(VERTEX, STAR_FRAGMENT_SHADER)
        sample = GL.glGetAttribLocation(program, "a_Sample")
        rank = GL.glGetAttribLocation(program, "a_Rank")
        view = GL.glGetUniformLocation(program, "u_View")
        flight = GL.glGetUniformLocation(program, "u_Flight")
        plane = GL.glGetUniformLocation(program, "u_Plane")
        // Four normalized 16-bit values per star. Keep this independent of the
        // scene RNG so cloud positions and subsequent encounters stay unchanged.
        val data = ByteBuffer.allocateDirect(StarfieldPrefs.MAX_STAR_COUNT * STRIDE)
            .order(java.nio.ByteOrder.nativeOrder())
        val rng = Random(0x51a71L)
        repeat(StarfieldPrefs.MAX_STAR_COUNT) {
            data.putLong(rng.nextLong()).putShort(it.toShort())
        }
        data.flip()
        GL.glGenBuffers(1, buffer, 0)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, buffer[0])
        GL.glBufferData(GL.GL_ARRAY_BUFFER, data.capacity(), data, GL.GL_STATIC_DRAW)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, 0)
    }

    fun draw(
        distance: Float, seed: Float, light: Float, starCount: Int,
        width: Int, height: Int, size: Float,
        angle: Float = 0f, band: Float = 0f, kind: GalaxyKind = GalaxyKind.SPIRAL
    ): Int {
        if (light < 0.008f || starCount == 0 || program == 0) return 0
        val scale = minOf(width, height).toFloat() / GalaxyFlight.FOV
        GL.glUseProgram(program)
        GL.glUniform3f(view, scale / width, scale / height, size)
        GL.glUniform4f(flight, distance, seed, light, starCount.toFloat())
        GL.glUniform4f(plane, kotlin.math.cos(angle), kotlin.math.sin(angle),
            band * kind.gas, kind.warmth)
        GL.glBlendFunc(GL.GL_SRC_ALPHA, GL.GL_ONE)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, buffer[0])
        GL.glEnableVertexAttribArray(sample)
        GL.glVertexAttribPointer(sample, 4, GL.GL_UNSIGNED_SHORT, true, STRIDE, 0)
        GL.glEnableVertexAttribArray(rank)
        GL.glVertexAttribPointer(rank, 1, GL.GL_UNSIGNED_SHORT, false, STRIDE, 8)
        GL.glDrawArrays(GL.GL_POINTS, 0, starCount)
        GL.glDisableVertexAttribArray(sample)
        GL.glDisableVertexAttribArray(rank)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, 0)
        return starCount
    }

    fun release() {
        GL.glDeleteBuffers(1, buffer, 0)
        buffer[0] = 0
        if (program != 0) GL.glDeleteProgram(program)
        program = 0
    }

    private companion object {
        const val STRIDE = 10
        const val VERTEX = """
            attribute vec4 a_Sample;
            attribute float a_Rank;
            uniform vec3 u_View;
            uniform vec4 u_Flight;
            uniform vec4 u_Plane;
            varying vec4 v_Color;
            void main() {
                // Recycle each star behind the eye and beyond the far fade.
                // Shift its next position independently to avoid repeating the sky.
                vec3 p = fract(a_Sample.xyz + u_Flight.y * vec3(3.7, 5.3, 7.9));
                float travel = u_Flight.x + p.z * 4.3 - 1.15;
                float layer = floor(travel / 4.3);
                float z = travel - layer * 4.3;
                p.xy = fract(p.xy + layer * a_Sample.w * vec2(3.23, 7.47));
                // One candidate per density slot. Far stars move slowly,
                // while the same rays diverge much faster close to the eye.
                vec2 xy = (p.xy - 0.5) * 2.32;
                float selected = step(fract(a_Sample.w * 97.0), u_Plane.z * 0.85);
                xy.y *= 1.0 - selected * 0.79;
                xy = mat2(u_Plane.xy, vec2(-u_Plane.y,u_Plane.x)) * xy;
                gl_Position = vec4(xy * u_View.xy, 0.06, z);
                float power = a_Sample.w * a_Sample.w;
                float fade = smoothstep(0.06, 0.31, z) * (1.0 - smoothstep(3.2, 4.30, z));
                fade *= smoothstep(0.0, max(1.0, u_Flight.w * 0.12), u_Flight.w - a_Rank);
                gl_PointSize = clamp(u_View.z * (0.0058 + 0.0092 * power) / max(z,0.12), 2.2, 12.0);
                float warm = smoothstep(0.55, 0.91, fract(a_Sample.w * 13.0) + u_Plane.w * 0.78);
                vec3 tint = mix(vec3(0.68, 0.81, 1.0), vec3(1.0, 0.86, 0.67), warm);
                v_Color = vec4(tint, u_Flight.z * fade * (0.36 + 0.98 * power));
            }
        """
    }
}
