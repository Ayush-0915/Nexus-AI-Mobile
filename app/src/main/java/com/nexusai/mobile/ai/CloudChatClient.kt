package com.nexusai.mobile.ai

import com.nexusai.mobile.core.AiProvider
import com.nexusai.mobile.core.ChatMessage
import com.nexusai.mobile.core.LanguageGuard
import com.nexusai.mobile.core.MessageRole
import com.nexusai.mobile.core.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Multi-provider cloud chat client (Bring Your Own Key):
 * Gemini, Groq, OpenRouter, OpenAI, Anthropic (Claude), or any Custom HTTPS OpenAI-compatible endpoint.
 */
class CloudChatClient(private val prefs: SecurePrefs) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun complete(
        history: List<ChatMessage>,
        userPrompt: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            // HARD RULE: Gemini API key is strictly reserved for Charon TTS voice synthesis ONLY — never for chat/text tasks.
            val rawProviderId = prefs.activeProviderId
            val resolvedId = if (rawProviderId == "gemini") "groq" else rawProviderId
            val provider = AiProvider.byId(resolvedId)
            require(provider.id != "gemini") {
                "Policy lock: Gemini API key is reserved exclusively for Charon TTS voice. Use Groq for responses."
            }
            val key = prefs.getApiKey(provider.id)
            val base = if (provider.id == "custom") prefs.customBaseUrl.trimEnd('/') else provider.baseUrl
            val model = prefs.getModel(provider.id)

            require(base.startsWith("https://")) {
                "Provider endpoint must start with https:// (open Settings → AI)."
            }
            require(provider.id == "custom" || key.isNotEmpty()) {
                "No API key saved for ${provider.name}. Open Settings → AI to add one."
            }
            require(model.isNotEmpty()) {
                "No model configured for ${provider.name}."
            }

            val systemPrompt = LanguageGuard.buildSystemPrompt(prefs.languageMode, prefs.ownerHonorific)
            if (provider.id == "anthropic") {
                callAnthropic(base, key, model, systemPrompt, history, userPrompt)
            } else {
                callOpenAiCompatible(provider, base, key, model, systemPrompt, history, userPrompt)
            }
        }
    }

    private fun callOpenAiCompatible(
        provider: AiProvider,
        base: String,
        key: String,
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        userPrompt: String
    ): String {
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            history.takeLast(12).forEach { msg ->
                if (msg.role == MessageRole.USER || msg.role == MessageRole.ASSISTANT) {
                    put(JSONObject().put("role", msg.role.id).put("content", msg.text))
                }
            }
            put(JSONObject().put("role", "user").put("content", userPrompt))
        }
        val isGroqReasoning = provider.id == "groq" &&
            Regex("gpt-oss|qwen|deepseek|r1", RegexOption.IGNORE_CASE).containsMatchIn(model)
        val bodyObj = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("max_tokens", if (isGroqReasoning) 1536 else 1024)
            .apply {
                if (isGroqReasoning) put("reasoning_effort", "medium")
            }
        val body = bodyObj.toString()

        var activeModel = model
        var req = Request.Builder()
            .url("$base/chat/completions")
            .apply {
                if (key.isNotEmpty()) header("Authorization", "Bearer $key")
            }
            .post(body.toRequestBody(jsonType))
            .build()

        http.newCall(req).execute().use { resp ->
            var raw = resp.body?.string().orEmpty()
            var code = resp.code
            if (code == 400 && isGroqReasoning) {
                val noEffortBody = JSONObject(body).apply { remove("reasoning_effort") }.toString()
                req = Request.Builder()
                    .url("$base/chat/completions")
                    .apply { if (key.isNotEmpty()) header("Authorization", "Bearer $key") }
                    .post(noEffortBody.toRequestBody(jsonType))
                    .build()
                http.newCall(req).execute().use { r2 ->
                    raw = r2.body?.string().orEmpty()
                    code = r2.code
                }
            }
            if (code == 404) {
                val live = discoverLiveModel(provider.id, base, key)
                if (live != null && live != activeModel) {
                    activeModel = live
                    prefs.setModel(provider.id, live)
                    val retryBody = JSONObject(body).apply {
                        put("model", live)
                        remove("reasoning_effort")
                    }.toString()
                    val retryReq = Request.Builder()
                        .url("$base/chat/completions")
                        .apply {
                            if (key.isNotEmpty()) header("Authorization", "Bearer $key")
                        }
                        .post(retryBody.toRequestBody(jsonType))
                        .build()
                    http.newCall(retryReq).execute().use { retryResp ->
                        val retryRaw = retryResp.body?.string().orEmpty()
                        if (!retryResp.isSuccessful) {
                            error(explainError(provider.name, retryResp.code, retryRaw))
                        }
                        return extractChoiceText(provider.name, retryRaw)
                    }
                }
            }
            if (code !in 200..299) {
                error(explainError(provider.name, code, raw))
            }
            return extractChoiceText(provider.name, raw)
        }
    }

    private fun extractChoiceText(providerName: String, raw: String): String {
        val json = JSONObject(raw)
        val choices = json.optJSONArray("choices")
            ?: error("$providerName returned no answer.")
        if (choices.length() == 0) error("$providerName returned an empty response.")
        val rawContent = choices.getJSONObject(0)
            .getJSONObject("message")
            .optString("content", "")
        // Strip internal <think>...</think> reasoning tags so Charon TTS only speaks the clean final answer
        val content = rawContent
            .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
            .trim()
        if (content.isEmpty()) error("$providerName returned blank text.")
        return content
    }

    private fun discoverLiveModel(providerId: String, base: String, key: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url("$base/models")
                .apply {
                    if (key.isNotEmpty()) header("Authorization", "Bearer $key")
                }
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val data = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data") ?: return@use null
                val skip = Regex("embed|whisper|tts|audio|image|imagen|veo|lyria|dall-e|moderation|realtime|transcri|-live|guard|sora|robotics|aqa|computer-use|search", RegexOption.IGNORE_CASE)
                val ids = (0 until data.length())
                    .mapNotNull { data.optJSONObject(it)?.optString("id")?.removePrefix("models/")?.takeIf { s -> s.isNotBlank() } }
                    .filter { providerId == "custom" || !skip.containsMatchIn(it) }
                when (providerId) {
                    "groq" -> ids.firstOrNull { Regex("llama.*70b|gpt-oss", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                    "openrouter" -> ids.firstOrNull { it.endsWith(":free", true) }
                    "openai" -> ids.firstOrNull { it.contains("mini", true) }
                    else -> null
                } ?: ids.firstOrNull()
            }
        }.getOrNull()
    }

    private fun callAnthropic(
        base: String,
        key: String,
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        userPrompt: String
    ): String {
        val messages = JSONArray().apply {
            history.takeLast(12).forEach { msg ->
                if (msg.role == MessageRole.USER || msg.role == MessageRole.ASSISTANT) {
                    put(JSONObject().put("role", msg.role.id).put("content", msg.text))
                }
            }
            put(JSONObject().put("role", "user").put("content", userPrompt))
        }
        val body = JSONObject()
            .put("model", model)
            .put("system", systemPrompt)
            .put("max_tokens", 1024)
            .put("messages", messages)
            .toString()

        val req = Request.Builder()
            .url("$base/messages")
            .header("x-api-key", key)
            .header("anthropic-version", "2023-06-01")
            .post(body.toRequestBody(jsonType))
            .build()

        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error(explainError("Anthropic", resp.code, raw))
            }
            val json = JSONObject(raw)
            val contentArr = json.optJSONArray("content")
                ?: error("Anthropic returned no content.")
            val text = (0 until contentArr.length())
                .map { contentArr.getJSONObject(it) }
                .firstOrNull { it.optString("type") == "text" }
                ?.optString("text", "")
                ?.trim()
                .orEmpty()
            if (text.isEmpty()) error("Anthropic returned blank text.")
            return text
        }
    }

    private fun explainError(name: String, code: Int, body: String): String {
        val msg = runCatching {
            val root = JSONObject(body)
            val err = root.opt("error")
            when (err) {
                is JSONObject -> err.optString("message", "")
                is String -> err
                else -> ""
            }
        }.getOrDefault("")
            .replace(Regex("\\b(sk|gsk|AIza)[\\w\\-*.]{4,}"), "…")
            .replace(Regex("\\s+"), " ")
            .take(150)

        return when (code) {
            401, 403 -> "$name refused the API key. Check that you copied it completely."
            402 -> "$name reports no remaining credit on your account."
            404 -> "$name doesn't recognize that model. Pick another one in Settings → AI."
            429 -> "$name rate limit reached for now. $msg".trim()
            in 500..599 -> "$name is temporarily unavailable ($code)."
            else -> "$name returned HTTP $code. $msg".trim()
        }
    }
}
