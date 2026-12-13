package com.faldo.hsk_quest.util

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.faldo.hsk_quest.data.local.BossListeningLine
import com.faldo.hsk_quest.data.local.EngineSettingsManager
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared Mandarin TextToSpeech helper applying user speech speed and voice volume settings,
 * plus multi-line dialogue playback with Speaker A/B pitch differentiation.
 */
object TtsHelper {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeSequenceCounter = AtomicInteger(0)
    private var watchdogRunnable: Runnable? = null
    private var stepDelayRunnable: Runnable? = null

    fun speakMandarin(
        tts: TextToSpeech?,
        text: String,
        settings: EngineSettingsManager,
        utteranceId: String = "hsk_tts_${System.currentTimeMillis()}",
    ) {
        if (tts == null || text.isBlank()) return
        cancelDialogueSequence(tts, stopAudio = false)
        val volume = settings.ttsVolume.value.coerceIn(0f, 1f)
        if (volume <= 0.001f) return
        tts.setPitch(1.0f)
        tts.setSpeechRate(settings.ttsSpeechRate.value)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
    }

    /**
     * Plays a multi-line Boss Listening dialogue or story sequentially, switching pitch
     * between Speaker A (0.88f) and Speaker B (1.15f) with a 450ms inter-turn pause.
     * Guarantees [onComplete] is called via both UtteranceProgressListener and a safety watchdog.
     */
    fun speakDialogueSequence(
        tts: TextToSpeech?,
        lines: List<BossListeningLine>,
        settings: EngineSettingsManager,
        onStarted: () -> Unit = {},
        onComplete: () -> Unit = {},
    ) {
        if (tts == null || lines.isEmpty()) {
            onComplete()
            return
        }
        val volume = settings.ttsVolume.value.coerceIn(0f, 1f)
        if (volume <= 0.001f) {
            onComplete()
            return
        }

        val seqId = activeSequenceCounter.incrementAndGet()
        clearPendingCallbacks()
        runCatching { tts.stop() }
        onStarted()

        val totalChars = lines.sumOf { it.hanzi.length }.coerceAtLeast(10)
        val rate = settings.ttsSpeechRate.value.coerceIn(0.5f, 1.5f)
        val watchdogMs = ((totalChars * 360L) / rate).toLong().coerceIn(12_000L, 45_000L)
        val watchdog = Runnable {
            if (activeSequenceCounter.get() == seqId) {
                activeSequenceCounter.incrementAndGet()
                clearPendingCallbacks()
                tts.setOnUtteranceProgressListener(null)
                tts.setPitch(1.0f)
                onComplete()
            }
        }
        watchdogRunnable = watchdog
        mainHandler.postDelayed(watchdog, watchdogMs)

        fun speakLineAt(index: Int) {
            if (activeSequenceCounter.get() != seqId) return
            if (index >= lines.size) {
                activeSequenceCounter.incrementAndGet()
                clearPendingCallbacks()
                tts.setOnUtteranceProgressListener(null)
                tts.setPitch(1.0f)
                onComplete()
                return
            }

            val line = lines[index]
            val uttId = "boss_dlg_${seqId}_$index"
            val pitch = when (line.speaker.trim().uppercase()) {
                "A" -> 0.88f
                "B" -> 1.15f
                else -> 1.0f
            }

            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    if (utteranceId != uttId || activeSequenceCounter.get() != seqId) return
                    val pauseMs = if (index + 1 < lines.size) 450L else 0L
                    val nextRun = Runnable { speakLineAt(index + 1) }
                    stepDelayRunnable = nextRun
                    mainHandler.postDelayed(nextRun, pauseMs)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    onError(utteranceId, -1)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId != uttId || activeSequenceCounter.get() != seqId) return
                    activeSequenceCounter.incrementAndGet()
                    clearPendingCallbacks()
                    mainHandler.post {
                        tts.setOnUtteranceProgressListener(null)
                        tts.setPitch(1.0f)
                        onComplete()
                    }
                }
            })

            tts.setPitch(pitch)
            tts.setSpeechRate(settings.ttsSpeechRate.value)
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
            }
            val res = tts.speak(line.hanzi, TextToSpeech.QUEUE_FLUSH, params, uttId)
            if (res == TextToSpeech.ERROR) {
                activeSequenceCounter.incrementAndGet()
                clearPendingCallbacks()
                tts.setOnUtteranceProgressListener(null)
                tts.setPitch(1.0f)
                onComplete()
            }
        }

        speakLineAt(0)
    }

    fun cancelDialogueSequence(tts: TextToSpeech?, stopAudio: Boolean = true) {
        activeSequenceCounter.incrementAndGet()
        clearPendingCallbacks()
        tts?.setOnUtteranceProgressListener(null)
        tts?.setPitch(1.0f)
        if (stopAudio) {
            runCatching { tts?.stop() }
        }
    }

    private fun clearPendingCallbacks() {
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        watchdogRunnable = null
        stepDelayRunnable?.let { mainHandler.removeCallbacks(it) }
        stepDelayRunnable = null
    }
}
