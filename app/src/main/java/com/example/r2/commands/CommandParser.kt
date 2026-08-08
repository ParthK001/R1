package com.example.r2.commands

/**
 * Turns free-typed text into a [ParsedCommand].
 *
 * This is plain text processing - no Android APIs, no side effects - on
 * purpose, so it's easy to reason about and unit test in isolation from
 * the rest of the app.
 *
 * Four patterns are recognized, tried in this order:
 *
 *   0. "turn on/off <setting>"             -> ToggleSetting
 *      e.g. "turn on flashlight", "turn the wifi off"
 *
 *   1. "play/search <query> [on <app>]"    -> SearchInApp
 *      e.g. "play shape of you on youtube", "play shape of you" (defaults
 *      to YouTube), "open spotify and play some jazz" (app named before
 *      the verb still resolves correctly)
 *
 *   2. "open/launch <app> <page>"          -> OpenAppPage
 *      e.g. "open facebook reels"
 *
 *   3. "open/close <app>"                  -> OpenApp / CloseApp
 *      e.g. "please open the spotify app"
 *
 * Patterns 0 and 1 are checked against the raw, un-filtered words on
 * purpose. For pattern 0, "on"/"off" are exactly the signal we're looking
 * for, and tokenize() below throws "on" away as filler. For pattern 1,
 * everything between the verb and "on" becomes the search query verbatim,
 * because filler-word stripping would mangle real song/video titles that
 * happen to contain common words (e.g. "Shape of You", "All of Me").
 * Patterns 2 and 3 strip filler words first, since there the surrounding
 * words really are just noise around an app name.
 */
object CommandParser {

    // Words that don't tell us anything about intent or app name - dropped
    // when matching patterns 2 and 3 (NOT used for search queries - see above).
    private val FILLER_WORDS = setOf(
        "please", "can", "you", "could", "would", "the", "a", "an", "app",
        "application", "for", "me", "up", "now", "on", "my", "phone", "and", "page"
    )

    private val OPEN_VERBS = setOf("open", "launch", "start", "run")

    // Executing CloseApp is still a scaffold, but recognizing the intent
    // here costs nothing - see commands/close/CloseAppCommand.kt.
    private val CLOSE_VERBS = setOf("close", "quit", "exit", "kill", "stop")

    private val PLAY_VERBS = setOf("play", "search")

    // Apps we know how to build a real "search inside this app" deep link
    // for. See commands/search/SearchInAppCommand.kt.
    private val SEARCHABLE_APPS = setOf("youtube", "spotify")

    // "play <song>" with no app named anywhere defaults here - the most
    // common meaning of a bare "play me a song" request.
    private const val DEFAULT_SEARCH_APP = "youtube"

    // Known "jump to this tab/section" keywords. Whether we actually know
    // *how* to reach one for a given app lives in
    // com.example.r2.accessibility.PageTargets - this set only decides
    // whether the parser treats the last word as a page rather than part
    // of the app name.
    private val PAGE_KEYWORDS = setOf("reels", "explore", "shorts", "status", "stories")

    // Words meaning "turn it on" / "turn it off", for pattern 0 below.
    private val ON_WORDS = setOf("on", "enable")
    private val OFF_WORDS = setOf("off", "disable")

    // Settings we can act on, keyed by the word(s) that name them in a sentence.
    private val TOGGLE_TARGETS = mapOf(
        "flashlight" to SettingType.FLASHLIGHT,
        "torch" to SettingType.FLASHLIGHT,
        "wifi" to SettingType.WIFI,
        "bluetooth" to SettingType.BLUETOOTH
    )

    fun parse(rawInput: String): ParsedCommand {
        // Pattern 0: "turn on/off <setting>" - also checked against the raw
        // string first, since "on"/"off" are stripped as filler words by
        // tokenize() below (they're noise everywhere else, but the whole
        // point here).
        parseToggleSetting(rawInput)?.let { return it }

        // Pattern 1 is checked next and also against the raw string, before
        // any filler-word stripping touches the query text.
        parseSearchInApp(rawInput)?.let { return it }

        val words = tokenize(rawInput)
        if (words.isEmpty()) return ParsedCommand.Unknown

        val verbIndex = words.indexOfFirst { it in OPEN_VERBS || it in CLOSE_VERBS }
        if (verbIndex == -1) return ParsedCommand.Unknown

        val verb = words[verbIndex]
        val remainder = words.take(verbIndex) + words.drop(verbIndex + 1)
        if (remainder.isEmpty()) return ParsedCommand.Unknown

        if (verb in CLOSE_VERBS) {
            return ParsedCommand.CloseApp(remainder.joinToString(" "))
        }

        // Pattern 2: "open <app> <page>" - only when there's more than one
        // word left and the last one is a recognized page keyword, so
        // "open spotify" (one word) still falls through to plain OpenApp.
        val lastWord = remainder.last()
        if (remainder.size >= 2 && lastWord in PAGE_KEYWORDS) {
            val appQuery = remainder.dropLast(1).joinToString(" ")
            return ParsedCommand.OpenAppPage(appQuery, lastWord)
        }

        return ParsedCommand.OpenApp(remainder.joinToString(" "))
    }

