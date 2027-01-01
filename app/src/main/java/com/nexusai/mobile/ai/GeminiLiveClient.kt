package com.nexusai.mobile.ai

import com.nexusai.mobile.core.LanguageGuard
import com.nexusai.mobile.core.SecurePrefs
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Bidirectional native audio session with Gemini Live (matching desktop `Live.cs`).
 * Sends 16 kHz PCM mono chunks and emits 24 kHz PCM mono reply audio + live transcripts.
 */
class GeminiLiveClient(
    private val prefs: SecurePrefs,
    private val listener: Listener
) {
    interface Listener {
        fun onReady()
        fun onUserTranscript(text: String)
        fun onAssistantTranscript(text: String)
        fun onAudioPcm24k(pcm: ByteArray)
        fun onInterrupted()
        fun onTurnComplete()
        fun onClosed(reason: String)
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    var isConnected: Boolean = false
        private set

    fun connect(): Boolean {
        val key = prefs.getApiKey("gemini")
        if (key.isEmpty()) {
            listener.onClosed("No Gemini API key configured.")
            return false
        }
        close()

        val req = Request.Builder()
            .url(ENDPOINT)
            .header("x-goog-api-key", key)
            .build()

        webSocket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                ws.send(buildSetupFrame().toString())
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleServerFrame(text)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                isConnected = false
                val code = response?.code
                val msg = when (code) {
                    401, 403 -> "Gemini refused the API key."
                    429 -> "Gemini free quota limit reached for now."
                    else -> t.message ?: "Gemini Live connection dropped."
                }
                listener.onClosed(msg)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                isConnected = false
                listener.onClosed(reason.ifBlank { "Gemini Live session closed." })
            }
        })
        return true
    }

    fun sendPcm16k(pcmBytes: ByteArray) {
        val ws = webSocket ?: return
        if (!isConnected) return
        val b64 = Base64.getEncoder().encodeToString(pcmBytes)
        val frame = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "audio",
                JSONObject()
                    .put("data", b64)
                    .put("mimeType", "audio/pcm;rate=16000")
            )
        )
        ws.send(frame.toString())
    }

    fun sendText(text: String) {
        val ws = webSocket ?: return
        if (!isConnected) return
        val frame = JSONObject().put(
            "realtimeInput",
            JSONObject().put("text", text)
        )
        ws.send(frame.toString())
    }

    fun close() {
        isConnected = false
        webSocket?.close(1000, "User closed")
        webSocket = null
    }

    private fun buildSetupFrame(): JSONObject {
        val model = prefs.geminiLiveModel
        val voice = prefs.geminiVoiceName
        val system = LanguageGuard.buildSystemPrompt(prefs.languageMode, prefs.ownerHonorific)
        return JSONObject().put(
            "setup",
            JSONObject()
                .put("model", "models/$model")
                .put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", system))
                    )
                )
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("responseModalities", JSONArray().put("AUDIO"))
                        .put(
                            "speechConfig",
                            JSONObject().put(
                                "voiceConfig",
                                JSONObject().put(
                                    "prebuiltVoiceConfig",
                                    JSONObject().put("voiceName", voice)
                                )
                            )
                        )
                )
                .put(
                    "realtimeInputConfig",
                    JSONObject().put(
                        "automaticActivityDetection",
                        JSONObject()
                            .put("prefixPaddingMs", 160)
                            .put("silenceDurationMs", 800)
                    )
                )
                .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
                .put("inputAudioTranscription", JSONObject())
                .put("outputAudioTranscription", JSONObject())
        )
    }

    private fun handleServerFrame(raw: String) {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (root.has("setupComplete")) {
            isConnected = true
            listener.onReady()
            return
        }
        val content = root.optJSONObject("serverContent") ?: return
        if (content.optBoolean("interrupted", false)) {
            listener.onInterrupted()
        }
        content.optJSONObject("inputTranscription")
            ?.optString("text", "")
            ?.takeIf { it.isNotEmpty() }
            ?.let { listener.onUserTranscript(it) }
        content.optJSONObject("outputTranscription")
            ?.optString("text", "")
            ?.takeIf { it.isNotEmpty() }
            ?.let { listener.onAssistantTranscript(it) }

        val parts = content.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val data = parts.getJSONObject(i)
                    .optJSONObject("inlineData")
                    ?.optString("data", "")
                    .orEmpty()
                if (data.isNotEmpty()) {
                    val bytes = runCatching { Base64.getDecoder().decode(data) }.getOrNull()
                    if (bytes != null) listener.onAudioPcm24k(bytes)
                }
            }
        }
        if (content.optBoolean("turnComplete", false)) {
            listener.onTurnComplete()
        }
    }

    companion object {
        private const val ENDPOINT =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    }
}
