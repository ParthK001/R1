package com.example.r2.commands

import android.content.Context

/**
 * Something R1 knows how to do: launch an app, (eventually) close one,
 * send a message, flip a setting, etc.
 *
 * This is the whole point of the commands/ package: every capability is
 * its own class implementing this one small interface. To teach R1 a new
 * trick you write a new Command class and register it in
 * [CommandProcessor] - nothing else in the app has to change.
 */
interface Command {

    /** Actually performs the action and reports what happened. */
    fun execute(context: Context): CommandResult
}
