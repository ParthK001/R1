package com.example.r2.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Wraps Android's built-in TextToSpeech engine so R1 can speak its
 * responses aloud, not just print them to the log. On-device, free, no
 * API key.
 *
 * Owned by MainActivity for the life of the Activity - call [shutdown]
 * from onDestroy so the engine doesn't leak.
 */
class VoiceOutputSpeaker(context: Context) {

    private var ready = false
    private lateinit var tts: TextToSpeech

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) tts.language = Locale.getDefault()
        }
    }

    /** Speaks [text] aloud, interrupting anything R1 is currently saying. */
    fun speak(text: String) {
        if (!ready) return
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }

    /** Releases the TTS engine. Call from onDestroy to avoid leaking it. */
    fun shutdown() {
        if (ready) tts.stop()
        tts.shutdown()
    }
}
