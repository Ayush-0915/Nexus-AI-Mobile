package com.nexusai.mobile.core

enum class VoiceState(val label: String) {
    IDLE("Ready"),
    PAUSED("Paused"),
    LISTENING("Listening"),
    THINKING("Thinking"),
    SPEAKING("Speaking"),
    ERROR("Error")
}

enum class EyeTheme(val id: String, val label: String, val note: String) {
    ICE_BLUE("ice", "Nexus Ice", "Default obsidian + ice cyan aperture"),
    DEEP_FOCUS("focus", "Deep Focus", "Original MIT-licensed gold iris"),
    SHARINGAN("sharingan", "Mangekyō", "Optional crimson mode (see NOTICE.md)")
}

enum class VoiceEngine(val id: String, val label: String) {
    GROQ_CHARON("groq-charon", "Groq Whisper STT + Gemini Charon Voice"),
    AUTO("auto", "Groq Whisper → Device STT Fallback"),
    GEMINI_LIVE("gemini-live", "Gemini Live (Charon)"),
    DEVICE("device", "Device Speech (en-IN / hi-IN)")
}

enum class LanguageMode(val id: String, val label: String, val bcp47: String) {
    EN_IN("en-IN", "English (India)", "en-IN"),
    HI_IN("hi-IN", "Hindi (हिन्दी)", "hi-IN"),
    HINGLISH("hinglish", "English / Hindi / Hinglish", "en-IN")
}

data class AiProvider(
    val id: String,
    val name: String,
    val baseUrl: String,
    val defaultModel: String,
    val keyPage: String,
    val note: String
) {
    companion object {
        val ALL = listOf(
            AiProvider(
                id = "groq",
                name = "Groq",
                baseUrl = "https://api.groq.com/openai/v1",
                defaultModel = "llama-3.3-70b-versatile",
                keyPage = "https://console.groq.com/keys",
                note = "Fast free tier — powers voice recognition (Whisper) & chat responses."
            ),
            AiProvider(
                id = "gemini",
                name = "Google Gemini",
                baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
                defaultModel = "gemini-flash-latest",
                keyPage = "https://aistudio.google.com/apikey",
                note = "Used exclusively for the signature Charon voice (TTS)."
            ),
            AiProvider(
                id = "openrouter",
                name = "OpenRouter",
                baseUrl = "https://openrouter.ai/api/v1",
                defaultModel = "meta-llama/llama-3.3-70b-instruct:free",
                keyPage = "https://openrouter.ai/settings/keys",
                note = "One key for many models. ':free' models cost nothing."
            ),
            AiProvider(
                id = "openai",
                name = "OpenAI (ChatGPT)",
                baseUrl = "https://api.openai.com/v1",
                defaultModel = "gpt-4o-mini",
                keyPage = "https://platform.openai.com/api-keys",
                note = "Pay-as-you-go API key on your account."
            ),
            AiProvider(
                id = "anthropic",
                name = "Anthropic (Claude)",
                baseUrl = "https://api.anthropic.com/v1",
                defaultModel = "claude-3-5-sonnet-latest",
                keyPage = "https://platform.claude.com/settings/keys",
                note = "Pay-as-you-go API key on your account."
            ),
            AiProvider(
                id = "custom",
                name = "Custom (OpenAI-compat)",
                baseUrl = "",
                defaultModel = "",
                keyPage = "",
                note = "HTTPS endpoint (e.g., private gateway or tunnel)."
            )
        )

        fun byId(id: String?): AiProvider = ALL.firstOrNull { it.id == id } ?: ALL.first()
    }
}

enum class MessageRole(val id: String) {
    USER("user"),
    ASSISTANT("assistant"),
    SYSTEM("system");

    companion object {
        fun from(raw: String): MessageRole = entries.firstOrNull { it.id == raw } ?: SYSTEM
    }
}

data class ChatMessage(
    val id: Long = 0,
    val role: MessageRole,
    val text: String,
    val createdAt: Long = System.currentTimeMillis(),
    val provider: String = "",
    val language: String = "en-IN",
    val spoken: Boolean = false
)

data class PcSnapshotTask(
    val id: String,
    val title: String,
    val whenLabel: String,
    val late: Boolean = false
)

data class PcSnapshotIssue(
    val what: String,
    val action: String
)

data class PcSnapshot(
    val seq: Long,
    val at: Long,
    val lead: String,
    val why: String,
    val leadId: String?,
    val next: List<PcSnapshotTask>,
    val issues: List<PcSnapshotIssue>
)

data class PendingSyncItem(
    val id: String,
    val kind: String, // "task" | "note" | "done"
    val text: String,
    val taskId: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

data class PendingCommAction(
    val channel: CommsActions.Channel,
    val contactName: String,
    val phoneNumber: String,
    val message: String = ""
)

data class VoiceUiState(
    val state: VoiceState = VoiceState.IDLE,
    val activeEngineLabel: String = "Idle",
    val liveCaption: String = "",
    val assistantCaption: String = "",
    val errorText: String? = null,
    val amplitude: Float = 0f,
    val isDeepReasoning: Boolean = false,
    val voiceRepliesEnabled: Boolean = true,
    val pendingAction: PendingCommAction? = null
)
