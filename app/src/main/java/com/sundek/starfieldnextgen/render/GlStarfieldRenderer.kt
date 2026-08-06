package com.sundek.starfieldnextgen.render

import android.content.Context
import android.opengl.GLES20
import android.util.Log
import com.sundek.starfieldnextgen.settings.StarfieldConfig
import com.sundek.starfieldnextgen.settings.StarfieldPrefs
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class GlStarfieldRenderer(private val context: Context) {
    private companion object {
        const val TAG = "GlStarfieldRenderer"
        const val FLOAT_SIZE_BYTES = 4
        const val POINT_FLOATS = 7
        const val LINE_FLOATS = 6
        const val QUAD_FLOATS = 8
        const val MAX_PLANETS_PER_SYSTEM = 4
        const val MAX_FLYBY_SYSTEMS = 56
        const val MAX_FLYBY_PLANETS = 5
        const val FLYBY_ORBIT_SEGMENTS = 18
        const val MAX_NEBULAS = 20
        const val MAX_DUST = 3200
        const val MAX_CLUSTERS = 6
        const val MAX_BLACK_HOLES = 1
        const val MAX_COMETS = 4
        const val NEBULA_LOBES = 6
        const val BLACK_HOLE_STARTUP_DELAY_SECONDS = 3.5f
        const val MIN_RUNTIME_QUALITY_SCALE = 0.70f

        const val TYPE_WARM_WHITE = 0
        const val TYPE_YELLOW_ORANGE = 1
        const val TYPE_ORANGE_RED = 2
        const val TYPE_RED_DWARF = 3
        const val TYPE_BLUE_WHITE = 4
        const val TYPE_HOT_BLUE = 5
        const val TYPE_WHITE_DWARF = 6
        const val TYPE_RED_GIANT = 7
        const val TYPE_BLUE_GIANT = 8
        const val TYPE_BROWN_DWARF = 9
        const val TYPE_NEUTRON = 10
        const val NOISE_TEXTURE_SIZE = 256
        const val FIELD_OF_VIEW = 0.78f

        const val STAR_VERTEX_SHADER = """
            attribute vec2 a_Position;
            attribute float a_PointSize;
            attribute vec4 a_Color;
            varying vec4 v_Color;
            void main() {
                gl_Position = vec4(a_Position, 0.0, 1.0);
                gl_PointSize = a_PointSize;
                v_Color = a_Color;
            }
        """

        const val STAR_FRAGMENT_SHADER = """
            precision mediump float;
            varying vec4 v_Color;
            void main() {
                vec2 uv = gl_PointCoord - vec2(0.5);
                float dist = length(uv) * 2.0;
                float core = 1.0 - smoothstep(0.0, 0.72, dist);
                float glow = pow(max(0.0, 1.0 - dist), 2.6);
                float alpha = (core * 0.86 + glow * 0.46) * v_Color.a;
                if (alpha < 0.008) discard;
                vec3 color = v_Color.rgb * (0.72 + glow * 0.68);
                gl_FragColor = vec4(color, alpha);
            }
        """

        const val BACKDROP_VERTEX_SHADER = """
            attribute vec2 a_Position;
            varying vec2 v_Uv;
            void main() {
                v_Uv = a_Position * 0.5 + vec2(0.5);
                gl_Position = vec4(a_Position, 0.0, 1.0);
            }
        """

        const val BACKDROP_FRAGMENT_SHADER = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif

            uniform float u_Time;
            uniform float u_Aspect;
            uniform float u_Galaxy;
            uniform float u_Density;
            uniform float u_Palette;
            varying vec2 v_Uv;

            float hash(vec2 p) {
                p = fract(p * vec2(123.34, 456.21));
                p += dot(p, p + 45.32);
                return fract(p.x * p.y);
            }

            float cellStar(vec2 uv, float scale, float speed, float threshold, float radius) {
                vec2 p = uv * scale + vec2(u_Time * speed, -u_Time * speed * 0.31);
                vec2 cell = floor(p);
                vec2 f = fract(p) - vec2(0.5);
                float rnd = hash(cell);
                float star = smoothstep(radius, 0.0, length(f));
                float gate = step(threshold, rnd);
                float twinkle = 0.72 + 0.28 * sin(u_Time * (0.7 + rnd * 2.8) + rnd * 6.2831);
                return star * gate * twinkle * (0.35 + hash(cell + 19.7) * 0.65);
            }

            void main() {
                vec2 uv = v_Uv * 2.0 - vec2(1.0);
                uv.x *= u_Aspect;

                float bandAngle = -0.24;
                float c = cos(bandAngle);
                float s = sin(bandAngle);
                vec2 bandUv = vec2(uv.x * c - uv.y * s, uv.x * s + uv.y * c);
                float band = exp(-abs(bandUv.y) * (4.1 - u_Galaxy * 1.4));
                float coreBand = exp(-abs(bandUv.y) * 12.0) * 0.34;
                float cluster = exp(-length((uv - vec2(-0.20, 0.09)) * vec2(0.82, 1.35)) * 1.9);

                vec3 natural = vec3(0.42, 0.52, 0.88);
                vec3 aurora = vec3(0.22, 0.85, 0.76);
                vec3 magenta = vec3(0.88, 0.30, 0.78);
                vec3 deep = vec3(0.30, 0.46, 1.00);
                vec3 bandColor = natural;
                if (u_Palette > 0.5 && u_Palette < 1.5) bandColor = aurora;
                else if (u_Palette > 1.5 && u_Palette < 2.5) bandColor = magenta;
                else if (u_Palette > 2.5) bandColor = deep;

                vec2 drifted = uv + vec2(u_Time * 0.008, -u_Time * 0.004);
                float tiny = cellStar(drifted, 72.0, 0.010, 0.972 - u_Density * 0.020, 0.045);
                float fine = cellStar(drifted + vec2(7.1, 3.6), 128.0, 0.017, 0.984 - u_Density * 0.014, 0.038);
                float dust = cellStar(drifted + vec2(2.7, 9.4), 38.0, 0.006, 0.955 - u_Galaxy * 0.026, 0.050);

                float field = tiny * 0.20 + fine * 0.13 + dust * (0.05 + band * 0.13);
                float nebularGlow = (band * 0.030 + coreBand * 0.036 + cluster * 0.020) * (0.55 + u_Galaxy * 0.65);
                vec3 color = bandColor * nebularGlow + vec3(0.70, 0.78, 1.0) * field;
                float alpha = clamp(nebularGlow + field, 0.0, 0.34);
                gl_FragColor = vec4(color, alpha);
            }
        """

        const val LINE_VERTEX_SHADER = """
            attribute vec2 a_Position;
            attribute vec4 a_Color;
            varying vec4 v_Color;
            void main() {
                gl_Position = vec4(a_Position, 0.0, 1.0);
                v_Color = a_Color;
            }
        """

        const val LINE_FRAGMENT_SHADER = """
            precision mediump float;
            varying vec4 v_Color;
            void main() {
                gl_FragColor = v_Color;
            }
        """

        const val NEBULA_VERTEX_SHADER = """
            attribute vec2 a_Position;
            attribute vec2 a_Uv;
            attribute vec4 a_Color;
            varying vec2 v_Uv;
            varying vec4 v_Color;
            void main() {
                gl_Position = vec4(a_Position, 0.0, 1.0);
                v_Uv = a_Uv;
                v_Color = a_Color;
            }
        """

        const val NEBULA_FRAGMENT_SHADER = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform sampler2D u_NoiseTexture;
            uniform float u_Time;
            varying vec2 v_Uv;
            varying vec4 v_Color;

            float ovalMask(vec2 uv) {
                vec2 centered = uv - vec2(0.5);
                centered.x *= 0.92;
                centered.y *= 1.10;
                float d = length(centered) * 2.0;
                return 1.0 - smoothstep(0.30, 1.0, d);
            }

            void main() {
                // v_Uv stays in normal 0..1 quad space so the soft oval edge never disappears.
                float mask = ovalMask(v_Uv);
                if (mask <= 0.001) discard;

                // Animate only the noise samples. This gives cloud motion without breaking the oval mask.
                vec2 uv1 = fract(v_Uv * 0.92 + vec2(0.07 + u_Time * 0.010, 0.13 - u_Time * 0.006));
                vec2 uv2 = fract(v_Uv * 1.85 + vec2(0.31 - u_Time * 0.014, 0.47 + u_Time * 0.009));
                vec2 uv3 = fract(v_Uv * 3.70 + vec2(0.61 + u_Time * 0.021, 0.23 + u_Time * 0.013));
                vec4 t1 = texture2D(u_NoiseTexture, uv1);
                vec4 t2 = texture2D(u_NoiseTexture, uv2);
                vec4 t3 = texture2D(u_NoiseTexture, uv3);

                float broad = t1.r;
                float detail = t2.g;
                float wisp = t3.b;
                float cloud = clamp(broad * 0.58 + detail * 0.30 + wisp * 0.12, 0.0, 1.0);
                float filaments = smoothstep(0.46, 0.92, detail * 0.65 + wisp * 0.35);

                // Keep a visible floor so a bad/noisy texture sample cannot make the whole nebula disappear.
                float alphaShape = mask * (0.40 + cloud * 0.50 + filaments * 0.15);
                float alpha = alphaShape * v_Color.a;
                if (alpha < 0.001) discard;

                vec3 color = v_Color.rgb * (0.54 + cloud * 0.38 + filaments * 0.16);
                gl_FragColor = vec4(color, alpha);
            }
        """
    }

    data class RendererStats(
        val configuredStars: Int,
        val renderedStars: Int,
        val configuredFlybySystems: Int,
        val renderedFlybySystems: Int,
        val qualityScale: Float,
        val visibleStars: Int,
        val visiblePlanets: Int,
        val visibleFlybySystems: Int,
        val visibleFlybyPlanets: Int,
        val visibleDust: Int,
        val visibleNebulas: Int,
        val visibleComets: Int,
        val activeBlackHoles: Int,
        val activeBlackHoleLenses: Int
    )

    private val random = Random()
    private var config: StarfieldConfig = StarfieldPrefs.read(context)
    private var width = 1
    private var height = 1
    private var aspect = 1f
    private var initialized = false
    private var animationTimeSeconds = 0f
    private var rendererAgeSeconds = 0f
    private var runtimeQualityScale = 1f
    private var targetRuntimeQualityScale = 1f
    private var statsVisibleStars = 0
    private var statsVisiblePlanets = 0
    private var statsVisibleFlybySystems = 0
    private var statsVisibleFlybyPlanets = 0
    private var statsVisibleDust = 0
    private var statsVisibleNebulas = 0
    private var statsVisibleComets = 0
    private var statsActiveBlackHoles = 0
    private var statsActiveBlackHoleLenses = 0

    private val maxStars = StarfieldPrefs.MAX_STAR_COUNT
    private val starX = FloatArray(maxStars)
    private val starY = FloatArray(maxStars)
    private val starZ = FloatArray(maxStars)
    private val starSpeed = FloatArray(maxStars)
    private val starDriftX = FloatArray(maxStars)
    private val starDriftY = FloatArray(maxStars)
    private val starBaseSize = FloatArray(maxStars)
    private val starR = FloatArray(maxStars)
    private val starG = FloatArray(maxStars)
    private val starB = FloatArray(maxStars)
    private val starLuminosity = FloatArray(maxStars)
    private val starSpawnFade = FloatArray(maxStars)
    private val starType = IntArray(maxStars)
    private val starPulsePhase = FloatArray(maxStars)
    private val starIsSystem = BooleanArray(maxStars)
    private val starIsBinary = BooleanArray(maxStars)
    private val planetCount = IntArray(maxStars)

    private val binarySeparation = FloatArray(maxStars)
    private val binaryPhase = FloatArray(maxStars)
    private val binarySpeed = FloatArray(maxStars)
    private val binaryCompanionSize = FloatArray(maxStars)
    private val binaryCompanionLuminosity = FloatArray(maxStars)
    private val binaryTilt = FloatArray(maxStars)
    private val binaryMassRatio = FloatArray(maxStars)
    private val binaryOrbitAngle = FloatArray(maxStars)
    private val binaryEccentricity = FloatArray(maxStars)
    private val binaryR = FloatArray(maxStars)
    private val binaryG = FloatArray(maxStars)
    private val binaryB = FloatArray(maxStars)

    private val planetOrbit = FloatArray(maxStars * MAX_PLANETS_PER_SYSTEM)
    private val planetPhase = FloatArray(maxStars * MAX_PLANETS_PER_SYSTEM)
    private val planetSpeed = FloatArray(maxStars * MAX_PLANETS_PER_SYSTEM)
    private val planetSize = FloatArray(maxStars * MAX_PLANETS_PER_SYSTEM)
    private val planetTilt = FloatArray(maxStars * MAX_PLANETS_PER_SYSTEM)
    private val planetR = FloatArray(maxStars * MAX_PLANETS_PER_SYSTEM)
    private val planetG = FloatArray(maxStars * MAX_PLANETS_PER_SYSTEM)
    private val planetB = FloatArray(maxStars * MAX_PLANETS_PER_SYSTEM)

    private val flybyX = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyY = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyZ = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybySpeed = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyDriftX = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyDriftY = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyBaseSize = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyR = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyG = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyB = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyLuminosity = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybySpawnFade = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyPlanetCount = IntArray(MAX_FLYBY_SYSTEMS)
    private val flybyPlanetOrbit = FloatArray(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS)
    private val flybyPlanetPhase = FloatArray(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS)
    private val flybyPlanetSpeed = FloatArray(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS)
    private val flybyPlanetSize = FloatArray(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS)
    private val flybyPlanetTilt = FloatArray(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS)
    private val flybyPlanetR = FloatArray(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS)
    private val flybyPlanetG = FloatArray(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS)
    private val flybyPlanetB = FloatArray(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS)

    private val nebulaX = FloatArray(MAX_NEBULAS)
    private val nebulaY = FloatArray(MAX_NEBULAS)
    private val nebulaZ = FloatArray(MAX_NEBULAS)
    private val nebulaSize = FloatArray(MAX_NEBULAS)
    private val nebulaSpeed = FloatArray(MAX_NEBULAS)
    private val nebulaR = FloatArray(MAX_NEBULAS)
    private val nebulaG = FloatArray(MAX_NEBULAS)
    private val nebulaB = FloatArray(MAX_NEBULAS)
    private val nebulaRot = FloatArray(MAX_NEBULAS)
    private val nebulaSpin = FloatArray(MAX_NEBULAS)
    private val nebulaDriftX = FloatArray(MAX_NEBULAS)
    private val nebulaDriftY = FloatArray(MAX_NEBULAS)
    private val nebulaSpawnFade = FloatArray(MAX_NEBULAS)
    private val nebulaUvX = FloatArray(MAX_NEBULAS)
    private val nebulaUvY = FloatArray(MAX_NEBULAS)
    private val nebulaUvSpeedX = FloatArray(MAX_NEBULAS)
    private val nebulaUvSpeedY = FloatArray(MAX_NEBULAS)

    private val dustX = FloatArray(MAX_DUST)
    private val dustY = FloatArray(MAX_DUST)
    private val dustZ = FloatArray(MAX_DUST)
    private val dustSpeed = FloatArray(MAX_DUST)
    private val dustBaseSize = FloatArray(MAX_DUST)
    private val dustAlpha = FloatArray(MAX_DUST)
    private val dustSpawnFade = FloatArray(MAX_DUST)

    private val clusterCenterX = FloatArray(MAX_CLUSTERS)
    private val clusterCenterY = FloatArray(MAX_CLUSTERS)
    private val clusterWidth = FloatArray(MAX_CLUSTERS)

    private val blackHoleActive = BooleanArray(MAX_BLACK_HOLES)
    private val blackHoleX = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleY = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleZ = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleSize = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleSpeed = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleDriftX = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleDriftY = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleSpin = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleRot = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleTilt = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleDiskHue = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleLensActive = BooleanArray(MAX_BLACK_HOLES)
    private val blackHoleProjectedX = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleProjectedY = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleCoreRadius = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleInfluenceRadius = FloatArray(MAX_BLACK_HOLES)

    private val cometActive = BooleanArray(MAX_COMETS)
    private val cometX = FloatArray(MAX_COMETS)
    private val cometY = FloatArray(MAX_COMETS)
    private val cometVx = FloatArray(MAX_COMETS)
    private val cometVy = FloatArray(MAX_COMETS)
    private val cometLength = FloatArray(MAX_COMETS)
    private val cometAge = FloatArray(MAX_COMETS)
    private val cometLife = FloatArray(MAX_COMETS)
    private val cometR = FloatArray(MAX_COMETS)
    private val cometG = FloatArray(MAX_COMETS)
    private val cometB = FloatArray(MAX_COMETS)
    private val cometAlpha = FloatArray(MAX_COMETS)

    private val starBuffer = newFloatBuffer(maxStars * 3 * POINT_FLOATS)
    private val planetBuffer = newFloatBuffer(maxStars * MAX_PLANETS_PER_SYSTEM * POINT_FLOATS)
    private val flybyStarBuffer = newFloatBuffer(MAX_FLYBY_SYSTEMS * POINT_FLOATS)
    private val flybyPlanetBuffer = newFloatBuffer(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS * POINT_FLOATS)
    private val flybyOrbitBuffer = newFloatBuffer(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS * FLYBY_ORBIT_SEGMENTS * 2 * LINE_FLOATS)
    private val dustBuffer = newFloatBuffer(MAX_DUST * POINT_FLOATS)
    private val lineBuffer = newFloatBuffer(maxStars * 2 * LINE_FLOATS)
    private val nebulaBuffer = newFloatBuffer(MAX_NEBULAS * NEBULA_LOBES * 6 * QUAD_FLOATS)
    private val blackHoleCoreBuffer = newFloatBuffer(MAX_BLACK_HOLES * 2 * POINT_FLOATS)
    private val blackHoleDiskBuffer = newFloatBuffer(MAX_BLACK_HOLES * 40 * POINT_FLOATS)
    private val backdropBuffer = newFloatBuffer(8).apply {
        put(-1f)
        put(-1f)
        put(1f)
        put(-1f)
        put(-1f)
        put(1f)
        put(1f)
        put(1f)
        position(0)
    }
    private val lensingScratch = FloatArray(3)
    private val clearColorScratch = FloatArray(3)

    private var backdropProgram = 0
    private var starProgram = 0
    private var lineProgram = 0
    private var nebulaProgram = 0
    private var nebulaTexture = 0

    private var backdropPositionHandle = 0
    private var backdropTimeHandle = 0
    private var backdropAspectHandle = 0
    private var backdropGalaxyHandle = 0
    private var backdropDensityHandle = 0
    private var backdropPaletteHandle = 0

    private var starPositionHandle = 0
    private var starPointSizeHandle = 0
    private var starColorHandle = 0

    private var linePositionHandle = 0
    private var lineColorHandle = 0

    private var nebulaPositionHandle = 0
    private var nebulaUvHandle = 0
    private var nebulaColorHandle = 0
    private var nebulaTextureHandle = 0
    private var nebulaTimeHandle = 0

    fun init() {
        if (initialized) return
        backdropProgram = createProgram(BACKDROP_VERTEX_SHADER, BACKDROP_FRAGMENT_SHADER)
        starProgram = createProgram(STAR_VERTEX_SHADER, STAR_FRAGMENT_SHADER)
        lineProgram = createProgram(LINE_VERTEX_SHADER, LINE_FRAGMENT_SHADER)
        nebulaProgram = createProgram(NEBULA_VERTEX_SHADER, NEBULA_FRAGMENT_SHADER)

        backdropPositionHandle = GLES20.glGetAttribLocation(backdropProgram, "a_Position")
        backdropTimeHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Time")
        backdropAspectHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Aspect")
        backdropGalaxyHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Galaxy")
        backdropDensityHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Density")
        backdropPaletteHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Palette")

        starPositionHandle = GLES20.glGetAttribLocation(starProgram, "a_Position")
        starPointSizeHandle = GLES20.glGetAttribLocation(starProgram, "a_PointSize")
        starColorHandle = GLES20.glGetAttribLocation(starProgram, "a_Color")

        linePositionHandle = GLES20.glGetAttribLocation(lineProgram, "a_Position")
        lineColorHandle = GLES20.glGetAttribLocation(lineProgram, "a_Color")

        nebulaPositionHandle = GLES20.glGetAttribLocation(nebulaProgram, "a_Position")
        nebulaUvHandle = GLES20.glGetAttribLocation(nebulaProgram, "a_Uv")
        nebulaColorHandle = GLES20.glGetAttribLocation(nebulaProgram, "a_Color")
        nebulaTextureHandle = GLES20.glGetUniformLocation(nebulaProgram, "u_NoiseTexture")
        nebulaTimeHandle = GLES20.glGetUniformLocation(nebulaProgram, "u_Time")
        nebulaTexture = createNoiseTexture()

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_BLEND)

        rendererAgeSeconds = 0f
        resetClusters()
        for (i in 0 until maxStars) resetStar(i, randomDepth = true)
        for (i in 0 until MAX_FLYBY_SYSTEMS) resetFlybySystem(i, randomDepth = true)
        for (i in 0 until MAX_DUST) resetDust(i, randomDepth = true)
        for (i in 0 until MAX_NEBULAS) resetNebula(i, randomDepth = true)
        for (i in 0 until MAX_BLACK_HOLES) resetBlackHole(i, randomDepth = true)
        for (i in 0 until MAX_COMETS) resetComet(i, randomDepth = true)
        initialized = true
    }

    fun resize(newWidth: Int, newHeight: Int) {
        width = max(1, newWidth)
        height = max(1, newHeight)
        aspect = width.toFloat() / height.toFloat()
        GLES20.glViewport(0, 0, width, height)
    }

    fun reloadSettings() {
        val previous = config
        config = StarfieldPrefs.read(context)
        if (config.clusterAmount > 0.01f && kotlin.math.abs(config.clusterAmount - previous.clusterAmount) > 0.20f) {
            resetClusters()
        }
        if (config.blackHolesEnabled && (!previous.blackHolesEnabled || config.blackHoleChance > previous.blackHoleChance + 0.15f)) {
            for (i in 0 until MAX_BLACK_HOLES) resetBlackHole(i, randomDepth = true)
        }
        if (config.palette != previous.palette) {
            for (i in 0 until MAX_NEBULAS) resetNebula(i, randomDepth = true)
            for (i in 0 until MAX_COMETS) resetComet(i, randomDepth = true)
            for (i in 0 until MAX_FLYBY_SYSTEMS) resetFlybySystem(i, randomDepth = true)
        }
        if (config.cometFrequency > 0.001f && previous.cometFrequency <= 0.001f) {
            for (i in 0 until MAX_COMETS) resetComet(i, randomDepth = true)
        }
    }

    fun setPerformanceScale(scale: Float) {
        targetRuntimeQualityScale = scale.coerceIn(MIN_RUNTIME_QUALITY_SCALE, 1f)
    }

    fun draw(dtSeconds: Float, timeSeconds: Float) {
        if (!initialized) init()
        val dt = dtSeconds.coerceIn(0.001f, 0.05f)
        val qualityBlend = (dt * 3.0f).coerceIn(0.04f, 0.14f)
        runtimeQualityScale += (targetRuntimeQualityScale - runtimeQualityScale) * qualityBlend
        rendererAgeSeconds = (rendererAgeSeconds + dt).coerceAtMost(60f)

        GLES20.glViewport(0, 0, width, height)
        val clear = backgroundClearColor()
        GLES20.glClearColor(clear[0], clear[1], clear[2], 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glEnable(GLES20.GL_BLEND)

        animationTimeSeconds += dt
        // Keep time used by shader/orbit math bounded. After hours of running, very large
        // float uniforms can lose precision on mobile GPUs and make textured nebulas draw
        // as solid colored squares instead of soft masked clouds.
        if (animationTimeSeconds > 240f) animationTimeSeconds -= 240f

        drawBackdrop(animationTimeSeconds)
        drawNebulas(dt, animationTimeSeconds)
        drawBlackHoles(dt, animationTimeSeconds)
        drawDust(dt)
        drawComets(dt)
        drawStarsAndPlanets(dt, animationTimeSeconds)
        drawFlybySystems(dt, animationTimeSeconds)
    }

    fun release() {
        if (backdropProgram != 0) GLES20.glDeleteProgram(backdropProgram)
        if (starProgram != 0) GLES20.glDeleteProgram(starProgram)
        if (lineProgram != 0) GLES20.glDeleteProgram(lineProgram)
        if (nebulaProgram != 0) GLES20.glDeleteProgram(nebulaProgram)
        if (nebulaTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(nebulaTexture), 0)
        backdropProgram = 0
        starProgram = 0
        lineProgram = 0
        nebulaProgram = 0
        nebulaTexture = 0
        initialized = false
    }

    fun snapshotStats(): RendererStats {
        return RendererStats(
            configuredStars = config.starCount.coerceIn(0, maxStars),
            renderedStars = effectiveStarCount(),
            configuredFlybySystems = configuredFlybySystemCount(),
            renderedFlybySystems = activeFlybySystemCount(),
            qualityScale = runtimeQualityScale,
            visibleStars = statsVisibleStars,
            visiblePlanets = statsVisiblePlanets,
            visibleFlybySystems = statsVisibleFlybySystems,
            visibleFlybyPlanets = statsVisibleFlybyPlanets,
            visibleDust = statsVisibleDust,
            visibleNebulas = statsVisibleNebulas,
            visibleComets = statsVisibleComets,
            activeBlackHoles = statsActiveBlackHoles,
            activeBlackHoleLenses = statsActiveBlackHoleLenses
        )
    }

    private fun drawBackdrop(timeSeconds: Float) {
        if (backdropProgram == 0) return
        GLES20.glUseProgram(backdropProgram)
        GLES20.glUniform1f(backdropTimeHandle, wrapPositive(timeSeconds, 240f))
        GLES20.glUniform1f(backdropAspectHandle, aspect)
        GLES20.glUniform1f(backdropGalaxyHandle, config.galacticPlaneStrength.coerceIn(0f, 1f))
        GLES20.glUniform1f(backdropDensityHandle, (config.starCount.toFloat() / maxStars.toFloat()).coerceIn(0.10f, 1.0f))
        GLES20.glUniform1f(backdropPaletteHandle, config.palette.toFloat())

        backdropBuffer.position(0)
        GLES20.glVertexAttribPointer(backdropPositionHandle, 2, GLES20.GL_FLOAT, false, 2 * FLOAT_SIZE_BYTES, backdropBuffer)
        GLES20.glEnableVertexAttribArray(backdropPositionHandle)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(backdropPositionHandle)
        backdropBuffer.position(0)
    }

    private fun drawFlybySystems(dt: Float, timeSeconds: Float) {
        val count = activeFlybySystemCount()
        statsVisibleFlybySystems = 0
        statsVisibleFlybyPlanets = 0
        if (count <= 0) return

        flybyStarBuffer.clear()
        flybyPlanetBuffer.clear()
        flybyOrbitBuffer.clear()
        var starVertexCount = 0
        var planetVertexCount = 0
        var orbitVertexCount = 0
        val wrappedTime = wrapPositive(timeSeconds, 240f)
        val pxToNdcX = 2f / width.toFloat()
        val pxToNdcY = 2f / height.toFloat()
        val starTemperature = config.starTemperature.coerceIn(-1f, 1f)

        for (i in 0 until count) {
            flybyZ[i] -= config.flightSpeed * flybySpeed[i] * dt * 0.74f
            flybyX[i] += flybyDriftX[i] * config.flightSpeed * dt * 0.20f
            flybyY[i] += flybyDriftY[i] * config.flightSpeed * dt * 0.20f

            val exitZ = 0.020f
            if (flybyZ[i] <= exitZ) {
                resetFlybySystem(i, randomDepth = false)
                continue
            }
            val projectionZ = flybyZ[i]
            val rawX = projectX(flybyX[i], projectionZ)
            val rawY = projectY(flybyY[i], projectionZ)

            flybySpawnFade[i] = (flybySpawnFade[i] + dt * 0.62f).coerceAtMost(1f)
            val spawnFade = smooth01(flybySpawnFade[i])
            val approach = smooth01(((1.95f - projectionZ) / 1.70f).coerceIn(0f, 1f))
            val close = smooth01(((0.66f - projectionZ) / 0.58f).coerceIn(0f, 1f))
            val passFade = smooth01(((flybyZ[i] - exitZ) / 0.050f).coerceIn(0f, 1f))
            val scale = 1.0f / sqrt(projectionZ + 0.15f)
            val glowMultiplier = if (config.glowEnabled) 1.16f else 0.92f
            val pointSize = (flybyBaseSize[i] * (2.2f + scale * 8.2f) * glowMultiplier).coerceIn(1.0f, 44.0f)
            val orbitCullPx = pointSize * (1.28f + (MAX_FLYBY_PLANETS - 1) * 0.48f) * (0.95f + close * 0.80f)
            val xCullMargin = 0.60f + orbitCullPx * pxToNdcX
            val yCullMargin = 0.60f + orbitCullPx * pxToNdcY
            if (rawX < -1.22f - xCullMargin || rawX > 1.22f + xCullMargin || rawY < -1.22f - yCullMargin || rawY > 1.22f + yCullMargin) {
                continue
            }
            if (passFade > 0.004f) statsVisibleFlybySystems++

            var alpha = flybyLuminosity[i] * (0.20f + approach * 0.82f) * spawnFade * passFade
            val lensedStar = applyBlackHoleLensing(rawX, rawY, alpha)
            val projectedX = lensedStar[0]
            val projectedY = lensedStar[1]
            alpha = (lensedStar[2] * visualVignette(projectedX, projectedY)).coerceIn(0f, 1.22f)
            if (alpha > 0.006f) {
                putPoint(
                    flybyStarBuffer,
                    projectedX,
                    projectedY,
                    pointSize,
                    adjustedStarR(flybyR[i], starTemperature),
                    adjustedStarG(flybyG[i], starTemperature),
                    adjustedStarB(flybyB[i], starTemperature),
                    alpha
                )
                starVertexCount++
            }

            if (close <= 0.035f || passFade <= 0.004f) continue
            val planetVisibility = close.pow(1.25f)
            val minPlanetBrightness = min(config.planetMinBrightness, config.planetMaxBrightness).coerceIn(0f, 2.0f)
            val maxPlanetBrightness = max(config.planetMinBrightness, config.planetMaxBrightness).coerceIn(0.05f, 2.0f)
            val planetBrightness = minPlanetBrightness + (maxPlanetBrightness - minPlanetBrightness) * planetVisibility
            val pCount = flybyPlanetCount[i]
            for (p in 0 until pCount) {
                val index = i * MAX_FLYBY_PLANETS + p
                val orbitPx = pointSize * flybyPlanetOrbit[index] * (0.95f + planetVisibility * 0.80f)
                val orbitTilt = flybyPlanetTilt[index]
                val angle = flybyPlanetPhase[index] + wrappedTime * flybyPlanetSpeed[index]
                val planetX = projectedX + cos(angle) * orbitPx * pxToNdcX
                val planetY = projectedY + sin(angle) * orbitTilt * orbitPx * pxToNdcY
                val planetSize = (pointSize * flybyPlanetSize[index] * (0.46f + planetVisibility * 0.54f)).coerceIn(0.50f, max(0.78f, pointSize * 0.25f))
                var planetAlpha = (planetVisibility * planetVisibility * planetBrightness * flybyLuminosity[i] * 0.74f * passFade)
                    .coerceIn(0f, 0.92f)
                val litR = (flybyPlanetR[index] * 0.80f + flybyR[i] * 0.20f).coerceIn(0f, 1f)
                val litG = (flybyPlanetG[index] * 0.80f + flybyG[i] * 0.20f).coerceIn(0f, 1f)
                val litB = (flybyPlanetB[index] * 0.80f + flybyB[i] * 0.20f).coerceIn(0f, 1f)
                val lensedPlanet = applyBlackHoleLensing(planetX, planetY, planetAlpha)
                val finalPlanetX = lensedPlanet[0]
                val finalPlanetY = lensedPlanet[1]
                planetAlpha = lensedPlanet[2] * visualVignette(finalPlanetX, finalPlanetY)
                if (finalPlanetX > -1.22f && finalPlanetX < 1.22f && finalPlanetY > -1.22f && finalPlanetY < 1.22f && planetSize < pointSize) {
                    putPoint(flybyPlanetBuffer, finalPlanetX, finalPlanetY, planetSize, litR, litG, litB, planetAlpha)
                    planetVertexCount++
                    statsVisibleFlybyPlanets++
                }

                if (config.orbitLinesEnabled && planetVisibility > 0.22f && orbitVertexCount + FLYBY_ORBIT_SEGMENTS * 2 <= MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS * FLYBY_ORBIT_SEGMENTS * 2) {
                    orbitVertexCount += putOrbitEllipse(
                        flybyOrbitBuffer,
                        projectedX,
                        projectedY,
                        orbitPx,
                        orbitPx * orbitTilt,
                        litR,
                        litG,
                        litB,
                        (planetAlpha * 0.14f).coerceIn(0f, 0.18f),
                        pxToNdcX,
                        pxToNdcY
                    )
                }
            }
        }

        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        if (orbitVertexCount > 0) {
            flybyOrbitBuffer.flip()
            drawLineBuffer(flybyOrbitBuffer, orbitVertexCount)
        }
        if (starVertexCount > 0) {
            flybyStarBuffer.flip()
            drawPointBuffer(flybyStarBuffer, starVertexCount)
        }
        if (planetVertexCount > 0) {
            flybyPlanetBuffer.flip()
            drawPointBuffer(flybyPlanetBuffer, planetVertexCount)
        }
    }

    private fun configuredFlybySystemCount(): Int {
        val density = (config.starCount.toFloat() / maxStars.toFloat()).coerceIn(0f, 1f)
        val systemTraffic = config.systemChance.coerceIn(0f, 0.35f)
        val clusterTraffic = config.clusterAmount.coerceIn(0f, 1f)
        return (8f + density * 28f + systemTraffic * 70f + clusterTraffic * 8f)
            .toInt()
            .coerceIn(10, MAX_FLYBY_SYSTEMS)
    }

    private fun activeFlybySystemCount(): Int {
        val configured = configuredFlybySystemCount()
        val floor = (configured * 0.82f).roundToInt().coerceIn(1, configured)
        return (configured * scaledQualityFraction(0.82f)).roundToInt().coerceIn(floor, configured)
    }

    private fun effectiveStarCount(): Int {
        val configured = config.starCount.coerceIn(0, maxStars)
        if (configured <= 0) return 0
        val floor = (configured * MIN_RUNTIME_QUALITY_SCALE).roundToInt()
            .coerceIn(min(StarfieldPrefs.MIN_STAR_COUNT, configured), configured)
        return (configured * runtimeQualityScale).roundToInt().coerceIn(floor, configured)
    }

    private fun effectiveNebulaCount(): Int {
        val configured = config.nebulaCount.coerceIn(0, MAX_NEBULAS)
        if (configured <= 0) return 0
        val floor = (configured * 0.70f).roundToInt().coerceIn(1, configured)
        return (configured * scaledQualityFraction(0.70f)).roundToInt().coerceIn(floor, configured)
    }

    private fun effectiveNebulaLobes(): Int {
        return (1f + (NEBULA_LOBES - 1) * scaledQualityFraction(0.54f)).roundToInt()
            .coerceIn(3, NEBULA_LOBES)
    }

    private fun scaledQualityFraction(floor: Float): Float {
        val normalized = ((runtimeQualityScale - MIN_RUNTIME_QUALITY_SCALE) / (1f - MIN_RUNTIME_QUALITY_SCALE))
            .coerceIn(0f, 1f)
        return floor + (1f - floor) * normalized
    }

    private fun drawStarsAndPlanets(dt: Float, timeSeconds: Float) {
        val count = effectiveStarCount()
        starBuffer.clear()
        planetBuffer.clear()
        lineBuffer.clear()
        var starVertexCount = 0
        var planetVertexCount = 0
        var trailVertexCount = 0
        val pxToNdcX = 2f / width.toFloat()
        val pxToNdcY = 2f / height.toFloat()
        val wrappedTime = wrapPositive(timeSeconds, 240f)
        val starTemperature = config.starTemperature.coerceIn(-1f, 1f)

        for (i in 0 until count) {
            val zVelocity = config.flightSpeed * starSpeed[i]
            starZ[i] -= zVelocity * dt
            val lateralScale = config.starDirectionDrift * config.flightSpeed * dt
            starX[i] += starDriftX[i] * lateralScale
            starY[i] += starDriftY[i] * lateralScale

            val rawProjectedX = projectX(starX[i], starZ[i])
            val rawProjectedY = projectY(starY[i], starZ[i])
            if (starZ[i] <= 0.035f || (starZ[i] < 0.15f && (abs(rawProjectedX) > 1.45f || abs(rawProjectedY) > 1.45f))) {
                resetStar(i, randomDepth = false)
                continue
            }

            var projectedX = rawProjectedX
            var projectedY = rawProjectedY
            if (projectedX < -1.18f || projectedX > 1.18f || projectedY < -1.18f || projectedY > 1.18f) {
                continue
            }

            starSpawnFade[i] = (starSpawnFade[i] + dt * 0.42f).coerceAtMost(1f)
            val spawnFade = smooth01(starSpawnFade[i])
            val farFade = ((1.88f - starZ[i]) / 0.54f).coerceIn(0f, 1f).pow(1.35f)
            val fadeIn = min(spawnFade, farFade)
            if (fadeIn <= 0.003f) continue

            val distanceCurve = ((1.28f - starZ[i]) / 1.23f).coerceIn(0f, 1f).pow(1.18f)
            val scale = 1.0f / sqrt(starZ[i] + 0.18f)
            val baseSize = starBaseSize[i]
            val glowMultiplier = if (config.glowEnabled) 1.18f else 0.88f
            var pointSize = (baseSize * (1.55f + scale * 3.65f) * glowMultiplier).coerceIn(0.75f, 30.0f)
            pointSize *= when (starType[i]) {
                TYPE_WHITE_DWARF -> 0.76f
                TYPE_RED_GIANT -> 1.24f
                TYPE_BLUE_GIANT -> 1.14f
                TYPE_BROWN_DWARF -> 0.72f
                TYPE_NEUTRON -> 0.58f
                else -> 1f
            }
            pointSize = pointSize.coerceIn(0.65f, 36.0f)

            val minBrightness = min(config.starMinBrightness, config.starMaxBrightness).coerceIn(0f, 2.2f)
            val maxBrightness = max(config.starMinBrightness, config.starMaxBrightness).coerceIn(0.02f, 2.2f)
            val distanceBrightness = minBrightness + (maxBrightness - minBrightness) * distanceCurve
            var alpha = distanceBrightness * starLuminosity[i] * fadeIn
            alpha *= when (starType[i]) {
                TYPE_NEUTRON -> 0.40f + 0.60f * (0.5f + 0.5f * sin(wrappedTime * 8.0f + starPulsePhase[i]))
                TYPE_BROWN_DWARF -> 0.60f
                TYPE_RED_GIANT -> 1.08f
                TYPE_BLUE_GIANT -> 1.12f
                else -> 1f
            }
            val lensedStar = applyBlackHoleLensing(projectedX, projectedY, alpha)
            projectedX = lensedStar[0]
            projectedY = lensedStar[1]
            alpha = lensedStar[2] * visualVignette(projectedX, projectedY)

            val starRed = adjustedStarR(starR[i], starTemperature)
            val starGreen = adjustedStarG(starG[i], starTemperature)
            val starBlue = adjustedStarB(starB[i], starTemperature)

            if (config.trailsEnabled && starZ[i] <= 0.60f && starZ[i] >= 0.045f) {
                val trailBackTime = dt * 4.2f
                val previousZ = starZ[i] + config.flightSpeed * starSpeed[i] * trailBackTime
                val previousRawX = projectX(starX[i] - starDriftX[i] * config.starDirectionDrift * config.flightSpeed * trailBackTime, previousZ)
                val previousRawY = projectY(starY[i] - starDriftY[i] * config.starDirectionDrift * config.flightSpeed * trailBackTime, previousZ)
                val closeness = ((0.62f - starZ[i]) / 0.58f).coerceIn(0f, 1f)
                val trailAlpha = (0.06f + closeness * 0.22f) * spawnFade
                val lensedPrev = applyBlackHoleLensing(previousRawX, previousRawY, trailAlpha)
                val previousX = lensedPrev[0]
                val previousY = lensedPrev[1]
                val previousAlpha = lensedPrev[2] * visualVignette(previousX, previousY)
                val currentAlpha = trailAlpha * 0.55f * visualVignette(projectedX, projectedY)
                putLineVertex(lineBuffer, previousX, previousY, starRed, starGreen, starBlue, previousAlpha)
                putLineVertex(lineBuffer, projectedX, projectedY, starRed, starGreen, starBlue, currentAlpha)
                trailVertexCount += 2
            }

            val binaryFade = if (starIsBinary[i]) ((0.225f - starZ[i]) / 0.120f).coerceIn(0f, 1f).let { smooth01(it) } else 0f
            if (alpha > 0.004f) {
                if (binaryFade > 0.015f) {
                    val orbitPx = pointSize * binarySeparation[i] * (0.70f + binaryFade * 0.68f)
                    val angle = binaryPhase[i] + wrappedTime * binarySpeed[i]
                    val localX = cos(angle) * orbitPx
                    val localY = sin(angle) * orbitPx * binaryTilt[i] * binaryEccentricity[i]
                    val orientation = binaryOrbitAngle[i]
                    val rotatedX = localX * cos(orientation) - localY * sin(orientation)
                    val rotatedY = localX * sin(orientation) + localY * cos(orientation)
                    val companionMass = binaryMassRatio[i].coerceIn(0.28f, 1.25f)
                    val totalMass = 1.0f + companionMass
                    val primaryOffset = companionMass / totalMass
                    val companionOffset = 1.0f / totalMass
                    val primaryX = projectedX - rotatedX * primaryOffset * pxToNdcX
                    val primaryY = projectedY - rotatedY * primaryOffset * pxToNdcY
                    val companionX = projectedX + rotatedX * companionOffset * pxToNdcX
                    val companionY = projectedY + rotatedY * companionOffset * pxToNdcY
                    val centerAlpha = alpha * (1f - binaryFade * 0.90f)
                    if (centerAlpha > 0.006f) {
                        putPoint(starBuffer, projectedX, projectedY, pointSize, starRed, starGreen, starBlue, centerAlpha.coerceIn(0f, 1.05f))
                        starVertexCount++
                    }
                    val primarySize = (pointSize * (0.78f + (1.0f - companionMass / 1.25f) * 0.22f + binaryFade * 0.08f)).coerceAtLeast(0.75f)
                    val companionSize = (pointSize * binaryCompanionSize[i]).coerceAtLeast(0.65f)
                    putPoint(starBuffer, primaryX, primaryY, primarySize, starRed, starGreen, starBlue, (alpha * binaryFade * 0.98f).coerceIn(0f, 1.18f))
                    starVertexCount++
                    putPoint(
                        starBuffer,
                        companionX,
                        companionY,
                        companionSize,
                        adjustedStarR(binaryR[i], starTemperature),
                        adjustedStarG(binaryG[i], starTemperature),
                        adjustedStarB(binaryB[i], starTemperature),
                        (alpha * binaryFade * binaryCompanionLuminosity[i] * 0.90f).coerceIn(0f, 1.10f)
                    )
                    starVertexCount++
                } else {
                    putPoint(starBuffer, projectedX, projectedY, pointSize, starRed, starGreen, starBlue, alpha.coerceIn(0f, 1.28f))
                    starVertexCount++
                }
            }

            val closeFade = ((0.135f - starZ[i]) / 0.075f).coerceIn(0f, 1f)
            if (starIsSystem[i] && !starIsBinary[i] && closeFade > 0f) {
                val pCount = planetCount[i]
                for (p in 0 until pCount) {
                    val index = i * MAX_PLANETS_PER_SYSTEM + p
                    val orbitPx = pointSize * planetOrbit[index] * (0.78f + closeFade * 0.5f)
                    val angle = planetPhase[index] + wrappedTime * planetSpeed[index]
                    val px = projectedX + cos(angle) * orbitPx * pxToNdcX
                    val py = projectedY + sin(angle) * orbitPx * planetTilt[index] * pxToNdcY
                    val pSize = (pointSize * planetSize[index] * (0.56f + closeFade * 0.38f)).coerceIn(0.65f, max(0.9f, pointSize * 0.28f))
                    val minPlanetBrightness = min(config.planetMinBrightness, config.planetMaxBrightness).coerceIn(0f, 2.0f)
                    val maxPlanetBrightness = max(config.planetMinBrightness, config.planetMaxBrightness).coerceIn(0.05f, 2.0f)
                    val planetDistanceBrightness = minPlanetBrightness + (maxPlanetBrightness - minPlanetBrightness) * closeFade.pow(1.55f)
                    val parentSizeInfluence = (pointSize / 24.0f).coerceIn(0.0f, 1.0f)
                    val parentColorInfluence = (0.2126f * starR[i] + 0.7152f * starG[i] + 0.0722f * starB[i]).coerceIn(0.45f, 1.12f)
                    val parentLight = (0.60f + starLuminosity[i] * 0.28f + parentSizeInfluence * 0.22f) * parentColorInfluence
                    var pAlpha = (closeFade * closeFade * planetDistanceBrightness * parentLight * 0.82f).coerceIn(0f, 1.15f)
                    val litR = (planetR[index] * 0.82f + starR[i] * 0.18f).coerceIn(0f, 1f)
                    val litG = (planetG[index] * 0.82f + starG[i] * 0.18f).coerceIn(0f, 1f)
                    val litB = (planetB[index] * 0.82f + starB[i] * 0.18f).coerceIn(0f, 1f)
                    val lensedPlanet = applyBlackHoleLensing(px, py, pAlpha)
                    val finalPx = lensedPlanet[0]
                    val finalPy = lensedPlanet[1]
                    pAlpha = lensedPlanet[2] * visualVignette(finalPx, finalPy)
                    if (finalPx > -1.08f && finalPx < 1.08f && finalPy > -1.08f && finalPy < 1.08f && pSize < pointSize) {
                        putPoint(planetBuffer, finalPx, finalPy, pSize, litR, litG, litB, pAlpha)
                        planetVertexCount++
                    }
                }
            }
        }

        statsVisibleStars = starVertexCount
        statsVisiblePlanets = planetVertexCount

        if (trailVertexCount > 0) {
            lineBuffer.flip()
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
            drawLineBuffer(lineBuffer, trailVertexCount)
        }
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        if (starVertexCount > 0) {
            starBuffer.flip()
            drawPointBuffer(starBuffer, starVertexCount)
        }
        if (planetVertexCount > 0) {
            planetBuffer.flip()
            drawPointBuffer(planetBuffer, planetVertexCount)
        }
    }

    private fun drawDust(dt: Float) {
        statsVisibleDust = 0
        val amount = (config.dustAmount * scaledQualityFraction(0.62f)).coerceIn(0f, 1f)
        if (amount <= 0.002f) return
        val count = (MAX_DUST * amount).toInt().coerceIn(0, MAX_DUST)
        if (count <= 0) return

        dustBuffer.clear()
        var vertexCount = 0
        for (i in 0 until count) {
            dustZ[i] -= config.flightSpeed * dustSpeed[i] * 1.22f * dt
            val projectedX = projectX(dustX[i], dustZ[i])
            val projectedY = projectY(dustY[i], dustZ[i])
            if (dustZ[i] <= 0.040f || (dustZ[i] < 0.14f && (abs(projectedX) > 1.55f || abs(projectedY) > 1.55f))) {
                resetDust(i, randomDepth = false)
                continue
            }
            if (projectedX < -1.12f || projectedX > 1.12f || projectedY < -1.12f || projectedY > 1.12f) continue

            dustSpawnFade[i] = (dustSpawnFade[i] + dt * 0.55f).coerceAtMost(1f)
            val spawnFade = smooth01(dustSpawnFade[i])
            val farFade = smooth01(((1.55f - dustZ[i]) / 0.70f).coerceIn(0f, 1f))
            val close = ((0.72f - dustZ[i]) / 0.68f).coerceIn(0f, 1f)
            val speedVisibility = (0.45f + config.flightSpeed * 1.25f).coerceIn(0.45f, 1.25f)
            val alpha = dustAlpha[i] * (0.55f + close * 1.20f) * spawnFade * farFade * speedVisibility *
                visualVignette(projectedX, projectedY)
            if (alpha <= 0.002f) continue

            val pointSize = (dustBaseSize[i] * (0.82f + close * 2.20f)).coerceIn(0.45f, 3.25f)
            putPoint(dustBuffer, projectedX, projectedY, pointSize, 0.58f, 0.66f, 0.82f, alpha.coerceIn(0f, 0.22f))
            vertexCount++
        }

        if (vertexCount == 0) return
        statsVisibleDust = vertexCount
        dustBuffer.flip()
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        drawPointBuffer(dustBuffer, vertexCount)
    }

    private fun drawComets(dt: Float) {
        statsVisibleComets = 0
        val frequency = config.cometFrequency.coerceIn(0f, 1f)
        if (frequency <= 0.002f) return

        lineBuffer.clear()
        var vertexCount = 0
        for (i in 0 until MAX_COMETS) {
            cometAge[i] += dt
            if (!cometActive[i]) {
                if (cometAge[i] >= 0f) resetComet(i, randomDepth = false)
                continue
            }

            cometX[i] += cometVx[i] * dt
            cometY[i] += cometVy[i] * dt
            if (cometAge[i] >= cometLife[i] || cometX[i] < -1.55f || cometX[i] > 1.55f || cometY[i] < -1.45f || cometY[i] > 1.45f) {
                resetComet(i, randomDepth = false)
                continue
            }

            val speed = sqrt(cometVx[i] * cometVx[i] + cometVy[i] * cometVy[i]).coerceAtLeast(0.001f)
            val nx = cometVx[i] / speed
            val ny = cometVy[i] / speed
            val tailX = cometX[i] - nx * cometLength[i]
            val tailY = cometY[i] - ny * cometLength[i]
            val lifeProgress = (cometAge[i] / cometLife[i]).coerceIn(0f, 1f)
            val fadeIn = smooth01((lifeProgress / 0.16f).coerceIn(0f, 1f))
            val fadeOut = 1f - smooth01(((lifeProgress - 0.62f) / 0.38f).coerceIn(0f, 1f))
            val alpha = cometAlpha[i] * fadeIn * fadeOut * visualVignette(cometX[i], cometY[i])
            if (alpha <= 0.004f) continue

            putLineVertex(lineBuffer, tailX, tailY, cometR[i], cometG[i], cometB[i], alpha * 0.12f)
            putLineVertex(lineBuffer, cometX[i], cometY[i], cometR[i], cometG[i], cometB[i], alpha)
            vertexCount += 2
        }

        if (vertexCount == 0) return
        statsVisibleComets = vertexCount / 2
        lineBuffer.flip()
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        drawLineBuffer(lineBuffer, vertexCount)
    }

    private fun drawBlackHoles(dt: Float, timeSeconds: Float) {
        clearBlackHoleLensCache()
        statsActiveBlackHoles = 0
        statsActiveBlackHoleLenses = 0
        if (!config.blackHolesEnabled || config.blackHoleChance <= 0.001f) return
        val wrappedTime = wrapPositive(timeSeconds, 240f)
        val pxToNdcX = 2f / width.toFloat()
        val pxToNdcY = 2f / height.toFloat()
        blackHoleCoreBuffer.clear()
        blackHoleDiskBuffer.clear()
        var coreCount = 0
        var diskCount = 0

        for (i in 0 until MAX_BLACK_HOLES) {
            val travel = config.flightSpeed * blackHoleSpeed[i] * dt * 0.72f
            blackHoleZ[i] -= travel
            blackHoleX[i] += blackHoleDriftX[i] * config.flightSpeed * dt * 0.12f
            blackHoleY[i] += blackHoleDriftY[i] * config.flightSpeed * dt * 0.12f
            blackHoleRot[i] = wrapAngle(blackHoleRot[i] + blackHoleSpin[i] * dt * 0.35f)

            val projectedX = projectX(blackHoleX[i], blackHoleZ[i])
            val projectedY = projectY(blackHoleY[i], blackHoleZ[i])
            if (blackHoleZ[i] <= 0.10f || abs(projectedX) > 1.72f || abs(projectedY) > 1.72f) {
                resetBlackHole(i, randomDepth = false)
                continue
            }
            if (!blackHoleActive[i]) continue
            if (rendererAgeSeconds < BLACK_HOLE_STARTUP_DELAY_SECONDS) {
                if (blackHoleZ[i] < 1.35f) {
                    resetBlackHole(i, randomDepth = false)
                }
                continue
            }

            val coreRadiusNdc = blackHoleCoreRadiusNdc(i)
            val coreSizePx = (coreRadiusNdc * min(width, height).toFloat()).coerceIn(18f, 118f)
            val influence = blackHoleInfluenceRadiusNdc(i)
            val coreVisibleMargin = coreRadiusNdc * 1.65f
            val bodyVisible = projectedX + coreVisibleMargin >= -1.10f &&
                projectedX - coreVisibleMargin <= 1.10f &&
                projectedY + coreVisibleMargin >= -1.10f &&
                projectedY - coreVisibleMargin <= 1.10f
            if (!bodyVisible) {
                if (abs(projectedX) > 1.32f || abs(projectedY) > 1.32f) {
                    resetBlackHole(i, randomDepth = false)
                }
                continue
            }
            val edgeMeasure = max(abs(projectedX), abs(projectedY))
            val edgeLensFade = (1f - smooth01(((edgeMeasure - 0.78f) / 0.34f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
            if (edgeLensFade <= 0.04f) {
                continue
            }
            blackHoleLensActive[i] = true
            blackHoleProjectedX[i] = projectedX
            blackHoleProjectedY[i] = projectedY
            blackHoleCoreRadius[i] = coreRadiusNdc
            blackHoleInfluenceRadius[i] = influence * edgeLensFade
            statsActiveBlackHoles++
            statsActiveBlackHoleLenses++

            // v0.17 used increasing radius by segment, which could look like a faint stray spiral.
            // This version uses compact elliptical rings, then draws the black core after the disk.
            val visibility = smooth01(((1.95f - blackHoleZ[i]) / 1.45f).coerceIn(0f, 1f))
                .coerceAtLeast(0.22f) * edgeLensFade
            val diskRadiusPx = coreSizePx * 0.98f
            val diskHeightPx = diskRadiusPx * (0.18f + blackHoleTilt[i] * 0.20f)
            val segmentCount = 28

            for (seg in 0 until segmentCount) {
                val angle = blackHoleRot[i] + wrappedTime * (0.45f + blackHoleDiskHue[i] * 0.16f) +
                    seg * ((Math.PI * 2.0) / segmentCount.toDouble()).toFloat()
                val ripple = sin(angle * 2.0f + blackHoleDiskHue[i] * 4.0f)
                val radiusJitter = 1.0f + ripple * 0.055f
                val ox = cos(angle) * diskRadiusPx * radiusJitter * pxToNdcX
                val oy = sin(angle) * diskHeightPx * radiusJitter * pxToNdcY

                // Doppler-ish front/back brightness without making a spiral pattern.
                val front = (0.5f + 0.5f * sin(angle + blackHoleRot[i])).coerceIn(0f, 1f)
                val heat = (0.55f + front * 0.45f).coerceIn(0f, 1f)
                val r = (0.86f + heat * 0.14f).coerceIn(0f, 1f)
                val g = (0.30f + heat * 0.46f).coerceIn(0f, 1f)
                val b = (0.07f + blackHoleDiskHue[i] * 0.22f + heat * 0.10f).coerceIn(0f, 1f)
                val alpha = (0.055f + heat * 0.135f) * visibility
                val pointSize = (coreSizePx * (0.060f + heat * 0.055f)).coerceIn(2.0f, 7.2f)
                putPoint(blackHoleDiskBuffer, projectedX + ox, projectedY + oy, pointSize, r, g, b, alpha)
                diskCount++
            }

            // A few compact inner hot points add texture without creating a large ghost ring.
            for (seg in 0 until 8) {
                val angle = blackHoleRot[i] * 1.2f - wrappedTime * 0.36f +
                    seg * ((Math.PI * 2.0) / 8.0).toFloat()
                val ox = cos(angle) * diskRadiusPx * 0.54f * pxToNdcX
                val oy = sin(angle) * diskHeightPx * 0.54f * pxToNdcY
                putPoint(
                    blackHoleDiskBuffer,
                    projectedX + ox,
                    projectedY + oy,
                    (coreSizePx * 0.045f).coerceIn(1.8f, 5.0f),
                    1.0f,
                    0.76f,
                    0.34f,
                    0.08f * visibility
                )
                diskCount++
            }

            // Outer shadow + event horizon. Drawn after disk so the center stays black.
            putPoint(blackHoleCoreBuffer, projectedX, projectedY, coreSizePx * 1.35f, 0f, 0f, 0f, 0.46f * edgeLensFade)
            coreCount++
            putPoint(blackHoleCoreBuffer, projectedX, projectedY, coreSizePx * 0.92f, 0f, 0f, 0f, 0.98f * edgeLensFade)
            coreCount++
        }

        if (diskCount > 0) {
            blackHoleDiskBuffer.flip()
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
            drawPointBuffer(blackHoleDiskBuffer, diskCount)
        }
        if (coreCount > 0) {
            blackHoleCoreBuffer.flip()
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            drawPointBuffer(blackHoleCoreBuffer, coreCount)
        }
    }

    private fun drawNebulas(dt: Float, timeSeconds: Float) {
        statsVisibleNebulas = 0
        if (!config.nebulasEnabled || config.nebulaCount <= 0) return
        val count = effectiveNebulaCount()
        nebulaBuffer.clear()
        var vertexCount = 0
        val lobeCount = effectiveNebulaLobes()
        val motion = config.nebulaMotion.coerceIn(0f, 1f)
        val nebulaMotionSpeed = config.flightSpeed * (0.36f + motion * 1.18f)
        val paletteIntensity = config.nebulaPaletteIntensity.coerceIn(0.35f, 1.35f)

        for (i in 0 until count) {
            val zStep = nebulaMotionSpeed * nebulaSpeed[i] * dt
            nebulaZ[i] -= zStep
            val depthDriftScale = (nebulaZ[i] / 1.20f).coerceIn(0.18f, 1f)
            nebulaX[i] += nebulaDriftX[i] * nebulaMotionSpeed * dt * depthDriftScale
            nebulaY[i] += nebulaDriftY[i] * nebulaMotionSpeed * dt * depthDriftScale
            nebulaRot[i] = wrapAngle(nebulaRot[i] + nebulaSpin[i] * (0.11f + motion * 0.19f) * dt)
            nebulaUvX[i] = wrapPositive(nebulaUvX[i] + nebulaUvSpeedX[i] * (0.018f + motion * 0.036f) * dt, 32f)
            nebulaUvY[i] = wrapPositive(nebulaUvY[i] + nebulaUvSpeedY[i] * (0.018f + motion * 0.036f) * dt, 32f)
            nebulaSpawnFade[i] = (nebulaSpawnFade[i] + dt * (0.28f + motion * 0.20f)).coerceAtMost(1f)

            if (nebulaZ[i] <= 0.14f) {
                resetNebula(i, randomDepth = false)
                continue
            }

            val displayZ = nebulaZ[i]
            val projectedX = projectX(nebulaX[i], displayZ)
            val projectedY = projectY(nebulaY[i], displayZ)

            val distanceProgress = ((3.10f - displayZ) / 2.92f).coerceIn(0f, 1f)
            val farFade = smooth01(((3.18f - displayZ) / 0.96f).coerceIn(0f, 1f))
            val spawnFade = (0.22f + smooth01(nebulaSpawnFade[i]) * 0.78f).coerceIn(0f, 1f)
            val nearFade = smooth01(((displayZ - 0.18f) / 0.48f).coerceIn(0f, 1f))
            val edgeMeasure = max(abs(projectedX), abs(projectedY))
            val edgeFade = (1f - smooth01(((edgeMeasure - 1.10f) / 0.62f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
            val fullFade = spawnFade * farFade * nearFade * edgeFade
            if (fullFade <= 0.0015f) continue

            val closeBoost = distanceProgress.pow(0.74f) * nearFade
            val approachDiffuse = (1f - nearFade)
            val softSize = (nebulaSize[i] / (displayZ * 0.84f)).coerceIn(0.08f, 1.72f) * (0.94f + approachDiffuse * 0.10f)
            val alphaBase = (0.054f * config.nebulaBrightness * (0.70f + closeBoost * 1.22f) / displayZ.pow(0.08f) * fullFade).coerceIn(0.002f, 0.46f)
            if (alphaBase <= 0.0015f) continue

            val w = softSize
            val h = softSize * (0.64f + 0.14f * sin(nebulaRot[i]))
            if (projectedX + w * 1.35f < -1.28f || projectedX - w * 1.35f > 1.28f || projectedY + h * 1.35f < -1.28f || projectedY - h * 1.35f > 1.28f) {
                continue
            }

            val uvScale = 0.74f + closeBoost * 0.62f
            val uBase = nebulaUvX[i] + timeSeconds * nebulaUvSpeedX[i] * 0.010f
            val vBase = nebulaUvY[i] + timeSeconds * nebulaUvSpeedY[i] * 0.010f
            val nebulaRed = intensifiedColor(nebulaR[i], paletteIntensity)
            val nebulaGreen = intensifiedColor(nebulaG[i], paletteIntensity)
            val nebulaBlue = intensifiedColor(nebulaB[i], paletteIntensity)
            val vignette = visualVignette(projectedX, projectedY)

            putNebulaQuad(nebulaBuffer, projectedX, projectedY, w, h, nebulaRed, nebulaGreen, nebulaBlue, alphaBase * (0.72f + nearFade * 0.10f) * vignette, uBase, vBase, uvScale)
            vertexCount += 6
            statsVisibleNebulas++

            for (lobe in 1 until lobeCount) {
                val angle = nebulaRot[i] + lobe * 1.43f
                val wobble = sin(nebulaRot[i] * 0.71f + lobe * 2.11f)
                val offset = softSize * (0.10f + 0.045f * lobe) * (0.72f + closeBoost * 0.18f)
                val lx = projectedX + cos(angle) * offset * 0.72f
                val ly = projectedY + sin(angle * 1.17f) * offset * 0.48f
                val lw = w * (0.30f + 0.055f * lobe) * (0.86f + closeBoost * 0.08f + approachDiffuse * 0.04f)
                val lh = h * (0.26f + 0.045f * ((lobe + 2) % 4)) * (0.86f + closeBoost * 0.08f + approachDiffuse * 0.04f)
                val tintWarm = if (lobe % 2 == 0) 1.06f else 0.92f
                val tintCool = if (lobe % 3 == 0) 1.10f else 0.96f
                val lr = (nebulaRed * tintWarm + wobble * 0.035f).coerceIn(0f, 1f)
                val lg = (nebulaGreen * (0.96f + wobble * 0.030f)).coerceIn(0f, 1f)
                val lb = (nebulaBlue * tintCool - wobble * 0.025f).coerceIn(0f, 1f)
                val la = alphaBase * ((0.54f - lobe * 0.040f).coerceAtLeast(0.24f)) * visualVignette(lx, ly)
                val lobeUvScale = uvScale * (1.08f + lobe * 0.10f)
                putNebulaQuad(
                    nebulaBuffer,
                    lx,
                    ly,
                    lw,
                    lh,
                    lr,
                    lg,
                    lb,
                    la,
                    uBase + lobe * 0.137f + wobble * 0.035f,
                    vBase + lobe * 0.091f - wobble * 0.025f,
                    lobeUvScale
                )
                vertexCount += 6
            }
        }

        if (vertexCount == 0) return
        nebulaBuffer.flip()
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(nebulaProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, nebulaTexture)
        GLES20.glUniform1i(nebulaTextureHandle, 0)
        GLES20.glUniform1f(nebulaTimeHandle, wrapPositive(timeSeconds, 240f))
        val stride = QUAD_FLOATS * FLOAT_SIZE_BYTES
        nebulaBuffer.position(0)
        GLES20.glVertexAttribPointer(nebulaPositionHandle, 2, GLES20.GL_FLOAT, false, stride, nebulaBuffer)
        GLES20.glEnableVertexAttribArray(nebulaPositionHandle)
        nebulaBuffer.position(2)
        GLES20.glVertexAttribPointer(nebulaUvHandle, 2, GLES20.GL_FLOAT, false, stride, nebulaBuffer)
        GLES20.glEnableVertexAttribArray(nebulaUvHandle)
        nebulaBuffer.position(4)
        GLES20.glVertexAttribPointer(nebulaColorHandle, 4, GLES20.GL_FLOAT, false, stride, nebulaBuffer)
        GLES20.glEnableVertexAttribArray(nebulaColorHandle)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
        GLES20.glDisableVertexAttribArray(nebulaPositionHandle)
        GLES20.glDisableVertexAttribArray(nebulaUvHandle)
        GLES20.glDisableVertexAttribArray(nebulaColorHandle)
        nebulaBuffer.position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    private fun applyBlackHoleLensing(x: Float, y: Float, alpha: Float): FloatArray {
        var lx = x
        var ly = y
        var la = alpha
        if (statsActiveBlackHoleLenses <= 0) {
            lensingScratch[0] = lx
            lensingScratch[1] = ly
            lensingScratch[2] = la
            return lensingScratch
        }
        if (config.blackHolesEnabled && config.blackHoleChance > 0.001f) {
            for (i in 0 until MAX_BLACK_HOLES) {
                if (!blackHoleLensActive[i]) continue
                val bhX = blackHoleProjectedX[i]
                val bhY = blackHoleProjectedY[i]
                val influence = blackHoleInfluenceRadius[i]
                val dx = lx - bhX
                val dy = ly - bhY
                val dist2 = dx * dx + dy * dy
                if (dist2 >= influence * influence) continue
                val dist = sqrt(max(0.00001f, dist2))
                val norm = (1f - dist / influence).coerceIn(0f, 1f)
                val bend = influence * (0.10f + norm * 0.20f)
                lx += (dx / dist) * bend * norm
                ly += (dy / dist) * bend * norm
                if (dist < blackHoleCoreRadius[i] * 1.05f) {
                    la *= 0.12f
                } else {
                    la *= (1.0f + norm * 0.10f)
                }
            }
        }
        lensingScratch[0] = lx
        lensingScratch[1] = ly
        lensingScratch[2] = la
        return lensingScratch
    }

    private fun clearBlackHoleLensCache() {
        for (i in 0 until MAX_BLACK_HOLES) {
            blackHoleLensActive[i] = false
            blackHoleProjectedX[i] = 0f
            blackHoleProjectedY[i] = 0f
            blackHoleCoreRadius[i] = 0f
            blackHoleInfluenceRadius[i] = 0f
        }
    }

    private fun blackHoleCoreRadiusNdc(i: Int): Float {
        return (blackHoleSize[i] / (max(0.18f, blackHoleZ[i]) * 0.96f)).coerceIn(0.040f, 0.13f)
    }

    private fun blackHoleInfluenceRadiusNdc(i: Int): Float {
        return (blackHoleCoreRadiusNdc(i) * 3.4f).coerceIn(0.10f, 0.34f)
    }

    private fun drawPointBuffer(buffer: FloatBuffer, vertexCount: Int) {
        GLES20.glUseProgram(starProgram)
        val stride = POINT_FLOATS * FLOAT_SIZE_BYTES
        buffer.position(0)
        GLES20.glVertexAttribPointer(starPositionHandle, 2, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(starPositionHandle)
        buffer.position(2)
        GLES20.glVertexAttribPointer(starPointSizeHandle, 1, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(starPointSizeHandle)
        buffer.position(3)
        GLES20.glVertexAttribPointer(starColorHandle, 4, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(starColorHandle)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, vertexCount)
        GLES20.glDisableVertexAttribArray(starPositionHandle)
        GLES20.glDisableVertexAttribArray(starPointSizeHandle)
        GLES20.glDisableVertexAttribArray(starColorHandle)
        buffer.position(0)
    }

    private fun drawLineBuffer(buffer: FloatBuffer, vertexCount: Int) {
        GLES20.glUseProgram(lineProgram)
        val stride = LINE_FLOATS * FLOAT_SIZE_BYTES
        buffer.position(0)
        GLES20.glVertexAttribPointer(linePositionHandle, 2, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(linePositionHandle)
        buffer.position(2)
        GLES20.glVertexAttribPointer(lineColorHandle, 4, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(lineColorHandle)
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, vertexCount)
        GLES20.glDisableVertexAttribArray(linePositionHandle)
        GLES20.glDisableVertexAttribArray(lineColorHandle)
        buffer.position(0)
    }

    private fun resetClusters() {
        for (i in 0 until MAX_CLUSTERS) {
            val angle = randomRange(-0.60f, 0.65f)
            val radius = randomRange(0.18f, 0.78f)
            clusterCenterX[i] = cos(angle) * radius + centeredNoise() * 0.10f
            clusterCenterY[i] = sin(angle * 1.35f) * radius * 0.55f + centeredNoise() * 0.10f
            clusterWidth[i] = randomRange(0.12f, 0.34f)
        }
    }

    private fun resetBlackHole(i: Int, randomDepth: Boolean) {
        val chance = config.blackHoleChance.coerceIn(0f, 0.95f)
        val active = config.blackHolesEnabled && random.nextFloat() < (0.02f + chance * 0.65f)
        blackHoleActive[i] = active
        val z = if (active) {
            if (randomDepth) randomRange(1.20f, 3.60f) else randomRange(2.20f, 4.20f)
        } else {
            if (randomDepth) randomRange(4.60f, 7.20f) else randomRange(5.20f, 8.20f)
        }
        val screenX = if (active) randomRange(-0.60f, 0.60f) else randomRange(-1.00f, 1.00f)
        val screenY = if (active) randomRange(-0.48f, 0.48f) else randomRange(-0.90f, 0.90f)
        blackHoleZ[i] = z
        blackHoleX[i] = screenX * z * aspect * FIELD_OF_VIEW
        blackHoleY[i] = screenY * z * FIELD_OF_VIEW
        blackHoleSize[i] = if (active) randomRange(0.12f, 0.22f) else randomRange(0.10f, 0.18f)
        blackHoleSpeed[i] = randomRange(0.42f, 0.88f)
        val driftAngle = randomRange(0f, (Math.PI * 2.0).toFloat())
        val driftAmount = randomRange(0.012f, 0.042f)
        blackHoleDriftX[i] = cos(driftAngle) * driftAmount
        blackHoleDriftY[i] = sin(driftAngle) * driftAmount
        blackHoleSpin[i] = randomRange(-1.0f, 1.0f).let { if (abs(it) < 0.25f) it + 0.35f else it }
        blackHoleRot[i] = randomRange(0f, (Math.PI * 2.0).toFloat())
        blackHoleTilt[i] = randomRange(0.25f, 0.95f)
        blackHoleDiskHue[i] = randomRange(0f, 1f)
    }

    private fun resetFlybySystem(i: Int, randomDepth: Boolean) {
        val z = if (randomDepth) randomRange(0.46f, 3.75f) else randomRange(2.20f, 4.35f)
        val bandAngle = -0.24f
        val closeRoute = random.nextFloat() < 0.78f
        val routeWidth = if (closeRoute) randomRange(0.10f, 0.42f) else randomRange(0.42f, 0.92f)
        val along = centeredNoise() * routeWidth * (0.96f + config.galacticPlaneStrength * 0.36f)
        val offset = centeredNoise() * routeWidth * (0.42f - config.galacticPlaneStrength * 0.12f).coerceIn(0.20f, 0.42f)
        var screenX = along * cos(bandAngle) - offset * sin(bandAngle)
        var screenY = along * sin(bandAngle) + offset * cos(bandAngle)
        if (!closeRoute && random.nextFloat() < 0.35f) {
            screenX = randomRange(-1.05f, 1.05f)
            screenY = randomRange(-1.00f, 1.00f)
        }
        screenX = screenX.coerceIn(-1.12f, 1.12f)
        screenY = screenY.coerceIn(-1.08f, 1.08f)

        flybyZ[i] = z
        flybyX[i] = screenX * z * aspect * FIELD_OF_VIEW
        flybyY[i] = screenY * z * FIELD_OF_VIEW
        flybySpeed[i] = randomRange(0.72f, 1.36f)
        val driftAngle = randomRange(0f, (Math.PI * 2.0).toFloat())
        val driftAmount = randomRange(0.008f, 0.044f)
        flybyDriftX[i] = cos(driftAngle) * driftAmount
        flybyDriftY[i] = sin(driftAngle) * driftAmount
        flybyBaseSize[i] = weightedFlybySize()
        flybySpawnFade[i] = if (randomDepth) randomRange(0.45f, 1.0f) else 0f
        setFlybyStarColor(i)
        flybyPlanetCount[i] = 2 + random.nextInt(MAX_FLYBY_PLANETS - 1)
        resetFlybyPlanets(i)
    }

    private fun weightedFlybySize(): Float {
        val roll = random.nextFloat()
        return when {
            roll < 0.58f -> randomRange(0.58f, 0.92f)
            roll < 0.86f -> randomRange(0.92f, 1.26f)
            roll < 0.97f -> randomRange(1.26f, 1.74f)
            else -> randomRange(1.74f, 2.40f)
        }
    }

    private fun resetFlybyPlanets(starIndex: Int) {
        val count = flybyPlanetCount[starIndex]
        for (p in 0 until MAX_FLYBY_PLANETS) {
            val index = starIndex * MAX_FLYBY_PLANETS + p
            if (p < count) {
                flybyPlanetOrbit[index] = randomRange(0.86f + p * 0.34f, 1.28f + p * 0.48f)
                flybyPlanetPhase[index] = randomRange(0f, (Math.PI * 2.0).toFloat())
                flybyPlanetSpeed[index] = randomRange(-1.15f, 1.15f).let { if (abs(it) < 0.24f) it + 0.36f else it }
                flybyPlanetSize[index] = randomRange(0.085f, 0.235f)
                flybyPlanetTilt[index] = if (random.nextFloat() < 0.22f) randomRange(0.18f, 0.42f) else randomRange(0.46f, 1.00f)
                setFlybyPlanetColor(index)
            } else {
                flybyPlanetOrbit[index] = 0f
                flybyPlanetPhase[index] = 0f
                flybyPlanetSpeed[index] = 0f
                flybyPlanetSize[index] = 0f
                flybyPlanetTilt[index] = 0f
                flybyPlanetR[index] = 0f
                flybyPlanetG[index] = 0f
                flybyPlanetB[index] = 0f
            }
        }
    }

    private fun resetStar(i: Int, randomDepth: Boolean) {
        val z = if (randomDepth) randomRange(0.25f, 1.75f) else randomRange(1.05f, 1.92f)
        val spawn = randomStarSpawnScreenPosition()
        val screenX = spawn.first
        val screenY = spawn.second
        starZ[i] = z
        starX[i] = screenX * z * aspect * FIELD_OF_VIEW
        starY[i] = screenY * z * FIELD_OF_VIEW
        starSpeed[i] = randomRange(0.58f, 1.48f)
        val driftStrength = if (random.nextFloat() < 0.86f) randomRange(0.010f, 0.044f) else randomRange(0.044f, 0.088f)
        val driftAngle = randomRange(0f, (Math.PI * 2.0).toFloat())
        starDriftX[i] = cos(driftAngle) * driftStrength
        starDriftY[i] = sin(driftAngle) * driftStrength
        starSpawnFade[i] = if (randomDepth) randomRange(0.72f, 1.0f) else 0f
        starBaseSize[i] = weightedStarSize()
        setNaturalStarColor(i)
        starPulsePhase[i] = randomRange(0f, (Math.PI * 2.0).toFloat())
        starLuminosity[i] = (starLuminosity[i] * apparentLuminosityMultiplier()).coerceIn(0.16f, 2.55f)
        starBaseSize[i] *= when (starType[i]) {
            TYPE_WHITE_DWARF -> 0.72f
            TYPE_RED_GIANT -> 1.26f
            TYPE_BLUE_GIANT -> 1.16f
            TYPE_BROWN_DWARF -> 0.64f
            TYPE_NEUTRON -> 0.48f
            else -> 1f
        }

        val closeRoute = abs(screenX) < 0.30f && abs(screenY) < 0.30f
        starIsBinary[i] = closeRoute && random.nextFloat() < (config.binaryChance * 1.75f).coerceIn(0f, 0.72f)
        starIsSystem[i] = !starIsBinary[i] && closeRoute && random.nextFloat() < (config.systemChance * 1.75f).coerceIn(0f, 0.65f)
        planetCount[i] = if (starIsSystem[i]) 2 + random.nextInt(3) else 0
        if (starIsSystem[i]) resetPlanetsForStar(i)
        if (starIsBinary[i]) resetBinaryForStar(i)
    }

    private fun resetBinaryForStar(starIndex: Int) {
        binarySeparation[starIndex] = randomRange(0.86f, 1.86f)
        binaryPhase[starIndex] = randomRange(0f, (Math.PI * 2.0).toFloat())
        binarySpeed[starIndex] = randomRange(-1.15f, 1.15f).let { if (abs(it) < 0.28f) it + 0.42f else it }
        binaryMassRatio[starIndex] = randomRange(0.34f, 1.10f)
        binaryCompanionSize[starIndex] = (0.48f + binaryMassRatio[starIndex] * 0.34f + randomRange(-0.08f, 0.08f)).coerceIn(0.42f, 0.92f)
        binaryCompanionLuminosity[starIndex] = (0.56f + binaryMassRatio[starIndex] * 0.32f + randomRange(-0.08f, 0.10f)).coerceIn(0.52f, 1.08f)
        binaryTilt[starIndex] = if (random.nextFloat() < 0.22f) randomRange(0.12f, 0.38f) else randomRange(0.42f, 1.00f)
        binaryOrbitAngle[starIndex] = randomRange(0f, (Math.PI * 2.0).toFloat())
        binaryEccentricity[starIndex] = if (random.nextFloat() < 0.22f) randomRange(0.55f, 0.78f) else randomRange(0.78f, 1.00f)
        setBinaryCompanionColor(starIndex)
    }

    private fun resetPlanetsForStar(starIndex: Int) {
        val count = planetCount[starIndex]
        for (p in 0 until MAX_PLANETS_PER_SYSTEM) {
            val index = starIndex * MAX_PLANETS_PER_SYSTEM + p
            if (p < count) {
                planetOrbit[index] = randomRange(0.95f + p * 0.35f, 1.42f + p * 0.44f)
                planetPhase[index] = randomRange(0f, (Math.PI * 2.0).toFloat())
                planetSpeed[index] = randomRange(-1.30f, 1.30f).let { if (abs(it) < 0.25f) it + 0.35f else it }
                planetSize[index] = randomRange(0.10f, 0.24f)
                planetTilt[index] = if (random.nextFloat() < 0.24f) randomRange(0.12f, 0.35f) else randomRange(0.38f, 1.00f)
                setPlanetColor(index)
            } else {
                planetOrbit[index] = 0f
                planetPhase[index] = 0f
                planetSpeed[index] = 0f
                planetSize[index] = 0f
                planetTilt[index] = 0f
                planetR[index] = 0f
                planetG[index] = 0f
                planetB[index] = 0f
            }
        }
    }

    private fun resetDust(i: Int, randomDepth: Boolean) {
        val z = if (randomDepth) randomRange(0.16f, 1.60f) else randomRange(1.05f, 1.70f)
        val screenX = randomRange(-1.10f, 1.10f)
        val screenY = randomRange(-1.10f, 1.10f)
        dustZ[i] = z
        dustX[i] = screenX * z * aspect * FIELD_OF_VIEW
        dustY[i] = screenY * z * FIELD_OF_VIEW
        dustSpeed[i] = randomRange(0.86f, 1.72f)
        dustBaseSize[i] = randomRange(0.40f, 0.95f)
        dustAlpha[i] = randomRange(0.018f, 0.075f)
        dustSpawnFade[i] = if (randomDepth) randomRange(0.50f, 1.0f) else 0f
    }

    private fun resetNebula(i: Int, randomDepth: Boolean) {
        val z = if (randomDepth) randomRange(0.72f, 3.30f) else randomRange(2.45f, 3.35f)
        val screenX = randomRange(-1.18f, 1.18f)
        val screenY = randomRange(-1.12f, 1.12f)
        nebulaZ[i] = z
        nebulaX[i] = screenX * z * aspect * FIELD_OF_VIEW
        nebulaY[i] = screenY * z * FIELD_OF_VIEW
        nebulaSize[i] = randomRange(0.22f, 0.62f)
        nebulaSpeed[i] = randomRange(0.72f, 1.34f)
        nebulaRot[i] = randomRange(0f, (Math.PI * 2.0).toFloat())
        nebulaSpin[i] = randomRange(-1.0f, 1.0f).let { if (abs(it) < 0.24f) it + 0.31f else it }
        val driftAngle = randomRange(0f, (Math.PI * 2.0).toFloat())
        val driftAmount = randomRange(0.008f, 0.042f)
        nebulaDriftX[i] = cos(driftAngle) * driftAmount
        nebulaDriftY[i] = sin(driftAngle) * driftAmount
        nebulaSpawnFade[i] = if (randomDepth) randomRange(0.62f, 1.0f) else 0f
        nebulaUvX[i] = randomRange(0f, 16f)
        nebulaUvY[i] = randomRange(0f, 16f)
        nebulaUvSpeedX[i] = randomRange(-1.0f, 1.0f).let { if (abs(it) < 0.22f) it + 0.33f else it }
        nebulaUvSpeedY[i] = randomRange(-1.0f, 1.0f).let { if (abs(it) < 0.22f) it - 0.33f else it }
        setRandomNebulaColor(i)
    }

    private fun resetComet(i: Int, randomDepth: Boolean) {
        val frequency = config.cometFrequency.coerceIn(0f, 1f)
        val active = frequency > 0.002f && random.nextFloat() < (0.08f + frequency * 0.58f).coerceIn(0.08f, 0.66f)
        cometActive[i] = active
        cometLife[i] = randomRange(1.0f, 2.25f)
        cometLength[i] = randomRange(0.18f, 0.46f) * (0.72f + frequency * 0.55f)
        cometAlpha[i] = randomRange(0.18f, 0.44f)

        val direction = if (random.nextBoolean()) 1f else -1f
        val angle = randomRange(-0.42f, 0.42f) + if (direction > 0f) 0.0f else Math.PI.toFloat()
        val speed = randomRange(0.32f, 0.72f) * (0.72f + frequency * 0.74f)
        cometVx[i] = cos(angle) * speed
        cometVy[i] = sin(angle) * speed + randomRange(-0.08f, 0.08f)
        cometX[i] = if (direction > 0f) randomRange(-1.34f, -0.82f) else randomRange(0.82f, 1.34f)
        cometY[i] = randomRange(-0.92f, 0.92f)
        cometAge[i] = if (active) {
            if (randomDepth) randomRange(0f, cometLife[i] * 0.55f) else 0f
        } else {
            -randomRange(0.6f, 7.5f / (frequency + 0.12f))
        }
        setCometColor(i)
    }

    private fun setNaturalStarColor(i: Int) {
        val roll = random.nextFloat()
        val jitter = randomRange(-0.035f, 0.035f)
        when {
            roll < 0.28f -> {
                starType[i] = TYPE_WARM_WHITE
                setStarColor(i, 1.00f, 0.95f + jitter, 0.84f + jitter)
                starLuminosity[i] = randomRange(0.72f, 1.00f)
            }
            roll < 0.47f -> {
                starType[i] = TYPE_YELLOW_ORANGE
                setStarColor(i, 1.00f, 0.86f + jitter, 0.60f + jitter)
                starLuminosity[i] = randomRange(0.62f, 0.92f)
            }
            roll < 0.61f -> {
                starType[i] = TYPE_ORANGE_RED
                setStarColor(i, 1.00f, 0.68f + jitter, 0.40f + jitter)
                starLuminosity[i] = randomRange(0.48f, 0.78f)
            }
            roll < 0.75f -> {
                starType[i] = TYPE_RED_DWARF
                setStarColor(i, 0.98f, 0.44f + jitter, 0.34f + jitter)
                starLuminosity[i] = randomRange(0.28f, 0.56f)
            }
            roll < 0.86f -> {
                starType[i] = TYPE_BLUE_WHITE
                setStarColor(i, 0.84f + jitter, 0.91f + jitter, 1.00f)
                starLuminosity[i] = randomRange(0.92f, 1.22f)
            }
            roll < 0.92f -> {
                starType[i] = TYPE_HOT_BLUE
                setStarColor(i, 0.64f + jitter, 0.78f + jitter, 1.00f)
                starLuminosity[i] = randomRange(1.02f, 1.36f)
            }
            roll < 0.955f -> {
                starType[i] = TYPE_WHITE_DWARF
                setStarColor(i, 0.94f + jitter, 0.97f + jitter, 1.00f)
                starLuminosity[i] = randomRange(0.80f, 1.12f)
            }
            roll < 0.980f -> {
                starType[i] = TYPE_RED_GIANT
                setStarColor(i, 1.00f, 0.58f + jitter, 0.36f + jitter)
                starLuminosity[i] = randomRange(1.00f, 1.38f)
            }
            roll < 0.992f -> {
                starType[i] = TYPE_BLUE_GIANT
                setStarColor(i, 0.62f + jitter, 0.80f + jitter, 1.00f)
                starLuminosity[i] = randomRange(1.18f, 1.56f)
            }
            roll < 0.998f -> {
                starType[i] = TYPE_BROWN_DWARF
                setStarColor(i, 0.60f, 0.40f + jitter, 0.28f + jitter)
                starLuminosity[i] = randomRange(0.16f, 0.34f)
            }
            else -> {
                starType[i] = TYPE_NEUTRON
                setStarColor(i, 0.78f + jitter, 0.90f + jitter, 1.00f)
                starLuminosity[i] = randomRange(1.04f, 1.48f)
            }
        }
    }

    private fun setBinaryCompanionColor(i: Int) {
        val jitter = randomRange(-0.030f, 0.030f)
        val related = random.nextFloat() < 0.62f
        if (related) {
            setBinaryColor(
                i,
                (starR[i] + randomRange(-0.08f, 0.08f)).coerceIn(0f, 1f),
                (starG[i] + randomRange(-0.08f, 0.08f)).coerceIn(0f, 1f),
                (starB[i] + randomRange(-0.08f, 0.08f)).coerceIn(0f, 1f)
            )
            return
        }
        val roll = random.nextFloat()
        when {
            roll < 0.42f -> setBinaryColor(i, 1.00f, 0.92f + jitter, 0.78f + jitter)
            roll < 0.62f -> setBinaryColor(i, 1.00f, 0.76f + jitter, 0.50f + jitter)
            roll < 0.78f -> setBinaryColor(i, 0.84f + jitter, 0.91f + jitter, 1.00f)
            roll < 0.90f -> setBinaryColor(i, 1.00f, 0.55f + jitter, 0.36f + jitter)
            else -> setBinaryColor(i, 0.62f + jitter, 0.76f + jitter, 1.00f)
        }
    }

    private fun setPlanetColor(i: Int) {
        when (random.nextInt(7)) {
            0 -> setPlanetColor(i, 0.46f, 0.68f, 1.0f)
            1 -> setPlanetColor(i, 0.95f, 0.62f, 0.32f)
            2 -> setPlanetColor(i, 0.55f, 0.95f, 0.72f)
            3 -> setPlanetColor(i, 0.90f, 0.86f, 0.62f)
            4 -> setPlanetColor(i, 0.68f, 0.52f, 0.95f)
            5 -> setPlanetColor(i, 0.96f, 0.44f, 0.38f)
            else -> setPlanetColor(i, 0.62f, 0.74f, 0.82f)
        }
    }

    private fun setStarColor(i: Int, r: Float, g: Float, b: Float) {
        starR[i] = r.coerceIn(0f, 1f)
        starG[i] = g.coerceIn(0f, 1f)
        starB[i] = b.coerceIn(0f, 1f)
    }

    private fun setBinaryColor(i: Int, r: Float, g: Float, b: Float) {
        binaryR[i] = r.coerceIn(0f, 1f)
        binaryG[i] = g.coerceIn(0f, 1f)
        binaryB[i] = b.coerceIn(0f, 1f)
    }

    private fun setPlanetColor(i: Int, r: Float, g: Float, b: Float) {
        planetR[i] = r.coerceIn(0f, 1f)
        planetG[i] = g.coerceIn(0f, 1f)
        planetB[i] = b.coerceIn(0f, 1f)
    }

    private fun setNebulaColor(i: Int, r: Float, g: Float, b: Float) {
        nebulaR[i] = r
        nebulaG[i] = g
        nebulaB[i] = b
    }

    private fun setRandomNebulaColor(i: Int) {
        when (config.palette) {
            StarfieldPrefs.PALETTE_AURORA -> when (random.nextInt(5)) {
                0 -> setNebulaColor(i, 0.22f, 0.94f, 0.84f)
                1 -> setNebulaColor(i, 0.32f, 0.66f, 1.00f)
                2 -> setNebulaColor(i, 0.58f, 0.38f, 1.00f)
                3 -> setNebulaColor(i, 0.68f, 1.00f, 0.62f)
                else -> setNebulaColor(i, 0.36f, 0.88f, 1.00f)
            }
            StarfieldPrefs.PALETTE_MAGENTA -> when (random.nextInt(5)) {
                0 -> setNebulaColor(i, 0.96f, 0.32f, 0.84f)
                1 -> setNebulaColor(i, 0.76f, 0.28f, 1.00f)
                2 -> setNebulaColor(i, 1.00f, 0.42f, 0.42f)
                3 -> setNebulaColor(i, 0.92f, 0.62f, 1.00f)
                else -> setNebulaColor(i, 1.00f, 0.56f, 0.74f)
            }
            StarfieldPrefs.PALETTE_DEEP_SPACE -> when (random.nextInt(5)) {
                0 -> setNebulaColor(i, 0.28f, 0.42f, 1.00f)
                1 -> setNebulaColor(i, 0.18f, 0.76f, 0.92f)
                2 -> setNebulaColor(i, 0.54f, 0.46f, 1.00f)
                3 -> setNebulaColor(i, 0.44f, 0.70f, 1.00f)
                else -> setNebulaColor(i, 0.66f, 0.78f, 1.00f)
            }
            else -> when (random.nextInt(5)) {
                0 -> setNebulaColor(i, 0.40f, 0.48f, 1.00f)
                1 -> setNebulaColor(i, 0.80f, 0.38f, 1.00f)
                2 -> setNebulaColor(i, 1.00f, 0.44f, 0.30f)
                3 -> setNebulaColor(i, 0.32f, 0.95f, 0.88f)
                else -> setNebulaColor(i, 0.82f, 0.66f, 1.00f)
            }
        }
    }

    private fun setCometColor(i: Int) {
        when (config.palette) {
            StarfieldPrefs.PALETTE_AURORA -> {
                cometR[i] = 0.56f
                cometG[i] = 1.00f
                cometB[i] = 0.86f
            }
            StarfieldPrefs.PALETTE_MAGENTA -> {
                cometR[i] = 1.00f
                cometG[i] = 0.62f
                cometB[i] = 0.92f
            }
            StarfieldPrefs.PALETTE_DEEP_SPACE -> {
                cometR[i] = 0.62f
                cometG[i] = 0.78f
                cometB[i] = 1.00f
            }
            else -> {
                cometR[i] = 0.78f
                cometG[i] = 0.88f
                cometB[i] = 1.00f
            }
        }
    }

    private fun setFlybyStarColor(i: Int) {
        val jitter = randomRange(-0.035f, 0.035f)
        val roll = random.nextFloat()
        when {
            roll < 0.26f -> setFlybyStarColor(i, 1.00f, 0.95f + jitter, 0.82f + jitter, randomRange(0.70f, 1.02f))
            roll < 0.46f -> setFlybyStarColor(i, 1.00f, 0.82f + jitter, 0.54f + jitter, randomRange(0.66f, 1.05f))
            roll < 0.62f -> setFlybyStarColor(i, 1.00f, 0.56f + jitter, 0.34f + jitter, randomRange(0.60f, 0.96f))
            roll < 0.78f -> setFlybyStarColor(i, 0.82f + jitter, 0.92f + jitter, 1.00f, randomRange(0.82f, 1.22f))
            roll < 0.90f -> setFlybyStarColor(i, 0.60f + jitter, 0.78f + jitter, 1.00f, randomRange(0.92f, 1.35f))
            roll < 0.97f -> setFlybyStarColor(i, 1.00f, 0.42f + jitter, 0.30f + jitter, randomRange(1.00f, 1.45f))
            else -> setFlybyStarColor(i, 0.76f + jitter, 0.90f + jitter, 1.00f, randomRange(1.12f, 1.58f))
        }
    }

    private fun setFlybyStarColor(i: Int, r: Float, g: Float, b: Float, luminosity: Float) {
        flybyR[i] = r.coerceIn(0f, 1f)
        flybyG[i] = g.coerceIn(0f, 1f)
        flybyB[i] = b.coerceIn(0f, 1f)
        flybyLuminosity[i] = luminosity.coerceIn(0.35f, 1.70f)
    }

    private fun setFlybyPlanetColor(i: Int) {
        when ((random.nextInt(8) + config.palette) % 8) {
            0 -> setFlybyPlanetColor(i, 0.42f, 0.64f, 1.00f)
            1 -> setFlybyPlanetColor(i, 0.92f, 0.58f, 0.30f)
            2 -> setFlybyPlanetColor(i, 0.48f, 0.92f, 0.68f)
            3 -> setFlybyPlanetColor(i, 0.82f, 0.76f, 0.55f)
            4 -> setFlybyPlanetColor(i, 0.64f, 0.46f, 0.94f)
            5 -> setFlybyPlanetColor(i, 0.90f, 0.34f, 0.36f)
            6 -> setFlybyPlanetColor(i, 0.42f, 0.86f, 0.94f)
            else -> setFlybyPlanetColor(i, 0.68f, 0.74f, 0.82f)
        }
    }

    private fun setFlybyPlanetColor(i: Int, r: Float, g: Float, b: Float) {
        flybyPlanetR[i] = r.coerceIn(0f, 1f)
        flybyPlanetG[i] = g.coerceIn(0f, 1f)
        flybyPlanetB[i] = b.coerceIn(0f, 1f)
    }

    private fun randomStarSpawnScreenPosition(): Pair<Float, Float> {
        val clusterAmount = config.clusterAmount.coerceIn(0f, 1f)
        val useCluster = clusterAmount > 0.01f && random.nextFloat() < (0.10f + clusterAmount * 0.56f)
        if (useCluster) {
            val idx = random.nextInt(MAX_CLUSTERS)
            val width = clusterWidth[idx] * (1.18f - clusterAmount * 0.42f)
            val x = clusterCenterX[idx] + centeredNoise() * width
            val y = clusterCenterY[idx] + centeredNoise() * width * 0.72f
            if (x > -1.08f && x < 1.08f && y > -1.08f && y < 1.08f) {
                return Pair(x, y)
            }
        }

        val band = config.galacticPlaneStrength.coerceIn(0f, 1f)
        val useBand = band > 0.01f && random.nextFloat() < (0.12f + band * 0.58f)
        if (useBand) {
            val angle = -0.30f
            val along = randomRange(-1.42f, 1.42f)
            val bandWidth = 0.10f + (1f - band) * 0.34f
            val offset = centeredNoise() * bandWidth + randomRange(-0.045f, 0.045f)
            val x = along * cos(angle) - offset * sin(angle)
            val y = along * sin(angle) + offset * cos(angle)
            if (x > -1.10f && x < 1.10f && y > -1.10f && y < 1.10f) {
                return Pair(x, y)
            }
        }
        return Pair(randomRange(-1.08f, 1.08f), randomRange(-1.08f, 1.08f))
    }

    private fun apparentLuminosityMultiplier(): Float {
        val roll = random.nextFloat()
        return when {
            roll < 0.76f -> randomRange(0.36f, 0.78f)   // most stars are tiny/dim
            roll < 0.94f -> randomRange(0.78f, 1.12f)   // normal visible stars
            roll < 0.992f -> randomRange(1.12f, 1.62f)  // uncommon bright stars
            else -> randomRange(1.72f, 2.55f)           // rare standout stars/giants
        }
    }

    private fun weightedStarSize(): Float {
        val roll = random.nextFloat()
        return when {
            roll < 0.74f -> randomRange(0.34f, 0.68f)
            roll < 0.93f -> randomRange(0.68f, 1.04f)
            roll < 0.988f -> randomRange(1.04f, 1.55f)
            else -> randomRange(1.55f, 2.28f)
        }
    }

    private fun centeredNoise(): Float {
        return (random.nextFloat() + random.nextFloat() + random.nextFloat() + random.nextFloat()) * 0.5f - 1f
    }

    private fun projectX(x: Float, z: Float): Float {
        val safeZ = max(0.025f, z)
        return x / (safeZ * aspect * FIELD_OF_VIEW)
    }

    private fun projectY(y: Float, z: Float): Float {
        val safeZ = max(0.025f, z)
        return y / (safeZ * FIELD_OF_VIEW)
    }

    private fun putPoint(buffer: FloatBuffer, x: Float, y: Float, size: Float, r: Float, g: Float, b: Float, a: Float) {
        buffer.put(x)
        buffer.put(y)
        buffer.put(size)
        buffer.put(r)
        buffer.put(g)
        buffer.put(b)
        buffer.put(a)
    }

    private fun putLineVertex(buffer: FloatBuffer, x: Float, y: Float, r: Float, g: Float, b: Float, a: Float) {
        buffer.put(x)
        buffer.put(y)
        buffer.put(r)
        buffer.put(g)
        buffer.put(b)
        buffer.put(a)
    }

    private fun putOrbitEllipse(
        buffer: FloatBuffer,
        centerX: Float,
        centerY: Float,
        radiusXPx: Float,
        radiusYPx: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
        pxToNdcX: Float,
        pxToNdcY: Float
    ): Int {
        if (a <= 0.001f || radiusXPx <= 0f || radiusYPx <= 0f) return 0
        var previousX = centerX + radiusXPx * pxToNdcX
        var previousY = centerY
        var vertices = 0
        for (segment in 1..FLYBY_ORBIT_SEGMENTS) {
            val angle = (segment.toFloat() / FLYBY_ORBIT_SEGMENTS.toFloat()) * (Math.PI * 2.0).toFloat()
            val nextX = centerX + cos(angle) * radiusXPx * pxToNdcX
            val nextY = centerY + sin(angle) * radiusYPx * pxToNdcY
            putLineVertex(buffer, previousX, previousY, r, g, b, a)
            putLineVertex(buffer, nextX, nextY, r, g, b, a)
            previousX = nextX
            previousY = nextY
            vertices += 2
        }
        return vertices
    }

    private fun putNebulaQuad(
        buffer: FloatBuffer,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
        uOffset: Float = 0f,
        vOffset: Float = 0f,
        uvScale: Float = 1f
    ) {
        val x0 = cx - w
        val x1 = cx + w
        val y0 = cy - h
        val y1 = cy + h
        // Keep UVs local to the quad. v0.12 offset UVs made the oval shader mask sample outside 0..1,
        // which could make nebulas disappear completely on-device. Noise movement now comes from u_Time.
        putNebulaVertex(buffer, x0, y0, 0f, 0f, r, g, b, a)
        putNebulaVertex(buffer, x1, y0, 1f, 0f, r, g, b, a)
        putNebulaVertex(buffer, x1, y1, 1f, 1f, r, g, b, a)
        putNebulaVertex(buffer, x0, y0, 0f, 0f, r, g, b, a)
        putNebulaVertex(buffer, x1, y1, 1f, 1f, r, g, b, a)
        putNebulaVertex(buffer, x0, y1, 0f, 1f, r, g, b, a)
    }

    private fun putNebulaVertex(buffer: FloatBuffer, x: Float, y: Float, u: Float, v: Float, r: Float, g: Float, b: Float, a: Float) {
        buffer.put(x)
        buffer.put(y)
        buffer.put(u)
        buffer.put(v)
        buffer.put(r)
        buffer.put(g)
        buffer.put(b)
        buffer.put(a)
    }

    private fun smooth01(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun backgroundClearColor(): FloatArray {
        when (config.palette) {
            StarfieldPrefs.PALETTE_AURORA -> {
                clearColorScratch[0] = 0.001f
                clearColorScratch[1] = 0.011f
                clearColorScratch[2] = 0.014f
            }
            StarfieldPrefs.PALETTE_MAGENTA -> {
                clearColorScratch[0] = 0.010f
                clearColorScratch[1] = 0.003f
                clearColorScratch[2] = 0.014f
            }
            StarfieldPrefs.PALETTE_DEEP_SPACE -> {
                clearColorScratch[0] = 0.000f
                clearColorScratch[1] = 0.004f
                clearColorScratch[2] = 0.015f
            }
            else -> {
                clearColorScratch[0] = 0.002f
                clearColorScratch[1] = 0.004f
                clearColorScratch[2] = 0.010f
            }
        }
        return clearColorScratch
    }

    private fun visualVignette(x: Float, y: Float): Float {
        if (!config.vignetteEnabled) return 1f
        val dist = sqrt(x * x + y * y)
        return (1f - smooth01(((dist - 0.58f) / 0.82f).coerceIn(0f, 1f)) * 0.34f).coerceIn(0.62f, 1f)
    }

    private fun adjustedStarR(value: Float, temperature: Float): Float {
        val warm = temperature.coerceAtLeast(0f)
        val cool = (-temperature).coerceAtLeast(0f)
        return (value * (1f + warm * 0.18f - cool * 0.04f)).coerceIn(0f, 1f)
    }

    private fun adjustedStarG(value: Float, temperature: Float): Float {
        val warm = temperature.coerceAtLeast(0f)
        val cool = (-temperature).coerceAtLeast(0f)
        return (value * (1f + warm * 0.05f + cool * 0.03f)).coerceIn(0f, 1f)
    }

    private fun adjustedStarB(value: Float, temperature: Float): Float {
        val warm = temperature.coerceAtLeast(0f)
        val cool = (-temperature).coerceAtLeast(0f)
        return (value * (1f - warm * 0.10f + cool * 0.20f)).coerceIn(0f, 1f)
    }

    private fun intensifiedColor(value: Float, intensity: Float): Float {
        return (0.52f + (value - 0.52f) * intensity).coerceIn(0f, 1f)
    }

    private fun createNoiseTexture(): Int {
        val size = NOISE_TEXTURE_SIZE
        val buffer = ByteBuffer.allocateDirect(size * size * 4)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val fx = x.toFloat() / size.toFloat()
                val fy = y.toFloat() / size.toFloat()
                val octaveA = valueNoise(fx, fy, 6, 13)
                val octaveB = valueNoise(fx, fy, 13, 47)
                val octaveC = valueNoise(fx, fy, 29, 91)
                val octaveD = valueNoise(fx, fy, 57, 141)
                val cloud = (octaveA * 0.46f + octaveB * 0.30f + octaveC * 0.17f + octaveD * 0.07f).coerceIn(0f, 1f)
                val detail = (octaveB * 0.42f + octaveC * 0.38f + octaveD * 0.20f).coerceIn(0f, 1f)
                val wisp = (octaveC * 0.55f + octaveD * 0.45f).coerceIn(0f, 1f)
                buffer.put((cloud * 255f).toInt().coerceIn(0, 255).toByte())
                buffer.put((detail * 255f).toInt().coerceIn(0, 255).toByte())
                buffer.put((wisp * 255f).toInt().coerceIn(0, 255).toByte())
                buffer.put(255.toByte())
            }
        }
        buffer.position(0)

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        val textureId = textures[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            size,
            size,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            buffer
        )
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return textureId
    }

    private fun valueNoise(x: Float, y: Float, cells: Int, seed: Int): Float {
        val gx = floor(x * cells).toInt()
        val gy = floor(y * cells).toInt()
        val tx = smooth01(x * cells - gx)
        val ty = smooth01(y * cells - gy)
        val x1 = (gx + 1) % cells
        val y1 = (gy + 1) % cells
        val a = hash01(gx % cells, gy % cells, seed)
        val b = hash01(x1, gy % cells, seed)
        val c = hash01(gx % cells, y1, seed)
        val d = hash01(x1, y1, seed)
        val ab = a + (b - a) * tx
        val cd = c + (d - c) * tx
        return ab + (cd - ab) * ty
    }

    private fun hash01(x: Int, y: Int, seed: Int): Float {
        var n = x * 374761393 + y * 668265263 + seed * 1442695041
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0x00FFFFFF).toFloat() / 16777215f
    }

    private fun wrapAngle(value: Float): Float {
        val twoPi = (Math.PI * 2.0).toFloat()
        return wrapPositive(value, twoPi)
    }

    private fun wrapPositive(value: Float, period: Float): Float {
        if (period <= 0f) return 0f
        var wrapped = value % period
        if (wrapped < 0f) wrapped += period
        return wrapped
    }

    private fun randomRange(minValue: Float, maxValue: Float): Float {
        return minValue + random.nextFloat() * (maxValue - minValue)
    }

    private fun newFloatBuffer(floatCount: Int): FloatBuffer {
        return ByteBuffer.allocateDirect(floatCount * FLOAT_SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertexShader)
        GLES20.glAttachShader(program, fragmentShader)
        GLES20.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw RuntimeException("OpenGL program link failed: $log")
        }
        GLES20.glDeleteShader(vertexShader)
        GLES20.glDeleteShader(fragmentShader)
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
            Log.e(TAG, "Shader compile failed: $log")
            throw RuntimeException("OpenGL shader compile failed: $log")
        }
        return shader
    }
}
