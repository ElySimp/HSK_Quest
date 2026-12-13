package com.faldo.hsk_quest.ui.translator

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * In-memory 16 kHz mono PCM16-to-WAV recorder for AI bilingual voice translation.
 * Captures up to 12 seconds of speech with automatic end-of-utterance pause detection
 * as well as instant manual tap-to-stop.
 */
class VoiceWavRecorder(
    private val maxDurationMs: Int = DEFAULT_MAX_DURATION_MS,
) {

    interface Listener {
        fun onRecordingStarted()
        fun onAmplitude(rmsNormalized: Float)
        fun onRecordingCompleted(wavBytes: ByteArray)
        fun onRecordingError(message: String)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val isRecordingFlag = AtomicBoolean(false)
    private val isCancelledFlag = AtomicBoolean(false)

    val isRecording: Boolean
        get() = isRecordingFlag.get()

    fun start(listener: Listener) {
        if (!isRecordingFlag.compareAndSet(false, true)) return
        isCancelledFlag.set(false)
        Thread({ runCaptureLoop(listener) }, "TranslatorVoiceRecorder").start()
    }

    fun stop() {
        isRecordingFlag.set(false)
    }

    fun cancel() {
        isCancelledFlag.set(true)
        isRecordingFlag.set(false)
    }

    @SuppressLint("MissingPermission")
    private fun runCaptureLoop(listener: Listener) {
        val sampleRate = SAMPLE_RATE
        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufBytes <= 0) {
            isRecordingFlag.set(false)
            postMain { listener.onRecordingError("Microphone 16kHz recording is unavailable on this device.") }
            return
        }

        val bufferBytes = maxOf(minBufBytes * 2, READ_CHUNK_SAMPLES * 2 * 2)
        val record = createAudioRecord(sampleRate, bufferBytes)
        if (record == null) {
            isRecordingFlag.set(false)
            postMain { listener.onRecordingError("Could not initialize microphone.") }
            return
        }

        val maxSamples = (sampleRate * (maxDurationMs / 1000.0)).toInt()
        val pcmBuffer = ByteArrayOutputStream(sampleRate * 4)
        val shortBuf = ShortArray(READ_CHUNK_SAMPLES)
        var capturedSamples = 0
        var speechDetected = false
        var peakRms = 0f

        try {
            record.startRecording()
            postMain { listener.onRecordingStarted() }

            var speechStartSample = 0
            var trailingSilenceSamples = 0
            val silenceStopSamples = (sampleRate * 1.35).toInt()
            val minUtteranceSamples = (sampleRate * 0.65).toInt()

            while (isRecordingFlag.get() && !isCancelledFlag.get() && capturedSamples < maxSamples) {
                val readCount = record.read(
                    shortBuf,
                    0,
                    minOf(shortBuf.size, maxSamples - capturedSamples),
                )
                if (readCount < 0) break
                if (readCount == 0) continue

                val chunkBytes = ByteBuffer.allocate(readCount * 2).order(ByteOrder.LITTLE_ENDIAN)
                var sumSq = 0.0
                for (i in 0 until readCount) {
                    val sample = shortBuf[i]
                    chunkBytes.putShort(sample)
                    val norm = sample / 32768f
                    sumSq += norm * norm
                }
                pcmBuffer.write(chunkBytes.array())
                capturedSamples += readCount

                val rms = sqrt(sumSq / readCount).toFloat()
                if (rms > peakRms) peakRms = rms

                postMain {
                    if (!isCancelledFlag.get()) {
                        listener.onAmplitude((rms * 5f).coerceIn(0f, 1f))
                    }
                }

                if (rms >= SPEECH_ONSET_RMS) {
                    if (!speechDetected) {
                        speechDetected = true
                        speechStartSample = capturedSamples - readCount
                    }
                    trailingSilenceSamples = 0
                } else if (speechDetected) {
                    trailingSilenceSamples += readCount
                    val spokenDuration = capturedSamples - speechStartSample
                    if (spokenDuration >= minUtteranceSamples && trailingSilenceSamples >= silenceStopSamples) {
                        break
                    }
                }
            }
        } catch (t: Throwable) {
            isRecordingFlag.set(false)
            runCatching { record.stop() }
            runCatching { record.release() }
            if (!isCancelledFlag.get()) {
                postMain { listener.onRecordingError("Microphone read failed: ${t.message ?: "unknown"}") }
            }
            return
        }

        isRecordingFlag.set(false)
        runCatching { record.stop() }
        runCatching { record.release() }

        if (isCancelledFlag.get()) return

        val pcmBytes = pcmBuffer.toByteArray()
        if (pcmBytes.size < MIN_VALID_PCM_BYTES || peakRms < MIN_AUDIO_PEAK_RMS) {
            postMain { listener.onRecordingError("Could not hear speech. Hold closer and speak clearly.") }
            return
        }

        val wavBytes = encodePcmToWav(pcmBytes, sampleRate)
        postMain {
            if (!isCancelledFlag.get()) {
                listener.onRecordingCompleted(wavBytes)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(sampleRate: Int, bufferBytes: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        for (source in sources) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes,
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            runCatching { candidate?.release() }
        }
        return null
    }

    private fun encodePcmToWav(pcmData: ByteArray, sampleRate: Int): ByteArray {
        val totalAudioLen = pcmData.size
        val totalDataLen = totalAudioLen + 36
        val byteRate = sampleRate * 2

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalDataLen)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1.toShort())
        header.putShort(1.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(2.toShort())
        header.putShort(16.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(totalAudioLen)

        return ByteArray(44 + totalAudioLen).apply {
            System.arraycopy(header.array(), 0, this, 0, 44)
            System.arraycopy(pcmData, 0, this, 44, totalAudioLen)
        }
    }

    private fun postMain(block: () -> Unit) {
        mainHandler.post(block)
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val DEFAULT_MAX_DURATION_MS = 12_000
        private const val READ_CHUNK_SAMPLES = 512
        private const val SPEECH_ONSET_RMS = 0.025f
        private const val MIN_AUDIO_PEAK_RMS = 0.012f
        private const val MIN_VALID_PCM_BYTES = 16_000 / 4 * 2  // 0.25s
    }
}
