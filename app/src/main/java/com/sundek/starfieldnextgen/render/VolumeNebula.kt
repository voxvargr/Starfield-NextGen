package com.sundek.starfieldnextgen.render

import android.opengl.GLES30 as GL
import java.nio.ByteBuffer
import java.util.Random

/** A single bounded ray march per cloud. The 3D lattice repeats in all three axes. */
internal class VolumeNebula {
    private val texture = IntArray(1)
    private var steps = 0
    var program = 0
        private set

    fun init() {
        program = createProgram(VERTEX, FRAGMENT)
        steps = GL.glGetUniformLocation(program, "u_Steps")
        val data = ByteArray(SIDE * SIDE * SIDE)
        Random(7258).nextBytes(data)
        val pixels = ByteBuffer.allocateDirect(data.size)
        pixels.put(data).flip()
        GL.glGenTextures(1, texture, 0)
        GL.glBindTexture(GL.GL_TEXTURE_3D, texture[0])
        GL.glTexParameteri(GL.GL_TEXTURE_3D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_3D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR)
        GL.glTexImage3D(GL.GL_TEXTURE_3D, 0, GL.GL_R8, SIDE, SIDE, SIDE, 0,
            GL.GL_RED, GL.GL_UNSIGNED_BYTE, pixels)
        GL.glBindTexture(GL.GL_TEXTURE_3D, 0)
        check(GL.glGetError() == GL.GL_NO_ERROR) { "Failed to allocate 3D cloud texture" }
    }

    fun bind(economical: Boolean) {
        GL.glBindTexture(GL.GL_TEXTURE_3D, texture[0])
        GL.glUniform1i(steps, if (economical) 7 else 12)
    }

    fun unbind() = GL.glBindTexture(GL.GL_TEXTURE_3D, 0)

    fun release() {
        GL.glDeleteTextures(1, texture, 0)
        if (program != 0) GL.glDeleteProgram(program)
    }

    private companion object {
        const val SIDE = 64
        const val VERTEX = """#version 310 es
            in vec2 a_Position;
            in vec2 a_Uv;
            in vec2 a_NoiseUv;
            in vec4 a_Color;
            out vec2 local;
            out vec2 direction;
            flat out vec3 origin;
            flat out vec4 dye;
            void main() {
                gl_Position = vec4(a_Position, 0.0, 1.0);
                direction = a_Position * vec2(0.24, 0.36);
                local = a_Uv * 2.0 - 1.0;
                vec2 offset = a_NoiseUv - a_Uv;
                origin = vec3(offset, offset.x - offset.y);
                dye = a_Color;
            }
        """
        const val FRAGMENT = """#version 310 es
            precision highp float;
            uniform highp sampler3D u_NoiseTexture;
            uniform int u_Steps;
            in vec2 local;
            in vec2 direction;
            flat in vec3 origin;
            flat in vec4 dye;
            out vec4 frag;
            float noiseAt(vec3 p) { return textureLod(u_NoiseTexture, p, 0.0).r; }
            void main() {
                // Intersect the perspective ray through the center plane with a unit sphere.
                vec3 ray = normalize(vec3(direction, 1.0));
                vec3 p = vec3(local, 0.0);
                p -= ray * dot(ray, p);
                float chord = 1.0 - dot(p,p);
                if (chord <= 0.0) discard;
                float radius = sqrt(chord);
                float ds = 2.0 * radius / float(u_Steps);
                p -= (radius - ds * 0.5) * ray;
                vec3 sum = vec3(0.0);
                float transmission = 1.0;
                for (int i = 0; i < u_Steps; i++) {
                    vec3 q = origin + p * vec3(0.078, 0.099, 0.042);
                    float base = noiseAt(q);
                    // Fold the finer layers along the large-scale density contours.
                    vec3 swirl = (base - 0.5) * vec3(0.044, -0.029, 0.016);
                    float ridges = 1.0 - abs(2.0 * noiseAt(q * 3.0 + swirl) - 1.0);
                    float field = base * 0.58 + ridges * 0.24
                                + noiseAt(q * 7.0 + swirl * 2.0) * 0.18;
                    float edge = 1.0 - smoothstep(0.10, 0.94, dot(p,p));
                    float density = edge * smoothstep(0.50, 0.76, field);
                    float opacity = 1.0 - exp(-ds * density * dye.a * 4.8);
                    // Look toward the key light for extinction. An embedded warm source
                    // also illuminates gas on the shadow side of dense filaments.
                    float key = 1.0 - 0.90 * noiseAt(q + vec3(-0.010,0.009,-0.012));
                    vec3 toLight = p - vec3(-0.26, 0.18, -0.04);
                    float embedded = 0.044 / (0.072 + dot(toLight,toLight));
                    vec3 lit = dye.rgb * mix(vec3(0.32,0.43,0.70), vec3(1.28,1.16,1.10), key);
                    lit += vec3(1.0,0.74,0.51) * embedded * (0.10 + ridges * 1.2);
                    sum += transmission * opacity * lit;
                    transmission *= 1.0 - opacity;
                    p += ray * ds;
                }
                float boundary = max(abs(local.x),abs(local.y));
                frag = vec4(sum, 1.0 - transmission) * (1.0 - smoothstep(0.87,1.0,boundary));
            }
        """
    }
}
