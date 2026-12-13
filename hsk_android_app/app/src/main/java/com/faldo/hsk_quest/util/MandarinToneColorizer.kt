package com.faldo.hsk_quest.util

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan

/**
 * Pleco-style 5-tone Mandarin colorization helper for both Hanzi and Pinyin text.
 * Supports Unicode tone diacritics and numeric tone suffixes (1..5), while leaving
 * non-CJK characters and punctuation intact.
 */
object MandarinToneColorizer {

    data class TonePalette(
        val tone1: Int = 0xFFFF7A7A.toInt(),
        val tone2: Int = 0xFF5EEAD4.toInt(),
        val tone3: Int = 0xFF60A5FA.toInt(),
        val tone4: Int = 0xFFC084FC.toInt(),
        val tone5: Int = 0xFFB4B8C5.toInt(),
    )

    val DEFAULT_PALETTE = TonePalette()

    private val TONE_1_CHARS = charArrayOf('ā', 'ē', 'ī', 'ō', 'ū', 'ǖ', 'Ā', 'Ē', 'Ī', 'Ō', 'Ū', 'Ǖ')
    private val TONE_2_CHARS = charArrayOf('á', 'é', 'í', 'ó', 'ú', 'ǘ', 'Á', 'É', 'Í', 'Ó', 'Ú', 'Ǘ')
    private val TONE_3_CHARS = charArrayOf('ǎ', 'ě', 'ǐ', 'ǒ', 'ǔ', 'ǚ', 'Ǎ', 'Ě', 'Ǐ', 'Ǒ', 'Ǔ', 'Ǚ')
    private val TONE_4_CHARS = charArrayOf('à', 'è', 'ì', 'ò', 'ù', 'ǜ', 'À', 'È', 'Ì', 'Ò', 'Ù', 'Ǜ')

    /**
     * Detects tone number (1..5) for a single Pinyin syllable.
     * Tone 5 represents the neutral tone.
     */
    fun detectSyllableTone(syllable: String): Int {
        for (ch in syllable) {
            when (ch) {
                in TONE_1_CHARS -> return 1
                in TONE_2_CHARS -> return 2
                in TONE_3_CHARS -> return 3
                in TONE_4_CHARS -> return 4
            }
        }
        val lastDigit = syllable.lastOrNull { it in '1'..'5' }
        if (lastDigit != null) {
            return lastDigit - '0'
        }
        return 5
    }

    /**
     * Extracts ordered tone numbers (1..5) for every Pinyin syllable in [pinyin].
     */
    fun extractTones(pinyin: String): List<Int> {
        if (pinyin.isBlank()) return emptyList()
        val tokens = splitPinyinTokens(pinyin)
        return tokens
            .filter { it.isSyllable }
            .map { detectSyllableTone(it.text) }
    }

    /**
     * Maps tone number (1..5) to its display color from [palette].
     */
    fun colorForTone(tone: Int, palette: TonePalette = DEFAULT_PALETTE): Int {
        return when (tone) {
            1 -> palette.tone1
            2 -> palette.tone2
            3 -> palette.tone3
            4 -> palette.tone4
            else -> palette.tone5
        }
    }

    /**
     * Returns a tone-colored [CharSequence] for [pinyin], or plain [pinyin] when [enabled] is false.
     */
    fun colorizePinyin(
        pinyin: String,
        enabled: Boolean = true,
        palette: TonePalette = DEFAULT_PALETTE,
    ): CharSequence {
        if (!enabled || pinyin.isBlank()) return pinyin
        val tokens = splitPinyinTokens(pinyin)
        if (tokens.none { it.isSyllable }) return pinyin

        val builder = SpannableStringBuilder(pinyin)
        for (token in tokens) {
            if (!token.isSyllable) continue
            val tone = detectSyllableTone(token.text)
            builder.setSpan(
                ForegroundColorSpan(colorForTone(tone, palette)),
                token.start,
                token.end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        return builder
    }

    /**
     * Returns a tone-colored [CharSequence] for [hanzi] by aligning each CJK character
     * with its corresponding syllable tone extracted from [pinyin].
     */
    fun colorizeHanzi(
        hanzi: String,
        pinyin: String,
        enabled: Boolean = true,
        palette: TonePalette = DEFAULT_PALETTE,
    ): CharSequence {
        if (!enabled || hanzi.isBlank() || pinyin.isBlank()) return hanzi
        val tones = extractTones(pinyin)
        if (tones.isEmpty()) return hanzi

        val builder = SpannableStringBuilder(hanzi)
        var toneIdx = 0
        for (i in hanzi.indices) {
            if (!isCjkChar(hanzi[i])) continue
            val tone = tones.getOrNull(toneIdx) ?: tones.last()
            builder.setSpan(
                ForegroundColorSpan(colorForTone(tone, palette)),
                i,
                i + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            toneIdx++
        }
        return builder
    }

    /**
     * Splits Pinyin text into individual syllable spans, respecting spaces, apostrophes,
     * hyphens, and erhua endings.
     */
    fun splitPinyinTokens(pinyin: String): List<PinyinToken> {
        val result = ArrayList<PinyinToken>()
        var i = 0
        val n = pinyin.length
        while (i < n) {
            val ch = pinyin[i]
            if (isPinyinTokenChar(ch)) {
                val start = i
                i++
                while (i < n && isPinyinTokenChar(pinyin[i])) {
                    i++
                }
                val slice = pinyin.substring(start, i)
                val hasLetter = slice.any { it.isLetter() }
                result.add(PinyinToken(slice, start, i, isSyllable = hasLetter))
            } else {
                val start = i
                i++
                while (i < n && !isPinyinTokenChar(pinyin[i])) {
                    i++
                }
                result.add(PinyinToken(pinyin.substring(start, i), start, i, isSyllable = false))
            }
        }
        return result
    }

    private fun isPinyinTokenChar(c: Char): Boolean {
        return c.isLetter() || c in '1'..'5' ||
            c in TONE_1_CHARS || c in TONE_2_CHARS || c in TONE_3_CHARS || c in TONE_4_CHARS ||
            c == 'ü' || c == 'Ü'
    }

    private fun isCjkChar(c: Char): Boolean = c.code in 0x4E00..0x9FFF

    data class PinyinToken(
        val text: String,
        val start: Int,
        val end: Int,
        val isSyllable: Boolean,
    )
}
