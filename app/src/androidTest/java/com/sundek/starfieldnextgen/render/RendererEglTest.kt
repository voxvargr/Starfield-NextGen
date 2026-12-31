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
import org.junit.Assume.assumeTrue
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

    @Test fun computeAndVolumesSurviveRecreationAndQualityChanges() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        assumeTrue(manager.deviceConfigurationInfo.reqGlEsVersion >= 0x30001)
        val first = renderSequence(context, advanced = true)
        val replay = renderSequence(context, advanced = true)
        assertTrue(difference(first[0], first[1]) > 0.05)
        for (i in first.indices) assertTrue(difference(first[i], replay[i]) < 1.0)
    }

    @Test fun movingArmCrossfadesBothWaysWithoutAdvancingTwice() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val prefs = StarfieldPrefs.prefs(context)
        fun sequence(advanced: Boolean, startHalf: Boolean, toggle: Boolean): List<ByteArray> {
            prefs.edit().clear().putInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 72)
                .putInt(StarfieldPrefs.KEY_FLIGHT_SPEED, 38)
                .putInt(StarfieldPrefs.KEY_NEBULA_COUNT, 12)
                .putInt(StarfieldPrefs.KEY_NEBULA_BRIGHTNESS, 100)
                .putBoolean(StarfieldPrefs.KEY_BRIGHT_EVENTS, false)
                .putBoolean(StarfieldPrefs.KEY_ECONOMICAL_CLOUDS, startHalf).apply()
            val flight = GlStarfieldRenderer.Flight(Random(14).nextLong())
            return withRenderer(context, flight, advanced) { renderer ->
                renderer.resize(127, 255)
                renderer.draw(0.05f)
                val config = StarfieldPrefs.read(context)
                flight.galaxies.advance(31f, config, flight.regions, config.starCount)
                val samples = mutableListOf<ByteArray>()
                for (half in listOf(true, false)) {
                    if (toggle) {
                        prefs.edit().putBoolean(StarfieldPrefs.KEY_ECONOMICAL_CLOUDS, half).apply()
                        renderer.reloadSettings()
                    }
                    repeat(13) { frame ->
                        renderer.draw(0.05f)
                        if (frame == 5 || frame == 12) {
                            assertTrue(flight.galaxies.armField.cloudCount >= 2)
                            samples.add(readFrame(127, 255))
                        }
                    }
                }
                samples
            }
        }
        for (advanced in listOf(false, true)) {
            if (advanced && manager.deviceConfigurationInfo.reqGlEsVersion < 0x30001) continue
            val full = sequence(advanced, startHalf = false, toggle = false)
            val half = sequence(advanced, startHalf = true, toggle = false)
            val fade = sequence(advanced, startHalf = false, toggle = true)
            for (i in listOf(0, 2)) {
                // Compare corresponding pixels against two independent, moving reference flights.
                val midpoint = ByteArray(full[i].size) { j ->
                    (((full[i][j].toInt() and 255) + (half[i][j].toInt() and 255) + 1) / 2).toByte()
                }
                val gap = difference(full[i], half[i])
                val error = difference(fade[i], midpoint)
                assertTrue("advanced=$advanced sample=$i gap=$gap error=$error", gap > 0.5 && error < gap * 0.3)
            }
            assertTrue(difference(fade[1], half[1]) < 0.1)
            assertTrue(difference(fade[3], full[3]) < 0.1)
        }
    }

    @Test fun repeatedAdaptiveChangesDoNotProduceSingleFrameJumps() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        StarfieldPrefs.prefs(context).edit().clear()
            .putInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 72)
            .putInt(StarfieldPrefs.KEY_FLIGHT_SPEED, 38)
            .putInt(StarfieldPrefs.KEY_STAR_COUNT, 1200)
            .putInt(StarfieldPrefs.KEY_NEBULA_COUNT, 7)
            .putInt(StarfieldPrefs.KEY_NEBULA_BRIGHTNESS, 100)
            .putBoolean(StarfieldPrefs.KEY_BRIGHT_EVENTS, false).apply()
        val config = StarfieldPrefs.read(context)
        for (advanced in listOf(false, true)) {
            if (advanced && manager.deviceConfigurationInfo.reqGlEsVersion < 0x30001) continue
            val flight = GlStarfieldRenderer.Flight(Random(14).nextLong())
            withRenderer(context, flight, advanced) { renderer ->
                renderer.resize(128, 256)
                renderer.draw(1f / 60f)
                flight.galaxies.advance(31f, config, flight.regions, config.starCount)
                renderer.draw(1f / 60f)
                var previous = readFrame(128, 256)
                val changes = DoubleArray(420) { frame ->
                    renderer.setPerformanceScale(if (frame in 30..89 || frame >= 350) 0.92f else 1f)
                    renderer.draw(1f / 60f)
                    val pixels = readFrame(128, 256)
                    val delta = difference(previous, pixels)
                    previous = pixels
                    delta
                }
                // Compare each frame to nearby motion, which varies with depth.
                val worst = (10 until changes.size - 10).maxOf { i ->
                    val median = changes.copyOfRange(i - 10, i + 11).sortedArray()[10]
                    changes[i] / maxOf(0.1, median)
                }
                android.util.Log.i("SkyTransition", "advanced=$advanced peak/median=$worst")
                assertTrue("advanced=$advanced peak/median=$worst", worst < 4.0)
            }
        }
    }

    @Test fun gpuMovesAResidentStarWithoutAnotherSeed() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        assumeTrue(manager.deviceConfigurationInfo.reqGlEsVersion >= 0x30001)
        val config = StarfieldPrefs.read(context).copy(flightSpeed = 0.5f,
            starMinBrightness = 1f, starMaxBrightness = 1f)
        withRenderer(context, advanced = true) {
            val field = GpuStarField(1)
            try {
                field.init()
                GLES20.glViewport(0, 0, 256, 256)
                GLES20.glClearColor(0f, 0f, 0f, 1f)
                field.reset(0, true, 1f, 1f)
                val pixels = ByteBuffer.allocateDirect(256 * 4)
                repeat(2) { frame ->
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    field.begin()
                    val fresh = field.enqueue(0, 1f)
                    assertEquals(frame == 0, fresh)
                    if (fresh) field.seed(0.25f, 0f, 1f, 1f, 0f, 0f, 1f, 2f, 1f, 1f, 1f, 1f)
                    field.draw(0.5f, config, 1f, 1f, 0f, false, 0f, 0f, 0f, 0f)
                    GLES20.glReadPixels(0, 128, 256, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
                    val peak = (0..255).maxBy { pixels.get(it * 4).toInt() and 255 }
                    // Depth drops from 1 to .75 to .5. The same point moves radially outward.
                    val expected = 128f + 32f / (0.75f - frame * 0.25f)
                    assertEquals(expected, peak + 0.5f, 1.5f)
                }
            } finally {
                field.release()
            }
        }
    }

    @Test fun nebulaeAddLightWithoutMaskingTheBackground() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        fun sky(advanced: Boolean, clouds: Boolean): ByteArray {
            StarfieldPrefs.prefs(context).edit().clear()
                .putInt(StarfieldPrefs.KEY_NEBULA_COUNT, 16)
                .putInt(StarfieldPrefs.KEY_NEBULA_BRIGHTNESS, 100)
                .putInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 70)
                .putInt(StarfieldPrefs.KEY_FLIGHT_SPEED, 20)
                .putBoolean(StarfieldPrefs.KEY_NEBULAS, clouds)
                .putBoolean(StarfieldPrefs.KEY_BRIGHT_EVENTS, false)
                .apply()
            return withRenderer(context, advanced = advanced) {
                it.resize(255, 511)
                capture(it, 255, 511)
            }
        }
        for (advanced in listOf(false, true)) {
            if (advanced && manager.deviceConfigurationInfo.reqGlEsVersion < 0x30001) continue
            val clear = sky(advanced, false)
            val cloudy = sky(advanced, true)
            var lit = 0
            for (i in clear.indices) {
                if (i % 4 == 3) continue
                val light = (cloudy[i].toInt() and 255) - (clear[i].toInt() and 255)
                assertTrue("Cloud darkened background light", light >= -2)
                if (light > 4) lit++
            }
            assertTrue("Expected luminous gas", lit > 1000)
        }
    }

    @Test fun starsResolveAroundTheIncomingGalaxyAndDisappearWithTheLayer() {
        val context = InstrumentationRegistry.getInstrumentation().context
        StarfieldPrefs.prefs(context).edit().clear()
            .putInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 80)
            .putInt(StarfieldPrefs.KEY_FLIGHT_SPEED, 38)
            .apply()
        val flight = GlStarfieldRenderer.Flight(Random(42).nextLong())
        withRenderer(context, flight) { renderer ->
            renderer.resize(128, 256)
            renderer.draw(1f / 30f)
            val distant = flight.galaxies.pointCount
            repeat(210) { renderer.draw(1f / 30f) }
            assertTrue(flight.galaxies.pointCount > 2 * distant)
            assertTrue(flight.galaxies.pointCount <= flight.regions.associations + flight.regions.localStars)
            StarfieldPrefs.prefs(context).edit().putInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 0).apply()
            renderer.reloadSettings()
            renderer.draw(1f / 30f)
            assertEquals(0, flight.galaxies.pointCount)
        }
    }

    @Test fun extraArmStarsScaleWithDensityAndFadeOutsideTheDisk() {
        val context = InstrumentationRegistry.getInstrumentation().context
        withRenderer(context) {
            val layer = ArmStarLayer()
            val pixels = ByteBuffer.allocateDirect(256 * 512 * 4)
            fun litPixels(stars: Int, light: Float): Int {
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                layer.draw(0f, 0.35f, light, stars, 256, 512, 256f)
                GLES20.glReadPixels(0, 0, 256, 512, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
                return (0 until pixels.capacity() step 4).count { (pixels[it].toInt() and 255) > 20 }
            }
            layer.init()
            try {
                GLES20.glViewport(0, 0, 256, 512)
                GLES20.glClearColor(0f, 0f, 0f, 1f)
                GLES20.glEnable(GLES20.GL_BLEND)
                val normal = litPixels(StarfieldPrefs.DEFAULT_STAR_COUNT, 0.75f)
                assertTrue(normal > 1000)
                assertTrue(litPixels(StarfieldPrefs.MAX_STAR_COUNT, 0.75f) > normal * 2)
                assertTrue(litPixels(StarfieldPrefs.MIN_STAR_COUNT, 0.75f) < normal / 10)
                assertTrue(litPixels(StarfieldPrefs.DEFAULT_STAR_COUNT, 0.15f) < normal)
                assertEquals(0, litPixels(StarfieldPrefs.MAX_STAR_COUNT, 0f))
            } finally {
                layer.release()
            }
        }
    }

    @Test fun centralCrossingFillsTheGapAndRespectsTheNebulaSwitch() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val prefs = StarfieldPrefs.prefs(context)
        for (advanced in listOf(false, true)) {
            if (advanced && manager.deviceConfigurationInfo.reqGlEsVersion < 0x30001) continue
            prefs.edit().clear().putInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 72)
                .putInt(StarfieldPrefs.KEY_FLIGHT_SPEED, 38)
                .putInt(StarfieldPrefs.KEY_NEBULA_COUNT, 7)
                .putInt(StarfieldPrefs.KEY_STAR_COUNT, 5400).apply()
            // The old first encounter for seed 14 always veered off to the right.
            val flight = GlStarfieldRenderer.Flight(Random(14).nextLong())
            val field = flight.galaxies.armField
            withRenderer(context, flight, advanced) { renderer ->
                renderer.resize(128, 256)
                renderer.draw(0.05f)
                assertEquals(0, field.starCount)
                assertEquals(0, field.cloudCount)
                val config = StarfieldPrefs.read(context)
                fun jump(seconds: Float) {
                    flight.galaxies.advance(seconds, config, flight.regions, config.starCount)
                    renderer.draw(0.05f)
                }
                jump(31f)
                assertTrue(field.starCount > 20 && field.cloudCount >= 2)
                assertEquals(1800, flight.regions.starTarget(5400))
                assertTrue(flight.regions.density > 0.55f)
                assertTrue(renderer.snapshotStats().renderedStars in 1801..5400)
                assertTrue(renderer.snapshotStats().visibleNebulas >= field.cloudCount)
                prefs.edit().putBoolean(StarfieldPrefs.KEY_NEBULAS, false).apply()
                renderer.reloadSettings()
                renderer.draw(0.05f)
                assertTrue(field.starCount > 20)
                assertEquals(0, field.cloudCount)
                assertEquals(0, renderer.snapshotStats().visibleNebulas)
                prefs.edit().putBoolean(StarfieldPrefs.KEY_NEBULAS, true).apply()
                renderer.reloadSettings()
                renderer.draw(0.05f)
                assertTrue(field.cloudCount >= 2)
                // Fly well past the original exit. The nearby star field and
                // clouds should replenish while the distant disk stays behind us.
                val seen = mutableSetOf<ArmField.Cloud>()
                repeat(65) {
                    jump(0.95f)
                    assertTrue(field.starCount > 10 && field.cloudCount >= 2)
                    assertTrue(renderer.snapshotStats().renderedStars in 1801..5400)
                    for (cloud in field.clouds) if (cloud.alpha > 0.005f) seen.add(cloud)
                }
                assertTrue("Expected several distinct cloud groups", seen.size >= 12)
                var steps = 0
                while (field.strength > 0f && steps++ < 240) jump(1f)
                assertTrue(steps < 240)
                assertEquals(0, field.starCount)
                assertEquals(0, field.cloudCount)
                assertEquals(0f, field.strength, 0f)
                assertEquals(0, GLES20.glGetError())
            }
        }
    }

    private fun renderSequence(context: Context, advanced: Boolean = false): List<ByteArray> {
        val prefs = StarfieldPrefs.prefs(context)
        prefs.edit().clear()
            .putInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 80)
            .putBoolean(StarfieldPrefs.KEY_BRIGHT_EVENTS, false)
            .apply()
        return withRenderer(context, advanced = advanced) { renderer ->
            renderer.resize(255, 511)
            renderer.reloadSettings()
            val first = capture(renderer, 255, 511)
            val stats = renderer.snapshotStats()
            assertTrue(stats.visibleNebulas > 0)
            if (advanced) assertTrue(stats.gpuStars > stats.renderedStars / 2)
            else assertEquals(0, stats.gpuStars)
            assertTrue(renderer.snapshotStats().visibleGalaxies > 0)
            val second = capture(renderer, 255, 511)
            prefs.edit().putBoolean(StarfieldPrefs.KEY_ECONOMICAL_CLOUDS, true).apply()
            renderer.reloadSettings()
            repeat(15) { renderer.draw(1f / 30f) }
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

    @Test fun outsidePopulationSurvivesRecreationWithoutInvisibleArms() {
        val context = InstrumentationRegistry.getInstrumentation().context
        StarfieldPrefs.prefs(context).edit().clear()
            .putInt(StarfieldPrefs.KEY_STAR_COUNT, 1200)
            .putInt(StarfieldPrefs.KEY_BACKGROUND_BRIGHTNESS, 0)
            .putBoolean(StarfieldPrefs.KEY_BRIGHT_EVENTS, false)
            .apply()
        val flight = GlStarfieldRenderer.Flight(42)
        repeat(2) {
            withRenderer(context, flight) { renderer ->
                renderer.resize(128, 256)
                repeat(12) {
                    renderer.draw(0.05f)
                    val stats = renderer.snapshotStats()
                    assertEquals(0, stats.visibleGalaxies)
                    assertEquals(400, stats.renderedStars)
                    assertTrue(stats.renderedFlybySystems in 1..stats.configuredFlybySystems)
                    assertEquals(0, flight.galaxies.pointCount)
                }
            }
        }
    }

    @Test fun diskAndInteriorRemainVisibleInEachGalaxyType() {
        val context = InstrumentationRegistry.getInstrumentation().context
        StarfieldPrefs.prefs(context).edit().clear()
            .putInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 80)
            .putBoolean(StarfieldPrefs.KEY_BRIGHT_EVENTS, false)
            .apply()
        val config = StarfieldPrefs.read(context)
        val seen = mutableSetOf<GalaxyKind>()
        val random = Random(22)
        repeat(300) {
            if (seen.size == GalaxyKind.entries.size) return
            val seed = random.nextLong()
            val reference = GalaxyFlight(0, Random(seed))
            if (!seen.add(reference.kind)) return@repeat
            val flight = GlStarfieldRenderer.Flight(seed)
            withRenderer(context, flight) { renderer ->
                renderer.resize(256, 512)
                fun sample(name: String) {
                    val pixels = capture(renderer, 256, 512)
                    if (InstrumentationRegistry.getArguments().getString("frames") != "true") return
                    val colors = IntArray(256 * 512) { index ->
                        val i = ((511 - index / 256) * 256 + index % 256) * 4
                        android.graphics.Color.rgb(pixels[i].toInt() and 255,
                            pixels[i + 1].toInt() and 255, pixels[i + 2].toInt() and 255)
                    }
                    val image = android.graphics.Bitmap.createBitmap(colors, 256, 512, android.graphics.Bitmap.Config.ARGB_8888)
                    val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
                    java.io.File(dir, "${reference.kind}-$name.png").outputStream().use {
                        image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                    }
                    image.recycle()
                }
                sample("outside")
                for ((stage, depth) in listOf("approach" to 1.25f, "entry" to 0.19f, "inside" to -1.2f)) {
                    var elapsed = 0f
                    while (checkNotNull(reference.crossing).distance > depth && elapsed < 60f) {
                        reference.advance(0.05f)
                        elapsed += 0.05f
                    }
                    flight.galaxies.advance(elapsed - 0.20f, config, flight.regions, config.starCount)
                    sample(stage)
                }
                assertTrue(flight.regions.armStrength > 0.9f)
                assertTrue(flight.galaxies.armField.starCount > 0)
            }
        }
        assertEquals(GalaxyKind.entries.toSet(), seen)
    }

    private fun <T> withRenderer(
        context: Context,
        flight: GlStarfieldRenderer.Flight = GlStarfieldRenderer.Flight(Random(42).nextLong()),
        advanced: Boolean = false,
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
                EGL14.EGL_RENDERABLE_TYPE, if (advanced) 0x40 else EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_NONE
            )
            val count = IntArray(1)
            check(EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) && count[0] == 1)
            val config = checkNotNull(configs[0])
            val size = intArrayOf(EGL14.EGL_WIDTH, 512, EGL14.EGL_HEIGHT, 512, EGL14.EGL_NONE)
            surface = EGL14.eglCreatePbufferSurface(display, config, size, 0)
            val version = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, if (advanced) 3 else 2, EGL14.EGL_NONE)
            gl = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, version, 0)
            check(surface != EGL14.EGL_NO_SURFACE && gl != EGL14.EGL_NO_CONTEXT)
            check(EGL14.eglMakeCurrent(display, surface, surface, gl))
            val renderer = GlStarfieldRenderer(context, random = Random(42), flight = flight, preferEs31 = advanced)
            try {
                renderer.init()
                assertEquals(advanced, renderer.usingEs31)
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
        return readFrame(width, height)
    }

    private fun readFrame(width: Int, height: Int): ByteArray {
        val pixels = ByteBuffer.allocateDirect(width * height * 4)
        GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        assertEquals(GLES20.GL_NO_ERROR, GLES20.glGetError())
        val bytes = ByteArray(pixels.capacity())
        pixels.get(bytes)
        assertTrue("Expected visible stars", (bytes.indices step 4).count { (bytes[it].toInt() and 255) > 40 } > 20)
        return bytes
    }
}
