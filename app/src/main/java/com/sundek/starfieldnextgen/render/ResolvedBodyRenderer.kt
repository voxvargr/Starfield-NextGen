package com.sundek.starfieldnextgen.render

import android.opengl.GLES20
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Batched OpenGL ES 2 renderer for screen-resolved planets and comets.
 *
 * All queue methods are intended to run on the GL thread between [beginFrame] and [draw].
 * Storage is allocated once with fixed limits, and queueing/drawing does not allocate.
 * The caller remains responsible for drawing point-sized fallbacks when [queuePlanet]
 * returns false.
 */
class ResolvedBodyRenderer {
    enum class PlanetType(internal val shaderValue: Float) {
        ROCKY(0f),
        GAS_GIANT(1f),
        ICE_GIANT(2f)
    }

    enum class Detail(internal val shaderValue: Float) {
        OFF(0f),
        AUTO(1f),
        HIGH(2f)
    }

    /** Mutable, allocation-free snapshot for the current frame. */
    class Stats internal constructor() {
        var queuedPlanets: Int = 0
            internal set
        var queuedComets: Int = 0
            internal set
        var drawnPlanetVertices: Int = 0
            internal set
        var drawnCometVertices: Int = 0
            internal set
        var rejectedSmallPlanets: Int = 0
            internal set
        var rejectedDisabledObjects: Int = 0
            internal set
        var rejectedInvalidObjects: Int = 0
            internal set
        var droppedPlanets: Int = 0
            internal set
        var droppedComets: Int = 0
            internal set

        internal fun reset() {
            queuedPlanets = 0
            queuedComets = 0
            drawnPlanetVertices = 0
            drawnCometVertices = 0
            rejectedSmallPlanets = 0
            rejectedDisabledObjects = 0
            rejectedInvalidObjects = 0
            droppedPlanets = 0
            droppedComets = 0
        }
    }

