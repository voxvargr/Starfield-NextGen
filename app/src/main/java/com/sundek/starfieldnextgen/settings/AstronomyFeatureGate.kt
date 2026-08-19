package com.sundek.starfieldnextgen.settings

/**
 * Keeps the experimental astronomy objects compiled and recoverable while they are parked
 * for a later visual-polish pass. Flip these constants back on when that work resumes.
 */
object AstronomyFeatureGate {
    const val EXTENDED_OBJECTS_ENABLED = false
    const val PREVIEW_ALL_ENABLED = false

    val enabledPreviewObjects: List<PreviewObject>
        get() = if (EXTENDED_OBJECTS_ENABLED) {
            PreviewObject.previewOrder
        } else {
            listOf(PreviewObject.SUPERNOVA, PreviewObject.PULSAR)
        }

    fun isPreviewEnabled(previewObject: PreviewObject): Boolean =
        EXTENDED_OBJECTS_ENABLED ||
            previewObject == PreviewObject.SUPERNOVA ||
            previewObject == PreviewObject.PULSAR
}
