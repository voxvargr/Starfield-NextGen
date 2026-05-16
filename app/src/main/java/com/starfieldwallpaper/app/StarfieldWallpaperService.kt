package com.starfieldwallpaper.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

class StarfieldWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = StarfieldEngine()

    inner class StarfieldEngine : Engine() {
        private var renderThread: WallpaperRenderThread? = null

        private val powerReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) {
                    renderThread?.refreshPowerSave()
                }
            }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            renderThread = WallpaperRenderThread(surfaceHolder, applicationContext)
            renderThread?.startRunning()

            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(powerReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(powerReceiver, filter)
            }
        }

        override fun onDestroy() {
            try {
                unregisterReceiver(powerReceiver)
            } catch (_: IllegalArgumentException) {
                // Receiver was not registered (defensive).
            }
            renderThread?.stopRunning()
            renderThread = null
            super.onDestroy()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            renderThread?.setVisibleNow(visible)
        }
    }
}
