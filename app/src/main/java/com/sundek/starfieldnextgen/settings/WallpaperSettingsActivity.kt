package com.sundek.starfieldnextgen.settings

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial

class WallpaperSettingsActivity : Activity() {
    private val prefs by lazy { StarfieldPrefs.prefs(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Starfield Settings"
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

        root.addView(header("Starfield Settings"))
        root.addView(section("Presets") {
            addView(presetRow())
        })
        root.addView(section("Performance") {
            addView(fpsSelector())
            addView(powerSaveSelector())
        })
        root.addView(section("Space Density") {
            addView(intSlider("Star density", StarfieldPrefs.KEY_STAR_COUNT, StarfieldPrefs.MIN_STAR_COUNT, StarfieldPrefs.MAX_STAR_COUNT, StarfieldPrefs.DEFAULT_STAR_COUNT, " stars"))
            addView(intSlider("Galactic plane band", StarfieldPrefs.KEY_GALACTIC_PLANE, 0, 100, StarfieldPrefs.DEFAULT_GALACTIC_PLANE_PERCENT, "%"))
            addView(intSlider("Interstellar dust", StarfieldPrefs.KEY_INTERSTELLAR_DUST, 0, 100, StarfieldPrefs.DEFAULT_INTERSTELLAR_DUST_PERCENT, "%"))
            addView(intSlider("Star clusters", StarfieldPrefs.KEY_STAR_CLUSTERS, 0, 100, StarfieldPrefs.DEFAULT_STAR_CLUSTER_PERCENT, "%"))
        })
        root.addView(section("Flight Feel") {
            addView(intSlider("Flight speed", StarfieldPrefs.KEY_FLIGHT_SPEED, 1, 100, StarfieldPrefs.DEFAULT_FLIGHT_SPEED_PERCENT, "%"))
            addView(intSlider("Direction drift", StarfieldPrefs.KEY_STAR_DIRECTION_DRIFT, 0, 100, StarfieldPrefs.DEFAULT_STAR_DIRECTION_DRIFT_PERCENT, "%"))
        })
        root.addView(section("Solar-System Flybys") {
            addView(intSlider("Close system frequency", StarfieldPrefs.KEY_SYSTEM_CHANCE, 0, 35, StarfieldPrefs.DEFAULT_SYSTEM_CHANCE_PERCENT, "%"))
            addView(intSlider("Binary-star chance", StarfieldPrefs.KEY_BINARY_CHANCE, 0, 50, StarfieldPrefs.DEFAULT_BINARY_CHANCE_PERCENT, "%"))
            addView(intSlider("Minimum planet brightness", StarfieldPrefs.KEY_PLANET_MIN_BRIGHTNESS, 0, 100, StarfieldPrefs.DEFAULT_PLANET_MIN_BRIGHTNESS_PERCENT, "%"))
            addView(intSlider("Maximum planet brightness", StarfieldPrefs.KEY_PLANET_MAX_BRIGHTNESS, 10, 200, StarfieldPrefs.DEFAULT_PLANET_MAX_BRIGHTNESS_PERCENT, "%"))
        })
        root.addView(section("Rare Events") {
            addView(switchRow("Occasional black holes", StarfieldPrefs.KEY_BLACK_HOLES, StarfieldPrefs.DEFAULT_BLACK_HOLES))
            addView(intSlider("Black-hole chance", StarfieldPrefs.KEY_BLACK_HOLE_CHANCE, 0, 100, StarfieldPrefs.DEFAULT_BLACK_HOLE_CHANCE_PERCENT, "%"))
            addView(intSlider("Comet frequency", StarfieldPrefs.KEY_COMET_FREQUENCY, 0, 100, StarfieldPrefs.DEFAULT_COMET_FREQUENCY_PERCENT, "%"))
        })
        root.addView(section("Nebulas") {
            addView(switchRow("Random nebula clouds", StarfieldPrefs.KEY_NEBULAS, StarfieldPrefs.DEFAULT_NEBULAS))
            addView(intSlider("Nebula amount", StarfieldPrefs.KEY_NEBULA_COUNT, 0, 20, StarfieldPrefs.DEFAULT_NEBULA_COUNT, " clouds"))
            addView(intSlider("Nebula brightness", StarfieldPrefs.KEY_NEBULA_BRIGHTNESS, 1, 100, StarfieldPrefs.DEFAULT_NEBULA_BRIGHTNESS_PERCENT, "%"))
            addView(intSlider("Nebula motion", StarfieldPrefs.KEY_NEBULA_MOTION, 0, 100, StarfieldPrefs.DEFAULT_NEBULA_MOTION_PERCENT, "%"))
            addView(intSlider("Palette intensity", StarfieldPrefs.KEY_NEBULA_PALETTE_INTENSITY, 0, 100, StarfieldPrefs.DEFAULT_NEBULA_PALETTE_INTENSITY_PERCENT, "%"))
        })
        root.addView(section("Visual Details") {
            addView(paletteSelector())
            addView(intSlider("Star temperature", StarfieldPrefs.KEY_STAR_TEMPERATURE, -100, 100, StarfieldPrefs.DEFAULT_STAR_TEMPERATURE_PERCENT, "%"))
            addView(switchRow("Subtle vignette", StarfieldPrefs.KEY_VIGNETTE, StarfieldPrefs.DEFAULT_VIGNETTE))
            addView(switchRow("Motion trails", StarfieldPrefs.KEY_TRAILS, StarfieldPrefs.DEFAULT_TRAILS))
            addView(switchRow("Faint orbit guide lines", StarfieldPrefs.KEY_ORBIT_LINES, StarfieldPrefs.DEFAULT_ORBIT_LINES))
            addView(switchRow("Soft star glow", StarfieldPrefs.KEY_GLOW, StarfieldPrefs.DEFAULT_GLOW))
        })

        scroll.addView(root)
        setContentView(scroll)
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

    private fun presetRow(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(presetButton("Battery") { applyBatteryPreset() })
            addView(presetButton("Balanced") { applyBalancedPreset() })
            addView(presetButton("Cinematic") { applyCinematicPreset() })
            addView(presetButton("Max") { applyMaxPreset() })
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
                Toast.makeText(this@WallpaperSettingsActivity, "$label preset applied", Toast.LENGTH_SHORT).show()
                recreate()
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
        return labeledBlock("FPS limit", group)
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
        addToggleButton(group, pauseId, "Pause on Battery Saver", current == StarfieldPrefs.POWER_SAVE_PAUSE)
        addToggleButton(group, capId, "Cap to 30 FPS", current == StarfieldPrefs.POWER_SAVE_CAP_30)
        addToggleButton(group, ignoreId, "Ignore Battery Saver", current == StarfieldPrefs.POWER_SAVE_IGNORE)
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val value = when (checkedId) {
                capId -> StarfieldPrefs.POWER_SAVE_CAP_30
                ignoreId -> StarfieldPrefs.POWER_SAVE_IGNORE
                else -> StarfieldPrefs.POWER_SAVE_PAUSE
            }
            prefs.edit().putString(StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR, value).apply()
        }
        return labeledBlock("Battery Saver behavior", group)
    }

    private fun paletteSelector(): View {
        val current = prefs.getInt(StarfieldPrefs.KEY_PALETTE, StarfieldPrefs.DEFAULT_PALETTE)
        val group = MaterialButtonToggleGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
            orientation = LinearLayout.VERTICAL
        }
        addToggleButton(group, StarfieldPrefs.PALETTE_NATURAL + 2000, "Natural", current == StarfieldPrefs.PALETTE_NATURAL)
        addToggleButton(group, StarfieldPrefs.PALETTE_AURORA + 2000, "Aurora", current == StarfieldPrefs.PALETTE_AURORA)
        addToggleButton(group, StarfieldPrefs.PALETTE_MAGENTA + 2000, "Magenta", current == StarfieldPrefs.PALETTE_MAGENTA)
        addToggleButton(group, StarfieldPrefs.PALETTE_DEEP_SPACE + 2000, "Deep Space", current == StarfieldPrefs.PALETTE_DEEP_SPACE)
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) prefs.edit().putInt(StarfieldPrefs.KEY_PALETTE, checkedId - 2000).apply()
        }
        return labeledBlock("Palette", group)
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
            text = "$label: $current$suffix"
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
                labelView.text = "$label: $rounded$suffix"
                if (fromUser) prefs.edit().putInt(key, rounded).apply()
            }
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

    private fun applyBatteryPreset() {
        prefs.edit()
            .putInt(StarfieldPrefs.KEY_TARGET_FPS, 30)
            .putInt(StarfieldPrefs.KEY_STAR_COUNT, 2400)
            .putInt(StarfieldPrefs.KEY_SYSTEM_CHANCE, 6)
            .putInt(StarfieldPrefs.KEY_BINARY_CHANCE, 4)
            .putInt(StarfieldPrefs.KEY_GALACTIC_PLANE, 22)
            .putInt(StarfieldPrefs.KEY_STAR_CLUSTERS, 10)
            .putInt(StarfieldPrefs.KEY_PLANET_MIN_BRIGHTNESS, 6)
            .putInt(StarfieldPrefs.KEY_PLANET_MAX_BRIGHTNESS, 115)
            .putInt(StarfieldPrefs.KEY_INTERSTELLAR_DUST, 12)
            .putInt(StarfieldPrefs.KEY_NEBULA_COUNT, 3)
            .putInt(StarfieldPrefs.KEY_NEBULA_BRIGHTNESS, 62)
            .putInt(StarfieldPrefs.KEY_COMET_FREQUENCY, 4)
            .putBoolean(StarfieldPrefs.KEY_BLACK_HOLES, false)
            .putBoolean(StarfieldPrefs.KEY_GLOW, true)
            .putString(StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR, StarfieldPrefs.POWER_SAVE_PAUSE)
            .apply()
    }

    private fun applyBalancedPreset() {
        prefs.edit()
            .putInt(StarfieldPrefs.KEY_TARGET_FPS, StarfieldPrefs.DEFAULT_TARGET_FPS)
            .putInt(StarfieldPrefs.KEY_STAR_COUNT, StarfieldPrefs.DEFAULT_STAR_COUNT)
            .putInt(StarfieldPrefs.KEY_SYSTEM_CHANCE, StarfieldPrefs.DEFAULT_SYSTEM_CHANCE_PERCENT)
            .putInt(StarfieldPrefs.KEY_BINARY_CHANCE, StarfieldPrefs.DEFAULT_BINARY_CHANCE_PERCENT)
            .putInt(StarfieldPrefs.KEY_GALACTIC_PLANE, StarfieldPrefs.DEFAULT_GALACTIC_PLANE_PERCENT)
            .putInt(StarfieldPrefs.KEY_STAR_CLUSTERS, StarfieldPrefs.DEFAULT_STAR_CLUSTER_PERCENT)
            .putInt(StarfieldPrefs.KEY_PLANET_MIN_BRIGHTNESS, StarfieldPrefs.DEFAULT_PLANET_MIN_BRIGHTNESS_PERCENT)
            .putInt(StarfieldPrefs.KEY_PLANET_MAX_BRIGHTNESS, StarfieldPrefs.DEFAULT_PLANET_MAX_BRIGHTNESS_PERCENT)
            .putInt(StarfieldPrefs.KEY_INTERSTELLAR_DUST, StarfieldPrefs.DEFAULT_INTERSTELLAR_DUST_PERCENT)
            .putInt(StarfieldPrefs.KEY_NEBULA_COUNT, StarfieldPrefs.DEFAULT_NEBULA_COUNT)
            .putInt(StarfieldPrefs.KEY_NEBULA_BRIGHTNESS, StarfieldPrefs.DEFAULT_NEBULA_BRIGHTNESS_PERCENT)
            .putInt(StarfieldPrefs.KEY_COMET_FREQUENCY, StarfieldPrefs.DEFAULT_COMET_FREQUENCY_PERCENT)
            .putBoolean(StarfieldPrefs.KEY_BLACK_HOLES, StarfieldPrefs.DEFAULT_BLACK_HOLES)
            .putBoolean(StarfieldPrefs.KEY_GLOW, StarfieldPrefs.DEFAULT_GLOW)
            .putString(StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR, StarfieldPrefs.DEFAULT_POWER_SAVE_BEHAVIOR)
            .apply()
    }

    private fun applyCinematicPreset() {
        prefs.edit()
            .putInt(StarfieldPrefs.KEY_TARGET_FPS, 60)
            .putInt(StarfieldPrefs.KEY_STAR_COUNT, 7200)
            .putInt(StarfieldPrefs.KEY_SYSTEM_CHANCE, 24)
            .putInt(StarfieldPrefs.KEY_BINARY_CHANCE, 16)
            .putInt(StarfieldPrefs.KEY_GALACTIC_PLANE, 54)
            .putInt(StarfieldPrefs.KEY_STAR_CLUSTERS, 42)
            .putInt(StarfieldPrefs.KEY_PLANET_MIN_BRIGHTNESS, 16)
            .putInt(StarfieldPrefs.KEY_PLANET_MAX_BRIGHTNESS, 170)
            .putInt(StarfieldPrefs.KEY_INTERSTELLAR_DUST, 34)
            .putInt(StarfieldPrefs.KEY_NEBULA_COUNT, 10)
            .putInt(StarfieldPrefs.KEY_NEBULA_BRIGHTNESS, 92)
            .putInt(StarfieldPrefs.KEY_COMET_FREQUENCY, 18)
            .putInt(StarfieldPrefs.KEY_BLACK_HOLE_CHANCE, 18)
            .putBoolean(StarfieldPrefs.KEY_BLACK_HOLES, true)
            .putBoolean(StarfieldPrefs.KEY_GLOW, true)
            .putString(StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR, StarfieldPrefs.POWER_SAVE_IGNORE)
            .apply()
    }

    private fun applyMaxPreset() {
        prefs.edit()
            .putInt(StarfieldPrefs.KEY_TARGET_FPS, 120)
            .putInt(StarfieldPrefs.KEY_STAR_COUNT, StarfieldPrefs.MAX_STAR_COUNT)
            .putInt(StarfieldPrefs.KEY_SYSTEM_CHANCE, 35)
            .putInt(StarfieldPrefs.KEY_BINARY_CHANCE, 24)
            .putInt(StarfieldPrefs.KEY_GALACTIC_PLANE, 72)
            .putInt(StarfieldPrefs.KEY_STAR_CLUSTERS, 68)
            .putInt(StarfieldPrefs.KEY_PLANET_MIN_BRIGHTNESS, 22)
            .putInt(StarfieldPrefs.KEY_PLANET_MAX_BRIGHTNESS, 190)
            .putInt(StarfieldPrefs.KEY_INTERSTELLAR_DUST, 52)
            .putInt(StarfieldPrefs.KEY_NEBULA_COUNT, 16)
            .putInt(StarfieldPrefs.KEY_NEBULA_BRIGHTNESS, 100)
            .putInt(StarfieldPrefs.KEY_COMET_FREQUENCY, 34)
            .putInt(StarfieldPrefs.KEY_BLACK_HOLE_CHANCE, 28)
            .putBoolean(StarfieldPrefs.KEY_BLACK_HOLES, true)
            .putBoolean(StarfieldPrefs.KEY_GLOW, true)
            .putString(StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR, StarfieldPrefs.POWER_SAVE_IGNORE)
            .apply()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
