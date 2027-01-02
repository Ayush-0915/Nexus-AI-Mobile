# Nexus AI Mobile — Engineering Rules

## Strict API Separation Rule (MANDATORY)
- **Gemini API key (`gemini`) is used EXCLUSIVELY for `Charon` TTS voice synthesis** (`GeminiTtsClient.kt` on Android, `requestCharonPcm()` in `preview/app.js`).
- **NEVER** use the Gemini API key for answers, chat/text generation, reasoning, summarization, embeddings, Gemini Live WebSocket sessions, or speech-to-text recognition.
- **Groq API key (`groq`) is the DEFAULT and PRIMARY engine for:**
  - **Speech recognition (STT):** `whisper-large-v3` (with `whisper-large-v3-turbo` fallback).
  - **Answers & reasoning (LLM):** `llama-3.3-70b-versatile` default (with `reasoning_effort: "medium"` enabled automatically for Groq reasoning models such as `openai/gpt-oss-120b`, `qwen`, and `deepseek`/`r1`, and `<think>...</think>` blocks stripped before display or Charon TTS playback).
- Other chat providers (`OpenRouter`, `OpenAI`, `Anthropic`, `Custom`) are allowed for chat only when explicitly selected by the user — **never Gemini**.
