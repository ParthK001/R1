package com.example.r2.llm

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.r2.BuildConfig
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Thin wrapper around OpenRouter's chat completions endpoint
 * (https://openrouter.ai) - an OpenAI-compatible API that can route to
 * many different models, including free ones. R1 uses it as the "ask an
 * LLM" fallback when CommandParser's fixed rules can't make sense of what
 * you typed - see commands/llm/SmartCommandInterpreter.kt.
 *
 * The API key comes from local.properties (OPENROUTER_API_KEY=...), baked
 * into the app at build time as a BuildConfig field - see
 * app/build.gradle.kts. local.properties is gitignored, so the key never
 * gets committed to version control.
 */
object OpenRouterClient {

    private const val TAG = "OpenRouterClient"
    private const val ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"

    // Free-tier model. Swap this to try a different one from
    // https://openrouter.ai/models.
    private const val MODEL = "nvidia/nemotron-3-nano-30b-a3b:free"

    private val client = OkHttpClient()
    private val jsonMediaType = "application/json".toMediaType()

    /**
     * Sends [systemPrompt] + [userMessage] to the model and calls
     * [onResult] with the assistant's raw text reply, or null on any
     * failure (no API key configured, network error, or an unexpected
     * response shape). Runs the network call on OkHttp's own background
     * thread - never the caller's - and always delivers [onResult] on the
     * main thread, so callers can safely touch UI from it.
     */
    fun complete(systemPrompt: String, userMessage: String, onResult: (String?) -> Unit) {
        if (BuildConfig.OPENROUTER_API_KEY.isBlank()) {
            Log.w(TAG, "No OpenRouter API key configured (set OPENROUTER_API_KEY in local.properties)")
            postToMain { onResult(null) }
            return
        }

        val requestBody = JSONObject().apply {
            put("model", MODEL)
            put(
                "messages",
                JSONArray().apply {
                    put(JSONObject().apply { put("role", "system"); put("content", systemPrompt) })
                    put(JSONObject().apply { put("role", "user"); put("content", userMessage) })
                }
            )
            put("temperature", 0)
        }

        val request = Request.Builder()
            .url(ENDPOINT)
            .addHeader("Authorization", "Bearer ${BuildConfig.OPENROUTER_API_KEY}")
            .addHeader("Content-Type", "application/json")
            .addHeader("X-Title", "R1")
            .post(requestBody.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.w(TAG, "OpenRouter request failed", e)
                postToMain { onResult(null) }
            }

            override fun onResponse(call: Call, response: Response) {
                val text = response.use { extractReplyText(it) }
                postToMain { onResult(text) }
            }
        })
    }

    private fun extractReplyText(response: Response): String? {
        return try {
            val raw = response.body?.string() ?: return null
            JSONObject(raw)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't parse OpenRouter response", e)
            null
        }
    }

    private fun postToMain(block: () -> Unit) {
        Handler(Looper.getMainLooper()).post(block)
    }
}
