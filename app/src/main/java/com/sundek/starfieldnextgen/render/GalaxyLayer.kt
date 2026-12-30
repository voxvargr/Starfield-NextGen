package com.sundek.starfieldnextgen.render

import android.opengl.GLES20
import com.sundek.starfieldnextgen.settings.AstronomyStyle
import com.sundek.starfieldnextgen.settings.StarfieldConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Small, slow layer between the distant specks and the passing clouds. */
internal class GalaxyLayer(private val random: Random) {
    private class Galaxy {
        var depth = 1f
        var speed = 0f
        var x = 0f
        var y = 0f
        var radius = 0f
        var inclination = 0f
        var rotation = 0f
        var seed = 0f
        var brightness = 0f
    }

    private val galaxies = Array(6) { index ->
        Galaxy().apply {
            reset(this, index)
            depth = 0.54f + (index * 0.31f) % 0.45f
        }
    }
    private val buffer = ByteBuffer.allocateDirect(galaxies.size * 6 * 7 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var program = 0
    private var position = 0
    private var local = 0
    private var params = 0
    private var noise = 0
    var visible = 0
        private set

    private fun reset(g: Galaxy, index: Int) {
        // Only one slot approaches closely. All paths expand about the same vanishing point.
        val close = index == 0
        // Stagger the opening composition. Later flybys can arrive from any direction.
        val angle = if (g.speed == 0f) (index + random.nextFloat() * 0.65f) * 1.0472f
            else random.nextFloat() * 6.283185f
        val distance = if (close) 0.16f + random.nextFloat() * 0.08f else 0.23f + 0.32f * random.nextFloat()
        g.x = cos(angle) * distance
        g.y = sin(angle) * distance
        g.depth = 1f
        g.speed = 0.009f + random.nextFloat() * 0.005f
        g.radius = if (close) 0.132f else 0.03f + random.nextFloat() * 0.052f
        g.inclination = if (index % 3 == 1) 0.24f else 0.56f + random.nextFloat() * 0.41f
        g.rotation = random.nextFloat() * 6.283185f
        g.seed = random.nextFloat()
        g.brightness = if (close) 1f else 0.52f + random.nextFloat() * 0.35f
    }

    fun init() {
        program = createProgram(VERTEX, FRAGMENT)
        position = GLES20.glGetAttribLocation(program, "a_Position")
        local = GLES20.glGetAttribLocation(program, "a_Local")
        params = GLES20.glGetAttribLocation(program, "a_Params")
        noise = GLES20.glGetUniformLocation(program, "u_Noise")
    }

    fun draw(dt: Float, config: StarfieldConfig, width: Int, height: Int, texture: Int) {
        visible = 0
        if (program == 0 || config.deepSkyAmount <= 0f || config.backgroundBrightness <= 0f) return
        buffer.clear()
        val style = when (config.astronomyStyle) {
            AstronomyStyle.CINEMATIC -> 1f
            AstronomyStyle.BALANCED -> 0.45f
            AstronomyStyle.STRICT -> 0.12f
        }
        val travel = dt * style * (config.flightSpeed / 0.32f)
        val size = min(width, height).toFloat()
        for (i in galaxies.indices) {
            val weight = (config.deepSkyAmount * galaxies.size - i).coerceIn(0f, 1f)
            if (weight <= 0f) break
            val g = galaxies[i]
            g.depth -= g.speed * travel
            if (g.depth <= 0.12f) reset(g, i)
            val x = g.x / g.depth
            val y = g.y / g.depth
            val radius = g.radius / g.depth
            val rx = radius * size / width
            val ry = radius * size / height
            if (kotlin.math.abs(x) > 1f + rx || kotlin.math.abs(y) > 1f + ry) continue
            val fade = min((1f - g.depth) / 0.16f, (g.depth - 0.12f) / 0.15f).coerceIn(0f, 1f)
            val alpha = weight * g.brightness * fade * fade * (3f - 2f * fade) *
                config.backgroundBrightness * (0.54f + 0.34f * config.deepSkyAmount)
            val c = cos(g.rotation)
            val s = sin(g.rotation)
            for (corner in CORNERS) {
                val u = if (corner and 1 == 0) -1f else 1f
                val v = if (corner and 2 == 0) -1f else 1f
                buffer.put(x + rx * (u * c - v * s * g.inclination))
                buffer.put(y + ry * (u * s + v * c * g.inclination))
                buffer.put(u).put(v).put(g.seed).put(g.inclination).put(alpha)
            }
            visible++
        }
        if (visible == 0) return
        buffer.flip()
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(noise, 0)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        bind(position, 0, 2)
        bind(local, 2, 2)
        bind(params, 4, 3)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, visible * 6)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(local)
        GLES20.glDisableVertexAttribArray(params)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    private fun bind(handle: Int, offset: Int, count: Int) {
        buffer.position(offset)
        GLES20.glVertexAttribPointer(handle, count, GLES20.GL_FLOAT, false, 28, buffer)
        GLES20.glEnableVertexAttribArray(handle)
    }

    fun release() {
        if (program != 0) GLES20.glDeleteProgram(program)
        program = 0
    }

    private companion object {
        val CORNERS = intArrayOf(0, 1, 3, 0, 3, 2)
        const val VERTEX = """
            attribute vec2 a_Position;
            attribute vec2 a_Local;
            attribute vec3 a_Params;
            varying vec2 v_Local;
            varying vec3 v_Params;
            void main() {
                gl_Position = vec4(a_Position, 0.0, 1.0);
                v_Local = a_Local;
                v_Params = a_Params;
            }
        """
        const val FRAGMENT = """
            precision mediump float;
            varying vec2 v_Local;
            varying vec3 v_Params;
            uniform sampler2D u_Noise;
            void main() {
                vec2 p = v_Local;
                float r = length(p);
                if (r >= 1.0) discard;
                float seed = v_Params.x;
                vec3 clouds = texture2D(u_Noise, p * 0.52 + vec2(seed, seed * 3.1)).rgb;
                float theta = atan(p.y, p.x + 0.0001);
                float twist = log(0.14 + r) * (3.3 + seed * 1.75);
                float phase = theta + twist + seed * 6.28 + (clouds.r - 0.5) * 1.7;
                float arm = pow(0.5 + 0.5 * cos(phase * 2.0), 3.0);
                float lanes = smoothstep(0.20, 0.74, clouds.g + 0.16 * sin(phase * 4.0));
                float edgeOn = 1.0 - smoothstep(0.26, 0.53, v_Params.y);
                float lane = (1.0 - smoothstep(0.01, 0.19, abs(p.y + 0.16 * (clouds.r - 0.5)))) * edgeOn;
                float disk = exp(-2.65 * r) * (1.0 - smoothstep(0.55, 1.0, r));
                float bulge = exp(-12.0 * r);
                float knots = smoothstep(0.62, 0.88, clouds.b);
                vec3 blue = mix(vec3(0.36,0.55,0.98), vec3(0.86,0.58,0.78), seed);
                vec3 light = vec3(1.0,0.82,0.60) * (bulge + 0.23 * disk);
                light += blue * disk * (0.26 + arm * (0.65 + 1.7 * knots)) * (0.28 + lanes);
                gl_FragColor = vec4(light * (1.0 - 0.84 * lane), v_Params.z);
            }
        """
    }
}
