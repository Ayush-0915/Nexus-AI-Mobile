package com.nexusai.mobile.core

import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Enforces Nexus AI's strict English / Hindi / Hinglish language lock,
 * recognizes local pause/resume phrases ("wait", "thoda ruko", "listen", "Hey Nexus"),
 * and strips foreign-script mis-transcriptions from short noisy mic clips.
 */
object LanguageGuard {

    private val pausePhrases = listOf(
        "wait", "wait a second", "wait a minute", "hold on", "pause",
        "pause listening", "stop listening", "mute mic", "mute microphone",
        "quiet", "be quiet", "shush", "chup", "ruko", "thoda ruko",
        "ek second", "ek minute", "माइक म्यूट", "रुको", "थोड़ा रुको", "एक सेकंड"
    )

    private val wakePhrases = listOf(
        "hey nexus", "ok nexus", "hi nexus", "hello nexus",
        "nexus", "listen", "start listening", "unmute",
        "suno", "nexus suno", "सुनो", "नेक्सस"
    )

    fun isPauseCommand(raw: String): Boolean {
        val text = normalize(raw)
        if (text.isEmpty() || text.length > 48) return false
        return pausePhrases.any { phrase ->
            text == phrase || text.startsWith("$phrase ") || text.endsWith(" $phrase")
        }
    }

    fun isWakeCommand(raw: String): Boolean {
        val text = normalize(raw)
        if (text.isEmpty() || text.length > 48) return false
        return wakePhrases.any { phrase ->
            text == phrase || text.startsWith("$phrase ") || text.endsWith(" $phrase")
        }
    }

    /**
     * Rejects noisy ASR fragments written in unrelated scripts (e.g., Arabic, Cyrillic, CJK, Korean)
     * while preserving English (Basic Latin), Hindi (Devanagari), digits, and punctuation.
     */
    fun isAllowedScript(raw: String): Boolean {
        var allowed = 0
        var foreign = 0
        for (ch in raw) {
            when {
                ch.isWhitespace() || ch.isDigit() || isPunctuation(ch) -> continue
                ch.code in 0x0041..0x024F -> allowed++ // Latin
                ch.code in 0x0900..0x097F -> allowed++ // Devanagari (Hindi)
                Character.isLetter(ch) -> foreign++
            }
        }
        return !(foreign > 0 && foreign >= allowed)
    }

    fun buildSystemPrompt(mode: LanguageMode, honorific: String): String {
        val addressRule = if (honorific.isNotBlank()) {
            "You may address the user as \"$honorific\" at most once in a reply."
        } else {
            "Speak warmly, directly, and concisely without unnecessary titles."
        }
        val langRule = when (mode) {
            LanguageMode.EN_IN ->
                "LANGUAGE LOCK: Always respond strictly in crisp Indian English. Never switch to other languages."
            LanguageMode.HI_IN ->
                "LANGUAGE LOCK: Always respond strictly in natural Hindi (Devanagari script only). Keep technical terms clear."
            LanguageMode.HINGLISH ->
                "LANGUAGE LOCK: Strictly mirror only English, Hindi (Devanagari), or Hinglish (Roman Hindi). Never mix Devanagari and Roman scripts in the same reply, and never drift into Spanish, French, Arabic, Chinese, Korean, Japanese, or any other language."
        }
        val istNow = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"))
            .format(DateTimeFormatter.ofPattern("h:mm a, EEEE, d MMMM yyyy", Locale.US))
        return buildString {
            appendLine("You are Nexus AI, a personal voice-first AI assistant running locally on the user's Android phone, created by Ayushh.")
            appendLine("CURRENT INDIAN TIME (IST, Asia/Kolkata): $istNow. Always use this exact time if asked.")
            appendLine(langRule)
            appendLine(addressRule)
            appendLine("STYLE: Answer first in 1-2 short, natural spoken sentences unless asked for detail. No bloated markdown tables during voice replies. Be honest if you lack live data or device permission.")
        }
    }

    private fun normalize(raw: String): String =
        raw.lowercase()
            // Preserve \p{M} (combining vowel/diacritic marks) so Hindi Devanagari words like "सुनो" and "रुको" stay intact
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun isPunctuation(ch: Char): Boolean {
        val type = Character.getType(ch)
        return type == Character.CONNECTOR_PUNCTUATION.toInt() ||
            type == Character.DASH_PUNCTUATION.toInt() ||
            type == Character.END_PUNCTUATION.toInt() ||
            type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.FINAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.OTHER_PUNCTUATION.toInt() ||
            type == Character.START_PUNCTUATION.toInt()
    }
}
