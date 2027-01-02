package com.nexusai.mobile.ai

import com.nexusai.mobile.core.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Synthesizes Nexus AI's signature **Charon** voice directly via the Gemini TTS REST API.
 * Pairs with any fast chat provider (e.g., Groq Llama 3.3 70B for thinking + Gemini Charon for voice).
 * Automatically discovers live `*tts*` models from `/v1beta/models` if the configured model returns HTTP 404.
 */
class GeminiTtsClient(private val prefs: SecurePrefs) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    /**
     * Splits a reply into short speakable chunks so the first sentence starts playing in ~1 s
     * while subsequent chunks synthesize in parallel (no waiting for the whole answer).
     */
    fun splitForFastTts(raw: String, maxChars: Int = 650): List<String> {
        val clean = raw
            .replace(Regex("[#*_`>]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(maxChars)
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= 150) return listOf(clean)

        val sentences = clean.split(Regex("(?<=[.!?।])\\s+")).filter { it.isNotBlank() }
        if (sentences.size <= 1) return listOf(clean)

        val chunks = mutableListOf<String>()
        // First chunk is kept short (just sentence 1, capped softly) for fastest time-to-first-audio
        val first = sentences[0]
        chunks.add(first)
        var current = StringBuilder()
        for (i in 1 until sentences.size) {
            val s = sentences[i]
            if (current.isNotEmpty() && current.length + s.length + 1 > 260) {
                chunks.add(current.toString().trim())
                current = StringBuilder()
                if (chunks.size >= 3) break
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(s)
        }
        if (current.isNotEmpty() && chunks.size < 4) chunks.add(current.toString().trim())
        return chunks
    }

    suspend fun synthesizeCharon(text: String): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = prefs.getApiKey("gemini")
            require(apiKey.isNotEmpty()) {
                "Add your Gemini API key in Settings → Google Gemini to enable the Charon voice."
            }

            val cleanText = text
                .replace(Regex("[#*_`>]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(1200)
            require(cleanText.isNotEmpty()) { "Nothing to speak." }

            val voiceName = prefs.geminiVoiceName.ifBlank { "Charon" }
            var activeModel = prefs.geminiTtsModel

            val first = callTts(activeModel, apiKey, voiceName, cleanText)
            if (first.code == 404) {
                val discovered = discoverTtsModel(apiKey)
                val candidates = buildList {
                    if (discovered != null && discovered != activeModel) add(discovered)
                    listOf("gemini-2.5-flash-preview-tts", "gemini-2.5-pro-preview-tts")
                        .filter { it != activeModel && it !in this }
                        .forEach(::add)
                }
                for (candidate in candidates) {
                    val retry = callTts(candidate, apiKey, voiceName, cleanText)
                    if (retry.pcm != null) {
                        activeModel = candidate
                        prefs.geminiTtsModel = candidate
                        return@runCatching retry.pcm
                    }
                    if (retry.code != 404) {
                        error(retry.error ?: "Gemini TTS returned HTTP ${retry.code}.")
                    }
                }
            }

            first.pcm ?: error(first.error ?: "Gemini TTS returned HTTP ${first.code}.")
        }
    }

    private data class TtsResp(val code: Int, val pcm: ByteArray?, val error: String?)

    private fun callTts(model: String, apiKey: String, voiceName: String, text: String): TtsResp {
        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            // Dedicated Gemini TTS models expect the exact plain text transcript only (no meta-instructions)
                            JSONObject().put("text", text)
                        )
                    )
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
                                JSONObject().put("voiceName", voiceName)
                            )
                        )
                    )
            )
            .toString()

        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(payload.toRequestBody(jsonType))
            .build()

        return http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching {
                    JSONObject(raw).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty().take(160)
                return@use TtsResp(resp.code, null, msg.ifBlank { "Gemini TTS HTTP ${resp.code}" })
            }
            val dataB64 = runCatching {
                val candidates = JSONObject(raw).optJSONArray("candidates")
                val parts = candidates?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                var found = ""
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val b64 = parts.optJSONObject(i)
                            ?.optJSONObject("inlineData")
                            ?.optString("data", "")
                            .orEmpty()
                        if (b64.isNotEmpty()) {
                            found = b64
                            break
                        }
                    }
                }
                found
            }.getOrDefault("")
            if (dataB64.isEmpty()) {
                return@use TtsResp(resp.code, null, "Gemini TTS returned no audio data.")
            }
            TtsResp(resp.code, Base64.getDecoder().decode(dataB64), null)
        }
    }

    private fun discoverTtsModel(apiKey: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models")
                .header("x-goog-api-key", apiKey)
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("models") ?: return@use null
                val names = (0 until arr.length())
                    .mapNotNull { arr.optJSONObject(it)?.optString("name")?.removePrefix("models/") }
                    .filter { it.contains("tts", ignoreCase = true) }
                names.firstOrNull { it.contains("flash", ignoreCase = true) && !it.contains("lite", ignoreCase = true) }
                    ?: names.firstOrNull { it.contains("flash", ignoreCase = true) }
                    ?: names.firstOrNull()
            }
        }.getOrNull()
    }
}
