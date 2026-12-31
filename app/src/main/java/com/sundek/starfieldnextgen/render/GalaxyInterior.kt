package com.sundek.starfieldnextgen.render

import android.opengl.GLES20 as GL
import com.sundek.starfieldnextgen.settings.StarfieldConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Far side of the same disk, seen from inside. Draw before near flybys. */
internal class GalaxyInterior {
    private val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).flip() }
    private var program = 0
    private var position = 0
    private var plane = 0
    private var core = 0
    private var light = 0
    private var noise = 0
    private var absorb = 0

    fun init() {
        program = createProgram(VERTEX, FRAGMENT)
        position = GL.glGetAttribLocation(program, "a_Position")
        plane = GL.glGetUniformLocation(program, "u_Plane")
        core = GL.glGetUniformLocation(program, "u_Core")
        light = GL.glGetUniformLocation(program, "u_Light")
        noise = GL.glGetUniformLocation(program, "u_Noise")
        absorb = GL.glGetUniformLocation(program, "u_Absorb")
    }

    fun draw(g: GalaxyFlight, config: StarfieldConfig, width: Int, height: Int, texture: Int) {
        val arm = g.crossing ?: return
        val strength = arm.light * (1f - arm.diskLight) * config.backgroundBrightness *
            min(1f, config.deepSkyAmount * 6f)
        if (strength < 0.002f || program == 0) return
        val scale = min(width, height).toFloat()
        val w = width / scale
        val h = height / scale
        val projected = g.projectedW(0f)
        val dust = config.dustAmount * g.kind.gas * strength
        val bulge = when (g.kind) {
            GalaxyKind.ELLIPTICAL -> 1.35f
            GalaxyKind.BARRED -> 1.12f
            GalaxyKind.SPIRAL -> 0.82f
            else -> 0.23f
        }
        GL.glUseProgram(program)
        GL.glActiveTexture(GL.GL_TEXTURE0)
        GL.glBindTexture(GL.GL_TEXTURE_2D, texture)
        GL.glUniform1i(noise, 0)
        GL.glUniform4f(plane, w, h, cos(g.axis), sin(g.axis))
        GL.glUniform4f(core, w * g.clipX(0f, 0f) / projected, h * g.clipY(0f, 0f) / projected,
            g.seed, arm.distance)
        GL.glUniform4f(light, strength * config.galacticPlaneStrength * g.kind.gas,
            strength * bulge, g.kind.warmth, dust)
        GL.glVertexAttribPointer(position, 2, GL.GL_FLOAT, false, 0, corners)
        GL.glEnableVertexAttribArray(position)
        GL.glBlendFunc(GL.GL_ONE, GL.GL_ONE)
        GL.glUniform1f(absorb, 0f)
        GL.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4)
        if (dust > 0.002f) {
            // A foreground dust lane transmits more red light than blue.
            GL.glBlendFunc(GL.GL_ZERO, GL.GL_SRC_COLOR)
            GL.glUniform1f(absorb, 1f)
            GL.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4)
        }
        GL.glDisableVertexAttribArray(position)
        GL.glBlendFunc(GL.GL_SRC_ALPHA, GL.GL_ONE)
    }

    fun release() {
        if (program != 0) GL.glDeleteProgram(program)
        program = 0
    }

    private companion object {
        const val VERTEX = """
            attribute vec2 a_Position;
            uniform vec4 u_Plane;
            uniform mediump vec4 u_Core;
            varying vec2 v_Disk;
            varying vec2 v_Center;
            void main() {
                vec2 screen = a_Position * u_Plane.xy;
                mat2 axes = mat2(u_Plane.z, -u_Plane.w, u_Plane.w, u_Plane.z);
                v_Disk = axes * screen;
                v_Center = axes * (screen - u_Core.xy);
                gl_Position = vec4(a_Position,0.0,1.0);
            }
        """
        const val FRAGMENT = """
            precision mediump float;
            varying vec2 v_Disk;
            varying vec2 v_Center;
            uniform sampler2D u_Noise;
            uniform vec4 u_Core;
            uniform vec4 u_Light;
            uniform float u_Absorb;
            void main() {
                vec2 uv = v_Disk * vec2(0.21,0.42) + vec2(u_Core.z, u_Core.z * 3.1);
                vec3 cloud = texture2D(u_Noise, uv + u_Core.w * vec2(0.013,0.005)).rgb;
                float thread = texture2D(u_Noise, uv * 3.3 + cloud.rg * 0.22 +
                                         u_Core.w * vec2(0.062,0.025)).b;
                float y = abs(v_Disk.y + (cloud.r - 0.5) * 0.29);
                if (u_Absorb > 0.5) {
                    float lane = exp(-y * 5.3) * smoothstep(0.22,0.76,cloud.g * 0.58 + thread * 0.42);
                    vec3 transmittance = exp(-vec3(2.5,4.0,5.5) * lane * u_Light.w);
                    gl_FragColor = vec4(transmittance,1.0);
                } else {
                    float band = (0.30 + thread * 0.45 + cloud.b * 0.74) *
                                 (exp(-y * 3.1) + 0.42 * exp(-y * 11.0));
                    float bulge = exp(-length(v_Center * vec2(1.5,2.2)));
                    vec3 tint = mix(vec3(0.62,0.73,1.0),vec3(1.0,0.81,0.64),u_Light.z);
                    gl_FragColor = vec4(tint * band * u_Light.x * 0.16 +
                        vec3(1.0,0.79,0.52) * (0.4 + cloud.r) * bulge * u_Light.y * 0.088, 0.0);
                }
            }
        """
    }
}
