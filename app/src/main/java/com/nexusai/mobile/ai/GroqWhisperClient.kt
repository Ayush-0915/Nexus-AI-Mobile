package com.nexusai.mobile.ai

import com.nexusai.mobile.core.LanguageMode
import com.nexusai.mobile.core.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/**
 * High-accuracy speech-to-text using Groq Whisper (`whisper-large-v3` with `whisper-large-v3-turbo` fallback).
 * Tuned for Indian English, Hindi (Devanagari), and Hinglish with:
 * - temperature=0 deterministic decoding (reduces hallucinations)
 * - Nexus vocabulary prompt (prevents "Hey Nexus" -> "In excess")
 * - common silence hallucination filtering
 */
class GroqWhisperClient(private val prefs: SecurePrefs) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val hallucinations = setOf(
        "thank you", "thank you for watching", "thanks for watching",
        "subscribe", "you", "bye", "subtitles by", "amara.org",
        "hinglish command", "english command", "hindi hinglish",
        "hindi hinglish english command", "nexus ai hey nexus", "nexus ai"
    )

    suspend fun transcribePcm16k(pcmBytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = prefs.getApiKey("groq")
            require(apiKey.isNotEmpty()) {
                "Add your Groq API key in Settings → Groq to recognize voice."
            }
            require(pcmBytes.size >= 9600) { // < 0.3s of 16 kHz 16-bit mono
                "Recording too short — speak a little longer."
            }

            val wavBytes = wrapPcmAsWav(pcmBytes, sampleRate = 16000, channels = 1, bitsPerSample = 16)
            val models = listOf("whisper-large-v3", "whisper-large-v3-turbo")
            var lastError = "Voice recognition failed."

            for (model in models) {
                val resp = callWhisper(apiKey, wavBytes, model)
                if (resp.text != null) {
                    val cleaned = fixCommonNexusMishears(resp.text)
                    val norm = cleaned.lowercase().trim().trimEnd('.', '!', '?')
                    if (norm.isEmpty() || norm in hallucinations) {
                        error("Didn't catch clear speech — tap Talk and speak closer to the mic.")
                    }
                    return@runCatching cleaned
                }
                lastError = resp.error ?: lastError
                if (resp.code != 404 && resp.code != 429) break
            }
            error(lastError)
        }
    }

    private data class WhisperResp(val code: Int, val text: String?, val error: String?)

    private fun callWhisper(apiKey: String, wavBytes: ByteArray, model: String): WhisperResp {
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "speech.wav", wavBytes.toRequestBody("audio/wav".toMediaType()))
            .addFormDataPart("model", model)
            .addFormDataPart("temperature", "0")
            .addFormDataPart("response_format", "json")
            .addFormDataPart(
                "prompt",
                "Nexus AI, Sharingan, Deep Focus."
            )
            .apply {
                when (prefs.languageMode) {
                    LanguageMode.EN_IN -> addFormDataPart("language", "en")
                    LanguageMode.HI_IN -> addFormDataPart("language", "hi")
                    LanguageMode.HINGLISH -> Unit
                }
            }
            .build()

        val req = Request.Builder()
            .url("https://api.groq.com/openai/v1/audio/transcriptions")
            .header("Authorization", "Bearer $apiKey")
            .post(multipart)
            .build()

        return http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching {
                    JSONObject(raw).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty().take(150)
                return@use WhisperResp(resp.code, null, msg.ifBlank { "Groq Whisper HTTP ${resp.code}" })
            }
            val text = JSONObject(raw).optString("text", "").trim()
            if (text.isEmpty()) WhisperResp(resp.code, null, "Didn't catch any speech.")
            else WhisperResp(resp.code, text, null)
        }
    }

    private fun fixCommonNexusMishears(raw: String): String =
        raw.replace(Regex("\\b(in excess|hey next us|hey lexus|heynexus|hi next us)\\b", RegexOption.IGNORE_CASE), "Hey Nexus")
            .replace(Regex("\\b(nx is|n x is)\\b", RegexOption.IGNORE_CASE), "Nexus")
            .replace(Regex("\\b(next us|nx)\\b", RegexOption.IGNORE_CASE), "Nexus")
            .trim()

    private fun wrapPcmAsWav(pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val totalDataLen = pcm.size + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcm.size)
        }.array()

        return ByteArrayOutputStream(header.size + pcm.size).apply {
            write(header)
            write(pcm)
        }.toByteArray()
    }
}
