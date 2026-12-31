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
                // a_NoiseUv is one fixed seed shared by every corner of this volume.
                float angle = 6.283185 * a_NoiseUv.y;
                float c = cos(angle);
                float s = sin(angle);
                mat2 basis = mat2(c, s, -s, c);
                direction = basis * (a_Position * vec2(0.16, 0.23));
                local = basis * (a_Uv * 2.0 - 1.0);
                origin = vec3(a_NoiseUv, a_NoiseUv.x - a_NoiseUv.y);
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
                    vec3 q = origin + p * vec3(0.076, 0.101, 0.042);
                    float base = noiseAt(q);
                    float detail = noiseAt(q * 2.7 + vec3(0.036,-0.033,0.017) * base);
                    float fine = noiseAt(q * 8.0 + vec3(-0.030,0.041,0.019) * detail);
                    float field = 0.51 * base + 0.31 * detail + 0.18 * fine;
                    // A diffuse envelope remains between the brighter filaments.
                    float ridge = 1.0 - smoothstep(0.0, 0.095, abs(field - 0.64));
                    float envelope = smoothstep(0.22, 0.84, field);
                    float edge = 1.0 - smoothstep(0.025, 0.95, dot(p,p) + 0.52 * p.y * p.y);
                    float density = edge * (0.050 + envelope * (0.31 + 0.89 * ridge));
                    float opacity = 1.0 - exp(-ds * density * dye.a * 3.55);
                    // Look toward the key light for extinction. An embedded warm source
                    // also illuminates gas on the shadow side of dense filaments.
                    float key = 1.0 - 0.72 * noiseAt(q + vec3(-0.010,0.009,-0.012));
                    vec3 toLight = p - vec3(0.72 * (origin.x - 0.5), 0.12, -0.04);
                    float embedded = 0.022 / (0.048 + dot(toLight,toLight));
                    vec3 lit = dye.rgb * mix(vec3(0.44,0.55,0.82), vec3(1.17,1.08,1.10), key);
                    lit += vec3(0.96,0.81,0.71) * (embedded + 0.10 * fine) * (0.22 + ridge);
                    sum += transmission * opacity * lit;
                    transmission *= 1.0 - opacity;
                    p += ray * ds;
                }
                frag = vec4(sum, 1.0 - transmission) * (1.0 - smoothstep(0.74,1.0,dot(local,local)));
            }
        """
    }
}
