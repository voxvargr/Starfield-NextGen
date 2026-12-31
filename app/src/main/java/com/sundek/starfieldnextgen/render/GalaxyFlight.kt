package com.sundek.starfieldnextgen.render

import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** An inclined disk with a fixed axis and a rotating field of gas and stars. */
internal class GalaxyFlight(private val index: Int, private val random: Random) {
    private val close = index == 0
    private var x = 0f
    private var y = 0f
    private var speed = 0f
    private var c = 0f
    private var s = 0f
    private var tilt = 0f
    private var rx = 0f
    private var ry = 0f
    private var radius = 0f
    private var spinRate = 0f
    var rotation = 0f
        private set
    var depth = 1f
        private set
    var inclination = 0f
        private set
    var seed = 0f
        private set
    var brightness = 0f
        private set

    init {
        reset()
        depth = 0.54f + (index * 0.31f) % 0.45f
    }

    private fun reset() {
        val angle = if (speed == 0f) (index + random.nextFloat() * 0.65f) * 1.0472f
            else random.nextFloat() * 6.283185f
        val distance = if (close) 0.145f + random.nextFloat() * 0.038f else 0.23f + 0.32f * random.nextFloat()
        x = cos(angle) * distance
        y = sin(angle) * distance
        speed = if (close) 0.032f + random.nextFloat() * 0.008f else 0.014f + random.nextFloat() * 0.009f
        radius = if (close) 0.29f else 0.038f + random.nextFloat() * 0.062f
        inclination = if (index % 3 == 1) 0.24f else 0.51f + random.nextFloat() * 0.36f
        val roll = random.nextFloat() * 6.283185f
        c = cos(roll)
        s = sin(roll)
        // Keep the near rim facing out along the path so the disk doesn't flip through edge-on.
        val slope = sqrt(1f - inclination * inclination)
        tilt = if (y * c - x * s > 0f) -slope else slope
        seed = random.nextFloat()
        // Roughly 8–10 degrees through the bright part of a cinematic pass at the core.
        // Derive both handedness and speed without disturbing the scene's random stream.
        spinRate = (if ((seed * 11f) % 1f < 0.5f) 1f else -1f) *
            (0.225f + 0.055f * ((seed * 17f) % 1f))
        rotation = 0f
        brightness = if (close) 1f else 0.52f + random.nextFloat() * 0.35f
    }

    fun advance(travel: Float, spinScale: Float = 1f) {
        var step = travel * speed
        if (depth - step <= EXIT) {
            val remaining = (step - (depth - EXIT)) / speed
            reset()
            depth = 1f
            step = remaining * speed
        }
        depth -= step
        rotation += step * spinRate * spinScale
    }

    // GalaxyLayer samples the same curve in reverse to find the unrotated gas and dust.
    fun rotationAt(r: Float) = rotation / (1f + 1.65f * r * r)

    fun prepare(width: Int, height: Int): Boolean {
        val scale = radius * min(width, height)
        rx = scale / width
        ry = scale / height
        // Include the far rim even after the nucleus has left the screen.
        val farthest = depth + abs(tilt) * radius * FOV
        return abs(x) <= farthest + rx && abs(y) <= farthest + ry
    }

    val opacity: Float get() {
        val fade = min((1f - depth) / 0.16f, (depth - EXIT) / 0.056f).coerceIn(0f, 1f)
        return brightness * fade * fade * (3f - 2f * fade)
    }

    // u,v lie in the spiral plane. h is height perpendicular to it, in disk radii.
    fun clipX(u: Float, v: Float, h: Float = 0f) = x + rx * (u * c - (v * inclination - h * tilt) * s)
    fun clipY(u: Float, v: Float, h: Float = 0f) = y + ry * (u * s + (v * inclination - h * tilt) * c)
    fun clipW(v: Float, h: Float = 0f) = depth + radius * FOV * (v * tilt + h * inclination)

    private companion object {
        const val EXIT = 0.11f
        // Half the short-axis view span at unit depth. Even the nearest rim stays in front.
        const val FOV = 0.36f
    }
}
