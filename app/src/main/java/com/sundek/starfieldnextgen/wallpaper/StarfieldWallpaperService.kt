package com.sundek.starfieldnextgen.wallpaper

import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import android.widget.Toast

class StarfieldWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = StarfieldEngine()

    private inner class StarfieldEngine : Engine() {
        private var announcement: Toast? = null
        private val host by lazy {
            StarfieldSurface(this@StarfieldWallpaperService, isPreview) { presentation ->
                announcement?.cancel()
                announcement = Toast.makeText(applicationContext, presentation.announcementText, Toast.LENGTH_LONG)
                announcement?.show()
            }
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            host.surfaceCreated(holder)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            host.surfaceChanged(holder, format, width, height)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            host.setVisible(visible)
            if (!visible) announcement?.cancel()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            host.surfaceDestroyed(holder)
            announcement?.cancel()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            host.close()
            announcement?.cancel()
            super.onDestroy()
        }
    }
}