    companion object {
        const val DEFAULT_RESOLVED_RADIUS_PX = 3.5f
        const val MAX_PLANETS = 48
        const val MAX_COMETS = 8

        private const val TAG = "ResolvedBodyRenderer"
        private const val FLOAT_SIZE_BYTES = 4
        private const val VERTICES_PER_QUAD = 6
        private const val PLANET_FLOATS_PER_VERTEX = 16
        private const val COMET_FLOATS_PER_VERTEX = 8

        private const val PLANET_VERTEX_SHADER = """
            attribute vec2 a_Position;
            attribute vec2 a_Local;
            attribute vec4 a_Color;
            attribute vec4 a_LightTypeSeed;
            attribute vec4 a_Options;

            varying vec2 v_Local;
            varying vec4 v_Color;
            varying vec4 v_LightTypeSeed;
            varying vec4 v_Options;

            void main() {
                gl_Position = vec4(a_Position, 0.0, 1.0);
                v_Local = a_Local;
                v_Color = a_Color;
                v_LightTypeSeed = a_LightTypeSeed;
                v_Options = a_Options;
            }
        """

        private const val PLANET_FRAGMENT_SHADER = """
            precision mediump float;

            varying vec2 v_Local;
            varying vec4 v_Color;
            varying vec4 v_LightTypeSeed;
            varying vec4 v_Options;

            float hash11(float value) {
                return fract(sin(value * 127.1 + 311.7) * 43758.5453);
            }

            float softCircle(vec2 point, vec2 center, float radius, float feather) {
                return 1.0 - smoothstep(radius - feather, radius + feather, length(point - center));
            }

            void main() {
                vec2 p = v_Local;
                float radius = length(p);
                vec2 lightDirection = normalize(v_LightTypeSeed.xy + vec2(0.00001, 0.0));
                float planetType = v_LightTypeSeed.z;
                float seed = v_LightTypeSeed.w;
                float hasRings = v_Options.x;
                float positionAngle = v_Options.y;
                float detail = v_Options.z;
                float surfaceBrightness = v_Options.w;
                float coverageAlpha = v_Color.a;

                float cs = cos(positionAngle);
                float sn = sin(positionAngle);
                vec2 axisPoint = vec2(cs * p.x + sn * p.y, -sn * p.x + cs * p.y);
                float ringFlattening = mix(0.20, 0.43, hash11(seed + 2.7));
                float ellipseRadius = length(vec2(axisPoint.x, axisPoint.y / ringFlattening));
                float ringInner = 1.22;
                float ringOuter = 1.92;
                float ringMask = smoothstep(ringInner - 0.025, ringInner + 0.035, ellipseRadius)
                    * (1.0 - smoothstep(ringOuter - 0.035, ringOuter + 0.025, ellipseRadius))
                    * hasRings;
                float cassiniGap = 1.0 - 0.72
                    * (1.0 - smoothstep(0.025, 0.065, abs(ellipseRadius - 1.64)));
                float ringGrain = 0.82 + 0.18 * sin(ellipseRadius * 83.0 + seed * 19.0);
                ringMask *= cassiniGap * ringGrain;
                float ringFront = 1.0 - step(0.0, axisPoint.y);
                vec3 ringColor = mix(
                    vec3(0.47, 0.39, 0.29),
                    vec3(0.79, 0.69, 0.53),
                    0.5 + 0.5 * sin(ellipseRadius * 37.0 + seed * 7.0)
                );

                float moonEnabled = step(1.5, detail) * step(0.48, hash11(seed + 9.1));
                float moonAngle = seed * 19.31 + 0.7;
                vec2 moonAxis = vec2(cos(moonAngle) * 1.54, sin(moonAngle) * 1.54 * ringFlattening);
                vec2 moonCenter = vec2(
                    cs * moonAxis.x - sn * moonAxis.y,
                    sn * moonAxis.x + cs * moonAxis.y
                );
                float moonMask = softCircle(p, moonCenter, 0.085, 0.018) * moonEnabled;
                float moonInFront = 1.0 - step(0.0, moonAxis.y);

                if (radius > 1.0) {
                    float atmosphereType = planetType < 0.5 ? 0.32 : (planetType < 1.5 ? 0.52 : 0.76);
                    float atmosphereFacing = smoothstep(-0.15, 0.70, dot(normalize(p), lightDirection));
                    float atmosphere = (1.0 - smoothstep(1.0, 1.055, radius))
                        * atmosphereFacing * atmosphereType;

                    float visibleRing = ringMask;
                    float visibleMoon = moonMask;
                    float totalAlpha = max(visibleRing * 0.64, max(atmosphere * 0.30, visibleMoon * 0.94))
                        * coverageAlpha;
                    if (totalAlpha < 0.004) discard;

                    vec3 atmosphereColor = mix(v_Color.rgb, vec3(0.62, 0.82, 0.94), 0.72);
                    vec3 moonColor = vec3(0.50, 0.49, 0.46)
                        * (0.20 + 0.70 * smoothstep(
                            -0.35,
                            0.75,
                            dot(normalize(p - moonCenter + vec2(0.00001, 0.0)), lightDirection)
                        ));
                    float ringWeight = visibleRing * 0.64;
                    float atmosphereWeight = atmosphere * 0.30;
                    float moonWeight = visibleMoon * 0.94;
                    float weight = max(0.0001, ringWeight + atmosphereWeight + moonWeight);
                    vec3 color = (ringColor * ringWeight
                        + atmosphereColor * atmosphereWeight
                        + moonColor * moonWeight) / weight;
                    gl_FragColor = vec4(color * surfaceBrightness, totalAlpha);
                    return;
                }

                float z = sqrt(max(0.0, 1.0 - radius * radius));
                vec3 surfaceNormal = normalize(vec3(p, z));
                vec3 lightVector = normalize(vec3(lightDirection * 0.92, 0.42));
                float diffuse = max(0.0, dot(surfaceNormal, lightVector));
                float illumination = 0.024 + diffuse * 0.976;
                float limbDarkening = mix(0.38, 1.0, smoothstep(0.0, 0.78, z));

                float broadNoise = 0.5 + 0.5 * sin(
                    p.x * 13.7 + sin(p.y * 8.9 + seed * 11.0) * 2.3 + seed * 23.0
                );
                float fineNoise = 0.5 + 0.5 * sin(
                    dot(p, vec2(31.1, -23.7)) + sin(p.x * 17.0) + seed * 47.0
                );
                vec3 surfaceColor;

                if (planetType < 0.5) {
                    float terrain = mix(broadNoise, fineNoise, 0.34);
                    vec3 lowland = v_Color.rgb * vec3(0.52, 0.48, 0.43);
                    vec3 highland = min(vec3(1.0), v_Color.rgb * vec3(1.12, 1.02, 0.88));
                    surfaceColor = mix(lowland, highland, smoothstep(0.28, 0.76, terrain));

                    if (detail > 1.5) {
                        vec2 craterA = vec2(hash11(seed + 1.2) - 0.5, hash11(seed + 2.3) - 0.5) * 1.15;
                        vec2 craterB = vec2(hash11(seed + 3.4) - 0.5, hash11(seed + 4.5) - 0.5) * 1.25;
                        float craterRim = 1.0 - smoothstep(0.095, 0.15, abs(length(p - craterA) - 0.13));
                        craterRim += 0.7 * (1.0 - smoothstep(0.070, 0.11, abs(length(p - craterB) - 0.09)));
                        float craterFloor = softCircle(p, craterA, 0.105, 0.018)
                            + 0.7 * softCircle(p, craterB, 0.070, 0.014);
                        surfaceColor *= 1.0 - min(0.28, craterFloor * 0.18);
                        surfaceColor += vec3(0.055) * min(1.0, craterRim);
                    }
                } else if (planetType < 1.5) {
                    float bandCoordinate = axisPoint.y * 13.0
                        + sin(axisPoint.x * 4.5 + seed * 8.0) * 0.75;
                    float bands = 0.5 + 0.5 * sin(bandCoordinate);
                    float narrowBands = 0.5 + 0.5 * sin(bandCoordinate * 2.7 + seed * 13.0);
                    vec3 cream = mix(v_Color.rgb, vec3(0.82, 0.72, 0.56), 0.42);
                    vec3 rust = mix(v_Color.rgb * 0.58, vec3(0.48, 0.29, 0.18), 0.42);
                    surfaceColor = mix(rust, cream, smoothstep(0.18, 0.84, bands));
                    surfaceColor *= 0.88 + 0.16 * narrowBands;
                } else {
                    float iceBand = 0.5 + 0.5 * sin(axisPoint.y * 9.0 + seed * 5.0);
                    vec3 slate = mix(v_Color.rgb, vec3(0.38, 0.59, 0.66), 0.55);
                    vec3 pale = mix(v_Color.rgb, vec3(0.66, 0.80, 0.82), 0.62);
                    surfaceColor = mix(slate, pale, 0.30 + iceBand * 0.36);
                }

                float ringShadowCenter = axisPoint.y
                    + dot(lightDirection, vec2(-sn, cs)) * 0.085;
                float ringShadow = (1.0 - smoothstep(0.035, 0.105, abs(ringShadowCenter)))
                    * hasRings * smoothstep(-0.30, 0.35, dot(p, lightDirection));
                surfaceColor *= 1.0 - ringShadow * 0.34;

                float atmosphereRim = (1.0 - smoothstep(0.70, 1.0, z))
                    * smoothstep(-0.08, 0.74, dot(p, lightDirection));
                float atmosphereStrength = planetType < 0.5 ? 0.07 : (planetType < 1.5 ? 0.11 : 0.17);
                vec3 atmosphereColor = mix(surfaceColor, vec3(0.58, 0.79, 0.92), 0.70);
                vec3 planetColor = surfaceColor * illumination * limbDarkening;
                planetColor = mix(planetColor, atmosphereColor, atmosphereRim * atmosphereStrength);

                float frontRingAlpha = ringMask * ringFront * 0.70;
                planetColor = mix(planetColor, ringColor, frontRingAlpha);

                float transitMoon = moonMask * moonInFront;
                vec2 shadowOffset = -lightDirection * 0.075;
                float transitShadow = softCircle(p, moonCenter + shadowOffset, 0.125, 0.050)
                    * moonEnabled * moonInFront;
                planetColor *= 1.0 - transitShadow * 0.66;
                planetColor = mix(planetColor, vec3(0.055, 0.052, 0.048), transitMoon * 0.92);

                // Coverage represents solid geometry, not how much light the surface
                // returns. Except for a narrow antialiased limb, an established disk
                // remains opaque even when its illuminated RGB is nearly black.
                float diskCoverage = (1.0 - smoothstep(0.985, 1.0, radius)) * coverageAlpha;
                if (diskCoverage < 0.004) discard;
                gl_FragColor = vec4(planetColor * surfaceBrightness, diskCoverage);
            }
        """

        private const val COMET_VERTEX_SHADER = """
            attribute vec2 a_Position;
            attribute vec2 a_Local;
            attribute vec4 a_Params;

            varying vec2 v_Local;
            varying vec4 v_Params;

            void main() {
                gl_Position = vec4(a_Position, 0.0, 1.0);
                v_Local = a_Local;
                v_Params = a_Params;
            }
        """

        private const val COMET_FRAGMENT_SHADER = """
            precision mediump float;

            varying vec2 v_Local;
            varying vec4 v_Params;

            float hash11(float value) {
                return fract(sin(value * 127.1 + 311.7) * 43758.5453);
            }

            void main() {
                vec2 p = v_Local;
                float tailRatio = v_Params.x;
                float alphaScale = v_Params.y;
                float seed = v_Params.z;
                float detail = v_Params.w;
                float headDistance = length(p);

                float nucleus = 1.0 - smoothstep(0.10, 0.24, headDistance);
                float innerComa = 1.0 - smoothstep(0.16, 0.95, headDistance);
                float outerComa = 1.0 - smoothstep(0.35, 1.85, headDistance);

                float behindHead = 1.0 - step(0.02, p.x);
                float tailT = clamp(-p.x / max(0.001, tailRatio), 0.0, 1.0);
                float tailEndFade = 1.0 - smoothstep(0.72, 1.0, tailT);
                float tailStart = smoothstep(0.0, 0.055, tailT);
                float curveSign = mix(-1.0, 1.0, step(0.5, hash11(seed + 4.7)));
                float dustCurve = curveSign * tailT * tailT * (0.44 + tailRatio * 0.034);
                float dustWidth = mix(0.24, max(0.66, tailRatio * 0.055), tailT);
                float dustTail = (1.0 - smoothstep(dustWidth * 0.24, dustWidth, abs(p.y - dustCurve)))
                    * behindHead * tailStart * tailEndFade * (1.0 - tailT * 0.58);

                float ionWidth = mix(0.105, max(0.20, tailRatio * 0.014), tailT);
                float ionDetail = detail > 1.5 ? sin(p.x * 2.3 + seed * 31.0) * 0.025 : 0.0;
                float ionTail = (1.0 - smoothstep(ionWidth * 0.25, ionWidth, abs(p.y - ionDetail)))
                    * behindHead * tailStart * tailEndFade * (1.0 - tailT * 0.42);

                float nucleusWeight = nucleus * 0.98;
                float comaWeight = innerComa * 0.52 + outerComa * 0.18;
                float dustWeight = dustTail * 0.34;
                float ionWeight = ionTail * 0.42;
                float weight = nucleusWeight + comaWeight + dustWeight + ionWeight;
                float outputAlpha = min(0.98, max(max(nucleusWeight, comaWeight), max(dustWeight, ionWeight)))
                    * alphaScale;
                if (outputAlpha < 0.004 || weight < 0.0001) discard;

                vec3 nucleusColor = vec3(0.72, 0.68, 0.60);
                vec3 comaColor = vec3(0.96, 0.91, 0.80);
                vec3 dustColor = vec3(0.75, 0.63, 0.46);
                vec3 ionColor = vec3(0.52, 0.72, 0.91);
                vec3 color = (nucleusColor * nucleusWeight
                    + comaColor * comaWeight
                    + dustColor * dustWeight
                    + ionColor * ionWeight) / weight;
                gl_FragColor = vec4(color, outputAlpha);
            }
        """
    }

