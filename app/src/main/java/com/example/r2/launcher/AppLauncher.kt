package com.example.r2.launcher

import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Knows how to turn a loosely-typed app name ("spotify", "spotify music")
 * into an actually-launched Android app.
 *
 * The name -> package mapping is a hardcoded table for now. Later this
 * could be replaced with a PackageManager query over installed apps
 * (matching against their real display labels) instead of a fixed list -
 * but a hardcoded map is simplest to start with and easy to extend.
 */
object AppLauncher {

    private const val TAG = "AppLauncher"

    // Display name -> Android package name.
    // To teach R1 about a new app, just add a line here.
    private val APP_PACKAGES = mapOf(
        "spotify" to "com.spotify.music",
        "chrome" to "com.android.chrome",
        "whatsapp" to "com.whatsapp",
        "youtube" to "com.google.android.youtube",
        "facebook" to "com.facebook.katana",
        "instagram" to "com.instagram.android"
    )

    /**
     * Finds the package name of a known app whose name appears in
     * [appQuery]. Returns null if nothing matched.
     */
    fun resolvePackage(appQuery: String): String? {
        val normalized = appQuery.trim().lowercase()
        if (normalized.isEmpty()) return null

        // Exact match first, e.g. "spotify" -> "spotify".
        APP_PACKAGES[normalized]?.let { return it }

        // Loose match: the known app name shows up somewhere inside
        // whatever the user typed, e.g. "spotify music" still matches
        // the "spotify" entry.
        return APP_PACKAGES.entries.firstOrNull { (name, _) ->
            normalized.contains(name)
        }?.value
    }

    /**
     * Launches the app matching [appQuery].
     * Returns true if a matching, installed app was launched; false if we
     * either don't know the app, or it isn't installed on this device.
     */
    fun launch(context: Context, appQuery: String): Boolean {
        val packageName = resolvePackage(appQuery) ?: return false

        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent == null) {
            // We know the package name, but PackageManager can't find it -
            // almost always means the app isn't installed.
            Log.w(TAG, "No launch intent for package $packageName (is it installed?)")
            return false
        }

        // Required because we're launching from application/service context,
        // not from an existing Activity's back stack.
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)
        return true
    }
}
