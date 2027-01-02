package com.nexusai.mobile.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stores API keys, PC pairing keys, and user settings locally using Android Keystore encryption.
 * Nothing is backed up to the cloud (`allowBackup="false"` in manifest).
 */
class SecurePrefs(context: Context) {
    private val prefs: SharedPreferences = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "nexus_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }.getOrElse {
        context.getSharedPreferences("nexus_fallback_prefs", Context.MODE_PRIVATE)
    }

    var activeProviderId: String
        // HARD RULE: Gemini API key is strictly for Charon TTS voice ONLY — never chat/responses.
        get() {
            val saved = prefs.getString("provider.id", "groq") ?: "groq"
            return if (saved == "gemini") "groq" else saved
        }
        set(value) {
            val safe = if (value == "gemini") "groq" else value
            prefs.edit().putString("provider.id", safe).apply()
        }

    var eyeTheme: EyeTheme
        get() = EyeTheme.entries.firstOrNull { it.id == prefs.getString("ui.theme", "ice") }
            ?: EyeTheme.ICE_BLUE
        set(value) = prefs.edit().putString("ui.theme", value.id).apply()

    var voiceEngine: VoiceEngine
        // HARD RULE: Gemini Live is disabled so Gemini API is used strictly for Charon TTS voice ONLY.
        get() {
            val saved = VoiceEngine.entries.firstOrNull { it.id == prefs.getString("voice.engine", "groq-charon") }
                ?: VoiceEngine.GROQ_CHARON
            return if (saved == VoiceEngine.GEMINI_LIVE) VoiceEngine.GROQ_CHARON else saved
        }
        set(value) {
            val safe = if (value == VoiceEngine.GEMINI_LIVE) VoiceEngine.GROQ_CHARON else value
            prefs.edit().putString("voice.engine", safe.id).apply()
        }

    var languageMode: LanguageMode
        get() = LanguageMode.entries.firstOrNull { it.id == prefs.getString("voice.lang", "hinglish") }
            ?: LanguageMode.HINGLISH
        set(value) = prefs.edit().putString("voice.lang", value.id).apply()

    var geminiVoiceName: String
        get() = prefs.getString("voice.geminiName", "Charon") ?: "Charon"
        set(value) = prefs.edit().putString("voice.geminiName", value).apply()

    var geminiTtsModel: String
        get() = prefs.getString("voice.geminiTtsModel", "gemini-2.5-flash-preview-tts")
            ?: "gemini-2.5-flash-preview-tts"
        set(value) = prefs.edit().putString("voice.geminiTtsModel", value.trim()).apply()

    var geminiLiveModel: String
        get() = prefs.getString("voice.geminiModel", "gemini-2.0-flash-exp") ?: "gemini-2.0-flash-exp"
        set(value) = prefs.edit().putString("voice.geminiModel", value).apply()

    var voiceRepliesEnabled: Boolean
        get() = prefs.getBoolean("voice.replies", true)
        set(value) = prefs.edit().putBoolean("voice.replies", value).apply()

    var soundEffectsEnabled: Boolean
        get() = prefs.getBoolean("voice.sfx", true)
        set(value) = prefs.edit().putBoolean("voice.sfx", value).apply()

    var ownerHonorific: String
        get() = prefs.getString("owner.title", "") ?: ""
        set(value) = prefs.edit().putString("owner.title", value.trim()).apply()

    var customBaseUrl: String
        get() = prefs.getString("custom.baseUrl", "") ?: ""
        set(value) = prefs.edit().putString("custom.baseUrl", value.trim()).apply()

    var defaultWeatherCity: String
        get() = prefs.getString("live.city", "New Delhi")?.trim().orEmpty().ifEmpty { "New Delhi" }
        set(value) = prefs.edit().putString("live.city", value.trim().ifEmpty { "New Delhi" }).apply()

    var tavilyApiKey: String
        get() = prefs.getString("key.tavily", "")?.trim().orEmpty()
        set(value) {
            val clean = value.trim()
            if (clean.isEmpty()) prefs.edit().remove("key.tavily").apply()
            else prefs.edit().putString("key.tavily", clean).apply()
        }

    fun getApiKey(providerId: String): String =
        prefs.getString("key.$providerId", "")?.trim().orEmpty()

    fun setApiKey(providerId: String, value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) prefs.edit().remove("key.$providerId").apply()
        else prefs.edit().putString("key.$providerId", clean).apply()
    }

    fun getModel(providerId: String): String {
        val saved = prefs.getString("model.$providerId", "")?.trim().orEmpty()
        if (providerId == "gemini" && saved == "gemini-2.0-flash") {
            setModel("gemini", "gemini-flash-latest")
            return "gemini-flash-latest"
        }
        return saved.ifEmpty { AiProvider.byId(providerId).defaultModel }
    }

    fun setModel(providerId: String, value: String) {
        prefs.edit().putString("model.$providerId", value.trim()).apply()
    }

    fun hasAnyKey(): Boolean = AiProvider.ALL.any { getApiKey(it.id).isNotEmpty() }

    // --- Encrypted PC Sync (optional Cloudflare mailbox) ---

    var syncUrl: String
        get() = prefs.getString("sync.url", "")?.trim().orEmpty()
        set(value) = prefs.edit().putString("sync.url", value.trim().trimEnd('/')).apply()

    var syncMasterKey: String
        get() = prefs.getString("sync.master", "")?.trim().orEmpty()
        set(value) = prefs.edit().putString("sync.master", value.trim()).apply()

    fun loadSnapshot(): PcSnapshot? {
        val raw = prefs.getString("sync.snapshot", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val nextArr = o.optJSONArray("next") ?: JSONArray()
            val issuesArr = o.optJSONArray("issues") ?: JSONArray()
            PcSnapshot(
                seq = o.optLong("seq", 0L),
                at = o.optLong("at", 0L),
                lead = o.optString("lead", ""),
                why = o.optString("why", ""),
                leadId = o.optString("leadId", "").takeIf { it.isNotBlank() },
                next = (0 until nextArr.length()).map { i ->
                    val t = nextArr.getJSONObject(i)
                    PcSnapshotTask(
                        id = t.optString("id"),
                        title = t.optString("title"),
                        whenLabel = t.optString("when"),
                        late = t.optBoolean("late", false)
                    )
                },
                issues = (0 until issuesArr.length()).map { i ->
                    val x = issuesArr.getJSONObject(i)
                    PcSnapshotIssue(
                        what = x.optString("what"),
                        action = x.optString("do")
                    )
                }
            )
        }.getOrNull()
    }

    fun saveSnapshot(rawJson: String, seq: Long) {
        val o = JSONObject(rawJson).put("seq", seq)
        prefs.edit().putString("sync.snapshot", o.toString()).apply()
    }

    fun loadSyncQueue(): List<PendingSyncItem> {
        val raw = prefs.getString("sync.queue", "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                PendingSyncItem(
                    id = o.getString("id"),
                    kind = o.getString("kind"),
                    text = o.optString("text", ""),
                    taskId = o.optString("task", "").takeIf { it.isNotBlank() },
                    createdAt = o.optLong("at", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveSyncQueue(items: List<PendingSyncItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("kind", item.kind)
                    .put("text", item.text)
                    .put("task", item.taskId ?: JSONObject.NULL)
                    .put("at", item.createdAt)
            )
        }
        prefs.edit().putString("sync.queue", arr.toString()).apply()
    }

    fun clearSync() {
        prefs.edit()
            .remove("sync.url")
            .remove("sync.master")
            .remove("sync.snapshot")
            .remove("sync.queue")
            .apply()
    }
}