    val stats = Stats()

    private val planetBuffer: FloatBuffer = newFloatBuffer(
        MAX_PLANETS * VERTICES_PER_QUAD * PLANET_FLOATS_PER_VERTEX
    )
    private val cometBuffer: FloatBuffer = newFloatBuffer(
        MAX_COMETS * VERTICES_PER_QUAD * COMET_FLOATS_PER_VERTEX
    )

    private var width = 1
    private var height = 1
    private var frameOpen = false
    private var planetVertexCount = 0
    private var cometVertexCount = 0

    private var planetProgram = 0
    private var planetPositionHandle = -1
    private var planetLocalHandle = -1
    private var planetColorHandle = -1
    private var planetLightTypeSeedHandle = -1
    private var planetOptionsHandle = -1

    private var cometProgram = 0
    private var cometPositionHandle = -1
    private var cometLocalHandle = -1
    private var cometParamsHandle = -1

    /** Creates shaders. Must be called with the wallpaper's GL context current. */
    fun init() {
        release()
        planetProgram = createProgram(PLANET_VERTEX_SHADER, PLANET_FRAGMENT_SHADER)
        cometProgram = createProgram(COMET_VERTEX_SHADER, COMET_FRAGMENT_SHADER)

        planetPositionHandle = GLES20.glGetAttribLocation(planetProgram, "a_Position")
        planetLocalHandle = GLES20.glGetAttribLocation(planetProgram, "a_Local")
        planetColorHandle = GLES20.glGetAttribLocation(planetProgram, "a_Color")
        planetLightTypeSeedHandle = GLES20.glGetAttribLocation(planetProgram, "a_LightTypeSeed")
        planetOptionsHandle = GLES20.glGetAttribLocation(planetProgram, "a_Options")

        cometPositionHandle = GLES20.glGetAttribLocation(cometProgram, "a_Position")
        cometLocalHandle = GLES20.glGetAttribLocation(cometProgram, "a_Local")
        cometParamsHandle = GLES20.glGetAttribLocation(cometProgram, "a_Params")
    }

