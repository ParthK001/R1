package com.example.r2.commands.launch

import android.content.Context
import com.example.r2.commands.Command
import com.example.r2.commands.CommandResult
import com.example.r2.launcher.AppLauncher

/**
 * The Command that runs for "open <app>" / "launch <app>" style input.
 *
 * This class is deliberately thin: [AppLauncher] does the actual
 * PackageManager work, this class just adapts that into the [Command]
 * interface so [com.example.r2.commands.CommandProcessor] can run it the
 * same uniform way it runs every other command.
 */
class LaunchAppCommand(private val appQuery: String) : Command {

    override fun execute(context: Context): CommandResult {
        val launched = AppLauncher.launch(context, appQuery)

        return if (launched) {
            CommandResult(success = true, message = "Opening \"$appQuery\"...")
        } else {
            CommandResult(
                success = false,
                message = "Couldn't find an installed app matching \"$appQuery\". " +
                    "Known apps: spotify, chrome, whatsapp, youtube, facebook, instagram."
            )
        }
    }
}
