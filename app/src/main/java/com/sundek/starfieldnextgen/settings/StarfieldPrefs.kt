package com.sundek.starfieldnextgen.settings

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.roundToInt

enum class AstronomyStyle(val preferenceValue: String) {
    CINEMATIC("cinematic"),
    BALANCED("balanced"),
    STRICT("strict");

    companion object {
        fun fromPreference(value: String?): AstronomyStyle =
            entries.firstOrNull { it.preferenceValue == value } ?: CINEMATIC
    }
}

enum class ResolvedBodyDetail(val preferenceValue: String) {
    OFF("off"),
    AUTO("auto"),
    HIGH("high");

    companion object {
        fun fromPreference(value: String?): ResolvedBodyDetail =
            entries.firstOrNull { it.preferenceValue == value } ?: OFF
    }
}

enum class PreviewObject(
    val preferenceValue: String,
    val displayLabel: String
) {
    SUPERNOVA("supernova", "Supernova"),
    PULSAR("pulsar", "Pulsar"),
    PLANETARY_NEBULA("planetary_nebula", "Planetary nebula"),
    CLASSICAL_NOVA("classical_nova", "Classical nova"),
    RED_DWARF_FLARE("red_dwarf_flare", "Red-dwarf flare"),
    ECLIPSING_BINARY("eclipsing_binary", "Eclipsing binary"),
    COMET("comet", "Comet"),
    BLACK_HOLE("black_hole", "Accreting black hole"),
    RESOLVED_PLANETARY_SYSTEM("resolved_planetary_system", "Resolved planetary system"),
    OPEN_CLUSTER("open_cluster", "Open cluster"),
    GLOBULAR_CLUSTER("globular_cluster", "Globular cluster"),
    SPIRAL_GALAXY("spiral_galaxy", "Face-on spiral galaxy"),
    EDGE_ON_GALAXY("edge_on_galaxy", "Edge-on spiral galaxy"),
    ELLIPTICAL_GALAXY("elliptical_galaxy", "Elliptical galaxy"),
    SUPERNOVA_REMNANT("supernova_remnant", "Supernova remnant"),
    PROTOSTAR_DISK("protostar_disk", "Protostar and disk"),
    RUNAWAY_STAR_BOW_SHOCK("runaway_star_bow_shock", "Runaway-star bow shock"),
    WOLF_RAYET_BINARY("wolf_rayet_binary", "Wolf–Rayet binary"),
    ASTEROID("asteroid", "Asteroid encounter"),
    ROGUE_PLANET("rogue_planet", "Rogue planet"),
    GALAXY_SCALE_LENS("galaxy_scale_lens", "Galaxy-scale lens");

    companion object {
        /** Stable display/sequence order shared by the selector and Preview All. */
        val previewOrder: List<PreviewObject>
            get() = entries

        fun fromPreference(value: String?): PreviewObject? =
            entries.firstOrNull { it.preferenceValue == value }
    }
}

data class PreviewAllSessionState(
    val currentObject: PreviewObject,
    val currentIndex: Int,
    val totalObjects: Int
)

data class StarfieldConfig(
    val starCount: Int,
    val targetFps: Int,
    val flightSpeed: Float,
    val systemChance: Float,
    val planetBrightness: Float,
    val planetMinBrightness: Float,
    val planetMaxBrightness: Float,
    val binaryChance: Float,
    val starDirectionDrift: Float,
    val galacticPlaneStrength: Float,
    val clusterAmount: Float,
    val dustAmount: Float,
    val nebulaCount: Int,
    val blackHoleChance: Float,
    val nebulaBrightness: Float,
    val nebulaMotion: Float,
    val starMinBrightness: Float,
    val starMaxBrightness: Float,
    val trailsEnabled: Boolean,
    val orbitLinesEnabled: Boolean,
    val glowEnabled: Boolean,
    val nebulasEnabled: Boolean,
    val blackHolesEnabled: Boolean,
    val palette: Int,
    val vignetteEnabled: Boolean,
    val starTemperature: Float,
    val cometFrequency: Float,
    val nebulaPaletteIntensity: Float,
    val astronomyStyle: AstronomyStyle,
    val deepSkyAmount: Float,
    val resolvedBodyDetail: ResolvedBodyDetail,
    val foregroundEncounterFrequency: Float,
    val backgroundBrightness: Float,
    val reducedMotion: Boolean,
    val brightEvents: Boolean,
    val economicalClouds: Boolean
)