    fun resize(width: Int, height: Int) {
        this.width = max(1, width)
        this.height = max(1, height)
    }

    /** Clears the fixed queues and resets [stats] without allocating. */
    fun beginFrame() {
        planetBuffer.clear()
        cometBuffer.clear()
        planetVertexCount = 0
        cometVertexCount = 0
        stats.reset()
        frameOpen = true
    }

    /**
     * Queues a resolved planet quad.
     *
     * [centerX] and [centerY] are NDC coordinates. [lightDirectionX] and
     * [lightDirectionY] point from the planet toward its host star in NDC; viewport
     * correction keeps the terminator direction accurate on non-square surfaces.
     * [ringTiltRadians] is the projected position angle of the ring major axis.
     * [coverageAlpha] controls only geometric appearance/disappearance; established solid
     * disks should use 1 so their night sides occult earlier layers. [surfaceBrightness]
     * scales reflected RGB without making the disk transparent. The legacy [alpha]
     * parameter remains the default surface brightness for source compatibility.
     * Returns false when the caller should retain its point-sized fallback.
     */
    @Suppress("LongParameterList")
    fun queuePlanet(
        centerX: Float,
        centerY: Float,
        radiusPx: Float,
        red: Float,
        green: Float,
        blue: Float,
        alpha: Float,
        lightDirectionX: Float,
        lightDirectionY: Float,
        type: PlanetType,
        hasRings: Boolean = false,
        ringTiltRadians: Float = 0f,
        seed: Float = 0f,
        detail: Detail = Detail.AUTO,
        minimumResolvedRadiusPx: Float = DEFAULT_RESOLVED_RADIUS_PX,
        coverageAlpha: Float = if (alpha > 0f) 1f else 0f,
        surfaceBrightness: Float = alpha
    ): Boolean {
        if (!frameOpen ||
            !centerX.isFinite() || !centerY.isFinite() || !radiusPx.isFinite() ||
            !red.isFinite() || !green.isFinite() || !blue.isFinite() || !alpha.isFinite() ||
            !lightDirectionX.isFinite() || !lightDirectionY.isFinite() ||
            !ringTiltRadians.isFinite() || !seed.isFinite() || !minimumResolvedRadiusPx.isFinite() ||
            !coverageAlpha.isFinite() || !surfaceBrightness.isFinite()
        ) {
            stats.rejectedInvalidObjects++
            return false
        }
        if (detail == Detail.OFF || coverageAlpha <= 0f) {
            stats.rejectedDisabledObjects++
            return false
        }
        if (radiusPx < max(0f, minimumResolvedRadiusPx)) {
            stats.rejectedSmallPlanets++
            return false
        }
        if (stats.queuedPlanets >= MAX_PLANETS) {
            stats.droppedPlanets++
            return false
        }

        val normalizedLightX: Float
        val normalizedLightY: Float
        val lightPixelX = lightDirectionX * width.toFloat()
        val lightPixelY = lightDirectionY * height.toFloat()
        val lightLength = sqrt(lightPixelX * lightPixelX + lightPixelY * lightPixelY)
        if (lightLength > 0.00001f) {
            normalizedLightX = lightPixelX / lightLength
            normalizedLightY = lightPixelY / lightLength
        } else {
            normalizedLightX = 1f
            normalizedLightY = 0f
        }

        val resolvedRadius = radiusPx.coerceAtMost(max(width, height).toFloat())
        val extent = when {
            hasRings -> 2.10f
            detail == Detail.HIGH -> 1.72f
            else -> 1.07f
        }
        val localMin = -extent
        val localMax = extent
        val normalizedSeed = unitSeed(seed)
        val clampedCoverageAlpha = coverageAlpha.coerceIn(0f, 1f)
        val clampedSurfaceBrightness = surfaceBrightness.coerceIn(0f, 2f)
        val clampedRed = red.coerceIn(0f, 1f)
        val clampedGreen = green.coerceIn(0f, 1f)
        val clampedBlue = blue.coerceIn(0f, 1f)
        val ringsValue = if (hasRings) 1f else 0f

        putPlanetVertex(
            centerX, centerY, resolvedRadius, localMin, localMin,
            clampedRed, clampedGreen, clampedBlue, clampedCoverageAlpha,
            normalizedLightX, normalizedLightY, type.shaderValue, normalizedSeed,
            ringsValue, ringTiltRadians, detail.shaderValue, clampedSurfaceBrightness
        )
        putPlanetVertex(
            centerX, centerY, resolvedRadius, localMax, localMin,
            clampedRed, clampedGreen, clampedBlue, clampedCoverageAlpha,
            normalizedLightX, normalizedLightY, type.shaderValue, normalizedSeed,
            ringsValue, ringTiltRadians, detail.shaderValue, clampedSurfaceBrightness
        )
        putPlanetVertex(
            centerX, centerY, resolvedRadius, localMax, localMax,
            clampedRed, clampedGreen, clampedBlue, clampedCoverageAlpha,
            normalizedLightX, normalizedLightY, type.shaderValue, normalizedSeed,
            ringsValue, ringTiltRadians, detail.shaderValue, clampedSurfaceBrightness
        )
        putPlanetVertex(
            centerX, centerY, resolvedRadius, localMin, localMin,
            clampedRed, clampedGreen, clampedBlue, clampedCoverageAlpha,
            normalizedLightX, normalizedLightY, type.shaderValue, normalizedSeed,
            ringsValue, ringTiltRadians, detail.shaderValue, clampedSurfaceBrightness
        )
        putPlanetVertex(
            centerX, centerY, resolvedRadius, localMax, localMax,
            clampedRed, clampedGreen, clampedBlue, clampedCoverageAlpha,
            normalizedLightX, normalizedLightY, type.shaderValue, normalizedSeed,
            ringsValue, ringTiltRadians, detail.shaderValue, clampedSurfaceBrightness
        )
        putPlanetVertex(
            centerX, centerY, resolvedRadius, localMin, localMax,
            clampedRed, clampedGreen, clampedBlue, clampedCoverageAlpha,
            normalizedLightX, normalizedLightY, type.shaderValue, normalizedSeed,
            ringsValue, ringTiltRadians, detail.shaderValue, clampedSurfaceBrightness
        )

        planetVertexCount += VERTICES_PER_QUAD
        stats.queuedPlanets++
        return true
    }

