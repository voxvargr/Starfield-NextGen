package com.sundek.starfieldnextgen.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewPresentationTest {
    @Test
    fun singlePreviewAnnouncementNamesPresentedObject() {
        val presentation = PreviewPresentation(PreviewObject.SUPERNOVA)

        assertEquals("Rare event: Supernova", presentation.announcementText)
    }

    @Test
    fun dormantSequenceMetadataStillFormatsForFutureUse() {
        val presentation = PreviewPresentation(
            previewObject = PreviewObject.SPIRAL_GALAXY,
            sequencePosition = 12,
            sequenceTotal = 21
        )

        assertEquals(
            "Rare event 12/21: Face-on spiral galaxy",
            presentation.announcementText
        )
    }
}
