package com.sundek.starfieldnextgen.settings

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewAllPreferencesTest {
    @Test
    fun readingHighDensitySettingsDoesNotRewriteTheSlider() {
        val prefs = FakeSharedPreferences()
        for (count in listOf(8200, 9000, 11999, 12000)) {
            prefs.edit().putInt(StarfieldPrefs.KEY_STAR_COUNT, count).apply()
            assertEquals(count, StarfieldPrefs.read(prefs).starCount)
            assertEquals(count, prefs.getInt(StarfieldPrefs.KEY_STAR_COUNT, -1))
        }
    }

    @Test
    fun comfortSettingsKeepManualPreviewsAndExplicitZeroGalaxyDensity() {
        val prefs = FakeSharedPreferences()
        val fresh = StarfieldPrefs.read(prefs)
        assertTrue(fresh.deepSkyAmount > 0f)
        assertEquals(ResolvedBodyDetail.AUTO, fresh.resolvedBodyDetail)
        prefs.edit()
            .putInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 0)
            .putString(StarfieldPrefs.KEY_RESOLVED_BODY_DETAIL, StarfieldPrefs.RESOLVED_BODY_DETAIL_OFF)
            .putInt(StarfieldPrefs.KEY_BACKGROUND_BRIGHTNESS, 65)
            .putBoolean(StarfieldPrefs.KEY_REDUCED_MOTION, true)
            .putBoolean(StarfieldPrefs.KEY_BRIGHT_EVENTS, false)
            .putBoolean(StarfieldPrefs.KEY_ECONOMICAL_CLOUDS, true)
            .apply()
        assertTrue(StarfieldPrefs.armPreviewObject(prefs, PreviewObject.PULSAR))
        val scene = StarfieldPrefs.read(prefs)
        assertEquals(0f, scene.deepSkyAmount, 0f)
        assertEquals(ResolvedBodyDetail.OFF, scene.resolvedBodyDetail)
        assertEquals(0.65f, scene.backgroundBrightness, 0.001f)
        assertTrue(scene.reducedMotion)
        assertFalse(scene.brightEvents)
        assertTrue(scene.economicalClouds)
        assertEquals(PreviewObject.PULSAR, StarfieldPrefs.previewObjectRequested(prefs))
    }

    @Test
    fun originalSupernovaAndPulsarPreviewsRetainSingleRequestSemantics() {
        val prefs = FakeSharedPreferences()

        assertTrue(StarfieldPrefs.armPreviewObject(prefs, PreviewObject.SUPERNOVA))
        assertEquals(PreviewObject.SUPERNOVA, StarfieldPrefs.previewObjectRequested(prefs))
        assertTrue(prefs.getBoolean(StarfieldPrefs.KEY_TEST_SUPERNOVA, false))
        assertTrue(StarfieldPrefs.consumePreviewObject(prefs, PreviewObject.SUPERNOVA))
        assertNull(StarfieldPrefs.previewObjectRequested(prefs))

        assertTrue(StarfieldPrefs.armPreviewObject(prefs, PreviewObject.PULSAR))
        assertEquals(PreviewObject.PULSAR, StarfieldPrefs.previewObjectRequested(prefs))
        assertTrue(prefs.getBoolean(StarfieldPrefs.KEY_TEST_PULSAR, false))
        assertTrue(StarfieldPrefs.consumePreviewObject(prefs, PreviewObject.PULSAR))
        assertNull(StarfieldPrefs.previewObjectRequested(prefs))
    }

    @Test
    fun parkedPreviewCannotReplaceAnEnabledPendingRequest() {
        val prefs = FakeSharedPreferences()

        assertTrue(StarfieldPrefs.armPreviewObject(prefs, PreviewObject.SUPERNOVA))
        assertFalse(StarfieldPrefs.armPreviewObject(prefs, PreviewObject.ROGUE_PLANET))
        assertEquals(PreviewObject.SUPERNOVA, StarfieldPrefs.previewObjectRequested(prefs))
    }

    @Test
    fun previewAllCannotBeArmedWhileTheShowcaseIsParked() {
        val prefs = FakeSharedPreferences()

        assertFalse(StarfieldPrefs.armPreviewAll(prefs))
        assertFalse(StarfieldPrefs.armNextPreviewAll(prefs, PreviewObject.SUPERNOVA))
        assertNull(StarfieldPrefs.previewObjectRequested(prefs))
        assertNull(StarfieldPrefs.previewAllSessionState(prefs))
        assertFalse(StarfieldPrefs.previewAllSessionActive(prefs))
    }

    @Test
    fun stalePreviewAllSessionAndItsRequestAreRetired() {
        val prefs = FakeSharedPreferences()
        prefs.edit()
            .putBoolean(StarfieldPrefs.KEY_PREVIEW_ALL_ACTIVE, true)
            .putString(StarfieldPrefs.KEY_PREVIEW_ALL_CURRENT, PreviewObject.SUPERNOVA.preferenceValue)
            .putInt(StarfieldPrefs.KEY_PREVIEW_ALL_INDEX, 0)
            .putString(StarfieldPrefs.KEY_PREVIEW_OBJECT, PreviewObject.SUPERNOVA.preferenceValue)
            .putBoolean(StarfieldPrefs.KEY_TEST_SUPERNOVA, true)
            .putInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, 73)
            .commit()

        assertNull(StarfieldPrefs.previewObjectRequested(prefs))
        StarfieldPrefs.sanitizePreviewState(prefs)

        assertNull(StarfieldPrefs.previewObjectRequested(prefs))
        assertFalse(prefs.contains(StarfieldPrefs.KEY_PREVIEW_OBJECT))
        assertFalse(prefs.contains(StarfieldPrefs.KEY_PREVIEW_ALL_ACTIVE))
        assertFalse(prefs.contains(StarfieldPrefs.KEY_PREVIEW_ALL_CURRENT))
        assertFalse(prefs.contains(StarfieldPrefs.KEY_PREVIEW_ALL_INDEX))
        assertFalse(prefs.contains(StarfieldPrefs.KEY_TEST_SUPERNOVA))
        assertEquals(73, prefs.getInt(StarfieldPrefs.KEY_DEEP_SKY_AMOUNT, -1))
    }

    @Test
    fun staleUnsupportedSingleRequestIsRetiredWithoutTouchingAstronomySettings() {
        val prefs = FakeSharedPreferences()
        prefs.edit()
            .putString(StarfieldPrefs.KEY_PREVIEW_OBJECT, PreviewObject.GALAXY_SCALE_LENS.preferenceValue)
            .putString(StarfieldPrefs.KEY_ASTRONOMY_STYLE, StarfieldPrefs.ASTRONOMY_STYLE_STRICT)
            .commit()

        assertNull(StarfieldPrefs.previewObjectRequested(prefs))
        StarfieldPrefs.sanitizePreviewState(prefs)

        assertNull(StarfieldPrefs.previewObjectRequested(prefs))
        assertFalse(prefs.contains(StarfieldPrefs.KEY_PREVIEW_OBJECT))
        assertEquals(
            StarfieldPrefs.ASTRONOMY_STYLE_STRICT,
            prefs.getString(StarfieldPrefs.KEY_ASTRONOMY_STYLE, null)
        )
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any>()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()

        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String, defValue: Int): Int =
            values[key] as? Int ?: defValue

        override fun getLong(key: String, defValue: Long): Long =
            values[key] as? Long ?: defValue

        override fun getFloat(key: String, defValue: Float): Float =
            values[key] as? Float ?: defValue

        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            values[key] as? Boolean ?: defValue

        override fun contains(key: String): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = FakeEditor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener
        ) = Unit

        private inner class FakeEditor : SharedPreferences.Editor {
            private val updates = mutableMapOf<String, Any?>()
            private var clearRequested = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
                updates[key] = value
            }

            override fun putStringSet(
                key: String,
                values: MutableSet<String>?
            ): SharedPreferences.Editor = apply {
                updates[key] = values?.toSet()
            }

            override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply {
                updates[key] = value
            }

            override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply {
                updates[key] = value
            }

            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply {
                updates[key] = value
            }

            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply {
                updates[key] = value
            }

            override fun remove(key: String): SharedPreferences.Editor = apply {
                updates[key] = null
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearRequested = true
                updates.clear()
            }

            override fun commit(): Boolean {
                if (clearRequested) values.clear()
                for ((key, value) in updates) {
                    if (value == null) values.remove(key) else values[key] = value
                }
                return true
            }

            override fun apply() {
                commit()
            }
        }
    }
}
