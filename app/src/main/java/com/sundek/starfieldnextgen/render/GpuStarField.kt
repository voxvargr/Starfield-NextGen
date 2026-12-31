package com.sundek.starfieldnextgen.render

import android.opengl.GLES31 as GL
import com.sundek.starfieldnextgen.settings.AstronomyStyle
import com.sundek.starfieldnextgen.settings.StarfieldConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** GPU-owned free stars. The CPU schedules lifetimes so systems can reuse the same slots
 * without synchronously reading particle positions back from the GPU. */
internal class GpuStarField(private val capacity: Int) {
    private val buffers = IntArray(4)
    private var compute = 0
    private var display = 0
    private val commands = stagingBuffer(16)
    private val seeds = stagingBuffer(STRIDE)
    private val birth = BooleanArray(capacity)
    private val expires = DoubleArray(capacity)
    private var distance = 0.0
    var count = 0
        private set

    private fun stagingBuffer(bytes: Int) = ByteBuffer.allocateDirect(capacity * bytes)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    fun init() {
        compute = createComputeProgram(COMPUTE)
        display = createProgram(VERTEX, FRAGMENT)
        GL.glGenBuffers(buffers.size, buffers, 0)
        for (i in buffers.indices) {
            GL.glBindBuffer(GL.GL_SHADER_STORAGE_BUFFER, buffers[i])
            GL.glBufferData(GL.GL_SHADER_STORAGE_BUFFER, capacity * if (i == 0) 16 else STRIDE,
                null, if (i < 2) GL.GL_STREAM_DRAW else GL.GL_DYNAMIC_COPY)
        }
        GL.glBindBuffer(GL.GL_SHADER_STORAGE_BUFFER, 0)
        check(GL.glGetError() == GL.GL_NO_ERROR) { "Failed to allocate GPU star buffers" }
    }

    fun release() {
        GL.glDeleteBuffers(buffers.size, buffers, 0)
        if (compute != 0) GL.glDeleteProgram(compute)
        if (display != 0) GL.glDeleteProgram(display)
    }

    fun begin() {
        commands.clear()
        seeds.clear()
        count = 0
    }

    fun reset(i: Int, free: Boolean, z: Float, speed: Float) {
        expires[i] = if (free) distance + z / speed else 0.0
        birth[i] = free
    }

    fun owns(i: Int) = expires[i] > 0.0
    fun expired(i: Int) = distance >= expires[i]

    /** Only fresh slots need a full seed. All other frames need just the slot and quality fade. */
    fun enqueue(i: Int, fade: Float): Boolean {
        val fresh = birth[i]
        val index = if (fresh) seeds.position() / 12 else -1
        commands.put(i.toFloat()).put(index.toFloat()).put(fade).put(0f)
        birth[i] = false
        count++
        return fresh
    }

    fun seed(x: Float, y: Float, z: Float, fade: Float, vx: Float, vy: Float, speed: Float,
             size: Float, r: Float, g: Float, b: Float, luminosity: Float) {
        seeds.put(x).put(y).put(z).put(fade)
        seeds.put(vx).put(vy).put(speed).put(size)
        seeds.put(r).put(g).put(b).put(luminosity)
    }

    private fun upload(index: Int, data: FloatBuffer) {
        if (data.position() == 0) return
        data.flip()
        GL.glBindBuffer(GL.GL_SHADER_STORAGE_BUFFER, buffers[index])
        GL.glBufferSubData(GL.GL_SHADER_STORAGE_BUFFER, 0, data.remaining() * 4, data)
    }

