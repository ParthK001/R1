package com.example.r2.commands.close

import android.content.Context
import com.example.r2.accessibility.R1AccessibilityService
import com.example.r2.commands.Command
import com.example.r2.commands.CommandResult
import com.example.r2.launcher.AppLauncher

/**
 * Command for "close <app>" / "quit <app>".
 *
 * Android gives apps no API to force-quit another app - the closest
 * sanctioned equivalent is sending the device home via the Accessibility
 * Service's GLOBAL_ACTION_HOME, which backgrounds whatever's currently in
 * front (the same as tapping the home button yourself). It's not a hard
 * kill, but it's what "close this" means for most people day to day, and
 * it's one documented, stable API call - no fragile per-app or
 * per-launcher tap targets like OpenAppPageCommand needs for reels-style
 * navigation.
 *
 * Only acts if [appQuery] resolves to the app currently in the
 * foreground (tracked by R1AccessibilityService from window-state
 * events), so "close spotify" while you're in Chrome does nothing
 * surprising - it just tells you Spotify isn't open.
 */
class CloseAppCommand(private val appQuery: String) : Command {

    override fun execute(context: Context): CommandResult {
        val packageName = AppLauncher.resolvePackage(appQuery)
            ?: return CommandResult(
                success = false,
                message = "Couldn't find an installed app matching \"$appQuery\"."
            )

        val service = R1AccessibilityService.instance
            ?: return CommandResult(
                success = false,
                message = "Closing apps needs the R1 Accessibility Service enabled first " +
                    "(Settings → Accessibility → R1)."
            )

        if (!service.isForeground(packageName)) {
            return CommandResult(
                success = false,
                message = "\"$appQuery\" doesn't seem to be open right now."
            )
        }

        val closed = service.goHome()
        return CommandResult(
            success = closed,
            message = if (closed) "Closed \"$appQuery\"." else "Couldn't close \"$appQuery\"."
        )
    }
}
