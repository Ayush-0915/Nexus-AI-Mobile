package com.nexusai.mobile.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.nexusai.mobile.MainActivity
import com.nexusai.mobile.NexusApp
import com.nexusai.mobile.core.PhoneActions
import com.nexusai.mobile.overlay.FloatingGlobeService
import java.util.Locale

/**
 * Background "Hey Nexus" / "Nexus" wake-word listener using Android's on-device speech recognizer
 * (no Groq API calls while waiting). Plays wake cue, runs inline PhoneActions immediately if spoken
 * in one breath (e.g. "Hey Nexus turn on flashlight"), or wakes the corner globe & voice turn.
 */
class WakeWordService : Service() {
    companion object {
        const val ACTION_START = "com.nexusai.mobile.wake.START"
        const val ACTION_STOP = "com.nexusai.mobile.wake.STOP"
        const val EXTRA_AUTO_LISTEN = "nexus_auto_listen"
        private const val CHANNEL_ID = "nexus_wake_word"
        private const val NOTIF_ID = 4108
        private const val PREF = "nexus_wake_prefs"
        private const val KEY_ON = "enabled"

        @Volatile var isRunning = false
            private set

        @Volatile var pausedForCapture = false

        fun isEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREF, MODE_PRIVATE).getBoolean(KEY_ON, false)

        fun start(context: Context) {
            context.getSharedPreferences(PREF, MODE_PRIVATE).edit().putBoolean(KEY_ON, true).apply()
            val intent = Intent(context, WakeWordService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.getSharedPreferences(PREF, MODE_PRIVATE).edit().putBoolean(KEY_ON, false).apply()
            context.stopService(Intent(context, WakeWordService::class.java))
        }

        private val WAKE_REGEX = Regex(
            "(?i)(?:^|\\b)(?:hey|ok|okay|hi|hello|suno)?\\s*(?:nexus|neksus|nexas|next\\s+us|नेक्सस)(?:\\b|$)[,.!?\\s]*(.*)"
        )

        /** Extracts any command spoken right after "Hey Nexus", or returns null if wake word wasn't found. */
        fun extractAfterWake(heard: String): String? {
            val m = WAKE_REGEX.find(heard.trim()) ?: return null
            return m.groupValues[1].trim()
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var destroyed = false
    private var lastTriggerMs = 0L

    private val restartTask = Runnable {
        if (!destroyed) listenOnce()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        startAsForeground()
        handler.postDelayed(restartTask, 300L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        isRunning = false
        handler.removeCallbacks(restartTask)
        destroyRecognizer()
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Hey Nexus Wake Word", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Listens locally for 'Hey Nexus' without opening the app"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        val notif = b
            .setContentTitle("Listening for “Hey Nexus”")
            .setContentText("Say “Hey Nexus” or “Nexus” anytime (local trigger).")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .addAction(0, "Off", stop)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        handler.removeCallbacks(restartTask)
        if (!destroyed) handler.postDelayed(restartTask, delayMs)
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {}
        recognizer = null
    }

    private fun listenOnce() {
        if (destroyed || pausedForCapture) {
            scheduleRestart(800L)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            scheduleRestart(5000L)
            return
        }
        destroyRecognizer()
        recognizer = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            } else {
                SpeechRecognizer.createSpeechRecognizer(this)
            }
        } catch (_: Exception) {
            SpeechRecognizer.createSpeechRecognizer(this)
        }

        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onError(error: Int) {
                val backoff = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> 2000L
                    SpeechRecognizer.ERROR_AUDIO -> 1500L
                    else -> 450L
                }
                scheduleRestart(backoff)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                handleResults(partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION), isFinal = false)
            }

            override fun onResults(results: Bundle?) {
                val matched = handleResults(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION), isFinal = true)
                scheduleRestart(if (matched) 2200L else 350L)
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale("en", "IN").toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            scheduleRestart(1500L)
        }
    }

    private fun handleResults(matches: List<String>?, isFinal: Boolean): Boolean {
        if (matches.isNullOrEmpty()) return false
        val now = System.currentTimeMillis()
        if (now - lastTriggerMs < 2000L) return false

        for (raw in matches) {
            val after = extractAfterWake(raw) ?: continue
            // On partial results only trigger immediately when wake word itself is clear (or wait briefly for final)
            if (!isFinal && after.isNotEmpty() && after.length < 4) return false
            lastTriggerMs = now
            onWakeTriggered(after)
            return true
        }
        return false
    }

    private fun onWakeTriggered(trailingCommand: String) {
        val app = application as NexusApp
        app.soundFx.play(SoundFx.Cue.WAKE)

        // If user said a command in one breath (e.g. "Hey Nexus turn on flashlight"), execute + speak it once!
        if (trailingCommand.isNotBlank()) {
            app.voiceController.submitText(trailingCommand, fromVoice = true)
            return
        }

        // Show floating corner globe if allowed
        if (FloatingGlobeService.canDraw(this) && !FloatingGlobeService.isRunning) {
            FloatingGlobeService.show(this)
        }

        // Launch MainActivity straight into active listening (or answer trailing command)
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_AUTO_LISTEN, trailingCommand.isBlank())
        }
        startActivity(launch)
        if (trailingCommand.isNotBlank()) {
            handler.postDelayed({
                app.voiceController.submitText(trailingCommand, fromVoice = true)
            }, 400L)
        }
    }
}
