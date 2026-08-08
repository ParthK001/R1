package com.example.r2

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.example.r2.accessibility.R1AccessibilityService

/**
 * Answers to "is R1 fully set up yet" - one function per requirement,
 * each checking real OS/app state rather than assuming. MainActivity uses
 * these to decide which "fix this" buttons to show on screen, refreshed
 * in onResume so coming back from a permission dialog or a Settings
 * screen updates the panel immediately instead of needing a restart.
 */
object SetupStatus {

    fun hasMicPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /** Notification permission only exists (and matters) on Android 13+. */
    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun isBatteryExempted(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Checked via R1AccessibilityService.instance rather than parsing the
     * Settings.Secure string list - if the service is actually connected
     * and holding a live reference, it's genuinely on; that's a more
     * direct ground-truth check than re-deriving it from a settings string.
     */
    fun isAccessibilityEnabled(): Boolean = R1AccessibilityService.instance != null
}
