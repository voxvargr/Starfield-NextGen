package com.sundek.starfieldnextgen.render

/** Active play time only. Reduce each phase by its own period before narrowing to float. */
internal class SceneClock {
    private var seconds = 0.0

    fun advance(dt: Float) {
        seconds += dt
    }

    fun angle(phase: Float, radiansPerSecond: Float): Float =
        ((phase + seconds * radiansPerSecond) % (2.0 * Math.PI)).toFloat()

    // The background uses integer harmonics of this one cycle.
    val backdropPhase get() = angle(0f, 0.18f)
    val legacyTime get() = (seconds % 240.0).toFloat()
}
