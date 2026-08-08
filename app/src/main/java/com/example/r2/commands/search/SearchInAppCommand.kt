package com.example.r2.commands.search

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.r2.commands.Command
import com.example.r2.commands.CommandResult

/**
 * Command for "play <query> on <app>" / "search <query> on <app>".
 *
 * IMPORTANT: this does NOT actually press play. There's no public,
 * free Android API to auto-play a specific track/video inside another
 * app - real auto-play needs that app's web API (YouTube Data API /
 * Spotify Web API), which requires you to create your own API
 * credentials. Instead, this opens the target app already showing
 * search results for [query] - you tap the top one to play. That's
 * one tap instead of typing the whole search yourself, works today,
 * and needs zero setup or credentials.
 */
class SearchInAppCommand(
    private val appName: String,
    private val query: String
) : Command {

    override fun execute(context: Context): CommandResult {
        val intent = buildSearchIntent() ?: return CommandResult(
            success = false,
            message = "I don't know how to search \"$appName\" yet. Supported: youtube, spotify."
        )

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(intent)
            CommandResult(success = true, message = "Searching \"$query\" on $appName - tap a result to play it.")
        } catch (e: ActivityNotFoundException) {
            CommandResult(success = false, message = "Couldn't open $appName - is it installed?")
        }
    }

    private fun buildSearchIntent(): Intent? = when (appName) {
        // https://www.youtube.com/results?search_query=... opened with
        // setPackage forces it into the YouTube app (instead of a browser)
        // when YouTube is installed.
        "youtube" -> Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
        ).apply { setPackage("com.google.android.youtube") }

        // spotify:search:<query> is Spotify's own documented URI scheme
        // for opening search results directly inside the app.
        "spotify" -> Intent(
            Intent.ACTION_VIEW,
            Uri.parse("spotify:search:${Uri.encode(query)}")
        )

        else -> null
    }
}
