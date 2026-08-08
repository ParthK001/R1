package com.example.r2.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * R1's Accessibility Service. Read this whole comment before touching this
 * file - it explains a security-sensitive piece of Android.
 *
 * WHY THIS EXISTS
 * Normal apps cannot tap buttons on your behalf, press "back" for you, or
 * read what's drawn on screen in other apps - Android blocks that by
 * design, because it would otherwise be a huge spying/clickjacking risk.
 * The one sanctioned way to do those things is an AccessibilityService.
 * Because it's so powerful, Android requires it to be turned on by hand:
 *
 *     Settings -> Accessibility -> Installed apps -> R1 -> toggle on
 *
 * No app - including this one - is allowed to flip that switch itself.
 *
 * WHAT THIS SERVICE ACTUALLY DOES RIGHT NOW
 * One thing: [watchForPage]. When a command like "open facebook reels"
 * runs, OpenAppPageCommand launches Facebook and then calls
 * `R1AccessibilityService.instance?.watchForPage("com.facebook.katana",
 * "reels")`. From then on, every accessibility event this service
 * receives is checked against that pending target; once Facebook's
 * window is on screen, we search it for a tappable element labeled
 * "Reels" (see [PageTargets]) and tap it via performAction(ACTION_CLICK).
 *
 * This is fire-and-forget and asynchronous by nature: OpenAppPageCommand
 * returns its result (shown in the app log) *before* the app has
 * necessarily finished loading, so it can only ever say "trying to", not
 * "done".
 *
 * It also tracks [lastForegroundPackage] from window-state events, and
 * exposes [goHome] (a thin wrapper over the stable, documented
 * GLOBAL_ACTION_HOME) so CloseAppCommand can send the current app to the
 * background without any fragile per-app or per-launcher tap targets.
 *
 * [watchForToggle] reuses the same pending-target machinery for a second
 * purpose: real wifi/Bluetooth toggling. ToggleSettingCommand arms a
 * watch for the "com.android.systemui" Quick Settings tile, then calls
 * [openQuickSettings] (GLOBAL_ACTION_QUICK_SETTINGS). Unlike page
 * navigation, a toggle only taps the tile if its current on/off state
 * doesn't already match what was asked for - otherwise "turn on wifi"
 * when wifi is already on would just turn it off. Once a toggle is
 * resolved (tapped, already correct, or given up on), we also send the
 * device home a moment later - otherwise you're left staring at an open
 * Quick Settings panel instead of back wherever you were.
 *
 * WHAT'S STILL NOT HERE
 * Reading screen content for its own sake isn't wired to anything yet.
 */
