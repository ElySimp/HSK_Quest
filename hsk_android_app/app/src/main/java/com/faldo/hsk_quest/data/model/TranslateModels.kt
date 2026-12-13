package com.faldo.hsk_quest.data.model

import com.google.gson.annotations.SerializedName

enum class TranslatorLanguage(
    val code: String,
    val displayName: String,
    val shortBadge: String,
    val localeTag: String,
    val isMandarin: Boolean = false,
) {
    MANDARIN("zh", "Mandarin (中文)", "中文", "zh-CN", isMandarin = true),
    INDONESIAN("id", "Indonesian", "ID", "id-ID"),
    ENGLISH("en", "English", "EN", "en-US"),
    JAPANESE("ja", "Japanese (日本語)", "日本語", "ja-JP"),
    KOREAN("ko", "Korean (한국어)", "한국어", "ko-KR");

    companion object {
        fun fromCode(code: String?): TranslatorLanguage =
            entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) } ?: ENGLISH
    }
}

data class TextTranslateRequest(
    @SerializedName("text") val text: String,
    @SerializedName("lang_a") val langA: String,
    @SerializedName("lang_b") val langB: String,
    @SerializedName("direction") val direction: String = "auto",
)

data class VoiceTranslateRequest(
    @SerializedName("audio_base64") val audioBase64: String,
    @SerializedName("mime_type") val mimeType: String = "audio/wav",
    @SerializedName("lang_a") val langA: String,
    @SerializedName("lang_b") val langB: String,
    @SerializedName("direction") val direction: String = "auto",
)

data class TranslateResponse(
    @SerializedName("detected_language") val detectedLanguage: String,
    @SerializedName("target_language") val targetLanguage: String,
    @SerializedName("source_text") val sourceText: String,
    @SerializedName("source_pinyin") val sourcePinyin: String? = null,
    @SerializedName("translated_text") val translatedText: String,
    @SerializedName("translated_pinyin") val translatedPinyin: String? = null,
    @SerializedName("model_used") val modelUsed: String = "",
)
