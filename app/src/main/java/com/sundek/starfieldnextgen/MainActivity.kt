package com.sundek.starfieldnextgen

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.starfieldwallpaper.app.R
import com.sundek.starfieldnextgen.settings.PreviewPresentation
import com.sundek.starfieldnextgen.settings.StarfieldPrefs
import com.sundek.starfieldnextgen.settings.WallpaperSettingsActivity
import com.sundek.starfieldnextgen.wallpaper.StarfieldSurface
import com.sundek.starfieldnextgen.wallpaper.StarfieldWallpaperService

class MainActivity : Activity() {
    private lateinit var host: StarfieldSurface
    private lateinit var controlPanelView: ScrollView
    private lateinit var previewStatus: TextView
    private var previewToast: Toast? = null
    private val showcaseUiHandler = Handler(Looper.getMainLooper())
    private val restoreControlsAfterShowcase = Runnable {
        if (::controlPanelView.isInitialized) controlPanelView.visibility = View.VISIBLE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        host = StarfieldSurface(this, preview = true, onStats = { actual, requested, quality ->
            previewStatus.text = if (actual == 0) getString(R.string.paused_preview)
                else getString(R.string.live_stats, actual, requested, quality)
        }, onPresented = ::showPreviewPresentation)
        val previewView = SurfaceView(this).apply {
            holder.addCallback(host)
            contentDescription = getString(R.string.toggle_controls)
            setOnClickListener {
                showcaseUiHandler.removeCallbacks(restoreControlsAfterShowcase)
                controlPanelView.visibility = if (controlPanelView.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        controlPanelView = ScrollView(this).apply {
            addView(controlPanel())
            padForSystemBars()
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(5, 7, 13))
            addView(
                previewView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            addView(controlPanelView, panelLayoutParams())
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        showcaseUiHandler.removeCallbacks(restoreControlsAfterShowcase)
        controlPanelView.visibility = if (
            StarfieldPrefs.previewAllSessionActive(StarfieldPrefs.prefs(this))
        ) {
            View.GONE
        } else {
            View.VISIBLE
        }
        host.setVisible(true)
    }

    override fun onPause() {
        host.setVisible(false)
        showcaseUiHandler.removeCallbacks(restoreControlsAfterShowcase)
        previewToast?.cancel()
        previewToast = null
        super.onPause()
    }

    override fun onDestroy() {
        showcaseUiHandler.removeCallbacks(restoreControlsAfterShowcase)
        previewToast?.cancel()
        previewToast = null
        host.close()
        super.onDestroy()
    }

    private fun showPreviewPresentation(presentation: PreviewPresentation) {
        controlPanelView.visibility = View.GONE
        showcaseUiHandler.removeCallbacks(restoreControlsAfterShowcase)
        if (presentation.sequencePosition != null && presentation.sequenceTotal != null) {
            if (presentation.sequencePosition == presentation.sequenceTotal) {
                // The durable queue closes as soon as its final frame is acknowledged,
                // but the renderer intentionally holds that last morphology for twelve
                // more seconds. Keep the canvas immersive through the full hold.
                showcaseUiHandler.postDelayed(restoreControlsAfterShowcase, 12_150L)
            }
        } else {
            // Individual previews remain active longer, but a short uncluttered reveal
            // makes the selected morphology easy to inspect before controls return.
            showcaseUiHandler.postDelayed(restoreControlsAfterShowcase, 5_000L)
        }
        previewToast?.cancel()
        previewToast = Toast.makeText(
            this,
            presentation.announcementText,
            Toast.LENGTH_LONG
        ).also { it.show() }
    }

    private fun controlPanel(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(18), dp(22), dp(22))
            setBackgroundColor(Color.argb(206, 5, 7, 13))

            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.app_name)
                textSize = 28f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

            addView(TextView(this@MainActivity).apply {
                previewStatus = this
                text = getString(R.string.label_live_wallpaper_preview)
                textSize = 14f
                setTextColor(Color.rgb(184, 199, 232))
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(14))
            }, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

            addView(actionButton(getString(R.string.label_set_live_wallpaper)) { openWallpaperPreview() })
            addView(actionButton(getString(R.string.label_settings)) {
                startActivity(Intent(this@MainActivity, WallpaperSettingsActivity::class.java))
            })
            addView(actionButton(getString(R.string.label_wallpaper_picker)) { openWallpaperChooser() })
        }
    }

    private fun panelLayoutParams(): FrameLayout.LayoutParams {
        return FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        )
    }

    private fun actionButton(text: String, action: () -> Unit): MaterialButton {
        return MaterialButton(this).apply {
            this.text = text
            isAllCaps = false
            setTextColor(Color.rgb(247, 250, 255))
            setBackgroundColor(Color.rgb(24, 32, 51))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
            setOnClickListener { action() }
        }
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