    /** Shared tokenizer for patterns 2 and 3: lowercase, strip punctuation, drop filler words. */
    private fun tokenize(rawInput: String): List<String> {
        return rawInput
            .trim()
            .lowercase()
            .split(Regex("\\s+"))
            .map { it.replace(Regex("[^a-z0-9]"), "") }
            .filter { it.isNotEmpty() && it !in FILLER_WORDS }
    }

    /**
     * Looks for "<play-verb> <query...>" in the raw (lowercased but
     * otherwise untouched) input, with the target app resolved three ways,
     * checked in order:
     *   1. An explicit "on <app>" clause after the verb, e.g.
     *      "play shape of you on youtube".
     *   2. A known app named anywhere *before* the verb, e.g.
     *      "open spotify and play some jazz" - so a Spotify request
     *      doesn't silently default to YouTube.
     *   3. [DEFAULT_SEARCH_APP], when no app is mentioned at all, e.g.
     *      "play shape of you".
     * Returns null if there's no play-verb, or the resulting query is empty.
     */
    private fun parseSearchInApp(rawInput: String): ParsedCommand.SearchInApp? {
        val words = rawInput.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return null

        val verbIndex = words.indexOfFirst { it in PLAY_VERBS }
        if (verbIndex == -1) return null

        // Last "on" so a query that happens to contain the word "on" earlier
        // (e.g. "carry on") still resolves correctly against the app name
        // at the very end of the sentence.
        val onIndex = words.indexOfLast { it == "on" }
        val explicitAppWords = if (onIndex != -1 && onIndex > verbIndex) {
            words.drop(onIndex + 1).map { it.replace(Regex("[^a-z0-9]"), "") }.filter { it.isNotEmpty() }
        } else {
            emptyList()
        }

        val appName: String
        val queryWords: List<String>

        when {
            explicitAppWords.size == 1 && explicitAppWords[0] in SEARCHABLE_APPS -> {
                appName = explicitAppWords[0]
                queryWords = words.subList(verbIndex + 1, onIndex)
            }
            explicitAppWords.isNotEmpty() -> {
                // Something followed "on", but it wasn't a searchable app
                // (e.g. "turn the tv on") - this isn't our pattern at all.
                return null
            }
            else -> {
                appName = words.take(verbIndex)
                    .map { it.replace(Regex("[^a-z0-9]"), "") }
                    .firstOrNull { it in SEARCHABLE_APPS }
                    ?: DEFAULT_SEARCH_APP
                queryWords = words.drop(verbIndex + 1)
            }
        }

        val query = queryWords.joinToString(" ").trim()
        if (query.isEmpty()) return null

        return ParsedCommand.SearchInApp(appName = appName, query = query)
    }

    /**
     * Looks for a known setting name (e.g. "flashlight") and an on/off word
     * (e.g. "on") anywhere in the sentence - order-independent, so "turn on
     * the flashlight" and "turn the flashlight on" both match. Returns null
     * if either piece is missing, or if both "on" and "off" show up (too
     * ambiguous to guess).
     */
    private fun parseToggleSetting(rawInput: String): ParsedCommand.ToggleSetting? {
        val words = rawInput.trim().lowercase().split(Regex("\\s+"))
            .map { it.replace(Regex("[^a-z0-9]"), "") }
            .filter { it.isNotEmpty() }

        val setting = words.firstNotNullOfOrNull { TOGGLE_TARGETS[it] } ?: return null

        val hasOn = words.any { it in ON_WORDS }
        val hasOff = words.any { it in OFF_WORDS }
        if (hasOn == hasOff) return null // neither present, or both present - ambiguous either way

        return ParsedCommand.ToggleSetting(setting, turnOn = hasOn)
    }
}