object StarfieldPrefs {
    const val PREFS_NAME = "starfield_nextgen_settings"

    const val KEY_STAR_COUNT = "star_count"
    const val KEY_TARGET_FPS = "target_fps"
    const val KEY_FLIGHT_SPEED = "flight_speed_percent"
    const val KEY_SYSTEM_CHANCE = "system_chance_percent"
    const val KEY_PLANET_BRIGHTNESS = "planet_brightness_percent" // Legacy single-slider key; kept so older installs do not break.
    const val KEY_PLANET_MIN_BRIGHTNESS = "planet_min_brightness_percent"
    const val KEY_PLANET_MAX_BRIGHTNESS = "planet_max_brightness_percent"
    const val KEY_BINARY_CHANCE = "binary_chance_percent"
    const val KEY_STAR_DIRECTION_DRIFT = "star_direction_drift_percent"
    const val KEY_GALACTIC_PLANE = "galactic_plane_percent"
    const val KEY_STAR_CLUSTERS = "star_cluster_percent"
    const val KEY_INTERSTELLAR_DUST = "interstellar_dust_percent"
    const val KEY_NEBULA_COUNT = "nebula_count"
    const val KEY_BLACK_HOLE_CHANCE = "black_hole_chance_percent"
    const val KEY_NEBULA_BRIGHTNESS = "nebula_brightness_percent"
    const val KEY_NEBULA_MOTION = "nebula_motion_percent"
    const val KEY_STAR_MIN_BRIGHTNESS = "star_min_brightness_percent"
    const val KEY_STAR_MAX_BRIGHTNESS = "star_max_brightness_percent"
    const val KEY_TRAILS = "trails_enabled"
    const val KEY_ORBIT_LINES = "orbit_lines_enabled"
    const val KEY_GLOW = "glow_enabled"
    const val KEY_NEBULAS = "nebulas_enabled"
    const val KEY_BLACK_HOLES = "black_holes_enabled"
    const val KEY_POWER_SAVE_BEHAVIOR = "power_save_behavior"
    const val KEY_PALETTE = "palette"
    const val KEY_VIGNETTE = "vignette_enabled"
    const val KEY_STAR_TEMPERATURE = "star_temperature_percent"
    const val KEY_COMET_FREQUENCY = "comet_frequency_percent"
    const val KEY_NEBULA_PALETTE_INTENSITY = "nebula_palette_intensity_percent"
    const val KEY_DEBUG_STATS = "debug_stats_enabled"
    const val KEY_ADAPTIVE_QUALITY = "adaptive_quality_enabled"
    const val KEY_CUSTOM_PRESETS_JSON = "custom_presets_json"
    const val KEY_ASTRONOMY_STYLE = "astronomy_style"
    const val KEY_DEEP_SKY_AMOUNT = "deep_sky_amount_percent"
    const val KEY_RESOLVED_BODY_DETAIL = "resolved_body_detail"
    const val KEY_FOREGROUND_ENCOUNTER_FREQUENCY = "foreground_encounter_frequency_percent"
    const val KEY_BACKGROUND_BRIGHTNESS = "background_brightness_percent"
    const val KEY_REDUCED_MOTION = "reduced_motion"
    const val KEY_BRIGHT_EVENTS = "bright_events"
    const val KEY_ECONOMICAL_CLOUDS = "economical_clouds"
    const val KEY_ES31 = "prefer_es31"
    const val KEY_PREVIEW_OBJECT = "preview_object_requested"
    const val KEY_PREVIEW_ALL_ACTIVE = "preview_all_active"
    const val KEY_PREVIEW_ALL_CURRENT = "preview_all_current"
    const val KEY_PREVIEW_ALL_INDEX = "preview_all_index"