    fun draw(dt: Float, config: StarfieldConfig, aspect: Float, fov: Float, whiteCore: Float,
             trails: Boolean, lensX: Float, lensY: Float, influence: Float, core: Float) {
        val travel = dt * config.flightSpeed
        distance += travel
        if (count == 0) return
        upload(0, commands)
        upload(1, seeds)
        for (i in buffers.indices) GL.glBindBufferBase(GL.GL_SHADER_STORAGE_BUFFER, i, buffers[i])
        GL.glBindBuffer(GL.GL_SHADER_STORAGE_BUFFER, 0)
        val drift = when (config.astronomyStyle) {
            AstronomyStyle.CINEMATIC -> 1f
            AstronomyStyle.BALANCED -> 0.28f
            AstronomyStyle.STRICT -> 0.08f
        }
        val trailScale = when (config.astronomyStyle) {
            AstronomyStyle.CINEMATIC -> 1f
            AstronomyStyle.BALANCED -> 0.48f
            AstronomyStyle.STRICT -> 0.24f
        }
        val warm = config.starTemperature.coerceIn(0f, 1f)
        val cool = (-config.starTemperature).coerceIn(0f, 1f)
        GL.glUseProgram(compute)
        GL.glUniform1i(0, count)
        GL.glUniform4f(1, travel, dt * 0.42f, config.starDirectionDrift * drift, config.flightSpeed * 0.07f)
        GL.glUniform4f(2, fov * aspect, fov, if (config.glowEnabled) 1.18f else 0.88f,
            if (config.vignetteEnabled) 0.34f else 0f)
        val trailDepth = when (config.astronomyStyle) {
            AstronomyStyle.CINEMATIC -> 0.60f
            AstronomyStyle.BALANCED -> 0.22f
            AstronomyStyle.STRICT -> 0.15f
        }
        GL.glUniform4f(3, minOf(config.starMinBrightness, config.starMaxBrightness),
            maxOf(config.starMinBrightness, config.starMaxBrightness), trailScale, trailDepth)
        GL.glUniform3f(4, 1f + warm * 0.18f - cool * 0.04f, 1f + warm * 0.05f + cool * 0.03f,
            1f - warm * 0.10f + cool * 0.20f)
        GL.glUniform4f(5, lensX, lensY, influence, core)
        GL.glDispatchCompute((count + 63) / 64, 1, 1)
        GL.glMemoryBarrier(GL.GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT or GL.GL_SHADER_STORAGE_BARRIER_BIT)

        // ES 3.1 allows zero vertex-stage storage blocks. Consume the result as a VBO.
        GL.glUseProgram(display)
        GL.glUniform1f(1, whiteCore)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, buffers[3])
        for (i in 0..2) {
            GL.glEnableVertexAttribArray(i)
            GL.glVertexAttribPointer(i, 4, GL.GL_FLOAT, false, STRIDE, 16 * i)
        }
        if (trails) {
            GL.glUniform1i(0, 1)
            for (i in 0..2) GL.glVertexAttribDivisor(i, 1)
            GL.glDrawArraysInstanced(GL.GL_LINES, 0, 2, count)
            for (i in 0..2) GL.glVertexAttribDivisor(i, 0)
        }
        GL.glUniform1i(0, 0)
        GL.glDrawArrays(GL.GL_POINTS, 0, count)
        for (i in 0..2) GL.glDisableVertexAttribArray(i)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, 0)
    }

    private companion object {
        const val STRIDE = 48
        const val COMPUTE = """#version 310 es
            precision highp float;
            layout(local_size_x = 64) in;
            struct Star { vec4 posFade; vec4 velocitySize; vec4 colorLight; };
            struct Vertex { vec4 center; vec4 tint; vec4 trail; };
            layout(std430, binding=0) readonly buffer Commands { vec4 commands[]; };
            layout(std430, binding=1) readonly buffer Seeds { Star seeds[]; };
            layout(std430, binding=2) buffer State { Star stars[]; };
            layout(std430, binding=3) writeonly buffer OutputStars { Vertex vertices[]; };
            layout(location=0) uniform int count;
            layout(location=1) uniform vec4 motion;
            layout(location=2) uniform vec4 view;
            layout(location=3) uniform vec4 light;
            layout(location=4) uniform vec3 temperature;
            layout(location=5) uniform vec4 lens;

            vec3 projectStar(vec3 p) {
                vec2 xy = p.xy / (max(0.015, p.z) * view.xy);
                float gain = 1.0;
                if (lens.z > 0.0) {
                    vec2 offset = xy - lens.xy;
                    float d = max(length(offset), 0.003);
                    float k = max(0.0, 1.0 - d / lens.z);
                    xy += offset / d * lens.z * (0.10 + 0.20 * k) * k;
                    gain = d < lens.w * 1.05 ? 0.12 : 1.0 + k * 0.10;
                }
                return vec3(xy, gain * (1.0 - view.w * smoothstep(0.58, 1.40, length(xy))));
            }

            void main() {
                uint id = gl_GlobalInvocationID.x;
                if (id >= uint(count)) return;
                vec4 cmd = commands[id];
                int slot = int(cmd.x);
                Star p;
                if (cmd.y >= 0.0) p = seeds[int(cmd.y)];
                else p = stars[slot];
                vec3 velocity = vec3(p.velocitySize.xy * motion.z, -p.velocitySize.z);
                p.posFade.xyz += velocity * motion.x;
                p.posFade.w = min(1.0, p.posFade.w + motion.y);
                stars[slot] = p;
                float z = max(p.posFade.z, 0.0);
                vec3 head = projectStar(p.posFade.xyz);
                float proximity = 1.0 - smoothstep(0.0, light.w, z);
                vec3 tail = projectStar(p.posFade.xyz - velocity * motion.w * proximity);
                float fade = min(cmd.z * smoothstep(0.0, 1.0, p.posFade.w),
                    pow(clamp((1.88-z)/0.54, 0.0, 1.0), 1.35)) * smoothstep(0.0, 0.04, z);
                float exposure = mix(light.x, light.y, pow(clamp((1.28-z)/1.23, 0.0, 1.0), 1.18));
                float alpha = exposure * p.colorLight.w * fade * head.z;
                float size = p.velocitySize.w * (1.55 + 3.65 * inversesqrt(z + 0.18)) * view.z;
                float trail = (0.06 + 0.22 * clamp((0.62-z)/0.58, 0.0, 1.0)) * light.z * fade;
                trail *= proximity;
                vertices[id].center = vec4(head.xy, clamp(size, 0.58, 44.0), min(alpha, 1.0));
                vertices[id].tint = vec4(min(vec3(1.0), p.colorLight.rgb * temperature), trail * 0.55 * head.z);
                vertices[id].trail = vec4(tail.xy, trail * tail.z, 0.0);
            }
        """
        const val VERTEX = """#version 310 es
            layout(location=0) in vec4 center;
            layout(location=1) in vec4 tint;
            layout(location=2) in vec4 trail;
            layout(location=0) uniform highp int lines;
            out mediump vec4 color;
            void main() {
                bool tail = lines == 1 && gl_VertexID == 0;
                gl_Position = vec4(tail ? trail.xy : center.xy, 0.0, 1.0);
                gl_PointSize = center.z;
                color = vec4(tint.rgb, lines == 0 ? center.w : (tail ? trail.z : tint.a));
            }
        """
        const val FRAGMENT = """#version 310 es
            precision mediump float;
            layout(location=0) uniform highp int lines;
            layout(location=1) uniform float whiteCore;
            in vec4 color;
            out vec4 frag;
            void main() {
                if (lines == 1) { frag = color; return; }
                vec2 d = 2.0 * gl_PointCoord - 1.0;
                float r2 = dot(d,d);
                float core = exp(-8.5 * r2);
                float halo = exp(-3.4 * r2) * (1.0 - smoothstep(0.60, 1.0, r2));
                vec3 lit = mix(color.rgb, vec3(1.0), (0.16 + 0.80 * whiteCore) * core);
                frag = vec4(lit * (0.82 + 0.46 * core), color.a * (0.92 * core + 0.32 * halo));
            }
        """
    }
}
