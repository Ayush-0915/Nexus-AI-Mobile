package com.nexusai.mobile.voice

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * Low-latency PCM audio capture (16 kHz mono) and playback (24 kHz mono) for Gemini Live.
 * Also reports normalized RMS amplitude (0f..1f) so the Nexus Orb reacts to real speech only.
 */
class AudioEngine(
    private val onMicFrame: (pcm16k: ByteArray) -> Unit,
    private val onAmplitude: (level: Float, fromAssistant: Boolean) -> Unit
) {
    @Volatile
    private var recording = false
    private var recorder: AudioRecord? = null
    private var recordThread: Thread? = null
    private var track: AudioTrack? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null

    @Volatile var hasHardwareAec: Boolean = false
        private set

    @SuppressLint("MissingPermission")
    fun startCapture(): Boolean {
        if (recording) return true
        val minBuf = AudioRecord.getMinBufferSize(
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        val rec = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrNull() ?: return false

        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }

        recorder = rec
        aec = runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
            } else null
        }.getOrNull()
        hasHardwareAec = aec?.enabled == true
        ns = runCatching {
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
            } else null
        }.getOrNull()
        recording = true
        rec.startRecording()

        recordThread = thread(name = "nexus-mic", isDaemon = true) {
            val buf = ByteArray(1280) // 40 ms @ 16 kHz 16-bit mono
            while (recording) {
                val read = rec.read(buf, 0, buf.size)
                if (read > 0) {
                    val copy = if (read == buf.size) buf.copyOf() else buf.copyOfRange(0, read)
                    onAmplitude(computeRms(copy), false)
                    onMicFrame(copy)
                }
            }
        }
        return true
    }

    fun stopCapture() {
        recording = false
        hasHardwareAec = false
        runCatching { aec?.release() }
        runCatching { ns?.release() }
        aec = null
        ns = null
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        recordThread = null
    }

    @Synchronized
    fun playPcm24k(bytes: ByteArray) {
        if (track == null) {
            val minBuf = AudioTrack.getMinBufferSize(
                24000,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4800)
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(24000)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .apply { play() }
        }
        onAmplitude(computeRms(bytes), true)
        runCatching { track?.write(bytes, 0, bytes.size) }
    }

    @Synchronized
    fun stopPlayback() {
        runCatching {
            track?.pause()
            track?.flush()
            track?.release()
        }
        track = null
    }

    fun release() {
        stopCapture()
        stopPlayback()
    }

    private fun computeRms(pcm16: ByteArray): Float {
        if (pcm16.size < 2) return 0f
        var sum = 0.0
        val count = pcm16.size / 2
        var i = 0
        while (i + 1 < pcm16.size) {
            val sample = ((pcm16[i + 1].toInt() shl 8) or (pcm16[i].toInt() and 0xFF)).toShort()
            val norm = sample / 32768.0
            sum += norm * norm
            i += 2
        }
        return (sqrt(sum / count) * 5.0).toFloat().coerceIn(0f, 1f)
    }
}
