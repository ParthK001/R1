package com.example.r2.voice

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.r2.MainActivity
import com.example.r2.commands.CommandProcessor

/**
 * Keeps R1 listening for its own name even when you haven't opened the
 * app or tapped the Mic button - the "hands-free" piece of the assistant.
 *
 * HOW IT WORKS
 * This is a foreground service. Android requires a permanent, visible
 * notification for any service that keeps running in the background -
 * there's no way to hide it, and that's intentional so you always know
 * something is listening. It repeatedly starts a fresh
 * VoiceInputListener.listenOnce() call: whenever speech comes back, we
 * check whether it starts with a wake word ("R1", "hey R1", ...). If it
 * does, whatever comes after the wake word is run through the normal
 * CommandProcessor pipeline - the exact same path the Mic button and
 * typed commands use - and the result is spoken aloud. Either way, we
 * immediately start listening again; that loop is what makes this
 * "always on".
 *
 * WHY THIS APPROACH (not a dedicated wake-word engine)
 * A dedicated wake-word engine (e.g. Picovoice Porcupine) is the more
 * battery-efficient, purpose-built way to do this - it's what "Hey
 * Google"/"Alexa" actually use - but it needs a third-party SDK, a free
 * account, and a trained model file. This version deliberately trades
 * that efficiency for zero external dependencies or setup: it reuses
 * Android's own SpeechRecognizer, restarted in a loop.
 *
 * WHAT THIS CANNOT DO
 * Wake up while your phone is locked and then act on your behalf.
 * Android blocks every app - including this one - from interacting with
 * anything past the lock screen. If your phone is locked, this service
 * can still hear you, but most commands will fail (AppLauncher can't
 * bring an app to the foreground over a secure keyguard, and
 * R1AccessibilityService gets no window access there at all) until you
 * unlock the phone yourself. That's a deliberate Android security
 * boundary, not something any app can code around.
 *
 * BATTERY / RELIABILITY
 * Continuously restarting Android's speech recognizer is not
 * battery-efficient - it's built for short one-off requests, not
 * always-on listening - and some devices' background-process managers
 * (see the notes you were given about ColorOS/MIUI/etc. battery
 * settings) can interfere with it running outside the app. If that
 * turns out to be a persistent problem even with those settings fixed,
 * a dedicated wake-word engine is the real fix.
 */
class WakeWordService : Service() {

    companion object {
        private const val TAG = "WakeWordService"
        private const val NOTIFICATION_CHANNEL_ID = "r1_wake_word"
        private const val NOTIFICATION_ID = 1

        // How long to wait before starting the next listen session. Some
        // devices' recognizer throws ERROR_RECOGNIZER_BUSY if you start a
        // new session immediately after the previous one ends.
        private const val RELISTEN_DELAY_MS = 400L

        // What you say right before your actual command, e.g. "R1 open spotify".
        private val WAKE_WORDS = listOf("hey r1", "okay r1", "ok r1", "r1")

        // Only reliable for THIS service instance's own lifecycle (guards
        // the listen loop below) - NOT a safe way for outside classes to
        // check "is the service currently running". See isActuallyRunning().
        private var isRunning: Boolean = false

        /**
         * The real answer to "is WakeWordService currently alive", queried
         * from Android itself rather than trusted from an in-memory flag.
         *
         * A plain `isRunning` boolean set in onCreate/onDestroy sounds
         * enough, but isn't: if a background-process manager (ColorOS,
         * MIUI, and similar OEM battery/RAM managers are the usual
         * culprits) kills this service's process abruptly, onDestroy()
         * never runs, and a static flag set true in onCreate stays stuck
         * true forever - even though nothing is actually running anymore.
         * MainActivity hit exactly that: the toggle button kept showing
         * "Stop Always Listening" for a service that had already died, so
         * tapping it tried to stop something that didn't exist instead of
         * starting a fresh one.
         *
         * ActivityManager.getRunningServices() is deprecated for
         * inspecting *other* apps' services (Android blocks that for
         * privacy), but it's still fully supported for checking your own
         * app's services - which is exactly what this does.
         */
        fun isActuallyRunning(context: Context): Boolean {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            @Suppress("DEPRECATION")
            return activityManager.getRunningServices(Int.MAX_VALUE)
                .any { it.service.className == WakeWordService::class.java.name }
        }
    }

    private lateinit var voiceInput: VoiceInputListener
    private lateinit var voiceOutput: VoiceOutputSpeaker
    private lateinit var commandProcessor: CommandProcessor
    private val handler = Handler(Looper.getMainLooper())

    // Guards the loop: set false in onDestroy so a listen result that
    // arrives after the service has already been stopped doesn't restart it.
    private var listening = false

    override fun onCreate() {
        super.onCreate()
        voiceInput = VoiceInputListener(this)
        voiceOutput = VoiceOutputSpeaker(this)
        commandProcessor = CommandProcessor(applicationContext)
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        if (!listening) {
            listening = true
            listenLoop()
        }
        // START_STICKY: if Android kills this service under memory
        // pressure, restart it - "always listening" should mean always,
        // not "until Android feels like reclaiming memory".
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        listening = false
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        voiceOutput.shutdown()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Listens once, handles the result, then schedules the next listen - forever. */
    private fun listenLoop() {
        voiceInput.listenOnce { spokenText ->
            if (!listening) return@listenOnce // service was stopped while we were listening

            if (spokenText != null) {
                handleSpokenText(spokenText)
            }

            handler.postDelayed({ if (listening) listenLoop() }, RELISTEN_DELAY_MS)
        }
    }

    private fun handleSpokenText(spokenText: String) {
        val normalized = spokenText.trim().lowercase()
        val wakeWord = WAKE_WORDS.firstOrNull { normalized.startsWith(it) } ?: return

        val command = normalized.removePrefix(wakeWord).trim()
        if (command.isEmpty()) return // just heard "R1" with nothing after it

        Log.d(TAG, "Wake word matched, running: \"$command\"")

        commandProcessor.process(
            command,
            onThinking = { /* no UI to update from a background service */ },
            onResult = { result -> voiceOutput.speak(result.message) }
        )
    }

    /** Builds the always-visible notification Android requires for foreground services. */
    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "R1 always listening",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("R1 is listening")
            .setContentText("Say \"R1\" followed by a command")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .build()
    }
}
