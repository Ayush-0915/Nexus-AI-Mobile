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
            val provider = AiProvider.byId(prefs.activeProviderId)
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
        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("max_tokens", 1024)
            .toString()

        val req = Request.Builder()
            .url("$base/chat/completions")
            .apply {
                if (key.isNotEmpty()) header("Authorization", "Bearer $key")
            }
            .post(body.toRequestBody(jsonType))
            .build()

        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error(explainError(provider.name, resp.code, raw))
            }
            val json = JSONObject(raw)
            val choices = json.optJSONArray("choices")
                ?: error("${provider.name} returned no answer.")
            if (choices.length() == 0) error("${provider.name} returned an empty response.")
            val content = choices.getJSONObject(0)
                .getJSONObject("message")
                .optString("content", "")
                .trim()
            if (content.isEmpty()) error("${provider.name} returned blank text.")
            return content
        }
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
