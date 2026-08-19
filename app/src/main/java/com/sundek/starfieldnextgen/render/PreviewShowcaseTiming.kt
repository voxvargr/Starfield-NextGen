package com.sundek.starfieldnextgen.render

import com.sundek.starfieldnextgen.settings.PreviewObject

/**
 * Keeps an acknowledged Preview All object on screen before the already-armed
 * next request may replace it. Time advances only while frames are being drawn.
 */
internal class PreviewShowcaseTiming(
    private val holdDurationSeconds: Float = DEFAULT_HOLD_SECONDS
) {
    private var heldObject: PreviewObject? = null
    private var expectedNextObject: PreviewObject? = null
    private var remainingSeconds = 0f

    val isHolding: Boolean
        get() = heldObject != null

    fun isHolding(previewObject: PreviewObject): Boolean = heldObject == previewObject

    fun begin(
        presentedObject: PreviewObject,
        nextObject: PreviewObject?
    ) {
        heldObject = presentedObject
        expectedNextObject = nextObject
        remainingSeconds = holdDurationSeconds.coerceAtLeast(0f)
    }

    /**
     * Returns the object whose forced visual must be retired when its hold ends.
     * A manually replaced request ends the hold immediately.
     */
    fun update(
        dtSeconds: Float,
        pendingObject: PreviewObject?
    ): PreviewObject? {
        val current = heldObject ?: return null
        if (pendingObject != expectedNextObject) return release()
        remainingSeconds = (remainingSeconds - dtSeconds.coerceAtLeast(0f)).coerceAtLeast(0f)
        return if (remainingSeconds <= 0f) release() else null
    }

    fun clear(): PreviewObject? = release()

    private fun release(): PreviewObject? {
        val released = heldObject
        heldObject = null
        expectedNextObject = null
        remainingSeconds = 0f
        return released
    }

    private companion object {
        const val DEFAULT_HOLD_SECONDS = 12.0f
    }
}
