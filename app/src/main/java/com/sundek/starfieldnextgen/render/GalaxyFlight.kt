package com.sundek.starfieldnextgen.render

import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** An inclined disk with a fixed axis and a rotating field of gas and stars. */
internal class GalaxyFlight(private val index: Int, private val random: Random) {
    private val close = index == 0
    private val extent = if (close) HALO_RADIUS else 1f
    private var turn = 0f
    private var width = 1
    private var height = 1
    private var end = 0f
    private var reachX = 0f
    private var reachY = 0f
    private var remaining = 1.0
    private var offset = 0f
    private var projectionFloor = 0f
    private var projectionShift = 0f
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
    var axis = 0f
        private set
    var kind = GalaxyKind.SPIRAL
        private set
    var brightness = 0f
        private set
    var crossing: ArmCrossing? = null
        private set

    init {
        reset(0.54f + (index * 0.31f) % 0.45f)
        updatePosition()
    }

    private fun reset(start: Float) {
        remaining = start.toDouble()
        val angle = if (speed == 0f) (index + random.nextFloat() * 0.65f) * 1.0472f
            else random.nextFloat() * 6.283185f
        val impact = random.nextFloat()
        dirX = cos(angle)
        dirY = sin(angle)
        speed = if (close) 0.025f + random.nextFloat() * 0.006f else 0.011f + random.nextFloat() * 0.007f
        radius = if (close) 0.29f else 0.038f + random.nextFloat() * 0.062f
        inclination = when {
            close -> 0.20f + random.nextFloat() * 0.70f
            index % 3 == 1 -> 0.24f
            else -> 0.51f + random.nextFloat() * 0.36f
        }
        val roll = random.nextFloat() * 6.283185f
        axis = roll
        c = cos(roll)
        s = sin(roll)
        val slope = sqrt(1f - inclination * inclination)
        seed = random.nextFloat()
        // Give dwarfs the naturally shorter, steep crossings without speeding
        // up the camera or truncating any given route through a disk.
        kind = GalaxyKind.forSeed(seed)
        if (close && kind == GalaxyKind.DWARF && inclination < 0.55f) kind = GalaxyKind.IRREGULAR
        if (!close && kind == GalaxyKind.DWARF) radius *= 0.78f
        // Roughly 8–10 degrees through the bright part of a cinematic pass at the core.
        // Derive both handedness and speed without disturbing the scene's random stream.
        spinRate = (if ((seed * 11f) % 1f < 0.5f) 1f else -1f) *
            (0.225f + 0.055f * ((seed * 17f) % 1f))
        rotation = 0f
        brightness = if (close) 1f else 0.52f + random.nextFloat() * 0.35f
        crossing = if (close) {
            // Choose a physical point in the rotating disk before the encounter
            // starts. The camera never steers to follow the nucleus or the arm.
            val r = 0.19f + 0.15f * impact
            val phase = spiralAngle(r, seed) + (if (dirX < 0f) 3.141593f else 0f)
            val entry = phase + spinRate * start / (1f + 1.65f * r * r)
            val u = r * cos(entry)
            val v = r * sin(entry)
            tilt = if (v > 0f) -slope else slope
            // Limit the core to 82% of the center-to-edge distance as the
            // distant spiral resolves into local stars and gas.
            projectionFloor = max(0.055f, radius * hypot(u, v * inclination) / 0.82f)
            ArmCrossing(u, v, inclination, tilt, radius * FOV, kind, seed, axis)
        } else {
            // A passing core must already be off-axis at its farthest point,
            // including on diagonals. Keep its near rim facing outwards.
            val edgeOffset = 0.44f + 0.12f * impact
            offset = edgeOffset / max(abs(dirX), abs(dirY))
            turn = edgeOffset * 1.08f
            tilt = if (dirY * c - dirX * s > 0f) -slope else slope
            null
        }
        updateBounds()
    }

