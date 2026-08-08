package com.example.r2.commands.notifications

import android.content.Context
import com.example.r2.commands.Command
import com.example.r2.commands.CommandResult

/**
 * SCAFFOLD ONLY - not implemented.
 *
 * Future home for "read my notifications" style commands. This needs a
 * NotificationListenerService - a separate manual-enable permission from
 * the Accessibility Service, granted via
 * Settings -> Apps -> Special app access -> Notification access.
 */
class ReadNotificationsCommand : Command {

    override fun execute(context: Context): CommandResult {
        return CommandResult(
            success = false,
            message = "Reading notifications isn't implemented yet."
        )
    }
}
