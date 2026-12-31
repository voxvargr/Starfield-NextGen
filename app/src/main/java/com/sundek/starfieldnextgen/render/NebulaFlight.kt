package com.sundek.starfieldnextgen.render

/** Motion and visibility shared by the volumetric and compatibility cloud layers. */
internal object NebulaFlight {
    fun travelScale(depth: Float) = 0.38f + 0.14f * smooth((depth - 0.30f) / 0.90f)

    // Normally take six seconds. In a fast flight, finish the fade before the
    // cloud reaches the foreground, even at the maximum speed setting.
    fun advanceFade(progress: Float, dt: Float, step: Float) =
        (progress + maxOf(dt / 6f, step / 1.55f)).coerceAtMost(1f)

    fun entryLight(progress: Float, depth: Float) =
        smooth(minOf(progress, (3.40f - depth) / 1.35f))

    // A quality change can reintroduce a cloud that is already close to the camera.
    fun adjustPopulation(weight: Float, enabled: Boolean, dt: Float) =
        if (enabled) (weight + dt / 4f).coerceAtMost(1f) else (weight - dt).coerceAtLeast(0f)

    private fun smooth(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
