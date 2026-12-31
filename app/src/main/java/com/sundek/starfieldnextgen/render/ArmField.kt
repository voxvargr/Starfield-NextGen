package com.sundek.starfieldnextgen.render

import com.sundek.starfieldnextgen.settings.StarfieldConfig
import java.nio.FloatBuffer
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Resolve each approaching gas knot into stars around the same 3D center.
 * Distances are in disk radii. No objects follow the camera. */
internal class ArmField {
    companion object {
        const val STARS = 4096
        private const val GROUP_SIZE = 3
        private const val SPACING = 0.86f
        // At most 2 disk radii on each side, plus the far fade. Only
        // clouds in front of the viewer use any draw calls or vertex space.
        const val CLOUDS = 60 * GROUP_SIZE
        private const val POOLS = 5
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
            val angle = random.nextFloat() * 6.283185f
            val spread = 0.055f + random.nextFloat() * 0.52f
            stars[i] = cos(angle) * spread
            stars[i + 1] = sin(angle) * spread
            stars[i + 2] = random.nextFloat() * 0.30f - 0.15f
            stars[i + 3] = random.nextFloat()
        }
        val c = cos(arm.axis)
        val s = sin(arm.axis)
        for ((i, cloud) in clouds.withIndex()) {
            val group = i / GROUP_SIZE
            val member = i % GROUP_SIZE
            val angle = seed * 6.28f + i * 2.4f + random.nextFloat()
            val offset = 0.06f + random.nextFloat() * 0.20f
            val along = cos(angle) * offset
            val across = sin(angle) * offset * when (arm.kind) {
                GalaxyKind.BARRED -> 0.30f
                GalaxyKind.SPIRAL -> 0.65f
                else -> 1f
            }
            cloud.x = c * along - s * across
            cloud.y = s * along + c * across
            cloud.z = (group - 1) * SPACING + member * 0.15f + random.nextFloat() * 0.09f
            cloud.radius = 0.23f + random.nextFloat() * 0.28f
            cloud.u = random.nextFloat()
            cloud.v = random.nextFloat()
            cloud.color = if (member == 0) 1 else random.nextInt(5)
        }
    }

    fun project(
        arm: ArmCrossing, seed: Float, alpha: Float, config: StarfieldConfig,
        width: Int, height: Int, size: Float, points: FloatBuffer, budget: Int
    ) {
        strength = arm.light
        if (encounter !== arm) seed(arm, seed)
        val scale = min(width, height) / GalaxyFlight.FOV
        val sx = scale / width
        val sy = scale / height
        val gas = if (config.nebulasEnabled) alpha * arm.kind.gas *
            config.nebulaBrightness * min(1f, config.nebulaCount / 7f) else 0f
        for ((index, cloud) in clouds.withIndex()) {
            val z = arm.distance + cloud.z
            val entry = index in GROUP_SIZE until 2 * GROUP_SIZE
            val far = if (entry) 4.2f else 1.96f
            if (z <= -0.12f || z >= far) continue
            val association = arm.kind.concentration(-cloud.z, seed)
            val reveal = if (entry) FlightRegions.smooth(0f, 2.9f, far - z) * arm.diskLight else 0f
            val light = maxOf(arm.light, reveal)
            val gasFade = FlightRegions.smooth(0.12f, 0.62f, z) *
                (1f - FlightRegions.smooth(1.02f, far, z))
            if (gas * gasFade * light > 0.001f) {
                cloud.cx = cloud.x * sx / z
                cloud.cy = cloud.y * sy / z
                cloud.w = cloud.radius * sx / z
                cloud.h = cloud.radius * sy * 0.74f / z
                cloud.alpha = 0.19f * gas * gasFade * light * association
                cloudCount++
            }
            // Different groups reuse each disjoint pool only after its previous
            // stars are behind the eye. Slot assignment stays stable on resize.
            val pool = index % (GROUP_SIZE * POOLS)
            for (n in pool until budget step GROUP_SIZE * POOLS) {
                val i = n * 4
                val depth = z + stars[i + 2]
                if (depth <= 0.04f || depth >= far) continue
                val spread = if (arm.kind == GalaxyKind.ELLIPTICAL) 1.45f else cloud.radius
                val x = (cloud.x + stars[i] * spread) * sx / depth
                val y = (cloud.y + stars[i + 1] * spread) * sy / depth
                if (abs(x) > 1f || abs(y) > 1f) continue
                val power = stars[i + 3]
                val fade = FlightRegions.smooth(0.04f, 0.18f, depth) *
                    (1f - FlightRegions.smooth(1.0f, far, depth))
                val diameter = (size * (0.003f + 0.0055f * power * power) / depth).coerceIn(2f, 13f)
                points.put(x).put(y).put(diameter)
                if ((n * 37 % 101) < arm.kind.warmth * 100f) points.put(1f).put(0.83f).put(0.65f)
                else points.put(0.62f + power * 0.34f).put(0.80f + power * 0.12f).put(1f)
                points.put(alpha * light * fade * (0.38f + power * power) * association *
                    FlightRegions.visibility(n, budget))
                starCount++
            }
        }
    }
}
