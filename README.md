# Nexus AI — Mobile (Android First)

Standalone **native Android** voice-first AI assistant built with **Kotlin + Jetpack Compose + Material 3**, with optional zero-knowledge encrypted sync to **Nexus AI for Windows**.

Developed by **Ayushh** · MIT License (see [NOTICE.md](NOTICE.md) for optional Sharingan theme attribution).

---

## Quick Start — Test on `localhost` Right Now

You don't need Android Studio installed to preview and test features while building:

```powershell
# Option 1: Double-click start-preview.cmd
# Option 2: Run directly with Node
node preview/serve.mjs
```

Open **http://localhost:4173** on your PC (or open `http://<your-pc-ip>:4173` on your phone browser over the same Wi-Fi).

What works live in the localhost preview:
- Animated **Aperture Orb** (`Nexus Ice`, `Deep Focus`, optional `Mangekyō` crimson)
- Real **Web Speech API** voice input (`en-IN` / `hi-IN`) and spoken TTS replies
- **English / Hindi / Hinglish** language lock + `"wait"` / `"thoda ruko"` / `"listen"` voice commands
- **BYO API key** calls (Gemini, Groq, OpenRouter, OpenAI, Custom) stored only in browser `localStorage`
- Instant **offline utilities**: arithmetic (`128 * 45`), unit conversions (`15 km in miles`, `72 f to c`, `2 gb to mb`), world clock (`time in tokyo`)
- Auto-saved chat history, search & Markdown export
- Wire-compatible **HKDF-SHA256 + AES-256-GCM** encrypted PC sync pairing (`preview/box.js`)
- Authentic Nexus AI fonts (`Anek` Latin+Devanagari, `Oxanium`) and original WAV sound cues

---

## Build & Download the Real Android APK (via GitHub Actions)

This repository includes `.github/workflows/android-apk.yml` so GitHub builds, tests, and packages the real native Android APK in the cloud — no local Android SDK required.

1. Initialize Git and push to your GitHub repo:
   ```powershell
   git init
   git add .
   git commit -m "feat: initial Nexus AI Android app and localhost preview"
   git branch -M main
   git remote add origin https://github.com/<you>/<repo>.git
   git push -u origin main
   ```
2. **Every push to `main`** runs JVM unit tests (`PcSyncCryptoTest`, `LanguageGuardTest`, `QuickUtilitiesTest`) and uploads `NexusAI-Android-v0.1.0.apk` + `SHA256.txt` as a downloadable **Actions Artifact**.
3. **To publish a GitHub Release with the APK attached:**
   ```powershell
   git tag v0.1.0
   git push origin v0.1.0
   ```
4. Download the APK on your Android phone, verify its SHA-256, and install it.

> Optional: Add `NEXUS_KEYSTORE_BASE64`, `NEXUS_KEYSTORE_PASSWORD`, `NEXUS_KEY_ALIAS`, and `NEXUS_KEY_PASSWORD` under GitHub **Settings → Secrets → Actions** to sign releases with your own permanent keystore.

---

## Native Android Features (`app/src/main/java/com/nexusai/mobile`)

| Layer | Files |
|---|---|
| **Voice & Audio** | `GeminiLiveClient.kt` (real-time bidirectional 16 kHz / 24 kHz PCM, `Charon`), `AudioEngine.kt`, `VoiceController.kt` (automatic fallback to Android `SpeechRecognizer` + `TextToSpeech` `en-IN`/`hi-IN`), `SoundFx.kt` |
| **Multi-Provider AI** | `CloudChatClient.kt` (Gemini, Groq, OpenRouter, OpenAI, Anthropic Claude, Custom HTTPS OpenAI-compat) |
| **Offline & Language** | `LanguageGuard.kt` (English/Hindi/Hinglish lock, pause/wake detection, foreign-script noise filter), `QuickUtilities.kt` (math, units, world clock) |
| **Storage & Security** | `SecurePrefs.kt` (Android Keystore `EncryptedSharedPreferences`), `ChatStore.kt` (local SQLite auto-save, search, Markdown/TXT export), `allowBackup="false"` |
| **PC Sync Crypto** | `PcSyncCrypto.kt` + `PcSyncClient.kt` (exact HKDF-SHA256 + AES-256-GCM wire match with Windows `Phone.cs` and `cloud/worker.js`) |
| **HUD UI (Compose)** | `NexusOrb.kt`, `CockpitScreen.kt`, `ChatScreen.kt`, `SyncScreen.kt`, `SettingsScreen.kt`, `BottomDock.kt` |
