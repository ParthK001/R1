package com.example.r2.commands

/**
 * The outcome of running a [Command].
 *
 * @param success whether the action actually happened.
 * @param message a short, human-readable line describing what happened -
 *                this is what gets shown in MainActivity's output log.
 */
data class CommandResult(
    val success: Boolean,
    val message: String
)
