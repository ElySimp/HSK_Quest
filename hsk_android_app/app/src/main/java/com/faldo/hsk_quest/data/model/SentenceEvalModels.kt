package com.faldo.hsk_quest.data.model

import com.google.gson.annotations.SerializedName

/**
 * Request payload sent to FastAPI `/api/battle/evaluate-sentence`
 * for Hybrid Gemini + fallback grading of Boss free-sentence Mandarin speaking.
 */
data class SentenceEvalRequest(
    @SerializedName("transcript") val transcript: String,
    @SerializedName("hsk_level") val hskLevel: Int,
    @SerializedName("topic_title") val topicTitle: String,
    @SerializedName("prompt_instruction") val promptInstruction: String,
    @SerializedName("required_word") val requiredWord: String,
    @SerializedName("topic_keywords") val topicKeywords: List<String> = emptyList(),
    @SerializedName("sample_sentence") val sampleSentence: String = "",
    @SerializedName("min_chars") val minChars: Int = 4,
)

/**
 * Structured verdict returned by Hybrid Boss speaking evaluation.
 */
data class SentenceEvalResponse(
    @SerializedName("grade") val grade: String,
    @SerializedName("uses_required_word") val usesRequiredWord: Boolean,
    @SerializedName("matches_topic") val matchesTopic: Boolean,
    @SerializedName("is_valid_grammar") val isValidGrammar: Boolean,
    @SerializedName("feedback") val feedback: String,
    @SerializedName("corrected_sentence") val correctedSentence: String? = null,
    @SerializedName("evaluator") val evaluator: String = "fallback",
)
