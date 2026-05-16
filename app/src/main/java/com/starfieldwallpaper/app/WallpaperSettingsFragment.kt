package com.starfieldwallpaper.app

import android.os.Bundle
import android.preference.PreferenceFragment

class WallpaperSettingsFragment : PreferenceFragment() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        addPreferencesFromResource(R.xml.preferences)
    }
}
