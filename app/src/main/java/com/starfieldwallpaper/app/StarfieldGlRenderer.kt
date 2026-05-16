package com.starfieldwallpaper.app

import android.content.Context
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * OpenGL ES 3.0 renderer: instanced warp streaks plus orbital “planet” blobs near the camera.
 */
class StarfieldGlRenderer(private val context: Context) {
    private var program = 0
    private var vao = 0
    private var quadVbo = 0
    private var starVbo = 0
    private var indexVbo = 0

    private var uTimeLoc = -1
    private var uResolutionLoc = -1

    private var starCount = 0
    private var lastReducedMotion: Boolean? = null

    private val tmpGlIds = IntArray(1)

    fun ensureInitialized() {
        if (program != 0) return
        program =
            GlShaderUtil.createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        GLES30.glGenVertexArrays(1, tmpGlIds, 0)
        vao = tmpGlIds[0]
        GLES30.glGenBuffers(1, tmpGlIds, 0)
        quadVbo = tmpGlIds[0]
        GLES30.glGenBuffers(1, tmpGlIds, 0)
        starVbo = tmpGlIds[0]
        GLES30.glGenBuffers(1, tmpGlIds, 0)
        indexVbo = tmpGlIds[0]

        uploadQuadGeometry()
        rebuildStarsIfNeeded(force = true)

        GLES30.glBindVertexArray(vao)
        bindStarAttributes()

        uTimeLoc = GLES30.glGetUniformLocation(program, "uTime")
        uResolutionLoc = GLES30.glGetUniformLocation(program, "uResolution")

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
    }

    fun onSurfaceResize(width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
    }

    fun draw(timeSeconds: Float, width: Int, height: Int) {
        rebuildStarsIfNeeded(force = false)

        GLES30.glClearColor(0.01f, 0.02f, 0.06f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        GLES30.glUseProgram(program)
        GLES30.glUniform1f(uTimeLoc, timeSeconds)
        GLES30.glUniform2f(uResolutionLoc, width.toFloat(), height.toFloat())

        GLES30.glBindVertexArray(vao)
        val indexCount = 6
        val instanceCount = starCount * INSTANCES_PER_STAR
        GLES30.glDrawElementsInstanced(
            GLES30.GL_TRIANGLES,
            indexCount,
            GLES30.GL_UNSIGNED_SHORT,
            0,
            instanceCount,
        )
        GLES30.glBindVertexArray(0)
    }

    fun release() {
        if (vao != 0) {
            tmpGlIds[0] = vao
            GLES30.glDeleteVertexArrays(1, tmpGlIds, 0)
            vao = 0
        }
        if (quadVbo != 0) {
            tmpGlIds[0] = quadVbo
            GLES30.glDeleteBuffers(1, tmpGlIds, 0)
            quadVbo = 0
        }
        if (starVbo != 0) {
            tmpGlIds[0] = starVbo
            GLES30.glDeleteBuffers(1, tmpGlIds, 0)
            starVbo = 0
        }
        if (indexVbo != 0) {
            tmpGlIds[0] = indexVbo
            GLES30.glDeleteBuffers(1, tmpGlIds, 0)
            indexVbo = 0
        }
        if (program != 0) {
            GLES30.glDeleteProgram(program)
            program = 0
        }
    }

    private fun rebuildStarsIfNeeded(force: Boolean) {
        val reduced = WallpaperPrefs.reducedMotion(context)
        if (!force && lastReducedMotion == reduced) return
        lastReducedMotion = reduced
        starCount = if (reduced) 960 else 2600
        uploadStarInstances(Random(0xC0FFEE))
    }

    private fun uploadQuadGeometry() {
        val quad = floatArrayOf(
            -1f,
            -1f,
            1f,
            -1f,
            -1f,
            1f,
            1f,
            1f,
        )
        val quadBuf =
            ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        quadBuf.put(quad).position(0)

        val indices = shortArrayOf(0, 1, 2, 1, 3, 2)
        val indexBuf =
            ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        indexBuf.put(indices).position(0)

        GLES30.glBindVertexArray(vao)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, quadBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        GLES30.glVertexAttribDivisor(0, 0)

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, indexVbo)
        GLES30.glBufferData(
            GLES30.GL_ELEMENT_ARRAY_BUFFER,
            indices.size * 2,
            indexBuf,
            GLES30.GL_STATIC_DRAW,
        )

        GLES30.glBindVertexArray(0)
    }

