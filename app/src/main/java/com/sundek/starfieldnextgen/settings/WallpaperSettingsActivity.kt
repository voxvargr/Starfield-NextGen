package com.sundek.starfieldnextgen.settings

import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.starfieldwallpaper.app.R
import com.sundek.starfieldnextgen.padForSystemBars
import com.sundek.starfieldnextgen.wallpaper.StarfieldWallpaperService
import org.json.JSONArray
import org.json.JSONObject

class WallpaperSettingsActivity : Activity() {
    private val prefs by lazy { StarfieldPrefs.prefs(this) }

    private val sliderHandler = Handler(Looper.getMainLooper())
    private val pendingValues = mutableMapOf<String, Int>()
    private val saveSliders = Runnable { flushSliders() }

    private fun flushSliders() {
        sliderHandler.removeCallbacks(saveSliders)
        if (pendingValues.isEmpty()) return
        val editor = prefs.edit()
        pendingValues.forEach { (key, value) -> editor.putInt(key, value) }
        pendingValues.clear()
        editor.apply()
    }

    override fun onPause() {
        flushSliders()
        super.onPause()
    }

    private data class Preset(
        val name: String,
        val values: Map<String, Any>
    )

    private data class PresetKey(
        val key: String,
        val defaultValue: Any
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.settings_title)
        StarfieldPrefs.read(this)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(5, 7, 13))
            clipToPadding = false
            setPadding(0, 0, 0, dp(18))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(24))
        }

        root.addView(header(getString(R.string.settings_title)))
        root.addView(topActionButton(getString(R.string.label_open_live_preview)) { openWallpaperPreview() })
        root.addView(section(getString(R.string.label_presets)) {
            addView(presetRow())
        })
        root.addView(section(getString(R.string.label_comfort)) {
            addView(intSlider(getString(R.string.label_background_brightness), StarfieldPrefs.KEY_BACKGROUND_BRIGHTNESS, 0, 100, 100, "%"))
            addView(switchRow(getString(R.string.label_reduced_motion), StarfieldPrefs.KEY_REDUCED_MOTION, false))
            addView(switchRow(getString(R.string.label_spontaneous_supernovas_and_pulsars), StarfieldPrefs.KEY_BRIGHT_EVENTS, true))
            addView(note(getString(R.string.comfort_note)))
        })
        root.addView(section(getString(R.string.label_astronomy)) {
            addView(astronomyStyleSelector())
            addView(intSlider(getString(R.string.label_galaxy_density), StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 0, 100, StarfieldPrefs.DEFAULT_DEEP_SKY_AMOUNT_PERCENT, "%"))
            addView(resolvedBodyDetailSelector())
            if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
                addView(intSlider(getString(R.string.label_foreground_encounter_frequency), StarfieldPrefs.KEY_FOREGROUND_ENCOUNTER_FREQUENCY, 0, 100, StarfieldPrefs.DEFAULT_FOREGROUND_ENCOUNTER_FREQUENCY_PERCENT, "%"))
            }
        })
        root.addView(section(getString(R.string.label_performance)) {
            addView(fpsSelector())
            addView(note(getString(R.string.rate_note)))
            val manager = getSystemService(android.app.ActivityManager::class.java)
            if ((manager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x30001) {
                addView(switchRow(getString(R.string.label_es31), StarfieldPrefs.KEY_ES31, true))
            }
            addView(switchRow(getString(R.string.label_half_resolution_background), StarfieldPrefs.KEY_ECONOMICAL_CLOUDS, false))
            addView(powerSaveSelector())
            addView(switchRow(getString(R.string.label_adaptive_quality), StarfieldPrefs.KEY_ADAPTIVE_QUALITY, StarfieldPrefs.DEFAULT_ADAPTIVE_QUALITY))
            addView(switchRow(getString(R.string.label_performance_stats_in_logcat), StarfieldPrefs.KEY_DEBUG_STATS, StarfieldPrefs.DEFAULT_DEBUG_STATS))
        })
        root.addView(section(getString(R.string.label_space_density)) {
            addView(intSlider(getString(R.string.label_star_density), StarfieldPrefs.KEY_STAR_COUNT, StarfieldPrefs.MIN_STAR_COUNT, StarfieldPrefs.MAX_STAR_COUNT, StarfieldPrefs.DEFAULT_STAR_COUNT, " stars"))
            addView(intSlider(getString(R.string.label_galactic_plane_band), StarfieldPrefs.KEY_GALACTIC_PLANE, 0, 100, StarfieldPrefs.DEFAULT_GALACTIC_PLANE_PERCENT, "%"))
            addView(intSlider(getString(R.string.label_warp_particles), StarfieldPrefs.KEY_INTERSTELLAR_DUST, 0, 100, StarfieldPrefs.DEFAULT_INTERSTELLAR_DUST_PERCENT, "%"))
            addView(intSlider(getString(R.string.label_star_clusters), StarfieldPrefs.KEY_STAR_CLUSTERS, 0, 100, StarfieldPrefs.DEFAULT_STAR_CLUSTER_PERCENT, "%"))
        })
        root.addView(section(getString(R.string.label_flight_feel)) {
            addView(intSlider(getString(R.string.label_flight_speed), StarfieldPrefs.KEY_FLIGHT_SPEED, 1, 100, StarfieldPrefs.DEFAULT_FLIGHT_SPEED_PERCENT, "%"))
            addView(intSlider(getString(R.string.label_direction_drift), StarfieldPrefs.KEY_STAR_DIRECTION_DRIFT, 0, 100, StarfieldPrefs.DEFAULT_STAR_DIRECTION_DRIFT_PERCENT, "%"))
        })
        root.addView(section(getString(R.string.label_solar_system_flybys)) {
            addView(intSlider(getString(R.string.label_close_system_frequency), StarfieldPrefs.KEY_SYSTEM_CHANCE, 0, 35, StarfieldPrefs.DEFAULT_SYSTEM_CHANCE_PERCENT, "%"))
            addView(intSlider(getString(R.string.label_binary_star_chance), StarfieldPrefs.KEY_BINARY_CHANCE, 0, 50, StarfieldPrefs.DEFAULT_BINARY_CHANCE_PERCENT, "%"))
            addView(intSlider(getString(R.string.label_minimum_planet_brightness), StarfieldPrefs.KEY_PLANET_MIN_BRIGHTNESS, 0, 100, StarfieldPrefs.DEFAULT_PLANET_MIN_BRIGHTNESS_PERCENT, "%"))
            addView(intSlider(getString(R.string.label_maximum_planet_brightness), StarfieldPrefs.KEY_PLANET_MAX_BRIGHTNESS, 10, 200, StarfieldPrefs.DEFAULT_PLANET_MAX_BRIGHTNESS_PERCENT, "%"))
        })
        root.addView(section(getString(R.string.label_rare_events)) {
            if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
                addView(switchRow(getString(R.string.label_occasional_black_holes), StarfieldPrefs.KEY_BLACK_HOLES, StarfieldPrefs.DEFAULT_BLACK_HOLES))
                addView(intSlider(getString(R.string.label_black_hole_chance), StarfieldPrefs.KEY_BLACK_HOLE_CHANCE, 0, 100, StarfieldPrefs.DEFAULT_BLACK_HOLE_CHANCE_PERCENT, "%"))
                addView(intSlider(getString(R.string.label_comet_frequency), StarfieldPrefs.KEY_COMET_FREQUENCY, 0, 100, StarfieldPrefs.DEFAULT_COMET_FREQUENCY_PERCENT, "%"))
            }
            addView(previewActionsRow())
        })
        root.addView(section(getString(R.string.label_nebulas)) {
            addView(switchRow(getString(R.string.label_random_nebula_clouds), StarfieldPrefs.KEY_NEBULAS, StarfieldPrefs.DEFAULT_NEBULAS))
            addView(intSlider(getString(R.string.label_nebula_amount), StarfieldPrefs.KEY_NEBULA_COUNT, 0, 20, StarfieldPrefs.DEFAULT_NEBULA_COUNT, " clouds"))
            addView(intSlider(getString(R.string.label_nebula_brightness), StarfieldPrefs.KEY_NEBULA_BRIGHTNESS, 1, 100, StarfieldPrefs.DEFAULT_NEBULA_BRIGHTNESS_PERCENT, "%"))
            addView(intSlider(getString(R.string.label_nebula_motion), StarfieldPrefs.KEY_NEBULA_MOTION, 0, 100, StarfieldPrefs.DEFAULT_NEBULA_MOTION_PERCENT, "%"))
            addView(intSlider(getString(R.string.label_palette_intensity), StarfieldPrefs.KEY_NEBULA_PALETTE_INTENSITY, 0, 100, StarfieldPrefs.DEFAULT_NEBULA_PALETTE_INTENSITY_PERCENT, "%"))
        })
        root.addView(section(getString(R.string.label_visual_details)) {
            addView(paletteSelector())
            addView(intSlider(getString(R.string.label_star_temperature), StarfieldPrefs.KEY_STAR_TEMPERATURE, -100, 100, StarfieldPrefs.DEFAULT_STAR_TEMPERATURE_PERCENT, "%"))
            addView(switchRow(getString(R.string.label_subtle_vignette), StarfieldPrefs.KEY_VIGNETTE, StarfieldPrefs.DEFAULT_VIGNETTE))
            addView(switchRow(getString(R.string.label_motion_trails), StarfieldPrefs.KEY_TRAILS, StarfieldPrefs.DEFAULT_TRAILS))
            addView(switchRow(getString(R.string.label_faint_orbit_guide_lines), StarfieldPrefs.KEY_ORBIT_LINES, StarfieldPrefs.DEFAULT_ORBIT_LINES))
            addView(switchRow(getString(R.string.label_soft_star_glow), StarfieldPrefs.KEY_GLOW, StarfieldPrefs.DEFAULT_GLOW))
        })

        scroll.padForSystemBars()
        scroll.addView(root)
        setContentView(scroll)
    }

    private fun openWallpaperPreview() {
        val component = ComponentName(this, StarfieldWallpaperService::class.java)
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, getString(R.string.label_opening_wallpaper_picker), Toast.LENGTH_SHORT).show()
            openWallpaperChooser()
        }
    }

    private fun openWallpaperChooser() {
        startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
    }

    private fun showPreviewObjectSelector() {
        val choices = AstronomyFeatureGate.enabledPreviewObjects
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.label_preview_object))
            .setItems(choices.map { it.displayLabel }.toTypedArray()) { _, which ->
                armPreviewObject(choices[which])
            }
            .setNegativeButton(getString(R.string.label_cancel), null)
            .show()
    }

    private fun armPreviewObject(previewObject: PreviewObject) {
        if (!StarfieldPrefs.armPreviewObject(prefs, previewObject)) {
            Toast.makeText(this, getString(R.string.label_could_not_save_the_preview_request), Toast.LENGTH_SHORT).show()
            return
        }
        // Return to whichever preview opened Settings. The object-name Toast is emitted
        // only after the renderer confirms that its frame was actually presented.
        finish()
    }

    private fun previewActionsRow(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val choices = AstronomyFeatureGate.enabledPreviewObjects
            if (AstronomyFeatureGate.EXTENDED_OBJECTS_ENABLED) {
                addView(previewActionButton(getString(R.string.label_preview_object_dialog)) { showPreviewObjectSelector() })
            } else {
                choices.forEach { previewObject ->
                    addView(
                        previewActionButton(getString(R.string.preview_object_label, previewObject.displayLabel)) {
                            armPreviewObject(previewObject)
                        }
                    )
                }
            }
            if (AstronomyFeatureGate.PREVIEW_ALL_ENABLED) {
                addView(previewActionButton(getString(R.string.label_preview_all_rare_events)) { armPreviewAllObjects() })
            }
        }
    }

    private fun previewActionButton(label: String, action: () -> Unit): MaterialButton =
        presetButton(label, action).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        }

    private fun armPreviewAllObjects() {
        if (!StarfieldPrefs.armPreviewAll(prefs)) {
            Toast.makeText(this, getString(R.string.label_could_not_save_the_preview_all_request), Toast.LENGTH_SHORT).show()
            return
        }
        finish()
    }

    private fun header(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 30f
        setTextColor(Color.WHITE)
        setPadding(0, 0, 0, dp(12))
    }

    private fun section(title: String, build: LinearLayout.() -> Unit): View {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        content.addView(TextView(this).apply {
            text = title
            textSize = 18f
            setTextColor(Color.rgb(247, 250, 255))
            setPadding(0, 0, 0, dp(8))
        })
        content.build()

        return MaterialCardView(this).apply {
            radius = dp(8).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(Color.rgb(16, 21, 34))
            addView(content)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
        }
    }

    private fun note(message: String) = TextView(this).apply {
        text = message
        textSize = 13f
        setTextColor(Color.rgb(184, 199, 232))
        setPadding(0, dp(4), 0, dp(12))
    }

    private fun presetRow(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(presetButton(getString(R.string.label_quiet_cruise)) { applyPreset(cruisePreset()) })
            addView(presetButton(getString(R.string.label_cinematic_voyage)) { applyPreset(voyagePreset()) })
            addView(presetButton(getString(R.string.label_vox_preference)) { applyPreset(voxPreferencePreset()) })
            addView(presetButton(getString(R.string.label_realism)) { applyPreset(realismPreset()) })
            addView(presetButton(getString(R.string.label_smooth_performance)) { applyPreset(smoothPerformancePreset()) })
            addView(presetButton(getString(R.string.label_battery_saver)) { applyPreset(batterySaverPreset()) })
            addView(presetButton(getString(R.string.label_max_showcase)) { applyPreset(maxShowcasePreset()) })
            addView(note(getString(R.string.showcase_note)))
            addView(presetButton(getString(R.string.label_save_current_as_preset)) { showSavePresetDialog() })
            addView(presetButton(getString(R.string.label_export_saved_presets)) { exportCustomPresets() })
            addView(presetButton(getString(R.string.label_import_saved_presets)) { showImportPresetDialog() })

            val customPresets = customPresets()
            if (customPresets.isNotEmpty()) {
                addView(TextView(this@WallpaperSettingsActivity).apply {
                    text = getString(R.string.label_saved_presets)
                    textSize = 14f
                    setTextColor(Color.rgb(184, 199, 232))
                    setPadding(0, dp(14), 0, dp(2))
                })
                customPresets.forEach { preset ->
                    addView(presetButton(preset.name) { applyPreset(preset) }.apply {
                        setOnLongClickListener {
                            deleteCustomPreset(preset.name)
                            true
                        }
                    })
                }
            }
        }
    }

    private fun presetButton(label: String, action: () -> Unit): MaterialButton {
        return MaterialButton(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(24, 32, 51))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
            setOnClickListener {
                action()
            }
        }
    }

    private fun topActionButton(label: String, action: () -> Unit): MaterialButton {
        return MaterialButton(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(40, 79, 134))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
            setOnClickListener {
                action()
            }
        }
    }

    private fun fpsSelector(): View {
        val currentFps = StarfieldPrefs.targetFps(prefs)
        val group = MaterialButtonToggleGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
            orientation = LinearLayout.HORIZONTAL
        }
        addToggleButton(group, 30, "30", currentFps == 30)
        addToggleButton(group, 60, "60", currentFps == 60)
        addToggleButton(group, 90, "90", currentFps == 90)
        addToggleButton(group, 120, "120", currentFps == 120)
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) prefs.edit().putInt(StarfieldPrefs.KEY_TARGET_FPS, checkedId).apply()
        }
        return labeledBlock(getString(R.string.label_fps_limit), group)
    }

    private fun powerSaveSelector(): View {
        val current = StarfieldPrefs.powerSaveBehavior(prefs)
        val group = MaterialButtonToggleGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
            orientation = LinearLayout.VERTICAL
        }
        val pauseId = View.generateViewId()
        val capId = View.generateViewId()
        val ignoreId = View.generateViewId()
        addToggleButton(group, pauseId, getString(R.string.label_pause_on_battery_saver), current == StarfieldPrefs.POWER_SAVE_PAUSE)
        addToggleButton(group, capId, getString(R.string.label_cap_to_30_fps), current == StarfieldPrefs.POWER_SAVE_CAP_30)
        addToggleButton(group, ignoreId, getString(R.string.label_ignore_battery_saver), current == StarfieldPrefs.POWER_SAVE_IGNORE)
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val value = when (checkedId) {
                capId -> StarfieldPrefs.POWER_SAVE_CAP_30
                ignoreId -> StarfieldPrefs.POWER_SAVE_IGNORE
                else -> StarfieldPrefs.POWER_SAVE_PAUSE
            }
            prefs.edit().putString(StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR, value).apply()
        }
        return labeledBlock(getString(R.string.label_battery_saver_behavior), group)
    }

    private fun astronomyStyleSelector(): View {
        val current = StarfieldPrefs.astronomyStyle(prefs)
        val group = MaterialButtonToggleGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
            orientation = LinearLayout.VERTICAL
        }
        val cinematicId = View.generateViewId()
        val balancedId = View.generateViewId()
        val strictId = View.generateViewId()
        addToggleButton(group, cinematicId, getString(R.string.label_cinematic), current == AstronomyStyle.CINEMATIC)
        addToggleButton(group, balancedId, getString(R.string.label_balanced), current == AstronomyStyle.BALANCED)
        addToggleButton(group, strictId, getString(R.string.label_strict), current == AstronomyStyle.STRICT)
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val value = when (checkedId) {
                balancedId -> StarfieldPrefs.ASTRONOMY_STYLE_BALANCED
                strictId -> StarfieldPrefs.ASTRONOMY_STYLE_STRICT
                else -> StarfieldPrefs.ASTRONOMY_STYLE_CINEMATIC
            }
            prefs.edit().putString(StarfieldPrefs.KEY_ASTRONOMY_STYLE, value).apply()
        }
        return labeledBlock(getString(R.string.label_astronomy_style), group)
    }

    private fun resolvedBodyDetailSelector(): View {
        val current = StarfieldPrefs.resolvedBodyDetail(prefs)
        val group = MaterialButtonToggleGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
            orientation = LinearLayout.HORIZONTAL
        }
        val offId = View.generateViewId()
        val autoId = View.generateViewId()
        val highId = View.generateViewId()
        addToggleButton(group, offId, getString(R.string.label_off), current == ResolvedBodyDetail.OFF)
        addToggleButton(group, autoId, getString(R.string.label_auto), current == ResolvedBodyDetail.AUTO)
        addToggleButton(group, highId, getString(R.string.label_high), current == ResolvedBodyDetail.HIGH)
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val value = when (checkedId) {
                autoId -> StarfieldPrefs.RESOLVED_BODY_DETAIL_AUTO
                highId -> StarfieldPrefs.RESOLVED_BODY_DETAIL_HIGH
                else -> StarfieldPrefs.RESOLVED_BODY_DETAIL_OFF
            }
            prefs.edit().putString(StarfieldPrefs.KEY_RESOLVED_BODY_DETAIL, value).apply()
        }
        return labeledBlock(getString(R.string.label_close_up_planet_detail), group)
    }

    private fun paletteSelector(): View {
        val current = prefs.getInt(StarfieldPrefs.KEY_PALETTE, StarfieldPrefs.DEFAULT_PALETTE)
        val group = MaterialButtonToggleGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
            orientation = LinearLayout.VERTICAL
        }
        addToggleButton(group, StarfieldPrefs.PALETTE_NATURAL + 2000, getString(R.string.label_natural), current == StarfieldPrefs.PALETTE_NATURAL)
        addToggleButton(group, StarfieldPrefs.PALETTE_AURORA + 2000, getString(R.string.label_aurora), current == StarfieldPrefs.PALETTE_AURORA)
        addToggleButton(group, StarfieldPrefs.PALETTE_MAGENTA + 2000, getString(R.string.label_magenta), current == StarfieldPrefs.PALETTE_MAGENTA)
        addToggleButton(group, StarfieldPrefs.PALETTE_DEEP_SPACE + 2000, getString(R.string.label_deep_space), current == StarfieldPrefs.PALETTE_DEEP_SPACE)
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) prefs.edit().putInt(StarfieldPrefs.KEY_PALETTE, checkedId - 2000).apply()
        }
        return labeledBlock(getString(R.string.label_palette), group)
    }

    private fun addToggleButton(group: MaterialButtonToggleGroup, id: Int, label: String, checked: Boolean) {
        val button = MaterialButton(this).apply {
            this.id = id
            text = label
            isAllCaps = false
            isCheckable = true
            backgroundTintList = toggleBackgroundTint()
            setTextColor(toggleTextTint())
            strokeColor = toggleStrokeTint()
            strokeWidth = dp(1)
        }
        val width = if (group.orientation == LinearLayout.HORIZONTAL) 0 else ViewGroup.LayoutParams.MATCH_PARENT
        val weight = if (group.orientation == LinearLayout.HORIZONTAL) 1f else 0f
        group.addView(button, LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, weight))
        if (checked) group.check(id)
    }

    private fun toggleBackgroundTint(): ColorStateList {
        return ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_checked),
                intArrayOf()
            ),
            intArrayOf(
                Color.rgb(125, 156, 238),
                Color.rgb(24, 32, 51)
            )
        )
    }

    private fun toggleTextTint(): ColorStateList {
        return ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_checked),
                intArrayOf()
            ),
            intArrayOf(
                Color.WHITE,
                Color.rgb(214, 224, 248)
            )
        )
    }

    private fun toggleStrokeTint(): ColorStateList {
        return ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_checked),
                intArrayOf()
            ),
            intArrayOf(
                Color.rgb(178, 199, 255),
                Color.rgb(48, 60, 88)
            )
        )
    }

    private fun intSlider(
        label: String,
        key: String,
        min: Int,
        max: Int,
        defaultValue: Int,
        suffix: String
    ): View {
        val current = prefs.getInt(key, defaultValue).coerceIn(min, max)
        val labelView = TextView(this).apply {
            text = getString(R.string.slider_value, label, current, suffix)
            textSize = 14f
            setTextColor(Color.rgb(247, 250, 255))
        }
        val slider = Slider(this).apply {
            valueFrom = min.toFloat()
            valueTo = max.toFloat()
            stepSize = 1f
            value = current.toFloat()
            addOnChangeListener { _, value, fromUser ->
                val rounded = value.toInt()
                labelView.text = getString(R.string.slider_value, label, rounded, suffix)
                if (fromUser) {
                    pendingValues[key] = rounded
                    sliderHandler.removeCallbacks(saveSliders)
                    sliderHandler.postDelayed(saveSliders, 120L)
                }
            }
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) = Unit
                override fun onStopTrackingTouch(slider: Slider) = flushSliders()
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(10))
            addView(labelView)
            addView(slider)
        }
    }

    private fun switchRow(label: String, key: String, defaultValue: Boolean): SwitchMaterial {
        return SwitchMaterial(this).apply {
            text = label
            textSize = 15f
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean(key, defaultValue)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(key, checked).apply()
            }
        }
    }

    private fun labeledBlock(label: String, child: View): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(12))
            addView(TextView(this@WallpaperSettingsActivity).apply {
                text = label
                textSize = 14f
                setTextColor(Color.rgb(184, 199, 232))
                setPadding(0, 0, 0, dp(6))
            })
            addView(child)
        }
    }

    private fun applyPreset(preset: Preset) {
        flushSliders()
        val editor = prefs.edit()
        preset.values.forEach { (key, value) ->
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is String -> editor.putString(key, value)
            }
        }
        editor.apply()
        StarfieldPrefs.read(this)
        Toast.makeText(this, getString(R.string.preset_applied, preset.name), Toast.LENGTH_SHORT).show()
        recreate()
    }

    private fun cruisePreset() = Preset(
        getString(R.string.label_quiet_cruise),
        presetValues(
            StarfieldPrefs.KEY_TARGET_FPS to 30,
            StarfieldPrefs.KEY_STAR_COUNT to 3200,
            StarfieldPrefs.KEY_FLIGHT_SPEED to 18,
            StarfieldPrefs.KEY_ASTRONOMY_STYLE to StarfieldPrefs.ASTRONOMY_STYLE_BALANCED,
            StarfieldPrefs.KEY_DEEP_SKY_AMOUNT to 35,
            StarfieldPrefs.KEY_BACKGROUND_BRIGHTNESS to 65,
            StarfieldPrefs.KEY_NEBULA_COUNT to 4,
            StarfieldPrefs.KEY_NEBULA_BRIGHTNESS to 54,
            StarfieldPrefs.KEY_BRIGHT_EVENTS to false,
            StarfieldPrefs.KEY_TRAILS to false
        )
    )

    private fun voyagePreset() = Preset(
        getString(R.string.label_cinematic_voyage),
        presetValues(
            StarfieldPrefs.KEY_STAR_COUNT to 5400,
            StarfieldPrefs.KEY_FLIGHT_SPEED to 38,
            StarfieldPrefs.KEY_STAR_DIRECTION_DRIFT to 8,
            StarfieldPrefs.KEY_DEEP_SKY_AMOUNT to 72,
            StarfieldPrefs.KEY_GALACTIC_PLANE to 46,
            StarfieldPrefs.KEY_SYSTEM_CHANCE to 16,
            StarfieldPrefs.KEY_BINARY_CHANCE to 12,
            StarfieldPrefs.KEY_NEBULA_COUNT to 7,
            StarfieldPrefs.KEY_NEBULA_MOTION to 44,
            StarfieldPrefs.KEY_NEBULA_BRIGHTNESS to 68
        )
    )

    private fun voxPreferencePreset(): Preset = Preset(
        getString(R.string.label_vox_preference),
        presetValues(
            StarfieldPrefs.KEY_TARGET_FPS to 120,
            StarfieldPrefs.KEY_ADAPTIVE_QUALITY to true,
            StarfieldPrefs.KEY_ASTRONOMY_STYLE to StarfieldPrefs.ASTRONOMY_STYLE_CINEMATIC,
            StarfieldPrefs.KEY_DEEP_SKY_AMOUNT to 70,
            StarfieldPrefs.KEY_RESOLVED_BODY_DETAIL to StarfieldPrefs.RESOLVED_BODY_DETAIL_HIGH,
            StarfieldPrefs.KEY_FOREGROUND_ENCOUNTER_FREQUENCY to 55,
            StarfieldPrefs.KEY_STAR_COUNT to StarfieldPrefs.MAX_STAR_COUNT,
            StarfieldPrefs.KEY_FLIGHT_SPEED to 20,
            StarfieldPrefs.KEY_STAR_DIRECTION_DRIFT to 30,
            StarfieldPrefs.KEY_SYSTEM_CHANCE to 35,
            StarfieldPrefs.KEY_BINARY_CHANCE to 24,
            StarfieldPrefs.KEY_GALACTIC_PLANE to 72,
            StarfieldPrefs.KEY_STAR_CLUSTERS to 68,
            StarfieldPrefs.KEY_INTERSTELLAR_DUST to 52,
            StarfieldPrefs.KEY_PLANET_MIN_BRIGHTNESS to 22,
            StarfieldPrefs.KEY_PLANET_MAX_BRIGHTNESS to 190,
            StarfieldPrefs.KEY_NEBULA_COUNT to 16,
            StarfieldPrefs.KEY_NEBULA_BRIGHTNESS to 100,
            StarfieldPrefs.KEY_COMET_FREQUENCY to 34,
            StarfieldPrefs.KEY_BLACK_HOLE_CHANCE to 28,
            StarfieldPrefs.KEY_BLACK_HOLES to true,
            StarfieldPrefs.KEY_GLOW to true,
            StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR to StarfieldPrefs.POWER_SAVE_IGNORE
        )
    )

    private fun realismPreset(): Preset = Preset(
        getString(R.string.label_realism),
        presetValues(
            StarfieldPrefs.KEY_TARGET_FPS to 60,
            StarfieldPrefs.KEY_ADAPTIVE_QUALITY to true,
            StarfieldPrefs.KEY_ASTRONOMY_STYLE to StarfieldPrefs.ASTRONOMY_STYLE_BALANCED,
            StarfieldPrefs.KEY_DEEP_SKY_AMOUNT to 55,
            StarfieldPrefs.KEY_RESOLVED_BODY_DETAIL to StarfieldPrefs.RESOLVED_BODY_DETAIL_AUTO,
            StarfieldPrefs.KEY_FOREGROUND_ENCOUNTER_FREQUENCY to 18,
            StarfieldPrefs.KEY_STAR_COUNT to 7600,
            StarfieldPrefs.KEY_FLIGHT_SPEED to 42,
            StarfieldPrefs.KEY_STAR_DIRECTION_DRIFT to 10,
            StarfieldPrefs.KEY_SYSTEM_CHANCE to 20,
            StarfieldPrefs.KEY_BINARY_CHANCE to 18,
            StarfieldPrefs.KEY_GALACTIC_PLANE to 42,
            StarfieldPrefs.KEY_STAR_CLUSTERS to 32,
            StarfieldPrefs.KEY_INTERSTELLAR_DUST to 28,
            StarfieldPrefs.KEY_PLANET_MIN_BRIGHTNESS to 8,
            StarfieldPrefs.KEY_PLANET_MAX_BRIGHTNESS to 130,
            StarfieldPrefs.KEY_NEBULA_COUNT to 8,
            StarfieldPrefs.KEY_NEBULA_BRIGHTNESS to 74,
            StarfieldPrefs.KEY_NEBULA_MOTION to 42,
            StarfieldPrefs.KEY_COMET_FREQUENCY to 10,
            StarfieldPrefs.KEY_BLACK_HOLE_CHANCE to 8,
            StarfieldPrefs.KEY_BLACK_HOLES to true,
            StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR to StarfieldPrefs.POWER_SAVE_CAP_30
        )
    )

    private fun smoothPerformancePreset(): Preset = Preset(
        getString(R.string.label_smooth_performance),
        presetValues(
            StarfieldPrefs.KEY_TARGET_FPS to 60,
            StarfieldPrefs.KEY_ADAPTIVE_QUALITY to true,
            StarfieldPrefs.KEY_ASTRONOMY_STYLE to StarfieldPrefs.ASTRONOMY_STYLE_BALANCED,
            StarfieldPrefs.KEY_DEEP_SKY_AMOUNT to 30,
            StarfieldPrefs.KEY_RESOLVED_BODY_DETAIL to StarfieldPrefs.RESOLVED_BODY_DETAIL_AUTO,
            StarfieldPrefs.KEY_FOREGROUND_ENCOUNTER_FREQUENCY to 8,
            StarfieldPrefs.KEY_STAR_COUNT to 5200,
            StarfieldPrefs.KEY_FLIGHT_SPEED to 48,
            StarfieldPrefs.KEY_STAR_DIRECTION_DRIFT to 12,
            StarfieldPrefs.KEY_SYSTEM_CHANCE to 14,
            StarfieldPrefs.KEY_BINARY_CHANCE to 8,
            StarfieldPrefs.KEY_GALACTIC_PLANE to 36,
            StarfieldPrefs.KEY_STAR_CLUSTERS to 22,
            StarfieldPrefs.KEY_INTERSTELLAR_DUST to 20,
            StarfieldPrefs.KEY_NEBULA_COUNT to 6,
            StarfieldPrefs.KEY_NEBULA_BRIGHTNESS to 70,
            StarfieldPrefs.KEY_COMET_FREQUENCY to 8,
            StarfieldPrefs.KEY_BLACK_HOLE_CHANCE to 8,
            StarfieldPrefs.KEY_BLACK_HOLES to true,
            StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR to StarfieldPrefs.POWER_SAVE_CAP_30
        )
    )

    private fun batterySaverPreset(): Preset = Preset(
        getString(R.string.label_battery_saver),
        presetValues(
            StarfieldPrefs.KEY_TARGET_FPS to 30,
            StarfieldPrefs.KEY_ADAPTIVE_QUALITY to true,
            StarfieldPrefs.KEY_ASTRONOMY_STYLE to StarfieldPrefs.ASTRONOMY_STYLE_BALANCED,
            StarfieldPrefs.KEY_DEEP_SKY_AMOUNT to 12,
            StarfieldPrefs.KEY_RESOLVED_BODY_DETAIL to StarfieldPrefs.RESOLVED_BODY_DETAIL_OFF,
            StarfieldPrefs.KEY_FOREGROUND_ENCOUNTER_FREQUENCY to 2,
            StarfieldPrefs.KEY_STAR_COUNT to 2400,
            StarfieldPrefs.KEY_ECONOMICAL_CLOUDS to true,
            StarfieldPrefs.KEY_FLIGHT_SPEED to 36,
            StarfieldPrefs.KEY_STAR_DIRECTION_DRIFT to 8,
            StarfieldPrefs.KEY_SYSTEM_CHANCE to 6,
            StarfieldPrefs.KEY_BINARY_CHANCE to 4,
            StarfieldPrefs.KEY_GALACTIC_PLANE to 22,
            StarfieldPrefs.KEY_STAR_CLUSTERS to 10,
            StarfieldPrefs.KEY_INTERSTELLAR_DUST to 12,
            StarfieldPrefs.KEY_PLANET_MIN_BRIGHTNESS to 6,
            StarfieldPrefs.KEY_PLANET_MAX_BRIGHTNESS to 115,
            StarfieldPrefs.KEY_NEBULA_COUNT to 3,
            StarfieldPrefs.KEY_NEBULA_BRIGHTNESS to 62,
            StarfieldPrefs.KEY_COMET_FREQUENCY to 4,
            StarfieldPrefs.KEY_BLACK_HOLES to false,
            StarfieldPrefs.KEY_GLOW to true,
            StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR to StarfieldPrefs.POWER_SAVE_PAUSE
        )
    )

    private fun maxShowcasePreset(): Preset = Preset(
        getString(R.string.label_max_showcase),
        presetValues(
            StarfieldPrefs.KEY_TARGET_FPS to 120,
            StarfieldPrefs.KEY_ADAPTIVE_QUALITY to false,
            StarfieldPrefs.KEY_ASTRONOMY_STYLE to StarfieldPrefs.ASTRONOMY_STYLE_CINEMATIC,
            StarfieldPrefs.KEY_DEEP_SKY_AMOUNT to 100,
            StarfieldPrefs.KEY_RESOLVED_BODY_DETAIL to StarfieldPrefs.RESOLVED_BODY_DETAIL_HIGH,
            StarfieldPrefs.KEY_FOREGROUND_ENCOUNTER_FREQUENCY to 100,
            StarfieldPrefs.KEY_STAR_COUNT to StarfieldPrefs.MAX_STAR_COUNT,
            StarfieldPrefs.KEY_FLIGHT_SPEED to 34,
            StarfieldPrefs.KEY_STAR_DIRECTION_DRIFT to 22,
            StarfieldPrefs.KEY_SYSTEM_CHANCE to 35,
            StarfieldPrefs.KEY_BINARY_CHANCE to 24,
            StarfieldPrefs.KEY_GALACTIC_PLANE to 72,
            StarfieldPrefs.KEY_STAR_CLUSTERS to 68,
            StarfieldPrefs.KEY_INTERSTELLAR_DUST to 52,
            StarfieldPrefs.KEY_PLANET_MIN_BRIGHTNESS to 22,
            StarfieldPrefs.KEY_PLANET_MAX_BRIGHTNESS to 190,
            StarfieldPrefs.KEY_NEBULA_COUNT to 16,
            StarfieldPrefs.KEY_NEBULA_BRIGHTNESS to 100,
            StarfieldPrefs.KEY_COMET_FREQUENCY to 34,
            StarfieldPrefs.KEY_BLACK_HOLE_CHANCE to 28,
            StarfieldPrefs.KEY_BLACK_HOLES to true,
            StarfieldPrefs.KEY_GLOW to true,
            StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR to StarfieldPrefs.POWER_SAVE_IGNORE
        )
    )

    private fun presetValues(vararg overrides: Pair<String, Any>): Map<String, Any> {
        return presetKeys().associate { it.key to it.defaultValue }.toMutableMap().apply {
            // A performance or visual preset must not re-enable unwanted motion or flashes.
            put(StarfieldPrefs.KEY_REDUCED_MOTION, prefs.getBoolean(StarfieldPrefs.KEY_REDUCED_MOTION, false))
            put(StarfieldPrefs.KEY_BRIGHT_EVENTS, prefs.getBoolean(StarfieldPrefs.KEY_BRIGHT_EVENTS, true))
            overrides.forEach { (key, value) -> put(key, value) }
        }
    }

    private fun presetKeys(): List<PresetKey> = listOf(
        PresetKey(StarfieldPrefs.KEY_REDUCED_MOTION, false),
        PresetKey(StarfieldPrefs.KEY_BRIGHT_EVENTS, true),
        PresetKey(StarfieldPrefs.KEY_BACKGROUND_BRIGHTNESS, 100),
        PresetKey(StarfieldPrefs.KEY_ECONOMICAL_CLOUDS, false),
        PresetKey(StarfieldPrefs.KEY_STAR_COUNT, StarfieldPrefs.DEFAULT_STAR_COUNT),
        PresetKey(StarfieldPrefs.KEY_TARGET_FPS, StarfieldPrefs.DEFAULT_TARGET_FPS),
        PresetKey(StarfieldPrefs.KEY_ADAPTIVE_QUALITY, StarfieldPrefs.DEFAULT_ADAPTIVE_QUALITY),
        PresetKey(StarfieldPrefs.KEY_ASTRONOMY_STYLE, StarfieldPrefs.DEFAULT_ASTRONOMY_STYLE),
        PresetKey(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, StarfieldPrefs.DEFAULT_DEEP_SKY_AMOUNT_PERCENT),
        PresetKey(StarfieldPrefs.KEY_RESOLVED_BODY_DETAIL, StarfieldPrefs.DEFAULT_RESOLVED_BODY_DETAIL),
        PresetKey(StarfieldPrefs.KEY_FOREGROUND_ENCOUNTER_FREQUENCY, StarfieldPrefs.DEFAULT_FOREGROUND_ENCOUNTER_FREQUENCY_PERCENT),
        PresetKey(StarfieldPrefs.KEY_FLIGHT_SPEED, StarfieldPrefs.DEFAULT_FLIGHT_SPEED_PERCENT),
        PresetKey(StarfieldPrefs.KEY_SYSTEM_CHANCE, StarfieldPrefs.DEFAULT_SYSTEM_CHANCE_PERCENT),
        PresetKey(StarfieldPrefs.KEY_PLANET_MIN_BRIGHTNESS, StarfieldPrefs.DEFAULT_PLANET_MIN_BRIGHTNESS_PERCENT),
        PresetKey(StarfieldPrefs.KEY_PLANET_MAX_BRIGHTNESS, StarfieldPrefs.DEFAULT_PLANET_MAX_BRIGHTNESS_PERCENT),
        PresetKey(StarfieldPrefs.KEY_BINARY_CHANCE, StarfieldPrefs.DEFAULT_BINARY_CHANCE_PERCENT),
        PresetKey(StarfieldPrefs.KEY_STAR_DIRECTION_DRIFT, StarfieldPrefs.DEFAULT_STAR_DIRECTION_DRIFT_PERCENT),
        PresetKey(StarfieldPrefs.KEY_GALACTIC_PLANE, StarfieldPrefs.DEFAULT_GALACTIC_PLANE_PERCENT),
        PresetKey(StarfieldPrefs.KEY_STAR_CLUSTERS, StarfieldPrefs.DEFAULT_STAR_CLUSTER_PERCENT),
        PresetKey(StarfieldPrefs.KEY_INTERSTELLAR_DUST, StarfieldPrefs.DEFAULT_INTERSTELLAR_DUST_PERCENT),
        PresetKey(StarfieldPrefs.KEY_NEBULA_COUNT, StarfieldPrefs.DEFAULT_NEBULA_COUNT),
        PresetKey(StarfieldPrefs.KEY_BLACK_HOLE_CHANCE, StarfieldPrefs.DEFAULT_BLACK_HOLE_CHANCE_PERCENT),
        PresetKey(StarfieldPrefs.KEY_NEBULA_BRIGHTNESS, StarfieldPrefs.DEFAULT_NEBULA_BRIGHTNESS_PERCENT),
        PresetKey(StarfieldPrefs.KEY_NEBULA_MOTION, StarfieldPrefs.DEFAULT_NEBULA_MOTION_PERCENT),
        PresetKey(StarfieldPrefs.KEY_STAR_MIN_BRIGHTNESS, StarfieldPrefs.DEFAULT_STAR_MIN_BRIGHTNESS_PERCENT),
        PresetKey(StarfieldPrefs.KEY_STAR_MAX_BRIGHTNESS, StarfieldPrefs.DEFAULT_STAR_MAX_BRIGHTNESS_PERCENT),
        PresetKey(StarfieldPrefs.KEY_TRAILS, StarfieldPrefs.DEFAULT_TRAILS),
        PresetKey(StarfieldPrefs.KEY_ORBIT_LINES, StarfieldPrefs.DEFAULT_ORBIT_LINES),
        PresetKey(StarfieldPrefs.KEY_GLOW, StarfieldPrefs.DEFAULT_GLOW),
        PresetKey(StarfieldPrefs.KEY_NEBULAS, StarfieldPrefs.DEFAULT_NEBULAS),
        PresetKey(StarfieldPrefs.KEY_BLACK_HOLES, StarfieldPrefs.DEFAULT_BLACK_HOLES),
        PresetKey(StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR, StarfieldPrefs.DEFAULT_POWER_SAVE_BEHAVIOR),
        PresetKey(StarfieldPrefs.KEY_PALETTE, StarfieldPrefs.DEFAULT_PALETTE),
        PresetKey(StarfieldPrefs.KEY_VIGNETTE, StarfieldPrefs.DEFAULT_VIGNETTE),
        PresetKey(StarfieldPrefs.KEY_STAR_TEMPERATURE, StarfieldPrefs.DEFAULT_STAR_TEMPERATURE_PERCENT),
        PresetKey(StarfieldPrefs.KEY_COMET_FREQUENCY, StarfieldPrefs.DEFAULT_COMET_FREQUENCY_PERCENT),
        PresetKey(StarfieldPrefs.KEY_NEBULA_PALETTE_INTENSITY, StarfieldPrefs.DEFAULT_NEBULA_PALETTE_INTENSITY_PERCENT)
    )

    private fun currentPreset(name: String): Preset {
        flushSliders()
        val values = presetKeys().associate { presetKey ->
            val value = when (val default = presetKey.defaultValue) {
                is Boolean -> prefs.getBoolean(presetKey.key, default)
                is Int -> prefs.getInt(presetKey.key, default)
                is String -> prefs.getString(presetKey.key, default) ?: default
                else -> default
            }
            presetKey.key to value
        }
        return Preset(name, values)
    }

    private fun showSavePresetDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.label_preset_name)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.label_save_current_settings))
            .setView(input)
            .setPositiveButton(getString(R.string.label_save)) { _, _ ->
                val name = input.text.toString().trim().take(48)
                if (name.isBlank()) {
                    Toast.makeText(this, getString(R.string.label_preset_name_is_required), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val presets = customPresets()
                    .filterNot { it.name.equals(name, ignoreCase = true) }
                    .plus(currentPreset(name))
                    .sortedBy { it.name.lowercase() }
                saveCustomPresets(presets)
                Toast.makeText(this, getString(R.string.preset_saved, name), Toast.LENGTH_SHORT).show()
                recreate()
            }
            .setNegativeButton(getString(R.string.label_cancel), null)
            .show()
    }

    private fun deleteCustomPreset(name: String) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.label_delete_preset))
            .setMessage(getString(R.string.delete_named_preset, name))
            .setPositiveButton(getString(R.string.label_delete)) { _, _ ->
                saveCustomPresets(customPresets().filterNot { it.name == name })
                Toast.makeText(this, getString(R.string.preset_deleted, name), Toast.LENGTH_SHORT).show()
                recreate()
            }
            .setNegativeButton(getString(R.string.label_cancel), null)
            .show()
    }

    private fun exportCustomPresets() {
        val presets = customPresets()
        if (presets.isEmpty()) {
            Toast.makeText(this, getString(R.string.label_no_saved_presets_to_export), Toast.LENGTH_SHORT).show()
            return
        }
        val json = customPresetsExportJson(presets)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.label_starfield_nextgen_custom_presets))
            putExtra(Intent.EXTRA_TEXT, json)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.label_export_saved_presets_dialog)))
    }

    private fun showImportPresetDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.label_paste_exported_preset_json)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 5
            setSingleLine(false)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.label_import_saved_presets_dialog))
            .setView(input)
            .setPositiveButton(getString(R.string.label_import)) { _, _ ->
                val imported = try {
                    parseCustomPresets(input.text.toString())
                } catch (_: Exception) {
                    emptyList()
                }
                if (imported.isEmpty()) {
                    Toast.makeText(this, getString(R.string.label_no_valid_presets_found), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val merged = (customPresets() + imported)
                    .associateBy { it.name.lowercase() }
                    .values
                    .sortedBy { it.name.lowercase() }
                saveCustomPresets(merged)
                Toast.makeText(this, getString(R.string.import_count, imported.size), Toast.LENGTH_SHORT).show()
                recreate()
            }
            .setNegativeButton(getString(R.string.label_cancel), null)
            .show()
    }

    private fun customPresets(): List<Preset> {
        val raw = prefs.getString(StarfieldPrefs.KEY_CUSTOM_PRESETS_JSON, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            parseCustomPresets(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveCustomPresets(presets: List<Preset>) {
        prefs.edit()
            .putString(StarfieldPrefs.KEY_CUSTOM_PRESETS_JSON, customPresetsExportJson(presets))
            .apply()
    }

    private fun customPresetsExportJson(presets: List<Preset>): String {
        return JSONObject()
            .put("format", "starfield-nextgen-presets")
            .put("version", 2)
            .put("presets", presetsToJsonArray(presets))
            .toString(2)
    }

    private fun presetsToJsonArray(presets: List<Preset>): JSONArray {
        val array = JSONArray()
        presets.forEach { preset ->
            val values = JSONObject()
            preset.values.forEach { (key, value) ->
                values.put(key, value)
            }
            array.put(
                JSONObject()
                    .put("name", preset.name)
                    .put("values", values)
            )
        }
        return array
    }

    private fun parseCustomPresets(raw: String): List<Preset> {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return emptyList()
        val array = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            JSONObject(trimmed).optJSONArray("presets") ?: JSONArray()
        }
        val presetKeys = presetKeys()
        val presets = ArrayList<Preset>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = item.optString("name").trim().take(48)
            val valuesObject = item.optJSONObject("values") ?: continue
            if (name.isBlank()) continue
            val values = LinkedHashMap<String, Any>()
            presetKeys.forEach { presetKey ->
                if (!valuesObject.has(presetKey.key)) return@forEach
                when (val default = presetKey.defaultValue) {
                    is Boolean -> values[presetKey.key] = valuesObject.optBoolean(presetKey.key, default)
                    is Int -> values[presetKey.key] = valuesObject.optInt(presetKey.key, default)
                    is String -> values[presetKey.key] = valuesObject.optString(presetKey.key, default)
                }
            }
            if (values.isNotEmpty()) presets.add(Preset(name, values))
        }
        return presets
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
