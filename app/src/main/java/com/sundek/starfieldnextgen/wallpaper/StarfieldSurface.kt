package com.sundek.starfieldnextgen.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.PowerManager
import android.view.SurfaceHolder
import com.sundek.starfieldnextgen.settings.PreviewPresentation
import com.sundek.starfieldnextgen.settings.StarfieldPrefs

/** Main-thread owner of one surface. Both Android hosts forward the same lifecycle here. */
internal class StarfieldSurface(
    context: Context,
    private val preview: Boolean,
    private val onStats: ((Int, Int, Int) -> Unit)? = null,
    private val onPresented: (PreviewPresentation) -> Unit
) : SurfaceHolder.Callback, SharedPreferences.OnSharedPreferenceChangeListener {
    private val app = context.applicationContext
    private val prefs = StarfieldPrefs.prefs(app)
    private val power = app.getSystemService(PowerManager::class.java)
    private var worker: GlWallpaperThread? = null
    private var visible = false
    private var stopThermal: (() -> Unit)? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            worker?.powerChanged(power.isPowerSaveMode)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        close()
        val thread = GlWallpaperThread(app, holder.surface, prefs, preview, onStats) { source, presentation ->
            if (visible && worker === source) onPresented(presentation)
        }
        worker = thread
        prefs.registerOnSharedPreferenceChangeListener(this)
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            app.registerReceiver(receiver, filter)
        }
        thread.powerChanged(power.isPowerSaveMode)
        if (Build.VERSION.SDK_INT >= 29) {
            val listener = PowerManager.OnThermalStatusChangedListener { thread.thermalChanged(it) }
            power.addThermalStatusListener(listener)
            stopThermal = { power.removeThermalStatusListener(listener) }
            thread.thermalChanged(power.currentThermalStatus)
        }
        thread.setVisible(visible)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        worker?.resize(width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = close()

    fun setVisible(value: Boolean) {
        visible = value
        worker?.setVisible(value)
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        worker?.reload()
    }

    fun close() {
        val thread = worker ?: return
        worker = null
        stopThermal?.invoke()
        stopThermal = null
        app.unregisterReceiver(receiver)
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        thread.shutdown()
    }
}
