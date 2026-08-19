package com.sundek.starfieldnextgen.settings

/** A preview object that is known to have reached a visible preview surface. */
data class PreviewPresentation(
    val previewObject: PreviewObject,
    val sequencePosition: Int? = null,
    val sequenceTotal: Int? = null
) {
    val announcementText: String
        get() = if (
            sequencePosition != null &&
            sequenceTotal != null &&
            sequencePosition in 1..sequenceTotal
        ) {
            "Rare event $sequencePosition/$sequenceTotal: ${previewObject.displayLabel}"
        } else {
            "Rare event: ${previewObject.displayLabel}"
        }
}
