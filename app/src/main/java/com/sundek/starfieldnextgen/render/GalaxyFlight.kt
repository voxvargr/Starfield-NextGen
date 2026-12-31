package com.sundek.starfieldnextgen.render

import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** An inclined disk with a fixed axis and a rotating field of gas and stars. */
internal class GalaxyFlight(private val index: Int, private val random: Random) {
    private val close = index == 0
    private val extent = if (close) HALO_RADIUS else 1f
    private val brakeDistance = if (close) 0.24f else 0.11f
    private var turn = 0f
    private var width = 1
    private var height = 1
    private var end = 0f
    private var reachX = 0f
    private var reachY = 0f
    private var remaining = 1.0
    private var offset = 0f
    private var dirX = 0f
    private var dirY = 0f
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
        remaining = (0.54f + (index * 0.31f) % 0.45f).toDouble()
        updatePosition()
    }

    private fun reset() {
        val angle = if (speed == 0f) (index + random.nextFloat() * 0.65f) * 1.0472f
            else random.nextFloat() * 6.283185f
        offset = if (close) 0.145f + random.nextFloat() * 0.038f else 0.19f + 0.25f * random.nextFloat()
        dirX = cos(angle)
        dirY = sin(angle)
        // Begin the glide near the edge, including for smaller, off-axis galaxies.
        turn = max(0.18f, offset * max(abs(dirX), abs(dirY)) * 1.08f)
        speed = if (close) 0.025f + random.nextFloat() * 0.006f else 0.011f + random.nextFloat() * 0.007f
        radius = if (close) 0.29f else 0.038f + random.nextFloat() * 0.062f
        inclination = if (index % 3 == 1) 0.24f else 0.51f + random.nextFloat() * 0.36f
        val roll = random.nextFloat() * 6.283185f
        c = cos(roll)
        s = sin(roll)
        // Keep the near rim facing out along the path so the disk doesn't flip through edge-on.
        val slope = sqrt(1f - inclination * inclination)
        tilt = if (dirY * c - dirX * s > 0f) -slope else slope
        seed = random.nextFloat()
        // Roughly 8–10 degrees through the bright part of a cinematic pass at the core.
        // Derive both handedness and speed without disturbing the scene's random stream.
        spinRate = (if ((seed * 11f) % 1f < 0.5f) 1f else -1f) *
            (0.225f + 0.055f * ((seed * 17f) % 1f))
        rotation = 0f
        brightness = if (close) 1f else 0.52f + random.nextFloat() * 0.35f
        updateBounds()
    }

    fun advance(travel: Float, spinScale: Float = 1f) {
        var step = travel.toDouble() * speed
        while (remaining - step <= end) {
            // A resize can put the last stars outside the new, narrower view.
            val timeLeft = (step - max(0.0, remaining - end)) / speed
            reset()
            remaining = 1.0
            step = timeLeft * speed
        }
        remaining -= step
        updatePosition()
        rotation += step.toFloat() * spinRate * spinScale
    }

    private fun updatePosition() {
        val z = remaining.toFloat()
        val past = (turn - z).coerceAtLeast(0f)
        // Match the incoming depth velocity, then finish the zoom early enough
        // that the trailing arms also slow down instead of stretching away.
        val zoom = (1f - past / (3f * ZOOM_DEPTH)).coerceAtLeast(0f)
        depth = if (past == 0f) z else turn - ZOOM_DEPTH * (1f - zoom * zoom * zoom)

        // Integrate a smoothstep change in projected speed from 100% to 80%.
        // Measuring from the turn makes the result independent of frame rate.
        val t = min(1f, past / brakeDistance)
        val braking = brakeDistance * t * t * t * (1f - 0.5f * t)
        val glide = past - SLOWDOWN * (braking + max(0f, past - brakeDistance))
        val lateral = if (past == 0f) offset else depth * (offset / turn) * (1f + glide / turn)
        x = dirX * lateral
        y = dirY * lateral
    }

    // GalaxyLayer samples the same curve in reverse to find the unrotated gas and dust.
    fun rotationAt(r: Float) = rotation / (1f + 1.65f * r * r)

    private fun updateBounds() {
        val scale = radius * min(width, height)
        rx = scale / width
        ry = scale / height
        // Project the enclosing sphere onto each clip plane (x ± w and y ± w).
        // Its radius covers every orientation of the disk and its outer stars.
        val rz = radius * FOV
        reachX = extent * sqrt(rx * rx + rz * rz)
        reachY = extent * sqrt(ry * ry + rz * rz)
        // Use the slowest speed and maximum magnification to guarantee the
        // entire halo has passed the edge before the next encounter starts.
        val near = turn - ZOOM_DEPTH
        val edge = max(abs(dirX) / (near + reachX + MARGIN), abs(dirY) / (near + reachY + MARGIN))
        val departure = turn * (turn / (offset * near * edge) - 1f)
        end = turn - max(0f, departure) / (1f - SLOWDOWN)
    }

    fun prepare(width: Int, height: Int): Boolean {
        if (this.width != width || this.height != height) {
            this.width = width
            this.height = height
            updateBounds()
        }
        return abs(x) <= depth + reachX && abs(y) <= depth + reachY
    }

    val opacity: Float get() {
        val fade = ((1f - depth) / 0.16f).coerceIn(0f, 1f)
        return brightness * fade * fade * (3f - 2f * fade)
    }

    // u,v lie in the spiral plane. h is height perpendicular to it, in disk radii.
    fun clipX(u: Float, v: Float, h: Float = 0f) = x + rx * (u * c - (v * inclination - h * tilt) * s)
    fun clipY(u: Float, v: Float, h: Float = 0f) = y + ry * (u * s + (v * inclination - h * tilt) * c)
    fun clipW(v: Float, h: Float = 0f) = depth + radius * FOV * (v * tilt + h * inclination)

    private companion object {
        const val ZOOM_DEPTH = 0.025f
        const val SLOWDOWN = 0.20f
        const val MARGIN = 0.008f
        const val HALO_RADIUS = 1.40f // sqrt(1.35² + 0.34²), rounded up
        // Half the short-axis view span at unit depth. Even the nearest rim stays in front.
        const val FOV = 0.36f
    }
}
