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
 * Fast, accurate speech-to-text using Groq Whisper (`whisper-large-v3-turbo`).
 * Converts raw 16 kHz 16-bit signed PCM mono frames into a valid WAV buffer in memory.
 */
class GroqWhisperClient(private val prefs: SecurePrefs) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    suspend fun transcribePcm16k(pcmBytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = prefs.getApiKey("groq")
            require(apiKey.isNotEmpty()) {
                "Add your Groq API key in Settings → Groq to recognize voice."
            }
            require(pcmBytes.size >= 6400) { // < 0.2s of 16 kHz 16-bit mono
                "Recording too short — hold or speak a little longer."
            }

            val wavBytes = wrapPcmAsWav(pcmBytes, sampleRate = 16000, channels = 1, bitsPerSample = 16)
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", "speech.wav", wavBytes.toRequestBody("audio/wav".toMediaType()))
                .addFormDataPart("model", "whisper-large-v3-turbo")
                .addFormDataPart("response_format", "json")
                .addFormDataPart(
                    "prompt",
                    "English, Hindi, and Hinglish voice command for Nexus AI assistant."
                )
                .apply {
                    when (prefs.languageMode) {
                        LanguageMode.EN_IN -> addFormDataPart("language", "en")
                        LanguageMode.HI_IN -> addFormDataPart("language", "hi")
                        LanguageMode.HINGLISH -> Unit // auto-detect EN/HI/Hinglish cleanly
                    }
                }
                .build()

            val req = Request.Builder()
                .url("https://api.groq.com/openai/v1/audio/transcriptions")
                .header("Authorization", "Bearer $apiKey")
                .post(multipart)
                .build()

            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("message")
                    }.getOrNull().orEmpty().take(150)
                    error(msg.ifBlank { "Groq Whisper returned HTTP ${resp.code}." })
                }
                val text = JSONObject(raw).optString("text", "").trim()
                if (text.isEmpty()) error("Didn't catch any speech.")
                text
            }
        }
    }

    private fun wrapPcmAsWav(pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val totalDataLen = pcm.size + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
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
