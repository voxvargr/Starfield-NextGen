package com.sundek.starfieldnextgen.render

import com.sundek.starfieldnextgen.settings.StarfieldConfig
import java.nio.FloatBuffer
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Local star and gas positions in disk radii, relative to the ray's intersection. */
internal class ArmField {
    companion object {
        const val STARS = 4096
        const val CLOUDS = 9
    }

    class Cloud {
        var x = 0f
        var y = 0f
        var z = 0f
        var radius = 0f
        var u = 0f
        var v = 0f
        var color = 0
        var cx = 0f
        var cy = 0f
        var w = 0f
        var h = 0f
        var alpha = 0f
    }

    private val stars = FloatArray(STARS * 4)
    private var encounter: ArmCrossing? = null
    val clouds = Array(CLOUDS) { Cloud() }
    var strength = 0f
        private set
    var starCount = 0
        private set
    var cloudCount = 0
        private set

    fun clear() {
        strength = 0f
        starCount = 0
        cloudCount = 0
        for (cloud in clouds) cloud.alpha = 0f
    }

    private fun seed(arm: ArmCrossing, seed: Float) {
        encounter = arm
        val random = Random(seed.toRawBits().toLong() xor 0x5a71)
        for (i in stars.indices step 4) {
            stars[i] = (random.nextFloat() - 0.5f) * 1.26f
            stars[i + 1] = (random.nextFloat() - 0.5f) * 1.26f
            stars[i + 2] = random.nextFloat() * 3.8f - 1.1f
            stars[i + 3] = random.nextFloat()
        }
        for ((i, cloud) in clouds.withIndex()) {
            val angle = seed * 6.28f + i * 2.4f + random.nextFloat()
            val offset = 0.08f + random.nextFloat() * 0.17f
            cloud.x = cos(angle) * offset
            cloud.y = sin(angle) * offset
            cloud.z = -0.85f + i * 0.39f + random.nextFloat() * 0.10f
            cloud.radius = 0.34f + random.nextFloat() * 0.20f
            cloud.u = random.nextFloat()
            cloud.v = random.nextFloat()
            cloud.color = if (i % 3 == 0) random.nextInt(5) else (seed * 5).toInt()
        }
    }

    fun project(
        arm: ArmCrossing, seed: Float, alpha: Float, config: StarfieldConfig,
        width: Int, height: Int, size: Float, points: FloatBuffer
    ) {
        strength = arm.light * min(1f, alpha * 1.5f)
        val light = alpha * arm.light
        if (light < 0.001f) return
        if (encounter !== arm) seed(arm, seed)
        val scale = min(width, height) / GalaxyFlight.FOV
        val sx = scale / width
        val sy = scale / height
        // Travel is measured against the same plane as the large-scale spiral.
        // World positions stay fixed as each star expands past the camera.
        val count = min(config.starCount, STARS)
        for (i in 0 until count * 4 step 4) {
            val z = arm.distance + stars[i + 2]
            if (z <= 0.035f || z >= 1.65f) continue
            val x = sx * stars[i] / z
            val y = sy * stars[i + 1] / z
            if (abs(x) > 1f || abs(y) > 1f) continue
            val fade = min(1f, min((z - 0.035f) / 0.09f, (1.65f - z) / 0.85f))
            val power = stars[i + 3]
            val diameter = (size * (0.002f + 0.0052f * power * power) / z).coerceIn(2f, 13f)
            points.put(x).put(y).put(diameter)
            if (i % 16 == 0) points.put(1f).put(0.85f).put(0.68f)
            else points.put(0.62f + power * 0.34f).put(0.80f + power * 0.12f).put(1f)
            points.put(light * fade * (0.36f + 0.89f * power))
            starCount++
        }
        if (!config.nebulasEnabled || config.nebulaCount == 0) return
        val gasLight = light * config.nebulaBrightness * min(1f, config.nebulaCount / 7f)
        for (cloud in clouds) {
            val z = arm.distance + cloud.z
            if (z <= 0.16f || z >= 1.9f) continue
            cloud.cx = cloud.x * sx / z
            cloud.cy = cloud.y * sy / z
            cloud.w = cloud.radius * sx / z
            cloud.h = cloud.radius * sy * 0.74f / z
            val fade = min(1f, min((z - 0.16f) / 0.56f, (1.9f - z) / 0.94f))
            cloud.alpha = 0.16f * gasLight * fade * fade * (3f - 2f * fade)
            cloudCount++
        }
    }
}
