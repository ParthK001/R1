package com.example.r2.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import java.util.Locale

/**
 * Wraps Android's built-in SpeechRecognizer to turn one spoken utterance
 * into text. This is on-device (or at least OS-provided - some devices'
 * recognizer implementations do send audio to a server, same as typing
 * into the keyboard's voice-input button), free, and needs no API key of
 * R1's own - just the RECORD_AUDIO permission, requested at runtime by
 * MainActivity the first time you tap the mic button.
 *
 * A new SpeechRecognizer is created for every [listenOnce] call and
 * destroyed as soon as it reports a result or error - simpler and safer
 * than trying to reuse one across calls. Must be called from the main
 * thread (an Android requirement for SpeechRecognizer, not an R1 one).
 */
class VoiceInputListener(private val context: Context) {

    companion object {
        private const val TAG = "VoiceInputListener"
    }

    /**
     * Starts listening for a single spoken command. [onResult] is called
     * exactly once with the recognized text, or null if nothing could be
     * recognized (silence, no microphone permission, no recognizer
     * available on this device, etc). Every null outcome is logged with
     * *why* (see [describeError]) - if listening silently fails on a
     * device, "adb logcat -s VoiceInputListener" shows the real reason
     * instead of guessing.
     */
    fun listenOnce(onResult: (String?) -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Log.w(TAG, "No speech recognizer available on this device")
            onResult(null)
            return
        }

        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        }

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (text == null) {
                    Log.w(TAG, "Recognizer returned results with no usable text")
                } else {
                    Log.d(TAG, "Heard: \"$text\"")
                }
                onResult(text)
                safeDestroy(recognizer)
            }

            override fun onError(error: Int) {
                Log.w(TAG, "Recognizer error: ${describeError(error)}")
                onResult(null)
                safeDestroy(recognizer)
            }

            // Rest of RecognitionListener's callbacks - not needed here.
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        recognizer.startListening(intent)
    }

    /**
     * SpeechRecognizer.destroy() can itself throw IllegalArgumentException
     * ("Service not registered") when the recognizer's underlying service
     * connection never fully bound - which can happen on a fast
     * error/restart cycle (exactly what WakeWordService's listen loop
     * does). Left unguarded, that exception is uncaught and crashes the
     * whole app - which was silently happening on every failed listen
     * attempt until this was added. destroy() is best-effort cleanup;
     * a failure here just means the OS reclaims the resource anyway.
     */
    private fun safeDestroy(recognizer: SpeechRecognizer) {
        try {
            recognizer.destroy()
        } catch (e: Exception) {
            Log.w(TAG, "Ignoring error while destroying recognizer", e)
        }
    }

    /** Turns SpeechRecognizer's numeric error codes into something readable in logs. */
    private fun describeError(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ERROR_NETWORK_TIMEOUT"
        SpeechRecognizer.ERROR_NETWORK -> "ERROR_NETWORK (recognizer needs internet on this device)"
        SpeechRecognizer.ERROR_AUDIO -> "ERROR_AUDIO"
        SpeechRecognizer.ERROR_SERVER -> "ERROR_SERVER"
        SpeechRecognizer.ERROR_CLIENT -> "ERROR_CLIENT"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "ERROR_SPEECH_TIMEOUT (no speech detected in time)"
        SpeechRecognizer.ERROR_NO_MATCH -> "ERROR_NO_MATCH (heard something, couldn't match it to words)"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ERROR_RECOGNIZER_BUSY"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "ERROR_INSUFFICIENT_PERMISSIONS"
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "ERROR_TOO_MANY_REQUESTS"
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "ERROR_SERVER_DISCONNECTED"
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "ERROR_LANGUAGE_NOT_SUPPORTED"
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "ERROR_LANGUAGE_UNAVAILABLE"
        else -> "unknown error code $error"
    }
}
