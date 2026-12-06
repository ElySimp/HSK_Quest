package com.faldo.hsk_quest.util

import android.os.Bundle
import android.speech.tts.TextToSpeech
import com.faldo.hsk_quest.data.local.EngineSettingsManager

/**
 * Shared Mandarin TextToSpeech helper applying user speech speed and voice volume settings.
 */
object TtsHelper {

    fun speakMandarin(
        tts: TextToSpeech?,
        text: String,
        settings: EngineSettingsManager,
        utteranceId: String = "hsk_tts_${System.currentTimeMillis()}",
    ) {
        if (tts == null || text.isBlank()) return
        val volume = settings.ttsVolume.value.coerceIn(0f, 1f)
        if (volume <= 0.001f) return
        tts.setSpeechRate(settings.ttsSpeechRate.value)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
    }
}
