package com.sundek.starfieldnextgen

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.sundek.starfieldnextgen.render.GlStarfieldRenderer
import com.sundek.starfieldnextgen.settings.WallpaperSettingsActivity
import com.sundek.starfieldnextgen.wallpaper.StarfieldWallpaperService
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class MainActivity : Activity() {
    private lateinit var previewView: StarfieldPreviewView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        previewView = StarfieldPreviewView(this)
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(5, 7, 13))
            addView(
                previewView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            addView(controlPanel(), panelLayoutParams())
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        previewView.onResume()
    }

    override fun onPause() {
        previewView.onPause()
        super.onPause()
    }

    private fun controlPanel(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(18), dp(22), dp(22))
            setBackgroundColor(Color.argb(206, 5, 7, 13))

            addView(TextView(this@MainActivity).apply {
                text = "Starfield NextGen"
                textSize = 28f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

            addView(TextView(this@MainActivity).apply {
                text = "Live wallpaper preview"
                textSize = 14f
                setTextColor(Color.rgb(184, 199, 232))
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(14))
            }, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

            addView(actionButton("Open Preview") { openWallpaperPreview() })
            addView(actionButton("Settings") {
                startActivity(Intent(this@MainActivity, WallpaperSettingsActivity::class.java))
            })
            addView(actionButton("Wallpaper Picker") { openWallpaperChooser() })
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
            Toast.makeText(this, "Opening wallpaper picker.", Toast.LENGTH_SHORT).show()
            openWallpaperChooser()
        }
    }

    private fun openWallpaperChooser() {
        startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private class StarfieldPreviewView(context: Context) : GLSurfaceView(context) {
        private val handler = Handler(Looper.getMainLooper())
        private var active = false
        private val frameTick = object : Runnable {
            override fun run() {
                if (!active) return
                requestRender()
                handler.postDelayed(this, 66L)
            }
        }

        init {
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 0, 0)
            setRenderer(PreviewRenderer(context.applicationContext))
            renderMode = RENDERMODE_WHEN_DIRTY
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            startTicker()
        }

        override fun onDetachedFromWindow() {
            stopTicker()
            super.onDetachedFromWindow()
        }

        override fun onResume() {
            super.onResume()
            startTicker()
        }

        override fun onPause() {
            stopTicker()
            super.onPause()
        }

        private fun startTicker() {
            if (active) return
            active = true
            handler.post(frameTick)
        }

        private fun stopTicker() {
            active = false
            handler.removeCallbacks(frameTick)
        }
    }

    private class PreviewRenderer(context: Context) : GLSurfaceView.Renderer {
        private val renderer = GlStarfieldRenderer(context)
        private var startNs = 0L
        private var lastFrameNs = 0L
        private var nextSettingsReloadNs = 0L

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            startNs = System.nanoTime()
            lastFrameNs = 0L
            renderer.init()
            renderer.reloadSettings()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            renderer.resize(width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            val nowNs = System.nanoTime()
            if (nowNs >= nextSettingsReloadNs) {
                renderer.reloadSettings()
                nextSettingsReloadNs = nowNs + 500_000_000L
            }
            val dt = if (lastFrameNs == 0L) 1f / 18f else (nowNs - lastFrameNs) / 1_000_000_000f
            lastFrameNs = nowNs
            val timeSeconds = (nowNs - startNs) / 1_000_000_000f
            renderer.draw(dt, timeSeconds)
        }
    }
}
