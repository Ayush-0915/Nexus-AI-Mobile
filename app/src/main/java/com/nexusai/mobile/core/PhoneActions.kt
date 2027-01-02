package com.nexusai.mobile.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.provider.AlarmClock
import android.provider.Settings
import java.util.Calendar
import java.util.Locale

/**
 * Instant on-device Android Phone Actions (no AI call, no network, < 15 ms):
 * - Alarms & Timers (AlarmClock intents)
 * - Flashlight ON / OFF (CameraManager torch)
 * - Media Volume UP / DOWN / MUTE / MAX / SET % (AudioManager)
 * - Open common apps (WhatsApp, YouTube, Instagram, Chrome, Camera, Maps, Settings, Spotify, etc.)
 * - Offline Local Reminders (AlarmManager + ReminderReceiver)
 */
object PhoneActions {

    private val APP_PACKAGES = mapOf(
        "whatsapp" to "com.whatsapp",
        "youtube" to "com.google.android.youtube",
        "yt" to "com.google.android.youtube",
        "instagram" to "com.instagram.android",
        "insta" to "com.instagram.android",
        "chrome" to "com.android.chrome",
        "browser" to "com.android.chrome",
        "gmail" to "com.google.android.gm",
        "mail" to "com.google.android.gm",
        "maps" to "com.google.android.apps.maps",
        "google maps" to "com.google.android.apps.maps",
        "spotify" to "com.spotify.music",
        "telegram" to "org.telegram.messenger",
        "calculator" to "com.google.android.calculator",
        "calendar" to "com.google.android.calendar",
        "clock" to "com.google.android.deskclock",
        "files" to "com.google.android.apps.nbu.files",
        "drive" to "com.google.android.apps.docs",
        "photos" to "com.google.android.apps.photos",
        "classroom" to "com.google.android.apps.classroom"
    )

    fun tryHandle(context: Context, raw: String): String? {
        val text = raw.trim().lowercase(Locale.US)
            .replace(Regex("[.!?,।]+$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (text.isEmpty()) return null

        tryFlashlight(context, text)?.let { return it }
        tryVolume(context, text)?.let { return it }
        tryReminder(context, raw, text)?.let { return it }
        tryTimer(context, text)?.let { return it }
        tryAlarm(context, text)?.let { return it }
        tryOpenApp(context, text)?.let { return it }
        return null
    }

    private fun tryFlashlight(context: Context, text: String): String? {
        val turnOn = Regex("\\b(turn on|switch on|on|enable)\\b.*\\b(flashlight|torch|flash)\\b|\\b(flashlight|torch)\\b.*\\b(on|chalu|jala)\\b")
            .containsMatchIn(text) || text in setOf("flashlight on", "torch on", "torch jalao", "flashlight chalu karo")
        val turnOff = Regex("\\b(turn off|switch off|off|disable)\\b.*\\b(flashlight|torch|flash)\\b|\\b(flashlight|torch)\\b.*\\b(off|band|bujha)\\b")
            .containsMatchIn(text) || text in setOf("flashlight off", "torch off", "torch band karo", "flashlight band karo")
        if (!turnOn && !turnOff) return null

        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val camId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "No flashlight detected on this phone."
            cm.setTorchMode(camId, turnOn)
            if (turnOn) "Flashlight turned on." else "Flashlight turned off."
        } catch (e: Exception) {
            "Couldn't toggle flashlight: ${e.message}"
        }
    }

    private fun tryVolume(context: Context, text: String): String? {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)

        Regex("\\b(?:set |make )?(?:the )?(?:volume|sound|awaz)\\b.*?(\\d{1,3})\\s*(?:%|percent)?").find(text)?.let { m ->
            val pct = m.groupValues[1].toInt().coerceIn(0, 100)
            val target = (max * pct / 100f).toInt().coerceIn(0, max)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
            return "Volume set to $pct%."
        }
        return when {
            Regex("\\b(mute|volume zero|awaz band|silent media)\\b").containsMatchIn(text) -> {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
                "Media volume muted."
            }
            Regex("\\b(max volume|full volume|volume full|volume max)\\b").containsMatchIn(text) -> {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
                "Volume set to maximum."
            }
            Regex("\\b(volume up|increase volume|louder|turn up(?: the)? volume|awaz badhao|awaz tez)\\b").containsMatchIn(text) -> {
                val target = (cur + (max * 0.2f).toInt().coerceAtLeast(1)).coerceAtMost(max)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
                "Volume increased to ${target * 100 / max}%."
            }
            Regex("\\b(volume down|decrease volume|lower volume|quieter|turn down(?: the)? volume|awaz kam)\\b").containsMatchIn(text) -> {
                val target = (cur - (max * 0.2f).toInt().coerceAtLeast(1)).coerceAtLeast(0)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
                "Volume lowered to ${target * 100 / max}%."
            }
            else -> null
        }
    }

