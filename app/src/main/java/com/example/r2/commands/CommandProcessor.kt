package com.example.r2.commands

import android.content.Context
import android.util.Log
import com.example.r2.commands.close.CloseAppCommand
import com.example.r2.commands.launch.LaunchAppCommand
import com.example.r2.commands.llm.SmartCommandInterpreter
import com.example.r2.commands.page.OpenAppPageCommand
import com.example.r2.commands.search.SearchInAppCommand
import com.example.r2.commands.settings.ToggleSettingCommand

/**
 * The glue between [CommandParser] (text -> intent) and the individual
 * [Command] classes (intent -> action).
 *
 * MainActivity only ever talks to this class. It doesn't know or care how
 * parsing works, which Command classes exist, or how they're implemented -
 * that keeps MainActivity thin and lets this app grow new capabilities by
 * adding a branch here and a new Command class, nothing else.
 *
 * Results arrive via callback rather than a return value: when
 * CommandParser can't make sense of the input, this falls back to
 * [SmartCommandInterpreter], which makes a network call and therefore
 * can't answer synchronously (or on the calling thread - Android forbids
 * network I/O on the main thread). Every "normal" command still calls
 * [onResult] immediately - MainActivity doesn't need to know or care
 * which path a given command took.
 */
class CommandProcessor(private val context: Context) {

    companion object {
        private const val TAG = "CommandProcessor"
    }

    /**
     * @param onThinking called (on the main thread) only when this command is
     *   about to fall back to the LLM, so the caller can show a "thinking"
     *   indicator before the network call resolves.
     * @param onResult called (on the main thread) exactly once with the final result.
     */
    fun process(
        rawInput: String,
        onThinking: () -> Unit = {},
        onResult: (CommandResult) -> Unit
    ) {
        val parsed = CommandParser.parse(rawInput)
        Log.d(TAG, "\"$rawInput\" -> $parsed")

        if (parsed == ParsedCommand.Unknown) {
            onThinking()
            SmartCommandInterpreter.interpret(rawInput) { llmParsed ->
                Log.d(TAG, "LLM fallback for \"$rawInput\" -> $llmParsed")
                onResult(execute(llmParsed, rawInput))
            }
        } else {
            onResult(execute(parsed, rawInput))
        }
    }

    private fun execute(parsed: ParsedCommand, rawInput: String): CommandResult {
        return when (parsed) {
            is ParsedCommand.OpenApp ->
                LaunchAppCommand(parsed.appQuery).execute(context)

            is ParsedCommand.CloseApp ->
                CloseAppCommand(parsed.appQuery).execute(context)

            is ParsedCommand.OpenAppPage ->
                OpenAppPageCommand(parsed.appQuery, parsed.page).execute(context)

            is ParsedCommand.SearchInApp ->
                SearchInAppCommand(parsed.appName, parsed.query).execute(context)

            is ParsedCommand.ToggleSetting ->
                ToggleSettingCommand(parsed.setting, parsed.turnOn).execute(context)

            ParsedCommand.Unknown ->
                CommandResult(
                    success = false,
                    message = "Sorry, I still didn't understand \"$rawInput\", even after asking the smart parser."
                )
        }
    }
}
