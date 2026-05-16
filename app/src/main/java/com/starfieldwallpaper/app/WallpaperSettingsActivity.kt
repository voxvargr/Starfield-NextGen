package com.starfieldwallpaper.app

import android.os.Bundle
import android.preference.PreferenceActivity

/**
 * Shows wallpaper-related preferences (also linked from the live wallpaper picker via XML meta-data).
 */
class WallpaperSettingsActivity : PreferenceActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fragmentManager.beginTransaction()
            .replace(android.R.id.content, WallpaperSettingsFragment())
            .commit()
    }
}
