# Nexus AI Mobile — Engineering Rules

## Strict API Separation Rule (MANDATORY)
- **Gemini API key (`gemini`) is used EXCLUSIVELY for `Charon` TTS voice synthesis** (`GeminiTtsClient.kt` on Android, `requestCharonPcm()` in `preview/app.js`).
- **NEVER** use the Gemini API key for chat/text generation, reasoning, summarization, embeddings, Gemini Live WebSocket sessions, or speech-to-text recognition.
- **Groq API key (`groq`)** handles **speech recognition (`whisper-large-v3` / `whisper-large-v3-turbo`)** and **chat/responses (`llama-3.3-70b-versatile`)** by default.
- Other chat providers (`OpenRouter`, `OpenAI`, `Anthropic`, `Custom`) are allowed for chat when explicitly selected by the user — **never Gemini**.
