package com.example.r2.accessibility

/**
 * Per-app, per-page lookup table used by [R1AccessibilityService] to find
 * and tap a specific tab/section after an app opens (e.g. Facebook's
 * Reels tab).
 *
 * HOW THIS WORKS: each entry is a list of accessibility labels (screen
 * reader text - the same labels TalkBack would read out loud) to search
 * for, tried in order. These are the *real*, documented purpose of
 * Android's accessibility APIs, which is why this approach is more
 * durable than hardcoding pixel coordinates.
 *
 * HOW HONEST THIS IS: these label guesses are based on typical Android
 * conventions, not verified against a live device (I can't see your
 * phone's screen). Apps change their UI and labels over time without
 * notice, so an entry that works today can silently stop matching after
 * an app update. If "open facebook reels" stops navigating correctly:
 *   1. Open the app and turn on TalkBack (Settings -> Accessibility ->
 *      TalkBack), or use an "Accessibility Scanner" app.
 *   2. Focus the tab in question and note what label it reads out.
 *   3. Update the list below to match.
 */
object PageTargets {

    // package name -> (page keyword -> candidate accessibility labels)
    private val TARGETS: Map<String, Map<String, List<String>>> = mapOf(
        "com.facebook.katana" to mapOf(
            "reels" to listOf("Reels", "Reels tab", "Watch Reels")
        ),
        "com.instagram.android" to mapOf(
            "reels" to listOf("Reels", "Reels tab"),
            "explore" to listOf("Search and Explore", "Explore")
        ),
        "com.google.android.youtube" to mapOf(
            "shorts" to listOf("Shorts", "YouTube Shorts")
        ),
        "com.whatsapp" to mapOf(
            "status" to listOf("Status")
        ),
        // Quick Settings tiles, not app tabs - same package + label lookup
        // reused for a different purpose (see watchForToggle in
        // R1AccessibilityService). Stock Android labels; OEM skins
        // (Samsung, MIUI, ...) may rename or relabel these tiles.
        "com.android.systemui" to mapOf(
            "wifi" to listOf("Wi-Fi", "WiFi", "Wifi"),
            "bluetooth" to listOf("Bluetooth")
        )
    )

    /** The candidate labels to look for, or null if we have no target for this app/page. */
    fun labelsFor(packageName: String, page: String): List<String>? =
        TARGETS[packageName]?.get(page)

    /** Whether we know *any* way to navigate to [page] inside [packageName]. */
    fun supports(packageName: String, page: String): Boolean =
        labelsFor(packageName, page) != null
}
