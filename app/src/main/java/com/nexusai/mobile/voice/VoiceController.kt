package com.nexusai.mobile.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.nexusai.mobile.ai.CloudChatClient
import com.nexusai.mobile.ai.GeminiLiveClient
import com.nexusai.mobile.ai.GeminiTtsClient
import com.nexusai.mobile.ai.GroqWhisperClient
import java.io.ByteArrayOutputStream
import com.nexusai.mobile.core.ChatStore
import com.nexusai.mobile.core.CommsActions
import com.nexusai.mobile.core.LanguageGuard
import com.nexusai.mobile.core.LiveInfoClient
import com.nexusai.mobile.core.MessageRole
import com.nexusai.mobile.core.PendingCommAction
import com.nexusai.mobile.core.PhoneActions
import com.nexusai.mobile.core.QuickUtilities
import com.nexusai.mobile.core.SecurePrefs
import com.nexusai.mobile.core.VoiceEngine
import com.nexusai.mobile.core.VoiceState
import com.nexusai.mobile.core.VoiceUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Coordinates Nexus AI's mobile voice chain:
 * 1) Instant offline utilities (math, units, world clock) & local pause/wake commands ("wait", "listen").
 * 2) Gemini Live bidirectional voice (`Charon`) when configured.
 * 3) Automatic fallback to Android `SpeechRecognizer` + `TextToSpeech` (en-IN / hi-IN) + BYO cloud chat.
 */
