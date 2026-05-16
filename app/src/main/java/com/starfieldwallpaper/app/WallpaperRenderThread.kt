package com.starfieldwallpaper.app

import android.content.Context
import android.opengl.EGLSurface
import android.os.PowerManager
import android.view.SurfaceHolder

/**
 * Owns the EGL surface + render loop for [WallpaperService], with visibility / FPS / battery hooks.
 */
class WallpaperRenderThread(
    private val holder: SurfaceHolder,
    private val appContext: Context,
) : SurfaceHolder.Callback2,
    Runnable {
    private val worker = Thread(this, "StarfieldGL")

    @Volatile
    private var running = false

    @Volatile
    private var surfaceValid = false

    @Volatile
    private var visible = true

    @Volatile
    private var powerSave = false

    private var width = 0
    private var height = 0

    fun startRunning() {
        running = true
        holder.addCallback(this)
        worker.start()
    }

    fun stopRunning() {
        running = false
        holder.removeCallback(this)
        worker.interrupt()
        try {
            worker.join(5000)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    fun setVisibleNow(v: Boolean) {
        visible = v
    }

    fun refreshPowerSave() {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        powerSave = pm.isPowerSaveMode
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceValid = true
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceValid = false
    }

    override fun surfaceChanged(
        holder: SurfaceHolder,
        format: Int,
        w: Int,
        h: Int,
    ) {
        width = w
        height = h
    }

    override fun surfaceRedrawNeeded(holder: SurfaceHolder) {
        // WallpaperService drives rendering on our own cadence.
    }

    override fun run() {
        var eglCore: EglCore? = null
        var eglSurface: EGLSurface? = null
        var renderer: StarfieldGlRenderer? = null
        val startNs = System.nanoTime()

        refreshPowerSave()

        while (running) {
            try {
                val surfaceAlive = holder.surface.isValid
                if (!surfaceValid || !surfaceAlive || width <= 0 || height <= 0) {
                    if (eglSurface != null && eglCore != null) {
                        renderer?.release()
                        renderer = null
                        eglCore.releaseSurface(eglSurface!!)
                        eglSurface = null
                    }
                    Thread.sleep(32)
                    continue
                }

                if (eglCore == null) {
                    eglCore = EglCore()
                }

                if (eglSurface == null) {
                    eglSurface = eglCore!!.createWindowSurface(holder.surface)
                    eglCore!!.makeCurrent(eglSurface!!)
                    renderer = StarfieldGlRenderer(appContext)
                    renderer.ensureInitialized()
                }

                eglCore!!.makeCurrent(eglSurface!!)

                if (!visible) {
                    Thread.sleep(220)
                    continue
                }

                if (WallpaperPrefs.pauseOnPowerSave(appContext) && powerSave) {
                    Thread.sleep(320)
                    continue
                }

                val t = (System.nanoTime() - startNs) / 1_000_000_000f
                renderer!!.onSurfaceResize(width, height)
                renderer.draw(t, width, height)
                eglCore!!.swapBuffers(eglSurface!!)

                val fps = WallpaperPrefs.targetFpsInt(appContext).coerceIn(30, 60)
                Thread.sleep((1000 / fps).toLong().coerceAtLeast(1L))
            } catch (_: InterruptedException) {
                break
            }
        }

        renderer?.release()
        eglSurface?.let { s ->
            eglCore?.releaseSurface(s)
        }
        eglCore?.release()
    }
}
