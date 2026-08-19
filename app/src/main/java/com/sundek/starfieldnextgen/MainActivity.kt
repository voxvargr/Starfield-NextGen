package com.sundek.starfieldnextgen

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.sundek.starfieldnextgen.render.GlStarfieldRenderer
import com.sundek.starfieldnextgen.settings.PreviewPresentation
import com.sundek.starfieldnextgen.settings.StarfieldPrefs
import com.sundek.starfieldnextgen.settings.WallpaperSettingsActivity
import com.sundek.starfieldnextgen.wallpaper.StarfieldWallpaperService
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class MainActivity : Activity() {
    private lateinit var previewView: StarfieldPreviewView
    private lateinit var controlPanelView: LinearLayout
    private var previewToast: Toast? = null
    private val showcaseUiHandler = Handler(Looper.getMainLooper())
    private val restoreControlsAfterShowcase = Runnable {
        if (::controlPanelView.isInitialized) controlPanelView.visibility = View.VISIBLE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        previewView = StarfieldPreviewView(this, ::showPreviewPresentation)
        controlPanelView = controlPanel()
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

    override fun onStart() {
        super.onStart()
        previewView.onHostStart()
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
        previewView.onHostResume()
    }

    override fun onPause() {
        previewView.onHostPause()
        showcaseUiHandler.removeCallbacks(restoreControlsAfterShowcase)
        previewToast?.cancel()
        previewToast = null
        super.onPause()
    }

    override fun onStop() {
        previewView.onHostStop()
        super.onStop()
    }

    override fun onDestroy() {
        showcaseUiHandler.removeCallbacks(restoreControlsAfterShowcase)
        previewToast?.cancel()
        previewToast = null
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

    private class StarfieldPreviewView(
        context: Context,
        onPreviewPresented: (PreviewPresentation) -> Unit
    ) : GLSurfaceView(context),
        SharedPreferences.OnSharedPreferenceChangeListener {
        private val handler = Handler(Looper.getMainLooper())
        private val prefs = StarfieldPrefs.prefs(context.applicationContext)
        private val powerManager = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        @Volatile private var active = false
        private var prefsRegistered = false
        private var glLifecyclePaused = false
        private val frameTick = object : Runnable {
            override fun run() {
                if (!active) return
                requestRender()
                handler.postDelayed(this, frameDelayMs())
            }
        }

        init {
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 0, 0)
            // Preserve compiled programs across genuine background/foreground cycles.
            // The in-app Settings screen is translucent and only pauses the frame ticker,
            // so its common round trip keeps both this context and its SurfaceView alive.
            setPreserveEGLContextOnPause(true)
            setRenderer(
                PreviewRenderer(
                    context = context.applicationContext,
                    canAcknowledgePresentation = { active && isAttachedToWindow },
                    onPreviewPresented = { presentation ->
                        handler.post {
                            if (active && isAttachedToWindow) {
                                onPreviewPresented(presentation)
                            }
                        }
                    }
                )
            )
            renderMode = RENDERMODE_WHEN_DIRTY
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
        }

        override fun onDetachedFromWindow() {
            stopTicker()
            unregisterPrefsListener()
            super.onDetachedFromWindow()
        }

        fun onHostStart() {
            if (!glLifecyclePaused) return
            super.onResume()
            glLifecyclePaused = false
        }

        fun onHostResume() {
            registerPrefsListener()
            startTicker()
        }

        fun onHostPause() {
            stopTicker()
            unregisterPrefsListener()
        }

        fun onHostStop() {
            if (glLifecyclePaused) return
            super.onPause()
            glLifecyclePaused = true
        }

        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
            if (key == StarfieldPrefs.KEY_TARGET_FPS || key == StarfieldPrefs.KEY_POWER_SAVE_BEHAVIOR) {
                restartTicker()
                requestRender()
            }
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

        private fun restartTicker() {
            if (!active) return
            handler.removeCallbacks(frameTick)
            handler.post(frameTick)
        }

        private fun registerPrefsListener() {
            if (prefsRegistered) return
            prefs.registerOnSharedPreferenceChangeListener(this)
            prefsRegistered = true
        }

        private fun unregisterPrefsListener() {
            if (!prefsRegistered) return
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            prefsRegistered = false
        }

        private fun frameDelayMs(): Long {
            val fps = StarfieldPrefs.effectiveFps(prefs, powerManager.isPowerSaveMode).coerceIn(1, 120)
            return ((1_000L + fps - 1L) / fps).coerceAtLeast(8L)
        }
    }

    private class PreviewRenderer(
        context: Context,
        private val canAcknowledgePresentation: () -> Boolean,
        private val onPreviewPresented: (PreviewPresentation) -> Unit
    ) : GLSurfaceView.Renderer {
        private val appContext = context.applicationContext
        private var renderer: GlStarfieldRenderer? = null
        private var startNs = 0L
        private var lastFrameNs = 0L
        private var nextSettingsReloadNs = 0L
        private var previousFrameDrawn = false

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            startNs = System.nanoTime()
            lastFrameNs = 0L
            nextSettingsReloadNs = 0L
            previousFrameDrawn = false
            // A resumed GLSurfaceView may have a brand-new EGL context. Never reuse
            // program or texture handles that belonged to the previous context.
            renderer = GlStarfieldRenderer(appContext, allowPreviewTestRequests = true).also {
                it.init()
                it.reloadSettings()
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            renderer?.resize(width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            val currentRenderer = renderer ?: return
            if (previousFrameDrawn && canAcknowledgePresentation()) {
                currentRenderer.onFramePresented()?.let(onPreviewPresented)
            }
            val nowNs = System.nanoTime()
            if (nowNs >= nextSettingsReloadNs) {
                currentRenderer.reloadSettings()
                nextSettingsReloadNs = nowNs + 500_000_000L
            }
            val dt = if (lastFrameNs == 0L) 1f / 18f else (nowNs - lastFrameNs) / 1_000_000_000f
            lastFrameNs = nowNs
            val timeSeconds = (nowNs - startNs) / 1_000_000_000f
            currentRenderer.draw(dt, timeSeconds)
            previousFrameDrawn = true
        }
    }
}