    /**
     * Queues a comet whose two tails point away from its host star.
     *
     * The center is the coma center in NDC. The light direction points from the
     * comet toward the host in NDC; it is deliberately independent of screen motion.
     */
    @Suppress("LongParameterList")
    fun queueComet(
        centerX: Float,
        centerY: Float,
        comaRadiusPx: Float,
        tailLengthPx: Float,
        alpha: Float,
        hostDirectionX: Float,
        hostDirectionY: Float,
        seed: Float = 0f,
        detail: Detail = Detail.AUTO
    ): Boolean {
        if (!frameOpen ||
            !centerX.isFinite() || !centerY.isFinite() || !comaRadiusPx.isFinite() ||
            !tailLengthPx.isFinite() || !alpha.isFinite() || !hostDirectionX.isFinite() ||
            !hostDirectionY.isFinite() || !seed.isFinite()
        ) {
            stats.rejectedInvalidObjects++
            return false
        }
        if (detail == Detail.OFF || alpha <= 0f) {
            stats.rejectedDisabledObjects++
            return false
        }
        if (comaRadiusPx <= 0f || tailLengthPx <= 0f) {
            stats.rejectedInvalidObjects++
            return false
        }
        if (stats.queuedComets >= MAX_COMETS) {
            stats.droppedComets++
            return false
        }

        val hostPixelX = hostDirectionX * width.toFloat()
        val hostPixelY = hostDirectionY * height.toFloat()
        val directionLength = sqrt(hostPixelX * hostPixelX + hostPixelY * hostPixelY)
        if (directionLength <= 0.00001f) {
            stats.rejectedInvalidObjects++
            return false
        }
        val axisX = hostPixelX / directionLength
        val axisY = hostPixelY / directionLength
        val perpendicularX = -axisY
        val perpendicularY = axisX

        val radius = comaRadiusPx.coerceIn(0.75f, max(width, height).toFloat() * 0.25f)
        val tailRatio = (tailLengthPx / radius).coerceIn(1.5f, 96f)
        val localMinX = -tailRatio - 1.9f
        val localMaxX = 2.0f
        val localHalfHeight = max(2.1f, tailRatio * 0.092f + 0.75f)
        val normalizedSeed = unitSeed(seed)
        val clampedAlpha = alpha.coerceIn(0f, 1f)

        putCometVertex(
            centerX, centerY, radius, axisX, axisY, perpendicularX, perpendicularY,
            localMinX, -localHalfHeight, tailRatio, clampedAlpha, normalizedSeed, detail.shaderValue
        )
        putCometVertex(
            centerX, centerY, radius, axisX, axisY, perpendicularX, perpendicularY,
            localMaxX, -localHalfHeight, tailRatio, clampedAlpha, normalizedSeed, detail.shaderValue
        )
        putCometVertex(
            centerX, centerY, radius, axisX, axisY, perpendicularX, perpendicularY,
            localMaxX, localHalfHeight, tailRatio, clampedAlpha, normalizedSeed, detail.shaderValue
        )
        putCometVertex(
            centerX, centerY, radius, axisX, axisY, perpendicularX, perpendicularY,
            localMinX, -localHalfHeight, tailRatio, clampedAlpha, normalizedSeed, detail.shaderValue
        )
        putCometVertex(
            centerX, centerY, radius, axisX, axisY, perpendicularX, perpendicularY,
            localMaxX, localHalfHeight, tailRatio, clampedAlpha, normalizedSeed, detail.shaderValue
        )
        putCometVertex(
            centerX, centerY, radius, axisX, axisY, perpendicularX, perpendicularY,
            localMinX, localHalfHeight, tailRatio, clampedAlpha, normalizedSeed, detail.shaderValue
        )

        cometVertexCount += VERTICES_PER_QUAD
        stats.queuedComets++
        return true
    }

