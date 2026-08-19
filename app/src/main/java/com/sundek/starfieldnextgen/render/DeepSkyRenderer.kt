package com.sundek.starfieldnextgen.render

import android.opengl.GLES20
import android.util.Log
import com.sundek.starfieldnextgen.settings.AstronomyFeatureGate
import com.sundek.starfieldnextgen.settings.AstronomyStyle
import com.sundek.starfieldnextgen.settings.PreviewObject
import com.sundek.starfieldnextgen.settings.StarfieldConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Random
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal const val DEEP_SKY_OBJECT_CAPACITY = 18
internal const val DEEP_SKY_VERTEX_CAPACITY = DEEP_SKY_OBJECT_CAPACITY * 6

/** Allocation-free crossing math kept visible to local unit tests. */
internal object ForegroundCrossingMath {
    fun centerX(startX: Float, endX: Float, curveX: Float, progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        return startX + (endX - startX) * t + sin(t * 3.1415927f) * curveX
    }

    fun centerY(startY: Float, endY: Float, curveY: Float, progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        return startY + (endY - startY) * t + sin(t * 3.1415927f) * curveY
    }

    fun overlapsScreen(centerX: Float, centerY: Float, radiusX: Float, radiusY: Float): Boolean =
        centerX + radiusX >= -1f && centerX - radiusX <= 1f &&
            centerY + radiusY >= -1f && centerY - radiusY <= 1f
}

/**
 * Draws the almost-stationary layer behind the flying star field.
 *
 * Geometry and scene metadata are fixed-size and reused. [draw] updates uniforms and the
 * reusable [Stats] instance only, so it does not allocate on the render thread. The returned
 * stats object is a live snapshot and must be copied by a caller that wants to retain a frame.
 */
