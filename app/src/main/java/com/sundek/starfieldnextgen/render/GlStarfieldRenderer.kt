package com.sundek.starfieldnextgen.render

import android.content.Context
import android.content.SharedPreferences
import android.opengl.GLES20
import android.util.Log
import com.sundek.starfieldnextgen.settings.AstronomyFeatureGate
import com.sundek.starfieldnextgen.settings.AstronomyStyle
import com.sundek.starfieldnextgen.settings.PreviewObject
import com.sundek.starfieldnextgen.settings.PreviewPresentation
import com.sundek.starfieldnextgen.settings.ResolvedBodyDetail
import com.sundek.starfieldnextgen.settings.StarfieldConfig
import com.sundek.starfieldnextgen.settings.StarfieldPrefs
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Random
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal class GlStarfieldRenderer(
    private val context: Context,
    private val allowPreviewTestRequests: Boolean = false,
    private val random: Random = Random(),
    flight: Flight = Flight(random.nextLong()),
    private val preferEs31: Boolean = true
) {
    private companion object {
        const val TAG = "GlStarfieldRenderer"
        const val FLOAT_SIZE_BYTES = 4
        const val POINT_FLOATS = 7
        const val LINE_FLOATS = 6
        const val QUAD_FLOATS = 8
        const val NEBULA_FLOATS = 10
        const val PULSAR_FLOATS = 10
        const val MAX_PLANETS_PER_SYSTEM = 4
        const val MAX_FLYBY_SYSTEMS = 56
        const val MAX_FLYBY_PLANETS = 5
        const val FLYBY_ORBIT_SEGMENTS = 18
        const val MAX_NEBULAS = 20
        const val MAX_DUST = 3200
        const val MAX_CLUSTERS = 6
        const val MAX_BLACK_HOLES = 1
        const val MAX_COMETS = 4
        const val MAX_VISIBLE_PULSARS = 1
        const val MAX_VISIBLE_STELLAR_PHENOMENA = 64
        const val NEBULA_LOBES = 6
        const val BLACK_HOLE_STARTUP_DELAY_SECONDS = 3.5f
        const val MIN_RUNTIME_QUALITY_SCALE = 0.70f
        const val PREVIEW_SHOWCASE_EFFECT_RATE = 0.25f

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
        const val STAR_NEAR_EXIT_Z = 0.035f
        const val FLYBY_NEAR_EXIT_Z = 0.025f
        const val STAR_MIN_SCREEN_EXIT_SPEED = 0.68f
        const val STAR_MAX_SCREEN_EXIT_SPEED = 3.40f
        const val FLYBY_MIN_SCREEN_EXIT_SPEED = 0.48f
        const val FLYBY_MAX_SCREEN_EXIT_SPEED = 2.40f
        const val EXIT_MOTION_EPSILON = 0.0001f
        const val QUALITY_FADE_OUT_PER_SECOND = 1.75f
        const val QUALITY_FADE_IN_PER_SECOND = 2.40f
        const val SUPERNOVA_TIME_SCALE = 3.0f
        const val SUPERNOVA_EXPANSION_SECONDS = 0.32f
        const val SUPERNOVA_WAVE_MATURITY_SECONDS = 2.8f
        const val SUPERNOVA_SUSTAINED_GROWTH_FRACTION = 0.80f
        const val SUPERNOVA_MIN_SCREEN_EXIT_SPEED = 2.60f
        const val SUPERNOVA_MAX_SCREEN_EXIT_SPEED = 3.00f
        const val SUPERNOVA_POST_EXPLOSION_FLIGHT_MULTIPLIER = 1.00f
        // This is only a failsafe. A supernova normally ends when its entire
        // expanding volume has followed the progenitor past a screen edge.
        const val SUPERNOVA_DURATION_SECONDS = 45.0f
        const val SUPERNOVA_SAFETY_TIMEOUT_SECONDS = 180.0f
        const val SUPERNOVA_STARTUP_GRACE_SECONDS = 12f
        const val MIN_EVENT_SPACING_SECONDS = 45f
        const val SUPERNOVA_MIN_COOLDOWN_SECONDS = 55f
        const val SUPERNOVA_MAX_COOLDOWN_SECONDS = 95f
        const val FORCED_SUPERNOVA_DEADLINE_NS = 8_000_000_000L
        const val PULSAR_STARTUP_GRACE_SECONDS = 300f
        const val PULSAR_MIN_COOLDOWN_SECONDS = 900f
        const val PULSAR_MAX_COOLDOWN_SECONDS = 1_800f
        const val PULSAR_MIN_DURATION_SECONDS = 6.2f
        const val PULSAR_MAX_DURATION_SECONDS = 8.4f
        const val PULSAR_MIN_SPIN_RADIANS_PER_SECOND = 11.165f
        const val PULSAR_MAX_SPIN_RADIANS_PER_SECOND = 19.0f
        const val PULSAR_NATURAL_MAX_RADIUS_FRACTION = 0.20f
        const val PULSAR_FORCED_MAX_RADIUS_FRACTION = 0.24f
        const val PULSAR_ROUTE_EXIT_PADDING = 0.16f
        const val PLANETARY_NEBULA_CHANCE_PER_WHITE_DWARF = 0.0005f
        const val RED_DWARF_FLARE_CHANCE_PER_CLOSE_PASS = 0.04f
        const val ECLIPSING_BINARY_CHANCE = 0.10f
        const val CLASSICAL_NOVA_CHANCE_PER_WHITE_DWARF_BINARY = 0.06f
        const val FLARE_MIN_COOLDOWN_SECONDS = 45f
        const val FLARE_MAX_COOLDOWN_SECONDS = 90f
        const val NOVA_MIN_COOLDOWN_SECONDS = 180f
        const val NOVA_MAX_COOLDOWN_SECONDS = 360f
    }

    data class RendererStats(
        val configuredStars: Int,
        val renderedStars: Int,
        val configuredFlybySystems: Int,
        val renderedFlybySystems: Int,
        val qualityScale: Float,
        val visibleStars: Int,
        val gpuStars: Int,
        val visiblePlanets: Int,
        val visibleFlybySystems: Int,
        val visibleFlybyPlanets: Int,
        val visibleDust: Int,
        val visibleNebulas: Int,
        val visibleComets: Int,
        val activeBlackHoles: Int,
        val activeBlackHoleLenses: Int,
        val activeSupernovas: Int,
        val totalSupernovas: Int,
        val visiblePulsars: Int,
        val visiblePlanetaryNebulas: Int,
        val activeStellarFlares: Int,
        val activeNovae: Int,
        val visibleEclipsingBinaries: Int,
        val visibleDeepSkyObjects: Int,
        val visibleGalaxies: Int,
        val visibleOpenClusters: Int,
        val visibleGlobularClusters: Int,
        val visibleSupernovaRemnants: Int,
        val visibleProtostars: Int,
        val visibleBowShocks: Int,
        val visibleWolfRayetSystems: Int,
        val visibleGalaxyLenses: Int,
        val visibleAsteroids: Int,
        val visibleRoguePlanets: Int,
        val dustExtinctionActive: Boolean,
        val resolvedPlanets: Int,
        val resolvedComets: Int,
        val droppedResolvedBodies: Int
    )

    /** Keep the route and disk phases when a hidden wallpaper releases its GL resources. */
    class Flight(seed: Long) {
        val galaxies = GalaxyLayer(Random(seed))
        val regions = FlightRegions()
    }

    private val galaxyLayer = flight.galaxies
    private val regions = flight.regions
    private val background = BackgroundTarget()
    private val backgroundQuality = BackgroundQuality()
    private var planetProgramReady = false
    private val deepSkyRenderer = DeepSkyRenderer()
    private val resolvedBodyRenderer = ResolvedBodyRenderer()
    private var config: StarfieldConfig = StarfieldPrefs.read(context)
    private var width = 1
    private var height = 1
    private var aspect = 1f
    private var initialized = false
    private var populationInitialized = false
    private val clock = SceneClock()
    private var rendererAgeSeconds = 0f
    private var runtimeQualityScale = 1f
    private var targetRuntimeQualityScale = 1f
    private var statsVisibleStars = 0
    private var statsRenderedStars = 0
    private var statsVisiblePlanets = 0
    private var statsVisibleFlybySystems = 0
    private var statsRenderedFlybySystems = 0
    private var statsVisibleFlybyPlanets = 0
    private var statsVisibleDust = 0
    private var statsVisibleNebulas = 0
    private var statsVisibleComets = 0
    private var statsActiveBlackHoles = 0
    private var statsActiveBlackHoleLenses = 0
    private var statsActiveSupernovas = 0
    private var totalSupernovas = 0
    private var statsVisiblePulsars = 0
    private var statsVisiblePlanetaryNebulas = 0
    private var statsActiveStellarFlares = 0
    private var statsActiveNovae = 0
    private var statsVisibleEclipsingBinaries = 0
    private var stellarFlareCooldownSeconds = 8f
    private var classicalNovaCooldownSeconds = 45f
    private var starPopulationCeiling = 0
    private var flybyPopulationCeiling = 0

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
    private val starScreenExitActive = BooleanArray(maxStars)
    private val starScreenExitDirectionX = FloatArray(maxStars)
    private val starScreenExitDirectionY = FloatArray(maxStars)
    private val starScreenExitSpeed = FloatArray(maxStars)
    private val starQualityEnabled = BooleanArray(maxStars)
    private val starQualityFade = FloatArray(maxStars)
    private val starType = IntArray(maxStars)
    private val starPulsePhase = FloatArray(maxStars)
    private val starPlanetaryNebula = BooleanArray(maxStars)
    private val starPlanetaryNebulaAxis = FloatArray(maxStars)
    private val starPlanetaryNebulaShape = FloatArray(maxStars)
    private val starPlanetaryNebulaHue = FloatArray(maxStars)
    private val starFlareArmed = BooleanArray(maxStars)
    private val starFlareAge = FloatArray(maxStars)
    private val starFlareDuration = FloatArray(maxStars)
    private val starFlareTriggerZ = FloatArray(maxStars)
    private val starFlareAxis = FloatArray(maxStars)
    private val starNovaArmed = BooleanArray(maxStars)
    private val starNovaAge = FloatArray(maxStars)
    private val starNovaDuration = FloatArray(maxStars)
    private val starNovaTriggerZ = FloatArray(maxStars)
    private val starEclipsingBinary = BooleanArray(maxStars)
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
    private val flybyScreenExitActive = BooleanArray(MAX_FLYBY_SYSTEMS)
    private val flybyScreenExitDirectionX = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyScreenExitDirectionY = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyScreenExitSpeed = FloatArray(MAX_FLYBY_SYSTEMS)
    private val flybyQualityEnabled = BooleanArray(MAX_FLYBY_SYSTEMS)
    private val flybyQualityFade = FloatArray(MAX_FLYBY_SYSTEMS)
    // Children retain the generation they were attached to. Recycling a flyby slot
    // increments this value so a comet can never silently retarget a different star.
    private val flybyGeneration = IntArray(MAX_FLYBY_SYSTEMS)
    private val flybyType = IntArray(MAX_FLYBY_SYSTEMS)
    private val flybySupernovaArmed = BooleanArray(MAX_FLYBY_SYSTEMS)
    private val flybySupernovaTriggerZ = FloatArray(MAX_FLYBY_SYSTEMS)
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
    private val nebulaR = FloatArray(MAX_NEBULAS + 1)
    private val nebulaG = FloatArray(MAX_NEBULAS + 1)
    private val nebulaB = FloatArray(MAX_NEBULAS + 1)
    private val nebulaRot = FloatArray(MAX_NEBULAS)
    private val nebulaFlattening = FloatArray(MAX_NEBULAS)
    private val nebulaDriftX = FloatArray(MAX_NEBULAS)
    private val nebulaDriftY = FloatArray(MAX_NEBULAS)
    private val nebulaSpawnFade = FloatArray(MAX_NEBULAS)
    private val nebulaQualityFade = FloatArray(MAX_NEBULAS)
    private val nebulaUvX = FloatArray(MAX_NEBULAS)
    private val nebulaUvY = FloatArray(MAX_NEBULAS)
    private val nebulaDetail = FloatArray(MAX_NEBULAS)
    private val nebulaSpread = FloatArray(MAX_NEBULAS)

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
    private val blackHoleAccreting = BooleanArray(MAX_BLACK_HOLES)
    private val blackHoleLensActive = BooleanArray(MAX_BLACK_HOLES)
    private val blackHoleProjectedX = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleProjectedY = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleCoreRadius = FloatArray(MAX_BLACK_HOLES)
    private val blackHoleInfluenceRadius = FloatArray(MAX_BLACK_HOLES)
    private var preparedBlackHoleDiskCount = 0
    private var preparedBlackHoleCoreCount = 0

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
    private val cometHostIndex = IntArray(MAX_COMETS)
    private val cometHostGeneration = IntArray(MAX_COMETS)
    private val cometRelativeX = FloatArray(MAX_COMETS)
    private val cometRelativeY = FloatArray(MAX_COMETS)
    private val cometRelativeVx = FloatArray(MAX_COMETS)
    private val cometRelativeVy = FloatArray(MAX_COMETS)

    private val starBuffer = newFloatBuffer(maxStars * 3 * POINT_FLOATS)
    private val planetBuffer = newFloatBuffer(maxStars * MAX_PLANETS_PER_SYSTEM * POINT_FLOATS)
    private val flybyStarBuffer = newFloatBuffer(MAX_FLYBY_SYSTEMS * POINT_FLOATS)
    private val flybyPlanetBuffer = newFloatBuffer(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS * POINT_FLOATS)
    private val flybyOrbitBuffer = newFloatBuffer(MAX_FLYBY_SYSTEMS * MAX_FLYBY_PLANETS * FLYBY_ORBIT_SEGMENTS * 2 * LINE_FLOATS)
    private val supernovaBuffer = newFloatBuffer(6 * QUAD_FLOATS)
    private val pulsarBuffer = newFloatBuffer(MAX_VISIBLE_PULSARS * 6 * PULSAR_FLOATS)
    private val stellarPhenomenaBuffer =
        newFloatBuffer(MAX_VISIBLE_STELLAR_PHENOMENA * 6 * PULSAR_FLOATS)
    private val forcedEclipseBuffer = newFloatBuffer(2 * 6 * PULSAR_FLOATS)
    private val dustBuffer = newFloatBuffer(MAX_DUST * POINT_FLOATS)
    private val lineBuffer = newFloatBuffer(maxStars * 2 * LINE_FLOATS)
    private val nebulaBuffer = newFloatBuffer((MAX_NEBULAS * NEBULA_LOBES + ArmField.CLOUDS) * 6 * NEBULA_FLOATS)
    private val blackHoleCoreBuffer = newFloatBuffer(MAX_BLACK_HOLES * 2 * POINT_FLOATS)
    private val blackHoleDiskBuffer = newFloatBuffer(MAX_BLACK_HOLES * 6 * PULSAR_FLOATS)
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
    private var gpuStars: GpuStarField? = null
    private var volume: VolumeNebula? = null
    val usingEs31 get() = gpuStars != null && volume != null
    private var supernovaProgram = 0
    private var pulsarProgram = 0
    private var stellarPhenomenaProgram = 0
    private var nebulaTexture = 0

    private var backdropPositionHandle = 0
    private var backdropTimeHandle = 0
    private var backdropBrightnessHandle = 0
    private var backdropAspectHandle = 0
    private var backdropGalaxyHandle = 0
    private var backdropDensityHandle = 0
    private var backdropPaletteHandle = 0
    private var backdropRealismHandle = 0

    private var starPositionHandle = 0
    private var starPointSizeHandle = 0
    private var starColorHandle = 0
    private var starWhiteCoreHandle = 0

    private var linePositionHandle = 0
    private var lineColorHandle = 0

    private var nebulaPositionHandle = 0
    private var nebulaUvHandle = 0
    private var nebulaColorHandle = 0
    private var nebulaTextureHandle = 0
    private var nebulaNoiseHandle = 0

    private var supernovaPositionHandle = 0
    private var supernovaUvHandle = 0
    private var supernovaColorHandle = 0
    private var supernovaPhaseHandle = 0
    private var supernovaLifeHandle = 0
    private var supernovaWaveHandle = 0
    private var supernovaSeedHandle = 0
    private var supernovaQualityHandle = 0

    private var pulsarPositionHandle = 0
    private var pulsarUvHandle = 0
    private var pulsarColorHandle = 0
    private var pulsarParamsHandle = 0

    private var stellarPhenomenaPositionHandle = 0
    private var stellarPhenomenaUvHandle = 0
    private var stellarPhenomenaColorHandle = 0
    private var stellarPhenomenaParamsHandle = 0

    private var supernovaActive = false
    private var supernovaCenterX = 0f
    private var supernovaCenterY = 0f
    private var supernovaWorldX = 0f
    private var supernovaWorldY = 0f
    private var supernovaWorldZ = 1f
    private var supernovaTriggerZ = 1f
    private var supernovaFlybySpeed = 1f
    private var supernovaDriftX = 0f
    private var supernovaDriftY = 0f
    private var supernovaScreenExitActive = false
    private var supernovaScreenExitDirectionX = 1f
    private var supernovaScreenExitDirectionY = 0f
    private var supernovaScreenExitSpeed = SUPERNOVA_MIN_SCREEN_EXIT_SPEED
    private var supernovaJustStarted = false
    private var supernovaAge = 0f
    private var supernovaStartRadiusPx = 0f
    private var supernovaMaxRadiusPx = 0f
    private var supernovaR = 1f
    private var supernovaG = 1f
    private var supernovaB = 1f
    private var supernovaAlpha = 1f
    private var supernovaSeed = 0f
    private var supernovaCooldownSeconds = SUPERNOVA_STARTUP_GRACE_SECONDS
    private var pulsarFlybyActive = false
    private var pulsarFlybyForced = false
    private var pulsarFlybyAge = 0f
    private var pulsarFlybyDuration = PULSAR_MIN_DURATION_SECONDS
    private var pulsarFlybyMaxRadiusPx = 10f
    private var pulsarFlybyStartX = 0f
    private var pulsarFlybyStartY = 0f
    private var pulsarFlybyEndX = 0f
    private var pulsarFlybyEndY = 0f
    private var pulsarFlybyCurve = 0f
    private var pulsarFlybyDirectionX = 1f
    private var pulsarFlybyDirectionY = 0f
    private var pulsarFlybySpinAxisAzimuth = 0f
    private var pulsarFlybySpinAxisInclination = 0.8f
    private var pulsarFlybyMagneticObliquity = 0.7f
    private var pulsarFlybySpinPhase = 0f
    private var pulsarFlybySpinRate = 1f
    private var pulsarFlybyLastBeamAngle = 0f
    private var pulsarFlybyR = 0.70f
    private var pulsarFlybyG = 0.88f
    private var pulsarFlybyB = 1f
    private var pulsarFlybyCooldownSeconds = PULSAR_STARTUP_GRACE_SECONDS
    private var pendingPreviewObject: PreviewObject? = null
    private var forcedSupernovaTestRequested = false
    private var forcedPulsarTestRequested = false
    private var forcedSupernovaPrepared = false
    private var forcedPulsarPrepared = false
    private var forcedSupernovaAwaitingPresentation = false
    private var forcedPulsarAwaitingPresentation = false
    private var forcedSupernovaDeadlineNs = 0L
    private var forcedPreviewObjectRequested: PreviewObject? = null
    private var forcedPreviewObjectAwaitingPresentation: PreviewObject? = null
    private var forcedActivePreviewObject: PreviewObject? = null
    private var forcedLocalPreviewObject: PreviewObject? = null
    private var forcedLocalPreviewAgeSeconds = 0f
    private val previewShowcaseTiming = PreviewShowcaseTiming()
    // A labeled forced preview should read as one clear astronomy subject. Normal
    // forward-flight trails remain available outside the showcase, but are hidden
    // while a single preview or Preview All item is on screen.
    private var previewVisualIsolationActive = false

    private fun initStarAndCloudPath() {
        val version = GLES20.glGetString(GLES20.GL_VERSION).orEmpty()
        if (preferEs31 && Regex("""OpenGL ES 3\.[1-9]""").containsMatchIn(version)) {
            val field = GpuStarField(maxStars)
            val clouds = VolumeNebula()
            try {
                field.init()
                clouds.init()
                gpuStars = field
                volume = clouds
                nebulaProgram = clouds.program
                Log.i(TAG, "ES 3.1 compute stars and volumetric nebulae enabled on $version")
                return
            } catch (e: RuntimeException) {
                clouds.release()
                field.release()
                Log.w(TAG, "ES 3.1 setup failed, using compatibility renderer", e)
            }
        }
        nebulaProgram = createProgram(NEBULA_VERTEX_SHADER, NEBULA_FRAGMENT_SHADER)
        Log.i(TAG, "ES 2.0 compatibility renderer on $version")
    }

    fun init() {
        if (initialized) return
        backdropProgram = createProgram(BACKDROP_VERTEX_SHADER, BACKDROP_FRAGMENT_SHADER)
        starProgram = createProgram(STAR_VERTEX_SHADER, STAR_FRAGMENT_SHADER)
        lineProgram = createProgram(LINE_VERTEX_SHADER, LINE_FRAGMENT_SHADER)
        initStarAndCloudPath()
        supernovaProgram = createProgram(SUPERNOVA_VERTEX_SHADER, SUPERNOVA_FRAGMENT_SHADER)
        pulsarProgram = createProgram(PULSAR_VERTEX_SHADER, PULSAR_FRAGMENT_SHADER)
        if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
            stellarPhenomenaProgram = createProgram(PULSAR_VERTEX_SHADER, STELLAR_PHENOMENA_FRAGMENT_SHADER)
        }
        if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
            deepSkyRenderer.init()
        }
        try {
            galaxyLayer.init()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Galaxy shader unavailable on this device", e)
        }
        try {
            resolvedBodyRenderer.init(AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED)
            planetProgramReady = true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Using point planets on this device", e)
            resolvedBodyRenderer.release()
        }

        backdropPositionHandle = GLES20.glGetAttribLocation(backdropProgram, "a_Position")
        backdropTimeHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Phase")
        backdropBrightnessHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Brightness")
        backdropAspectHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Aspect")
        backdropGalaxyHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Galaxy")
        backdropDensityHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Density")
        backdropPaletteHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Palette")
        backdropRealismHandle = GLES20.glGetUniformLocation(backdropProgram, "u_Realism")

        starPositionHandle = GLES20.glGetAttribLocation(starProgram, "a_Position")
        starPointSizeHandle = GLES20.glGetAttribLocation(starProgram, "a_PointSize")
        starColorHandle = GLES20.glGetAttribLocation(starProgram, "a_Color")
        starWhiteCoreHandle = GLES20.glGetUniformLocation(starProgram, "u_WhiteCore")

        linePositionHandle = GLES20.glGetAttribLocation(lineProgram, "a_Position")
        lineColorHandle = GLES20.glGetAttribLocation(lineProgram, "a_Color")

        nebulaPositionHandle = GLES20.glGetAttribLocation(nebulaProgram, "a_Position")
        nebulaUvHandle = GLES20.glGetAttribLocation(nebulaProgram, "a_Uv")
        nebulaColorHandle = GLES20.glGetAttribLocation(nebulaProgram, "a_Color")
        nebulaTextureHandle = GLES20.glGetUniformLocation(nebulaProgram, "u_NoiseTexture")
        nebulaNoiseHandle = GLES20.glGetAttribLocation(nebulaProgram, "a_NoiseUv")
        nebulaTexture = createNoiseTexture()

        supernovaPositionHandle = GLES20.glGetAttribLocation(supernovaProgram, "a_Position")
        supernovaUvHandle = GLES20.glGetAttribLocation(supernovaProgram, "a_Uv")
        supernovaColorHandle = GLES20.glGetAttribLocation(supernovaProgram, "a_Color")
        supernovaPhaseHandle = GLES20.glGetUniformLocation(supernovaProgram, "u_Phase")
        supernovaLifeHandle = GLES20.glGetUniformLocation(supernovaProgram, "u_Life")
        supernovaWaveHandle = GLES20.glGetUniformLocation(supernovaProgram, "u_Wave")
        supernovaSeedHandle = GLES20.glGetUniformLocation(supernovaProgram, "u_Seed")
        supernovaQualityHandle = GLES20.glGetUniformLocation(supernovaProgram, "u_Quality")

        pulsarPositionHandle = GLES20.glGetAttribLocation(pulsarProgram, "a_Position")
        pulsarUvHandle = GLES20.glGetAttribLocation(pulsarProgram, "a_Uv")
        pulsarColorHandle = GLES20.glGetAttribLocation(pulsarProgram, "a_Color")
        pulsarParamsHandle = GLES20.glGetAttribLocation(pulsarProgram, "a_Params")

        if (stellarPhenomenaProgram != 0) {
            stellarPhenomenaPositionHandle = GLES20.glGetAttribLocation(stellarPhenomenaProgram, "a_Position")
            stellarPhenomenaUvHandle = GLES20.glGetAttribLocation(stellarPhenomenaProgram, "a_Uv")
            stellarPhenomenaColorHandle = GLES20.glGetAttribLocation(stellarPhenomenaProgram, "a_Color")
            stellarPhenomenaParamsHandle = GLES20.glGetAttribLocation(stellarPhenomenaProgram, "a_Params")
        }

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_BLEND)

        rendererAgeSeconds = 0f
        initialized = true
        if (width > 1 || height > 1) resetScenePopulation()
    }

    fun resize(newWidth: Int, newHeight: Int) {
        val oldAspect = aspect
        width = max(1, newWidth)
        height = max(1, newHeight)
        aspect = width.toFloat() / height.toFloat()
        GLES20.glViewport(0, 0, width, height)
        deepSkyRenderer.resize(width, height)
        resolvedBodyRenderer.resize(width, height)
        if (initialized && (!populationInitialized || abs(aspect - oldAspect) > 0.01f)) {
            resetScenePopulation()
        }
    }

    fun reloadSettings() {
        val previous = config
        val previousFlybyCount = configuredFlybySystemCount()
        config = StarfieldPrefs.read(context)
        if (!config.brightEvents && previous.brightEvents) {
            if (forcedActivePreviewObject != PreviewObject.SUPERNOVA) clearSupernova()
            if (!pulsarFlybyForced) clearPulsarFlyby(scheduleNext = true)
        }
        if (allowPreviewTestRequests) {
            val prefs = StarfieldPrefs.prefs(context)
            synchronizePreviewRequestLatches(StarfieldPrefs.previewObjectRequested(prefs))
        }
        if (populationInitialized && config.astronomyStyle != previous.astronomyStyle) {
            // Style changes alter population weights, orbital relationships, and which
            // effects are physically modeled. Re-seed immediately instead of waiting for
            // every old Cinematic object to recycle through the near plane.
            resetScenePopulation()
            deepSkyRenderer.resetScene()
            return
        }
        if (populationInitialized) {
            val previousStarCount = previous.starCount.coerceIn(0, maxStars)
            val currentStarCount = config.starCount.coerceIn(0, maxStars)
            starPopulationCeiling = max(starPopulationCeiling, max(previousStarCount, currentStarCount))
            if (currentStarCount > previousStarCount) {
                val targetCount = regions.starTarget(effectiveStarCount())
                for (i in previousStarCount until currentStarCount) {
                    if (i < targetCount && !starQualityEnabled[i]) {
                        resetStar(i, randomDepth = false)
                        starQualityEnabled[i] = true
                        starQualityFade[i] = 0f
                    }
                }
            }
            val currentFlybyCount = configuredFlybySystemCount()
            flybyPopulationCeiling = max(flybyPopulationCeiling, max(previousFlybyCount, currentFlybyCount))
            if (currentFlybyCount > previousFlybyCount) {
                val targetCount = regions.systemTarget(activeFlybySystemCount())
                for (i in previousFlybyCount until currentFlybyCount) {
                    if (i < targetCount && !flybyQualityEnabled[i]) {
                        resetFlybySystem(i, randomDepth = false)
                        flybyQualityEnabled[i] = true
                        flybyQualityFade[i] = 0f
                    }
                }
            }
        }
        if (config.clusterAmount > 0.01f && kotlin.math.abs(config.clusterAmount - previous.clusterAmount) > 0.20f) {
            resetClusters()
        }
        if (config.blackHolesEnabled && (!previous.blackHolesEnabled || config.blackHoleChance > previous.blackHoleChance + 0.15f)) {
            for (i in 0 until MAX_BLACK_HOLES) resetBlackHole(i, randomDepth = true)
            if (forcedActivePreviewObject == PreviewObject.BLACK_HOLE) {
                prepareForcedBlackHolePreview()
            }
        }
        if (config.palette != previous.palette) {
            for (i in 0 until MAX_NEBULAS) resetNebula(i, randomDepth = true)
            for (i in 0 until MAX_COMETS) resetComet(i, randomDepth = true)
            for (i in 0 until MAX_FLYBY_SYSTEMS) resetFlybySystem(i, randomDepth = true)
            if (forcedSupernovaPrepared) prepareForcedSupernovaFlyby()
            if (forcedPulsarPrepared) prepareForcedPulsarFlyby()
            if (forcedActivePreviewObject == PreviewObject.COMET) {
                prepareForcedCometPreview()
            }
        }
        if (config.cometFrequency > 0.001f && previous.cometFrequency <= 0.001f) {
            for (i in 0 until MAX_COMETS) resetComet(i, randomDepth = true)
            if (forcedActivePreviewObject == PreviewObject.COMET) {
                prepareForcedCometPreview()
            }
        }
    }

    private fun filterEnabledPreviewObject(previewObject: PreviewObject?): PreviewObject? =
        if (previewObject != null && AstronomyFeatureGate.isPreviewEnabled(previewObject)) {
            previewObject
        } else {
            null
        }

    private fun synchronizePreviewRequestLatches(requestedPreviewObject: PreviewObject?) {
        val enabledPreviewObject = filterEnabledPreviewObject(requestedPreviewObject)
        pendingPreviewObject = enabledPreviewObject
        if (
            forcedPreviewObjectAwaitingPresentation != null &&
            forcedPreviewObjectAwaitingPresentation != enabledPreviewObject
        ) {
            forcedPreviewObjectAwaitingPresentation = null
        }
        if (enabledPreviewObject != PreviewObject.SUPERNOVA) {
            forcedSupernovaAwaitingPresentation = false
        }
        if (enabledPreviewObject != PreviewObject.PULSAR) {
            forcedPulsarAwaitingPresentation = false
        }
        when (enabledPreviewObject) {
            PreviewObject.SUPERNOVA -> {
                forcedPulsarTestRequested = false
                forcedPreviewObjectRequested = null
                forcedSupernovaTestRequested =
                    !forcedSupernovaPrepared && !forcedSupernovaAwaitingPresentation
            }
            PreviewObject.PULSAR -> {
                forcedSupernovaTestRequested = false
                forcedPreviewObjectRequested = null
                forcedPulsarTestRequested =
                    !forcedPulsarPrepared && !forcedPulsarAwaitingPresentation
            }
            null -> {
                forcedSupernovaTestRequested = false
                forcedPulsarTestRequested = false
                forcedPreviewObjectRequested = null
            }
            else -> {
                forcedSupernovaTestRequested = false
                forcedPulsarTestRequested = false
                forcedPreviewObjectRequested = if (
                    enabledPreviewObject != forcedPreviewObjectAwaitingPresentation
                ) {
                    enabledPreviewObject
                } else {
                    null
                }
            }
        }
    }

    fun setPerformanceScale(scale: Float) {
        targetRuntimeQualityScale = scale.coerceIn(MIN_RUNTIME_QUALITY_SCALE, 1f)
    }

    fun draw(dtSeconds: Float) {
        if (!initialized) init()
        if (!populationInitialized) resetScenePopulation()
        val realDt = dtSeconds.coerceIn(0.001f, 0.05f)
        val qualityBlend = (realDt * 3.0f).coerceIn(0.04f, 0.14f)
        val activeObject = forcedActivePreviewObject ?: forcedLocalPreviewObject
        if (activeObject != null && filterEnabledPreviewObject(activeObject) == null) {
            retireForcedPreviewObject(activeObject)
        }
        if (filterEnabledPreviewObject(forcedPreviewObjectAwaitingPresentation) == null) {
            forcedPreviewObjectAwaitingPresentation = null
        }
        previewShowcaseTiming.update(realDt, pendingPreviewObject)?.let { presentedObject ->
            retireForcedPreviewObject(presentedObject)
        }
        val readyForPreviewTest = width > 1 && height > 1
        val previewTransitionHeld = previewShowcaseTiming.isHolding
        if (readyForPreviewTest && !previewTransitionHeld && forcedSupernovaTestRequested) {
            retireActiveForcedPreview()
            forcedActivePreviewObject = PreviewObject.SUPERNOVA
            prepareForcedSupernovaFlyby()
            forcedSupernovaTestRequested = false
        }
        if (readyForPreviewTest && !previewTransitionHeld && forcedPulsarTestRequested) {
            retireActiveForcedPreview()
            forcedActivePreviewObject = PreviewObject.PULSAR
            prepareForcedPulsarFlyby()
            forcedPulsarTestRequested = false
        }
        if (readyForPreviewTest && !previewTransitionHeld) {
            forcedPreviewObjectRequested?.let { previewObject ->
                retireActiveForcedPreview()
                prepareForcedPreviewObject(previewObject)
                forcedPreviewObjectRequested = null
                forcedPreviewObjectAwaitingPresentation = previewObject
            }
        }
        val dt = if (config.reducedMotion) realDt * 0.32f else realDt
        runtimeQualityScale += (targetRuntimeQualityScale - runtimeQualityScale) * qualityBlend
        rendererAgeSeconds = (rendererAgeSeconds + dt).coerceAtMost(60f)
        // Only spontaneous arrivals follow the local population. Active events
        // and explicit previews keep their original clocks.
        val eventTime = dt * (0.08f + 0.92f * regions.activity)
        supernovaCooldownSeconds = (supernovaCooldownSeconds - eventTime).coerceAtLeast(0f)
        pulsarFlybyCooldownSeconds = (pulsarFlybyCooldownSeconds - eventTime).coerceAtLeast(0f)
        stellarFlareCooldownSeconds = (stellarFlareCooldownSeconds - dt).coerceAtLeast(0f)
        classicalNovaCooldownSeconds = (classicalNovaCooldownSeconds - dt).coerceAtLeast(0f)
        if (forcedLocalPreviewObject != null) {
            forcedLocalPreviewAgeSeconds += dt
            if (forcedLocalPreviewAgeSeconds >= 18f) {
                retireActiveForcedPreview()
            }
        }
        previewVisualIsolationActive = AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED &&
            allowPreviewTestRequests && (
            pendingPreviewObject != null ||
                forcedActivePreviewObject != null ||
                forcedPreviewObjectAwaitingPresentation != null ||
                forcedSupernovaAwaitingPresentation ||
                forcedPulsarAwaitingPresentation ||
                previewShowcaseTiming.isHolding
            )
        deepSkyRenderer.setNaturalForegroundSuppressed(previewVisualIsolationActive)

        val brightness = config.backgroundBrightness
        val clear = backgroundClearColor()
        GLES20.glClearColor(clear[0] * brightness, clear[1] * brightness, clear[2] * brightness, 1f)
        GLES20.glEnable(GLES20.GL_BLEND)
        resolvedBodyRenderer.beginFrame()
        val physicallyModeledComets = config.astronomyStyle != AstronomyStyle.CINEMATIC ||
            forcedLocalPreviewObject == PreviewObject.COMET

        clock.advance(dt)
        galaxyLayer.advance(dt, config, regions, effectiveStarCount())
        val weight = backgroundQuality.advance(runtimeQualityScale, config.economicalClouds, realDt)
        // Only a transition needs two passes. Both sample the same moving sky,
        // including the 12- and 7-sample volume paths. Never blend an old frame.
        val native = brightness == 0f || weight < 1f
        if (native) drawSky(dt, half = false)
        if (brightness > 0f && weight > 0f && background.begin(width, height)) {
            drawSky(dt, half = true, reuseClouds = native)
            background.composite(width, height, backdropBuffer, weight)
        } else if (!native) {
            // A device that cannot allocate the target still needs a complete frame.
            drawSky(dt, half = false)
        }
        // Populate the lens field before any star projection. The luminous disk and
        // opaque shadow are composited later, after every lensed star/body pass.
        prepareBlackHoles(dt)
        drawDust(dt)
        if (!physicallyModeledComets) drawComets(dt)
        drawStarsAndPlanets(dt)
        // Extinction follows the ordinary/far field so charcoal dust lanes genuinely
        // absorb and slightly redden those sources, while close flybys remain in front.
        deepSkyRenderer.drawExtinction(config)
        drawFlybySystems(dt)
        // Physical comets update after their host. If the host recycled this frame,
        // the generation mismatch retires the comet before it can snap elsewhere.
        if (physicallyModeledComets) drawComets(dt)
        // Extended bodies are intentionally composited after the star field so their
        // opaque night sides, rings, and silhouettes can cover background sources.
        resolvedBodyRenderer.draw()
        updateAndDrawPulsarFlyby(dt)
        updateAndDrawSupernova(dt)
        // Every lensed stellar source, including additive pulsars and supernovae, is
        // now behind the final event-horizon composite. Only genuinely foreground
        // asteroid/rogue encounters may legitimately cover the shadow.
        compositeBlackHoles()
        if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) deepSkyRenderer.drawForeground(clock.legacyTime, config, runtimeQualityScale)
    }

    /** Called only after the caller knows the previous frame reached the preview surface. */
    fun onFramePresented(): PreviewPresentation? {
        if (!allowPreviewTestRequests || pendingPreviewObject == null) return null
        val prefs = StarfieldPrefs.prefs(context)
        if (forcedSupernovaAwaitingPresentation) {
            val presentation = acknowledgePresentedPreview(prefs, PreviewObject.SUPERNOVA)
            if (presentation != null) {
                forcedSupernovaAwaitingPresentation = false
                return presentation
            }
            if (StarfieldPrefs.previewObjectRequested(prefs) != PreviewObject.SUPERNOVA) {
                forcedSupernovaAwaitingPresentation = false
            }
        }
        if (forcedPulsarAwaitingPresentation) {
            val presentation = acknowledgePresentedPreview(prefs, PreviewObject.PULSAR)
            if (presentation != null) {
                forcedPulsarAwaitingPresentation = false
                return presentation
            }
            if (StarfieldPrefs.previewObjectRequested(prefs) != PreviewObject.PULSAR) {
                forcedPulsarAwaitingPresentation = false
            }
        }
        val previewObject = forcedPreviewObjectAwaitingPresentation
        if (previewObject != null) {
            val presentation = acknowledgePresentedPreview(prefs, previewObject)
            if (presentation != null) {
                forcedPreviewObjectAwaitingPresentation = null
                return presentation
            }
            if (StarfieldPrefs.previewObjectRequested(prefs) != previewObject) {
                forcedPreviewObjectAwaitingPresentation = null
            }
        }
        return null
    }

    private fun acknowledgePresentedPreview(
        prefs: SharedPreferences,
        previewObject: PreviewObject
    ): PreviewPresentation? {
        val session = if (AstronomyFeatureGate.PREVIEW_ALL_ENABLED) {
            StarfieldPrefs.previewAllSessionState(prefs)
        } else {
            null
        }
        if (session != null) {
            if (session.currentObject != previewObject) return null
            val nextObject = PreviewObject.previewOrder.getOrNull(session.currentIndex + 1)
            if (!StarfieldPrefs.armNextPreviewAll(prefs, previewObject)) return null
            previewShowcaseTiming.begin(previewObject, nextObject)
            synchronizePreviewRequestLatches(nextObject)
            return PreviewPresentation(
                previewObject = previewObject,
                sequencePosition = session.currentIndex + 1,
                sequenceTotal = session.totalObjects
            )
        }
        if (!StarfieldPrefs.consumePreviewObject(prefs, previewObject)) return null
        // The main-thread preference listener may run after the next draw.
        synchronizePreviewRequestLatches(null)
        return PreviewPresentation(previewObject = previewObject)
    }

    fun release() {
        if (backdropProgram != 0) GLES20.glDeleteProgram(backdropProgram)
        if (starProgram != 0) GLES20.glDeleteProgram(starProgram)
        if (lineProgram != 0) GLES20.glDeleteProgram(lineProgram)
        gpuStars?.release()
        gpuStars = null
        if (volume != null) volume?.release() else if (nebulaProgram != 0) GLES20.glDeleteProgram(nebulaProgram)
        volume = null
        if (supernovaProgram != 0) GLES20.glDeleteProgram(supernovaProgram)
        if (pulsarProgram != 0) GLES20.glDeleteProgram(pulsarProgram)
        if (stellarPhenomenaProgram != 0) GLES20.glDeleteProgram(stellarPhenomenaProgram)
        galaxyLayer.release()
        background.release()
        planetProgramReady = false
        deepSkyRenderer.release()
        resolvedBodyRenderer.release()
        if (nebulaTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(nebulaTexture), 0)
        backdropProgram = 0
        starProgram = 0
        lineProgram = 0
        nebulaProgram = 0
        supernovaProgram = 0
        pulsarProgram = 0
        stellarPhenomenaProgram = 0
        nebulaTexture = 0
        clearSupernova()
        clearPulsarFlyby(scheduleNext = false)
        initialized = false
        populationInitialized = false
    }

    fun snapshotStats(): RendererStats {
        return RendererStats(
            configuredStars = config.starCount.coerceIn(0, maxStars),
            renderedStars = statsRenderedStars + galaxyLayer.pointCount + galaxyLayer.gpuCount,
            configuredFlybySystems = configuredFlybySystemCount(),
            renderedFlybySystems = statsRenderedFlybySystems,
            qualityScale = runtimeQualityScale,
            visibleStars = statsVisibleStars + galaxyLayer.pointCount,
            gpuStars = gpuStars?.count ?: 0,
            visiblePlanets = statsVisiblePlanets,
            visibleFlybySystems = statsVisibleFlybySystems,
            visibleFlybyPlanets = statsVisibleFlybyPlanets,
            visibleDust = statsVisibleDust,
            visibleNebulas = statsVisibleNebulas,
            visibleComets = statsVisibleComets,
            activeBlackHoles = statsActiveBlackHoles,
            activeBlackHoleLenses = statsActiveBlackHoleLenses,
            activeSupernovas = statsActiveSupernovas,
            totalSupernovas = totalSupernovas,
            visiblePulsars = statsVisiblePulsars,
            visiblePlanetaryNebulas = statsVisiblePlanetaryNebulas,
            activeStellarFlares = statsActiveStellarFlares,
            activeNovae = statsActiveNovae,
            visibleEclipsingBinaries = statsVisibleEclipsingBinaries,
            visibleDeepSkyObjects = galaxyLayer.visible + deepSkyRenderer.stats.visibleObjects,
            visibleGalaxies = galaxyLayer.visible + deepSkyRenderer.stats.visibleGalaxies,
            visibleOpenClusters = deepSkyRenderer.stats.visibleOpenClusters,
            visibleGlobularClusters = deepSkyRenderer.stats.visibleGlobularClusters,
            visibleSupernovaRemnants = deepSkyRenderer.stats.visibleSupernovaRemnants,
            visibleProtostars = deepSkyRenderer.stats.visibleProtostars,
            visibleBowShocks = deepSkyRenderer.stats.visibleBowShocks,
            visibleWolfRayetSystems = deepSkyRenderer.stats.visibleWolfRayetSystems,
            visibleGalaxyLenses = deepSkyRenderer.stats.visibleGalaxyLenses,
            visibleAsteroids = deepSkyRenderer.stats.visibleAsteroids,
            visibleRoguePlanets = deepSkyRenderer.stats.visibleRoguePlanets,
            dustExtinctionActive = deepSkyRenderer.stats.dustExtinctionActive,
            resolvedPlanets = resolvedBodyRenderer.stats.queuedPlanets,
            resolvedComets = resolvedBodyRenderer.stats.queuedComets,
            droppedResolvedBodies = resolvedBodyRenderer.stats.droppedPlanets +
                resolvedBodyRenderer.stats.droppedComets
        )
    }

    private fun drawSky(dt: Float, half: Boolean, reuseClouds: Boolean = false) {
        if (!half) GLES20.glViewport(0, 0, width, height)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (config.backgroundBrightness > 0f) drawBackdrop(clock.backdropPhase)
        galaxyLayer.draw(config, width, height, nebulaTexture, half, regions)
        if (galaxyLayer.pointCount > 0) drawPointBuffer(galaxyLayer.points, galaxyLayer.pointCount)
        if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
            deepSkyRenderer.drawBackground(clock.legacyTime, config, runtimeQualityScale)
        }
        if (!reuseClouds) prepareNebulas(dt)
        drawNebulas(half)
        galaxyLayer.drawInterior(config, width, height, nebulaTexture)
    }

    private fun drawBackdrop(phase: Float) {
        if (backdropProgram == 0) return
        GLES20.glUseProgram(backdropProgram)
        GLES20.glUniform1f(backdropTimeHandle, phase)
        GLES20.glUniform1f(backdropBrightnessHandle, config.backgroundBrightness)
        GLES20.glUniform1f(backdropAspectHandle, aspect)
        GLES20.glUniform1f(backdropGalaxyHandle, config.galacticPlaneStrength * (1f - regions.armStrength))
        GLES20.glUniform1f(backdropDensityHandle, (config.starCount.toFloat() / maxStars.toFloat()) * regions.density)
        GLES20.glUniform1f(backdropPaletteHandle, config.palette.toFloat())
        GLES20.glUniform1f(
            backdropRealismHandle,
            when (config.astronomyStyle) {
                AstronomyStyle.CINEMATIC -> 0f
                AstronomyStyle.BALANCED -> 0.85f
                AstronomyStyle.STRICT -> 1f
            }
        )

        backdropBuffer.position(0)
        GLES20.glVertexAttribPointer(backdropPositionHandle, 2, GLES20.GL_FLOAT, false, 2 * FLOAT_SIZE_BYTES, backdropBuffer)
        GLES20.glEnableVertexAttribArray(backdropPositionHandle)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(backdropPositionHandle)
        backdropBuffer.position(0)
    }

    private fun drawFlybySystems(dt: Float) {
        val qualityCount = activeFlybySystemCount()
        val targetCount = regions.systemTarget(qualityCount)
        val configuredCount = configuredFlybySystemCount()
        val forcedCometHostActive = forcedLocalPreviewObject == PreviewObject.COMET
        val loopCount = max(
            max(configuredCount, flybyPopulationCeiling),
            if (forcedCometHostActive) 1 else 0
        ).coerceAtMost(MAX_FLYBY_SYSTEMS)
        statsVisibleFlybySystems = 0
        statsVisibleFlybyPlanets = 0
        statsRenderedFlybySystems = 0
        if (loopCount <= 0) return

        flybyStarBuffer.clear()
        flybyPlanetBuffer.clear()
        flybyOrbitBuffer.clear()
        var starVertexCount = 0
        var planetVertexCount = 0
        var orbitVertexCount = 0
        val pxToNdcX = 2f / width.toFloat()
        val pxToNdcY = 2f / height.toFloat()
        val starTemperature = config.starTemperature.coerceIn(-1f, 1f)

        for (i in 0 until loopCount) {
            val forcedCometHost = forcedCometHostActive && i == 0
            if (!flybyQualityEnabled[i]) {
                if (!forcedCometHost && i >= targetCount) continue
                if (!forcedCometHost) resetFlybySystem(i, randomDepth = false)
                flybyQualityEnabled[i] = true
                flybyQualityFade[i] = if (forcedCometHost) 1f else 0f
            }
            flybyQualityFade[i] = if (forcedCometHost) {
                1f
            } else if (i < qualityCount) {
                (flybyQualityFade[i] + dt * QUALITY_FADE_IN_PER_SECOND).coerceAtMost(1f)
            } else {
                (flybyQualityFade[i] - dt * QUALITY_FADE_OUT_PER_SECOND).coerceAtLeast(0f)
            }
            if (flybyQualityFade[i] <= 0f) {
                flybyQualityEnabled[i] = false
                flybyScreenExitActive[i] = false
                continue
            }
            val qualityAlpha = flybyQualityFade[i]
            statsRenderedFlybySystems++
            val previousProjectedX = projectX(flybyX[i], max(flybyZ[i], FLYBY_NEAR_EXIT_Z))
            val previousProjectedY = projectY(flybyY[i], max(flybyZ[i], FLYBY_NEAR_EXIT_Z))
            var rawX: Float
            var rawY: Float
            if (flybyScreenExitActive[i]) {
                flybyZ[i] = FLYBY_NEAR_EXIT_Z
                rawX = previousProjectedX + flybyScreenExitDirectionX[i] * flybyScreenExitSpeed[i] * dt
                rawY = previousProjectedY + flybyScreenExitDirectionY[i] * flybyScreenExitSpeed[i] * dt
                flybyX[i] = rawX * flybyZ[i] * aspect * FIELD_OF_VIEW
                flybyY[i] = rawY * flybyZ[i] * FIELD_OF_VIEW
            } else {
                flybyZ[i] -= config.flightSpeed * flybySpeed[i] * dt * 0.74f
                val lateralMotionScale = when (config.astronomyStyle) {
                    AstronomyStyle.CINEMATIC -> 1f
                    AstronomyStyle.BALANCED -> 0.28f
                    AstronomyStyle.STRICT -> 0.08f
                }
                flybyX[i] += flybyDriftX[i] * config.flightSpeed * dt * 0.20f * lateralMotionScale
                flybyY[i] += flybyDriftY[i] * config.flightSpeed * dt * 0.20f * lateralMotionScale
                if (flybyZ[i] <= FLYBY_NEAR_EXIT_Z) {
                    flybyZ[i] = FLYBY_NEAR_EXIT_Z
                }
                rawX = projectX(flybyX[i], flybyZ[i])
                rawY = projectY(flybyY[i], flybyZ[i])
                if (flybyZ[i] <= FLYBY_NEAR_EXIT_Z) {
                    var motionX = rawX - previousProjectedX
                    var motionY = rawY - previousProjectedY
                    var motionLength = sqrt(motionX * motionX + motionY * motionY)
                    val observedSpeed = motionLength / dt
                    if (motionLength <= EXIT_MOTION_EPSILON) {
                        motionX = rawX
                        motionY = rawY
                        motionLength = sqrt(motionX * motionX + motionY * motionY)
                    }
                    if (motionLength <= EXIT_MOTION_EPSILON) {
                        motionX = flybyDriftX[i] / max(0.01f, aspect)
                        motionY = flybyDriftY[i]
                        motionLength = sqrt(motionX * motionX + motionY * motionY)
                    }
                    if (motionLength <= EXIT_MOTION_EPSILON) {
                        motionX = 1f
                        motionY = 0f
                        motionLength = 1f
                    }
                    flybyScreenExitDirectionX[i] = motionX / motionLength
                    flybyScreenExitDirectionY[i] = motionY / motionLength
                    flybyScreenExitSpeed[i] = observedSpeed.coerceIn(FLYBY_MIN_SCREEN_EXIT_SPEED, FLYBY_MAX_SCREEN_EXIT_SPEED)
                    flybyScreenExitActive[i] = true
                }
            }
            val projectionZ = flybyZ[i]

            flybySpawnFade[i] = (flybySpawnFade[i] + dt * 0.62f).coerceAtMost(1f)
            val spawnFade = smooth01(flybySpawnFade[i]) * qualityAlpha
            val approach = smooth01(((1.95f - projectionZ) / 1.70f).coerceIn(0f, 1f))
            val close = smooth01(((0.66f - projectionZ) / 0.58f).coerceIn(0f, 1f))
            // Once a flyby reaches the near plane, its established screen-space motion
            // carries it through the vanishing point and beyond an edge. Depth alone must
            // never fade an otherwise visible system out in the middle of the display.
            val passFade = 1f
            val scale = 1.0f / sqrt(projectionZ + 0.15f)
            val glowMultiplier = if (config.glowEnabled) 1.16f else 0.92f
            val pointSize = (flybyBaseSize[i] * (2.2f + scale * 8.2f) * glowMultiplier).coerceIn(0.85f, 52.0f)
            val orbitCullPx = pointSize * (1.28f + (MAX_FLYBY_PLANETS - 1) * 0.48f) * (0.95f + close * 0.80f)
            val xCullMargin = 0.60f + orbitCullPx * pxToNdcX
            val yCullMargin = 0.60f + orbitCullPx * pxToNdcY
            if (rawX < -1.22f - xCullMargin || rawX > 1.22f + xCullMargin || rawY < -1.22f - yCullMargin || rawY > 1.22f + yCullMargin) {
                recycleOrRetireFlybySystem(i, targetCount)
                continue
            }

            if (
                (config.brightEvents || (i == 0 && forcedSupernovaPrepared)) &&
                !pulsarFlybyActive &&
                flybySupernovaArmed[i] &&
                !supernovaActive &&
                supernovaCooldownSeconds <= 0f &&
                !flybyScreenExitActive[i] &&
                (
                    projectionZ <= flybySupernovaTriggerZ[i] ||
                        (i == 0 && forcedSupernovaPrepared && System.nanoTime() >= forcedSupernovaDeadlineNs)
                ) &&
                abs(rawX) < 0.82f &&
                abs(rawY) < 0.82f &&
                spawnFade > 0.72f &&
                qualityAlpha > 0.72f
            ) {
                val lensedCurrent = applyBlackHoleLensing(rawX, rawY, 1f)
                val lensedCurrentX = lensedCurrent[0]
                val lensedCurrentY = lensedCurrent[1]
                startSupernova(
                    i,
                    lensedCurrentX,
                    lensedCurrentY,
                    pointSize,
                    qualityAlpha,
                    starTemperature
                )
                recycleOrRetireFlybySystem(i, targetCount)
                continue
            }
            if (qualityAlpha > 0.004f) statsVisibleFlybySystems++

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
                val angle = clock.angle(flybyPlanetPhase[index], flybyPlanetSpeed[index])
                val planetX = projectedX + cos(angle) * orbitPx * pxToNdcX
                val planetY = projectedY + sin(angle) * orbitTilt * orbitPx * pxToNdcY
                val planetSize = (pointSize * flybyPlanetSize[index] * (0.46f + planetVisibility * 0.54f)).coerceIn(0.50f, max(0.78f, pointSize * 0.25f))
                var planetAlpha = (planetVisibility * planetVisibility * planetBrightness * flybyLuminosity[i] * 0.74f * passFade * qualityAlpha)
                    .coerceIn(0f, 0.92f)
                val litR = (flybyPlanetR[index] * 0.80f + flybyR[i] * 0.20f).coerceIn(0f, 1f)
                val litG = (flybyPlanetG[index] * 0.80f + flybyG[i] * 0.20f).coerceIn(0f, 1f)
                val litB = (flybyPlanetB[index] * 0.80f + flybyB[i] * 0.20f).coerceIn(0f, 1f)
                val lensedPlanet = applyBlackHoleLensing(planetX, planetY, planetAlpha)
                val finalPlanetX = lensedPlanet[0]
                val finalPlanetY = lensedPlanet[1]
                planetAlpha = lensedPlanet[2] * visualVignette(finalPlanetX, finalPlanetY)
                if (finalPlanetX > -1.22f && finalPlanetX < 1.22f && finalPlanetY > -1.22f && finalPlanetY < 1.22f && planetSize < pointSize) {
                    val bodyType = resolvedPlanetType(p, pCount)
                    val bodySeed = stableBodySeed(i, p, 17)
                    val threshold = minimumResolvedRadiusPx()
                    val detail = resolvedPlanetDetail()
                    val blend = if (detail == ResolvedBodyRenderer.Detail.OFF) 0f else
                        smooth01((planetSize * 0.5f - threshold) / 1.2f)
                    val queuedResolved = blend > 0f && resolvedBodyRenderer.queuePlanet(
                        centerX = finalPlanetX,
                        centerY = finalPlanetY,
                        radiusPx = planetSize * 0.5f,
                        red = litR,
                        green = litG,
                        blue = litB,
                        alpha = planetAlpha,
                        lightDirectionX = projectedX - finalPlanetX,
                        lightDirectionY = projectedY - finalPlanetY,
                        type = bodyType,
                        hasRings = planetHasRings(bodyType, bodySeed),
                        ringTiltRadians = stableBodySeed(i, p, 29) * (Math.PI * 2.0).toFloat(),
                        seed = bodySeed,
                        detail = detail,
                        minimumResolvedRadiusPx = threshold,
                        coverageAlpha = blend * (spawnFade * visualVignette(finalPlanetX, finalPlanetY))
                            .coerceIn(0f, 1f),
                        surfaceBrightness = planetAlpha
                    )
                    if (!queuedResolved || blend < 1f) {
                        val pointAlpha = if (queuedResolved) planetAlpha * (1f - blend) else planetAlpha
                        putPoint(flybyPlanetBuffer, finalPlanetX, finalPlanetY, planetSize, litR, litG, litB, pointAlpha)
                        planetVertexCount++
                    }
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

        while (flybyPopulationCeiling > configuredCount && !flybyQualityEnabled[flybyPopulationCeiling - 1]) {
            flybyPopulationCeiling--
        }

        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        if (orbitVertexCount > 0) {
            flybyOrbitBuffer.flip()
            drawLineBuffer(flybyOrbitBuffer, orbitVertexCount)
        }
        if (starVertexCount > 0) {
            flybyStarBuffer.flip()
            drawPointBuffer(flybyStarBuffer, starVertexCount, realisticStarCoreWhitening())
        }
        if (planetVertexCount > 0) {
            flybyPlanetBuffer.flip()
            drawPointBuffer(flybyPlanetBuffer, planetVertexCount)
        }
    }

    private fun startSupernova(
        flybyIndex: Int,
        x: Float,
        y: Float,
        sourcePointSize: Float,
        qualityAlpha: Float,
        starTemperature: Float
    ) {
        val forcedTest = flybyIndex == 0 && forcedSupernovaPrepared
        supernovaActive = true
        supernovaCenterX = x
        supernovaCenterY = y
        supernovaWorldX = flybyX[flybyIndex]
        supernovaWorldY = flybyY[flybyIndex]
        supernovaWorldZ = flybyZ[flybyIndex]
        supernovaTriggerZ = flybyZ[flybyIndex]
        supernovaFlybySpeed = flybySpeed[flybyIndex]
        supernovaDriftX = flybyDriftX[flybyIndex]
        supernovaDriftY = flybyDriftY[flybyIndex]
        supernovaScreenExitActive = flybyScreenExitActive[flybyIndex]
        supernovaScreenExitDirectionX = flybyScreenExitDirectionX[flybyIndex]
        supernovaScreenExitDirectionY = flybyScreenExitDirectionY[flybyIndex]
        supernovaScreenExitSpeed = flybyScreenExitSpeed[flybyIndex]
        supernovaJustStarted = true
        supernovaAge = 0f

        val minDimension = min(width, height).toFloat().coerceAtLeast(1f)
        val energyScale = when (flybyType[flybyIndex]) {
            TYPE_BLUE_GIANT -> 1.12f
            TYPE_RED_GIANT -> 1.05f
            TYPE_BLUE_WHITE -> 0.92f
            else -> 1f
        }
        val radiusLimit = max(72f, minDimension * 0.220f)
        supernovaStartRadiusPx = (sourcePointSize * 0.58f).coerceIn(6f, radiusLimit * 0.15f)
        val desiredRadius = max(sourcePointSize * 6.0f, minDimension * 0.160f) * energyScale
        supernovaMaxRadiusPx = max(desiredRadius, supernovaStartRadiusPx * 2.2f)
            .coerceIn(minDimension * 0.170f, radiusLimit)
        supernovaR = adjustedStarR(flybyR[flybyIndex], starTemperature)
        supernovaG = adjustedStarG(flybyG[flybyIndex], starTemperature)
        supernovaB = adjustedStarB(flybyB[flybyIndex], starTemperature)
        supernovaAlpha = ((0.76f + flybyLuminosity[flybyIndex] * 0.18f) * qualityAlpha).coerceIn(0.62f, 1.08f)
        supernovaSeed = random.nextFloat()
        supernovaCooldownSeconds = randomRange(SUPERNOVA_MIN_COOLDOWN_SECONDS, SUPERNOVA_MAX_COOLDOWN_SECONDS)
        pulsarFlybyCooldownSeconds = max(pulsarFlybyCooldownSeconds, MIN_EVENT_SPACING_SECONDS)
        flybySupernovaArmed[flybyIndex] = false
        if (flybyIndex == 0 && forcedSupernovaPrepared) {
            forcedSupernovaPrepared = false
            forcedSupernovaAwaitingPresentation = true
        }
        totalSupernovas++
        Log.i(
            TAG,
            "rare_event supernova start forced=$forcedTest progenitorType=${flybyType[flybyIndex]} " +
                "screen=($x,$y) depth=${supernovaWorldZ}"
        )
    }

    private fun updateAndDrawSupernova(dt: Float) {
        statsActiveSupernovas = 0
        if (!supernovaActive || supernovaProgram == 0) return

        // One event-local clock makes every visible part of the supernova run at
        // exactly the requested speed while preserving the motion/radius ratio.
        val eventMotionDt = dt * SUPERNOVA_TIME_SCALE
        supernovaAge += eventMotionDt
        if (supernovaAge >= SUPERNOVA_SAFETY_TIMEOUT_SECONDS) {
            clearSupernova()
            return
        }

        if (supernovaJustStarted) {
            // drawFlybySystems already advanced the progenitor on the trigger frame.
            supernovaJustStarted = false
        } else {
            val previousProjectedX = projectX(supernovaWorldX, max(supernovaWorldZ, FLYBY_NEAR_EXIT_Z))
            val previousProjectedY = projectY(supernovaWorldY, max(supernovaWorldZ, FLYBY_NEAR_EXIT_Z))
            var rawX: Float
            var rawY: Float
            if (supernovaScreenExitActive) {
                supernovaWorldZ = FLYBY_NEAR_EXIT_Z
                // The blast keeps expanding after the near plane. Make the
                // inherited exit motion outrun that growing edge so the whole
                // volume can genuinely pass behind the viewer instead of
                // lingering until the lifetime failsafe.
                supernovaScreenExitSpeed = max(
                    supernovaScreenExitSpeed,
                    SUPERNOVA_MIN_SCREEN_EXIT_SPEED
                ).coerceAtMost(SUPERNOVA_MAX_SCREEN_EXIT_SPEED)
                rawX = previousProjectedX +
                    supernovaScreenExitDirectionX * supernovaScreenExitSpeed * eventMotionDt
                rawY = previousProjectedY +
                    supernovaScreenExitDirectionY * supernovaScreenExitSpeed * eventMotionDt
                supernovaWorldX = rawX * supernovaWorldZ * aspect * FIELD_OF_VIEW
                supernovaWorldY = rawY * supernovaWorldZ * FIELD_OF_VIEW
            } else {
                supernovaWorldZ -= config.flightSpeed * supernovaFlybySpeed * eventMotionDt * 0.74f *
                    SUPERNOVA_POST_EXPLOSION_FLIGHT_MULTIPLIER
                supernovaWorldX += supernovaDriftX * config.flightSpeed * eventMotionDt * 0.20f
                supernovaWorldY += supernovaDriftY * config.flightSpeed * eventMotionDt * 0.20f
                if (supernovaWorldZ <= FLYBY_NEAR_EXIT_Z) supernovaWorldZ = FLYBY_NEAR_EXIT_Z
                rawX = projectX(supernovaWorldX, supernovaWorldZ)
                rawY = projectY(supernovaWorldY, supernovaWorldZ)
                if (supernovaWorldZ <= FLYBY_NEAR_EXIT_Z) {
                    var motionX = rawX - previousProjectedX
                    var motionY = rawY - previousProjectedY
                    var motionLength = sqrt(motionX * motionX + motionY * motionY)
                    val observedSpeed = motionLength / max(0.001f, eventMotionDt)
                    if (motionLength <= EXIT_MOTION_EPSILON) {
                        motionX = rawX
                        motionY = rawY
                        motionLength = sqrt(motionX * motionX + motionY * motionY)
                    }
                    if (motionLength <= EXIT_MOTION_EPSILON) {
                        motionX = supernovaDriftX / max(0.01f, aspect)
                        motionY = supernovaDriftY
                        motionLength = sqrt(motionX * motionX + motionY * motionY)
                    }
                    if (motionLength <= EXIT_MOTION_EPSILON) {
                        motionX = 1f
                        motionY = 0f
                        motionLength = 1f
                    }
                    supernovaScreenExitDirectionX = motionX / motionLength
                    supernovaScreenExitDirectionY = motionY / motionLength
                    supernovaScreenExitSpeed = observedSpeed.coerceIn(
                        SUPERNOVA_MIN_SCREEN_EXIT_SPEED,
                        SUPERNOVA_MAX_SCREEN_EXIT_SPEED
                    )
                    supernovaScreenExitActive = true
                }
            }
            val lensedCenter = applyBlackHoleLensing(rawX, rawY, 1f)
            supernovaCenterX = lensedCenter[0]
            supernovaCenterY = lensedCenter[1]
        }

        val lifePhase = (supernovaAge / SUPERNOVA_DURATION_SECONDS).coerceIn(0f, 1f)
        val blastPhase = (supernovaAge / SUPERNOVA_EXPANSION_SECONDS).coerceIn(0f, 1f)
        val wavePhase = (supernovaAge / SUPERNOVA_WAVE_MATURITY_SECONDS).coerceIn(0f, 1f)
        val easeOut = 1f - (1f - blastPhase) * (1f - blastPhase)
        // Blend the opening ease into a non-zero terminal velocity, then carry
        // exactly that velocity forward. The edge never pauses or settles.
        val openingExpansion =
            easeOut * (1f - SUPERNOVA_SUSTAINED_GROWTH_FRACTION) +
                blastPhase * SUPERNOVA_SUSTAINED_GROWTH_FRACTION
        val radiusRangePx = supernovaMaxRadiusPx - supernovaStartRadiusPx
        val continuedExpansionSeconds = max(
            0f,
            supernovaAge - SUPERNOVA_EXPANSION_SECONDS
        )
        val sustainedExpansionPx = continuedExpansionSeconds * radiusRangePx /
            SUPERNOVA_EXPANSION_SECONDS * SUPERNOVA_SUSTAINED_GROWTH_FRACTION
        val perspectiveScale = sqrt(
            (supernovaTriggerZ + 0.15f) / (supernovaWorldZ + 0.15f)
        ).coerceIn(1f, 1.45f)
        val radiusPx = ((supernovaStartRadiusPx + radiusRangePx * openingExpansion +
            sustainedExpansionPx) * perspectiveScale)
            .coerceAtLeast(supernovaStartRadiusPx)
        // Do not vignette by the center point: the near side of a large blast
        // should remain luminous while the center itself is already offscreen.
        val alpha = supernovaAlpha
        val radiusX = radiusPx * 2f / width.toFloat()
        val radiusY = radiusPx * 2f / height.toFloat()
        if (
            supernovaCenterX < -1.18f - radiusX || supernovaCenterX > 1.18f + radiusX ||
            supernovaCenterY < -1.18f - radiusY || supernovaCenterY > 1.18f + radiusY
        ) {
            clearSupernova()
            return
        }

        supernovaBuffer.clear()
        putSupernovaQuad(
            supernovaBuffer,
            supernovaCenterX,
            supernovaCenterY,
            radiusPx,
            supernovaR,
            supernovaG,
            supernovaB,
            alpha
        )
        supernovaBuffer.flip()

        GLES20.glUseProgram(supernovaProgram)
        GLES20.glUniform1f(supernovaPhaseHandle, blastPhase)
        GLES20.glUniform1f(supernovaLifeHandle, lifePhase)
        GLES20.glUniform1f(supernovaWaveHandle, wavePhase)
        GLES20.glUniform1f(supernovaSeedHandle, supernovaSeed)
        GLES20.glUniform1f(supernovaQualityHandle, runtimeQualityScale)
        val stride = QUAD_FLOATS * FLOAT_SIZE_BYTES
        supernovaBuffer.position(0)
        GLES20.glVertexAttribPointer(supernovaPositionHandle, 2, GLES20.GL_FLOAT, false, stride, supernovaBuffer)
        GLES20.glEnableVertexAttribArray(supernovaPositionHandle)
        supernovaBuffer.position(2)
        GLES20.glVertexAttribPointer(supernovaUvHandle, 2, GLES20.GL_FLOAT, false, stride, supernovaBuffer)
        GLES20.glEnableVertexAttribArray(supernovaUvHandle)
        supernovaBuffer.position(4)
        GLES20.glVertexAttribPointer(supernovaColorHandle, 4, GLES20.GL_FLOAT, false, stride, supernovaBuffer)
        GLES20.glEnableVertexAttribArray(supernovaColorHandle)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        GLES20.glDisableVertexAttribArray(supernovaPositionHandle)
        GLES20.glDisableVertexAttribArray(supernovaUvHandle)
        GLES20.glDisableVertexAttribArray(supernovaColorHandle)
        supernovaBuffer.position(0)
        statsActiveSupernovas = 1
    }

    private fun clearSupernova() {
        supernovaActive = false
        supernovaJustStarted = false
        supernovaScreenExitActive = false
        supernovaAge = 0f
        statsActiveSupernovas = 0
    }

    private fun startPulsarFlyby(forced: Boolean) {
        val shortSide = min(width, height).coerceAtLeast(1).toFloat()
        val maxRadiusFraction = if (forced) {
            PULSAR_FORCED_MAX_RADIUS_FRACTION
        } else {
            PULSAR_NATURAL_MAX_RADIUS_FRACTION
        }
        pulsarFlybyMaxRadiusPx = shortSide * maxRadiusFraction
        val maxRadiusX = pulsarFlybyMaxRadiusPx * 2f / width.coerceAtLeast(1).toFloat()
        val maxRadiusY = pulsarFlybyMaxRadiusPx * 2f / height.coerceAtLeast(1).toFloat()

        supernovaCooldownSeconds = max(supernovaCooldownSeconds, MIN_EVENT_SPACING_SECONDS)
        pulsarFlybyActive = true
        pulsarFlybyForced = forced
        pulsarFlybyAge = 0f
        pulsarFlybyDuration = if (forced) {
            PULSAR_MIN_DURATION_SECONDS
        } else {
            randomRange(PULSAR_MIN_DURATION_SECONDS, PULSAR_MAX_DURATION_SECONDS)
        }
        val startsOnLeft = random.nextBoolean()
        pulsarFlybyStartX = if (startsOnLeft) {
            randomRange(-0.64f, -0.38f)
        } else {
            randomRange(0.38f, 0.64f)
        }
        pulsarFlybyStartY = if (forced) randomRange(0.12f, 0.52f) else randomRange(-0.48f, 0.48f)

        // Cross toward the far side rather than flying outward from a central
        // spawn. This keeps the large, close phase in view while preserving a
        // randomized side, height, slope, curve, orientation, and spin.
        val horizontal = if (startsOnLeft) 1f else -1f
        val vertical = if (forced) {
            randomRange(-0.22f, 0.22f)
        } else {
            val towardCenter = if (pulsarFlybyStartY >= 0f) -1f else 1f
            towardCenter * randomRange(0.04f, 0.34f)
        }
        val directionLength = sqrt(horizontal * horizontal + vertical * vertical)
        pulsarFlybyDirectionX = horizontal / directionLength
        pulsarFlybyDirectionY = vertical / directionLength

        val targetX = if (pulsarFlybyDirectionX >= 0f) {
            1.18f + maxRadiusX
        } else {
            -1.18f - maxRadiusX
        }
        val targetY = if (pulsarFlybyDirectionY >= 0f) {
            1.18f + maxRadiusY
        } else {
            -1.18f - maxRadiusY
        }
        val distanceX = (targetX - pulsarFlybyStartX) / pulsarFlybyDirectionX
        val distanceY = if (abs(pulsarFlybyDirectionY) > 0.001f) {
            (targetY - pulsarFlybyStartY) / pulsarFlybyDirectionY
        } else {
            Float.POSITIVE_INFINITY
        }
        val travelDistance = min(distanceX, distanceY) + PULSAR_ROUTE_EXIT_PADDING
        pulsarFlybyEndX = pulsarFlybyStartX + pulsarFlybyDirectionX * travelDistance
        pulsarFlybyEndY = pulsarFlybyStartY + pulsarFlybyDirectionY * travelDistance
        pulsarFlybyCurve = if (forced) randomRange(-0.12f, 0.12f) else randomRange(-0.18f, 0.18f)

        pulsarFlybySpinAxisAzimuth = randomRange(0f, (Math.PI * 2.0).toFloat())
        pulsarFlybySpinAxisInclination = if (forced) {
            randomRange(0.60f, 1.10f)
        } else {
            randomRange(0.35f, 1.30f)
        }
        pulsarFlybyMagneticObliquity = if (forced) {
            randomRange(0.70f, 1.05f)
        } else {
            randomRange(0.40f, 1.05f)
        }
        pulsarFlybySpinPhase = randomRange(0f, (Math.PI * 2.0).toFloat())
        val spinMagnitude = randomRange(
            PULSAR_MIN_SPIN_RADIANS_PER_SECOND,
            PULSAR_MAX_SPIN_RADIANS_PER_SECOND
        )
        pulsarFlybySpinRate = if (random.nextBoolean()) spinMagnitude else -spinMagnitude
        pulsarFlybyLastBeamAngle = pulsarFlybySpinAxisAzimuth

        val coolVariation = random.nextFloat()
        pulsarFlybyR = 0.58f + coolVariation * 0.18f
        pulsarFlybyG = 0.80f + coolVariation * 0.14f
        pulsarFlybyB = 1f
        Log.i(
            TAG,
            "rare_event pulsar start forced=$forced start=($pulsarFlybyStartX,$pulsarFlybyStartY) " +
                "end=($pulsarFlybyEndX,$pulsarFlybyEndY) axis=$pulsarFlybySpinAxisAzimuth " +
                "spin=$pulsarFlybySpinRate duration=$pulsarFlybyDuration maxRadiusPx=$pulsarFlybyMaxRadiusPx"
        )
    }

    private fun updateAndDrawPulsarFlyby(dt: Float) {
        statsVisiblePulsars = 0
        if (!pulsarFlybyActive) {
            if (!config.brightEvents || forcedSupernovaPrepared || pulsarFlybyCooldownSeconds > 0f || supernovaActive) return
            startPulsarFlyby(forced = false)
        }
        if (pulsarProgram == 0) return

        pulsarFlybyAge += dt
        val routePhase = (pulsarFlybyAge / pulsarFlybyDuration.coerceAtLeast(0.1f)).coerceIn(0f, 1f)
        if (routePhase >= 1f) {
            val retryForcedTest = pulsarFlybyForced && forcedPulsarPrepared
            clearPulsarFlyby(scheduleNext = true)
            if (retryForcedTest) {
                forcedPulsarPrepared = false
                forcedPulsarTestRequested = true
            }
            return
        }

        // Perspective motion accelerates toward the viewer. Size grows from the
        // raw route clock so the largest spinning-beam phase happens on-screen.
        val travelPhase = routePhase.pow(1.65f)
        val curveAmount = sin(travelPhase * Math.PI.toFloat()) * pulsarFlybyCurve
        val perpendicularX = -pulsarFlybyDirectionY
        val perpendicularY = pulsarFlybyDirectionX
        val centerX = pulsarFlybyStartX + (pulsarFlybyEndX - pulsarFlybyStartX) * travelPhase +
            perpendicularX * curveAmount
        val centerY = pulsarFlybyStartY + (pulsarFlybyEndY - pulsarFlybyStartY) * travelPhase +
            perpendicularY * curveAmount

        val approach = smooth01(routePhase).pow(1.20f)
        val shortSide = min(width, height).coerceAtLeast(1).toFloat()
        val minRadiusPx = (shortSide * 0.016f).coerceIn(14f, 22f)
        val radiusPx = minRadiusPx +
            (pulsarFlybyMaxRadiusPx - minRadiusPx).coerceAtLeast(0f) * approach

        pulsarFlybySpinPhase = wrapPositive(
            pulsarFlybySpinPhase + pulsarFlybySpinRate * dt,
            (Math.PI * 2.0).toFloat()
        )
        val axisCos = cos(pulsarFlybySpinAxisAzimuth)
        val axisSin = sin(pulsarFlybySpinAxisAzimuth)
        val inclinationCos = cos(pulsarFlybySpinAxisInclination)
        val inclinationSin = sin(pulsarFlybySpinAxisInclination)
        val magneticCos = cos(pulsarFlybyMagneticObliquity)
        val magneticSin = sin(pulsarFlybyMagneticObliquity)
        val phaseCos = cos(pulsarFlybySpinPhase)
        val phaseSin = sin(pulsarFlybySpinPhase)

        val spinAxisX = inclinationSin * axisCos
        val spinAxisY = inclinationSin * axisSin
        val spinAxisZ = inclinationCos
        val basisUX = inclinationCos * axisCos
        val basisUY = inclinationCos * axisSin
        val basisUZ = -inclinationSin
        val basisVX = -axisSin
        val basisVY = axisCos
        val poleX = magneticCos * spinAxisX + magneticSin * (phaseCos * basisUX + phaseSin * basisVX)
        val poleY = magneticCos * spinAxisY + magneticSin * (phaseCos * basisUY + phaseSin * basisVY)
        val poleZ = magneticCos * spinAxisZ + magneticSin * phaseCos * basisUZ
        val poleProjection = sqrt(poleX * poleX + poleY * poleY).coerceIn(0f, 1f)
        if (poleProjection > 0.075f) {
            // A bipolar beam is a line, so its projected orientation repeats
            // every PI radians. Follow the shortest line-angle delta and cap
            // only pole-on singularity jumps; normal doubled spin is untouched.
            val linePeriod = Math.PI.toFloat()
            val halfLinePeriod = linePeriod * 0.5f
            val currentAngle = wrapPositive(pulsarFlybyLastBeamAngle, linePeriod)
            val candidateAngle = wrapPositive(atan2(poleY, poleX), linePeriod)
            var angleDelta = candidateAngle - currentAngle
            if (angleDelta > halfLinePeriod) angleDelta -= linePeriod
            if (angleDelta < -halfLinePeriod) angleDelta += linePeriod
            pulsarFlybyLastBeamAngle = wrapPositive(
                currentAngle + angleDelta.coerceIn(-1.20f, 1.20f),
                linePeriod
            )
        }
        val quadRotation = pulsarFlybyLastBeamAngle - Math.PI.toFloat() * 0.5f
        val corePulse = smooth01(((abs(poleZ) - 0.46f) / 0.54f).coerceIn(0f, 1f))
        val fadeIn = smooth01((routePhase / 0.035f).coerceIn(0f, 1f))

        pulsarBuffer.clear()
        putPulsarQuad(
            pulsarBuffer,
            centerX,
            centerY,
            radiusPx,
            quadRotation,
            pulsarFlybyR,
            pulsarFlybyG,
            pulsarFlybyB,
            fadeIn,
            corePulse,
            poleProjection
        )
        pulsarBuffer.flip()
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        drawPulsarBuffer(pulsarBuffer, 6)
        statsVisiblePulsars = 1

        if (pulsarFlybyForced && forcedPulsarPrepared && routePhase >= 0.20f) {
            Log.i(
                TAG,
                "rare_event pulsar preview visible center=($centerX,$centerY) " +
                    "beamAngle=$pulsarFlybyLastBeamAngle radiusPx=$radiusPx"
            )
            forcedPulsarPrepared = false
            forcedPulsarAwaitingPresentation = true
        }
    }

    private fun clearPulsarFlyby(scheduleNext: Boolean) {
        pulsarFlybyActive = false
        pulsarFlybyForced = false
        pulsarFlybyAge = 0f
        pulsarFlybyMaxRadiusPx = 10f
        statsVisiblePulsars = 0
        if (scheduleNext) {
            pulsarFlybyCooldownSeconds = randomRange(
                PULSAR_MIN_COOLDOWN_SECONDS,
                PULSAR_MAX_COOLDOWN_SECONDS
            )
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
        val densityScale = (runtimeQualityScale / 0.90f).coerceAtMost(1f)
        return (configured * densityScale).roundToInt().coerceIn(floor, configured)
    }

    private fun effectiveNebulaCount(): Int {
        val configured = config.nebulaCount.coerceIn(0, MAX_NEBULAS)
        if (configured <= 0) return 0
        val floor = (configured * 0.70f).roundToInt().coerceIn(1, configured)
        return (configured * scaledQualityFraction(0.70f)).roundToInt().coerceIn(floor, configured)
    }

    private fun scaledQualityFraction(floor: Float): Float {
        val normalized = ((runtimeQualityScale - MIN_RUNTIME_QUALITY_SCALE) / (1f - MIN_RUNTIME_QUALITY_SCALE))
            .coerceIn(0f, 1f)
        return floor + (1f - floor) * normalized
    }

    private fun resolvedPlanetDetail(): ResolvedBodyRenderer.Detail {
        if (!planetProgramReady) {
            return ResolvedBodyRenderer.Detail.OFF
        }
        if (forcedLocalPreviewObject == PreviewObject.RESOLVED_PLANETARY_SYSTEM) {
            return if (runtimeQualityScale >= 0.86f) {
                ResolvedBodyRenderer.Detail.HIGH
            } else {
                ResolvedBodyRenderer.Detail.AUTO
            }
        }
        return when (config.resolvedBodyDetail) {
            ResolvedBodyDetail.OFF -> ResolvedBodyRenderer.Detail.OFF
            ResolvedBodyDetail.AUTO -> ResolvedBodyRenderer.Detail.AUTO
            ResolvedBodyDetail.HIGH -> if (runtimeQualityScale >= 0.86f) {
                ResolvedBodyRenderer.Detail.HIGH
            } else {
                // Adaptive quality drops moon/crater detail before removing bodies.
                ResolvedBodyRenderer.Detail.AUTO
            }
        }
    }

    private fun resolvedPlanetType(ordinal: Int, count: Int): ResolvedBodyRenderer.PlanetType {
        return when (AstronomySceneRules.planetClass(ordinal, count)) {
            AstronomySceneRules.PlanetClass.ROCKY -> ResolvedBodyRenderer.PlanetType.ROCKY
            AstronomySceneRules.PlanetClass.GAS_GIANT -> ResolvedBodyRenderer.PlanetType.GAS_GIANT
            AstronomySceneRules.PlanetClass.ICE_GIANT -> ResolvedBodyRenderer.PlanetType.ICE_GIANT
        }
    }

    private fun stableBodySeed(systemIndex: Int, planetIndex: Int, salt: Int): Float {
        var hash = systemIndex * 73_856_093 xor planetIndex * 19_349_663 xor salt * 83_492_791
        hash = hash xor (hash ushr 13)
        return (hash and 0x00ffffff).toFloat() / 0x01000000.toFloat()
    }

    private fun planetHasRings(type: ResolvedBodyRenderer.PlanetType, seed: Float): Boolean {
        return when (type) {
            ResolvedBodyRenderer.PlanetType.ROCKY -> false
            ResolvedBodyRenderer.PlanetType.GAS_GIANT -> seed > 0.46f
            ResolvedBodyRenderer.PlanetType.ICE_GIANT -> seed > 0.84f
        }
    }

    private fun minimumResolvedRadiusPx(): Float {
        if (forcedLocalPreviewObject == PreviewObject.RESOLVED_PLANETARY_SYSTEM) return 1.35f
        val qualityPenalty = (1f - runtimeQualityScale).coerceIn(0f, 0.30f) * 3.0f
        val base = if (config.resolvedBodyDetail == ResolvedBodyDetail.HIGH) 1.55f else 1.85f
        return base + qualityPenalty
    }

    private fun drawStarsAndPlanets(dt: Float) {
        val qualityCount = effectiveStarCount()
        val targetCount = regions.starTarget(qualityCount)
        val configuredCount = config.starCount.coerceIn(0, maxStars)
        val forcedPreviewUsesStarZero = AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED && when (forcedLocalPreviewObject) {
            PreviewObject.PLANETARY_NEBULA,
            PreviewObject.CLASSICAL_NOVA,
            PreviewObject.RED_DWARF_FLARE,
            PreviewObject.ECLIPSING_BINARY,
            PreviewObject.RESOLVED_PLANETARY_SYSTEM -> true
            else -> false
        }
        val loopCount = max(
            max(configuredCount, starPopulationCeiling),
            if (forcedPreviewUsesStarZero) 1 else 0
        ).coerceAtMost(maxStars)
        starBuffer.clear()
        planetBuffer.clear()
        lineBuffer.clear()
        stellarPhenomenaBuffer.clear()
        forcedEclipseBuffer.clear()
        var starVertexCount = 0
        var planetVertexCount = 0
        var visiblePlanetCount = 0
        var trailVertexCount = 0
        var stellarPhenomenaVertexCount = 0
        var forcedEclipseVertexCount = 0
        statsRenderedStars = 0
        statsVisiblePulsars = 0
        statsVisiblePlanetaryNebulas = 0
        statsActiveStellarFlares = 0
        statsActiveNovae = 0
        statsVisibleEclipsingBinaries = 0
        val pxToNdcX = 2f / width.toFloat()
        val pxToNdcY = 2f / height.toFloat()
        val starTemperature = config.starTemperature.coerceIn(-1f, 1f)

        val gpu = gpuStars
        gpu?.begin()
        for (i in 0 until loopCount) {
            val forcedPreviewStar = forcedPreviewUsesStarZero && i == 0
            if (!starQualityEnabled[i]) {
                if (!forcedPreviewStar && i >= targetCount) continue
                if (!forcedPreviewStar) resetStar(i, randomDepth = false)
                starQualityEnabled[i] = true
                starQualityFade[i] = if (forcedPreviewStar) 1f else 0f
            }
            starQualityFade[i] = if (forcedPreviewStar) {
                1f
            } else if (i < qualityCount) {
                (starQualityFade[i] + dt * QUALITY_FADE_IN_PER_SECOND).coerceAtMost(1f)
            } else {
                (starQualityFade[i] - dt * QUALITY_FADE_OUT_PER_SECOND).coerceAtLeast(0f)
            }
            if (starQualityFade[i] <= 0f) {
                starQualityEnabled[i] = false
                starScreenExitActive[i] = false
                continue
            }
            val qualityAlpha = starQualityFade[i]
            statsRenderedStars++
            if (gpu != null && gpu.owns(i)) {
                if (gpu.expired(i)) {
                    recycleOrRetireStar(i, targetCount)
                } else if (gpu.enqueue(i, qualityAlpha)) {
                    gpu.seed(starX[i], starY[i], starZ[i], starSpawnFade[i],
                        starDriftX[i], starDriftY[i], starSpeed[i], starBaseSize[i],
                        starR[i], starG[i], starB[i], starLuminosity[i] * typeBrightness(starType[i]))
                }
                continue
            }
            val previousProjectedX = projectX(starX[i], max(starZ[i], STAR_NEAR_EXIT_Z))
            val previousProjectedY = projectY(starY[i], max(starZ[i], STAR_NEAR_EXIT_Z))
            var rawProjectedX: Float
            var rawProjectedY: Float
            if (starScreenExitActive[i]) {
                starZ[i] = STAR_NEAR_EXIT_Z
                rawProjectedX = previousProjectedX + starScreenExitDirectionX[i] * starScreenExitSpeed[i] * dt
                rawProjectedY = previousProjectedY + starScreenExitDirectionY[i] * starScreenExitSpeed[i] * dt
                starX[i] = rawProjectedX * starZ[i] * aspect * FIELD_OF_VIEW
                starY[i] = rawProjectedY * starZ[i] * FIELD_OF_VIEW
            } else {
                val zVelocity = config.flightSpeed * starSpeed[i]
                starZ[i] -= zVelocity * dt
                val realismLateralScale = when (config.astronomyStyle) {
                    AstronomyStyle.CINEMATIC -> 1f
                    AstronomyStyle.BALANCED -> 0.28f
                    AstronomyStyle.STRICT -> 0.08f
                }
                val lateralScale = config.starDirectionDrift * config.flightSpeed * dt * realismLateralScale
                starX[i] += starDriftX[i] * lateralScale
                starY[i] += starDriftY[i] * lateralScale
                if (starZ[i] <= STAR_NEAR_EXIT_Z) {
                    starZ[i] = STAR_NEAR_EXIT_Z
                }
                rawProjectedX = projectX(starX[i], starZ[i])
                rawProjectedY = projectY(starY[i], starZ[i])
                if (starZ[i] <= STAR_NEAR_EXIT_Z) {
                    var motionX = rawProjectedX - previousProjectedX
                    var motionY = rawProjectedY - previousProjectedY
                    var motionLength = sqrt(motionX * motionX + motionY * motionY)
                    val observedSpeed = motionLength / dt
                    if (motionLength <= EXIT_MOTION_EPSILON) {
                        motionX = rawProjectedX
                        motionY = rawProjectedY
                        motionLength = sqrt(motionX * motionX + motionY * motionY)
                    }
                    if (motionLength <= EXIT_MOTION_EPSILON) {
                        motionX = starDriftX[i] / max(0.01f, aspect)
                        motionY = starDriftY[i]
                        motionLength = sqrt(motionX * motionX + motionY * motionY)
                    }
                    if (motionLength <= EXIT_MOTION_EPSILON) {
                        motionX = cos(starPulsePhase[i])
                        motionY = sin(starPulsePhase[i])
                        motionLength = 1f
                    }
                    starScreenExitDirectionX[i] = motionX / motionLength
                    starScreenExitDirectionY[i] = motionY / motionLength
                    starScreenExitSpeed[i] = observedSpeed.coerceIn(STAR_MIN_SCREEN_EXIT_SPEED, STAR_MAX_SCREEN_EXIT_SPEED)
                    starScreenExitActive[i] = true
                }
            }

            val exitTrailBackTime = if (config.trailsEnabled && !config.reducedMotion && !previewVisualIsolationActive) 0.070f else 0f
            val exitTrailX = rawProjectedX - starScreenExitDirectionX[i] * starScreenExitSpeed[i] * exitTrailBackTime
            val exitTrailY = rawProjectedY - starScreenExitDirectionY[i] * starScreenExitSpeed[i] * exitTrailBackTime

            var projectedX = rawProjectedX
            var projectedY = rawProjectedY
            if (projectedX < -1.18f || projectedX > 1.18f || projectedY < -1.18f || projectedY > 1.18f) {
                if (!starScreenExitActive[i]) continue
            }

            starSpawnFade[i] = (starSpawnFade[i] + dt * 0.42f).coerceAtMost(1f)
            val spawnFade = smooth01(starSpawnFade[i]) * qualityAlpha
            val farFade = ((1.88f - starZ[i]) / 0.54f).coerceIn(0f, 1f).pow(1.35f)
            val fadeIn = min(spawnFade, farFade)
            if (fadeIn <= 0.003f) continue

            var flarePhase = -1f
            var flareIntensity = 0f
            if (!AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
                starFlareArmed[i] = false
                starFlareAge[i] = -1f
                starNovaArmed[i] = false
                starNovaAge[i] = -1f
            }
            if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED && starFlareAge[i] >= 0f) {
                val flareDt = if (
                    i == 0 &&
                    forcedLocalPreviewObject == PreviewObject.RED_DWARF_FLARE &&
                    previewShowcaseTiming.isHolding(PreviewObject.RED_DWARF_FLARE)
                ) {
                    dt * PREVIEW_SHOWCASE_EFFECT_RATE
                } else {
                    dt
                }
                starFlareAge[i] += flareDt
                flarePhase = (starFlareAge[i] / starFlareDuration[i].coerceAtLeast(0.1f)).coerceIn(0f, 1f)
                flareIntensity = if (flarePhase < 0.10f) {
                    flarePhase / 0.10f
                } else {
                    ((1f - flarePhase) / 0.90f).coerceIn(0f, 1f).pow(1.55f)
                }
                if (flarePhase >= 1f) starFlareAge[i] = -1f
            } else if (
                AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED &&
                !previewVisualIsolationActive &&
                starFlareArmed[i] &&
                stellarFlareCooldownSeconds <= 0f &&
                !starScreenExitActive[i] &&
                starZ[i] <= starFlareTriggerZ[i] &&
                abs(rawProjectedX) < 0.82f &&
                abs(rawProjectedY) < 0.82f
            ) {
                starFlareArmed[i] = false
                starFlareAge[i] = 0f
                flarePhase = 0f
                stellarFlareCooldownSeconds = randomRange(FLARE_MIN_COOLDOWN_SECONDS, FLARE_MAX_COOLDOWN_SECONDS)
                Log.i(TAG, "rare_event red_dwarf_flare start")
            }

            var novaPhase = -1f
            var novaIntensity = 0f
            if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED && starNovaAge[i] >= 0f) {
                val novaDt = if (
                    i == 0 &&
                    forcedLocalPreviewObject == PreviewObject.CLASSICAL_NOVA &&
                    previewShowcaseTiming.isHolding(PreviewObject.CLASSICAL_NOVA)
                ) {
                    dt * PREVIEW_SHOWCASE_EFFECT_RATE
                } else {
                    dt
                }
                starNovaAge[i] += novaDt
                novaPhase = (starNovaAge[i] / starNovaDuration[i].coerceAtLeast(0.1f)).coerceIn(0f, 1f)
                novaIntensity = if (novaPhase < 0.07f) {
                    novaPhase / 0.07f
                } else {
                    ((1f - novaPhase) / 0.93f).coerceIn(0f, 1f).pow(0.72f)
                }
                if (novaPhase >= 1f) starNovaAge[i] = -1f
            } else if (
                AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED &&
                !previewVisualIsolationActive &&
                starNovaArmed[i] &&
                classicalNovaCooldownSeconds <= 0f &&
                !starScreenExitActive[i] &&
                starZ[i] <= starNovaTriggerZ[i] &&
                abs(rawProjectedX) < 0.78f &&
                abs(rawProjectedY) < 0.78f
            ) {
                starNovaArmed[i] = false
                starNovaAge[i] = 0f
                novaPhase = 0f
                classicalNovaCooldownSeconds = randomRange(NOVA_MIN_COOLDOWN_SECONDS, NOVA_MAX_COOLDOWN_SECONDS)
                Log.i(TAG, "rare_event white_dwarf_nova start")
            }

            val distanceCurve = ((1.28f - starZ[i]) / 1.23f).coerceIn(0f, 1f).pow(1.18f)
            val scale = 1.0f / sqrt(starZ[i] + 0.18f)
            val baseSize = starBaseSize[i]
            val glowMultiplier = if (config.glowEnabled) 1.18f else 0.88f
            var pointSize = (baseSize * (1.55f + scale * 3.65f) * glowMultiplier).coerceIn(0.58f, 44.0f)
            pointSize = (pointSize * (1f + flareIntensity * 0.72f + novaIntensity * 1.25f)).coerceAtMost(44f)
            if (starScreenExitActive[i]) {
                var contentRadiusPx = pointSize * 0.5f
                if (starIsBinary[i]) {
                    contentRadiusPx = max(
                        contentRadiusPx,
                        pointSize * binarySeparation[i] * 1.38f + pointSize * 0.5f
                    )
                } else if (starIsSystem[i]) {
                    for (p in 0 until planetCount[i]) {
                        val index = i * MAX_PLANETS_PER_SYSTEM + p
                        contentRadiusPx = max(
                            contentRadiusPx,
                            pointSize * planetOrbit[index] * 1.28f + pointSize * 0.5f
                        )
                    }
                }
                if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED && starPlanetaryNebula[i]) {
                    contentRadiusPx = max(contentRadiusPx, 32f)
                }
                if (flareIntensity > 0f || novaIntensity > 0f) contentRadiusPx = max(contentRadiusPx, 28f)
                val completedScreenExit = screenExitComplete(
                    rawProjectedX,
                    rawProjectedY,
                    exitTrailX,
                    exitTrailY,
                    contentRadiusPx * 2f / width.toFloat(),
                    contentRadiusPx * 2f / height.toFloat()
                )
                if (completedScreenExit) {
                    recycleOrRetireStar(i, targetCount)
                    continue
                }
            }

            val minBrightness = min(config.starMinBrightness, config.starMaxBrightness).coerceIn(0f, 2.2f)
            val maxBrightness = max(config.starMinBrightness, config.starMaxBrightness).coerceIn(0.02f, 2.2f)
            val distanceBrightness = minBrightness + (maxBrightness - minBrightness) * distanceCurve
            var alpha = distanceBrightness * starLuminosity[i] * fadeIn
            alpha *= typeBrightness(starType[i])
            val eclipseLight = eclipsingBinaryLightFactor(i)
            alpha *= eclipseLight
            val forcedFlareShowcase = i == 0 &&
                forcedLocalPreviewObject == PreviewObject.RED_DWARF_FLARE
            val flareBrightnessBoost = if (forcedFlareShowcase) 1.25f else 2.6f
            alpha *= 1f + flareIntensity * flareBrightnessBoost + novaIntensity * 4.2f
            val lensedStar = applyBlackHoleLensing(projectedX, projectedY, alpha)
            projectedX = lensedStar[0]
            projectedY = lensedStar[1]
            alpha = lensedStar[2] * visualVignette(projectedX, projectedY)

            var starRed = adjustedStarR(starR[i], starTemperature)
            var starGreen = adjustedStarG(starG[i], starTemperature)
            var starBlue = adjustedStarB(starB[i], starTemperature)
            if (flareIntensity > 0f) {
                val flareTargetGreen = if (forcedFlareShowcase) 0.36f else 0.92f
                val flareTargetBlue = if (forcedFlareShowcase) 0.18f else 0.78f
                starRed += (1f - starRed) * flareIntensity
                starGreen += (flareTargetGreen - starGreen) * flareIntensity
                starBlue += (flareTargetBlue - starBlue) * flareIntensity
                statsActiveStellarFlares++
            }
            if (novaIntensity > 0f) {
                starRed += (1f - starRed) * novaIntensity
                starGreen += (0.98f - starGreen) * novaIntensity
                starBlue += (1f - starBlue) * novaIntensity
                statsActiveNovae++
            }

            val forcedEclipsingBinary = i == 0 &&
                forcedLocalPreviewObject == PreviewObject.ECLIPSING_BINARY
            val forcedBinaryShowcase = forcedEclipsingBinary ||
                (i == 0 && forcedLocalPreviewObject == PreviewObject.CLASSICAL_NOVA)
            val binaryFade = if (forcedBinaryShowcase) {
                1f
            } else if (starIsBinary[i]) {
                ((0.225f - starZ[i]) / 0.120f).coerceIn(0f, 1f).let { smooth01(it) }
            } else {
                0f
            }
            if (
                AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED &&
                starEclipsingBinary[i] &&
                alpha > 0.004f
            ) {
                statsVisibleEclipsingBinaries++
            }

            var effectCenterX = projectedX
            var effectCenterY = projectedY
            if (starIsBinary[i] && binaryFade > 0.015f) {
                val orbitPx = pointSize * binarySeparation[i] * (0.70f + binaryFade * 0.68f)
                val binaryAngle = clock.angle(binaryPhase[i], binarySpeed[i])
                val localX = cos(binaryAngle) * orbitPx
                val localY = sin(binaryAngle) * orbitPx * binaryTilt[i] * binaryEccentricity[i]
                val orientation = binaryOrbitAngle[i]
                val rotatedX = localX * cos(orientation) - localY * sin(orientation)
                val rotatedY = localX * sin(orientation) + localY * cos(orientation)
                val companionMass = binaryMassRatio[i].coerceIn(0.28f, 1.25f)
                val primaryOffset = companionMass / (1f + companionMass)
                effectCenterX -= rotatedX * primaryOffset * pxToNdcX
                effectCenterY -= rotatedY * primaryOffset * pxToNdcY
            }

            val planetaryNebulaReveal = if (
                AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED && starPlanetaryNebula[i]
            ) {
                smooth01(((0.64f - starZ[i]) / 0.40f).coerceIn(0f, 1f))
            } else {
                0f
            }
            if (
                planetaryNebulaReveal > 0.015f &&
                stellarPhenomenaVertexCount + 6 <= MAX_VISIBLE_STELLAR_PHENOMENA * 6 &&
                effectCenterX > -1.15f && effectCenterX < 1.15f &&
                effectCenterY > -1.15f && effectCenterY < 1.15f
            ) {
                val forcedNebula = i == 0 &&
                    forcedLocalPreviewObject == PreviewObject.PLANETARY_NEBULA
                val hue = starPlanetaryNebulaHue[i]
                val gasR = if (forcedNebula) 0.52f else if (hue < 0.5f) 0.32f else 0.66f
                val gasG = if (forcedNebula) 0.68f else if (hue < 0.5f) 0.92f else 0.48f
                val gasB = if (forcedNebula) 0.82f else 1.00f
                val structureRadiusPx = if (forcedNebula) {
                    (min(width, height).toFloat() * 0.058f).coerceIn(54f, 78f)
                } else {
                    (8f + pointSize * 2.4f + planetaryNebulaReveal * 18f)
                        .coerceIn(10f, 32f)
                }
                putPulsarQuad(
                    stellarPhenomenaBuffer,
                    effectCenterX,
                    effectCenterY,
                    structureRadiusPx,
                    starPlanetaryNebulaAxis[i],
                    gasR,
                    gasG,
                    gasB,
                    if (forcedNebula) {
                        (planetaryNebulaReveal * qualityAlpha * 0.80f).coerceIn(0f, 0.80f)
                    } else {
                        (planetaryNebulaReveal * qualityAlpha * 0.52f).coerceIn(0f, 0.52f)
                    },
                    if (forcedNebula) 0.25f else 0f,
                    starPlanetaryNebulaShape[i]
                )
                stellarPhenomenaVertexCount += 6
                statsVisiblePlanetaryNebulas++
            }

            if (
                novaIntensity > 0.002f && novaPhase >= 0f &&
                stellarPhenomenaVertexCount + 6 <= MAX_VISIBLE_STELLAR_PHENOMENA * 6
            ) {
                val forcedNova = i == 0 &&
                    forcedLocalPreviewObject == PreviewObject.CLASSICAL_NOVA
                val structureRadiusPx = if (forcedNova) {
                    (min(width, height).toFloat() * 0.056f).coerceIn(52f, 76f)
                } else {
                    (7f + pointSize * 1.8f).coerceIn(9f, 24f)
                }
                putPulsarQuad(
                    stellarPhenomenaBuffer,
                    effectCenterX,
                    effectCenterY,
                    structureRadiusPx,
                    binaryOrbitAngle[i],
                    0.76f,
                    0.88f,
                    1.00f,
                    (novaIntensity * qualityAlpha * (if (forcedNova) 1.05f else 0.90f))
                        .coerceIn(0f, 0.96f),
                    if (forcedNova) 1.25f else 1f,
                    novaPhase
                )
                stellarPhenomenaVertexCount += 6
            }

            if (
                flareIntensity > 0.002f && flarePhase >= 0f &&
                stellarPhenomenaVertexCount + 6 <= MAX_VISIBLE_STELLAR_PHENOMENA * 6
            ) {
                val forcedFlare = i == 0 &&
                    forcedLocalPreviewObject == PreviewObject.RED_DWARF_FLARE
                val structureRadiusPx = if (forcedFlare) {
                    (min(width, height).toFloat() * 0.060f).coerceIn(54f, 82f)
                } else {
                    (7f + pointSize * 2.2f).coerceIn(8f, 26f)
                }
                putPulsarQuad(
                    stellarPhenomenaBuffer,
                    effectCenterX,
                    effectCenterY,
                    structureRadiusPx,
                    starFlareAxis[i],
                    1.00f,
                    if (forcedFlare) 0.34f else 0.80f,
                    if (forcedFlare) 0.16f else 0.58f,
                    (flareIntensity * qualityAlpha * (if (forcedFlare) 1.12f else 0.78f))
                        .coerceIn(0f, 0.96f),
                    if (forcedFlare) 2.25f else 2f,
                    flarePhase
                )
                stellarPhenomenaVertexCount += 6
            }

            val trailDepthLimit = when (config.astronomyStyle) {
                AstronomyStyle.CINEMATIC -> 0.60f
                AstronomyStyle.BALANCED -> 0.22f
                AstronomyStyle.STRICT -> 0.15f
            }
            if (
                config.trailsEnabled && !config.reducedMotion && !previewVisualIsolationActive &&
                starZ[i] <= trailDepthLimit &&
                (starZ[i] >= 0.045f || starScreenExitActive[i])
            ) {
                val trailBackTime = 0.070f * (1f - smooth01((starZ[i] / trailDepthLimit).coerceIn(0f, 1f)))
                val previousZ = starZ[i] + config.flightSpeed * starSpeed[i] * trailBackTime
                val trailLateralScale = when (config.astronomyStyle) {
                    AstronomyStyle.CINEMATIC -> 1f
                    AstronomyStyle.BALANCED -> 0.28f
                    AstronomyStyle.STRICT -> 0.08f
                }
                val previousRawX = if (starScreenExitActive[i]) {
                    rawProjectedX - starScreenExitDirectionX[i] * starScreenExitSpeed[i] * trailBackTime
                } else {
                    projectX(
                        starX[i] - starDriftX[i] * config.starDirectionDrift * config.flightSpeed * trailBackTime * trailLateralScale,
                        previousZ
                    )
                }
                val previousRawY = if (starScreenExitActive[i]) {
                    rawProjectedY - starScreenExitDirectionY[i] * starScreenExitSpeed[i] * trailBackTime
                } else {
                    projectY(
                        starY[i] - starDriftY[i] * config.starDirectionDrift * config.flightSpeed * trailBackTime * trailLateralScale,
                        previousZ
                    )
                }
                val closeness = ((0.62f - starZ[i]) / 0.58f).coerceIn(0f, 1f)
                val trailStyleScale = when (config.astronomyStyle) {
                    AstronomyStyle.CINEMATIC -> 1f
                    AstronomyStyle.BALANCED -> 0.48f
                    AstronomyStyle.STRICT -> 0.24f
                }
                val trailAlpha = (0.06f + closeness * 0.22f) * spawnFade * trailStyleScale *
                    (1f - smooth01((starZ[i] / trailDepthLimit).coerceIn(0f, 1f)))
                val lensedPrev = applyBlackHoleLensing(previousRawX, previousRawY, trailAlpha)
                val previousX = lensedPrev[0]
                val previousY = lensedPrev[1]
                val previousAlpha = lensedPrev[2] * visualVignette(previousX, previousY)
                val currentAlpha = trailAlpha * 0.55f * visualVignette(projectedX, projectedY)
                putLineVertex(lineBuffer, previousX, previousY, starRed, starGreen, starBlue, previousAlpha)
                putLineVertex(lineBuffer, projectedX, projectedY, starRed, starGreen, starBlue, currentAlpha)
                trailVertexCount += 2
            }

            if (alpha > 0.004f || forcedEclipsingBinary) {
                if (binaryFade > 0.015f) {
                    val orbitPx = pointSize * binarySeparation[i] * (0.70f + binaryFade * 0.68f)
                    val angle = clock.angle(binaryPhase[i], binarySpeed[i])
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
                    val primarySize = (pointSize * (0.78f + (1.0f - companionMass / 1.25f) * 0.22f + binaryFade * 0.08f)).coerceAtLeast(0.75f)
                    val companionSize = (pointSize * binaryCompanionSize[i]).coerceAtLeast(0.65f)
                    if (forcedEclipsingBinary) {
                        val shortSide = min(width, height).toFloat()
                        val primaryRadiusPx = (shortSide * 0.022f).coerceIn(21f, 25f)
                        val companionRadiusPx = (shortSide * 0.019f).coerceIn(18f, 22f)
                        val companionRed = adjustedStarR(binaryR[i], starTemperature)
                        val companionGreen = adjustedStarG(binaryG[i], starTemperature)
                        val companionBlue = adjustedStarB(binaryB[i], starTemperature)
                        val companionInFront = sin(angle) >= 0f
                        val backX = if (companionInFront) primaryX else companionX
                        val backY = if (companionInFront) primaryY else companionY
                        val backRadius = if (companionInFront) primaryRadiusPx else companionRadiusPx
                        val backR = if (companionInFront) starRed else companionRed
                        val backG = if (companionInFront) starGreen else companionGreen
                        val backB = if (companionInFront) starBlue else companionBlue
                        val backBrightness = if (companionInFront) 0.98f else 0.62f
                        val frontX = if (companionInFront) companionX else primaryX
                        val frontY = if (companionInFront) companionY else primaryY
                        val frontRadius = if (companionInFront) companionRadiusPx else primaryRadiusPx
                        val frontR = if (companionInFront) companionRed else starRed
                        val frontG = if (companionInFront) companionGreen else starGreen
                        val frontB = if (companionInFront) companionBlue else starBlue
                        val frontBrightness = if (companionInFront) 0.62f else 0.98f
                        putPulsarQuad(
                            forcedEclipseBuffer,
                            backX,
                            backY,
                            backRadius,
                            orientation,
                            backR,
                            backG,
                            backB,
                            1f,
                            2.75f,
                            backBrightness
                        )
                        putPulsarQuad(
                            forcedEclipseBuffer,
                            frontX,
                            frontY,
                            frontRadius,
                            -orientation,
                            frontR,
                            frontG,
                            frontB,
                            1f,
                            2.75f,
                            frontBrightness
                        )
                        forcedEclipseVertexCount += 12
                    } else {
                        val centerAlpha = if (forcedBinaryShowcase) {
                            0f
                        } else {
                            alpha * (1f - binaryFade * 0.90f)
                        }
                        if (centerAlpha > 0.006f) {
                            putPoint(starBuffer, projectedX, projectedY, pointSize, starRed, starGreen, starBlue, centerAlpha.coerceIn(0f, 1.05f))
                            starVertexCount++
                        }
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
                    }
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
                    val forcedResolvedSystem = i == 0 &&
                        forcedLocalPreviewObject == PreviewObject.RESOLVED_PLANETARY_SYSTEM
                    val orbitScale = if (forcedResolvedSystem) {
                        1.32f
                    } else {
                        0.78f + closeFade * 0.5f
                    }
                    val orbitPx = pointSize * planetOrbit[index] * orbitScale
                    val angle = clock.angle(planetPhase[index], planetSpeed[index])
                    val px = projectedX + cos(angle) * orbitPx * pxToNdcX
                    val py = projectedY + sin(angle) * orbitPx * planetTilt[index] * pxToNdcY
                    val pSize = if (forcedResolvedSystem) {
                        when (p) {
                            0 -> 12f
                            1 -> 17f
                            2 -> 24f
                            else -> 21f
                        }
                    } else {
                        (pointSize * planetSize[index] * (0.56f + closeFade * 0.38f))
                            .coerceIn(0.65f, max(0.9f, pointSize * 0.28f))
                    }
                    val minPlanetBrightness = min(config.planetMinBrightness, config.planetMaxBrightness).coerceIn(0f, 2.0f)
                    val maxPlanetBrightness = max(config.planetMinBrightness, config.planetMaxBrightness).coerceIn(0.05f, 2.0f)
                    val planetDistanceBrightness = minPlanetBrightness + (maxPlanetBrightness - minPlanetBrightness) * closeFade.pow(1.55f)
                    val parentSizeInfluence = (pointSize / 24.0f).coerceIn(0.0f, 1.0f)
                    val parentColorInfluence = (0.2126f * starR[i] + 0.7152f * starG[i] + 0.0722f * starB[i]).coerceIn(0.45f, 1.12f)
                    val parentLight = (0.60f + starLuminosity[i] * 0.28f + parentSizeInfluence * 0.22f) * parentColorInfluence
                    var pAlpha = (closeFade * closeFade * planetDistanceBrightness * parentLight * 0.82f * qualityAlpha).coerceIn(0f, 1.15f)
                    if (forcedResolvedSystem) pAlpha = max(pAlpha, 1.02f * qualityAlpha)
                    val litR = (planetR[index] * 0.82f + starR[i] * 0.18f).coerceIn(0f, 1f)
                    val litG = (planetG[index] * 0.82f + starG[i] * 0.18f).coerceIn(0f, 1f)
                    val litB = (planetB[index] * 0.82f + starB[i] * 0.18f).coerceIn(0f, 1f)
                    val lensedPlanet = applyBlackHoleLensing(px, py, pAlpha)
                    val finalPx = lensedPlanet[0]
                    val finalPy = lensedPlanet[1]
                    pAlpha = lensedPlanet[2] * visualVignette(finalPx, finalPy)
                    if (finalPx > -1.08f && finalPx < 1.08f && finalPy > -1.08f && finalPy < 1.08f && pSize < pointSize) {
                        val bodyType = resolvedPlanetType(p, pCount)
                        val bodySeed = stableBodySeed(i, p, 41)
                        val threshold = minimumResolvedRadiusPx()
                        val detail = resolvedPlanetDetail()
                        val blend = if (detail == ResolvedBodyRenderer.Detail.OFF) 0f else
                            smooth01((pSize * 0.5f - threshold) / 1.2f)
                        val queuedResolved = blend > 0f && resolvedBodyRenderer.queuePlanet(
                            centerX = finalPx,
                            centerY = finalPy,
                            radiusPx = pSize * 0.5f,
                            red = litR,
                            green = litG,
                            blue = litB,
                            alpha = pAlpha,
                            lightDirectionX = projectedX - finalPx,
                            lightDirectionY = projectedY - finalPy,
                            type = bodyType,
                            hasRings = if (forcedResolvedSystem) {
                                p == 2
                            } else {
                                planetHasRings(bodyType, bodySeed)
                            },
                            ringTiltRadians = if (forcedResolvedSystem) {
                                0.09f
                            } else {
                                stableBodySeed(i, p, 53) * (Math.PI * 2.0).toFloat()
                            },
                            seed = bodySeed,
                            detail = detail,
                            minimumResolvedRadiusPx = threshold,
                            coverageAlpha = blend * if (forcedResolvedSystem) {
                                1f
                            } else {
                                (spawnFade * visualVignette(finalPx, finalPy)).coerceIn(0f, 1f)
                            },
                            surfaceBrightness = if (forcedResolvedSystem) 1.05f else pAlpha
                        )
                        if (!queuedResolved || blend < 1f) {
                            val pointAlpha = if (queuedResolved) pAlpha * (1f - blend) else pAlpha
                            putPoint(planetBuffer, finalPx, finalPy, pSize, litR, litG, litB, pointAlpha)
                            planetVertexCount++
                        }
                        visiblePlanetCount++
                    }
                }
            }
        }

        while (starPopulationCeiling > configuredCount && !starQualityEnabled[starPopulationCeiling - 1]) {
            starPopulationCeiling--
        }

        statsVisibleStars = starVertexCount
        statsVisiblePlanets = visiblePlanetCount

        if (trailVertexCount > 0) {
            lineBuffer.flip()
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
            drawLineBuffer(lineBuffer, trailVertexCount)
        }
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        gpu?.draw(dt, config, aspect, FIELD_OF_VIEW, realisticStarCoreWhitening(),
            config.trailsEnabled && !config.reducedMotion && !previewVisualIsolationActive,
            blackHoleProjectedX[0], blackHoleProjectedY[0],
            if (blackHoleLensActive[0]) blackHoleInfluenceRadius[0] else 0f, blackHoleCoreRadius[0])
        if (stellarPhenomenaVertexCount > 0) {
            stellarPhenomenaBuffer.flip()
            drawStellarPhenomenaBuffer(stellarPhenomenaBuffer, stellarPhenomenaVertexCount)
        }
        if (starVertexCount > 0) {
            starBuffer.flip()
            drawPointBuffer(starBuffer, starVertexCount, realisticStarCoreWhitening())
        }
        if (planetVertexCount > 0) {
            planetBuffer.flip()
            drawPointBuffer(planetBuffer, planetVertexCount)
        }
        if (forcedEclipseVertexCount > 0) {
            forcedEclipseBuffer.flip()
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            drawStellarPhenomenaBuffer(forcedEclipseBuffer, forcedEclipseVertexCount)
            // Later renderer passes expect the ordinary additive stellar state.
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        }
    }

    private fun drawDust(dt: Float) {
        statsVisibleDust = 0
        // The legacy dust field is an intentionally additive warp-particle effect.
        // Balanced/Strict use the dark extinction layer in DeepSkyRenderer instead.
        if (config.astronomyStyle != AstronomyStyle.CINEMATIC) return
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
            val alpha = dustAlpha[i] * (0.09f + 0.42f * regions.gas) * (0.55f + close * 1.20f) * spawnFade * farFade * speedVisibility *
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
        if (!AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
            for (i in 0 until MAX_COMETS) {
                cometActive[i] = false
                cometAge[i] = min(cometAge[i], -8f - i * 1.2f)
                cometHostGeneration[i] = 0
            }
            return
        }
        val forcedCometPreview = forcedLocalPreviewObject == PreviewObject.COMET
        if (previewVisualIsolationActive) {
            // Preview frames must contain exactly the labeled subject. Retire every
            // natural/stale comet globally so a detached tail cannot cross another
            // local or deep-sky morphology. Slot zero is reserved for forced COMET.
            val firstSuppressedSlot = if (forcedCometPreview) 1 else 0
            for (i in firstSuppressedSlot until MAX_COMETS) {
                cometActive[i] = false
                cometAge[i] = min(cometAge[i], -8f - i * 1.2f)
                cometHostGeneration[i] = 0
            }
            if (!forcedCometPreview) return
        }
        val frequency = max(
            config.cometFrequency.coerceIn(0f, 1f),
            if (forcedCometPreview) 0.65f else 0f
        )
        if (frequency <= 0.002f) return

        lineBuffer.clear()
        var vertexCount = 0
        var visibleCount = 0
        val physicallyModeled = config.astronomyStyle != AstronomyStyle.CINEMATIC || forcedCometPreview
        for (i in 0 until MAX_COMETS) {
            val cometDt = if (
                i == 0 &&
                forcedCometPreview &&
                previewShowcaseTiming.isHolding(PreviewObject.COMET)
            ) {
                dt * PREVIEW_SHOWCASE_EFFECT_RATE
            } else {
                dt
            }
            cometAge[i] += cometDt
            if (!cometActive[i]) {
                if (cometAge[i] >= 0f) resetComet(i, randomDepth = false)
                continue
            }

            if (physicallyModeled) {
                val host = cometHostIndex[i].coerceIn(0, MAX_FLYBY_SYSTEMS - 1)
                if (
                    cometHostGeneration[i] != flybyGeneration[host] ||
                    !flybyQualityEnabled[host]
                ) {
                    resetComet(i, randomDepth = false)
                    continue
                }
                // A slight inward acceleration curves the dust trajectory while the
                // ion tail remains straight and radial in ResolvedBodyRenderer.
                val relX = cometRelativeX[i]
                val relY = cometRelativeY[i]
                val separation = sqrt(relX * relX + relY * relY).coerceAtLeast(0.08f)
                val acceleration = (0.006f / (separation * separation)).coerceAtMost(0.045f)
                cometRelativeVx[i] -= relX / separation * acceleration * cometDt
                cometRelativeVy[i] -= relY / separation * acceleration * cometDt
                cometRelativeX[i] += cometRelativeVx[i] * cometDt
                cometRelativeY[i] += cometRelativeVy[i] * cometDt
                cometVx[i] = cometRelativeVx[i]
                cometVy[i] = cometRelativeVy[i]
                val hostZ = max(flybyZ[host], FLYBY_NEAR_EXIT_Z)
                cometX[i] = projectX(flybyX[host], hostZ) + cometRelativeX[i]
                cometY[i] = projectY(flybyY[host], hostZ) + cometRelativeY[i]
            } else {
                cometX[i] += cometVx[i] * cometDt
                cometY[i] += cometVy[i] * cometDt
            }
            // Preserve the complete tail bounds before recycling. A conservative
            // margin avoids a tail popping while its coma has already crossed an edge.
            val tailMargin = if (physicallyModeled) cometLength[i] * 1.65f + 0.18f else 0f
            if (
                cometAge[i] >= cometLife[i] ||
                cometX[i] < -1.55f - tailMargin || cometX[i] > 1.55f + tailMargin ||
                cometY[i] < -1.45f - tailMargin || cometY[i] > 1.45f + tailMargin
            ) {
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

            if (physicallyModeled) {
                val host = cometHostIndex[i].coerceIn(0, MAX_FLYBY_SYSTEMS - 1)
                val hostZ = max(flybyZ[host], FLYBY_NEAR_EXIT_Z)
                val hostX = projectX(flybyX[host], hostZ)
                val hostY = projectY(flybyY[host], hostZ)
                val forcedComet = forcedCometPreview
                val cometDetail = if (forcedComet) {
                    ResolvedBodyRenderer.Detail.HIGH
                } else if (
                    config.resolvedBodyDetail == ResolvedBodyDetail.HIGH && runtimeQualityScale >= 0.86f
                ) {
                    ResolvedBodyRenderer.Detail.HIGH
                } else {
                    ResolvedBodyRenderer.Detail.AUTO
                }
                val tailLengthPx = cometLength[i] * min(width, height).toFloat() * 0.50f
                val queued = resolvedBodyRenderer.queueComet(
                    centerX = cometX[i],
                    centerY = cometY[i],
                    comaRadiusPx = if (forcedComet) 7.0f else 2.4f + frequency * 2.8f,
                    tailLengthPx = tailLengthPx,
                    alpha = (alpha * (if (forcedComet) 2.05f else 1.85f))
                        .coerceIn(0f, if (forcedComet) 0.96f else 0.92f),
                    hostDirectionX = hostX - cometX[i],
                    hostDirectionY = hostY - cometY[i],
                    seed = stableBodySeed(host, i, 71),
                    detail = cometDetail
                )
                if (queued) {
                    if (forcedComet) {
                        // Reinforce the physically straight ion tail without adding a
                        // second nucleus. The resolved shader's broad dust plume curves
                        // away from this narrow pale-blue radial spine.
                        val hostPixelX = (hostX - cometX[i]) * width.toFloat()
                        val hostPixelY = (hostY - cometY[i]) * height.toFloat()
                        val hostDistancePx = sqrt(hostPixelX * hostPixelX + hostPixelY * hostPixelY)
                            .coerceAtLeast(0.001f)
                        val ionEndX = cometX[i] - hostPixelX / hostDistancePx * tailLengthPx * 2f / width.toFloat()
                        val ionEndY = cometY[i] - hostPixelY / hostDistancePx * tailLengthPx * 2f / height.toFloat()
                        putLineVertex(lineBuffer, ionEndX, ionEndY, 0.46f, 0.70f, 1.00f, alpha * 0.16f)
                        putLineVertex(lineBuffer, cometX[i], cometY[i], 0.72f, 0.86f, 1.00f, alpha * 0.62f)
                        vertexCount += 2
                    }
                    visibleCount++
                    continue
                }
            }

            putLineVertex(lineBuffer, tailX, tailY, cometR[i], cometG[i], cometB[i], alpha * 0.12f)
            putLineVertex(lineBuffer, cometX[i], cometY[i], cometR[i], cometG[i], cometB[i], alpha)
            vertexCount += 2
            visibleCount++
        }

        statsVisibleComets = visibleCount
        if (vertexCount == 0) return
        lineBuffer.flip()
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        drawLineBuffer(lineBuffer, vertexCount)
    }

    private fun prepareBlackHoles(dt: Float) {
        clearBlackHoleLensCache()
        statsActiveBlackHoles = 0
        statsActiveBlackHoleLenses = 0
        preparedBlackHoleDiskCount = 0
        preparedBlackHoleCoreCount = 0
        if (!AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
            for (i in 0 until MAX_BLACK_HOLES) {
                blackHoleActive[i] = false
                blackHoleAccreting[i] = false
                blackHoleLensActive[i] = false
            }
            return
        }
        val forcedBlackHole = forcedLocalPreviewObject == PreviewObject.BLACK_HOLE
        if (previewVisualIsolationActive && !forcedBlackHole) {
            // A natural lens must not distort or cover the labeled showcase subject.
            // Retire an active route once instead of merely hiding its composite so it
            // cannot snap back into view when Preview All finishes.
            for (i in 0 until MAX_BLACK_HOLES) {
                if (blackHoleActive[i] || blackHoleLensActive[i]) {
                    resetBlackHole(i, randomDepth = true)
                }
                blackHoleActive[i] = false
                blackHoleAccreting[i] = false
                blackHoleLensActive[i] = false
            }
            return
        }
        if ((!config.blackHolesEnabled || config.blackHoleChance <= 0.001f) && !forcedBlackHole) return
        blackHoleCoreBuffer.clear()
        blackHoleDiskBuffer.clear()
        var coreCount = 0
        var diskCount = 0
        val deepObjectMotionScale = when (config.astronomyStyle) {
            AstronomyStyle.CINEMATIC -> 1f
            AstronomyStyle.BALANCED -> 0.18f
            AstronomyStyle.STRICT -> 0.04f
        }

        for (i in 0 until MAX_BLACK_HOLES) {
            val travel = config.flightSpeed * blackHoleSpeed[i] * dt * 0.72f * deepObjectMotionScale
            blackHoleZ[i] -= travel
            blackHoleX[i] += blackHoleDriftX[i] * config.flightSpeed * dt * 0.12f * deepObjectMotionScale
            blackHoleY[i] += blackHoleDriftY[i] * config.flightSpeed * dt * 0.12f * deepObjectMotionScale
            blackHoleRot[i] = wrapAngle(blackHoleRot[i] + blackHoleSpin[i] * dt * 0.35f * deepObjectMotionScale)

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

            // An isolated black hole has no luminous surface. Its only visible effect
            // is the already-populated lensing field; disks belong to accreting systems.
            if (config.astronomyStyle != AstronomyStyle.CINEMATIC && !blackHoleAccreting[i]) {
                continue
            }

            // One analytic quad produces a continuous optically thin disk and lensed
            // far-side arcs. The fixed opaque core is composited after it.
            val visibility = smooth01(((1.95f - blackHoleZ[i]) / 1.45f).coerceIn(0f, 1f))
                .coerceAtLeast(if (forcedBlackHole) 0.90f else 0.32f) * edgeLensFade
            val diskQuadRadiusPx = coreSizePx * (if (forcedBlackHole) 1.62f else 1.48f)
            putPulsarQuad(
                blackHoleDiskBuffer,
                projectedX,
                projectedY,
                diskQuadRadiusPx,
                clock.angle(blackHoleRot[i], blackHoleSpin[i] * 0.06f),
                1f,
                1f,
                1f,
                visibility.coerceIn(0f, 1f),
                if (forcedBlackHole) 3.25f else 3.0f,
                blackHoleTilt[i]
            )
            diskCount += 6

            // Outer shadow + event horizon. Drawn after disk so the center stays black.
            putPoint(
                blackHoleCoreBuffer,
                projectedX,
                projectedY,
                coreSizePx * (if (forcedBlackHole) 1.44f else 1.35f),
                0f,
                0f,
                0f,
                (if (forcedBlackHole) 0.72f else 0.46f) * edgeLensFade
            )
            coreCount++
            putPoint(blackHoleCoreBuffer, projectedX, projectedY, coreSizePx * 0.92f, 0f, 0f, 0f, edgeLensFade)
            coreCount++
        }

        preparedBlackHoleDiskCount = diskCount
        preparedBlackHoleCoreCount = coreCount
    }

    private fun compositeBlackHoles() {
        val diskCount = preparedBlackHoleDiskCount
        val coreCount = preparedBlackHoleCoreCount
        if (diskCount > 0) {
            blackHoleDiskBuffer.flip()
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
            drawStellarPhenomenaBuffer(blackHoleDiskBuffer, diskCount)
        }
        if (coreCount > 0) {
            blackHoleCoreBuffer.flip()
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            drawPointBuffer(blackHoleCoreBuffer, coreCount)
        }
        preparedBlackHoleDiskCount = 0
        preparedBlackHoleCoreCount = 0
    }

    private fun prepareNebulas(dt: Float) {
        statsVisibleNebulas = 0
        nebulaBuffer.clear()
        if (config.backgroundBrightness == 0f || !config.nebulasEnabled || config.nebulaCount <= 0) {
            nebulaQualityFade.fill(0f)
            nebulaBuffer.flip()
            return
        }
        val count = effectiveNebulaCount()
        val clouds = volume
        val lobes = if (clouds == null) 1f + (NEBULA_LOBES - 1) * scaledQualityFraction(0.54f) else 1f
        val lobeCount = kotlin.math.ceil(lobes).toInt()
        val motion = config.nebulaMotion.coerceIn(0f, 1f)
        val realismMotionScale = when (config.astronomyStyle) {
            AstronomyStyle.CINEMATIC -> 1f
            AstronomyStyle.BALANCED -> 0.12f
            AstronomyStyle.STRICT -> 0.025f
        }
        val nebulaMotionSpeed = config.flightSpeed * (0.36f + motion * 1.18f) * realismMotionScale
        val paletteIntensity = config.nebulaPaletteIntensity.coerceIn(0.35f, 1.35f) * 0.81f
        val gasLight = 0.14f + 0.86f * regions.gas

        for (i in 0 until MAX_NEBULAS) {
            nebulaQualityFade[i] = NebulaFlight.adjustPopulation(nebulaQualityFade[i], i < count, dt)
            if (nebulaQualityFade[i] <= 0f) continue
            val travel = nebulaMotionSpeed * dt * NebulaFlight.travelScale(nebulaZ[i])
            val zStep = travel * nebulaSpeed[i]
            nebulaZ[i] -= zStep
            val depthDriftScale = (nebulaZ[i] / 1.20f).coerceIn(0.18f, 1f)
            nebulaX[i] += nebulaDriftX[i] * travel * depthDriftScale
            nebulaY[i] += nebulaDriftY[i] * travel * depthDriftScale
            // Keep the emitting gas fixed in cloud space. Camera motion and
            // changing sight lines provide parallax without scrolling through noise.
            nebulaSpawnFade[i] = NebulaFlight.advanceFade(nebulaSpawnFade[i], dt, zStep)

            if (nebulaZ[i] <= 0.14f) {
                resetNebula(i, randomDepth = false)
                continue
            }

            val displayZ = nebulaZ[i]
            val projectedX = projectX(nebulaX[i], displayZ)
            val projectedY = projectY(nebulaY[i], displayZ)

            val distanceProgress = ((3.10f - displayZ) / 2.92f).coerceIn(0f, 1f)
            val entry = NebulaFlight.entryLight(nebulaSpawnFade[i], displayZ)
            val nearFade = smooth01(((displayZ - 0.18f) / 0.48f).coerceIn(0f, 1f))
            val edgeMeasure = max(abs(projectedX), abs(projectedY))
            val edgeFade = (1f - smooth01(((edgeMeasure - 1.10f) / 0.62f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
            val fullFade = entry * nearFade * edgeFade * smooth01(nebulaQualityFade[i])
            if (fullFade <= 0.0015f) continue

            val closeBoost = distanceProgress.pow(0.74f) * nearFade
            val approachDiffuse = (1f - nearFade)
            val softSize = (nebulaSize[i] / (displayZ * 0.84f)).coerceIn(0.08f, 1.72f) * (0.94f + approachDiffuse * 0.10f)
            val alphaBase = (0.063f * gasLight * config.backgroundBrightness * config.nebulaBrightness * (0.70f + closeBoost * 1.22f) / displayZ.pow(0.08f) * fullFade).coerceIn(0f, 0.46f)
            if (alphaBase <= 0.0015f) continue

            val w = softSize * if (clouds == null) 1f else 1.38f * nebulaSpread[i]
            val h = w * nebulaFlattening[i]
            if (projectedX + w * 1.35f < -1.28f || projectedX - w * 1.35f > 1.28f || projectedY + h * 1.35f < -1.28f || projectedY - h * 1.35f > 1.28f) {
                continue
            }

            val uvScale = if (clouds == null) nebulaDetail[i] else 0f
            val uBase = nebulaUvX[i]
            val vBase = nebulaUvY[i]
            val nebulaRed = intensifiedColor(nebulaR[i], paletteIntensity)
            val nebulaGreen = intensifiedColor(nebulaG[i], paletteIntensity)
            val nebulaBlue = intensifiedColor(nebulaB[i], paletteIntensity)
            val vignette = visualVignette(projectedX, projectedY)

            putNebulaQuad(nebulaBuffer, projectedX, projectedY, w, h, nebulaRed, nebulaGreen, nebulaBlue, alphaBase * (0.72f + nearFade * 0.10f) * vignette, uBase, vBase, uvScale)
            statsVisibleNebulas++

            for (lobe in 1 until lobeCount) {
                val angle = nebulaRot[i] + lobe * 1.43f
                val wobble = sin(nebulaRot[i] + lobe * 2.11f)
                val offset = softSize * (0.10f + 0.045f * lobe) * 0.85f * nebulaSpread[i]
                val lx = projectedX + cos(angle) * offset * 0.72f
                val ly = projectedY + sin(angle) * offset * 0.48f
                val lw = w * (0.30f + 0.055f * lobe) * (0.86f + closeBoost * 0.08f + approachDiffuse * 0.04f)
                val lh = h * (0.26f + 0.045f * ((lobe + 2) % 4)) * (0.86f + closeBoost * 0.08f + approachDiffuse * 0.04f)
                val tintWarm = if (lobe % 2 == 0) 1.06f else 0.92f
                val tintCool = if (lobe % 3 == 0) 1.10f else 0.96f
                val lr = (nebulaRed * tintWarm + wobble * 0.035f).coerceIn(0f, 1f)
                val lg = (nebulaGreen * (0.96f + wobble * 0.030f)).coerceIn(0f, 1f)
                val lb = (nebulaBlue * tintCool - wobble * 0.025f).coerceIn(0f, 1f)
                // Fade the last compatibility layer instead of rounding it on or off.
                val la = alphaBase * smooth01(lobes - lobe) *
                    (0.54f - lobe * 0.040f).coerceAtLeast(0.24f) * visualVignette(lx, ly)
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
            }
        }

        // Use a separate palette slot so a background cloud recycling cannot
        // change the color of an arm filament halfway through the crossing.
        for (cloud in galaxyLayer.armField.clouds) {
            if (cloud.alpha <= 0.0015f) continue
            val slot = MAX_NEBULAS
            selectNebulaColor(slot, cloud.color)
            if (config.palette == StarfieldPrefs.PALETTE_NATURAL && cloud.color == 1) {
                setNebulaColor(slot, 1.0f, 0.32f, 0.54f)
            }
            putNebulaQuad(
                nebulaBuffer, cloud.cx, cloud.cy, cloud.w, cloud.h,
                intensifiedColor(nebulaR[slot], paletteIntensity),
                intensifiedColor(nebulaG[slot], paletteIntensity),
                intensifiedColor(nebulaB[slot], paletteIntensity),
                cloud.alpha, cloud.u, cloud.v, if (clouds == null) 1f else 0f
            )
            statsVisibleNebulas++
        }
        nebulaBuffer.flip()
    }

    private fun drawNebulas(half: Boolean) {
        val vertexCount = nebulaBuffer.limit() / NEBULA_FLOATS
        if (vertexCount == 0) return
        val clouds = volume
        // These clouds emit light. Thin areas should show the stars and galaxies behind them.
        GLES20.glBlendFunc(if (clouds == null) GLES20.GL_SRC_ALPHA else GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glUseProgram(nebulaProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        if (clouds == null) GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, nebulaTexture)
        else clouds.bind(half)
        GLES20.glUniform1i(nebulaTextureHandle, 0)
        val stride = NEBULA_FLOATS * FLOAT_SIZE_BYTES
        nebulaBuffer.position(8)
        GLES20.glVertexAttribPointer(nebulaNoiseHandle, 2, GLES20.GL_FLOAT, false, stride, nebulaBuffer)
        GLES20.glEnableVertexAttribArray(nebulaNoiseHandle)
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
        GLES20.glDisableVertexAttribArray(nebulaNoiseHandle)
        GLES20.glDisableVertexAttribArray(nebulaColorHandle)
        nebulaBuffer.position(0)
        if (clouds == null) GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0) else clouds.unbind()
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

    private fun drawPointBuffer(buffer: FloatBuffer, vertexCount: Int, whiteCore: Float = 0f) {
        GLES20.glUseProgram(starProgram)
        GLES20.glUniform1f(starWhiteCoreHandle, whiteCore.coerceIn(0f, 1f))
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

    private fun typeBrightness(type: Int) = when (type) {
        TYPE_NEUTRON -> 0.42f
        TYPE_BROWN_DWARF -> 0.60f
        TYPE_RED_GIANT -> 1.08f
        TYPE_BLUE_GIANT -> 1.12f
        else -> 1f
    }

    private fun realisticStarCoreWhitening(): Float = when (config.astronomyStyle) {
        AstronomyStyle.CINEMATIC -> 0f
        AstronomyStyle.BALANCED -> 0.62f
        AstronomyStyle.STRICT -> 0.72f
    }

    private fun drawPulsarBuffer(buffer: FloatBuffer, vertexCount: Int) {
        GLES20.glUseProgram(pulsarProgram)
        val stride = PULSAR_FLOATS * FLOAT_SIZE_BYTES
        buffer.position(0)
        GLES20.glVertexAttribPointer(pulsarPositionHandle, 2, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(pulsarPositionHandle)
        buffer.position(2)
        GLES20.glVertexAttribPointer(pulsarUvHandle, 2, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(pulsarUvHandle)
        buffer.position(4)
        GLES20.glVertexAttribPointer(pulsarColorHandle, 4, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(pulsarColorHandle)
        buffer.position(8)
        GLES20.glVertexAttribPointer(pulsarParamsHandle, 2, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(pulsarParamsHandle)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
        GLES20.glDisableVertexAttribArray(pulsarPositionHandle)
        GLES20.glDisableVertexAttribArray(pulsarUvHandle)
        GLES20.glDisableVertexAttribArray(pulsarColorHandle)
        GLES20.glDisableVertexAttribArray(pulsarParamsHandle)
        buffer.position(0)
    }

    private fun drawStellarPhenomenaBuffer(buffer: FloatBuffer, vertexCount: Int) {
        if (
            !AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED ||
            stellarPhenomenaProgram == 0 ||
            vertexCount <= 0
        ) {
            return
        }
        GLES20.glUseProgram(stellarPhenomenaProgram)
        val stride = PULSAR_FLOATS * FLOAT_SIZE_BYTES
        buffer.position(0)
        GLES20.glVertexAttribPointer(stellarPhenomenaPositionHandle, 2, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(stellarPhenomenaPositionHandle)
        buffer.position(2)
        GLES20.glVertexAttribPointer(stellarPhenomenaUvHandle, 2, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(stellarPhenomenaUvHandle)
        buffer.position(4)
        GLES20.glVertexAttribPointer(stellarPhenomenaColorHandle, 4, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(stellarPhenomenaColorHandle)
        buffer.position(8)
        GLES20.glVertexAttribPointer(stellarPhenomenaParamsHandle, 2, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glEnableVertexAttribArray(stellarPhenomenaParamsHandle)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
        GLES20.glDisableVertexAttribArray(stellarPhenomenaPositionHandle)
        GLES20.glDisableVertexAttribArray(stellarPhenomenaUvHandle)
        GLES20.glDisableVertexAttribArray(stellarPhenomenaColorHandle)
        GLES20.glDisableVertexAttribArray(stellarPhenomenaParamsHandle)
        buffer.position(0)
    }

    private fun resetScenePopulation() {
        val replayForcedSupernova = forcedSupernovaPrepared
        val replayForcedPulsar = forcedPulsarPrepared
        val replayForcedObject = forcedActivePreviewObject
        resetClusters()
        val configuredStars = regions.starTarget(effectiveStarCount())
        starPopulationCeiling = configuredStars
        for (i in 0 until maxStars) {
            if (i < configuredStars) resetStar(i, randomDepth = true)
            starQualityEnabled[i] = i < configuredStars
            starQualityFade[i] = if (starQualityEnabled[i]) 1f else 0f
        }
        val configuredFlybys = regions.systemTarget(activeFlybySystemCount())
        flybyPopulationCeiling = configuredFlybys
        for (i in 0 until MAX_FLYBY_SYSTEMS) {
            resetFlybySystem(i, randomDepth = true)
            flybyQualityEnabled[i] = i < configuredFlybys
            flybyQualityFade[i] = if (flybyQualityEnabled[i]) 1f else 0f
        }
        for (i in 0 until MAX_DUST) resetDust(i, randomDepth = true)
        val configuredClouds = effectiveNebulaCount()
        for (i in 0 until MAX_NEBULAS) {
            resetNebula(i, randomDepth = true)
            nebulaQualityFade[i] = if (i < configuredClouds) 1f else 0f
        }
        for (i in 0 until MAX_BLACK_HOLES) resetBlackHole(i, randomDepth = true)
        for (i in 0 until MAX_COMETS) resetComet(i, randomDepth = true)
        populationInitialized = true
        if (replayForcedSupernova) prepareForcedSupernovaFlyby()
        if (replayForcedPulsar) prepareForcedPulsarFlyby()
        if (
            replayForcedObject != null &&
            replayForcedObject != PreviewObject.SUPERNOVA &&
            replayForcedObject != PreviewObject.PULSAR &&
            AstronomyFeatureGate.isPreviewEnabled(replayForcedObject)
        ) {
            prepareForcedPreviewObject(replayForcedObject)
        }
    }

    private fun prepareForcedSupernovaFlyby() {
        clearPulsarFlyby(scheduleNext = true)
        val keepDeadline = forcedSupernovaPrepared && forcedSupernovaDeadlineNs > 0L
        val i = 0
        clearSupernova()
        resetFlybySystem(i, randomDepth = false)
        val z = 0.62f
        val screenX = -0.18f
        val screenY = 0.14f
        flybyZ[i] = z
        flybyX[i] = screenX * z * aspect * FIELD_OF_VIEW
        flybyY[i] = screenY * z * FIELD_OF_VIEW
        // Keep the test progenitor visible for about 1.45 seconds at every user speed,
        // so the star and the blast read as one continuous event.
        flybySpeed[i] = (0.12f / (config.flightSpeed.coerceAtLeast(0.01f) * 0.74f * 1.45f))
            .coerceIn(0.18f, 1.85f)
        flybyDriftX[i] = 0f
        flybyDriftY[i] = 0f
        flybyType[i] = TYPE_BLUE_GIANT
        setFlybyStarColor(i, 0.70f, 0.86f, 1.00f, 1.48f)
        flybyBaseSize[i] = randomRange(1.12f, 1.38f) * sqrt(starVisualRadiusMultiplier(TYPE_BLUE_GIANT))
        flybySupernovaArmed[i] = true
        flybySupernovaTriggerZ[i] = 0.50f
        flybyPlanetCount[i] = 0
        resetFlybyPlanets(i)
        flybySpawnFade[i] = 1f
        flybyScreenExitActive[i] = false
        flybyQualityEnabled[i] = true
        flybyQualityFade[i] = 1f
        flybyPopulationCeiling = max(flybyPopulationCeiling, i + 1)
        supernovaCooldownSeconds = 0f
        forcedSupernovaPrepared = true
        if (!keepDeadline) {
            forcedSupernovaDeadlineNs = System.nanoTime() + FORCED_SUPERNOVA_DEADLINE_NS
        }
    }

    private fun prepareForcedPulsarFlyby() {
        clearSupernova()
        // Every explicit request and pre-presentation resize gets a fresh route.
        // Reusing the tail of an older event can consume a test after it is gone.
        clearPulsarFlyby(scheduleNext = false)
        startPulsarFlyby(forced = true)
        forcedPulsarPrepared = true
    }

    private fun prepareForcedPreviewObject(previewObject: PreviewObject) {
        if (!AstronomyFeatureGate.isPreviewEnabled(previewObject)) {
            clearForcedObjectPreview()
            if (forcedActivePreviewObject == previewObject) {
                forcedActivePreviewObject = null
            }
            if (forcedPreviewObjectAwaitingPresentation == previewObject) {
                forcedPreviewObjectAwaitingPresentation = null
            }
            return
        }
        forcedActivePreviewObject = previewObject
        forcedLocalPreviewObject = previewObject
        forcedLocalPreviewAgeSeconds = 0f
        val deepSkyOwned = when (previewObject) {
            PreviewObject.OPEN_CLUSTER,
            PreviewObject.GLOBULAR_CLUSTER,
            PreviewObject.SPIRAL_GALAXY,
            PreviewObject.EDGE_ON_GALAXY,
            PreviewObject.ELLIPTICAL_GALAXY,
            PreviewObject.SUPERNOVA_REMNANT,
            PreviewObject.PROTOSTAR_DISK,
            PreviewObject.RUNAWAY_STAR_BOW_SHOCK,
            PreviewObject.WOLF_RAYET_BINARY,
            PreviewObject.ASTEROID,
            PreviewObject.ROGUE_PLANET,
            PreviewObject.GALAXY_SCALE_LENS -> true
            else -> false
        }
        deepSkyRenderer.forcePreview(if (deepSkyOwned) previewObject else null)
        when (previewObject) {
            PreviewObject.PLANETARY_NEBULA,
            PreviewObject.CLASSICAL_NOVA,
            PreviewObject.RED_DWARF_FLARE,
            PreviewObject.ECLIPSING_BINARY,
            PreviewObject.RESOLVED_PLANETARY_SYSTEM -> prepareForcedStarPreview(previewObject)
            PreviewObject.COMET -> prepareForcedCometPreview()
            PreviewObject.BLACK_HOLE -> prepareForcedBlackHolePreview()
            PreviewObject.SUPERNOVA,
            PreviewObject.PULSAR -> Unit
            else -> {
                // DeepSkyRenderer owns the remaining distant/foreground morphologies.
                // Its force-preview hook is invoked from the integrated background pass.
            }
        }
        Log.i(TAG, "preview_object prepared type=${previewObject.preferenceValue}")
    }

    private fun clearForcedObjectPreview() {
        deepSkyRenderer.forcePreview(null)
        forcedLocalPreviewObject = null
        forcedLocalPreviewAgeSeconds = 0f
    }

    private fun retireActiveForcedPreview() {
        val activeObject = forcedActivePreviewObject ?: forcedLocalPreviewObject
        if (activeObject != null) {
            retireForcedPreviewObject(activeObject)
        } else {
            clearForcedObjectPreview()
        }
    }

    /** Removes every persistent artifact owned by a completed forced preview. */
    private fun retireForcedPreviewObject(previewObject: PreviewObject) {
        when (previewObject) {
            PreviewObject.SUPERNOVA -> {
                clearSupernova()
                forcedSupernovaPrepared = false
                forcedSupernovaAwaitingPresentation = false
                forcedSupernovaDeadlineNs = 0L
                flybySupernovaArmed[0] = false
                resetFlybySystem(0, randomDepth = true)
            }
            PreviewObject.PULSAR -> {
                clearPulsarFlyby(scheduleNext = false)
                pulsarFlybyCooldownSeconds = PULSAR_MIN_COOLDOWN_SECONDS
                forcedPulsarPrepared = false
                forcedPulsarAwaitingPresentation = false
            }
            PreviewObject.PLANETARY_NEBULA,
            PreviewObject.CLASSICAL_NOVA,
            PreviewObject.RED_DWARF_FLARE,
            PreviewObject.ECLIPSING_BINARY,
            PreviewObject.RESOLVED_PLANETARY_SYSTEM -> {
                resetStar(0, randomDepth = true)
                starQualityEnabled[0] = effectiveStarCount() > 0
                starQualityFade[0] = if (starQualityEnabled[0]) 1f else 0f
            }
            PreviewObject.COMET -> {
                for (i in 0 until MAX_COMETS) {
                    cometActive[i] = false
                    cometAge[i] = -8f - i * 1.2f
                    cometHostGeneration[i] = 0
                }
                resetFlybySystem(0, randomDepth = true)
            }
            PreviewObject.BLACK_HOLE -> {
                resetBlackHole(0, randomDepth = true)
                blackHoleActive[0] = false
                blackHoleAccreting[0] = false
                blackHoleLensActive[0] = false
            }
            else -> Unit
        }
        deepSkyRenderer.forcePreview(null)
        if (forcedLocalPreviewObject == previewObject) {
            forcedLocalPreviewObject = null
            forcedLocalPreviewAgeSeconds = 0f
        }
        if (forcedActivePreviewObject == previewObject) {
            forcedActivePreviewObject = null
        }
    }

    private fun prepareForcedStarPreview(previewObject: PreviewObject) {
        val i = 0
        resetStar(i, randomDepth = false)
        starZ[i] = when (previewObject) {
            PreviewObject.RESOLVED_PLANETARY_SYSTEM -> 0.076f
            PreviewObject.ECLIPSING_BINARY -> 0.095f
            PreviewObject.CLASSICAL_NOVA -> 0.120f
            PreviewObject.RED_DWARF_FLARE -> 0.150f
            else -> 0.18f
        }
        starX[i] = -0.06f * starZ[i] * aspect * FIELD_OF_VIEW
        starY[i] = 0.20f * starZ[i] * FIELD_OF_VIEW
        starSpeed[i] = 0f
        starDriftX[i] = 0f
        starDriftY[i] = 0f
        starSpawnFade[i] = 1f
        starScreenExitActive[i] = false
        starQualityEnabled[i] = true
        starQualityFade[i] = 1f
        starPopulationCeiling = max(starPopulationCeiling, 1)
        starFlareArmed[i] = false
        starFlareAge[i] = -1f
        starNovaArmed[i] = false
        starNovaAge[i] = -1f
        starPlanetaryNebula[i] = false
        starEclipsingBinary[i] = false
        starIsBinary[i] = false
        starIsSystem[i] = false
        planetCount[i] = 0

        when (previewObject) {
            PreviewObject.PLANETARY_NEBULA -> {
                starType[i] = TYPE_WHITE_DWARF
                setStarColor(i, 0.96f, 0.99f, 1f)
                starLuminosity[i] = 0.68f
                starBaseSize[i] = 1.05f
                starPlanetaryNebula[i] = true
                starPlanetaryNebulaAxis[i] = 0.62f
                starPlanetaryNebulaShape[i] = 0.72f
                starPlanetaryNebulaHue[i] = 0.28f
            }
            PreviewObject.CLASSICAL_NOVA -> {
                starType[i] = TYPE_WHITE_DWARF
                setStarColor(i, 0.97f, 0.99f, 1f)
                starLuminosity[i] = 0.92f
                starBaseSize[i] = 1.70f
                starIsBinary[i] = true
                resetBinaryForStar(i)
                binarySeparation[i] = 1.58f
                binaryPhase[i] = 0.28f - clock.angle(0f, 0.34f)
                binarySpeed[i] = 0.34f
                binaryMassRatio[i] = 0.64f
                binaryCompanionSize[i] = 0.70f
                binaryCompanionLuminosity[i] = 0.74f
                binaryTilt[i] = 0.52f
                binaryOrbitAngle[i] = 0.34f
                binaryEccentricity[i] = 0.94f
                binaryR[i] = 1.00f
                binaryG[i] = 0.78f
                binaryB[i] = 0.58f
                starNovaAge[i] = 0.42f
                starNovaDuration[i] = 10.0f
            }
            PreviewObject.RED_DWARF_FLARE -> {
                starType[i] = TYPE_RED_DWARF
                setStarColor(i, 1f, 0.30f, 0.16f)
                starLuminosity[i] = 0.72f
                starBaseSize[i] = 3.30f
                starFlareAge[i] = 0.45f
                starFlareDuration[i] = 9.0f
                starFlareAxis[i] = 0.42f
            }
            PreviewObject.ECLIPSING_BINARY -> {
                starType[i] = TYPE_WARM_WHITE
                setStarColor(i, 1f, 0.97f, 0.91f)
                starLuminosity[i] = 0.96f
                starBaseSize[i] = 2.70f
                starIsBinary[i] = true
                resetBinaryForStar(i)
                starEclipsingBinary[i] = true
                binarySeparation[i] = 1.95f
                binaryTilt[i] = 0.06f
                binaryEccentricity[i] = 1.0f
                binarySpeed[i] = 0.50f
                // Start with two clearly resolved photospheres, then reach the first
                // conjunction about two seconds into Preview All's extended hold.
                binaryPhase[i] = Math.PI.toFloat() * 0.5f - 0.98f -
                    clock.angle(0f, binarySpeed[i])
                binaryMassRatio[i] = 0.82f
                binaryCompanionSize[i] = 0.82f
                binaryCompanionLuminosity[i] = 0.86f
                binaryOrbitAngle[i] = 0.18f
                binaryR[i] = 0.78f
                binaryG[i] = 0.90f
                binaryB[i] = 1.00f
            }
            PreviewObject.RESOLVED_PLANETARY_SYSTEM -> {
                starType[i] = TYPE_YELLOW_ORANGE
                setStarColor(i, 1f, 0.93f, 0.82f)
                starLuminosity[i] = 0.92f
                starBaseSize[i] = 2.95f
                starIsSystem[i] = true
                planetCount[i] = MAX_PLANETS_PER_SYSTEM
                resetPlanetsForStar(i)
                for (p in 0 until MAX_PLANETS_PER_SYSTEM) {
                    val index = i * MAX_PLANETS_PER_SYSTEM + p
                    planetOrbit[index] = when (p) {
                        0 -> 1.38f
                        1 -> 1.96f
                        2 -> 2.68f
                        else -> 3.48f
                    }
                    planetPhase[index] = when (p) {
                        0 -> 0.18f
                        1 -> 2.02f
                        2 -> 3.72f
                        else -> 5.28f
                    }
                    planetSpeed[index] = when (p) {
                        0 -> 0.62f
                        1 -> 0.40f
                        2 -> 0.27f
                        else -> 0.19f
                    }
                    planetPhase[index] -= clock.angle(0f, planetSpeed[index])
                    planetSize[index] = when (p) {
                        0 -> 0.36f
                        1 -> 0.46f
                        2 -> 0.68f
                        else -> 0.56f
                    }
                    planetTilt[index] = 0.46f + p * 0.006f
                    when (p) {
                        0 -> setPlanetColor(index, 0.48f, 0.46f, 0.42f)
                        1 -> setPlanetColor(index, 0.64f, 0.36f, 0.25f)
                        2 -> setPlanetColor(index, 0.82f, 0.70f, 0.52f)
                        else -> setPlanetColor(index, 0.49f, 0.68f, 0.74f)
                    }
                }
            }
            else -> Unit
        }
    }

    private fun prepareForcedCometPreview() {
        val i = 0
        for (other in 1 until MAX_COMETS) {
            cometActive[other] = false
            cometAge[other] = -8f - other * 1.2f
            cometHostGeneration[other] = 0
        }

        // Give the showcase comet one deterministic, planet-free host. Resetting the
        // full slot first also invalidates any stale natural comet/planet relationship.
        resetFlybySystem(0, randomDepth = false)
        val hostZ = 0.64f
        flybyZ[0] = hostZ
        flybyX[0] = -0.40f * hostZ * aspect * FIELD_OF_VIEW
        flybyY[0] = -0.02f * hostZ * FIELD_OF_VIEW
        flybySpeed[0] = 0f
        flybyDriftX[0] = 0f
        flybyDriftY[0] = 0f
        flybySpawnFade[0] = 1f
        flybyQualityEnabled[0] = true
        flybyQualityFade[0] = 1f
        flybyScreenExitActive[0] = false
        flybyType[0] = TYPE_WARM_WHITE
        setFlybyStarColor(0, 1f, 0.94f, 0.82f, 0.78f)
        flybyBaseSize[0] = 0.92f * sqrt(starVisualRadiusMultiplier(TYPE_WARM_WHITE))
        flybySupernovaArmed[0] = false
        flybyPlanetCount[0] = 0
        resetFlybyPlanets(0)
        flybyPopulationCeiling = max(flybyPopulationCeiling, 1)

        cometActive[i] = true
        cometX[i] = 0.34f
        cometY[i] = 0.20f
        cometVx[i] = 0.018f
        cometVy[i] = 0.004f
        cometLength[i] = 0.66f
        cometAge[i] = 2.0f
        cometLife[i] = 16f
        cometAlpha[i] = 0.46f
        cometR[i] = 0.96f
        cometG[i] = 0.89f
        cometB[i] = 0.74f
        cometHostIndex[i] = 0
        cometHostGeneration[i] = flybyGeneration[0]
        cometRelativeX[i] = 0.74f
        cometRelativeY[i] = 0.22f
        cometRelativeVx[i] = cometVx[i]
        cometRelativeVy[i] = cometVy[i]
    }

    private fun prepareForcedBlackHolePreview() {
        val i = 0
        blackHoleActive[i] = true
        blackHoleAccreting[i] = true
        blackHoleZ[i] = 0.92f
        blackHoleX[i] = 0.08f * blackHoleZ[i] * aspect * FIELD_OF_VIEW
        blackHoleY[i] = 0.20f * blackHoleZ[i] * FIELD_OF_VIEW
        blackHoleSize[i] = 0.22f
        blackHoleSpeed[i] = 0f
        blackHoleDriftX[i] = 0f
        blackHoleDriftY[i] = 0f
        blackHoleTilt[i] = 0.58f
        blackHoleDiskHue[i] = 0.42f
        blackHoleRot[i] = 0.12f
        blackHoleSpin[i] = 0f
        rendererAgeSeconds = max(rendererAgeSeconds, BLACK_HOLE_STARTUP_DELAY_SECONDS)
    }

    private fun recycleOrRetireStar(i: Int, targetCount: Int) {
        if (i < targetCount) {
            resetStar(i, randomDepth = false)
        } else {
            starQualityEnabled[i] = false
            starQualityFade[i] = 0f
            starScreenExitActive[i] = false
        }
    }

    private fun recycleOrRetireFlybySystem(i: Int, targetCount: Int) {
        if (i < targetCount) {
            resetFlybySystem(i, randomDepth = false)
        } else {
            flybyQualityEnabled[i] = false
            flybyQualityFade[i] = 0f
            flybyScreenExitActive[i] = false
        }
    }

    private fun resetClusters() {
        for (i in 0 until MAX_CLUSTERS) {
            // Distribute associations around the whole sky, with irregular spacing.
            val angle = i * 2.399963f + randomRange(-0.36f, 0.36f)
            val radius = randomRange(0.21f, 0.90f)
            clusterCenterX[i] = cos(angle) * radius + centeredNoise() * 0.10f
            clusterCenterY[i] = sin(angle) * radius + centeredNoise() * 0.10f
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
        blackHoleAccreting[i] = when (config.astronomyStyle) {
            AstronomyStyle.CINEMATIC -> true
            AstronomyStyle.BALANCED -> random.nextFloat() < (0.18f + config.foregroundEncounterFrequency * 0.20f)
            AstronomyStyle.STRICT -> random.nextFloat() < (0.07f + config.foregroundEncounterFrequency * 0.08f)
        }
    }

    private fun resetFlybySystem(i: Int, randomDepth: Boolean) {
        flybyGeneration[i] = if (flybyGeneration[i] == Int.MAX_VALUE) 1 else flybyGeneration[i] + 1
        val z = if (randomDepth) randomRange(0.46f, 3.75f) else randomRange(2.20f, 4.35f)
        val bandAngle = if (config.galacticPlaneStrength > 0.01f && regions.armStrength > 0f) regions.bandAngle else -0.24f
        val closeRoute = random.nextFloat() < 0.78f
        val routeWidth = if (closeRoute) randomRange(0.10f, 0.42f) else randomRange(0.42f, 0.92f)
        val along = centeredNoise() * routeWidth * (0.96f + config.galacticPlaneStrength * 0.36f)
        val offset = centeredNoise() * routeWidth * (0.42f - config.galacticPlaneStrength * 0.12f).coerceIn(0.20f, 0.42f)
        val planeAligned = config.galacticPlaneStrength > 0.01f && regions.armStrength > 0f
        var screenX = (along * cos(bandAngle) - offset * sin(bandAngle)) * if (planeAligned) min(1f, 1f / aspect) else 1f
        var screenY = (along * sin(bandAngle) + offset * cos(bandAngle)) * if (planeAligned) min(1f, aspect) else 1f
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
        flybySpawnFade[i] = if (randomDepth) randomRange(0.45f, 1.0f) else 0f
        flybyScreenExitActive[i] = false
        flybyScreenExitDirectionX[i] = 0f
        flybyScreenExitDirectionY[i] = 0f
        flybyScreenExitSpeed[i] = 0f
        setFlybyStarColor(i)
        flybyBaseSize[i] = weightedFlybySize() * sqrt(starVisualRadiusMultiplier(flybyType[i]))
        flybySupernovaArmed[i] = random.nextFloat() < supernovaPassChance(flybyType[i])
        flybySupernovaTriggerZ[i] = randomRange(0.44f, 0.62f)
        // During the event the source is replaced by a blinding blast. Suppressing
        // dependents on the tiny set of armed progenitors avoids planets/orbit guides
        // visibly popping away on the trigger frame.
        flybyPlanetCount[i] = if (flybySupernovaArmed[i]) {
            0
        } else {
            2 + random.nextInt(MAX_FLYBY_PLANETS - 1)
        }
        resetFlybyPlanets(i)
    }

    private fun weightedFlybySize(): Float {
        val roll = random.nextFloat()
        return when {
            roll < 0.58f -> randomRange(0.76f, 0.96f)
            roll < 0.86f -> randomRange(0.96f, 1.12f)
            roll < 0.97f -> randomRange(1.12f, 1.30f)
            else -> randomRange(1.30f, 1.48f)
        }
    }

    private fun resetFlybyPlanets(starIndex: Int) {
        val count = flybyPlanetCount[starIndex]
        val realisticOrbits = config.astronomyStyle != AstronomyStyle.CINEMATIC
        val sharedPlaneTilt = if (realisticOrbits) {
            if (random.nextFloat() < 0.22f) randomRange(0.18f, 0.42f) else randomRange(0.46f, 1.00f)
        } else {
            0f
        }
        val progradeDirection = if (realisticOrbits && random.nextBoolean()) 1f else -1f
        val systemOrbitRate = if (realisticOrbits) randomRange(0.72f, 1.12f) else 0f
        for (p in 0 until MAX_FLYBY_PLANETS) {
            val index = starIndex * MAX_FLYBY_PLANETS + p
            if (p < count) {
                flybyPlanetOrbit[index] = randomRange(0.86f + p * 0.34f, 1.28f + p * 0.48f)
                flybyPlanetPhase[index] = randomRange(0f, (Math.PI * 2.0).toFloat())
                flybyPlanetSpeed[index] = if (realisticOrbits) {
                    AstronomySceneRules.orbitSpeed(flybyPlanetOrbit[index], systemOrbitRate, progradeDirection)
                } else {
                    randomRange(-1.15f, 1.15f).let { if (abs(it) < 0.24f) it + 0.36f else it }
                }
                flybyPlanetSize[index] = randomRange(0.085f, 0.235f)
                flybyPlanetTilt[index] = if (realisticOrbits) {
                    AstronomySceneRules.orbitalPlaneTilt(
                        sharedPlaneTilt,
                        randomRange(-0.035f, 0.035f),
                        0.12f
                    )
                } else {
                    if (random.nextFloat() < 0.22f) randomRange(0.18f, 0.42f) else randomRange(0.46f, 1.00f)
                }
                if (config.astronomyStyle == AstronomyStyle.CINEMATIC) {
                    setFlybyPlanetColor(index)
                } else {
                    setAccurateFlybyPlanetColor(index, resolvedPlanetType(p, count))
                }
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
        randomStarSpawnScreenPosition()
        val screenX = spawnPoint[0]
        val screenY = spawnPoint[1]
        starZ[i] = z
        starX[i] = screenX * z * aspect * FIELD_OF_VIEW
        starY[i] = screenY * z * FIELD_OF_VIEW
        starSpeed[i] = randomRange(0.58f, 1.48f)
        val driftStrength = if (random.nextFloat() < 0.86f) randomRange(0.010f, 0.044f) else randomRange(0.044f, 0.088f)
        val driftAngle = randomRange(0f, (Math.PI * 2.0).toFloat())
        starDriftX[i] = cos(driftAngle) * driftStrength
        starDriftY[i] = sin(driftAngle) * driftStrength
        starSpawnFade[i] = if (randomDepth) randomRange(0.72f, 1.0f) else 0f
        starScreenExitActive[i] = false
        starScreenExitDirectionX[i] = 0f
        starScreenExitDirectionY[i] = 0f
        starScreenExitSpeed[i] = 0f
        setNaturalStarColor(i)
        starBaseSize[i] = weightedStarSize() * starVisualRadiusMultiplier(starType[i])
        starPulsePhase[i] = randomRange(0f, (Math.PI * 2.0).toFloat())
        val minimumVisibleLuminosity = if (
            config.astronomyStyle != AstronomyStyle.CINEMATIC && starType[i] == TYPE_BROWN_DWARF
        ) {
            0.01f
        } else {
            0.16f
        }
        starLuminosity[i] = (starLuminosity[i] * apparentLuminosityMultiplier())
            .coerceIn(minimumVisibleLuminosity, 2.55f)

        val planetaryNebulaCandidate =
            starType[i] == TYPE_WHITE_DWARF &&
                random.nextFloat() < PLANETARY_NEBULA_CHANCE_PER_WHITE_DWARF * transientRarityScale()
        starPlanetaryNebula[i] =
            planetaryNebulaCandidate && AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED
        starPlanetaryNebulaAxis[i] = randomRange(0f, (Math.PI * 2.0).toFloat())
        starPlanetaryNebulaShape[i] = random.nextFloat()
        starPlanetaryNebulaHue[i] = random.nextFloat()
        starFlareArmed[i] = false
        starFlareAge[i] = -1f
        starFlareDuration[i] = randomRange(0.8f, 1.6f)
        starFlareTriggerZ[i] = randomRange(0.36f, 0.68f)
        starFlareAxis[i] = randomRange(0f, (Math.PI * 2.0).toFloat())
        starNovaArmed[i] = false
        starNovaAge[i] = -1f
        starNovaDuration[i] = randomRange(2.8f, 4.2f)
        starNovaTriggerZ[i] = randomRange(0.55f, 0.82f)
        starEclipsingBinary[i] = false

        val closeRoute = abs(screenX) < 0.30f && abs(screenY) < 0.30f
        val localChance = 0.10f + 0.90f * regions.activity
        // Keep the preview slot and stars with close encounters or individual effects on the CPU.
        gpuStars?.reset(i, i != 0 && !closeRoute && !starPlanetaryNebula[i], z, starSpeed[i])
        if (starType[i] == TYPE_NEUTRON) {
            starIsBinary[i] = closeRoute && random.nextFloat() < (config.binaryChance * 0.55f).coerceIn(0f, 0.24f) * localChance
            starIsSystem[i] = false
        } else {
            starIsBinary[i] = closeRoute && random.nextFloat() < (config.binaryChance * 1.75f).coerceIn(0f, 0.72f) * localChance
            starIsSystem[i] = !starIsBinary[i] && closeRoute && random.nextFloat() < (config.systemChance * 1.75f).coerceIn(0f, 0.65f) * localChance
        }
        planetCount[i] = if (starIsSystem[i]) 2 + random.nextInt(3) else 0
        if (starIsSystem[i]) resetPlanetsForStar(i)
        if (starIsBinary[i]) {
            resetBinaryForStar(i)
            val eclipsingCandidate = random.nextFloat() < ECLIPSING_BINARY_CHANCE
            if (eclipsingCandidate) {
                val eclipseTilt = randomRange(0.10f, 0.25f)
                val eclipseEccentricity = randomRange(0.92f, 1.00f)
                if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
                    starEclipsingBinary[i] = true
                    binaryTilt[i] = eclipseTilt
                    binaryEccentricity[i] = eclipseEccentricity
                }
            }
        }
        starFlareArmed[i] =
            starType[i] == TYPE_RED_DWARF &&
                closeRoute &&
                random.nextFloat() < RED_DWARF_FLARE_CHANCE_PER_CLOSE_PASS * transientRarityScale() &&
                AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED
        starNovaArmed[i] =
                starType[i] == TYPE_WHITE_DWARF &&
                starIsBinary[i] &&
                !planetaryNebulaCandidate &&
                random.nextFloat() < CLASSICAL_NOVA_CHANCE_PER_WHITE_DWARF_BINARY * transientRarityScale() &&
                AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED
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
        val realisticOrbits = config.astronomyStyle != AstronomyStyle.CINEMATIC
        val sharedPlaneTilt = if (realisticOrbits) {
            if (random.nextFloat() < 0.24f) randomRange(0.12f, 0.35f) else randomRange(0.38f, 1.00f)
        } else {
            0f
        }
        val progradeDirection = if (realisticOrbits && random.nextBoolean()) 1f else -1f
        val systemOrbitRate = if (realisticOrbits) randomRange(0.74f, 1.18f) else 0f
        for (p in 0 until MAX_PLANETS_PER_SYSTEM) {
            val index = starIndex * MAX_PLANETS_PER_SYSTEM + p
            if (p < count) {
                planetOrbit[index] = randomRange(0.95f + p * 0.35f, 1.42f + p * 0.44f)
                planetPhase[index] = randomRange(0f, (Math.PI * 2.0).toFloat())
                planetSpeed[index] = if (realisticOrbits) {
                    AstronomySceneRules.orbitSpeed(planetOrbit[index], systemOrbitRate, progradeDirection)
                } else {
                    randomRange(-1.30f, 1.30f).let { if (abs(it) < 0.25f) it + 0.35f else it }
                }
                planetSize[index] = randomRange(0.10f, 0.24f)
                planetTilt[index] = if (realisticOrbits) {
                    AstronomySceneRules.orbitalPlaneTilt(
                        sharedPlaneTilt,
                        randomRange(-0.035f, 0.035f),
                        0.10f
                    )
                } else {
                    if (random.nextFloat() < 0.24f) randomRange(0.12f, 0.35f) else randomRange(0.38f, 1.00f)
                }
                if (config.astronomyStyle == AstronomyStyle.CINEMATIC) {
                    setPlanetColor(index)
                } else {
                    setAccuratePlanetColor(index, resolvedPlanetType(p, count))
                }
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
        nebulaFlattening[i] = randomRange(0.46f, 0.76f)
        val driftAngle = randomRange(0f, (Math.PI * 2.0).toFloat())
        val driftAmount = randomRange(0.008f, 0.042f)
        nebulaDriftX[i] = cos(driftAngle) * driftAmount
        nebulaDriftY[i] = sin(driftAngle) * driftAmount
        nebulaSpawnFade[i] = if (randomDepth) randomRange(0.62f, 1.0f) else 0f
        nebulaUvX[i] = random.nextFloat()
        nebulaUvY[i] = random.nextFloat()
        nebulaDetail[i] = randomRange(0.80f, 1.25f)
        nebulaSpread[i] = randomRange(0.94f, 1.15f)
        selectNebulaColor(i, random.nextInt(5))
    }

    private fun resetComet(i: Int, randomDepth: Boolean) {
        val frequency = max(
            config.cometFrequency.coerceIn(0f, 1f),
            if (forcedLocalPreviewObject == PreviewObject.COMET) 0.65f else 0f
        )
        val active = frequency > 0.002f && random.nextFloat() < (0.08f + frequency * 0.58f).coerceIn(0.08f, 0.66f)
        cometActive[i] = active
        val physicallyModeled = config.astronomyStyle != AstronomyStyle.CINEMATIC ||
            forcedLocalPreviewObject == PreviewObject.COMET

        if (!physicallyModeled) {
            // Keep the original cinematic generator and its random sequence intact.
            cometLife[i] = randomRange(1.0f, 2.25f)
            cometLength[i] = randomRange(0.18f, 0.46f) * (0.72f + frequency * 0.55f)
            cometAlpha[i] = randomRange(0.18f, 0.44f)
            cometHostIndex[i] = 0
            cometHostGeneration[i] = 0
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
            return
        }

        // A physical comet belongs to one live stellar system. Its screen position is
        // host-relative, so forward flight moves the system coherently and recycling
        // the host invalidates the child rather than snapping its tail elsewhere.
        cometLife[i] = randomRange(3.2f, 7.8f)
        cometLength[i] = randomRange(0.18f, 0.42f) * (0.72f + frequency * 0.48f)
        cometAlpha[i] = randomRange(0.20f, 0.42f)
        val cometHostCount = activeFlybySystemCount().coerceIn(1, MAX_FLYBY_SYSTEMS)
        val host = AstronomySceneRules.hostIndex(random.nextFloat(), cometHostCount)
        cometHostIndex[i] = host
        cometHostGeneration[i] = flybyGeneration[host]
        val orbitalAngle = randomRange(0f, (Math.PI * 2.0).toFloat())
        val orbitalRadius = randomRange(0.20f, 0.54f)
        val prograde = if (random.nextBoolean()) 1f else -1f
        val tangentSpeed = randomRange(0.045f, 0.13f) * prograde
        val radialSpeed = randomRange(-0.035f, 0.012f)
        val radialX = cos(orbitalAngle)
        val radialY = sin(orbitalAngle)
        cometRelativeX[i] = radialX * orbitalRadius
        cometRelativeY[i] = radialY * orbitalRadius * 0.68f
        cometRelativeVx[i] = -radialY * tangentSpeed + radialX * radialSpeed
        cometRelativeVy[i] = radialX * tangentSpeed * 0.68f + radialY * radialSpeed
        cometVx[i] = cometRelativeVx[i]
        cometVy[i] = cometRelativeVy[i]
        val hostZ = max(flybyZ[host], FLYBY_NEAR_EXIT_Z)
        cometX[i] = projectX(flybyX[host], hostZ) + cometRelativeX[i]
        cometY[i] = projectY(flybyY[host], hostZ) + cometRelativeY[i]
        cometAge[i] = if (active) {
            if (randomDepth) randomRange(0f, cometLife[i] * 0.55f) else 0f
        } else {
            -randomRange(0.6f, 7.5f / (frequency + 0.12f))
        }
        setCometColor(i)
    }

    private fun setNaturalStarColor(i: Int) {
        if (config.astronomyStyle != AstronomyStyle.CINEMATIC) {
            setRealisticStarColor(i, AstronomySceneRules.balancedDistantStar(random.nextFloat()))
            return
        }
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

    private fun selectNebulaColor(i: Int, color: Int) {
        when (config.palette) {
            StarfieldPrefs.PALETTE_AURORA -> when (color) {
                0 -> setNebulaColor(i, 0.22f, 0.94f, 0.84f)
                1 -> setNebulaColor(i, 0.32f, 0.66f, 1.00f)
                2 -> setNebulaColor(i, 0.58f, 0.38f, 1.00f)
                3 -> setNebulaColor(i, 0.68f, 1.00f, 0.62f)
                else -> setNebulaColor(i, 0.36f, 0.88f, 1.00f)
            }
            StarfieldPrefs.PALETTE_MAGENTA -> when (color) {
                0 -> setNebulaColor(i, 0.96f, 0.32f, 0.84f)
                1 -> setNebulaColor(i, 0.76f, 0.28f, 1.00f)
                2 -> setNebulaColor(i, 1.00f, 0.42f, 0.42f)
                3 -> setNebulaColor(i, 0.92f, 0.62f, 1.00f)
                else -> setNebulaColor(i, 1.00f, 0.56f, 0.74f)
            }
            StarfieldPrefs.PALETTE_DEEP_SPACE -> when (color) {
                0 -> setNebulaColor(i, 0.28f, 0.42f, 1.00f)
                1 -> setNebulaColor(i, 0.18f, 0.76f, 0.92f)
                2 -> setNebulaColor(i, 0.54f, 0.46f, 1.00f)
                3 -> setNebulaColor(i, 0.44f, 0.70f, 1.00f)
                else -> setNebulaColor(i, 0.66f, 0.78f, 1.00f)
            }
            else -> when (color) {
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

    private fun setAccuratePlanetColor(i: Int, type: ResolvedBodyRenderer.PlanetType) {
        val variant = random.nextInt(3)
        when (type) {
            ResolvedBodyRenderer.PlanetType.ROCKY -> when (variant) {
                0 -> setPlanetColor(i, 0.46f, 0.44f, 0.40f)
                1 -> setPlanetColor(i, 0.61f, 0.48f, 0.31f)
                else -> setPlanetColor(i, 0.56f, 0.31f, 0.24f)
            }
            ResolvedBodyRenderer.PlanetType.GAS_GIANT -> when (variant) {
                0 -> setPlanetColor(i, 0.82f, 0.74f, 0.59f)
                1 -> setPlanetColor(i, 0.72f, 0.58f, 0.42f)
                else -> setPlanetColor(i, 0.67f, 0.47f, 0.31f)
            }
            ResolvedBodyRenderer.PlanetType.ICE_GIANT -> when (variant) {
                0 -> setPlanetColor(i, 0.51f, 0.69f, 0.73f)
                1 -> setPlanetColor(i, 0.43f, 0.59f, 0.67f)
                else -> setPlanetColor(i, 0.61f, 0.73f, 0.75f)
            }
        }
    }

    private fun setFlybyStarColor(i: Int) {
        if (config.astronomyStyle != AstronomyStyle.CINEMATIC) {
            val stellarClass = if (config.astronomyStyle == AstronomyStyle.STRICT) {
                AstronomySceneRules.strictNearbyStar(random.nextFloat())
            } else {
                AstronomySceneRules.balancedNearbyStar(random.nextFloat())
            }
            setRealisticFlybyStarColor(i, stellarClass)
            return
        }
        val jitter = randomRange(-0.035f, 0.035f)
        val roll = random.nextFloat()
        when {
            roll < 0.26f -> {
                flybyType[i] = TYPE_WARM_WHITE
                setFlybyStarColor(i, 1.00f, 0.95f + jitter, 0.82f + jitter, randomRange(0.70f, 1.02f))
            }
            roll < 0.46f -> {
                flybyType[i] = TYPE_YELLOW_ORANGE
                setFlybyStarColor(i, 1.00f, 0.82f + jitter, 0.54f + jitter, randomRange(0.66f, 1.05f))
            }
            roll < 0.62f -> {
                flybyType[i] = TYPE_ORANGE_RED
                setFlybyStarColor(i, 1.00f, 0.56f + jitter, 0.34f + jitter, randomRange(0.60f, 0.96f))
            }
            roll < 0.78f -> {
                flybyType[i] = TYPE_BLUE_WHITE
                setFlybyStarColor(i, 0.82f + jitter, 0.92f + jitter, 1.00f, randomRange(0.82f, 1.22f))
            }
            roll < 0.90f -> {
                flybyType[i] = TYPE_HOT_BLUE
                setFlybyStarColor(i, 0.60f + jitter, 0.78f + jitter, 1.00f, randomRange(0.92f, 1.35f))
            }
            roll < 0.97f -> {
                flybyType[i] = TYPE_RED_GIANT
                setFlybyStarColor(i, 1.00f, 0.42f + jitter, 0.30f + jitter, randomRange(1.00f, 1.45f))
            }
            else -> {
                flybyType[i] = TYPE_BLUE_GIANT
                setFlybyStarColor(i, 0.76f + jitter, 0.90f + jitter, 1.00f, randomRange(1.12f, 1.58f))
            }
        }
    }

    private fun setFlybyStarColor(i: Int, r: Float, g: Float, b: Float, luminosity: Float) {
        flybyR[i] = r.coerceIn(0f, 1f)
        flybyG[i] = g.coerceIn(0f, 1f)
        flybyB[i] = b.coerceIn(0f, 1f)
        val minimumLuminosity = if (config.astronomyStyle == AstronomyStyle.CINEMATIC) 0.35f else 0.02f
        flybyLuminosity[i] = luminosity.coerceIn(minimumLuminosity, 1.70f)
    }

    private fun setRealisticStarColor(i: Int, stellarClass: AstronomySceneRules.StellarClass) {
        val jitter = randomRange(-0.018f, 0.018f)
        when (stellarClass) {
            AstronomySceneRules.StellarClass.WARM_WHITE -> {
                starType[i] = TYPE_WARM_WHITE
                setStarColor(i, 1f, 0.97f + jitter, 0.91f + jitter)
                starLuminosity[i] = randomRange(0.72f, 1.00f)
            }
            AstronomySceneRules.StellarClass.YELLOW_ORANGE -> {
                starType[i] = TYPE_YELLOW_ORANGE
                setStarColor(i, 1f, 0.91f + jitter, 0.78f + jitter)
                starLuminosity[i] = randomRange(0.56f, 0.88f)
            }
            AstronomySceneRules.StellarClass.ORANGE_RED -> {
                starType[i] = TYPE_ORANGE_RED
                setStarColor(i, 1f, 0.79f + jitter, 0.67f + jitter)
                starLuminosity[i] = randomRange(0.40f, 0.72f)
            }
            AstronomySceneRules.StellarClass.RED_DWARF -> {
                starType[i] = TYPE_RED_DWARF
                setStarColor(i, 1f, 0.67f + jitter, 0.57f + jitter)
                starLuminosity[i] = randomRange(0.12f, 0.36f)
            }
            AstronomySceneRules.StellarClass.BLUE_WHITE -> {
                starType[i] = TYPE_BLUE_WHITE
                setStarColor(i, 0.90f + jitter, 0.95f + jitter, 1f)
                starLuminosity[i] = randomRange(0.90f, 1.22f)
            }
            AstronomySceneRules.StellarClass.HOT_BLUE -> {
                starType[i] = TYPE_HOT_BLUE
                setStarColor(i, 0.82f + jitter, 0.91f + jitter, 1f)
                starLuminosity[i] = randomRange(1.00f, 1.38f)
            }
            AstronomySceneRules.StellarClass.WHITE_DWARF -> {
                starType[i] = TYPE_WHITE_DWARF
                setStarColor(i, 0.96f + jitter, 0.99f, 1f)
                starLuminosity[i] = randomRange(0.72f, 1.02f)
            }
            AstronomySceneRules.StellarClass.RED_GIANT -> {
                starType[i] = TYPE_RED_GIANT
                setStarColor(i, 1f, 0.76f + jitter, 0.65f + jitter)
                starLuminosity[i] = randomRange(1.00f, 1.36f)
            }
            AstronomySceneRules.StellarClass.BLUE_GIANT -> {
                starType[i] = TYPE_BLUE_GIANT
                setStarColor(i, 0.84f + jitter, 0.92f + jitter, 1f)
                starLuminosity[i] = randomRange(1.15f, 1.55f)
            }
            AstronomySceneRules.StellarClass.BROWN_DWARF -> {
                starType[i] = TYPE_BROWN_DWARF
                setStarColor(i, 0.42f, 0.33f + jitter, 0.28f + jitter)
                starLuminosity[i] = randomRange(0.02f, 0.06f)
            }
            AstronomySceneRules.StellarClass.NEUTRON -> {
                starType[i] = TYPE_NEUTRON
                setStarColor(i, 0.95f + jitter, 0.98f + jitter, 1f)
                starLuminosity[i] = randomRange(0.92f, 1.28f)
            }
        }
    }

    private fun setRealisticFlybyStarColor(i: Int, stellarClass: AstronomySceneRules.StellarClass) {
        val jitter = randomRange(-0.018f, 0.018f)
        when (stellarClass) {
            AstronomySceneRules.StellarClass.WARM_WHITE -> {
                flybyType[i] = TYPE_WARM_WHITE
                setFlybyStarColor(i, 1f, 0.97f + jitter, 0.91f + jitter, randomRange(0.68f, 0.96f))
            }
            AstronomySceneRules.StellarClass.YELLOW_ORANGE -> {
                flybyType[i] = TYPE_YELLOW_ORANGE
                setFlybyStarColor(i, 1f, 0.91f + jitter, 0.78f + jitter, randomRange(0.56f, 0.86f))
            }
            AstronomySceneRules.StellarClass.ORANGE_RED -> {
                flybyType[i] = TYPE_ORANGE_RED
                setFlybyStarColor(i, 1f, 0.79f + jitter, 0.67f + jitter, randomRange(0.42f, 0.72f))
            }
            AstronomySceneRules.StellarClass.RED_DWARF -> {
                flybyType[i] = TYPE_RED_DWARF
                setFlybyStarColor(i, 1f, 0.67f + jitter, 0.57f + jitter, randomRange(0.26f, 0.52f))
            }
            AstronomySceneRules.StellarClass.BLUE_WHITE -> {
                flybyType[i] = TYPE_BLUE_WHITE
                setFlybyStarColor(i, 0.90f + jitter, 0.95f + jitter, 1f, randomRange(0.86f, 1.18f))
            }
            AstronomySceneRules.StellarClass.HOT_BLUE -> {
                flybyType[i] = TYPE_HOT_BLUE
                setFlybyStarColor(i, 0.82f + jitter, 0.91f + jitter, 1f, randomRange(0.96f, 1.34f))
            }
            AstronomySceneRules.StellarClass.WHITE_DWARF -> {
                flybyType[i] = TYPE_WHITE_DWARF
                setFlybyStarColor(i, 0.96f + jitter, 0.99f, 1f, randomRange(0.68f, 0.98f))
            }
            AstronomySceneRules.StellarClass.RED_GIANT -> {
                flybyType[i] = TYPE_RED_GIANT
                setFlybyStarColor(i, 1f, 0.76f + jitter, 0.65f + jitter, randomRange(0.98f, 1.34f))
            }
            AstronomySceneRules.StellarClass.BLUE_GIANT -> {
                flybyType[i] = TYPE_BLUE_GIANT
                setFlybyStarColor(i, 0.84f + jitter, 0.92f + jitter, 1f, randomRange(1.12f, 1.50f))
            }
            AstronomySceneRules.StellarClass.BROWN_DWARF -> {
                flybyType[i] = TYPE_BROWN_DWARF
                setFlybyStarColor(i, 0.42f, 0.33f + jitter, 0.28f + jitter, randomRange(0.02f, 0.06f))
            }
            AstronomySceneRules.StellarClass.NEUTRON -> {
                flybyType[i] = TYPE_NEUTRON
                setFlybyStarColor(i, 0.95f + jitter, 0.98f + jitter, 1f, randomRange(0.90f, 1.24f))
            }
        }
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

    private fun setAccurateFlybyPlanetColor(i: Int, type: ResolvedBodyRenderer.PlanetType) {
        val variant = random.nextInt(3)
        when (type) {
            ResolvedBodyRenderer.PlanetType.ROCKY -> when (variant) {
                0 -> setFlybyPlanetColor(i, 0.46f, 0.44f, 0.40f)
                1 -> setFlybyPlanetColor(i, 0.61f, 0.48f, 0.31f)
                else -> setFlybyPlanetColor(i, 0.56f, 0.31f, 0.24f)
            }
            ResolvedBodyRenderer.PlanetType.GAS_GIANT -> when (variant) {
                0 -> setFlybyPlanetColor(i, 0.82f, 0.74f, 0.59f)
                1 -> setFlybyPlanetColor(i, 0.72f, 0.58f, 0.42f)
                else -> setFlybyPlanetColor(i, 0.67f, 0.47f, 0.31f)
            }
            ResolvedBodyRenderer.PlanetType.ICE_GIANT -> when (variant) {
                0 -> setFlybyPlanetColor(i, 0.51f, 0.69f, 0.73f)
                1 -> setFlybyPlanetColor(i, 0.43f, 0.59f, 0.67f)
                else -> setFlybyPlanetColor(i, 0.61f, 0.73f, 0.75f)
            }
        }
    }

    private fun setFlybyPlanetColor(i: Int, r: Float, g: Float, b: Float) {
        flybyPlanetR[i] = r.coerceIn(0f, 1f)
        flybyPlanetG[i] = g.coerceIn(0f, 1f)
        flybyPlanetB[i] = b.coerceIn(0f, 1f)
    }

    private val spawnPoint = FloatArray(2)

    private fun setSpawn(x: Float, y: Float) {
        spawnPoint[0] = x
        spawnPoint[1] = y
    }

    private fun randomStarSpawnScreenPosition() {
        val clusterAmount = config.clusterAmount.coerceIn(0f, 1f)
        val useCluster = clusterAmount > 0.01f &&
            random.nextFloat() < (0.10f + clusterAmount * 0.56f) * (0.08f + 0.92f * regions.gas)
        if (useCluster) {
            val idx = random.nextInt(MAX_CLUSTERS)
            val width = clusterWidth[idx] * (1.18f - clusterAmount * 0.42f)
            val x = clusterCenterX[idx] + centeredNoise() * width
            val y = clusterCenterY[idx] + centeredNoise() * width * 0.72f
            if (x > -1.08f && x < 1.08f && y > -1.08f && y < 1.08f) {
                return setSpawn(x, y)
            }
        }

        val band = (config.galacticPlaneStrength * (0.12f + 1.73f * regions.gas)).coerceIn(0f, 1f)
        val useBand = band > 0.01f && random.nextFloat() < band * 0.75f
        if (useBand) {
            val angle = regions.bandAngle
            val along = randomRange(-1.42f, 1.42f)
            val bandWidth = 0.10f + (1f - band) * 0.34f
            val offset = centeredNoise() * bandWidth + randomRange(-0.045f, 0.045f)
            val x = (along * cos(angle) - offset * sin(angle)) * min(1f, 1f / aspect)
            val y = (along * sin(angle) + offset * cos(angle)) * min(1f, aspect)
            if (x > -1.10f && x < 1.10f && y > -1.10f && y < 1.10f) {
                return setSpawn(x, y)
            }
        }
        setSpawn(randomRange(-1.08f, 1.08f), randomRange(-1.08f, 1.08f))
    }

    private fun apparentLuminosityMultiplier(): Float {
        val roll = random.nextFloat()
        return when {
            roll < 0.84f -> randomRange(0.26f, 0.72f)   // most stars are tiny/dim
            roll < 0.97f -> randomRange(0.72f, 1.12f)   // normal visible stars
            roll < 0.996f -> randomRange(1.12f, 1.62f)  // uncommon bright stars
            else -> randomRange(1.72f, 2.55f)           // rare standout stars/giants
        }
    }

    private fun weightedStarSize(): Float {
        val roll = random.nextFloat()
        return when {
            roll < 0.74f -> randomRange(0.54f, 0.70f)
            roll < 0.93f -> randomRange(0.70f, 0.84f)
            roll < 0.988f -> randomRange(0.84f, 1.02f)
            else -> randomRange(1.02f, 1.22f)
        }
    }

    private fun starVisualRadiusMultiplier(type: Int): Float {
        // Literal radii span from roughly 20 km neutron stars to giants tens or
        // hundreds of solar radii. A power curve preserves the ordering while
        // compressing that impossible screen-space range into readable sprites.
        val approximateSolarRadii = when (type) {
            TYPE_WARM_WHITE -> 1.30f
            TYPE_YELLOW_ORANGE -> 1.00f
            TYPE_ORANGE_RED -> 0.80f
            TYPE_RED_DWARF -> 0.30f
            TYPE_BLUE_WHITE -> 2.40f
            TYPE_HOT_BLUE -> 6.00f
            TYPE_WHITE_DWARF -> 0.009f
            TYPE_RED_GIANT -> 40.0f
            TYPE_BLUE_GIANT -> 12.0f
            TYPE_BROWN_DWARF -> 0.10f
            TYPE_NEUTRON -> 0.00003f
            else -> 1.0f
        }
        return approximateSolarRadii.pow(0.35f).coerceIn(0.18f, 4.0f)
    }

    private fun supernovaPassChance(type: Int): Float {
        // The literal chance during a seconds-long encounter is effectively zero.
        // These type-weighted, time-compressed odds combine to about 0.05% of all
        // flybys with the current visible color mix (roughly one in 2,000 passes).
        return when (type) {
            TYPE_BLUE_GIANT -> 0.00450f
            TYPE_RED_GIANT -> 0.00350f // Only the massive red-supergiant subset.
            TYPE_HOT_BLUE -> 0.00055f
            TYPE_BLUE_WHITE -> 0.00035f // Rare stripped massive-star binary proxy.
            else -> 0f
        }
    }

    private fun transientRarityScale(): Float =
        AstronomySceneRules.transientRarityScale(config.astronomyStyle)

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

    private fun screenExitComplete(
        x: Float,
        y: Float,
        trailX: Float,
        trailY: Float,
        contentExtentX: Float,
        contentExtentY: Float
    ): Boolean {
        return (x - contentExtentX > 1f && trailX > 1f) ||
            (x + contentExtentX < -1f && trailX < -1f) ||
            (y - contentExtentY > 1f && trailY > 1f) ||
            (y + contentExtentY < -1f && trailY < -1f)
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

    private fun putSupernovaQuad(
        buffer: FloatBuffer,
        centerX: Float,
        centerY: Float,
        radiusPx: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float
    ) {
        val radiusX = radiusPx * 2f / width.toFloat()
        val radiusY = radiusPx * 2f / height.toFloat()
        val left = centerX - radiusX
        val right = centerX + radiusX
        val bottom = centerY - radiusY
        val top = centerY + radiusY

        putSupernovaVertex(buffer, left, bottom, 0f, 0f, r, g, b, a)
        putSupernovaVertex(buffer, right, bottom, 1f, 0f, r, g, b, a)
        putSupernovaVertex(buffer, right, top, 1f, 1f, r, g, b, a)
        putSupernovaVertex(buffer, left, bottom, 0f, 0f, r, g, b, a)
        putSupernovaVertex(buffer, right, top, 1f, 1f, r, g, b, a)
        putSupernovaVertex(buffer, left, top, 0f, 1f, r, g, b, a)
    }

    private fun putSupernovaVertex(
        buffer: FloatBuffer,
        x: Float,
        y: Float,
        u: Float,
        v: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float
    ) {
        buffer.put(x)
        buffer.put(y)
        buffer.put(u)
        buffer.put(v)
        buffer.put(r)
        buffer.put(g)
        buffer.put(b)
        buffer.put(a)
    }

    private fun putPulsarQuad(
        buffer: FloatBuffer,
        centerX: Float,
        centerY: Float,
        radiusPx: Float,
        rotation: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
        paramX: Float,
        paramY: Float
    ) {
        val c = cos(rotation)
        val s = sin(rotation)
        putPulsarVertex(buffer, centerX, centerY, -radiusPx, -radiusPx, 0f, 0f, c, s, r, g, b, a, paramX, paramY)
        putPulsarVertex(buffer, centerX, centerY, radiusPx, -radiusPx, 1f, 0f, c, s, r, g, b, a, paramX, paramY)
        putPulsarVertex(buffer, centerX, centerY, radiusPx, radiusPx, 1f, 1f, c, s, r, g, b, a, paramX, paramY)
        putPulsarVertex(buffer, centerX, centerY, -radiusPx, -radiusPx, 0f, 0f, c, s, r, g, b, a, paramX, paramY)
        putPulsarVertex(buffer, centerX, centerY, radiusPx, radiusPx, 1f, 1f, c, s, r, g, b, a, paramX, paramY)
        putPulsarVertex(buffer, centerX, centerY, -radiusPx, radiusPx, 0f, 1f, c, s, r, g, b, a, paramX, paramY)
    }

    private fun putPulsarVertex(
        buffer: FloatBuffer,
        centerX: Float,
        centerY: Float,
        localX: Float,
        localY: Float,
        u: Float,
        v: Float,
        rotationCos: Float,
        rotationSin: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
        paramX: Float,
        paramY: Float
    ) {
        val rotatedX = localX * rotationCos - localY * rotationSin
        val rotatedY = localX * rotationSin + localY * rotationCos
        buffer.put(centerX + rotatedX * 2f / width.toFloat())
        buffer.put(centerY + rotatedY * 2f / height.toFloat())
        buffer.put(u)
        buffer.put(v)
        buffer.put(r)
        buffer.put(g)
        buffer.put(b)
        buffer.put(a)
        buffer.put(paramX)
        buffer.put(paramY)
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
        // Keep the mask local. Offset and scale only the repeating noise texture.
        putNebulaVertex(buffer, x0, y0, 0f, 0f, r, g, b, a, uOffset, vOffset)
        putNebulaVertex(buffer, x1, y0, 1f, 0f, r, g, b, a, uOffset + uvScale, vOffset)
        putNebulaVertex(buffer, x1, y1, 1f, 1f, r, g, b, a, uOffset + uvScale, vOffset + uvScale)
        putNebulaVertex(buffer, x0, y0, 0f, 0f, r, g, b, a, uOffset, vOffset)
        putNebulaVertex(buffer, x1, y1, 1f, 1f, r, g, b, a, uOffset + uvScale, vOffset + uvScale)
        putNebulaVertex(buffer, x0, y1, 0f, 1f, r, g, b, a, uOffset, vOffset + uvScale)
    }

    private fun putNebulaVertex(
        buffer: FloatBuffer, x: Float, y: Float, u: Float, v: Float,
        r: Float, g: Float, b: Float, a: Float, noiseU: Float, noiseV: Float
    ) {
        buffer.put(x).put(y).put(u).put(v)
        buffer.put(r).put(g).put(b).put(a)
        buffer.put(noiseU).put(noiseV)
    }

    private fun smooth01(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun eclipsingBinaryLightFactor(i: Int): Float {
        if (!AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) return 1f
        if (!starEclipsingBinary[i] || !starIsBinary[i]) return 1f
        val forcedShowcase = i == 0 &&
            forcedLocalPreviewObject == PreviewObject.ECLIPSING_BINARY
        val angle = clock.angle(binaryPhase[i], binarySpeed[i])
        val projectedAlignment = abs(cos(angle))
        val eclipseWidth = if (forcedShowcase) {
            0.34f
        } else {
            (0.18f + (0.25f - binaryTilt[i]).coerceAtLeast(0f) * 0.45f)
                .coerceIn(0.18f, 0.26f)
        }
        val overlap = smooth01(((eclipseWidth - projectedAlignment) / eclipseWidth).coerceIn(0f, 1f))
        val eclipseDepth = if (forcedShowcase) {
            if (sin(angle) >= 0f) 0.82f else 0.52f
        } else if (sin(angle) >= 0f) {
            0.46f
        } else {
            0.22f
        }
        return 1f - overlap * eclipseDepth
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
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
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
}