class R1AccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "R1AccessibilityService"

        // How many accessibility events to keep trying on before giving up
        // on a pending navigation (the target app might just be slow to load).
        private const val MAX_ATTEMPTS = 20

        // Other classes (like OpenAppPageCommand) reach the running service
        // through this reference rather than a bound Service connection -
        // simplest option for a single, always-either-on-or-off service.
        // Null whenever the user hasn't enabled the service in Settings.
        var instance: R1AccessibilityService? = null
            private set

        // Small delay before going home after a toggle - long enough for
        // the tap's ripple/state-change animation to actually register.
        private const val HOME_AFTER_TOGGLE_DELAY_MS = 350L
    }

    private val handler = Handler(Looper.getMainLooper())

    /**
     * A pending tap we're waiting for the right window to appear for.
     * [desiredChecked] distinguishes the two use cases: null means "always
     * tap" (page navigation, e.g. Reels); non-null means "only tap if the
     * tile's current checked state doesn't already match this" (a toggle).
     */
    private data class PendingNavigation(
        val packageName: String,
        val page: String,
        val desiredChecked: Boolean? = null,
        var attemptsLeft: Int = MAX_ATTEMPTS
    )

    private var pending: PendingNavigation? = null

    /** The package name of whatever window was most recently reported as active. */
    var lastForegroundPackage: String? = null
        private set

    /** Called once, right after you enable the service in Settings. */
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.d(TAG, "R1 accessibility service connected")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
        handler.removeCallbacksAndMessages(null)
    }

    /**
     * Asks the service to tap the element matching [page] (see
     * [PageTargets]) the next time [packageName]'s window becomes active.
     * Safe to call even if that never happens - it just gives up after
     * [MAX_ATTEMPTS] accessibility events.
     */
    fun watchForPage(packageName: String, page: String) {
        pending = PendingNavigation(packageName, page)
    }

    /**
     * Arms a watch for the Quick Settings [tile] (see [PageTargets]'s
     * "com.android.systemui" entries), to be tapped only if it isn't
     * already in the [turnOn] state. Call [openQuickSettings] right after
     * to actually trigger the window this watches for.
     */
    fun watchForToggle(tile: String, turnOn: Boolean) {
        pending = PendingNavigation("com.android.systemui", tile, desiredChecked = turnOn)
    }

    /** Expands the Quick Settings panel - the same as swiping down twice. */
    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    /** True if [packageName] is the most recently seen foreground app. */
    fun isForeground(packageName: String): Boolean = lastForegroundPackage == packageName

    /**
     * Sends the device to the home screen - the same as pressing the home
     * button. Backgrounds whatever's currently in front; this is what
     * CloseAppCommand uses instead of trying to force-kill a process
     * (Android gives apps no API for that).
     */
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.packageName?.toString()?.let { lastForegroundPackage = it }
        }

        val target = pending ?: return
        if (event.packageName?.toString() != target.packageName) return

        val labels = PageTargets.labelsFor(target.packageName, target.page)
        if (labels == null) {
            pending = null
            return
        }

        val root = rootInActiveWindow
        val handled = root != null && findAndClick(root, labels, target.desiredChecked)

        if (handled) {
            Log.d(TAG, "Handled \"${target.page}\" in ${target.packageName}")
            pending = null
            if (target.desiredChecked != null) goHomeAfterToggle()
            return
        }

        target.attemptsLeft--
        if (target.attemptsLeft <= 0) {
            Log.w(TAG, "Gave up looking for \"${target.page}\" in ${target.packageName}")
            pending = null
            if (target.desiredChecked != null) goHomeAfterToggle()
        }
    }

    /**
     * Only used for toggles (desiredChecked != null), never for page
     * navigation - when you ask R1 to open Facebook Reels, staying on
     * that screen is the whole point, so this must not fire there.
     */
    private fun goHomeAfterToggle() {
        handler.postDelayed({ goHome() }, HOME_AFTER_TOGGLE_DELAY_MS)
    }

    override fun onInterrupt() {
        Log.w(TAG, "R1 accessibility service interrupted")
    }

    /**
     * Finds a node matching [labels] and clicks it (or the nearest clickable
     * ancestor). If [desiredChecked] is non-null, first walks up to the
     * nearest checkable ancestor (QS tiles expose their on/off state via
     * isChecked) and skips the click - reporting success anyway - when
     * that state already matches, so toggling something already in the
     * requested state is a no-op instead of flipping it the wrong way.
     */
    private fun findAndClick(root: AccessibilityNodeInfo, labels: List<String>, desiredChecked: Boolean?): Boolean {
        val target = findNodeByLabel(root, labels) ?: return false

        if (desiredChecked != null) {
            var checkable: AccessibilityNodeInfo? = target
            while (checkable != null && !checkable.isCheckable) {
                checkable = checkable.parent
            }
            if (checkable?.isChecked == desiredChecked) {
                return true // already in the state we want - nothing to do
            }
        }

        var node: AccessibilityNodeInfo? = target
        while (node != null) {
            if (node.isClickable) {
                return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            node = node.parent
        }
        return false
    }

    /** Depth-first search for a node whose text or content description matches one of [labels]. */
    private fun findNodeByLabel(node: AccessibilityNodeInfo, labels: List<String>): AccessibilityNodeInfo? {
        val text = node.text?.toString()
        val description = node.contentDescription?.toString()

        val matches = labels.any { label ->
            text?.contains(label, ignoreCase = true) == true ||
                description?.contains(label, ignoreCase = true) == true
        }
        if (matches) return node

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findNodeByLabel(child, labels)?.let { return it }
        }
        return null
    }
}
