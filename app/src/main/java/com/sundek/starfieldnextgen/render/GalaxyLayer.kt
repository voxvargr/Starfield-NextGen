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

/** Inclined disks and their surrounding stars, behind the passing clouds. */
internal class GalaxyLayer(private val random: Random) {
    private val galaxies = Array(6) { GalaxyFlight(it, random) }
    private val buffer = ByteBuffer.allocateDirect(galaxies.size * 6 * VERTEX_FLOATS * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val knots = FloatArray(KNOT_COUNT * 4)
    private val revealDepth = FloatArray(KNOT_COUNT)
    private var knotSeed = -1f
    val armField = ArmField()
    private val armStars = ArmStarLayer()
    val points = ByteBuffer.allocateDirect((KNOT_COUNT + ArmField.STARS) * 7 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    var pointCount = 0
        private set
    private var program = 0
    private var position = 0
    private var local = 0
    private var params = 0
    private var noise = 0
    var visible = 0
        private set

    // Seed once per encounter. Loose clusters follow the same logarithmic arms as the gas,
    // but sit above and below the disk, so the camera resolves different depths on approach.
    private fun seedKnots(seed: Float) {
        knotSeed = seed
        val rng = Random(seed.toRawBits().toLong())
        for (i in knots.indices step 4) {
            val outer = i >= INNER_COUNT * 4
            val r = if (outer) 0.50f + 0.85f * rng.nextFloat() else 0.075f + 0.77f * rng.nextFloat()
            val angle = GalaxyFlight.spiralAngle(r, seed) +
                (if (rng.nextBoolean()) 0f else 3.141593f) +
                (rng.nextFloat() - 0.5f) * (if (outer) 1.6f + r * r else 1.25f)
            knots[i] = r
            knots[i + 1] = angle
            knots[i + 2] = (rng.nextFloat() - rng.nextFloat()) *
                (if (outer) 0.11f + 0.17f * r else 0.18f - 0.12f * r)
            val light = 0.18f + rng.nextFloat() * 0.82f
            knots[i + 3] = light * (if (outer) 1.16f - 0.43f * r else 1f - r * r)
            // Bright associations resolve first, followed by a much fainter outer disk.
            revealDepth[i / 4] = if (outer) 0.24f + 0.15f * light + 0.13f * rng.nextFloat() else 0.59f
        }
    }

    private fun projectKnots(g: GalaxyFlight, alpha: Float, size: Float) {
        if (g.depth >= 0.59f) return
        if (g.seed != knotSeed) seedKnots(g.seed)
        for (i in knots.indices step 4) {
            val outer = i >= INNER_COUNT * 4
            val progress = (revealDepth[i / 4] - g.depth) / (if (outer) 0.15f else 0.32f)
            if (progress <= 0f) continue
            val t = min(progress, 1f)
            val reveal = t * t * (3f - 2f * t)
            val r = knots[i]
            val angle = knots[i + 1] + g.rotationAt(r)
            val u = cos(angle) * r
            val v = sin(angle) * r
            val h = knots[i + 2]
            val depth = g.clipW(v, h)
            if (depth <= 0.018f) continue
            val w = g.projectedW(v, h)
            val x = g.clipX(u, v, h) / w
            val y = g.clipY(u, v, h) / w
            if (x !in -1f..1f || y !in -1f..1f) continue
            val light = knots[i + 3]
            val diameter = (size * (0.00075f + 0.0014f * light) / w).coerceIn(1.7f, 9f)
            val warm = outer && i % 12 == 0
            points.put(x).put(y).put(diameter)
            if (warm) points.put(1f).put(0.84f).put(0.67f)
            else points.put(0.64f + 0.3f * light).put(0.78f).put(1f)
            val nearFade = min(1f, (depth - 0.018f) / 0.020f)
            points.put(alpha * reveal * nearFade * light * if (outer) 0.88f else 0.68f)
            pointCount++
        }
    }

    fun init() {
        program = createProgram(VERTEX, FRAGMENT)
        position = GLES20.glGetAttribLocation(program, "a_Position")
        local = GLES20.glGetAttribLocation(program, "a_Local")
        params = GLES20.glGetAttribLocation(program, "a_Params")
        noise = GLES20.glGetUniformLocation(program, "u_Noise")
        armStars.init()
    }

    fun draw(dt: Float, config: StarfieldConfig, width: Int, height: Int, texture: Int, halfResolution: Boolean) {
        visible = 0
        pointCount = 0
        armField.clear()
        points.clear()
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
            // Style already changes flight time. It also limits total rotation per pass.
            g.advance(travel, spinScale = style)
            if (!g.prepare(width, height)) continue
            val alpha = weight * g.opacity * config.backgroundBrightness * (0.54f + 0.34f * config.deepSkyAmount)
            if (alpha <= 0f) continue
            val arm = g.crossing
            if (i == 0) {
                val pointSize = if (halfResolution) size * 0.5f else size
                projectKnots(g, alpha, pointSize)
                if (arm != null) {
                    armField.project(arm, g.seed, alpha, config, width, height, pointSize, points)
                    pointCount += armField.starCount
                    armStars.draw(arm.distance, g.seed, arm.light * alpha, config.starCount, width, height, pointSize)
                }
            }
            val diskAlpha = alpha * (arm?.diskLight ?: 1f)
            if (diskAlpha <= 0f) continue
            for (corner in CORNERS) {
                val u = if (corner and 1 == 0) -1f else 1f
                val v = if (corner and 2 == 0) -1f else 1f
                buffer.put(g.clipX(u, v)).put(g.clipY(u, v)).put(g.projectedW(v))
                buffer.put(u).put(v).put(g.seed).put(g.inclination).put(diskAlpha).put(g.rotation)
            }
            visible++
        }
        points.flip()
        if (visible == 0) return
        buffer.flip()
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(noise, 0)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        bind(position, 0, 3)
        bind(local, 3, 2)
        bind(params, 5, 4)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, visible * 6)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(local)
        GLES20.glDisableVertexAttribArray(params)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    private fun bind(handle: Int, offset: Int, count: Int) {
        buffer.position(offset)
        GLES20.glVertexAttribPointer(handle, count, GLES20.GL_FLOAT, false, VERTEX_FLOATS * 4, buffer)
        GLES20.glEnableVertexAttribArray(handle)
    }

    fun release() {
        armStars.release()
        if (program != 0) GLES20.glDeleteProgram(program)
        program = 0
    }

    private companion object {
        const val VERTEX_FLOATS = 9
        const val INNER_COUNT = 480
        const val KNOT_COUNT = INNER_COUNT + 1440
        val CORNERS = intArrayOf(0, 1, 3, 0, 3, 2)
        const val VERTEX = """
            attribute vec3 a_Position;
            attribute vec2 a_Local;
            attribute vec4 a_Params;
            varying vec2 v_Local;
            varying vec4 v_Params;
            void main() {
                gl_Position = vec4(a_Position.xy, 0.006, a_Position.z);
                v_Local = a_Local;
                v_Params = a_Params;
            }
        """
        const val FRAGMENT = """
            precision mediump float;
            varying vec2 v_Local;
            varying vec4 v_Params;
            uniform sampler2D u_Noise;
            void main() {
                float r = length(v_Local);
                if (r >= 1.0) discard;
                // Inverse of GalaxyFlight.rotationAt. Rotate the disk material, keeping
                // its projected tilt and the apparent edge-on dust lane fixed.
                float spin = v_Params.w / (1.0 + 1.65 * r * r);
                float c = cos(spin);
                float s = sin(spin);
                vec2 p = mat2(c, -s, s, c) * v_Local;
                float seed = v_Params.x;
                vec3 clouds = texture2D(u_Noise, p * 0.52 + vec2(seed, seed * 3.1)).rgb;
                float theta = atan(p.y, p.x + 0.0001);
                float twist = log(0.14 + r) * (3.3 + seed * 1.75);
                float phase = theta + twist + seed * 6.28 + (clouds.r - 0.5) * 1.7;
                float arm = pow(0.5 + 0.5 * cos(phase * 2.0), 3.0);
                float filaments = texture2D(u_Noise, p * 1.26 + vec2(2.7 * seed, seed)).b;
                float wisps = texture2D(u_Noise, p * 3.7 + clouds.rg * 0.13).g;
                float dust = smoothstep(0.52, 0.83, clouds.g + 0.23 * cos(phase * 2.0 + 1.2));
                float lanes = smoothstep(0.20, 0.74, clouds.g + 0.16 * sin(phase * 4.0));
                float edgeOn = 1.0 - smoothstep(0.26, 0.53, v_Params.y);
                float lane = (1.0 - smoothstep(0.01, 0.19, abs(v_Local.y + 0.16 * (clouds.r - 0.5)))) * edgeOn;
                float disk = exp(-2.65 * r) * (1.0 - smoothstep(0.55, 1.0, r));
                float bulge = exp(-12.0 * r);
                float knots = smoothstep(0.54, 0.83, 0.63 * clouds.b + 0.37 * filaments);
                vec3 blue = mix(vec3(0.36,0.55,0.98), vec3(0.86,0.58,0.78), seed);
                vec3 light = vec3(1.0,0.82,0.60) * (bulge + 0.23 * disk);
                light += blue * disk * (0.26 + arm * (0.65 + 1.7 * knots)) * (0.28 + lanes)
                    * (0.64 + 0.78 * wisps);
                float nearFade = smoothstep(0.006, 0.045, 1.0 / gl_FragCoord.w);
                gl_FragColor = vec4(light * (1.0 - 0.84 * lane) * (1.0 - 0.50 * dust * smoothstep(0.04, 0.20, r)), v_Params.z * nearFade);
            }
        """
    }
}