    fun advance(travel: Float, spinScale: Float = 1f) {
        var step = travel.toDouble() * speed
        while (remaining - step <= end) {
            // A resize can put the last stars outside the new, narrower view.
            val timeLeft = (step - max(0.0, remaining - end)) / speed
            // Sometimes the next group lies beyond a long, empty stretch.
            // At depths above 1 the disk and its associations are invisible.
            val gap = if (close && (seed * 23f) % 1f < 0.28f) 0.45f + 0.50f * seed else 0f
            reset(1f + gap)
            step = timeLeft * speed
        }
        remaining -= step
        updatePosition()
        rotation += step.toFloat() * spinRate * spinScale
    }

    private fun updatePosition() {
        val z = remaining.toFloat()
        val arm = crossing
        if (arm != null) {
            depth = arm.depthAt(z)
            arm.advanceTo(depth)
            projectionShift = hypot(max(0f, depth), projectionFloor) - depth
            x = -rx * (arm.u * c - arm.v * inclination * s)
            y = -ry * (arm.u * s + arm.v * inclination * c)
            return
        }
        val past = (turn - z).coerceAtLeast(0f)
        // Match the incoming depth velocity, then finish the zoom early enough
        // that the trailing arms also slow down instead of stretching away.
        val zoom = (1f - past / (3f * ZOOM_DEPTH)).coerceAtLeast(0f)
        depth = if (past == 0f) z else turn - ZOOM_DEPTH * (1f - zoom * zoom * zoom)

        // Integrate a smoothstep change in projected speed from 100% to 80%.
        // Measuring from the turn makes the result independent of frame rate.
        val t = min(1f, past / BRAKE_DISTANCE)
        val braking = BRAKE_DISTANCE * t * t * t * (1f - 0.5f * t)
        val glide = past - SLOWDOWN * (braking + max(0f, past - BRAKE_DISTANCE))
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
        val arm = crossing
        if (arm != null) {
            end = arm.end
            return
        }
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
            updatePosition()
        }
        val arm = crossing
        if (arm != null) return arm.light > 0f || haloInFront
        return abs(x) <= depth + reachX && abs(y) <= depth + reachY
    }

    val haloInFront get() = depth > -extent * radius * FOV

    val opacity: Float get() {
        val fade = ((1f - depth) / 0.16f).coerceIn(0f, 1f)
        return brightness * fade * fade * (3f - 2f * fade)
    }

    // u,v lie in the spiral plane. h is height perpendicular to it, in disk radii.
    fun clipX(u: Float, v: Float, h: Float = 0f) = x + rx * (u * c - (v * inclination - h * tilt) * s)
    fun clipY(u: Float, v: Float, h: Float = 0f) = y + ry * (u * s + (v * inclination - h * tilt) * c)
    fun clipW(v: Float, h: Float = 0f) = depth + radius * FOV * (v * tilt + h * inclination)

    // Apply one common depth shift to the distant disk and its star clusters
    // so their perspective agrees. The camera ray still passes through (u, v).
    fun projectedW(v: Float, h: Float = 0f) = clipW(v, h) + projectionShift

    companion object {
        fun spiralAngle(r: Float, seed: Float): Float {
            val winding = 3.3f + seed * 1.75f
            return if (GalaxyKind.forSeed(seed) == GalaxyKind.BARRED) {
                // Straight bar to r=0.31, then the logarithmic arms in GalaxyLayer.
                ln(0.45f / (0.14f + max(0.31f, r))) * winding
            } else -ln(0.14f + r) * winding - seed * 6.28f
        }
        private const val ZOOM_DEPTH = 0.025f
        private const val BRAKE_DISTANCE = 0.11f
        private const val SLOWDOWN = 0.20f
        private const val MARGIN = 0.008f
        private const val HALO_RADIUS = 1.40f // sqrt(1.35² + 0.34²), rounded up
        const val FOV = 0.36f
    }
}