    /** Draws queued comets, then planets, using ordinary source-over alpha blending. */
    fun draw() {
        frameOpen = false
        stats.drawnCometVertices = 0
        stats.drawnPlanetVertices = 0
        if (planetProgram == 0 || cometProgram == 0) return

        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        if (cometVertexCount > 0) {
            cometBuffer.flip()
            GLES20.glUseProgram(cometProgram)
            bindAttribute(cometPositionHandle, 2, COMET_FLOATS_PER_VERTEX, 0, cometBuffer)
            bindAttribute(cometLocalHandle, 2, COMET_FLOATS_PER_VERTEX, 2, cometBuffer)
            bindAttribute(cometParamsHandle, 4, COMET_FLOATS_PER_VERTEX, 4, cometBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, cometVertexCount)
            disableAttribute(cometPositionHandle)
            disableAttribute(cometLocalHandle)
            disableAttribute(cometParamsHandle)
            stats.drawnCometVertices = cometVertexCount
        }

        if (planetVertexCount > 0) {
            planetBuffer.flip()
            GLES20.glUseProgram(planetProgram)
            bindAttribute(planetPositionHandle, 2, PLANET_FLOATS_PER_VERTEX, 0, planetBuffer)
            bindAttribute(planetLocalHandle, 2, PLANET_FLOATS_PER_VERTEX, 2, planetBuffer)
            bindAttribute(planetColorHandle, 4, PLANET_FLOATS_PER_VERTEX, 4, planetBuffer)
            bindAttribute(planetLightTypeSeedHandle, 4, PLANET_FLOATS_PER_VERTEX, 8, planetBuffer)
            bindAttribute(planetOptionsHandle, 4, PLANET_FLOATS_PER_VERTEX, 12, planetBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, planetVertexCount)
            disableAttribute(planetPositionHandle)
            disableAttribute(planetLocalHandle)
            disableAttribute(planetColorHandle)
            disableAttribute(planetLightTypeSeedHandle)
            disableAttribute(planetOptionsHandle)
            stats.drawnPlanetVertices = planetVertexCount
        }
    }

