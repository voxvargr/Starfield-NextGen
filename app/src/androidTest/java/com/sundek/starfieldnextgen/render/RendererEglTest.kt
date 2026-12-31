package com.sundek.starfieldnextgen.render

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import androidx.test.platform.app.InstrumentationRegistry
import com.sundek.starfieldnextgen.settings.StarfieldPrefs
import java.nio.ByteBuffer
import java.util.Random
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercise real GLES drivers without changing the installed wallpaper or its preferences. */
class RendererEglTest {
    @Test fun seededSceneSurvivesSurfaceAndContextRecreation() {
        // Use the instrumentation APK's context, separate from the target application.
        val context = InstrumentationRegistry.getInstrumentation().context
        val first = renderSequence(context)
        val replay = renderSequence(context)
        assertTrue("The sky should move between frames", difference(first[0], first[1]) > 0.05)
        for (i in first.indices) {
            // Allow small driver-specific rounding differences.
            assertTrue("Frame $i changed after recreation", difference(first[i], replay[i]) < 1.0)
        }
    }

    private fun difference(a: ByteArray, b: ByteArray): Double {
        assertEquals(a.size, b.size)
        var total = 0L
        for (i in a.indices) total += abs((a[i].toInt() and 255) - (b[i].toInt() and 255))
        return total.toDouble() / a.size
    }

    private fun renderSequence(context: Context): List<ByteArray> {
        val prefs = StarfieldPrefs.prefs(context)
        prefs.edit().clear()
            .putInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 80)
            .putBoolean(StarfieldPrefs.KEY_BRIGHT_EVENTS, false)
            .apply()
        return withRenderer(context) { renderer ->
            renderer.resize(255, 511)
            renderer.reloadSettings()
            val first = capture(renderer, 255, 511)
            assertTrue(renderer.snapshotStats().visibleGalaxies > 0)
            val second = capture(renderer, 255, 511)
            prefs.edit().putBoolean(StarfieldPrefs.KEY_ECONOMICAL_CLOUDS, true).apply()
            renderer.reloadSettings()
            val half = capture(renderer, 255, 511)
            renderer.resize(511, 255)
            val rotated = capture(renderer, 511, 255)
            prefs.edit().putInt(StarfieldPrefs.KEY_BACKGROUND_BRIGHTNESS, 0).apply()
            renderer.reloadSettings()
            val foreground = capture(renderer, 511, 255)
            assertEquals(0, renderer.snapshotStats().visibleGalaxies)
            assertEquals(0, renderer.snapshotStats().visibleNebulas)
            listOf(first, second, half, rotated, foreground)
        }
    }

    @Test fun sparseGapsAndDenseArmsAffectStarsAndFlybysWithBackgroundOff() {
        val context = InstrumentationRegistry.getInstrumentation().context
        StarfieldPrefs.prefs(context).edit().clear()
            .putInt(StarfieldPrefs.KEY_STAR_COUNT, 1200)
            .putInt(StarfieldPrefs.KEY_FLIGHT_SPEED, 100)
            .putInt(StarfieldPrefs.KEY_BACKGROUND_BRIGHTNESS, 0)
            .putBoolean(StarfieldPrefs.KEY_BRIGHT_EVENTS, false)
            .apply()
        withRenderer(context) { renderer ->
            renderer.resize(128, 256)
            var crossedGap = false
            var crossedArm = false
            repeat(800) {
                renderer.draw(0.05f)
                val stats = renderer.snapshotStats()
                assertEquals(0, stats.visibleGalaxies)
                assertTrue(stats.renderedStars in 1..stats.configuredStars)
                assertTrue(stats.renderedFlybySystems in 1..stats.configuredFlybySystems)
                if (stats.renderedStars < 120 && stats.renderedFlybySystems < 6) crossedGap = true
                if (crossedGap && stats.renderedStars == stats.configuredStars &&
                    stats.renderedFlybySystems == stats.configuredFlybySystems) crossedArm = true
            }
            assertTrue("Expected a sparse stretch followed by a dense arm", crossedArm)
        }
    }

    @Test fun resumeInAGapAfterReleasingGlResources() {
        val context = InstrumentationRegistry.getInstrumentation().context
        StarfieldPrefs.prefs(context).edit().clear()
            .putInt(StarfieldPrefs.KEY_STAR_COUNT, 1200)
            .putBoolean(StarfieldPrefs.KEY_BRIGHT_EVENTS, false)
            .apply()
        val flight = GlStarfieldRenderer.Flight(42)
        flight.regions.advance(6.6f)
        repeat(2) {
            withRenderer(context, flight) { renderer ->
                renderer.resize(128, 256)
                renderer.draw(1f / 30f)
                val stats = renderer.snapshotStats()
                assertTrue(stats.renderedStars in 1..100)
                assertTrue(stats.visibleGalaxies > 0)
            }
        }
    }

    private fun <T> withRenderer(
        context: Context,
        flight: GlStarfieldRenderer.Flight = GlStarfieldRenderer.Flight(Random(42).nextLong()),
        draw: (GlStarfieldRenderer) -> T
    ): T {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(EGL14.eglInitialize(display, null, 0, null, 0))
        var surface = EGL14.EGL_NO_SURFACE
        var gl = EGL14.EGL_NO_CONTEXT
        try {
            val configs = arrayOfNulls<EGLConfig>(1)
            val attrs = intArrayOf(
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_NONE
            )
            val count = IntArray(1)
            check(EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) && count[0] == 1)
            val config = checkNotNull(configs[0])
            val size = intArrayOf(EGL14.EGL_WIDTH, 512, EGL14.EGL_HEIGHT, 512, EGL14.EGL_NONE)
            surface = EGL14.eglCreatePbufferSurface(display, config, size, 0)
            val version = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            gl = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, version, 0)
            check(surface != EGL14.EGL_NO_SURFACE && gl != EGL14.EGL_NO_CONTEXT)
            check(EGL14.eglMakeCurrent(display, surface, surface, gl))
            val renderer = GlStarfieldRenderer(context, random = Random(42), flight = flight)
            try {
                renderer.init()
                return draw(renderer)
            } finally {
                renderer.release()
                assertEquals(GLES20.GL_NO_ERROR, GLES20.glGetError())
            }
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (gl != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, gl)
            EGL14.eglTerminate(display)
        }
    }

    private fun capture(renderer: GlStarfieldRenderer, width: Int, height: Int): ByteArray {
        repeat(6) { renderer.draw(1f / 30f) }
        val pixels = ByteBuffer.allocateDirect(width * height * 4)
        GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        assertEquals(GLES20.GL_NO_ERROR, GLES20.glGetError())
        val bytes = ByteArray(pixels.capacity())
        pixels.get(bytes)
        assertTrue("Expected visible stars", (bytes.indices step 4).count { (bytes[it].toInt() and 255) > 40 } > 20)
        return bytes
    }
}
