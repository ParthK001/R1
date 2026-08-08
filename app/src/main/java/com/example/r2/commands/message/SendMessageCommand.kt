package com.example.r2.commands.message

import android.content.Context
import com.example.r2.commands.Command
import com.example.r2.commands.CommandResult

/**
 * SCAFFOLD ONLY - not implemented.
 *
 * Future home for commands like "message mom I'm on my way". There's no
 * public API for sending a WhatsApp/SMS message on someone's behalf, so
 * this will most likely end up using the Accessibility Service to type
 * into and tap "send" inside the target app's own UI.
 */
class SendMessageCommand(
    private val recipient: String,
    private val message: String
) : Command {

    override fun execute(context: Context): CommandResult {
        return CommandResult(
            success = false,
            message = "Sending messages isn't implemented yet."
        )
    }
}