    /** Deletes GL programs. Safe to call more than once with a current context. */
    fun release() {
        if (planetProgram != 0) GLES20.glDeleteProgram(planetProgram)
        if (cometProgram != 0) GLES20.glDeleteProgram(cometProgram)
        planetProgram = 0
        cometProgram = 0
        frameOpen = false
    }

    @Suppress("LongParameterList")
    private fun putPlanetVertex(
        centerX: Float,
        centerY: Float,
        radiusPx: Float,
        localX: Float,
        localY: Float,
        red: Float,
        green: Float,
        blue: Float,
        alpha: Float,
        lightX: Float,
        lightY: Float,
        type: Float,
        seed: Float,
        rings: Float,
        ringTiltRadians: Float,
        detail: Float,
        surfaceBrightness: Float
    ) {
        planetBuffer.put(centerX + localX * radiusPx * 2f / width.toFloat())
        planetBuffer.put(centerY + localY * radiusPx * 2f / height.toFloat())
        planetBuffer.put(localX)
        planetBuffer.put(localY)
        planetBuffer.put(red)
        planetBuffer.put(green)
        planetBuffer.put(blue)
        planetBuffer.put(alpha)
        planetBuffer.put(lightX)
        planetBuffer.put(lightY)
        planetBuffer.put(type)
        planetBuffer.put(seed)
        planetBuffer.put(rings)
        planetBuffer.put(ringTiltRadians)
        planetBuffer.put(detail)
        planetBuffer.put(surfaceBrightness)
    }