    // Compatibility keys for renderers installed before unified preview requests.
    const val KEY_TEST_SUPERNOVA = "test_supernova_requested"
    const val KEY_TEST_PULSAR = "test_pulsar_requested"

    const val POWER_SAVE_PAUSE = "pause"
    const val POWER_SAVE_CAP_30 = "cap_30"
    const val POWER_SAVE_IGNORE = "ignore"

    const val PALETTE_NATURAL = 0
    const val PALETTE_AURORA = 1
    const val PALETTE_MAGENTA = 2
    const val PALETTE_DEEP_SPACE = 3

    const val ASTRONOMY_STYLE_CINEMATIC = "cinematic"
    const val ASTRONOMY_STYLE_BALANCED = "balanced"
    const val ASTRONOMY_STYLE_STRICT = "strict"

    const val RESOLVED_BODY_DETAIL_OFF = "off"
    const val RESOLVED_BODY_DETAIL_AUTO = "auto"
    const val RESOLVED_BODY_DETAIL_HIGH = "high"

    const val MIN_STAR_COUNT = 120
    const val MAX_STAR_COUNT = 12000

    const val DEFAULT_STAR_COUNT = 4200
    const val DEFAULT_TARGET_FPS = 60
    const val DEFAULT_FLIGHT_SPEED_PERCENT = 50
    const val DEFAULT_SYSTEM_CHANCE_PERCENT = 8
    const val DEFAULT_PLANET_BRIGHTNESS_PERCENT = 64
    const val DEFAULT_PLANET_MIN_BRIGHTNESS_PERCENT = 8
    const val DEFAULT_PLANET_MAX_BRIGHTNESS_PERCENT = 135
    const val DEFAULT_BINARY_CHANCE_PERCENT = 6
    const val DEFAULT_STAR_DIRECTION_DRIFT_PERCENT = 16
    const val DEFAULT_GALACTIC_PLANE_PERCENT = 28
    const val DEFAULT_STAR_CLUSTER_PERCENT = 18
    const val DEFAULT_INTERSTELLAR_DUST_PERCENT = 22
    const val DEFAULT_NEBULA_COUNT = 6
    const val DEFAULT_BLACK_HOLE_CHANCE_PERCENT = 12
    const val DEFAULT_NEBULA_BRIGHTNESS_PERCENT = 84
    const val DEFAULT_NEBULA_MOTION_PERCENT = 72
    const val DEFAULT_STAR_MIN_BRIGHTNESS_PERCENT = 22
    const val DEFAULT_STAR_MAX_BRIGHTNESS_PERCENT = 135
    const val DEFAULT_TRAILS = true
    const val DEFAULT_ORBIT_LINES = false
    const val DEFAULT_GLOW = true
    const val DEFAULT_NEBULAS = true
    const val DEFAULT_BLACK_HOLES = true
    const val DEFAULT_POWER_SAVE_BEHAVIOR = POWER_SAVE_PAUSE
    const val DEFAULT_PALETTE = PALETTE_NATURAL
    const val DEFAULT_VIGNETTE = true
    const val DEFAULT_STAR_TEMPERATURE_PERCENT = 0
    const val DEFAULT_COMET_FREQUENCY_PERCENT = 12
    const val DEFAULT_NEBULA_PALETTE_INTENSITY_PERCENT = 78
    const val DEFAULT_DEBUG_STATS = false
    const val DEFAULT_ADAPTIVE_QUALITY = true
    const val DEFAULT_ASTRONOMY_STYLE = ASTRONOMY_STYLE_CINEMATIC
    const val DEFAULT_DEEP_SKY_AMOUNT_PERCENT = 42
    const val DEFAULT_RESOLVED_BODY_DETAIL = RESOLVED_BODY_DETAIL_AUTO
    const val DEFAULT_FOREGROUND_ENCOUNTER_FREQUENCY_PERCENT = 0

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(context: Context): StarfieldConfig = read(prefs(context))