    private fun tryTimer(context: Context, text: String): String? {
        if (!text.contains("timer")) return null
        val m = Regex("(\\d+)\\s*(hour|hours|hr|hrs|minute|minutes|min|mins|second|seconds|sec|secs)").find(text)
            ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: return null
        val unit = m.groupValues[2]
        val seconds = when {
            unit.startsWith("h") -> n * 3600
            unit.startsWith("m") -> n * 60
            else -> n
        }.coerceIn(1, 24 * 3600)

        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, "Nexus AI Timer")
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Timer set for $n $unit."
        } catch (e: Exception) {
            "Couldn't open Clock app to set timer."
        }
    }

    private fun tryAlarm(context: Context, text: String): String? {
        if (!text.contains("alarm")) return null
        val m = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.|baje)?").find(
            text.substringAfter("alarm")
        ) ?: return null
        var hour = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: 0
        val mer = m.groupValues[3].replace(".", "")
        if (mer == "pm" && hour in 1..11) hour += 12
        if (mer == "am" && hour == 12) hour = 0
        if (hour !in 0..23 || min !in 0..59) return null

        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, min)
                putExtra(AlarmClock.EXTRA_MESSAGE, "Nexus AI Alarm")
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            val display = String.format(Locale.US, "%02d:%02d", hour, min)
            "Alarm set for $display."
        } catch (_: Exception) {
            "Couldn't open Clock app to set alarm."
        }
    }

    private fun tryReminder(context: Context, original: String, text: String): String? {
        if (Regex("\\b(clear|cancel|delete)\\b.*\\breminders?\\b").containsMatchIn(text)) {
            val n = ReminderStore.clearAll(context)
            return if (n == 0) "No reminders to clear." else "Cleared $n reminder${if (n == 1) "" else "s"}."
        }
        if (Regex("\\b(show|list|my|upcoming|check)\\b.*\\breminders?\\b|\\breminders?$").containsMatchIn(text)) {
            return ReminderStore.formatList(context)
        }
        if (!text.contains("remind me") && !text.contains("yaad dila") && !text.startsWith("reminder ")) return null

        val cal = Calendar.getInstance()
        var triggerAt: Long? = null
        var timePhraseRegex: Regex? = null

        // Pattern 1: "in 30 minutes / 2 hours / 15 seconds"
        val relMatch = Regex("\\bin\\s+(\\d+)\\s*(hour|hours|hr|hrs|minute|minutes|min|mins|second|seconds|sec)\\b").find(text)
        if (relMatch != null) {
            val n = relMatch.groupValues[1].toIntOrNull() ?: return null
            val unit = relMatch.groupValues[2]
            val delayMs = when {
                unit.startsWith("h") -> n * 3_600_000L
                unit.startsWith("m") -> n * 60_000L
                else -> n * 1_000L
            }
            triggerAt = System.currentTimeMillis() + delayMs
            timePhraseRegex = Regex("(?i)\\bin\\s+\\d+\\s*(hour|hours|hr|hrs|minute|minutes|min|mins|second|seconds|sec)\\b")
        }

        // Pattern 2: "[tomorrow] at 5:30 pm" or "8 am" or "7 baje"
        if (triggerAt == null) {
            val tomorrow = Regex("\\b(tomorrow|kal)\\b").containsMatchIn(text)
            val absMatch = Regex("(?:\\b(?:at|@)\\s*)(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.|baje)?\\b|\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|baje)\\b").find(text)
            if (absMatch != null) {
                val hStr = absMatch.groupValues[1].ifBlank { absMatch.groupValues[4] }
                val mStr = absMatch.groupValues[2].ifBlank { absMatch.groupValues[5] }
                val mer = (absMatch.groupValues[3].ifBlank { absMatch.groupValues[6] }).replace(".", "")
                var hour = hStr.toIntOrNull() ?: return null
                val min = mStr.toIntOrNull() ?: 0
                if (mer == "pm" && hour in 1..11) hour += 12
                if (mer == "am" && hour == 12) hour = 0
                if (hour in 0..23 && min in 0..59) {
                    cal.set(Calendar.HOUR_OF_DAY, hour)
                    cal.set(Calendar.MINUTE, min)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    if (tomorrow) cal.add(Calendar.DAY_OF_YEAR, 1)
                    else if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
                    triggerAt = cal.timeInMillis
                    timePhraseRegex = Regex("(?i)(\\b(tomorrow|kal|today|aaj)\\b|\\b(at|@)\\s*\\d{1,2}(:\\d{2})?\\s*(am|pm|a\\.m\\.|p\\.m\\.|baje)?\\b|\\b\\d{1,2}(:\\d{2})?\\s*(am|pm|baje)\\b)")
                }
            }
        }

        if (triggerAt == null) return null

        var cleanMsg = original
            .replace(Regex("(?i)(remind me to|remind me|reminder to|reminder|yaad dilao|yaad dila dena|yaad rakhna)"), "")
        if (timePhraseRegex != null) cleanMsg = cleanMsg.replace(timePhraseRegex, "")
        cleanMsg = cleanMsg.replace(Regex("\\s+"), " ").trim().trim('-', ':', ',').ifBlank { "Nexus AI Reminder" }

        ReminderStore.schedule(context, cleanMsg, triggerAt)
        val outCal = Calendar.getInstance().apply { timeInMillis = triggerAt }
        val fmt = java.text.SimpleDateFormat("d MMM, h:mm a", Locale.US)
        return "Reminder set for ${fmt.format(outCal.time)}: $cleanMsg."
    }

    private fun tryOpenApp(context: Context, text: String): String? {
        val m = Regex("^(?:open|launch|start)\\s+([a-z0-9 ]+?)$|^([a-z0-9 ]+?)\\s+(?:kholo|khol do|open karo)$").find(text)
            ?: return null
        val rawName = (m.groupValues[1].ifBlank { m.groupValues[2] }).trim()
        if (rawName.isBlank()) return null

        if (rawName in setOf("settings", "setting", "phone settings")) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Opening Settings."
        }
        if (rawName in setOf("camera", "selfie")) {
            val intent = Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching { context.startActivity(intent); "Opening Camera." }
                .getOrElse { "Couldn't open Camera." }
        }
        if (rawName in setOf("gallery", "photos")) {
            val pkg = APP_PACKAGES["photos"]!!
            val li = context.packageManager.getLaunchIntentForPackage(pkg)
            if (li != null) {
                context.startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return "Opening Photos."
            }
        }

        val pkg = APP_PACKAGES[rawName]
        if (pkg != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
            return if (launch != null) {
                context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Opening ${rawName.replaceFirstChar { it.uppercaseChar() }}."
            } else {
                "${rawName.replaceFirstChar { it.uppercaseChar() }} isn't installed on this phone."
            }
        }
        return null
    }
}
