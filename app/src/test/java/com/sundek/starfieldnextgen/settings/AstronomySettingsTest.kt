package com.sundek.starfieldnextgen.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AstronomySettingsTest {
    @Test
    fun unknownStyleAndDetailFallBackToMigrationSafeDefaults() {
        assertEquals(AstronomyStyle.CINEMATIC, AstronomyStyle.fromPreference("future-style"))
        assertEquals(ResolvedBodyDetail.OFF, ResolvedBodyDetail.fromPreference("future-detail"))
    }

    @Test
    fun everyPreviewObjectRoundTripsThroughItsStoredValue() {
        for (previewObject in PreviewObject.entries) {
            assertEquals(previewObject, PreviewObject.fromPreference(previewObject.preferenceValue))
            assertTrue(previewObject.displayLabel.isNotBlank())
        }
        assertNull(PreviewObject.fromPreference("not-an-object"))
    }

    @Test
    fun previewOrderCoversEveryObjectExactlyOnceWithUniqueLabels() {
        assertEquals(PreviewObject.entries.toList(), PreviewObject.previewOrder)
        assertEquals(
            PreviewObject.entries.size,
            PreviewObject.previewOrder.map { it.displayLabel }.toSet().size
        )
    }

    @Test
    fun onlyOriginalShowpiecesAreEnabledWhileExtendedObjectsAreParked() {
        assertEquals(
            listOf(PreviewObject.SUPERNOVA, PreviewObject.PULSAR),
            AstronomyFeatureGate.enabledPreviewObjects
        )
        assertTrue(AstronomyFeatureGate.isPreviewEnabled(PreviewObject.SUPERNOVA))
        assertTrue(AstronomyFeatureGate.isPreviewEnabled(PreviewObject.PULSAR))
        assertTrue(
            PreviewObject.entries
                .filterNot { it == PreviewObject.SUPERNOVA || it == PreviewObject.PULSAR }
                .none(AstronomyFeatureGate::isPreviewEnabled)
        )
    }
}
