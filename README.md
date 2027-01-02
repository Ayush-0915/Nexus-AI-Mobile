# Nexus AI — Mobile (Android First)

Standalone **native Android** voice-first AI assistant built with **Kotlin + Jetpack Compose + Material 3**, with optional zero-knowledge encrypted sync to **Nexus AI for Windows**.

Developed by **Ayushh** · MIT License (see [NOTICE.md](NOTICE.md) for optional Sharingan theme attribution).

---

## Download Latest APK

- **Release:** [Nexus AI Mobile v0.1.0](https://github.com/Ayush-0915/Nexus-AI-Mobile/releases/tag/v0.1.0) (`NexusAI-Android-v0.1.0.apk` + `SHA256.txt`)
- Every push to `main` also builds and uploads the latest APK + `SHA256.txt` as a **GitHub Actions artifact**.

> **Note:** `v0.1.0` was tagged before the latest v2 HUD redesign, strict Groq + Charon separation lock, and continuous hands-free mic updates. Grab the newest artifact from the **Actions** tab or build/tag a new release after testing.

---

## Strict API Separation Rule

This project enforces a hard separation between speech/reasoning and voice synthesis (see [AGENTS.md](AGENTS.md)):

| Capability | Engine | Model |
|---|---|---|
| **Speech Recognition (STT)** | **Groq API** (`GroqWhisperClient.kt` / `transcribeWithGroqWhisper()`) | `whisper-large-v3` (with `whisper-large-v3-turbo` fallback, `temperature=0`, hallucination filter & phonetic cleanup) |
| **Answers & Reasoning (LLM)** | **Groq API** default (`CloudChatClient.kt` / `callAi()`) | `llama-3.3-70b-versatile` default (auto `reasoning_effort: "medium"` on `openai/gpt-oss-120b`, `qwen`, `deepseek`/`r1`; `<think>…</think>` stripped before display or TTS) |
| **Voice Synthesis (TTS ONLY)** | **Gemini API** exclusively (`GeminiTtsClient.kt` / `requestCharonPcm()`) | `Charon` 24 kHz 16-bit PCM mono (`gemini-2.5-flash-preview-tts` with live `/models` discovery on 404; plain-text transcript only) |

- The **Gemini API key** is **never** used for chat, reasoning, summarization, embeddings, Gemini Live WebSocket sessions, or speech recognition.
- Other chat providers (`OpenRouter`, `OpenAI`, `Anthropic`, `Custom HTTPS`) can be selected explicitly in Settings — never Gemini.
- API keys are stored **only locally** (Android Keystore `EncryptedSharedPreferences` on Android; `localStorage` in the localhost preview).

---

## Key Features

- **Continuous Hands-Free Voice Loop:** Tap the mic once to start talking. After Nexus finishes replying (Groq LLM response, offline utility, muted reply, or transient network/TTS hiccup), the **microphone automatically turns back on** for your next turn — no repeated tapping.
  - Stop hands-free mode anytime by tapping **Pause (`⏸`)**, tapping the mic while quiet, or saying `"wait"`, `"pause"`, `"stop listening"`, `"ruko"`, `"thoda ruko"`, or `"रुको"`.
  - On the web preview, the microphone stream and `AudioContext` stay open across turns to avoid browser re-entry blocks.
- **Approved v2 Cockpit HUD:**
  - Deep obsidian blueprint backdrop (`#070A0F` / `#05070B`) with Siri-style **4-edge ambient glow** pulsing with real voice amplitude
  - Frameless two-line transcript (dim user quote above, bold reply below)
  - Symmetrical **31-bar glowing audio waveform**
  - Compact floating **Pause · Glowing Mic · Keyboard** pill dock (input bar expands on tap)
  - Chamfered floating bottom navigation dock
- **Exact Windows Eyes & Themes (Zero Video Popups):**
  - **Nexus Ice** (`#2494FF` / `#80DBED`) — exact Windows sapphire radial-fibre eye
  - **Deep Focus** (`#FFA326` / `#F5B85C`) — 12-point gold lattice
  - **Sharingan** (`#FF2126` / `#FF3B3F`) — exact Windows 3-tomoe crimson eye
  - Native 60 FPS animations using all **19 authentic Nexus v2 WAV sound cues** + `cues.json` timing physics
- **Exact Offline Utilities (< 5 ms):** Live **Indian Standard Time (IST / `Asia/Kolkata`)** time & date in English, Hindi, and Hinglish, world clock (`time in tokyo`), unit conversions (`15 km in miles`, `72 f to c`, `2 gb to mb`), and math (`128 * 45`). Live IST date/time is also injected into the system prompt so the LLM never guesses time.
- **English / Hindi / Hinglish Lock:** Preserves Devanagari vowel combining marks (`\p{M}`) and filters noisy clips outside English/Hindi.
- **Chat History & Export:** Auto-saved locally (SQLite on Android, `localStorage` on web) with search and Markdown export.
- **Zero-Knowledge PC Sync:** Optional HKDF-SHA256 + AES-256-GCM pairing with Windows Nexus AI (`PcSyncCrypto.kt` / `preview/box.js`).

---

## Quick Start — Test on `localhost`

No Android Studio install is required to preview and test:

```powershell
# Option 1: Double-click preview\start-preview.cmd
# Option 2: Run directly with Node
node preview/serve.mjs
```

Open **http://localhost:4173** on your PC (the server binds dual-stack IPv4 + IPv6 `::1` for Windows browsers).

Setup inside **Settings**:
1. Select **Groq**, paste your **Groq API key** (`whisper-large-v3` STT + `llama-3.3-70b-versatile` / `openai/gpt-oss-120b` chat), and tap **SAVE PROVIDER KEY**.
2. Paste your **Gemini API key** in **Gemini API key (Charon voice ONLY)** and tap **SAVE CHARON VOICE KEY**.
3. Tap the **mic** once — ask anything in English, Hindi, or Hinglish and Nexus keeps listening after each reply.

---

## Build the Android APK (GitHub Actions)

`.github/workflows/android-apk.yml` runs automatically on GitHub (`ubuntu-latest`, pre-installed Android SDK, JDK 17, Gradle `8.10.2`):

1. **Every push to `main`** runs JVM unit tests (`PcSyncCryptoTest`, `LanguageGuardTest`, `QuickUtilitiesTest`), builds `assembleRelease`, and uploads the APK + `SHA256.txt` as an Actions artifact.
2. **To publish a tagged GitHub Release:**
   ```powershell
   git tag v0.2.0
   git push origin v0.2.0
   ```
3. Download the APK on your Android phone, verify its SHA-256, and install.

> Optional: Add `NEXUS_KEYSTORE_BASE64`, `NEXUS_KEYSTORE_PASSWORD`, `NEXUS_KEY_ALIAS`, and `NEXUS_KEY_PASSWORD` under **Settings → Secrets → Actions** to sign releases with your permanent keystore.

---

## Project Structure

| Layer | Files |
|---|---|
| **Engineering Rules** | `AGENTS.md` (mandatory Groq STT/LLM + Gemini Charon TTS-only rule) |
| **Voice & Audio** | `VoiceController.kt` (continuous hands-free loop), `AudioEngine.kt` (16 kHz capture / 24 kHz playback + RMS meter), `SoundFx.kt` (19 Nexus v2 WAV cues) |
| **AI & Speech Clients** | `CloudChatClient.kt` (Groq default, Gemini hard-blocked, `<think>` stripping), `GroqWhisperClient.kt` (`whisper-large-v3` / `turbo`), `GeminiTtsClient.kt` (`Charon` 24 kHz PCM TTS only), `GeminiLiveClient.kt` (present but disabled by policy) |
| **Offline & Language** | `LanguageGuard.kt` (English/Hindi/Hinglish lock, `\p{M}`-safe pause/wake detection, live IST system prompt), `QuickUtilities.kt` (exact IST time/date, world clock, units, math) |
| **Storage & Security** | `SecurePrefs.kt` (Keystore `EncryptedSharedPreferences`, locks Gemini to TTS-only), `ChatStore.kt` (SQLite auto-save, search, Markdown/TXT export), `Models.kt` |
| **PC Sync Crypto** | `PcSyncCrypto.kt`, `PcSyncClient.kt` (HKDF-SHA256 + AES-256-GCM matching Windows `Phone.cs` & `cloud/worker.js`) |
| **Compose HUD UI** | `NexusTheme.kt`, `HudPrimitives.kt`, `NexusOrb.kt`, `BottomDock.kt`, `CockpitScreen.kt`, `ChatScreen.kt`, `SyncScreen.kt`, `SettingsScreen.kt`, `NexusNavHost.kt` |
| **Localhost Preview** | `preview/index.html`, `preview/app.css`, `preview/app.js`, `preview/box.js`, `preview/serve.mjs` |
| **Unit Tests** | `PcSyncCryptoTest.kt`, `LanguageGuardTest.kt`, `QuickUtilitiesTest.kt` |