class DeepSkyRenderer(
    private val sceneSeed: Long = DEFAULT_SCENE_SEED
) {
    class Stats internal constructor() {
        var visibleObjects: Int = 0
            internal set
        var visibleGalaxies: Int = 0
            internal set
        var visibleOpenClusters: Int = 0
            internal set
        var visibleGlobularClusters: Int = 0
            internal set
        var visibleSupernovaRemnants: Int = 0
            internal set
        var visibleProtostars: Int = 0
            internal set
        var visibleBowShocks: Int = 0
            internal set
        var visibleWolfRayetSystems: Int = 0
            internal set
        var visibleGalaxyLenses: Int = 0
            internal set
        var visibleAsteroids: Int = 0
            internal set
        var visibleRoguePlanets: Int = 0
            internal set
        var dustExtinctionActive: Boolean = false
            internal set
        var submittedVertices: Int = 0
            internal set
        var drawCalls: Int = 0
            internal set
        var qualityScale: Float = 1f
            internal set
        var sceneGeneration: Int = 0
            internal set
        var previewObject: PreviewObject? = null
            internal set
        var previewVisible: Boolean = false
            internal set
        var asteroidEncounterActive: Boolean = false
            internal set
        var roguePlanetEncounterActive: Boolean = false
            internal set
        var asteroidCenterX: Float = 0f
            internal set
        var asteroidCenterY: Float = 0f
            internal set
        var roguePlanetCenterX: Float = 0f
            internal set
        var roguePlanetCenterY: Float = 0f
            internal set
        var asteroidCrossingProgress: Float = 0f
            internal set
        var roguePlanetCrossingProgress: Float = 0f
            internal set
        var asteroidTumbleRadians: Float = 0f
            internal set

        internal fun clear(quality: Float, generation: Int) {
            visibleObjects = 0
            visibleGalaxies = 0
            visibleOpenClusters = 0
            visibleGlobularClusters = 0
            visibleSupernovaRemnants = 0
            visibleProtostars = 0
            visibleBowShocks = 0
            visibleWolfRayetSystems = 0
            visibleGalaxyLenses = 0
            visibleAsteroids = 0
            visibleRoguePlanets = 0
            dustExtinctionActive = false
            submittedVertices = 0
            drawCalls = 0
            qualityScale = quality
            sceneGeneration = generation
            previewObject = null
            previewVisible = false
            asteroidEncounterActive = false
            roguePlanetEncounterActive = false
            asteroidCenterX = 0f
            asteroidCenterY = 0f
            roguePlanetCenterX = 0f
            roguePlanetCenterY = 0f
            asteroidCrossingProgress = 0f
            roguePlanetCrossingProgress = 0f
            asteroidTumbleRadians = 0f
        }
    }

    private companion object {
        const val TAG = "DeepSkyRenderer"
        const val FLOAT_BYTES = 4
        const val VERTICES_PER_QUAD = 6
        const val OBJECT_FLOATS = 16
        const val MAX_OBJECTS = DEEP_SKY_OBJECT_CAPACITY
        const val DRIFT_MARGIN_NDC = 0.004f
        const val TWO_PI = 6.2831855f
        const val DEFAULT_SCENE_SEED = 0x5A17F13DL
        const val FOREGROUND_TIME_RESET_STEP = 1f / 60f
        const val FOREGROUND_MAX_FRAME_STEP = 0.10f
        const val FOREGROUND_EDGE_PADDING = 0.045f
        const val PREVIEW_CENTER_Y = 0.17f
        const val ASTEROID_INITIAL_COOLDOWN_MIN = 1.5f
        const val ASTEROID_INITIAL_COOLDOWN_MAX = 7f
        const val ASTEROID_COOLDOWN_MIN = 10f
        const val ASTEROID_COOLDOWN_MAX = 28f
        const val ASTEROID_DURATION_MIN = 5.5f
        const val ASTEROID_DURATION_MAX = 9f
        const val ROGUE_INITIAL_COOLDOWN_MIN = 18f
        const val ROGUE_INITIAL_COOLDOWN_MAX = 48f
        const val ROGUE_COOLDOWN_MIN = 48f
        const val ROGUE_COOLDOWN_MAX = 120f
        const val ROGUE_DURATION_MIN = 10f
        const val ROGUE_DURATION_MAX = 16f

        const val TYPE_SPIRAL_GALAXY = 0
        const val TYPE_EDGE_ON_GALAXY = 1
        const val TYPE_ELLIPTICAL_GALAXY = 2
        const val TYPE_OPEN_CLUSTER = 3
        const val TYPE_GLOBULAR_CLUSTER = 4
        const val TYPE_SUPERNOVA_REMNANT = 5
        const val TYPE_PROTOSTAR = 6
        const val TYPE_BOW_SHOCK = 7
        const val TYPE_WOLF_RAYET = 8
        const val TYPE_GALAXY_LENS = 9
        const val TYPE_ASTEROID = 10
        const val TYPE_ROGUE_PLANET = 11

        const val OBJECT_VERTEX_SHADER = """
            attribute vec2 a_Position;
            attribute vec2 a_Uv;
            attribute vec4 a_Color;
            attribute vec4 a_Morph;
            attribute vec4 a_Control;
            uniform float u_Time;
            varying vec2 v_Uv;
            varying vec4 v_Color;
            varying vec4 v_Morph;
            varying vec2 v_Visibility;

            void main() {
                float phase = u_Time * 0.006 + a_Morph.y * 6.2831853;
                vec2 drift = a_Control.xy * vec2(sin(phase), cos(phase * 0.83));
                gl_Position = vec4(a_Position + drift, 0.0, 1.0);
                v_Uv = a_Uv;
                v_Color = a_Color;
                v_Morph = a_Morph;
                v_Visibility = a_Control.zw;
            }
        """

        const val OBJECT_FRAGMENT_SHADER = """
            precision mediump float;
            uniform float u_Amount;
            uniform float u_RareAmount;
            uniform float u_Quality;
            uniform float u_StyleIntensity;
            uniform float u_PreviewIndex;
            uniform float u_RenderPass;
            varying vec2 v_Uv;
            varying vec4 v_Color;
            varying vec4 v_Morph;
            varying vec2 v_Visibility;

            float hash12(vec2 p) {
                return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
            }

            float valueNoise(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = hash12(i);
                float b = hash12(i + vec2(1.0, 0.0));
                float c = hash12(i + vec2(0.0, 1.0));
                float d = hash12(i + vec2(1.0, 1.0));
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
            }

            vec2 rotatePoint(vec2 p, float angle) {
                float c = cos(angle);
                float s = sin(angle);
                return vec2(c * p.x - s * p.y, s * p.x + c * p.y);
            }

            float cellStars(vec2 p, float scale, float seed, float occupancy) {
                vec2 grid = p * scale;
                vec2 cell = floor(grid);
                vec2 local = fract(grid) - vec2(0.5);
                vec2 jitter = vec2(
                    hash12(cell + vec2(seed, 7.3)),
                    hash12(cell + vec2(19.1, seed))
                ) - vec2(0.5);
                float occupied = step(1.0 - occupancy, hash12(cell + vec2(seed * 3.1)));
                float d = length(local - jitter * 0.58);
                return occupied * (1.0 - smoothstep(0.025, 0.105, d));
            }

            vec4 spiralGalaxy(vec2 p, float seed, float rotation) {
                vec2 q = rotatePoint(p, rotation);
                q.y /= 0.95;
                float r = length(q);
                float angle = atan(q.y, q.x);
                float falloff = 1.0 - smoothstep(0.67, 0.97, r);
                float phase = angle - (2.02 + seed * 0.18) * log(r + 0.16) + seed * 5.0;
                float armDistance = abs(sin(phase));
                float armWidth = mix(0.14, 0.055, smoothstep(0.12, 0.88, r));
                float armRidge = 1.0 - smoothstep(armWidth, armWidth + 0.10, armDistance);
                float armFeather = 1.0 - smoothstep(armWidth + 0.05, armWidth + 0.24, armDistance);
                float segmentNoiseA = valueNoise(q * 9.5 + vec2(seed * 11.0, 3.7));
                float segmentNoiseB = valueNoise(q * 18.0 + vec2(5.2, seed * 13.0));
                float mottling = (0.42 + 0.58 * smoothstep(0.20, 0.82, segmentNoiseA))
                    * (0.72 + 0.28 * segmentNoiseB);
                float segmentWave = 0.76 + 0.24 * sin(angle * 5.0 - r * 8.0 + seed * 8.0);
                float armTaper = smoothstep(0.12, 0.27, r) * (1.0 - smoothstep(0.73, 0.96, r));
                float arms = falloff * armTaper
                    * (armRidge * mottling * segmentWave + armFeather * 0.16);
                float diskNoise = 0.76 + 0.24 * valueNoise(q * 6.2 + seed * 8.0);
                float disk = (1.0 - smoothstep(0.05, 0.96, r)) * diskNoise;
                float bulge = 1.0 - smoothstep(0.025, 0.29, r);
                float nucleus = 1.0 - smoothstep(0.0, 0.085, r);
                float dustDistance = abs(sin(phase + 0.24));
                float dust = falloff * (1.0 - smoothstep(0.035, 0.14, dustDistance))
                    * smoothstep(0.14, 0.30, r) * (0.62 + 0.38 * segmentNoiseB);
                float diskAlpha = disk * 0.055;
                float armAlpha = arms * 0.20;
                float bulgeAlpha = bulge * 0.13;
                float nucleusAlpha = nucleus * 0.38;
                float alpha = diskAlpha + armAlpha + bulgeAlpha + nucleusAlpha;
                vec3 color = vec3(0.38, 0.48, 0.61) * diskAlpha;
                color += vec3(0.51, 0.63, 0.76) * armAlpha;
                color += vec3(0.90, 0.68, 0.43) * bulgeAlpha;
                color += vec3(1.0, 0.86, 0.62) * nucleusAlpha;
                color *= 1.0 - dust * 0.70;
                alpha *= 1.0 - dust * 0.38;
                return vec4(color / max(alpha, 0.025), alpha);
            }

            vec4 edgeOnGalaxy(vec2 p, float seed, float rotation) {
                vec2 q = rotatePoint(p, rotation);
                float x = abs(q.x);
                float y = abs(q.y);
                float disk = (1.0 - smoothstep(0.06, 0.24, y)) * (1.0 - smoothstep(0.42, 0.98, x));
                float bulgeRadius = length(vec2(q.x * 1.9, q.y * 4.0));
                float bulge = 1.0 - smoothstep(0.02, 0.58, bulgeRadius);
                float ragged = 0.78 + 0.22 * valueNoise(vec2(q.x * 13.0 + seed * 9.0, q.y * 31.0));
                float dustLane = (1.0 - smoothstep(0.012, 0.060, y)) * (1.0 - smoothstep(0.08, 0.86, x));
                float alpha = max(disk * 0.43 * ragged, bulge * 0.64);
                vec3 color = mix(vec3(0.60, 0.66, 0.71), vec3(0.94, 0.76, 0.48), bulge);
                color *= 1.0 - dustLane * 0.82;
                return vec4(color, alpha);
            }

            vec4 ellipticalGalaxy(vec2 p, float seed, float rotation) {
                vec2 q = rotatePoint(p, rotation);
                float r = length(vec2(q.x, q.y / (0.64 + seed * 0.12)));
                float body = 1.0 - smoothstep(0.03, 1.0, r);
                float core = 1.0 - smoothstep(0.0, 0.25, r);
                vec3 color = mix(vec3(0.69, 0.65, 0.57), vec3(1.0, 0.86, 0.64), core);
                return vec4(color, body * 0.40 + core * 0.29);
            }

            vec4 openCluster(vec2 p, float seed, float preview) {
                vec2 q = rotatePoint(p, seed * 1.9);
                float r = length(vec2(q.x * 0.88, q.y * 1.08));
                float envelope = 1.0 - smoothstep(0.43, 1.0, r);
                float lobeA = 1.0 - smoothstep(0.16, 0.70, length(q - vec2(-0.24, 0.10)));
                float lobeB = 1.0 - smoothstep(0.12, 0.60, length(q - vec2(0.27, -0.18)));
                float irregularEnvelope = envelope * (0.50 + 0.50 * max(lobeA, lobeB));
                float coarse = cellStars(q, 6.2, seed, 0.34);
                float fine = cellStars(q + vec2(0.071, -0.043), 11.5, seed + 4.2, 0.19);
                float tiny = cellStars(q + vec2(-0.033, 0.081), 17.0, seed + 9.7, 0.10);
                float stars = max(coarse, max(fine * mix(0.55, 1.0, u_Quality), tiny * u_Quality * 0.72));
                // Seeded sparse layers provide irregular bright members without stamping the
                // same conspicuous three-point template into every almost-stationary cluster.
                float brightPrimary = cellStars(
                    q + vec2(seed * 0.097, -seed * 0.071),
                    4.9 + seed * 0.8,
                    seed + 13.7,
                    0.15
                );
                float brightSecondary = cellStars(
                    q + vec2(-0.059, 0.087),
                    7.6,
                    seed + 23.1,
                    0.065
                );
                float brightStars = max(brightPrimary * 0.82, brightSecondary * 0.58)
                    * mix(0.72, 1.0, preview);
                float gasNoise = valueNoise(p * 3.2 + seed * 5.0);
                float gas = irregularEnvelope * smoothstep(0.51, 0.82, gasNoise) * 0.045;
                vec3 color = vec3(0.73, 0.84, 1.0) * stars;
                color += vec3(0.91, 0.95, 1.0) * brightStars;
                color += vec3(0.22, 0.31, 0.43) * gas;
                float alpha = irregularEnvelope * (stars * 0.91 + brightStars * 0.96 + gas);
                return vec4(color / max(alpha, 0.10), alpha);
            }

            vec4 globularCluster(vec2 p, float seed) {
                float r = length(p);
                float envelope = 1.0 - smoothstep(0.05, 1.0, r);
                float density = envelope * sqrt(max(envelope, 0.0));
                float coarse = cellStars(p, 8.2, seed, 0.60);
                float middle = cellStars(p + vec2(0.031, 0.057), 13.8, seed + 8.0, 0.52);
                float fine = cellStars(p + vec2(-0.043, 0.019), 20.5, seed + 14.0, 0.39);
                float grain = max(coarse, max(middle * 0.96, fine * mix(0.38, 0.88, u_Quality)));
                float core = 1.0 - smoothstep(0.0, 0.21, r);
                float redHalo = smoothstep(0.32, 0.68, r) * envelope;
                float outerGiants = cellStars(p + vec2(0.082, -0.064), 7.1, seed + 21.0, 0.22)
                    * redHalo;
                vec3 color = vec3(1.0, 0.90, 0.72) * (core * 0.42 + grain * density * 1.08);
                color += vec3(0.72, 0.30, 0.16) * (redHalo * grain * 0.54 + outerGiants * 0.72);
                float alpha = core * 0.28 + grain * density * 0.82
                    + outerGiants * 0.46 + envelope * 0.027;
                return vec4(color / max(alpha, 0.10), alpha);
            }

            vec4 supernovaRemnant(vec2 p, float seed, float rotation) {
                vec2 q = rotatePoint(p, rotation);
                float angle = atan(q.y, q.x);
                float angularWarp = sin(angle * 3.0 + seed * 5.0) * 0.050
                    + sin(angle * 7.0 - seed * 3.0) * 0.027;
                float noiseWarpA = (valueNoise(q * 5.4 + seed * 9.0) - 0.5) * 0.075;
                float noiseWarpB = (valueNoise(q * 8.1 + vec2(seed * 7.0, 4.1)) - 0.5) * 0.052;
                float radiusA = length(vec2(q.x * 0.95, q.y * 1.06) - vec2(0.045, -0.026));
                float radiusB = length(vec2(q.x * 1.20, q.y * 0.84) - vec2(-0.14, 0.090));
                float radiusC = length(vec2(q.x * 0.78, q.y * 1.24) - vec2(0.16, 0.11));
                float contourA = abs(radiusA - (0.67 + angularWarp + noiseWarpA));
                float contourB = abs(radiusB - (0.64 - angularWarp * 0.55 + noiseWarpB));
                float contourC = abs(radiusC - (0.70 + angularWarp * 0.38 - noiseWarpA * 0.52));
                float ridgeA = 1.0 - smoothstep(0.005, 0.018, contourA);
                float ridgeB = 1.0 - smoothstep(0.004, 0.015, contourB);
                float ridgeC = 1.0 - smoothstep(0.004, 0.015, contourC);
                float skirtA = 1.0 - smoothstep(0.018, 0.050, contourA);
                float skirtB = 1.0 - smoothstep(0.015, 0.043, contourB);
                float skirtC = 1.0 - smoothstep(0.015, 0.041, contourC);
                float gapA = smoothstep(-0.08, 0.53,
                    sin(angle * 2.0 + seed * 7.0) + 0.48 * sin(angle * 5.0 - seed * 3.0));
                float gapB = smoothstep(0.04, 0.60,
                    sin(angle * 3.0 - seed * 4.0) - 0.42 * sin(angle * 7.0 + seed * 6.0));
                float filamentNoise = valueNoise(q * 21.0 + seed * 13.0);
                float detail = clamp((u_Quality - 0.72) / 0.28, 0.0, 1.0);
                float textureA = mix(0.26, 0.36 + 0.64 * smoothstep(0.30, 0.76, filamentNoise), detail);
                float textureB = 0.30 + 0.70 * smoothstep(0.38, 0.80,
                    valueNoise(q * 28.0 + vec2(seed * 4.0, 11.0)));
                float hydrogen = (ridgeA * gapA + ridgeB * gapB * 0.62) * textureA;
                hydrogen += (skirtA * gapA + skirtB * gapB * 0.55) * textureA * 0.075;
                float oxygenMask = smoothstep(0.08, 0.69,
                    sin(angle * 4.0 + seed * 5.0) - 0.28 * sin(angle * 7.0));
                float oxygen = (ridgeC + skirtC * 0.065) * oxygenMask * textureB * detail * 0.82;
                vec2 threadQ = rotatePoint(q, 0.73);
                float threadGate = (1.0 - smoothstep(0.18, 0.67, length(q)))
                    * smoothstep(0.38, 0.76, valueNoise(q * 10.0 + seed * 15.0));
                float threadA = 1.0 - smoothstep(0.006, 0.019,
                    abs(q.y - 0.15 * sin(q.x * 6.5 + seed * 8.0) - 0.065));
                threadA *= (1.0 - smoothstep(0.12, 0.62, abs(q.x))) * threadGate;
                float threadB = 1.0 - smoothstep(0.006, 0.018,
                    abs(threadQ.y + 0.11 * sin(threadQ.x * 8.0 - seed * 5.0) - 0.095));
                threadB *= (1.0 - smoothstep(0.10, 0.55, abs(threadQ.x))) * threadGate;
                float innerTangle = max(threadA, threadB) * textureB * detail;
                float interiorRadius = length(q - vec2(-0.035, 0.02));
                float interior = (1.0 - smoothstep(0.10, 0.58, interiorRadius)) * 0.014;
                float hydrogenAlpha = hydrogen * 0.34;
                float oxygenAlpha = oxygen * 0.27;
                float tangleAlpha = innerTangle * 0.16;
                float alpha = hydrogenAlpha + oxygenAlpha + tangleAlpha + interior;
                vec3 color = vec3(0.86, 0.22, 0.060) * hydrogenAlpha;
                color += vec3(0.075, 0.49, 0.66) * oxygenAlpha;
                color += vec3(0.16, 0.43, 0.57) * tangleAlpha;
                color += vec3(0.10, 0.19, 0.30) * interior;
                return vec4(color / max(alpha, 0.025), alpha);
            }

            vec4 protostar(vec2 p, float seed, float rotation) {
                vec2 q = rotatePoint(p, rotation);
                float upper = length(vec2(q.x / 0.48, (q.y - 0.28) / 0.60));
                float lower = length(vec2(q.x / 0.48, (q.y + 0.28) / 0.60));
                float lobes = max(1.0 - smoothstep(0.18, 1.0, upper), 1.0 - smoothstep(0.18, 1.0, lower));
                lobes *= 0.70 + 0.30 * valueNoise(q * 8.0 + seed * 7.0);
                float lobeWalls = max(
                    smoothstep(0.55, 0.76, upper) * (1.0 - smoothstep(0.76, 0.98, upper)),
                    smoothstep(0.55, 0.76, lower) * (1.0 - smoothstep(0.76, 0.98, lower))
                );
                float laneWarp = q.y + sin(q.x * 9.0 + seed * 9.0) * 0.012;
                float lane = (1.0 - smoothstep(0.025, 0.080, abs(laneWarp)))
                    * (1.0 - smoothstep(0.30, 0.88, abs(q.x)));
                float jetAxis = abs(q.x + sin(q.y * 8.0 + seed * 5.0) * 0.018);
                float jetSpine = (1.0 - smoothstep(0.010, 0.036, jetAxis))
                    * smoothstep(0.31, 0.45, abs(q.y))
                    * (1.0 - smoothstep(0.50, 0.98, abs(q.y)));
                float knotA = 1.0 - smoothstep(0.022, 0.071, length(
                    vec2((q.x + 0.046) * 0.82, (q.y - 0.49) * 1.18)));
                float knotB = 1.0 - smoothstep(0.014, 0.051, length(
                    vec2((q.x - 0.058) * 1.15, (q.y - 0.76) * 0.82)));
                float knotC = 1.0 - smoothstep(0.018, 0.059, length(
                    vec2((q.x - 0.018) * 0.76, (q.y + 0.45) * 1.24)));
                float knotD = 1.0 - smoothstep(0.020, 0.066, length(
                    vec2((q.x + 0.061) * 1.22, (q.y + 0.72) * 0.78)));
                float bowKnot = 1.0 - smoothstep(0.006, 0.020,
                    abs(length(vec2((q.x + 0.046) * 0.86, q.y - 0.49)) - 0.078));
                bowKnot *= smoothstep(-0.02, 0.07, q.x + 0.046);
                float shockKnots = max(max(knotA, knotB), max(knotC, knotD));
                shockKnots = max(shockKnots * 0.82, bowKnot * 0.68);
                shockKnots *= 0.42 + 0.58 * valueNoise(q * 31.0 + seed * 11.0);
                float jetDetail = clamp((u_Quality - 0.70) / 0.30, 0.0, 1.0);
                float jets = (jetSpine * 0.11 + shockKnots) * jetDetail;
                float scatteredCore = 1.0 - smoothstep(0.025, 0.13,
                    length(vec2(q.x, abs(q.y) - 0.105)));
                vec3 color = vec3(0.48, 0.66, 0.86) * lobes * 0.86;
                color += vec3(0.70, 0.84, 1.0) * lobeWalls * 0.27;
                color += vec3(1.0, 0.76, 0.40) * scatteredCore * 0.46;
                float alpha = lobes * 0.34 + lobeWalls * 0.12 + scatteredCore * 0.32;
                color = mix(color, vec3(0.0015, 0.0010, 0.0007), lane * 0.94);
                alpha = max(alpha, lane * 0.55);
                color += vec3(1.0, 0.11, 0.025) * jets;
                alpha += jets * 0.43;
                return vec4(color / max(alpha, 0.09), alpha);
            }

            vec4 bowShock(vec2 p, float seed, float rotation) {
                vec2 q = rotatePoint(p, rotation);
                vec2 shellCenter = vec2(-0.17, -0.025);
                vec2 shellPoint = vec2(
                    (q.x - shellCenter.x) / 0.70,
                    (q.y - shellCenter.y) / 0.82
                );
                float shellRadius = length(shellPoint);
                float ripple = sin(q.y * 8.0 + seed * 8.0) * 0.006
                    + (valueNoise(q * 6.0 + seed * 9.0) - 0.5) * 0.012;
                float curveDistance = abs(shellRadius + ripple - 1.0);
                float transverse = abs(q.y + 0.025);
                float frontMask = smoothstep(-0.14, 0.18, q.x);
                float armTaper = 1.0 - smoothstep(0.50, 0.78, transverse);
                float upperAsymmetry = mix(0.70, 1.0, smoothstep(-0.46, 0.34, q.y));
                float ragged = 0.72 + 0.28 * valueNoise(q * 13.0 + seed * 8.0);
                float arcThin = (1.0 - smoothstep(0.008, 0.027, curveDistance))
                    * frontMask * armTaper * upperAsymmetry;
                float arcHaze = (1.0 - smoothstep(0.025, 0.070, curveDistance))
                    * frontMask * armTaper * 0.17;
                float apexGain = 0.76 + 0.24 * (1.0 - smoothstep(0.08, 0.58, transverse));
                float arc = max(arcThin, arcHaze) * ragged * apexGain;
                vec2 starCenter = vec2(0.085, -0.015);
                float starCore = 1.0 - smoothstep(0.0, 0.029, length(q - starCenter));
                float starHalo = 1.0 - smoothstep(0.018, 0.072, length(q - starCenter));
                float wakeAxis = abs(q.y + 0.015 - sin((q.x - 0.02) * 5.0 + seed * 6.0) * 0.048);
                float wakeAlong = smoothstep(-0.98, -0.72, q.x)
                    * (1.0 - smoothstep(-0.12, 0.10, q.x));
                float wake = wakeAlong * (1.0 - smoothstep(0.035, 0.14, wakeAxis))
                    * (0.30 + 0.70 * valueNoise(q * vec2(8.0, 15.0) + seed * 4.0));
                float wakeWisp = wakeAlong * (1.0 - smoothstep(0.026, 0.105,
                    abs(q.y + 0.115 + sin(q.x * 4.5 - seed * 5.0) * 0.035)));
                float arcAlpha = arc * 0.40;
                float wakeAlpha = wake * 0.105;
                float wispAlpha = wakeWisp * 0.055;
                float haloAlpha = starHalo * 0.22;
                float coreAlpha = starCore * 0.97;
                float alpha = arcAlpha + wakeAlpha + wispAlpha + haloAlpha + coreAlpha;
                vec3 color = vec3(0.96, 0.23, 0.055) * arcAlpha;
                color += vec3(0.62, 0.10, 0.025) * (wakeAlpha + wispAlpha);
                color += vec3(0.54, 0.77, 1.0) * haloAlpha;
                color += vec3(0.90, 0.97, 1.0) * coreAlpha;
                return vec4(color / max(alpha, 0.025), alpha);
            }

            vec4 wolfRayet(vec2 p, float seed, float rotation) {
                vec2 q = rotatePoint(p, rotation);
                float r = length(q);
                float angle = atan(q.y, q.x);
                float irregularA = (valueNoise(q * 8.0 + seed * 12.0) - 0.5) * 0.070;
                float irregularB = (valueNoise(q * 12.3 + vec2(seed * 7.0, 4.1)) - 0.5) * 0.060;
                float irregularC = (valueNoise(q * 16.1 + vec2(3.7, seed * 11.0)) - 0.5) * 0.050;
                float shellRadiusA = length(vec2(q.x * 0.96, q.y * 1.05) - vec2(0.10, -0.055));
                float shellRadiusB = length(vec2(q.x * 1.07, q.y * 0.92) - vec2(-0.13, 0.075));
                float shellRadiusC = length(vec2(q.x * 0.91, q.y * 1.10) - vec2(0.16, 0.11));
                float shellA = 1.0 - smoothstep(0.007, 0.026,
                    abs(shellRadiusA - (0.39 + sin(angle * 3.0 + seed * 7.0) * 0.045 + irregularA)));
                float shellB = 1.0 - smoothstep(0.008, 0.030,
                    abs(shellRadiusB - (0.61 + sin(angle * 2.0 - seed * 5.0) * 0.064 + irregularB)));
                float shellC = 1.0 - smoothstep(0.009, 0.034,
                    abs(shellRadiusC - (0.79 + sin(angle * 4.0 + seed * 3.0) * 0.052 + irregularC)));
                float shellPhase = seed * 6.2831853;
                float arcMaskA = smoothstep(0.60, 0.90, cos(angle - shellPhase));
                float arcMaskB = smoothstep(0.70, 0.94, cos(angle - shellPhase - 2.15));
                float arcMaskC = smoothstep(0.78, 0.96, cos(angle - shellPhase + 1.72));
                float spiralRidge = smoothstep(0.76, 0.97,
                    cos(angle - r * 10.5 + seed * 8.0));
                float pinwheel = spiralRidge * smoothstep(0.13, 0.24, r)
                    * (1.0 - smoothstep(0.64, 0.82, r));
                pinwheel *= 0.40 + 0.60 * valueNoise(q * 15.0 + seed * 6.0);
                float shellDetail = clamp((u_Quality - 0.72) / 0.28, 0.0, 1.0);
                float clumpA = 0.16 + 0.84 * smoothstep(0.30, 0.74,
                    valueNoise(q * 12.0 + seed * 5.0));
                float clumpB = 0.16 + 0.84 * smoothstep(0.34, 0.77,
                    valueNoise(q * 17.0 + vec2(seed * 9.0, 2.8)));
                float clumpC = 0.14 + 0.86 * smoothstep(0.38, 0.79,
                    valueNoise(q * 21.0 + vec2(6.1, seed * 7.0)));
                float shells = shellA * arcMaskA * clumpA * 0.44
                    + shellB * arcMaskB * clumpB * 0.31
                    + shellC * arcMaskC * clumpC * 0.18;
                float pinwheelMode = step(0.52, hash12(vec2(seed * 37.0, 4.7)));
                float dust = mix(shells, pinwheel * mix(0.16, 0.64, shellDetail), pinwheelMode);
                vec2 starCenterA = vec2(-0.072, -0.008);
                vec2 starCenterB = vec2(0.072, 0.014);
                float starA = 1.0 - smoothstep(0.0, 0.038, length(q - starCenterA));
                float starB = 1.0 - smoothstep(0.0, 0.033, length(q - starCenterB));
                float haloA = 1.0 - smoothstep(0.025, 0.075, length(q - starCenterA));
                float haloB = 1.0 - smoothstep(0.021, 0.066, length(q - starCenterB));
                float dustAlpha = dust * 0.36;
                float haloAlphaA = haloA * 0.24;
                float haloAlphaB = haloB * 0.20;
                float starAlphaA = starA * 0.98;
                float starAlphaB = starB * 0.95;
                float alpha = dustAlpha + haloAlphaA + haloAlphaB + starAlphaA + starAlphaB;
                vec3 color = vec3(0.86, 0.38, 0.090) * dustAlpha;
                color += vec3(0.46, 0.72, 1.0) * haloAlphaA;
                color += vec3(0.94, 0.66, 0.38) * haloAlphaB;
                color += vec3(0.76, 0.91, 1.0) * starAlphaA;
                color += vec3(1.0, 0.85, 0.62) * starAlphaB;
                return vec4(color / max(alpha, 0.025), alpha);
            }

            vec4 galaxyLens(vec2 p, float seed, float rotation) {
                vec2 q = rotatePoint(p, rotation);
                float galaxyRadius = length(vec2(q.x, q.y / 0.72));
                float galaxy = 1.0 - smoothstep(0.02, 0.42, galaxyRadius);
                float galaxyCore = 1.0 - smoothstep(0.0, 0.16, galaxyRadius);
                float angle = atan(p.y, p.x);
                float phase = seed * 6.2831853;
                float radiusA = length(vec2((p.x - 0.018) * 0.98, (p.y + 0.012) * 1.04));
                float radiusB = length(vec2((p.x + 0.030) * 1.03, (p.y - 0.018) * 0.97));
                float ringA = 1.0 - smoothstep(0.007, 0.027,
                    abs(radiusA - (0.60 + sin(angle * 5.0 + seed * 9.0) * 0.008)));
                float ringB = 1.0 - smoothstep(0.008, 0.031,
                    abs(radiusB - (0.66 - sin(angle * 4.0 - seed * 7.0) * 0.011)));
                float maskA = smoothstep(0.80, 0.96, cos(angle - phase - 0.28));
                float maskB = smoothstep(0.84, 0.97, cos(angle - phase - 2.46));
                float clumps = 0.72 + 0.28 * valueNoise(p * 18.0 + seed * 10.0);
                float arcA = ringA * maskA * clumps;
                float arcB = ringB * maskB * (0.78 + 0.22 * clumps);
                float galaxyAlpha = galaxy * 0.47;
                float coreAlpha = galaxyCore * 0.18;
                float arcAlphaA = arcA * 0.29;
                float arcAlphaB = arcB * 0.19;
                float alpha = galaxyAlpha + coreAlpha + arcAlphaA + arcAlphaB;
                vec3 color = vec3(0.78, 0.62, 0.45) * galaxyAlpha;
                color += vec3(0.96, 0.80, 0.57) * coreAlpha;
                color += vec3(0.18, 0.43, 0.78) * (arcAlphaA + arcAlphaB);
                return vec4(color / max(alpha, 0.025), alpha);
            }

            vec4 asteroid(vec2 p, float seed, float rotation) {
                vec2 q = rotatePoint(p, rotation);
                vec2 shape = vec2(q.x * 0.90, q.y * 1.08);
                float angle = atan(shape.y, shape.x);
                vec2 angularDirection = vec2(cos(angle), sin(angle));
                float boundaryNoise = valueNoise(angularDirection * 3.1 + seed * 9.0) - 0.5;
                float boundary = 0.70
                    + 0.052 * sin(angle * 3.0 + seed * 11.0)
                    + 0.030 * sin(angle * 5.0 - seed * 17.0)
                    + 0.017 * sin(angle * 9.0 + seed * 7.0)
                    + boundaryNoise * 0.030;
                float r = length(shape);
                float body = 1.0 - smoothstep(boundary - 0.008, boundary + 0.006, r);
                float safeBoundary = max(boundary, 0.20);
                vec2 surface = shape / safeBoundary;
                float z = sqrt(max(0.0, 1.0 - dot(surface, surface)));
                vec2 facetGrid = floor(vec2(
                    shape.x * 2.8 + shape.y * 1.3,
                    -shape.x * 1.5 + shape.y * 2.6
                ) + vec2(seed * 5.0, seed * 9.0));
                vec2 normalJitter = vec2(
                    hash12(facetGrid + vec2(3.7, seed)),
                    hash12(facetGrid + vec2(seed, 17.1))
                ) - vec2(0.5);
                vec3 smoothNormal = normalize(vec3(surface, z));
                vec3 normal = normalize(vec3(surface * 0.84 + normalJitter * 0.18, z));
                vec3 lightDirection = normalize(vec3(-0.76, 0.30, 0.57));
                float smoothIncidence = dot(smoothNormal, lightDirection);
                float facetIncidence = dot(normal, lightDirection);
                float daylight = smoothstep(-0.012, 0.020, smoothIncidence);
                float light = 0.016 + daylight * (0.14 + 0.86 * max(0.0, facetIncidence));
                float facetTone = hash12(facetGrid + vec2(seed * 13.0, 6.0));
                float fineTone = valueNoise(shape * 11.0 + vec2(seed * 8.0, 6.0));
                float facets = 0.76 + 0.16 * facetTone + 0.08 * fineTone;
                float craterDistanceA = length(shape - vec2(-0.18, 0.16));
                float craterDistanceB = length(shape - vec2(0.22, -0.13));
                float craterDistanceC = length(shape - vec2(0.05, 0.29));
                float craterA = 1.0 - smoothstep(0.040, 0.112, craterDistanceA);
                float craterB = 1.0 - smoothstep(0.028, 0.081, craterDistanceB);
                float craterC = 1.0 - smoothstep(0.020, 0.061, craterDistanceC);
                float craterRim = smoothstep(0.068, 0.092, craterDistanceA)
                    * (1.0 - smoothstep(0.092, 0.125, craterDistanceA));
                craterRim *= smoothstep(-0.025, 0.055,
                    -(shape.x + 0.18) * lightDirection.x - (shape.y - 0.16) * lightDirection.y);
                float craterDetail = clamp((u_Quality - 0.72) / 0.28, 0.0, 1.0);
                float craters = max(craterA, max(craterB, craterC * 0.62)) * craterDetail;
                vec3 rock = mix(vec3(0.009, 0.008, 0.007), vec3(0.25, 0.19, 0.13), light * facets);
                rock *= 1.0 - craters * 0.30;
                rock += vec3(0.070, 0.052, 0.034) * craterRim * daylight * craterDetail;
                return vec4(rock, body * 0.998);
            }

            vec4 roguePlanet(vec2 p, float seed, float rotation) {
                vec2 q = rotatePoint(p, rotation);
                float r = length(q);
                float bodyRadius = 0.94;
                float disk = 1.0 - smoothstep(bodyRadius - 0.014, bodyRadius + 0.006, r);
                vec2 surface = q / bodyRadius;
                float z = sqrt(max(0.0, 1.0 - min(1.0, dot(surface, surface))));
                vec3 normal = normalize(vec3(surface.x, surface.y, z));
                vec3 lightDirection = normalize(vec3(0.94, 0.13, -0.30));
                float incidence = dot(normal, lightDirection);
                float crescent = smoothstep(0.035, 0.18, incidence) * disk;
                float atmosphereBand = smoothstep(0.905, 0.955, r)
                    * (1.0 - smoothstep(0.972, 0.998, r));
                float litLimb = atmosphereBand * smoothstep(-0.08, 0.34,
                    q.x * lightDirection.x + q.y * lightDirection.y);
                float bands = 0.92 + 0.08 * sin(q.y * 18.0 + seed * 8.0);
                vec3 night = vec3(0.0015, 0.0020, 0.0026) * disk;
                vec3 lit = vec3(0.12, 0.17, 0.21) * bands * crescent;
                vec3 atmosphere = vec3(0.25, 0.48, 0.67) * litLimb * 0.32;
                float alpha = max(disk * 0.998, litLimb * 0.30);
                return vec4(night + lit + atmosphere, alpha);
            }

            void main() {
                float reveal = smoothstep(v_Visibility.x - 0.07, v_Visibility.x + 0.02, u_Amount);
                float rareReveal = 1.0;
                float layerIntensity = u_StyleIntensity;
                if (v_Visibility.y >= 0.0) {
                    rareReveal = smoothstep(v_Visibility.y - 0.035, v_Visibility.y + 0.020, u_RareAmount);
                }
                if (v_Morph.x > 9.5) {
                    // Foreground crossings are scheduled entirely by the encounter-frequency
                    // path. Deep-sky density must never suppress an asteroid or rogue planet.
                    reveal = step(0.5, v_Visibility.x);
                    rareReveal = 1.0;
                    layerIntensity = 1.0;
                }
                float preview = 1.0 - step(0.25, abs(v_Morph.w - u_PreviewIndex));
                float visibility = max(reveal * rareReveal * layerIntensity, preview);
                if (visibility < 0.002) discard;

                vec2 p = (v_Uv - vec2(0.5)) * 2.0;
                float type = v_Morph.x;
                float seed = v_Morph.y;
                float rotation = v_Morph.z;
                if (u_RenderPass < 0.5 && type > 9.5) discard;
                if (u_RenderPass >= 0.5 && type < 9.5) discard;
                vec4 result;
                if (type < 0.5) {
                    result = spiralGalaxy(p, seed, rotation);
                } else if (type < 1.5) {
                    result = edgeOnGalaxy(p, seed, rotation);
                } else if (type < 2.5) {
                    result = ellipticalGalaxy(p, seed, rotation);
                } else if (type < 3.5) {
                    result = openCluster(p, seed, preview);
                } else if (type < 4.5) {
                    result = globularCluster(p, seed);
                } else if (type < 5.5) {
                    result = supernovaRemnant(p, seed, rotation);
                } else if (type < 6.5) {
                    result = protostar(p, seed, rotation);
                } else if (type < 7.5) {
                    result = bowShock(p, seed, rotation);
                } else if (type < 8.5) {
                    result = wolfRayet(p, seed, rotation);
                } else if (type < 9.5) {
                    result = galaxyLens(p, seed, rotation);
                } else if (type < 10.5) {
                    result = asteroid(p, seed, rotation);
                } else {
                    result = roguePlanet(p, seed, rotation);
                }

                float previewExposure = 1.0;
                float previewAlphaBoost = 1.0;
                if (preview > 0.5) {
                    if (type < 0.5) {
                        previewExposure = 1.10;
                        previewAlphaBoost = 1.18;
                    } else if (type < 1.5) {
                        previewExposure = 1.18;
                        previewAlphaBoost = 1.24;
                    } else if (type < 2.5) {
                        previewExposure = 1.20;
                        previewAlphaBoost = 1.28;
                    } else if (type < 3.5) {
                        previewExposure = 1.16;
                        previewAlphaBoost = 1.22;
                    } else if (type < 4.5) {
                        previewExposure = 1.25;
                        previewAlphaBoost = 1.32;
                    } else if (type < 5.5) {
                        previewExposure = 1.28;
                        previewAlphaBoost = 1.35;
                    } else if (type < 6.5) {
                        previewExposure = 1.24;
                        previewAlphaBoost = 1.28;
                    } else if (type < 7.5) {
                        previewExposure = 1.22;
                        previewAlphaBoost = 1.24;
                    } else if (type < 8.5) {
                        previewExposure = 1.40;
                        previewAlphaBoost = 1.45;
                    } else if (type < 9.5) {
                        previewExposure = 1.08;
                        previewAlphaBoost = 1.10;
                    } else if (type < 10.5) {
                        previewExposure = 1.10;
                    }
                }
                result.rgb *= previewExposure;
                result.a = min(1.0, result.a * previewAlphaBoost);

                float alpha = result.a * v_Color.a * visibility;
                if (alpha < 0.003) discard;
                gl_FragColor = vec4(result.rgb * v_Color.rgb, alpha);
            }
        """

        const val DUST_VERTEX_SHADER = """
            attribute vec2 a_Position;
            varying vec2 v_Uv;
            void main() {
                gl_Position = vec4(a_Position, 0.0, 1.0);
                v_Uv = a_Position * 0.5 + vec2(0.5);
            }
        """

        const val DUST_FRAGMENT_SHADER = """
            precision mediump float;
            uniform float u_Aspect;
            uniform float u_Strength;
            uniform float u_Seed;
            varying vec2 v_Uv;

            float hash12(vec2 p) {
                return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
            }

            float valueNoise(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = hash12(i);
                float b = hash12(i + vec2(1.0, 0.0));
                float c = hash12(i + vec2(0.0, 1.0));
                float d = hash12(i + vec2(1.0, 1.0));
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
            }

            float fbm(vec2 p) {
                float n = valueNoise(p) * 0.55;
                n += valueNoise(p * 2.07 + vec2(5.2, 1.7)) * 0.28;
                n += valueNoise(p * 4.13 + vec2(9.1, 7.3)) * 0.17;
                return n;
            }

            void main() {
                vec2 p = (v_Uv - vec2(0.5)) * 2.0;
                p.x *= u_Aspect;
                float seedOffset = u_Seed * 17.0;
                float warp = (fbm(p * 1.35 + seedOffset) - 0.5) * 0.48;
                float mainLane = 1.0 - smoothstep(0.055, 0.245,
                    abs(p.y + 0.17 * sin(p.x * 1.45 + seedOffset) + warp));
                float branchA = 1.0 - smoothstep(0.030, 0.130,
                    abs(p.y - 0.43 * p.x - 0.22 + warp * 0.65));
                float branchB = 1.0 - smoothstep(0.026, 0.112,
                    abs(p.y + 0.58 * p.x + 0.31 - warp * 0.52));
                branchA *= smoothstep(-1.10, -0.15, p.x) * (1.0 - smoothstep(0.62, 1.35, p.x));
                branchB *= smoothstep(-0.82, 0.12, p.x) * (1.0 - smoothstep(0.78, 1.48, p.x));
                float cloud = smoothstep(0.30, 0.82, fbm(p * 2.4 + vec2(seedOffset, 3.7)));
                float extinction = clamp(mainLane * (0.46 + cloud * 0.54)
                    + branchA * 0.58 + branchB * 0.48, 0.0, 1.0) * u_Strength;
                if (extinction < 0.004) discard;
                // Destination uses ONE_MINUS_SRC_COLOR. Blue is absorbed most strongly,
                // producing the subdued reddening expected through real dust lanes.
                vec3 absorption = extinction * vec3(0.48, 0.72, 1.0);
                gl_FragColor = vec4(absorption, extinction);
            }
        """
    }

    private val random = Random(sceneSeed)
    val stats = Stats()
    private val objectBuffer = newFloatBuffer(DEEP_SKY_VERTEX_CAPACITY * OBJECT_FLOATS)
    private val fullscreenBuffer = newFloatBuffer(8).apply {
        put(-1f).put(-1f)
        put(1f).put(-1f)
        put(-1f).put(1f)
        put(1f).put(1f)
        position(0)
    }

    private val objectType = IntArray(MAX_OBJECTS)
    private val objectCenterX = FloatArray(MAX_OBJECTS)
    private val objectCenterY = FloatArray(MAX_OBJECTS)
    private val objectSize = FloatArray(MAX_OBJECTS)
    private val objectRotation = FloatArray(MAX_OBJECTS)
    private val objectSeed = FloatArray(MAX_OBJECTS)
    private val objectAlpha = FloatArray(MAX_OBJECTS)
    private val objectReveal = FloatArray(MAX_OBJECTS)
    private val objectRareGate = FloatArray(MAX_OBJECTS)
    private val objectDriftX = FloatArray(MAX_OBJECTS)
    private val objectDriftY = FloatArray(MAX_OBJECTS)
    private val foregroundActive = BooleanArray(MAX_OBJECTS)
    private val foregroundCooldown = FloatArray(MAX_OBJECTS)
    private val foregroundProgress = FloatArray(MAX_OBJECTS)
    private val foregroundDuration = FloatArray(MAX_OBJECTS)
    private val foregroundStartX = FloatArray(MAX_OBJECTS)
    private val foregroundStartY = FloatArray(MAX_OBJECTS)
    private val foregroundEndX = FloatArray(MAX_OBJECTS)
    private val foregroundEndY = FloatArray(MAX_OBJECTS)
    private val foregroundCurveX = FloatArray(MAX_OBJECTS)
    private val foregroundCurveY = FloatArray(MAX_OBJECTS)
    private val foregroundScale = FloatArray(MAX_OBJECTS) { 1f }
    private val foregroundSpinRate = FloatArray(MAX_OBJECTS)

    private var initialized = false
    private var geometryDirty = true
    private var width = 1
    private var height = 1
    private var aspect = 1f
    private var objectCount = 0
    private var sceneGeneration = 0
    private var dustSeed = 0.5f
    private var lastForegroundTimeSeconds = Float.NaN
    private var statsTimeSeconds = Float.NaN

    private var objectProgram = 0
    private var objectPositionHandle = -1
    private var objectUvHandle = -1
    private var objectColorHandle = -1
    private var objectMorphHandle = -1
    private var objectControlHandle = -1
    private var objectTimeHandle = -1
    private var objectAmountHandle = -1
    private var objectRareAmountHandle = -1
    private var objectQualityHandle = -1
    private var objectStyleIntensityHandle = -1
    private var objectPreviewIndexHandle = -1
    private var objectRenderPassHandle = -1

    private var dustProgram = 0
    private var dustPositionHandle = -1
    private var dustAspectHandle = -1
    private var dustStrengthHandle = -1
    private var dustSeedHandle = -1
    private var requestedPreviewObject: PreviewObject? = null
    private var previewObjectIndex = -1
    private var naturalForegroundSuppressed = false

    init {
        generateScene()
    }

    fun init() {
        if (initialized) return
        if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
            objectProgram = createProgram(OBJECT_VERTEX_SHADER, OBJECT_FRAGMENT_SHADER)
        }
        try {
            dustProgram = createProgram(DUST_VERTEX_SHADER, DUST_FRAGMENT_SHADER)
        } catch (failure: RuntimeException) {
            GLES20.glDeleteProgram(objectProgram)
            objectProgram = 0
            throw failure
        }

        if (objectProgram != 0) {
            objectPositionHandle = GLES20.glGetAttribLocation(objectProgram, "a_Position")
            objectUvHandle = GLES20.glGetAttribLocation(objectProgram, "a_Uv")
            objectColorHandle = GLES20.glGetAttribLocation(objectProgram, "a_Color")
            objectMorphHandle = GLES20.glGetAttribLocation(objectProgram, "a_Morph")
            objectControlHandle = GLES20.glGetAttribLocation(objectProgram, "a_Control")
            objectTimeHandle = GLES20.glGetUniformLocation(objectProgram, "u_Time")
            objectAmountHandle = GLES20.glGetUniformLocation(objectProgram, "u_Amount")
            objectRareAmountHandle = GLES20.glGetUniformLocation(objectProgram, "u_RareAmount")
            objectQualityHandle = GLES20.glGetUniformLocation(objectProgram, "u_Quality")
            objectStyleIntensityHandle = GLES20.glGetUniformLocation(objectProgram, "u_StyleIntensity")
            objectPreviewIndexHandle = GLES20.glGetUniformLocation(objectProgram, "u_PreviewIndex")
            objectRenderPassHandle = GLES20.glGetUniformLocation(objectProgram, "u_RenderPass")
        }

        dustPositionHandle = GLES20.glGetAttribLocation(dustProgram, "a_Position")
        dustAspectHandle = GLES20.glGetUniformLocation(dustProgram, "u_Aspect")
        dustStrengthHandle = GLES20.glGetUniformLocation(dustProgram, "u_Strength")
        dustSeedHandle = GLES20.glGetUniformLocation(dustProgram, "u_Seed")

        initialized = true
        if (geometryDirty) rebuildObjectBuffer()
    }

    fun resize(width: Int, height: Int) {
        val nextWidth = max(1, width)
        val nextHeight = max(1, height)
        if (this.width == nextWidth && this.height == nextHeight && !geometryDirty) return
        val dimensionsChanged = this.width != nextWidth || this.height != nextHeight
        this.width = nextWidth
        this.height = nextHeight
        aspect = nextWidth.toFloat() / nextHeight.toFloat()
        if (dimensionsChanged) {
            // The old offscreen endpoints no longer guarantee complete bounds after rotation.
            // Retire that route and let the fixed candidate recycle on the new surface.
            for (i in 0 until objectCount) {
                if (isForegroundType(objectType[i]) && foregroundActive[i]) {
                    cancelForegroundCrossing(i)
                }
            }
        }
        geometryDirty = true
        rebuildObjectBuffer()
    }

    fun resetScene() {
        sceneGeneration += 1
        generateScene()
        rebuildObjectBuffer()
    }

    /**
     * Forces one matching deep-sky candidate to be visible until cleared. Presentation and
     * preference consumption stay with the owner of the EGL surface, which can call this with
     * null only after it knows the preview frame was presented.
     */
    fun forcePreview(previewObject: PreviewObject?) {
        val allowedPreviewObject = if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
            previewObject
        } else {
            null
        }
        val previousType = previewType(requestedPreviewObject)
        val type = previewType(allowedPreviewObject)
        if (type < 0 && isForegroundType(previousType)) {
            // A natural crossing may have kept advancing behind the centered forced
            // asteroid/rogue. Retire every such route before the next labeled object,
            // otherwise it can snap back into view when foreground suppression ends.
            for (i in 0 until objectCount) {
                if (isForegroundType(objectType[i]) && foregroundActive[i]) {
                    cancelForegroundCrossing(i)
                }
            }
        }
        requestedPreviewObject = if (type >= 0) allowedPreviewObject else null
        previewObjectIndex = findFirstObjectOfType(type)
        geometryDirty = true
        rebuildObjectBuffer()
    }

    /** Compatibility alias for callers built against the first isolated renderer draft. */
    fun setPreviewObject(previewObject: PreviewObject?) = forcePreview(previewObject)

    /**
     * Prevents natural asteroid and rogue-planet crossings from competing with a labeled
     * showcase. A forced foreground preview remains centered and visible because it does not
     * depend on the natural crossing scheduler.
     */
    fun setNaturalForegroundSuppressed(suppressed: Boolean) {
        if (naturalForegroundSuppressed == suppressed) return
        naturalForegroundSuppressed = suppressed
        if (suppressed) {
            for (i in 0 until objectCount) {
                if (isForegroundType(objectType[i]) && foregroundActive[i]) {
                    cancelForegroundCrossing(i)
                }
            }
        }
    }

    fun draw(
        timeSeconds: Float,
        config: StarfieldConfig,
        qualityScale: Float
    ): Stats {
        drawBackground(timeSeconds, config, qualityScale)
        drawExtinction(config)
        drawForeground(timeSeconds, config, qualityScale)
        return stats
    }

    /** Draw behind the ordinary star field. Dust and occulting foreground bodies are omitted. */
    fun drawBackground(
        timeSeconds: Float,
        config: StarfieldConfig,
        qualityScale: Float
    ): Stats {
        if (!AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
            for (i in 0 until objectCount) {
                if (isForegroundType(objectType[i]) && foregroundActive[i]) {
                    cancelForegroundCrossing(i)
                }
            }
            requestedPreviewObject = null
            previewObjectIndex = -1
            stats.clear(qualityScale.coerceIn(0.70f, 1f), sceneGeneration)
            statsTimeSeconds = timeSeconds
            return stats
        }
        if (!initialized) init()
        prepareForegroundFrame(timeSeconds, config)

        val quality = qualityScale.coerceIn(0.70f, 1f)
        val amount = effectiveAmount(config, quality)
        // Stable scene rolls encode each morphology's maximum probability. Driving
        // those gates from the deep-sky control keeps background rarity independent
        // from the foreground encounter scheduler.
        val rareAmount = amount
        val styleIntensity = styleIntensity(config.astronomyStyle)
        val hasPreview = previewObjectIndex >= 0 && previewObjectIndex < objectCount
        val renderQuality = if (hasPreview) 1f else quality

        updateStats(amount, rareAmount, renderQuality)
        statsTimeSeconds = timeSeconds
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_BLEND)

        if ((amount > 0.001f || hasPreview) && hasVisibleBackground()) {
            drawObjects(timeSeconds, amount, rareAmount, renderQuality, styleIntensity, 0f)
            stats.submittedVertices = objectCount * VERTICES_PER_QUAD
            stats.drawCalls += 1
        }
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        return stats
    }

    /**
     * Multiplies the already-drawn distant layer through branching extinction lanes. Call this
     * after ordinary/far stars and before nearby bodies. Cinematic style intentionally skips it.
     */
    fun drawExtinction(config: StarfieldConfig): Stats {
        if (!AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
            stats.dustExtinctionActive = false
            return stats
        }
        if (!initialized) init()
        val dustStrength = effectiveDustStrength(config)
        stats.dustExtinctionActive = false
        if (dustStrength <= 0.003f) return stats
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_BLEND)
        drawDust(dustStrength)
        stats.dustExtinctionActive = true
        stats.drawCalls += 1
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        return stats
    }

    /** Draws opaque asteroid and rogue-planet encounters after stars so they truly occult them. */
    fun drawForeground(
        timeSeconds: Float,
        config: StarfieldConfig,
        qualityScale: Float
    ): Stats {
        if (!AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) return stats
        if (!initialized) init()
        prepareForegroundFrame(timeSeconds, config)
        val quality = qualityScale.coerceIn(0.70f, 1f)
        val hasPreview = previewObjectIndex >= 0 && previewObjectIndex < objectCount
        val renderQuality = if (hasPreview) 1f else quality
        if (statsTimeSeconds != timeSeconds) {
            updateStats(0f, 0f, renderQuality)
            statsTimeSeconds = timeSeconds
        }
        if (!hasVisibleForeground()) return stats
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_BLEND)
        drawObjects(timeSeconds, 0f, 0f, renderQuality, styleIntensity(config.astronomyStyle), 1f)
        stats.submittedVertices += objectCount * VERTICES_PER_QUAD
        stats.drawCalls += 1
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        return stats
    }

    fun release() {
        if (objectProgram != 0) GLES20.glDeleteProgram(objectProgram)
        if (dustProgram != 0) GLES20.glDeleteProgram(dustProgram)
        objectProgram = 0
        dustProgram = 0
        initialized = false
    }

    private fun drawObjects(
        timeSeconds: Float,
        amount: Float,
        rareAmount: Float,
        quality: Float,
        styleIntensity: Float,
        renderPass: Float
    ) {
        GLES20.glUseProgram(objectProgram)
        GLES20.glUniform1f(objectTimeHandle, wrapPositive(timeSeconds, 600f))
        GLES20.glUniform1f(objectAmountHandle, amount)
        GLES20.glUniform1f(objectRareAmountHandle, rareAmount)
        GLES20.glUniform1f(objectQualityHandle, quality)
        GLES20.glUniform1f(objectStyleIntensityHandle, styleIntensity)
        GLES20.glUniform1f(objectPreviewIndexHandle, previewObjectIndex.toFloat())
        GLES20.glUniform1f(objectRenderPassHandle, renderPass)

        val stride = OBJECT_FLOATS * FLOAT_BYTES
        bindAttribute(objectPositionHandle, 2, stride, 0)
        bindAttribute(objectUvHandle, 2, stride, 2)
        bindAttribute(objectColorHandle, 4, stride, 4)
        bindAttribute(objectMorphHandle, 4, stride, 8)
        bindAttribute(objectControlHandle, 4, stride, 12)

        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, objectCount * VERTICES_PER_QUAD)

        GLES20.glDisableVertexAttribArray(objectPositionHandle)
        GLES20.glDisableVertexAttribArray(objectUvHandle)
        GLES20.glDisableVertexAttribArray(objectColorHandle)
        GLES20.glDisableVertexAttribArray(objectMorphHandle)
        GLES20.glDisableVertexAttribArray(objectControlHandle)
        objectBuffer.position(0)
    }

    private fun drawDust(strength: Float) {
        GLES20.glUseProgram(dustProgram)
        GLES20.glUniform1f(dustAspectHandle, aspect)
        GLES20.glUniform1f(dustStrengthHandle, strength)
        GLES20.glUniform1f(dustSeedHandle, dustSeed)
        fullscreenBuffer.position(0)
        GLES20.glVertexAttribPointer(
            dustPositionHandle,
            2,
            GLES20.GL_FLOAT,
            false,
            2 * FLOAT_BYTES,
            fullscreenBuffer
        )
        GLES20.glEnableVertexAttribArray(dustPositionHandle)
        // Component-wise multiplicative extinction: destination *= (1 - absorption).
        GLES20.glBlendFunc(GLES20.GL_ZERO, GLES20.GL_ONE_MINUS_SRC_COLOR)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(dustPositionHandle)
        fullscreenBuffer.position(0)
    }

    private fun bindAttribute(handle: Int, componentCount: Int, stride: Int, floatOffset: Int) {
        objectBuffer.position(floatOffset)
        GLES20.glVertexAttribPointer(handle, componentCount, GLES20.GL_FLOAT, false, stride, objectBuffer)
        GLES20.glEnableVertexAttribArray(handle)
    }

    private fun updateStats(amount: Float, rareAmount: Float, quality: Float) {
        stats.clear(quality, sceneGeneration)
        for (i in 0 until objectCount) {
            val forcedPreview = i == previewObjectIndex
            if (isForegroundType(objectType[i])) {
                val displayedX = if (forcedPreview) 0f else objectCenterX[i]
                val displayedY = if (forcedPreview) PREVIEW_CENTER_Y else objectCenterY[i]
                when (objectType[i]) {
                    TYPE_ASTEROID -> {
                        stats.asteroidEncounterActive = foregroundActive[i]
                        stats.asteroidCenterX = displayedX
                        stats.asteroidCenterY = displayedY
                        stats.asteroidCrossingProgress = foregroundProgress[i]
                        stats.asteroidTumbleRadians = objectRotation[i]
                    }
                    TYPE_ROGUE_PLANET -> {
                        stats.roguePlanetEncounterActive = foregroundActive[i]
                        stats.roguePlanetCenterX = displayedX
                        stats.roguePlanetCenterY = displayedY
                        stats.roguePlanetCrossingProgress = foregroundProgress[i]
                    }
                }
                if (!forcedPreview && !foregroundVisibleOnScreen(i)) continue
            } else {
            val amountVisibility = smoothStep(objectReveal[i] - 0.07f, objectReveal[i] + 0.02f, amount)
            val rareVisibility = if (objectRareGate[i] < 0f) {
                1f
            } else {
                smoothStep(objectRareGate[i] - 0.035f, objectRareGate[i] + 0.020f, rareAmount)
            }
            if (!forcedPreview && amountVisibility * rareVisibility * objectAlpha[i] < 0.008f) continue
            }
            stats.visibleObjects += 1
            if (forcedPreview) {
                stats.previewObject = requestedPreviewObject
                stats.previewVisible = true
            }
            when (objectType[i]) {
                TYPE_SPIRAL_GALAXY, TYPE_EDGE_ON_GALAXY, TYPE_ELLIPTICAL_GALAXY ->
                    stats.visibleGalaxies += 1
                TYPE_OPEN_CLUSTER -> stats.visibleOpenClusters += 1
                TYPE_GLOBULAR_CLUSTER -> stats.visibleGlobularClusters += 1
                TYPE_SUPERNOVA_REMNANT -> stats.visibleSupernovaRemnants += 1
                TYPE_PROTOSTAR -> stats.visibleProtostars += 1
                TYPE_BOW_SHOCK -> stats.visibleBowShocks += 1
                TYPE_WOLF_RAYET -> stats.visibleWolfRayetSystems += 1
                TYPE_GALAXY_LENS -> stats.visibleGalaxyLenses += 1
                TYPE_ASTEROID -> stats.visibleAsteroids += 1
                TYPE_ROGUE_PLANET -> stats.visibleRoguePlanets += 1
            }
        }
    }

    private fun generateScene() {
        random.setSeed(sceneSeed + sceneGeneration.toLong() * 0x6C8E9CF570932BD5L)
        objectCount = 0

        addObject(TYPE_SPIRAL_GALAXY, 0.08f, 0.72f)
        addObject(TYPE_OPEN_CLUSTER, 0.15f, 0.82f)
        addObject(TYPE_EDGE_ON_GALAXY, 0.24f, 0.68f)
        addObject(TYPE_ELLIPTICAL_GALAXY, 0.34f, 0.64f)
        addObject(TYPE_SPIRAL_GALAXY, 0.44f, 0.64f)
        addObject(TYPE_OPEN_CLUSTER, 0.54f, 0.72f)
        addObject(TYPE_GLOBULAR_CLUSTER, 0.62f, 0.74f)
        addObject(TYPE_EDGE_ON_GALAXY, 0.70f, 0.58f)
        addObject(TYPE_ELLIPTICAL_GALAXY, 0.78f, 0.56f)
        addObject(TYPE_SPIRAL_GALAXY, 0.86f, 0.55f)
        addObject(TYPE_OPEN_CLUSTER, 0.94f, 0.62f)

        // A single candidate enforces the one-remnant-per-scene limit. Each rare object
        // also receives a stable scene roll, so maximum settings do not guarantee a zoo.
        addObject(TYPE_SUPERNOVA_REMNANT, 0.30f, 0.58f, 0.45f)
        addObject(TYPE_PROTOSTAR, 0.45f, 0.68f, 0.35f)
        addObject(TYPE_BOW_SHOCK, 0.55f, 0.74f, 0.04f)
        addObject(TYPE_WOLF_RAYET, 0.65f, 0.72f, 0.025f)
        addObject(TYPE_GALAXY_LENS, 0.75f, 0.64f, 0.010f)
        addObject(TYPE_ASTEROID, 0f, 1f)
        addObject(TYPE_ROGUE_PLANET, 0f, 1f)

        dustSeed = random.nextFloat()
        previewObjectIndex = findFirstObjectOfType(previewType(requestedPreviewObject))
        lastForegroundTimeSeconds = Float.NaN
        statsTimeSeconds = Float.NaN
        geometryDirty = true
    }

    private fun addObject(type: Int, reveal: Float, alpha: Float, maximumProbability: Float = 0f) {
        if (objectCount >= MAX_OBJECTS) return
        val i = objectCount++
        val placementAngle = i.toFloat() * 2.3999631f + random.nextFloat() * 0.45f
        val placementRadius = 0.20f + sqrt(random.nextFloat()) * 0.72f
        objectType[i] = type
        objectCenterX[i] = cos(placementAngle) * placementRadius
        objectCenterY[i] = sin(placementAngle) * placementRadius
        objectSize[i] = random.nextFloat()
        objectRotation[i] = random.nextFloat() * TWO_PI
        objectSeed[i] = random.nextFloat()
        objectAlpha[i] = alpha
        objectReveal[i] = reveal
        objectRareGate[i] = if (maximumProbability > 0f) {
            random.nextFloat() / maximumProbability
        } else {
            -1f
        }
        if (isForegroundType(type)) {
            objectDriftX[i] = 0f
            objectDriftY[i] = 0f
            initializeForegroundCandidate(i)
        } else {
            objectDriftX[i] = (random.nextFloat() - 0.5f) * 0.0026f
            objectDriftY[i] = (random.nextFloat() - 0.5f) * 0.0022f
        }
    }

    private fun rebuildObjectBuffer() {
        objectBuffer.clear()
        val minimumDimension = min(width, height).toFloat()
        for (i in 0 until objectCount) {
            val forcedPreview = i == previewObjectIndex
            val naturalRadius = objectRadiusPx(i, minimumDimension) * if (isForegroundType(objectType[i])) {
                foregroundScale[i]
            } else {
                1f
            }
            val radiusPx = if (forcedPreview) {
                max(naturalRadius, minimumDimension * previewRadiusFraction(objectType[i]))
            } else {
                naturalRadius
            }
            val radiusX = radiusPx * 2f / width.toFloat()
            val radiusY = radiusPx * 2f / height.toFloat()
            val safeX = if (forcedPreview) {
                0f
            } else if (isForegroundType(objectType[i])) {
                objectCenterX[i]
            } else objectCenterX[i].coerceIn(
                    -1f + radiusX + DRIFT_MARGIN_NDC,
                    1f - radiusX - DRIFT_MARGIN_NDC
                )
            val safeY = if (forcedPreview) {
                PREVIEW_CENTER_Y
            } else if (isForegroundType(objectType[i])) {
                objectCenterY[i]
            } else objectCenterY[i].coerceIn(
                    -1f + radiusY + DRIFT_MARGIN_NDC,
                    1f - radiusY - DRIFT_MARGIN_NDC
                )
            putObjectQuad(i, safeX, safeY, radiusX, radiusY)
        }
        objectBuffer.position(0)
        geometryDirty = false
    }

    private fun objectRadiusPx(i: Int, minimumDimension: Float): Float {
        val size = objectSize[i]
        return when (objectType[i]) {
            TYPE_SPIRAL_GALAXY -> 3f + size * 6f
            TYPE_EDGE_ON_GALAXY -> 1.5f + size * 7.5f
            TYPE_ELLIPTICAL_GALAXY -> 2.5f + size * 6.5f
            TYPE_OPEN_CLUSTER -> minimumDimension * (0.040f + size * 0.085f)
            TYPE_GLOBULAR_CLUSTER -> minimumDimension * (0.025f + size * 0.035f)
            TYPE_SUPERNOVA_REMNANT -> minimumDimension * (0.10f + size * 0.07f)
            TYPE_PROTOSTAR -> 24f + size * 24f
            TYPE_BOW_SHOCK -> 30f + size * 36f
            TYPE_WOLF_RAYET -> 38f + size * 34f
            TYPE_GALAXY_LENS -> 18f + size * 25f
            TYPE_ASTEROID -> minimumDimension * (0.060f + size * 0.070f)
            TYPE_ROGUE_PLANET -> minimumDimension * (0.070f + size * 0.080f)
            else -> 8f
        }.coerceAtMost(minimumDimension * 0.28f)
    }

    private fun previewRadiusFraction(type: Int): Float = when (type) {
        TYPE_SPIRAL_GALAXY -> 0.12f
        TYPE_EDGE_ON_GALAXY -> 0.12f
        TYPE_ELLIPTICAL_GALAXY -> 0.115f
        TYPE_OPEN_CLUSTER -> 0.14f
        TYPE_GLOBULAR_CLUSTER -> 0.125f
        TYPE_SUPERNOVA_REMNANT -> 0.175f
        TYPE_PROTOSTAR -> 0.145f
        TYPE_BOW_SHOCK -> 0.155f
        TYPE_WOLF_RAYET -> 0.16f
        TYPE_GALAXY_LENS -> 0.16f
        TYPE_ASTEROID, TYPE_ROGUE_PLANET -> 0.14f
        else -> 0.10f
    }

    private fun putObjectQuad(i: Int, cx: Float, cy: Float, rx: Float, ry: Float) {
        val left = cx - rx
        val right = cx + rx
        val bottom = cy - ry
        val top = cy + ry
        putObjectVertex(i, left, bottom, 0f, 0f)
        putObjectVertex(i, right, bottom, 1f, 0f)
        putObjectVertex(i, right, top, 1f, 1f)
        putObjectVertex(i, left, bottom, 0f, 0f)
        putObjectVertex(i, right, top, 1f, 1f)
        putObjectVertex(i, left, top, 0f, 1f)
    }

    private fun putObjectVertex(i: Int, x: Float, y: Float, u: Float, v: Float) {
        var tintR = 1f
        var tintG = 1f
        var tintB = 1f
        when (objectType[i]) {
            TYPE_SPIRAL_GALAXY, TYPE_OPEN_CLUSTER -> {
                tintR = 0.90f
                tintG = 0.95f
            }
            TYPE_ELLIPTICAL_GALAXY, TYPE_GLOBULAR_CLUSTER -> tintB = 0.90f
            TYPE_SUPERNOVA_REMNANT, TYPE_BOW_SHOCK, TYPE_WOLF_RAYET -> {
                tintG = 0.93f
                tintB = 0.88f
            }
        }
        objectBuffer.put(x)
        objectBuffer.put(y)
        objectBuffer.put(u)
        objectBuffer.put(v)
        objectBuffer.put(tintR)
        objectBuffer.put(tintG)
        objectBuffer.put(tintB)
        objectBuffer.put(objectAlpha[i])
        objectBuffer.put(objectType[i].toFloat())
        objectBuffer.put(objectSeed[i])
        objectBuffer.put(objectRotation[i])
        objectBuffer.put(i.toFloat())
        objectBuffer.put(objectDriftX[i])
        objectBuffer.put(objectDriftY[i])
        if (isForegroundType(objectType[i])) {
            val previewSuppressesCandidate =
                previewObjectIndex >= 0 &&
                    isForegroundType(objectType[previewObjectIndex]) &&
                    previewObjectIndex != i
            objectBuffer.put(if (foregroundActive[i] && !previewSuppressesCandidate) 1f else 0f)
            objectBuffer.put(-1f)
        } else {
            objectBuffer.put(objectReveal[i])
            objectBuffer.put(objectRareGate[i])
        }
    }

    private fun prepareForegroundFrame(timeSeconds: Float, config: StarfieldConfig) {
        val suppressNatural = naturalForegroundSuppressed || previewObjectIndex >= 0
        val encounterRate = if (suppressNatural) 0f else effectiveForegroundEncounterRate(config)
        updateForegroundCrossings(timeSeconds, encounterRate)
        if (geometryDirty) rebuildObjectBuffer()
    }

    private fun updateForegroundCrossings(timeSeconds: Float, encounterRate: Float) {
        if (!timeSeconds.isFinite()) return
        val previousTime = lastForegroundTimeSeconds
        lastForegroundTimeSeconds = timeSeconds
        if (previousTime.isNaN()) return
        if (timeSeconds == previousTime) return

        val rawDelta = timeSeconds - previousTime
        val dt = when {
            rawDelta < 0f -> FOREGROUND_TIME_RESET_STEP
            rawDelta > FOREGROUND_MAX_FRAME_STEP -> FOREGROUND_MAX_FRAME_STEP
            else -> rawDelta
        }
        if (dt <= 0f) return
        val rate = encounterRate.coerceIn(0f, 1f)
        var activeIndex = -1

        for (i in 0 until objectCount) {
            if (!isForegroundType(objectType[i]) || !foregroundActive[i]) continue
            if (rate <= 0.001f) {
                cancelForegroundCrossing(i)
                continue
            }
            advanceForegroundCrossing(i, dt)
            if (foregroundActive[i]) activeIndex = i
        }

        if (rate > 0.001f) {
            var readyIndex = -1
            var shortestCooldown = Float.MAX_VALUE
            for (i in 0 until objectCount) {
                if (!isForegroundType(objectType[i]) || foregroundActive[i]) continue
                foregroundCooldown[i] -= dt * rate
                if (foregroundCooldown[i] <= 0f && foregroundCooldown[i] < shortestCooldown) {
                    shortestCooldown = foregroundCooldown[i]
                    readyIndex = i
                }
            }
            // Only one large foreground body can cross the screen at a time.
            if (activeIndex < 0 && readyIndex >= 0) startForegroundCrossing(readyIndex)
        }

        if (
            previewObjectIndex >= 0 &&
            objectType[previewObjectIndex] == TYPE_ASTEROID &&
            !foregroundActive[previewObjectIndex]
        ) {
            objectRotation[previewObjectIndex] = wrapAngle(
                objectRotation[previewObjectIndex] + foregroundSpinRate[previewObjectIndex] * dt
            )
            geometryDirty = true
        }
    }

    private fun initializeForegroundCandidate(i: Int) {
        foregroundActive[i] = false
        foregroundProgress[i] = 0f
        foregroundDuration[i] = 1f
        foregroundScale[i] = 0.72f
        foregroundStartX[i] = 2f
        foregroundStartY[i] = 2f
        foregroundEndX[i] = 2f
        foregroundEndY[i] = 2f
        foregroundCurveX[i] = 0f
        foregroundCurveY[i] = 0f
        objectCenterX[i] = 2f
        objectCenterY[i] = 2f
        if (objectType[i] == TYPE_ASTEROID) {
            foregroundCooldown[i] = randomRange(
                ASTEROID_INITIAL_COOLDOWN_MIN,
                ASTEROID_INITIAL_COOLDOWN_MAX
            )
            foregroundSpinRate[i] = randomSignedRange(0.12f, 0.45f)
        } else {
            foregroundCooldown[i] = randomRange(
                ROGUE_INITIAL_COOLDOWN_MIN,
                ROGUE_INITIAL_COOLDOWN_MAX
            )
            foregroundSpinRate[i] = randomSignedRange(0.018f, 0.055f)
        }
    }

    private fun startForegroundCrossing(i: Int) {
        val minimumDimension = min(width, height).toFloat()
        val maximumRadiusPx = objectRadiusPx(i, minimumDimension) * 1.22f
        val radiusX = maximumRadiusPx * 2f / width.toFloat()
        val radiusY = maximumRadiusPx * 2f / height.toFloat()
        // Reserve the curve amplitude as well as the body's maximum projected radius, so the
        // complete silhouette stays within the perpendicular screen bounds during a crossing.
        val horizontalSafeY = max(0.02f, 1f - radiusY - 0.24f)
        val verticalSafeX = max(0.02f, 1f - radiusX - 0.24f)
        val side = random.nextInt(4)
        if (side == 0 || side == 1) {
            val y0 = randomRange(-horizontalSafeY, horizontalSafeY)
            val y1 = (y0 + randomRange(-0.30f, 0.30f)).coerceIn(-horizontalSafeY, horizontalSafeY)
            val outsideX = 1f + radiusX + FOREGROUND_EDGE_PADDING
            foregroundStartX[i] = if (side == 0) -outsideX else outsideX
            foregroundEndX[i] = if (side == 0) outsideX else -outsideX
            foregroundStartY[i] = y0
            foregroundEndY[i] = y1
            foregroundCurveX[i] = 0f
            foregroundCurveY[i] = randomSignedRange(0.05f, 0.18f)
        } else {
            val x0 = randomRange(-verticalSafeX, verticalSafeX)
            val x1 = (x0 + randomRange(-0.30f, 0.30f)).coerceIn(-verticalSafeX, verticalSafeX)
            val outsideY = 1f + radiusY + FOREGROUND_EDGE_PADDING
            foregroundStartX[i] = x0
            foregroundEndX[i] = x1
            foregroundStartY[i] = if (side == 2) -outsideY else outsideY
            foregroundEndY[i] = if (side == 2) outsideY else -outsideY
            foregroundCurveX[i] = randomSignedRange(0.05f, 0.18f)
            foregroundCurveY[i] = 0f
        }

        foregroundDuration[i] = if (objectType[i] == TYPE_ASTEROID) {
            foregroundSpinRate[i] = randomSignedRange(0.12f, 0.45f)
            randomRange(ASTEROID_DURATION_MIN, ASTEROID_DURATION_MAX)
        } else {
            foregroundSpinRate[i] = randomSignedRange(0.018f, 0.055f)
            randomRange(ROGUE_DURATION_MIN, ROGUE_DURATION_MAX)
        }
        foregroundProgress[i] = 0f
        foregroundScale[i] = 0.72f
        foregroundActive[i] = true
        objectCenterX[i] = foregroundStartX[i]
        objectCenterY[i] = foregroundStartY[i]
        geometryDirty = true
    }

    private fun advanceForegroundCrossing(i: Int, dt: Float) {
        val duration = max(0.1f, foregroundDuration[i])
        val progress = (foregroundProgress[i] + dt / duration).coerceAtMost(1f)
        foregroundProgress[i] = progress
        objectCenterX[i] = ForegroundCrossingMath.centerX(
            foregroundStartX[i],
            foregroundEndX[i],
            foregroundCurveX[i],
            progress
        )
        objectCenterY[i] = ForegroundCrossingMath.centerY(
            foregroundStartY[i],
            foregroundEndY[i],
            foregroundCurveY[i],
            progress
        )
        foregroundScale[i] = 0.72f + sin(progress * 3.1415927f) * 0.48f
        objectRotation[i] = wrapAngle(objectRotation[i] + foregroundSpinRate[i] * dt)
        geometryDirty = true
        if (progress >= 1f) finishForegroundCrossing(i)
    }

    private fun finishForegroundCrossing(i: Int) {
        foregroundActive[i] = false
        foregroundScale[i] = 0.72f
        foregroundCooldown[i] = if (objectType[i] == TYPE_ASTEROID) {
            randomRange(ASTEROID_COOLDOWN_MIN, ASTEROID_COOLDOWN_MAX)
        } else {
            randomRange(ROGUE_COOLDOWN_MIN, ROGUE_COOLDOWN_MAX)
        }
    }

    private fun cancelForegroundCrossing(i: Int) {
        foregroundActive[i] = false
        foregroundProgress[i] = 0f
        foregroundScale[i] = 0.72f
        foregroundCooldown[i] = if (objectType[i] == TYPE_ASTEROID) {
            randomRange(ASTEROID_INITIAL_COOLDOWN_MIN, ASTEROID_INITIAL_COOLDOWN_MAX)
        } else {
            randomRange(ROGUE_INITIAL_COOLDOWN_MIN, ROGUE_INITIAL_COOLDOWN_MAX)
        }
        geometryDirty = true
    }

    private fun foregroundVisibleOnScreen(i: Int): Boolean {
        if (!foregroundActive[i]) return false
        if (
            previewObjectIndex >= 0 &&
            isForegroundType(objectType[previewObjectIndex]) &&
            previewObjectIndex != i
        ) {
            return false
        }
        val minimumDimension = min(width, height).toFloat()
        val radiusPx = objectRadiusPx(i, minimumDimension) * foregroundScale[i]
        return ForegroundCrossingMath.overlapsScreen(
            objectCenterX[i],
            objectCenterY[i],
            radiusPx * 2f / width.toFloat(),
            radiusPx * 2f / height.toFloat()
        )
    }

    private fun isForegroundType(type: Int): Boolean =
        type == TYPE_ASTEROID || type == TYPE_ROGUE_PLANET

    private fun randomRange(minimum: Float, maximum: Float): Float =
        minimum + random.nextFloat() * (maximum - minimum)

    private fun randomSignedRange(minimumMagnitude: Float, maximumMagnitude: Float): Float {
        val magnitude = randomRange(minimumMagnitude, maximumMagnitude)
        return if (random.nextBoolean()) magnitude else -magnitude
    }

    private fun wrapAngle(value: Float): Float = wrapPositive(value, TWO_PI)

    private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
        if (edge0 == edge1) return if (value < edge0) 0f else 1f
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun previewType(previewObject: PreviewObject?): Int = when (previewObject) {
        PreviewObject.SPIRAL_GALAXY -> TYPE_SPIRAL_GALAXY
        PreviewObject.EDGE_ON_GALAXY -> TYPE_EDGE_ON_GALAXY
        PreviewObject.ELLIPTICAL_GALAXY -> TYPE_ELLIPTICAL_GALAXY
        PreviewObject.OPEN_CLUSTER -> TYPE_OPEN_CLUSTER
        PreviewObject.GLOBULAR_CLUSTER -> TYPE_GLOBULAR_CLUSTER
        PreviewObject.SUPERNOVA_REMNANT -> TYPE_SUPERNOVA_REMNANT
        PreviewObject.PROTOSTAR_DISK -> TYPE_PROTOSTAR
        PreviewObject.RUNAWAY_STAR_BOW_SHOCK -> TYPE_BOW_SHOCK
        PreviewObject.WOLF_RAYET_BINARY -> TYPE_WOLF_RAYET
        PreviewObject.GALAXY_SCALE_LENS -> TYPE_GALAXY_LENS
        PreviewObject.ASTEROID -> TYPE_ASTEROID
        PreviewObject.ROGUE_PLANET -> TYPE_ROGUE_PLANET
        else -> -1
    }

    private fun findFirstObjectOfType(type: Int): Int {
        if (type < 0) return -1
        for (i in 0 until objectCount) {
            if (objectType[i] == type) return i
        }
        return -1
    }

    private fun effectiveAmount(config: StarfieldConfig, quality: Float): Float {
        val countScale = if (quality < 0.76f) 0.82f + (quality - 0.70f) else 1f
        return (config.deepSkyAmount.coerceIn(0f, 1f) * countScale).coerceIn(0f, 1f)
    }

    private fun effectiveForegroundEncounterRate(config: StarfieldConfig): Float =
        AstronomySceneRules.foregroundEncounterRate(
            config.astronomyStyle,
            config.foregroundEncounterFrequency
        )

    private fun styleIntensity(style: AstronomyStyle): Float = when (style) {
        AstronomyStyle.CINEMATIC -> 1.08f
        AstronomyStyle.BALANCED -> 0.94f
        AstronomyStyle.STRICT -> 0.82f
    }

    private fun effectiveDustStrength(config: StarfieldConfig): Float {
        if (config.astronomyStyle == AstronomyStyle.CINEMATIC) return 0f
        val styleScale = if (config.astronomyStyle == AstronomyStyle.STRICT) 0.44f else 0.54f
        return (config.dustAmount.coerceIn(0f, 1f) * styleScale).coerceIn(0f, 0.54f)
    }

    private fun hasVisibleBackground(): Boolean =
        stats.visibleObjects - stats.visibleAsteroids - stats.visibleRoguePlanets > 0

    private fun hasVisibleForeground(): Boolean =
        stats.visibleAsteroids > 0 || stats.visibleRoguePlanets > 0

    private fun wrapPositive(value: Float, period: Float): Float {
        if (period <= 0f) return 0f
        var wrapped = value % period
        if (wrapped < 0f) wrapped += period
        return wrapped
    }

    private fun newFloatBuffer(floatCount: Int): FloatBuffer =
        ByteBuffer.allocateDirect(floatCount * FLOAT_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragmentShader = try {
            compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        } catch (failure: RuntimeException) {
            GLES20.glDeleteShader(vertexShader)
            throw failure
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
            throw RuntimeException("Deep-sky OpenGL program link failed: $log")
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
            throw RuntimeException("Deep-sky OpenGL shader compile failed: $log")
        }
        return shader
    }
}
