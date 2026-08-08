package com.example.r2.commands.llm

import com.example.r2.commands.ParsedCommand
import com.example.r2.commands.SettingType
import com.example.r2.llm.OpenRouterClient
import org.json.JSONObject

/**
 * Fallback for when CommandParser's fixed rules can't make sense of what
 * you typed. Sends the raw text to an LLM (via OpenRouterClient) with
 * instructions to reply with one small JSON object describing the same
 * kinds of actions CommandParser already recognizes, then converts that
 * JSON into the exact same ParsedCommand type CommandParser produces - so
 * CommandProcessor doesn't need to know or care which parser found the
 * intent, and every Command class stays untouched.
 *
 * This only ever asks for actions R1 already knows how to perform (the
 * lists in the system prompt below) - it can't invent new capabilities,
 * just recognize phrasings the rule-based parser missed.
 */
object SmartCommandInterpreter {

    private val SYSTEM_PROMPT = """
        You are the command interpreter for an Android assistant app called R1.
        Convert the user's message into exactly ONE JSON object, and reply with
        ONLY that JSON - no explanation, no markdown code fences, nothing else.

        Known apps: spotify, chrome, whatsapp, youtube, facebook, instagram
        Known pages (only for facebook, instagram, youtube, whatsapp): reels, explore, shorts, status
        Known search apps: youtube, spotify
        Known settings: flashlight, wifi, bluetooth

        Reply with exactly one of these shapes:
        {"action": "open_app", "app": "<known app>"}
        {"action": "close_app", "app": "<known app>"}
        {"action": "open_app_page", "app": "<known app>", "page": "<known page>"}
        {"action": "search_in_app", "app": "<known search app>", "query": "<search text>"}
        {"action": "toggle_setting", "setting": "<known setting>", "turn_on": true or false}
        {"action": "unknown"}

        For search_in_app: if the user doesn't name a search app (e.g. just
        "play believer" with no "on spotify"/"on youtube"), default "app"
        to "youtube" - that's what a bare "play X" request almost always means.

        If the message doesn't clearly map to one of these, or names an app,
        page, or setting outside the known lists, reply with
        {"action": "unknown"}.
    """.trimIndent()

    /** Asks the LLM to interpret [rawInput] and calls [onResult] on the main thread. */
    fun interpret(rawInput: String, onResult: (ParsedCommand) -> Unit) {
        OpenRouterClient.complete(SYSTEM_PROMPT, rawInput) { reply ->
            onResult(parseReply(reply))
        }
    }

    private fun parseReply(reply: String?): ParsedCommand {
        if (reply == null) return ParsedCommand.Unknown

        // The model is instructed to reply with only JSON, but small/free
        // models sometimes wrap it in prose or code fences anyway - pull
        // out the first {...} block rather than trusting the whole reply.
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start == -1 || end == -1 || end < start) return ParsedCommand.Unknown

        return try {
            val json = JSONObject(reply.substring(start, end + 1))
            when (json.optString("action")) {
                "open_app" -> ParsedCommand.OpenApp(json.getString("app"))
                "close_app" -> ParsedCommand.CloseApp(json.getString("app"))
                "open_app_page" -> ParsedCommand.OpenAppPage(json.getString("app"), json.getString("page"))
                "search_in_app" -> ParsedCommand.SearchInApp(json.getString("app"), json.getString("query"))
                "toggle_setting" -> toggleSettingFrom(json)
                else -> ParsedCommand.Unknown
            }
        } catch (e: Exception) {
            ParsedCommand.Unknown
        }
    }

    private fun toggleSettingFrom(json: JSONObject): ParsedCommand {
        val setting = when (json.getString("setting")) {
            "flashlight" -> SettingType.FLASHLIGHT
            "wifi" -> SettingType.WIFI
            "bluetooth" -> SettingType.BLUETOOTH
            else -> return ParsedCommand.Unknown
        }
        return ParsedCommand.ToggleSetting(setting, json.getBoolean("turn_on"))
    }
}