    internal fun read(sp: SharedPreferences): StarfieldConfig {
        sanitizePreviewState(sp)
        val speedPercent = sp.getInt(KEY_FLIGHT_SPEED, DEFAULT_FLIGHT_SPEED_PERCENT).coerceIn(1, 100)
        val legacyPlanetBrightnessPercent = sp.getInt(KEY_PLANET_BRIGHTNESS, DEFAULT_PLANET_BRIGHTNESS_PERCENT).coerceIn(1, 100)
        if ((sp.contains(KEY_PLANET_BRIGHTNESS)) && !sp.contains(KEY_PLANET_MIN_BRIGHTNESS) && !sp.contains(KEY_PLANET_MAX_BRIGHTNESS)) {
            sp.edit()
                .putInt(KEY_PLANET_MIN_BRIGHTNESS, (legacyPlanetBrightnessPercent * 0.16f).roundToInt().coerceIn(0, 100))
                .putInt(KEY_PLANET_MAX_BRIGHTNESS, (legacyPlanetBrightnessPercent * 1.55f).roundToInt().coerceIn(10, 200))
                .apply()
        }
        val planetMinBrightnessPercent = sp.getInt(KEY_PLANET_MIN_BRIGHTNESS, DEFAULT_PLANET_MIN_BRIGHTNESS_PERCENT).coerceIn(0, 100)
        val planetMaxBrightnessPercent = sp.getInt(KEY_PLANET_MAX_BRIGHTNESS, DEFAULT_PLANET_MAX_BRIGHTNESS_PERCENT).coerceIn(10, 200)
        val chancePercent = sp.getInt(KEY_SYSTEM_CHANCE, DEFAULT_SYSTEM_CHANCE_PERCENT).coerceIn(0, 35)
        val binaryChancePercent = sp.getInt(KEY_BINARY_CHANCE, DEFAULT_BINARY_CHANCE_PERCENT).coerceIn(0, 50)
        val starDirectionDriftPercent = sp.getInt(KEY_STAR_DIRECTION_DRIFT, DEFAULT_STAR_DIRECTION_DRIFT_PERCENT).coerceIn(0, 100)
        val galacticPlanePercent = sp.getInt(KEY_GALACTIC_PLANE, DEFAULT_GALACTIC_PLANE_PERCENT).coerceIn(0, 100)
        val clusterPercent = sp.getInt(KEY_STAR_CLUSTERS, DEFAULT_STAR_CLUSTER_PERCENT).coerceIn(0, 100)
        val interstellarDustPercent = sp.getInt(KEY_INTERSTELLAR_DUST, DEFAULT_INTERSTELLAR_DUST_PERCENT).coerceIn(0, 100)
        val nebulaBrightnessPercent = sp.getInt(KEY_NEBULA_BRIGHTNESS, DEFAULT_NEBULA_BRIGHTNESS_PERCENT).coerceIn(1, 100)
        val blackHoleChancePercent = sp.getInt(KEY_BLACK_HOLE_CHANCE, DEFAULT_BLACK_HOLE_CHANCE_PERCENT).coerceIn(0, 100)
        val nebulaMotionPercent = sp.getInt(KEY_NEBULA_MOTION, DEFAULT_NEBULA_MOTION_PERCENT).coerceIn(0, 100)
        val starMinBrightnessPercent = sp.getInt(KEY_STAR_MIN_BRIGHTNESS, DEFAULT_STAR_MIN_BRIGHTNESS_PERCENT).coerceIn(0, 100)
        val starMaxBrightnessPercent = sp.getInt(KEY_STAR_MAX_BRIGHTNESS, DEFAULT_STAR_MAX_BRIGHTNESS_PERCENT).coerceIn(20, 220)
        val nebulasEnabled = sp.getBoolean(KEY_NEBULAS, DEFAULT_NEBULAS)
        val blackHolesEnabled = sp.getBoolean(KEY_BLACK_HOLES, DEFAULT_BLACK_HOLES)
        val starTemperaturePercent = sp.getInt(KEY_STAR_TEMPERATURE, DEFAULT_STAR_TEMPERATURE_PERCENT).coerceIn(-100, 100)
        val cometFrequencyPercent = sp.getInt(KEY_COMET_FREQUENCY, DEFAULT_COMET_FREQUENCY_PERCENT).coerceIn(0, 100)
        val nebulaPaletteIntensityPercent = sp.getInt(KEY_NEBULA_PALETTE_INTENSITY, DEFAULT_NEBULA_PALETTE_INTENSITY_PERCENT).coerceIn(0, 100)
        val deepSkyAmountPercent = sp.getInt(KEY_DEEP_SKY_AMOUNT, DEFAULT_DEEP_SKY_AMOUNT_PERCENT).coerceIn(0, 100)
        val foregroundEncounterFrequencyPercent = sp.getInt(
            KEY_FOREGROUND_ENCOUNTER_FREQUENCY,
            DEFAULT_FOREGROUND_ENCOUNTER_FREQUENCY_PERCENT
        ).coerceIn(0, 100)
        val starCountPref = sp.getInt(KEY_STAR_COUNT, DEFAULT_STAR_COUNT)
        return StarfieldConfig(
            starCount = starCountPref.coerceIn(MIN_STAR_COUNT, MAX_STAR_COUNT),
            targetFps = validFps(sp.getInt(KEY_TARGET_FPS, DEFAULT_TARGET_FPS)),
            flightSpeed = lerp(0.06f, 0.58f, speedPercent / 100f),
            systemChance = chancePercent / 100f,
            planetBrightness = planetMaxBrightnessPercent / 100f,
            planetMinBrightness = planetMinBrightnessPercent / 100f,
            planetMaxBrightness = planetMaxBrightnessPercent / 100f,
            binaryChance = binaryChancePercent / 100f,
            starDirectionDrift = starDirectionDriftPercent / 100f,
            galacticPlaneStrength = galacticPlanePercent / 100f,
            clusterAmount = clusterPercent / 100f,
            dustAmount = interstellarDustPercent / 100f,
            nebulaCount = if (nebulasEnabled) sp.getInt(KEY_NEBULA_COUNT, DEFAULT_NEBULA_COUNT).coerceIn(0, 20) else 0,
            blackHoleChance = blackHoleChancePercent / 100f,
            nebulaBrightness = lerp(0.12f, 3.25f, nebulaBrightnessPercent / 100f),
            nebulaMotion = nebulaMotionPercent / 100f,
            starMinBrightness = starMinBrightnessPercent / 100f,
            starMaxBrightness = starMaxBrightnessPercent / 100f,
            trailsEnabled = sp.getBoolean(KEY_TRAILS, DEFAULT_TRAILS),
            orbitLinesEnabled = sp.getBoolean(KEY_ORBIT_LINES, DEFAULT_ORBIT_LINES),
            glowEnabled = sp.getBoolean(KEY_GLOW, DEFAULT_GLOW),
            nebulasEnabled = nebulasEnabled,
            blackHolesEnabled = blackHolesEnabled,
            palette = sp.getInt(KEY_PALETTE, DEFAULT_PALETTE).coerceIn(PALETTE_NATURAL, PALETTE_DEEP_SPACE),
            vignetteEnabled = sp.getBoolean(KEY_VIGNETTE, DEFAULT_VIGNETTE),
            starTemperature = starTemperaturePercent / 100f,
            cometFrequency = cometFrequencyPercent / 100f,
            nebulaPaletteIntensity = lerp(0.35f, 1.35f, nebulaPaletteIntensityPercent / 100f),
            astronomyStyle = astronomyStyle(sp),
            deepSkyAmount = deepSkyAmountPercent / 100f,
            resolvedBodyDetail = resolvedBodyDetail(sp),
            foregroundEncounterFrequency = foregroundEncounterFrequencyPercent / 100f,
            backgroundBrightness = sp.getInt(KEY_BACKGROUND_BRIGHTNESS, 100).coerceIn(0, 100) / 100f,
            reducedMotion = sp.getBoolean(KEY_REDUCED_MOTION, false),
            brightEvents = sp.getBoolean(KEY_BRIGHT_EVENTS, true),
            economicalClouds = sp.getBoolean(KEY_ECONOMICAL_CLOUDS, false)
        )
    }