    @Suppress("LongParameterList")
    private fun putCometVertex(
        centerX: Float,
        centerY: Float,
        radiusPx: Float,
        axisX: Float,
        axisY: Float,
        perpendicularX: Float,
        perpendicularY: Float,
        localX: Float,
        localY: Float,
        tailRatio: Float,
        alpha: Float,
        seed: Float,
        detail: Float
    ) {
        val pixelX = (axisX * localX + perpendicularX * localY) * radiusPx
        val pixelY = (axisY * localX + perpendicularY * localY) * radiusPx
        cometBuffer.put(centerX + pixelX * 2f / width.toFloat())
        cometBuffer.put(centerY + pixelY * 2f / height.toFloat())
        cometBuffer.put(localX)
        cometBuffer.put(localY)
        cometBuffer.put(tailRatio)
        cometBuffer.put(alpha)
        cometBuffer.put(seed)
        cometBuffer.put(detail)
    }

    private fun bindAttribute(
        handle: Int,
        size: Int,
        floatsPerVertex: Int,
        floatOffset: Int,
        buffer: FloatBuffer
    ) {
        if (handle < 0) return
        buffer.position(floatOffset)
        GLES20.glVertexAttribPointer(
            handle,
            size,
            GLES20.GL_FLOAT,
            false,
            floatsPerVertex * FLOAT_SIZE_BYTES,
            buffer
        )
        GLES20.glEnableVertexAttribArray(handle)
    }

    private fun disableAttribute(handle: Int) {
        if (handle >= 0) GLES20.glDisableVertexAttribArray(handle)
    }

    private fun unitSeed(value: Float): Float {
        val unit = value - floor(value.toDouble()).toFloat()
        return if (unit < 0f) unit + 1f else unit
    }

    private fun newFloatBuffer(floatCount: Int): FloatBuffer {
        return ByteBuffer.allocateDirect(floatCount * FLOAT_SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragmentShader = try {
            compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        } catch (error: RuntimeException) {
            GLES20.glDeleteShader(vertexShader)
            throw error
        }
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertexShader)
        GLES20.glAttachShader(program, fragmentShader)
        GLES20.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        GLES20.glDeleteShader(vertexShader)
        GLES20.glDeleteShader(fragmentShader)
        if (linkStatus[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            Log.e(TAG, "Program link failed: $log")
            throw RuntimeException("OpenGL program link failed: $log")
        }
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
