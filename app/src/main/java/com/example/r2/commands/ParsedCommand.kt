package com.example.r2.commands

/**
 * The structured result of [CommandParser.parse] - what the user *meant*,
 * before we've tried to actually do anything about it.
 *
 * Keeping "what did the user mean" (this file) separate from "how do we do
 * it" ([Command] implementations) means the parsing logic can be unit
 * tested without touching Android APIs at all.
 */
sealed class ParsedCommand {

    /** e.g. "open spotify" -> OpenApp("spotify") */
    data class OpenApp(val appQuery: String) : ParsedCommand()

    /**
     * e.g. "close spotify" -> CloseApp("spotify")
     * Recognized by the parser already, even though executing it is still
     * a scaffold - see commands/close/CloseAppCommand.kt.
     */
    data class CloseApp(val appQuery: String) : ParsedCommand()

    /**
     * e.g. "open facebook reels" -> OpenAppPage("facebook", "reels")
     * "page" is a loose keyword like "reels"/"explore"/"shorts"/"status" -
     * whether we actually know how to navigate to it depends on
     * [com.example.r2.accessibility.PageTargets].
     */
    data class OpenAppPage(val appQuery: String, val page: String) : ParsedCommand()

    /**
     * e.g. "play shape of you on youtube" -> SearchInApp("youtube", "shape of you")
     * Opens the app already searching for [query] - see
     * commands/search/SearchInAppCommand.kt for why this doesn't literally
     * press play.
     */
    data class SearchInApp(val appName: String, val query: String) : ParsedCommand()

    /**
     * e.g. "turn on flashlight" -> ToggleSetting(FLASHLIGHT, true)
     * "turn off wifi" -> ToggleSetting(WIFI, false)
     */
    data class ToggleSetting(val setting: SettingType, val turnOn: Boolean) : ParsedCommand()

    /** We couldn't figure out what the user wanted. */
    object Unknown : ParsedCommand()
}
