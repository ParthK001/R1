package com.example.r2

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.r2.commands.CommandProcessor
import com.example.r2.databinding.ActivityMainBinding
import com.example.r2.voice.VoiceInputListener
import com.example.r2.voice.VoiceOutputSpeaker
import com.example.r2.voice.WakeWordService

/**
 * The only screen in R1 (for now).
 *
 * MainActivity is intentionally "thin": it just wires up the views defined
 * in res/layout/activity_main.xml and forwards whatever the user typed (or
 * said) to [CommandProcessor]. It has no idea *how* commands are parsed or
 * executed - that logic lives entirely in the commands/, launcher/, and
 * voice/ packages so it can be tested and extended without touching this file.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    // Does the actual work of turning typed text into an action.
    private lateinit var commandProcessor: CommandProcessor

    private lateinit var voiceInput: VoiceInputListener
    private lateinit var voiceOutput: VoiceOutputSpeaker

    // RECORD_AUDIO is a "dangerous" permission - Android requires asking
    // for it at runtime, not just declaring it in the manifest. This
    // launcher shows the system permission dialog and calls back with the
    // user's answer.
    private val requestMicPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshSetupPanel()
        if (granted) {
            startListening()
        } else {
            appendToLog("Microphone permission denied - can't listen.")
        }
    }

    // Always-listening mode needs both RECORD_AUDIO (to hear you) and, on
    // Android 13+, POST_NOTIFICATIONS (so the required "I'm listening"
    // notification actually shows) - requested together since neither is
    // useful for this feature without the other.
    private val requestWakeWordPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        refreshSetupPanel()
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true
        if (micGranted) {
            startWakeWordService()
        } else {
            appendToLog("Microphone permission denied - can't start always-listening mode.")
        }
    }

    // Used by the setup panel's individual permission buttons, which just
    // want the permission granted and the panel refreshed - unlike the two
    // launchers above, they shouldn't also kick off listening or the
    // wake-word service as a side effect.
    private val requestSetupPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> refreshSetupPanel() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        commandProcessor = CommandProcessor(applicationContext)
        voiceInput = VoiceInputListener(this)
        voiceOutput = VoiceOutputSpeaker(this)

        // Tapping the "Run" button runs whatever is currently typed.
        binding.runButton.setOnClickListener { runCurrentCommand(speakResult = false) }

        // Pressing the keyboard's "Go" action does the same thing, so you
        // don't have to reach for the button.
        binding.commandInput.setOnEditorActionListener { _, _, _ ->
            runCurrentCommand(speakResult = false)
            true
        }

        binding.micButton.setOnClickListener { onMicClicked() }
        binding.wakeWordToggle.setOnClickListener { onWakeWordToggleClicked() }

        binding.micPermissionButton.setOnClickListener {
            requestSetupPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
        binding.notificationPermissionButton.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestSetupPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        binding.batteryExemptionButton.setOnClickListener { ensureBatteryOptimizationExemption() }
        binding.accessibilityButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        refreshSetupPanel()
    }

    override fun onResume() {
        super.onResume()
        // The service may already be running from before this Activity
        // was last recreated (e.g. you rotated the screen, or came back
        // after leaving the app) - keep the button's label truthful. Same
        // for the setup panel: coming back from a permission dialog, the
        // battery exemption screen, or Accessibility settings should
        // immediately hide whatever you just fixed.
        updateWakeWordToggleLabel()
        refreshSetupPanel()
    }

    override fun onDestroy() {
        super.onDestroy()
        voiceOutput.shutdown()
    }

    /** Shows/hides each "fix this" button based on real current state - see SetupStatus. */
    private fun refreshSetupPanel() {
        binding.micPermissionButton.visibility =
            if (SetupStatus.hasMicPermission(this)) View.GONE else View.VISIBLE
        binding.notificationPermissionButton.visibility =
            if (SetupStatus.hasNotificationPermission(this)) View.GONE else View.VISIBLE
        binding.batteryExemptionButton.visibility =
            if (SetupStatus.isBatteryExempted(this)) View.GONE else View.VISIBLE
        binding.accessibilityButton.visibility =
            if (SetupStatus.isAccessibilityEnabled()) View.GONE else View.VISIBLE
    }

    /** Checks for mic permission (asking if needed), then starts listening. */
    private fun onMicClicked() {
        val hasPermission = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (hasPermission) {
            startListening()
        } else {
            requestMicPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    /** Listens for one spoken command, fills the input box with it, and runs it. */
    private fun startListening() {
        appendToLog("Listening...")
        voiceInput.listenOnce { spokenText ->
            if (spokenText.isNullOrBlank()) {
                appendToLog("Didn't catch that.")
            } else {
                binding.commandInput.setText(spokenText)
                runCurrentCommand(speakResult = true)
            }
        }
    }

    /**
     * Starts WakeWordService if it isn't actually running, stops it if it
     * is. Checks [WakeWordService.isActuallyRunning] - a real query of
     * Android's own service state - rather than an in-memory flag, since
     * a background-killed service can leave a stale flag saying "running"
     * forever with nothing actually alive to stop.
     */
    private fun onWakeWordToggleClicked() {
        if (WakeWordService.isActuallyRunning(this)) {
            stopService(Intent(this, WakeWordService::class.java))
            updateWakeWordToggleLabel()
            return
        }

        val permissionsNeeded = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionsNeeded += Manifest.permission.POST_NOTIFICATIONS
        }

        val allGranted = permissionsNeeded.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

        if (allGranted) {
            startWakeWordService()
        } else {
            requestWakeWordPermissions.launch(permissionsNeeded.toTypedArray())
        }
    }

    private fun startWakeWordService() {
        ensureBatteryOptimizationExemption()
        ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java))
        appendToLog("Always listening - say \"R1\" followed by a command, any time.")
        updateWakeWordToggleLabel()
    }

    /**
     * Android's default battery optimization (Doze/App Standby) is the
     * single most common reason a background service stops working the
     * moment you switch to another app - even a properly-declared
     * foreground service can get throttled. This asks for the standard
     * OS-level exemption via a one-time system dialog.
     *
     * This does NOT cover the separate, manufacturer-specific battery
     * managers some phones layer on top of stock Android (Xiaomi/MIUI,
     * Samsung, Oppo/ColorOS, etc.) - there's no public API for those.
     * If always-listening still dies in the background after granting
     * this, look for that phone's own battery/auto-start settings and
     * exempt R1 there too.
     */
    private fun ensureBatteryOptimizationExemption() {
        val powerManager = getSystemService(PowerManager::class.java)
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) return

        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
            )
        } catch (e: Exception) {
            // Some OEM builds block this intent outright - nothing more
            // we can do from code at that point.
        }
    }

    private fun updateWakeWordToggleLabel() {
        binding.wakeWordToggle.text = getString(
            if (WakeWordService.isActuallyRunning(this)) {
                R.string.stop_always_listening
            } else {
                R.string.start_always_listening
            }
        )
    }

    /**
     * Reads the text box, runs it as a command, and prints the result.
     * [speakResult] is true only when the command came from voice input,
     * so typed commands stay silent and spoken ones get a spoken reply.
     */
    private fun runCurrentCommand(speakResult: Boolean) {
        val rawInput = binding.commandInput.text.toString()
        if (rawInput.isBlank()) return

        appendToLog("> $rawInput")
        binding.commandInput.text.clear()

        // onThinking only fires when the command falls back to the LLM
        // (a network call), so most commands skip straight to onResult.
        commandProcessor.process(
            rawInput,
            onThinking = { appendToLog("Thinking...") },
            onResult = { result ->
                appendToLog(result.message)
                if (speakResult) voiceOutput.speak(result.message)
            }
        )
    }

    /** Adds a line to the scrolling output log at the top of the screen. */
    private fun appendToLog(line: String) {
        binding.outputText.append("\n$line")
    }
}