    fun validFps(value: Int): Int = when (value) {
        30, 60, 90, 120 -> value
        else -> DEFAULT_TARGET_FPS
    }

    fun targetFps(prefs: SharedPreferences): Int =
        validFps(prefs.getInt(KEY_TARGET_FPS, DEFAULT_TARGET_FPS))

    fun powerSaveBehavior(prefs: SharedPreferences): String {
        return when (prefs.getString(KEY_POWER_SAVE_BEHAVIOR, DEFAULT_POWER_SAVE_BEHAVIOR)) {
            POWER_SAVE_CAP_30 -> POWER_SAVE_CAP_30
            POWER_SAVE_IGNORE -> POWER_SAVE_IGNORE
            else -> POWER_SAVE_PAUSE
        }
    }

    fun debugStatsEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_DEBUG_STATS, DEFAULT_DEBUG_STATS)

    fun adaptiveQualityEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_ADAPTIVE_QUALITY, DEFAULT_ADAPTIVE_QUALITY)

    fun astronomyStyle(prefs: SharedPreferences): AstronomyStyle =
        AstronomyStyle.fromPreference(prefs.getString(KEY_ASTRONOMY_STYLE, DEFAULT_ASTRONOMY_STYLE))

    fun resolvedBodyDetail(prefs: SharedPreferences): ResolvedBodyDetail =
        ResolvedBodyDetail.fromPreference(
            prefs.getString(KEY_RESOLVED_BODY_DETAIL, DEFAULT_RESOLVED_BODY_DETAIL)
        )

    fun previewObjectRequested(prefs: SharedPreferences): PreviewObject? {
        if (
            !AstronomyFeatureGate.PREVIEW_ALL_ENABLED &&
            prefs.getBoolean(KEY_PREVIEW_ALL_ACTIVE, false)
        ) {
            return null
        }
        PreviewObject.fromPreference(prefs.getString(KEY_PREVIEW_OBJECT, null))
            ?.takeIf(AstronomyFeatureGate::isPreviewEnabled)
            ?.let { return it }
        return when {
            prefs.getBoolean(KEY_TEST_SUPERNOVA, false) -> PreviewObject.SUPERNOVA
            prefs.getBoolean(KEY_TEST_PULSAR, false) -> PreviewObject.PULSAR
            else -> null
        }
    }

    @Synchronized
    fun armPreviewObject(prefs: SharedPreferences, previewObject: PreviewObject): Boolean {
        if (!AstronomyFeatureGate.isPreviewEnabled(previewObject)) return false
        val editor = clearPreviewAllSession(prefs.edit())
        return putPreviewRequest(editor, previewObject).commit()
    }

    @Synchronized
    fun consumePreviewObject(prefs: SharedPreferences, previewObject: PreviewObject): Boolean {
        if (previewObjectRequested(prefs) != previewObject) return false
        return clearPreviewRequest(prefs.edit()).commit()
    }

    /** Returns the durable Preview All cursor, or null when no valid sequence is active. */
    fun previewAllSessionState(prefs: SharedPreferences): PreviewAllSessionState? {
        if (!AstronomyFeatureGate.PREVIEW_ALL_ENABLED) return null
        if (!prefs.getBoolean(KEY_PREVIEW_ALL_ACTIVE, false)) return null
        val currentObject = PreviewObject.fromPreference(
            prefs.getString(KEY_PREVIEW_ALL_CURRENT, null)
        ) ?: return null
        val order = PreviewObject.previewOrder
        val storedIndex = prefs.getInt(KEY_PREVIEW_ALL_INDEX, -1)
        val currentIndex = if (storedIndex in order.indices && order[storedIndex] == currentObject) {
            storedIndex
        } else {
            order.indexOf(currentObject)
        }
        if (currentIndex < 0) return null
        return PreviewAllSessionState(currentObject, currentIndex, order.size)
    }

    fun previewAllSessionActive(prefs: SharedPreferences): Boolean =
        previewAllSessionState(prefs) != null

    /**
     * Starts Preview All, or re-arms its current object after process recreation.
     * Repeated settings-button clicks are idempotent and never advance the cursor.
     */
    @Synchronized
    fun armPreviewAll(prefs: SharedPreferences): Boolean {
        if (!AstronomyFeatureGate.PREVIEW_ALL_ENABLED) return false
        val order = PreviewObject.previewOrder
        if (order.isEmpty()) return false
        val existing = previewAllSessionState(prefs)
        val currentObject = existing?.currentObject ?: order.first()
        val currentIndex = existing?.currentIndex ?: 0
        if (existing != null && previewObjectRequested(prefs) == currentObject) return true

        val editor = putPreviewRequest(prefs.edit(), currentObject)
            .putBoolean(KEY_PREVIEW_ALL_ACTIVE, true)
            .putString(KEY_PREVIEW_ALL_CURRENT, currentObject.preferenceValue)
            .putInt(KEY_PREVIEW_ALL_INDEX, currentIndex)
        return editor.commit()
    }

    /**
     * Marks [presentedObject] complete and atomically arms the next object.
     * Call only after the current preview has reached the presented frame. A mismatched
     * object cannot skip the queue. Completing the final object closes the session.
     */
    @Synchronized
    fun armNextPreviewAll(
        prefs: SharedPreferences,
        presentedObject: PreviewObject
    ): Boolean {
        if (!AstronomyFeatureGate.PREVIEW_ALL_ENABLED) return false
        val session = previewAllSessionState(prefs) ?: return false
        if (session.currentObject != presentedObject) return false
        if (previewObjectRequested(prefs) != presentedObject) return false

        val nextIndex = session.currentIndex + 1
        val order = PreviewObject.previewOrder
        val editor = clearPreviewRequest(prefs.edit())
        if (nextIndex >= order.size) {
            clearPreviewAllSession(editor)
        } else {
            val nextObject = order[nextIndex]
            putPreviewRequest(editor, nextObject)
                .putBoolean(KEY_PREVIEW_ALL_ACTIVE, true)
                .putString(KEY_PREVIEW_ALL_CURRENT, nextObject.preferenceValue)
                .putInt(KEY_PREVIEW_ALL_INDEX, nextIndex)
        }
        return editor.commit()
    }

    /** Cancels Preview All and clears its current request without affecting a later single request. */
    @Synchronized
    fun clearPreviewAll(prefs: SharedPreferences): Boolean {
        val sessionCurrentObject = PreviewObject.fromPreference(
            prefs.getString(KEY_PREVIEW_ALL_CURRENT, null)
        )
        val sessionWasActive = prefs.getBoolean(KEY_PREVIEW_ALL_ACTIVE, false)
        var editor = prefs.edit()
        if (
            sessionWasActive &&
            sessionCurrentObject != null &&
            PreviewObject.fromPreference(prefs.getString(KEY_PREVIEW_OBJECT, null)) == sessionCurrentObject
        ) {
            editor = clearPreviewRequest(editor)
        }
        return clearPreviewAllSession(editor).commit()
    }

    /**
     * Retires transient requests from the parked showcase without deleting any saved
     * astronomy controls. This is idempotent and is called from the existing settings
     * migration path before a renderer can observe a stale request.
     */
    @Synchronized
    fun sanitizePreviewState(prefs: SharedPreferences) {
        val storedRequest = PreviewObject.fromPreference(
            prefs.getString(KEY_PREVIEW_OBJECT, null)
        )
        val hasStoredRequest = prefs.contains(KEY_PREVIEW_OBJECT)
        val requestUnavailable = hasStoredRequest && (
            storedRequest == null || !AstronomyFeatureGate.isPreviewEnabled(storedRequest)
        )
        val previewAllWasActive = prefs.getBoolean(KEY_PREVIEW_ALL_ACTIVE, false)
        val hasPreviewAllState = previewAllWasActive ||
            prefs.contains(KEY_PREVIEW_ALL_CURRENT) ||
            prefs.contains(KEY_PREVIEW_ALL_INDEX)
        val retirePreviewAll = !AstronomyFeatureGate.PREVIEW_ALL_ENABLED && hasPreviewAllState

        if (!requestUnavailable && !retirePreviewAll) return

        var editor = prefs.edit()
        if (requestUnavailable || previewAllWasActive) {
            editor = clearPreviewRequest(editor)
        }
        if (retirePreviewAll || requestUnavailable) {
            editor = clearPreviewAllSession(editor)
        }
        editor.commit()
    }

    @Synchronized
    fun armPreviewTest(prefs: SharedPreferences, key: String) {
        val previewObject = when (key) {
            KEY_TEST_SUPERNOVA -> PreviewObject.SUPERNOVA
            KEY_TEST_PULSAR -> PreviewObject.PULSAR
            else -> throw IllegalArgumentException("Unsupported legacy preview key: $key")
        }
        armPreviewObject(prefs, previewObject)
    }

    @Synchronized
    fun consumePreviewTest(prefs: SharedPreferences, key: String): Boolean {
        val previewObject = when (key) {
            KEY_TEST_SUPERNOVA -> PreviewObject.SUPERNOVA
            KEY_TEST_PULSAR -> PreviewObject.PULSAR
            else -> throw IllegalArgumentException("Unsupported legacy preview key: $key")
        }
        if (!prefs.getBoolean(key, false)) return false
        val editor = prefs.edit().remove(key)
        if (PreviewObject.fromPreference(prefs.getString(KEY_PREVIEW_OBJECT, null)) == previewObject) {
            editor.remove(KEY_PREVIEW_OBJECT)
        }
        return editor.commit()
    }

    private fun putPreviewRequest(
        editor: SharedPreferences.Editor,
        previewObject: PreviewObject
    ): SharedPreferences.Editor {
        editor
            .putString(KEY_PREVIEW_OBJECT, previewObject.preferenceValue)
            .remove(KEY_TEST_SUPERNOVA)
            .remove(KEY_TEST_PULSAR)
        when (previewObject) {
            PreviewObject.SUPERNOVA -> editor.putBoolean(KEY_TEST_SUPERNOVA, true)
            PreviewObject.PULSAR -> editor.putBoolean(KEY_TEST_PULSAR, true)
            else -> Unit
        }
        return editor
    }

    private fun clearPreviewRequest(editor: SharedPreferences.Editor): SharedPreferences.Editor =
        editor
            .remove(KEY_PREVIEW_OBJECT)
            .remove(KEY_TEST_SUPERNOVA)
            .remove(KEY_TEST_PULSAR)

    private fun clearPreviewAllSession(editor: SharedPreferences.Editor): SharedPreferences.Editor =
        editor
            .remove(KEY_PREVIEW_ALL_ACTIVE)
            .remove(KEY_PREVIEW_ALL_CURRENT)
            .remove(KEY_PREVIEW_ALL_INDEX)

    fun speedPercentFromConfig(config: StarfieldConfig): Int {
        return (((config.flightSpeed - 0.06f) / (0.58f - 0.06f)) * 100f).roundToInt().coerceIn(1, 100)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)
}
