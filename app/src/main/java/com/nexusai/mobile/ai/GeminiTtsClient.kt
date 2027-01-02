package com.nexusai.mobile.ai

import com.nexusai.mobile.core.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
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

    @Volatile private var activeStreamCall: Call? = null
    @Volatile private var modelCheckedThisSession = false

    fun cancelActiveStream() {
        activeStreamCall?.cancel()
        activeStreamCall = null
    }

    /**
     * Streams Charon 24 kHz 16-bit PCM mono directly via Gemini `:streamGenerateContent?alt=sse`.
     * Automatically checks once per session for a newer/faster non-preview Flash TTS model on the user's key.
     */
    suspend fun streamCharon(
        text: String,
        onFirstChunk: (model: String) -> Unit,
        onPcmChunk: (ByteArray) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = prefs.getApiKey("gemini")
            require(apiKey.isNotEmpty()) {
                "Add your Gemini API key in Settings → Google Gemini to enable the Charon voice."
            }
            val cleanText = text
                .replace(Regex("[#*_`>]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(750)
            require(cleanText.isNotEmpty()) { "Nothing to speak." }

            val voiceName = prefs.geminiVoiceName.ifBlank { "Charon" }
            var activeModel = prefs.geminiTtsModel
            if (!modelCheckedThisSession && (activeModel.contains("preview", true) || activeModel.contains("exp", true))) {
                modelCheckedThisSession = true
                val faster = discoverTtsModel(apiKey)
                if (faster != null && faster != activeModel) {
                    activeModel = faster
                    prefs.geminiTtsModel = faster
                }
            }

            val first = streamTts(activeModel, apiKey, voiceName, cleanText, onFirstChunk, onPcmChunk)
            if (first.code == 404) {
                val discovered = discoverTtsModel(apiKey)
                val candidates = buildList {
                    if (discovered != null && discovered != activeModel) add(discovered)
                    listOf("gemini-2.5-flash-preview-tts", "gemini-2.5-pro-preview-tts")
                        .filter { it != activeModel && it !in this }
                        .forEach(::add)
                }
                for (candidate in candidates) {
                    val retry = streamTts(candidate, apiKey, voiceName, cleanText, onFirstChunk, onPcmChunk)
                    if (retry.totalBytes > 0) {
                        prefs.geminiTtsModel = candidate
                        return@runCatching retry.totalBytes
                    }
                    if (retry.code != 404) {
                        error(retry.error ?: "Gemini TTS stream returned HTTP ${retry.code}.")
                    }
                }
            }
            if (first.totalBytes > 0) return@runCatching first.totalBytes
            error(first.error ?: "Gemini TTS stream returned no audio.")
        }
    }

    private data class StreamResp(val code: Int, val totalBytes: Int, val error: String?)

    private fun streamTts(
        model: String,
        apiKey: String,
        voiceName: String,
        text: String,
        onFirstChunk: (model: String) -> Unit,
        onPcmChunk: (ByteArray) -> Unit
    ): StreamResp {
        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", text))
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
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse")
            .header("x-goog-api-key", apiKey)
            .post(payload.toRequestBody(jsonType))
            .build()

        val call = http.newCall(req)
        activeStreamCall = call
        var totalBytes = 0
        var notifiedFirst = false
        var carryByte: Byte? = null

        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    val msg = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("message")
                    }.getOrNull().orEmpty().take(160)
                    return@use StreamResp(resp.code, 0, msg.ifBlank { "Gemini TTS HTTP ${resp.code}" })
                }
                val source = resp.body?.source()
                    ?: return@use StreamResp(resp.code, 0, "Empty TTS stream body.")
                while (!source.exhausted()) {
                    if (call.isCanceled()) break
                    val line = source.readUtf8Line()?.trim() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue
                    val parts = runCatching {
                        JSONObject(data).optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                    }.getOrNull() ?: continue
                    for (i in 0 until parts.length()) {
                        val b64 = parts.optJSONObject(i)
                            ?.optJSONObject("inlineData")
                            ?.optString("data", "")
                            .orEmpty()
                        if (b64.isEmpty()) continue
                        var bytes = Base64.getDecoder().decode(b64)
                        val prev = carryByte
                        if (prev != null) {
                            val merged = ByteArray(bytes.size + 1)
                            merged[0] = prev
                            System.arraycopy(bytes, 0, merged, 1, bytes.size)
                            bytes = merged
                            carryByte = null
                        }
                        if (bytes.size % 2 == 1) {
                            carryByte = bytes[bytes.lastIndex]
                            bytes = bytes.copyOf(bytes.size - 1)
                        }
                        if (bytes.isEmpty()) continue
                        if (!notifiedFirst) {
                            notifiedFirst = true
                            onFirstChunk(model)
                        }
                        totalBytes += bytes.size
                        onPcmChunk(bytes)
                    }
                }
                StreamResp(resp.code, totalBytes, if (totalBytes > 0) null else "No streamed audio received.")
            }
        } finally {
            if (activeStreamCall === call) activeStreamCall = null
        }
    }

    /**
     * Fallback chunk splitter (merges short openers like "Hey!" into sentence 1).
     */
    fun splitForFastTts(raw: String, maxChars: Int = 650): List<String> {
        val clean = raw
            .replace(Regex("[#*_`>]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(maxChars)
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= 220) return listOf(clean)

        val sentences = clean.split(Regex("(?<=[.!?।])\\s+")).filter { it.isNotBlank() }
        if (sentences.size <= 1) return listOf(clean)

        val chunks = mutableListOf<String>()
        var current = ""
        for (s in sentences) {
            if (current.isEmpty()) {
                current = s
            } else if ((chunks.isEmpty() && current.length < 28) || (current.length + s.length + 1 <= 260)) {
                current = "$current $s"
            } else {
                chunks.add(current.trim())
                current = s
                if (chunks.size >= 3) break
            }
        }
        if (current.isNotEmpty() && chunks.size < 4) chunks.add(current.trim())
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
                names.maxByOrNull { name ->
                    val ver = Regex("gemini-(\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
                        .find(name)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
                    val isFlash = if (name.contains("flash", true)) 1.0 else 0.0
                    val isStable = if (!name.contains("preview", true) && !name.contains("exp", true)) 1.0 else 0.0
                    val notLite = if (!name.contains("lite", true)) 1.0 else 0.0
                    ver * 100.0 + isFlash * 20.0 + isStable * 10.0 + notLite
                }
            }
        }.getOrNull()
    }
}