class VoiceController(
    private val context: Context,
    private val prefs: SecurePrefs,
    private val chatStore: ChatStore,
    private val cloudChat: CloudChatClient,
    private val sfx: SoundFx,
    private val onChatUpdated: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val geminiTts = GeminiTtsClient(prefs)
    private val groqWhisper = GroqWhisperClient(prefs)
    private val liveInfo = LiveInfoClient(prefs)

    var onRequestContactsPermission: ((onGranted: () -> Unit) -> Unit)? = null

    private val pcmBuffer = ByteArrayOutputStream()
    @Volatile private var conversationOpen = false // stays true across turns until Pause / "wait" / Mic stop
    @Volatile private var recordingGroq = false
    @Volatile private var bargeInArmed = false
    @Volatile private var speakStartedAtMs = 0L
    @Volatile private var bargeInHits = 0
    @Volatile private var heardSpeechInClip = false
    @Volatile private var lastSpeechAtMs = 0L
    @Volatile private var recordStartedAtMs = 0L
    @Volatile private var quietRetries = 0
    private var speakJob: Job? = null

    private val resumeRunnable = Runnable {
        if (conversationOpen &&
            _ui.value.state != VoiceState.LISTENING &&
            _ui.value.state != VoiceState.SPEAKING &&
            _ui.value.state != VoiceState.THINKING &&
            _ui.value.state != VoiceState.PAUSED
        ) {
            startListening()
        }
    }

    private val _ui = MutableStateFlow(
        VoiceUiState(voiceRepliesEnabled = prefs.voiceRepliesEnabled)
    )
    val ui: StateFlow<VoiceUiState> = _ui.asStateFlow()

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var geminiLive: GeminiLiveClient? = null
    private var liveUserBuffer = StringBuilder()
    private var liveAssistantBuffer = StringBuilder()

    private val audioEngine: AudioEngine = AudioEngine(
        onMicFrame = { pcm ->
            if (recordingGroq) {
                synchronized(pcmBuffer) {
                    if (pcmBuffer.size() < 16000 * 2 * 25) { // max 25s clip
                        pcmBuffer.write(pcm)
                    }
                }
            } else {
                geminiLive?.sendPcm16k(pcm)
            }
        },
        onAmplitude = { level, fromAssistant ->
            _ui.update { it.copy(amplitude = level) }
            if (bargeInArmed && !fromAssistant && _ui.value.state == VoiceState.SPEAKING) {
                val now = System.currentTimeMillis()
                val threshold = if (audioEngine.hasHardwareAec) 0.34f else 0.56f
                if (now - speakStartedAtMs > 450L && level >= threshold) {
                    bargeInHits++
                    if (bargeInHits >= 4) {
                        bargeInArmed = false
                        bargeInHits = 0
                        mainHandler.post { interruptAndListen() }
                    }
                } else {
                    bargeInHits = 0
                }
            } else if (recordingGroq && !fromAssistant) {
                val now = System.currentTimeMillis()
                if (level > 0.10f) {
                    heardSpeechInClip = true
                    lastSpeechAtMs = now
                } else if (heardSpeechInClip && now - lastSpeechAtMs > 1500L && now - recordStartedAtMs > 1100L) {
                    mainHandler.post { finishGroqRecording() }
                } else if (now - recordStartedAtMs > 18_000L) {
                    mainHandler.post { finishGroqRecording() }
                }
            }
        }
    )

    init {
        initTts()
    }

    private fun initTts() {
        tts = TextToSpeech(context) { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
            if (ttsReady) {
                applyTtsLocale(prefs.languageMode.bcp47)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _ui.update { it.copy(state = VoiceState.SPEAKING, amplitude = 0.45f) }
                    }

                    override fun onDone(utteranceId: String?) {
                        _ui.update {
                            if (it.state == VoiceState.SPEAKING) {
                                it.copy(state = VoiceState.IDLE, amplitude = 0f)
                            } else it
                        }
                        resumeIfHandsFree()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _ui.update { it.copy(state = VoiceState.IDLE, amplitude = 0f) }
                        resumeIfHandsFree()
                    }
                })
            }
        }
    }

    private fun applyTtsLocale(bcp47: String) {
        val locale = Locale.forLanguageTag(bcp47)
        val result = tts?.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale("en", "IN"))
        }
    }

    fun setVoiceRepliesEnabled(enabled: Boolean) {
        prefs.voiceRepliesEnabled = enabled
        _ui.update { it.copy(voiceRepliesEnabled = enabled) }
        if (!enabled) {
            tts?.stop()
            audioEngine.stopPlayback()
        }
    }

    fun toggleListening() {
        when (_ui.value.state) {
            VoiceState.LISTENING -> {
                // If user already started talking, send now; otherwise end continuous conversation
                if (recordingGroq && heardSpeechInClip) {
                    finishGroqRecording()
                } else {
                    conversationOpen = false
                    stopAll()
                    _ui.update { it.copy(state = VoiceState.IDLE, activeEngineLabel = "Idle", amplitude = 0f) }
                }
            }
            VoiceState.SPEAKING -> interruptAndListen()
            VoiceState.PAUSED, VoiceState.IDLE, VoiceState.ERROR -> {
                conversationOpen = true
                quietRetries = 0
                startListening()
            }
            VoiceState.THINKING -> {
                conversationOpen = false
                stopAll()
                _ui.update { it.copy(state = VoiceState.IDLE, errorText = null) }
            }
        }
    }

    fun pauseListening() {
        conversationOpen = false
        WakeWordService.pausedForCapture = false
        mainHandler.removeCallbacks(resumeRunnable)
        stopAll()
        sfx.play(SoundFx.Cue.CLOSE)
        _ui.update {
            it.copy(
                state = VoiceState.PAUSED,
                activeEngineLabel = "Paused",
                amplitude = 0f,
                liveCaption = "Paused — tap Talk or say \"listen\""
            )
        }
    }

    fun startListening() {
        stopAll()
        WakeWordService.pausedForCapture = true
        _ui.update { it.copy(errorText = null, liveCaption = "", assistantCaption = "") }

        val hasGroq = prefs.getApiKey("groq").isNotEmpty()
        // HARD RULE: Gemini API is strictly for Charon TTS voice ONLY — never Gemini Live or STT.
        if (hasGroq && prefs.voiceEngine != VoiceEngine.DEVICE) {
            startGroqRecording()
        } else {
            startDeviceSpeechRecognizer()
        }
    }

    private fun startGroqRecording() {
        synchronized(pcmBuffer) { pcmBuffer.reset() }
        heardSpeechInClip = false
        recordStartedAtMs = System.currentTimeMillis()
        lastSpeechAtMs = recordStartedAtMs
        recordingGroq = true

        val ok = audioEngine.startCapture()
        if (!ok) {
            recordingGroq = false
            startDeviceSpeechRecognizer()
            return
        }
        sfx.play(SoundFx.Cue.LISTEN)
        _ui.update {
            it.copy(
                state = VoiceState.LISTENING,
                activeEngineLabel = "Groq Whisper · Listening",
                liveCaption = "Listening… (tap Talk when done)"
            )
        }
    }

    private fun finishGroqRecording() {
        if (!recordingGroq) return
        recordingGroq = false
        WakeWordService.pausedForCapture = false
        audioEngine.stopCapture()
        val pcmBytes = synchronized(pcmBuffer) {
            val copy = pcmBuffer.toByteArray()
            pcmBuffer.reset()
            copy
        }
        if (pcmBytes.size < 4800 || !heardSpeechInClip) {
            // Keep continuous auto-mic cycling smoothly until Pause / "wait" / Mic stop
            if (conversationOpen) {
                quietRetries++
                _ui.update { it.copy(state = VoiceState.IDLE, amplitude = 0f, activeEngineLabel = "Auto-mic · Listening…") }
                resumeIfHandsFree(200L)
            } else {
                _ui.update { it.copy(state = VoiceState.IDLE, amplitude = 0f, liveCaption = "") }
            }
            return
        }
        quietRetries = 0
        _ui.update {
            it.copy(
                state = VoiceState.THINKING,
                activeEngineLabel = "Groq Whisper transcribing…",
                amplitude = 0.2f
            )
        }
        scope.launch {
            val result = groqWhisper.transcribePcm16k(pcmBytes)
            result.onSuccess { heard ->
                if (!LanguageGuard.isAllowedScript(heard)) {
                    _ui.update { it.copy(state = VoiceState.IDLE, errorText = "Ignored noisy clip outside English/Hindi.") }
                    resumeIfHandsFree(450L)
                    return@onSuccess
                }
                sfx.play(SoundFx.Cue.HEARD)
                submitText(heard, fromVoice = true)
            }.onFailure { err ->
                val msg = err.message ?: "Voice recognition failed."
                val fatalAuth = msg.contains("API key", ignoreCase = true) ||
                    msg.contains("401") || msg.contains("403")
                if (fatalAuth) conversationOpen = false
                sfx.play(SoundFx.Cue.WARN)
                _ui.update {
                    it.copy(
                        state = VoiceState.ERROR,
                        amplitude = 0f,
                        errorText = msg
                    )
                }
                if (!fatalAuth) resumeIfHandsFree(600L)
            }
        }
    }

    fun stopListening() {
        if (recordingGroq) {
            finishGroqRecording()
            return
        }
        audioEngine.stopCapture()
        geminiLive?.close()
        geminiLive = null
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
        }
        _ui.update { it.copy(state = VoiceState.IDLE, amplitude = 0f) }
    }

    fun stopAll() {
        mainHandler.removeCallbacks(resumeRunnable)
        speakJob?.cancel()
        speakJob = null
        geminiTts.cancelActiveStream()
        bargeInArmed = false
        bargeInHits = 0
        recordingGroq = false
        WakeWordService.pausedForCapture = false
        audioEngine.release()
        geminiLive?.close()
        geminiLive = null
        mainHandler.post {
            runCatching { speechRecognizer?.cancel() }
            runCatching { tts?.stop() }
        }
    }

    private fun interruptAndListen() {
        conversationOpen = true
        quietRetries = 0
        speakJob?.cancel()
        speakJob = null
        bargeInArmed = false
        bargeInHits = 0
        audioEngine.stopPlayback()
        mainHandler.post { runCatching { tts?.stop() } }
        startListening()
    }

    private fun startGeminiLive() {
        sfx.play(SoundFx.Cue.LISTEN)
        _ui.update {
            it.copy(
                state = VoiceState.LISTENING,
                activeEngineLabel = "Gemini Live (connecting…)"
            )
        }
        liveUserBuffer.clear()
        liveAssistantBuffer.clear()

        geminiLive = GeminiLiveClient(prefs, object : GeminiLiveClient.Listener {
            override fun onReady() {
                val started = audioEngine.startCapture()
                if (!started) {
                    mainHandler.post {
                        geminiLive?.close()
                        geminiLive = null
                        startDeviceSpeechRecognizer()
                    }
                    return
                }
                _ui.update {
                    it.copy(
                        state = VoiceState.LISTENING,
                        activeEngineLabel = "Gemini Live · ${prefs.geminiVoiceName}"
                    )
                }
            }

            override fun onUserTranscript(text: String) {
                if (!LanguageGuard.isAllowedScript(text)) return
                liveUserBuffer.append(text)
                val heard = liveUserBuffer.toString().trim()
                _ui.update { it.copy(liveCaption = heard) }
                if (LanguageGuard.isPauseCommand(heard)) {
                    mainHandler.post { pauseListening() }
                }
            }

            override fun onAssistantTranscript(text: String) {
                liveAssistantBuffer.append(text)
                _ui.update {
                    it.copy(
                        state = VoiceState.SPEAKING,
                        assistantCaption = liveAssistantBuffer.toString().trim()
                    )
                }
            }

            override fun onAudioPcm24k(pcm: ByteArray) {
                if (prefs.voiceRepliesEnabled) {
                    audioEngine.playPcm24k(pcm)
                }
            }

            override fun onInterrupted() {
                audioEngine.stopPlayback()
                liveAssistantBuffer.clear()
                _ui.update { it.copy(state = VoiceState.LISTENING) }
            }

            override fun onTurnComplete() {
                val userText = liveUserBuffer.toString().trim()
                val replyText = liveAssistantBuffer.toString().trim()
                liveUserBuffer.clear()
                liveAssistantBuffer.clear()

                if (userText.isNotEmpty() || replyText.isNotEmpty()) {
                    scope.launch(Dispatchers.IO) {
                        if (userText.isNotEmpty()) {
                            chatStore.append(MessageRole.USER, userText, "gemini-live", prefs.languageMode.id, true)
                        }
                        if (replyText.isNotEmpty()) {
                            chatStore.append(MessageRole.ASSISTANT, replyText, "gemini-live", prefs.languageMode.id, true)
                        }
                        onChatUpdated()
                    }
                }
                _ui.update { it.copy(state = VoiceState.LISTENING, amplitude = 0f) }
            }

            override fun onClosed(reason: String) {
                audioEngine.stopCapture()
                audioEngine.stopPlayback()
                geminiLive = null
                mainHandler.post {
                    if (prefs.voiceEngine == VoiceEngine.AUTO && _ui.value.state == VoiceState.LISTENING) {
                        _ui.update { it.copy(errorText = "$reason — switched to device speech.") }
                        startDeviceSpeechRecognizer()
                    } else if (_ui.value.state != VoiceState.PAUSED) {
                        _ui.update {
                            it.copy(
                                state = VoiceState.IDLE,
                                activeEngineLabel = "Idle",
                                errorText = reason,
                                amplitude = 0f
                            )
                        }
                    }
                }
            }
        }).apply { connect() }
    }

    private fun startDeviceSpeechRecognizer() {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                sfx.play(SoundFx.Cue.WARN)
                _ui.update {
                    it.copy(
                        state = VoiceState.ERROR,
                        errorText = "Speech recognition unavailable on this device."
                    )
                }
                return@post
            }
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
            }
            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    sfx.play(SoundFx.Cue.LISTEN)
                    _ui.update {
                        it.copy(
                            state = VoiceState.LISTENING,
                            activeEngineLabel = "Device Speech (${prefs.languageMode.bcp47})"
                        )
                    }
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) {
                    val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _ui.update { it.copy(amplitude = norm) }
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    _ui.update { it.copy(state = VoiceState.THINKING, amplitude = 0f) }
                }

                override fun onError(error: Int) {
                    val isRetryable = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                        error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                    _ui.update {
                        it.copy(
                            state = VoiceState.IDLE,
                            amplitude = 0f,
                            errorText = if (isRetryable) null
                            else "Mic error ($error). Tap Talk to retry."
                        )
                    }
                    if (isRetryable && conversationOpen) {
                        resumeIfHandsFree(300L)
                    } else if (!isRetryable) {
                        conversationOpen = false
                    }
                }

                override fun onResults(results: Bundle?) {
                    val heard = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (heard.isEmpty()) {
                        _ui.update { it.copy(state = VoiceState.IDLE, amplitude = 0f) }
                        resumeIfHandsFree(300L)
                        return
                    }
                    if (!LanguageGuard.isAllowedScript(heard)) {
                        _ui.update { it.copy(state = VoiceState.IDLE, errorText = "Ignored noisy clip outside English/Hindi.") }
                        resumeIfHandsFree(450L)
                        return
                    }
                    sfx.play(SoundFx.Cue.HEARD)
                    submitText(heard, fromVoice = true)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        _ui.update { it.copy(liveCaption = partial) }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.languageMode.bcp47)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            speechRecognizer?.startListening(intent)
        }
    }

    fun confirmPendingAction() {
        val action = _ui.value.pendingAction ?: return
        _ui.update { it.copy(pendingAction = null) }
        val resultMsg = CommsActions.execute(context, action)
        chatStore.append(MessageRole.ASSISTANT, resultMsg, "device", prefs.languageMode.id, false)
        onChatUpdated()
        sfx.play(SoundFx.Cue.DONE)
        _ui.update {
            it.copy(
                state = VoiceState.IDLE,
                assistantCaption = resultMsg,
                activeEngineLabel = "Action launched"
            )
        }
        if (prefs.voiceRepliesEnabled) speak(resultMsg)
    }

    fun cancelPendingAction() {
        if (_ui.value.pendingAction == null) return
        _ui.update {
            it.copy(
                pendingAction = null,
                state = VoiceState.IDLE,
                assistantCaption = "Cancelled.",
                activeEngineLabel = if (conversationOpen) "Auto-mic · Listening next" else "Cancelled"
            )
        }
        sfx.play(SoundFx.Cue.DISMISS)
        if (conversationOpen) resumeIfHandsFree(400L)
    }

    fun submitText(rawText: String, fromVoice: Boolean = false, displayText: String? = null) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        val shown = displayText?.trim()?.takeIf { it.isNotEmpty() } ?: text

        // Safety-first spoken Confirm / Cancel guard for Call / SMS / WhatsApp
        val pending = _ui.value.pendingAction
        if (pending != null) {
            when {
                CommsActions.isConfirmPhrase(shown) -> {
                    confirmPendingAction()
                    return
                }
                CommsActions.isCancelPhrase(shown) -> {
                    cancelPendingAction()
                    return
                }
            }
        }

        if (fromVoice && LanguageGuard.isPauseCommand(shown)) {
            pauseListening()
            return
        }
        if (fromVoice && _ui.value.state == VoiceState.PAUSED && LanguageGuard.isWakeCommand(shown)) {
            conversationOpen = true
            quietRetries = 0
            sfx.play(SoundFx.Cue.WAKE)
            startListening()
            return
        }

        val shouldResume = fromVoice || conversationOpen

        scope.launch {
            val isDeep = text.length > 140 || text.contains("explain", true) || text.contains("debug", true)
            _ui.update {
                it.copy(
                    state = VoiceState.THINKING,
                    liveCaption = shown,
                    errorText = null,
                    isDeepReasoning = isDeep
                )
            }

            chatStore.append(MessageRole.USER, shown, prefs.activeProviderId, prefs.languageMode.id, fromVoice)
            onChatUpdated()

            // 1. Voice Call / SMS / WhatsApp (with mandatory Confirm / Cancel guard)
            val commCmd = CommsActions.parse(text)
            if (commCmd != null) {
                when (val res = CommsActions.resolve(context, commCmd)) {
                    is CommsActions.Resolution.Ready -> {
                        val prompt = CommsActions.formatConfirmationPrompt(res.action)
                        chatStore.append(MessageRole.ASSISTANT, prompt, "device", prefs.languageMode.id, fromVoice)
                        onChatUpdated()
                        sfx.play(SoundFx.Cue.OPEN)
                        _ui.update {
                            it.copy(
                                state = if (prefs.voiceRepliesEnabled) VoiceState.SPEAKING else VoiceState.IDLE,
                                assistantCaption = prompt,
                                activeEngineLabel = "Confirm ${res.action.channel.label}",
                                pendingAction = res.action,
                                isDeepReasoning = false
                            )
                        }
                        if (prefs.voiceRepliesEnabled) speak(prompt) else if (shouldResume) resumeIfHandsFree(400L)
                        return@launch
                    }
                    is CommsActions.Resolution.NeedContactsPermission -> {
                        val msg = "Allow Contacts permission to look up \"${res.command.target}\", or say the phone number."
                        chatStore.append(MessageRole.ASSISTANT, msg, "device", prefs.languageMode.id, fromVoice)
                        onChatUpdated()
                        _ui.update {
                            it.copy(state = VoiceState.IDLE, assistantCaption = msg, activeEngineLabel = "Contacts permission", isDeepReasoning = false)
                        }
                        onRequestContactsPermission?.invoke {
                            submitText(text, fromVoice = fromVoice, displayText = shown)
                        }
                        if (prefs.voiceRepliesEnabled) speak(msg) else if (shouldResume) resumeIfHandsFree(400L)
                        return@launch
                    }
                    is CommsActions.Resolution.Ambiguous -> {
                        val msg = "Found multiple contacts: ${res.names.joinToString(", ")}. Please say the full name."
                        chatStore.append(MessageRole.ASSISTANT, msg, "device", prefs.languageMode.id, fromVoice)
                        onChatUpdated()
                        _ui.update { it.copy(state = VoiceState.IDLE, assistantCaption = msg, activeEngineLabel = "Choose contact", isDeepReasoning = false) }
                        if (prefs.voiceRepliesEnabled) speak(msg) else if (shouldResume) resumeIfHandsFree(400L)
                        return@launch
                    }
                    is CommsActions.Resolution.NotFound -> {
                        val msg = "Couldn't find \"${res.query}\" in your contacts."
                        chatStore.append(MessageRole.ASSISTANT, msg, "device", prefs.languageMode.id, fromVoice)
                        onChatUpdated()
                        _ui.update { it.copy(state = VoiceState.IDLE, assistantCaption = msg, activeEngineLabel = "Contact not found", isDeepReasoning = false) }
                        if (prefs.voiceRepliesEnabled) speak(msg) else if (shouldResume) resumeIfHandsFree(400L)
                        return@launch
                    }
                }
            }

            // 2. Instant offline phone actions & utilities (< 15 ms, zero AI call)
            val quick = QuickUtilities.tryAnswer(text) ?: PhoneActions.tryHandle(context, text)
            if (quick != null) {
                chatStore.append(MessageRole.ASSISTANT, quick, "device", prefs.languageMode.id, fromVoice)
                onChatUpdated()
                sfx.play(SoundFx.Cue.DONE)
                val willSpeak = prefs.voiceRepliesEnabled && shouldResume
                _ui.update {
                    it.copy(
                        state = if (willSpeak) VoiceState.SPEAKING else VoiceState.IDLE,
                        assistantCaption = quick,
                        activeEngineLabel = if (shouldResume) "On-device action · Auto-mic" else "On-device action",
                        isDeepReasoning = false
                    )
                }
                if (willSpeak) speak(quick) else if (shouldResume) resumeIfHandsFree(400L)
                return@launch
            }

            // 3. Live Weather (keyless Open-Meteo) & Optional Live Web Search (Tavily / DDG / Wiki)
            val liveQuery = LiveInfoClient.detect(text, prefs.defaultWeatherCity)
            if (liveQuery != null) {
                _ui.update {
                    it.copy(
                        activeEngineLabel = if (liveQuery is LiveInfoClient.LiveQuery.Weather) "Open-Meteo · Live weather…" else "Searching live web…"
                    )
                }
                when (val liveRes = liveInfo.fetch(liveQuery)) {
                    is LiveInfoClient.LiveResult.DirectAnswer -> {
                        chatStore.append(MessageRole.ASSISTANT, liveRes.text, "open-meteo", prefs.languageMode.id, fromVoice)
                        onChatUpdated()
                        sfx.play(SoundFx.Cue.DONE)
                        val willSpeak = prefs.voiceRepliesEnabled
                        _ui.update {
                            it.copy(
                                state = if (willSpeak) VoiceState.SPEAKING else VoiceState.IDLE,
                                assistantCaption = liveRes.text,
                                activeEngineLabel = liveRes.sourceLabel,
                                isDeepReasoning = false
                            )
                        }
                        if (willSpeak) speak(liveRes.text) else if (shouldResume) resumeIfHandsFree(400L)
                        return@launch
                    }
                    is LiveInfoClient.LiveResult.SearchContext -> {
                        val hasChatKey = prefs.getApiKey(prefs.activeProviderId).isNotEmpty()
                        if (hasChatKey) {
                            val groundedPrompt = "Answer this question concisely using ONLY these live web search results:\n${liveRes.contextBlock}\n\nQuestion: $text"
                            val synthesized = cloudChat.complete(emptyList(), groundedPrompt)
                            val finalText = synthesized.getOrElse { liveRes.fallbackSummary }
                            chatStore.append(MessageRole.ASSISTANT, finalText, liveRes.sourceLabel, prefs.languageMode.id, fromVoice)
                            onChatUpdated()
                            sfx.play(SoundFx.Cue.DONE)
                            val willSpeak = prefs.voiceRepliesEnabled
                            _ui.update {
                                it.copy(
                                    state = if (willSpeak) VoiceState.SPEAKING else VoiceState.IDLE,
                                    assistantCaption = finalText,
                                    activeEngineLabel = liveRes.sourceLabel,
                                    isDeepReasoning = false
                                )
                            }
                            if (willSpeak) speak(finalText) else if (shouldResume) resumeIfHandsFree(400L)
                        } else {
                            chatStore.append(MessageRole.ASSISTANT, liveRes.fallbackSummary, liveRes.sourceLabel, prefs.languageMode.id, fromVoice)
                            onChatUpdated()
                            sfx.play(SoundFx.Cue.DONE)
                            val willSpeak = prefs.voiceRepliesEnabled
                            _ui.update {
                                it.copy(
                                    state = if (willSpeak) VoiceState.SPEAKING else VoiceState.IDLE,
                                    assistantCaption = liveRes.fallbackSummary,
                                    activeEngineLabel = liveRes.sourceLabel,
                                    isDeepReasoning = false
                                )
                            }
                            if (willSpeak) speak(liveRes.fallbackSummary) else if (shouldResume) resumeIfHandsFree(400L)
                        }
                        return@launch
                    }
                    is LiveInfoClient.LiveResult.Failed -> {
                        if (liveQuery is LiveInfoClient.LiveQuery.Weather) {
                            _ui.update {
                                it.copy(state = VoiceState.ERROR, errorText = liveRes.message, isDeepReasoning = false)
                            }
                            if (shouldResume) resumeIfHandsFree(900L)
                            return@launch
                        }
                        // For web search misses, fall through gracefully to Groq chat
                    }
                }
            }

            // 4. Cloud BYO AI path (Groq default — Gemini is TTS-only)
            val history = chatStore.listRecent(16)
            val result = cloudChat.complete(history, text)
            result.onSuccess { reply ->
                chatStore.append(MessageRole.ASSISTANT, reply, prefs.activeProviderId, prefs.languageMode.id, fromVoice)
                onChatUpdated()
                sfx.play(SoundFx.Cue.DONE)
                val willSpeak = prefs.voiceRepliesEnabled
                _ui.update {
                    it.copy(
                        state = if (willSpeak) VoiceState.SPEAKING else VoiceState.IDLE,
                        assistantCaption = reply,
                        activeEngineLabel = prefs.activeProviderId,
                        isDeepReasoning = false
                    )
                }
                if (willSpeak) speak(reply) else if (shouldResume) resumeIfHandsFree(400L)
            }.onFailure { err ->
                sfx.play(SoundFx.Cue.ERROR)
                val msg = err.message ?: "Request failed."
                val fatalAuth = msg.contains("API key", ignoreCase = true) ||
                    msg.contains("401") || msg.contains("403")
                if (fatalAuth) conversationOpen = false
                _ui.update {
                    it.copy(
                        state = VoiceState.ERROR,
                        errorText = msg,
                        isDeepReasoning = false
                    )
                }
                if (shouldResume && !fatalAuth) resumeIfHandsFree(900L)
            }
        }
    }

    private fun resumeIfHandsFree(delayMs: Long = 400L) {
        if (!conversationOpen) return
        mainHandler.removeCallbacks(resumeRunnable)
        mainHandler.postDelayed(resumeRunnable, delayMs)
    }

    private fun speak(text: String) {
        if (!prefs.voiceRepliesEnabled) {
            WakeWordService.pausedForCapture = false
            _ui.update { it.copy(state = VoiceState.IDLE, amplitude = 0f) }
            resumeIfHandsFree()
            return
        }
        // Strictly use Gemini Charon voice as requested (pairs with Groq/any fast brain)
        val hasGeminiKey = prefs.getApiKey("gemini").isNotEmpty()
        if (!hasGeminiKey) {
            WakeWordService.pausedForCapture = false
            _ui.update {
                it.copy(
                    state = VoiceState.IDLE,
                    amplitude = 0f,
                    activeEngineLabel = "${prefs.activeProviderId} (Add Gemini key for Charon voice)"
                )
            }
            resumeIfHandsFree()
            return
        }
        val cleanText = text
            .replace(Regex("[#*_`>]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(750)
        if (cleanText.isEmpty()) {
            WakeWordService.pausedForCapture = false
            _ui.update { it.copy(state = VoiceState.IDLE, amplitude = 0f) }
            resumeIfHandsFree(320L)
            return
        }
        speakJob?.cancel()
        geminiTts.cancelActiveStream()
        WakeWordService.pausedForCapture = true
        lateinit var thisJob: Job
        thisJob = scope.launch {
            val tStart = System.currentTimeMillis()
            _ui.update {
                it.copy(
                    state = VoiceState.SPEAKING,
                    activeEngineLabel = "Charon · Starting voice…",
                    amplitude = 0.28f
                )
            }
            var playedAny = false
            var firstChunkAtMs = 0L
            var streamedBytes = 0
            try {
                // Primary ultra-low-latency path: stream 24 kHz PCM straight into AudioTrack via SSE
                val streamRes = geminiTts.streamCharon(
                    text = cleanText,
                    onFirstChunk = { model ->
                        playedAny = true
                        firstChunkAtMs = System.currentTimeMillis()
                        val ttfb = (firstChunkAtMs - tStart) / 1000.0
                        val shortModel = model.removePrefix("gemini-").removeSuffix("-tts")
                        val label = String.format(java.util.Locale.US, "Charon · %s · %.1fs SSE", shortModel, ttfb)
                        _ui.update { state ->
                            state.copy(
                                state = VoiceState.SPEAKING,
                                activeEngineLabel = if (conversationOpen) "$label (interrupt anytime)" else label,
                                amplitude = 0.42f
                            )
                        }
                        if (conversationOpen) {
                            speakStartedAtMs = firstChunkAtMs
                            bargeInHits = 0
                            bargeInArmed = audioEngine.startCapture()
                            if (bargeInArmed) WakeWordService.pausedForCapture = true
                        }
                    },
                    onPcmChunk = { chunk ->
                        if (speakJob === thisJob) {
                            streamedBytes += chunk.size
                            audioEngine.playPcm24k(chunk)
                        }
                    }
                )
                if (speakJob !== thisJob) return@launch

                if (playedAny && streamedBytes > 0) {
                    val totalAudioMs = (streamedBytes * 1000L) / 48_000L
                    val elapsedMs = System.currentTimeMillis() - firstChunkAtMs
                    val remainMs = (totalAudioMs - elapsedMs + 120L).coerceIn(0L, 45_000L)
                    if (remainMs > 0L) kotlinx.coroutines.delay(remainMs)
                } else {
                    // Fallback: non-streaming single call only if SSE returned no audio
                    val errMsg = streamRes.exceptionOrNull()?.message.orEmpty()
                    if (errMsg.contains("401") || errMsg.contains("403")) {
                        _ui.update { it.copy(state = VoiceState.IDLE, amplitude = 0f, activeEngineLabel = "Charon TTS: $errMsg") }
                    } else {
                        val firstChunkText = geminiTts.splitForFastTts(cleanText).firstOrNull() ?: cleanText
                        val fallbackRes = geminiTts.synthesizeCharon(firstChunkText)
                        if (speakJob !== thisJob) return@launch
                        val pcm = fallbackRes.getOrNull()
                        if (pcm == null) {
                            val fErr = fallbackRes.exceptionOrNull()?.message ?: errMsg.ifBlank { "unavailable" }
                            _ui.update { it.copy(state = VoiceState.IDLE, amplitude = 0f, activeEngineLabel = "Charon TTS: $fErr") }
                        } else {
                            playedAny = true
                            val ttfb = (System.currentTimeMillis() - tStart) / 1000.0
                            _ui.update {
                                it.copy(
                                    state = VoiceState.SPEAKING,
                                    activeEngineLabel = String.format(java.util.Locale.US, "Charon · %.1fs", ttfb),
                                    amplitude = 0.42f
                                )
                            }
                            audioEngine.playPcm24k(pcm)
                            kotlinx.coroutines.delay(((pcm.size * 1000L) / 48_000L).coerceIn(220L, 45_000L))
                        }
                    }
                }
            } finally {
                if (speakJob === thisJob) {
                    geminiTts.cancelActiveStream()
                    bargeInArmed = false
                    bargeInHits = 0
                    audioEngine.stopPlayback()
                    if (conversationOpen) {
                        audioEngine.stopCapture()
                    }
                    WakeWordService.pausedForCapture = false
                }
            }
            if (speakJob !== thisJob) return@launch
            if (playedAny) {
                _ui.update {
                    if (it.state == VoiceState.SPEAKING) it.copy(state = VoiceState.IDLE, amplitude = 0f, activeEngineLabel = if (conversationOpen) "Auto-mic · Listening next" else "Idle") else it
                }
            }
            resumeIfHandsFree(320L)
        }
        speakJob = thisJob
    }

    fun release() {
        conversationOpen = false
        mainHandler.removeCallbacks(resumeRunnable)
        stopAll()
        tts?.shutdown()
    }
}
