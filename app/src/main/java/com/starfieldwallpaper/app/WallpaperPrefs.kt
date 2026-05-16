package com.starfieldwallpaper.app

import android.content.Context
import android.preference.PreferenceManager

object WallpaperPrefs {
    fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    /** 60 when "Cap frame rate" switch is on (default), 30 when off (battery-friendly). */
    fun targetFpsInt(context: Context): Int =
        if (prefs(context).getBoolean("fps_cap_toggle", true)) 60 else 30

    fun reducedMotion(context: Context): Boolean =
        prefs(context).getBoolean("reduced_motion", false)

    fun pauseOnPowerSave(context: Context): Boolean =
        prefs(context).getBoolean("pause_power_save", true)
}
