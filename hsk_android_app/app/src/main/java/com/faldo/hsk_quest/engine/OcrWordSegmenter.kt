package com.faldo.hsk_quest.engine

import com.faldo.hsk_quest.data.local.DictionaryEntry
import com.faldo.hsk_quest.util.MandarinToneColorizer
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin axis-aligned bounding rectangle for OCR word segmentation & JVM unit testing.
 */
data class OcrBoxRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun width(): Float = (right - left).coerceAtLeast(0f)
    fun height(): Float = (bottom - top).coerceAtLeast(0f)
    fun centerX(): Float = (left + right) / 2f
    fun centerY(): Float = (top + bottom) / 2f

    fun unionWith(other: OcrBoxRect): OcrBoxRect {
        return OcrBoxRect(
            left = min(left, other.left),
            top = min(top, other.top),
            right = max(right, other.right),
            bottom = max(bottom, other.bottom),
        )
    }
}

/**
 * Character with its spatial bounding rectangle in target view/bitmap coordinates.
 */
data class OcrCharBox(
    val char: Char,
    val rect: OcrBoxRect,
)

/**
 * Word-level OCR segment formed by merging character boxes matching an HSK dictionary term.
 */
data class SegmentedOcrWord(
    val hanzi: String,
    val pinyin: String,
    val tones: List<Int>,
    val rect: OcrBoxRect,
    val lineText: String,
    val entry: DictionaryEntry?,
)

/**
 * Forward maximum-matching word segmenter for Camera OCR lines.
 * Groups adjacent ML Kit Chinese characters into real HSK vocabulary words (1-4 chars)
 * and unions their individual symbol bounds so floating bounding boxes align per word.
 */
object OcrWordSegmenter {

    private const val MAX_WORD_SPAN = 4

    fun isCjkChar(c: Char): Boolean = c.code in 0x4E00..0x9FFF

    /**
     * Subdivides a multi-character bounding box evenly into single-character boxes
     * when symbol-level bounds are unavailable or incomplete.
     */
    fun splitBoundsProportionally(chars: String, rect: OcrBoxRect): List<OcrCharBox> {
        if (chars.isEmpty()) return emptyList()
        val count = chars.length
        val charWidth = rect.width() / count.toFloat()
        val result = ArrayList<OcrCharBox>(count)
        for (i in chars.indices) {
            val l = rect.left + i * charWidth
            val r = if (i == count - 1) rect.right else (l + charWidth)
            result.add(
                OcrCharBox(
                    char = chars[i],
                    rect = OcrBoxRect(l, rect.top, r, rect.bottom),
                ),
            )
        }
        return result
    }

    /**
     * Segments a sequence of adjacent CJK [charBoxes] into HSK dictionary words.
     */
    fun segmentLine(
        charBoxes: List<OcrCharBox>,
        lookup: (String) -> DictionaryEntry?,
    ): List<SegmentedOcrWord> {
        val cjkBoxes = charBoxes.filter { isCjkChar(it.char) }
        if (cjkBoxes.isEmpty()) return emptyList()

        val fullLineText = buildString(cjkBoxes.size) {
            cjkBoxes.forEach { append(it.char) }
        }
        val words = ArrayList<SegmentedOcrWord>()
        var idx = 0

        while (idx < cjkBoxes.size) {
            var matchedEntry: DictionaryEntry? = null
            var matchedText = cjkBoxes[idx].char.toString()
            var matchedLen = 1

            val maxSpan = min(MAX_WORD_SPAN, cjkBoxes.size - idx)
            for (span in maxSpan downTo 1) {
                val candidate = fullLineText.substring(idx, idx + span)
                val entry = lookup(candidate)
                if (entry != null) {
                    matchedEntry = entry
                    matchedText = candidate
                    matchedLen = span
                    break
                }
            }

            var mergedRect = cjkBoxes[idx].rect
            for (offset in 1 until matchedLen) {
                mergedRect = mergedRect.unionWith(cjkBoxes[idx + offset].rect)
            }

            val resolvedPinyin = matchedEntry?.term?.pinyin?.takeIf { it.isNotBlank() }
                ?: buildFallbackPinyin(matchedText, lookup)
            val tones = MandarinToneColorizer.extractTones(resolvedPinyin)

            words.add(
                SegmentedOcrWord(
                    hanzi = matchedText,
                    pinyin = resolvedPinyin,
                    tones = tones,
                    rect = mergedRect,
                    lineText = fullLineText,
                    entry = matchedEntry,
                ),
            )
            idx += matchedLen
        }

        return words
    }

    private fun buildFallbackPinyin(
        hanzi: String,
        lookup: (String) -> DictionaryEntry?,
    ): String {
        val parts = hanzi.map { ch ->
            lookup(ch.toString())?.term?.pinyin?.takeIf { it.isNotBlank() } ?: ch.toString()
        }
        return parts.joinToString(" ").trim()
    }
}