    private fun uploadStarInstances(seed: Random) {
        val floats = FloatArray(starCount * FLOATS_PER_STAR)
        var i = 0
        repeat(starCount) {
            var dx = seed.nextFloat() * 2f - 1f
            var dy = seed.nextFloat() * 2f - 1f
            var dz = seed.nextFloat() * 2f - 1f
            var len = sqrt(dx * dx + dy * dy + dz * dz)
            if (len < 1e-4f) len = 1f
            dx /= len
            dy /= len
            dz /= len
            if (dz > 0f) dz = -dz

            val speed = 0.018f + seed.nextFloat() * 0.065f

            floats[i++] = dx
            floats[i++] = dy
            floats[i++] = dz
            floats[i++] = speed

            val hue = seed.nextFloat()
            val phase = seed.nextFloat()
            val hash = seed.nextFloat()
            val hueSpread = seed.nextFloat()
            floats[i++] = hue
            floats[i++] = phase
            floats[i++] = hash
            floats[i++] = hueSpread
        }

        val buf =
            ByteBuffer.allocateDirect(floats.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(floats).position(0)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, starVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, floats.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun bindStarAttributes() {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, starVbo)

        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, 32, 0)
        GLES30.glVertexAttribDivisor(2, INSTANCES_PER_STAR)

        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, 32, 16)
        GLES30.glVertexAttribDivisor(3, INSTANCES_PER_STAR)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        GLES30.glVertexAttribDivisor(0, 0)

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, indexVbo)
    }

    companion object {
        private const val INSTANCES_PER_STAR = 4
        private const val FLOATS_PER_STAR = 8

        private val VERTEX_SHADER =
            """
            #version 300 es

            precision highp float;

            uniform float uTime;
            uniform vec2 uResolution;

            layout(location = 0) in vec2 aCorner;
            layout(location = 2) in vec4 aDirSpeed;
            layout(location = 3) in vec4 aHuePhase;

            flat out float vDist;
            flat out float vHue;
            flat out float vSatellite;
            out vec2 vUv;

            void main() {
                vec3 dir = normalize(aDirSpeed.xyz);
                float speed = aDirSpeed.w;
                float hue = aHuePhase.x;
                float phase = aHuePhase.y;
                float h = aHuePhase.z;

                int sub = gl_InstanceID % 4;
                float cycle = fract(phase + uTime * speed);
                float eased = pow(cycle, 0.85);
                float len = mix(110.0, 0.35, eased);
                vec3 P = dir * len;

                float projScale = 1.15;
                vec2 aspect = vec2(uResolution.y / max(uResolution.x, 1.0), 1.0);
                vec2 ndcBase = vec2(P.x / (-P.z), P.y / (-P.z)) * projScale * aspect;

                float streakBoost = smoothstep(0.35, 1.0, cycle);
                float width = mix(0.0018, 0.048, streakBoost);
                float streakLen = mix(0.015, 0.72, streakBoost);

                vec2 pos;
                float isSat = 0.0;

                if (sub == 0) {
                    vec2 radial = normalize(ndcBase + vec2(1e-4, 1e-4));
                    vec2 tang = radial;
                    vec2 norm = vec2(-radial.y, radial.x);
                    pos = ndcBase + tang * aCorner.x * streakLen + norm * aCorner.y * width;
                    vUv = vec2(aCorner.x * (1.0 + abs(aCorner.x) * 2.4), aCorner.y);
                    isSat = 0.0;
                } else {
                    float orbitMask = smoothstep(0.62, 0.98, cycle);
                    float orbitR = mix(0.0, 0.11, orbitMask);
                    float omega = uTime * (0.85 + h * 1.9) + float(sub) * 2.094395;
                    vec3 right = normalize(cross(vec3(0.0, 1.0, 0.0), dir));
                    if (length(right) < 0.001) {
                        right = normalize(cross(vec3(1.0, 0.0, 0.0), dir));
                    }
                    vec3 up = normalize(cross(dir, right));
                    vec3 offset = (right * cos(omega) + up * sin(omega)) * orbitR * len;
                    vec3 Psat = P + offset;
                    vec2 ndcSat = vec2(Psat.x / (-Psat.z), Psat.y / (-Psat.z)) * projScale * aspect;
                    float satSize = mix(0.0025, 0.038, orbitMask);
                    float asp = uResolution.x / max(uResolution.y, 1.0);
                    pos = ndcSat + aCorner * satSize * vec2(asp, 1.0);
                    vUv = aCorner;
                    isSat = 1.0;
                }

                vDist = cycle;
                vHue = hue + (isSat > 0.5 ? h * 0.28 : 0.0);
                vSatellite = isSat;
                gl_Position = vec4(pos, 0.0, 1.0);
            }
            """.trimIndent()

        private val FRAGMENT_SHADER =
            """
            #version 300 es
            precision highp float;

            flat in float vDist;
            flat in float vHue;
            flat in float vSatellite;
            in vec2 vUv;
            out vec4 fragColor;

            vec3 hsv2rgb(vec3 c) {
                vec3 rgb =
                    clamp(abs(mod(c.x * 6.0 + vec3(0.0, 4.0, 2.0), 6.0) - 3.0) - 1.0, 0.0, 1.0);
                return c.z * mix(vec3(1.0), rgb, c.y);
            }

            void main() {
                float sat = vSatellite;
                vec2 uv = vUv;
                float len = length(uv);
                float core = exp(-len * len * (sat > 0.5 ? 16.0 : 6.5));
                float streak = 0.0;
                if (sat < 0.5) {
                    float ax = abs(uv.x);
                    float ay = abs(uv.y);
                    streak = exp(-ay * ay * 52.0) * smoothstep(0.06, 1.5, ax);
                }

                float intensity = core * 1.05 + streak * 0.62;
                intensity *= smoothstep(0.0, 0.1, vDist);
                intensity *= mix(0.22, 1.0, smoothstep(0.0, 0.7, vDist));

                vec3 col =
                    hsv2rgb(vec3(fract(vHue + vDist * 0.06), 0.58 - sat * 0.22, 1.0));
                vec3 premul = col * intensity;
                fragColor = vec4(premul, 1.0);
            }
            """.trimIndent()
    }
}

/** Compile/link helpers */
object GlShaderUtil {
    fun loadShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            error("Shader compile failed: $log")
        }
        return shader
    }

    fun createProgram(vs: String, fs: String): Int {
        val v = loadShader(GLES30.GL_VERTEX_SHADER, vs)
        val f = loadShader(GLES30.GL_FRAGMENT_SHADER, fs)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v)
        GLES30.glAttachShader(p, f)
        GLES30.glLinkProgram(p)
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        val link = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, link, 0)
        if (link[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(p)
            GLES30.glDeleteProgram(p)
            error("Program link failed: $log")
        }
        return p
    }
}
