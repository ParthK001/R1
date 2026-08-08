package com.example.r2.commands.page

import android.content.Context
import com.example.r2.accessibility.PageTargets
import com.example.r2.accessibility.R1AccessibilityService
import com.example.r2.commands.Command
import com.example.r2.commands.CommandResult
import com.example.r2.launcher.AppLauncher

/**
 * Command for "open <app> <page>", e.g. "open facebook reels".
 *
 * There's no public Android API to jump straight to a specific tab
 * inside another app, so this: (1) launches the app normally via
 * [AppLauncher], then (2) asks [R1AccessibilityService] to watch for
 * that app coming to the foreground and tap the matching tab.
 *
 * This is genuinely best-effort, for three reasons:
 *  - It needs you to have enabled the R1 Accessibility Service in
 *    Settings. If you haven't, we still open the app - we just can't
 *    navigate further, and we tell you why.
 *  - It depends on the target app's current accessibility labels
 *    matching what's in [PageTargets], which can drift after app updates.
 *  - It's asynchronous - we don't control how long the app takes to load,
 *    so this command's result is reported before we actually know
 *    whether the tap landed.
 */
class OpenAppPageCommand(
    private val appQuery: String,
    private val page: String
) : Command {

    override fun execute(context: Context): CommandResult {
        val packageName = AppLauncher.resolvePackage(appQuery)
            ?: return CommandResult(
                success = false,
                message = "Couldn't find an installed app matching \"$appQuery\"."
            )

        if (!PageTargets.supports(packageName, page)) {
            val launched = AppLauncher.launch(context, appQuery)
            return CommandResult(
                success = launched,
                message = "I don't know how to jump straight to \"$page\" in " +
                    "\"$appQuery\" yet - opened the app instead."
            )
        }

        val service = R1AccessibilityService.instance
        if (service == null) {
            AppLauncher.launch(context, appQuery)
            return CommandResult(
                success = false,
                message = "Opened \"$appQuery\", but jumping to \"$page\" needs the R1 " +
                    "Accessibility Service enabled first (Settings → Accessibility → R1)."
            )
        }

        // Arm the watch *before* launching, so we don't miss the window
        // event if the app opens unusually fast.
        service.watchForPage(packageName, page)
        val launched = AppLauncher.launch(context, appQuery)

        return CommandResult(
            success = launched,
            message = if (launched) {
                "Opening \"$appQuery\" and trying to jump to \"$page\"..."
            } else {
                "Couldn't find an installed app matching \"$appQuery\"."
            }
        )
    }
}
