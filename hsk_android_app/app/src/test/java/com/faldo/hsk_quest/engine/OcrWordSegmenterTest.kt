package com.faldo.hsk_quest.engine

import com.faldo.hsk_quest.data.local.DictionaryEntry
import com.faldo.hsk_quest.data.model.HskTerm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class OcrWordSegmenterTest {

    private fun entry(simplified: String, pinyin: String, english: String): DictionaryEntry {
        return DictionaryEntry(
            levelLabel = "HSK 1",
            levelKey = 1,
            term = HskTerm(
                number = 1,
                simplified = simplified,
                traditional = simplified,
                pinyin = pinyin,
                english = english,
                partOfSpeech = "n.",
            ),
            normalizedPinyin = pinyin.lowercase(),
            compactPinyin = pinyin.lowercase().replace(" ", ""),
        )
    }

    @Test
    fun splitBoundsProportionally_handlesEmptyAndExactContiguousSplit() {
        val parent = OcrBoxRect(left = 10f, top = 20f, right = 100f, bottom = 50f)
        assertEquals(emptyList<OcrCharBox>(), OcrWordSegmenter.splitBoundsProportionally("", parent))

        val boxes = OcrWordSegmenter.splitBoundsProportionally("学习中", parent)
        assertEquals(3, boxes.size)
        assertEquals('学', boxes[0].char)
        assertEquals('习', boxes[1].char)
        assertEquals('中', boxes[2].char)

        assertEquals(10f, boxes.first().rect.left, 0.001f)
        assertEquals(40f, boxes[0].rect.right, 0.001f)
        assertEquals(boxes[0].rect.right, boxes[1].rect.left, 0.001f)
        assertEquals(boxes[1].rect.right, boxes[2].rect.left, 0.001f)
        assertEquals(100f, boxes.last().rect.right, 0.001f)
        assertEquals(20f, boxes[1].rect.top, 0.001f)
        assertEquals(50f, boxes[1].rect.bottom, 0.001f)
    }

    @Test
    fun segmentLine_prefersLongestForwardMatchAndUnionsBounds() {
        val dict = mapOf(
            "中" to entry("中", "zhōng", "middle"),
            "中国" to entry("中国", "Zhōngguó", "China"),
            "中国菜" to entry("中国菜", "Zhōngguócài", "Chinese food"),
            "很好" to entry("很好", "hěnhǎo", "very good"),
            "吃" to entry("吃", "chī", "to eat"),
        )

        val charBoxes = listOf(
            OcrCharBox('中', OcrBoxRect(0f, 10f, 20f, 40f)),
            OcrCharBox('国', OcrBoxRect(20f, 12f, 40f, 42f)),
            OcrCharBox('菜', OcrBoxRect(40f, 10f, 60f, 40f)),
            OcrCharBox('，', OcrBoxRect(60f, 25f, 70f, 40f)), // punctuation should be stripped
            OcrCharBox('很', OcrBoxRect(70f, 10f, 90f, 40f)),
            OcrCharBox('好', OcrBoxRect(90f, 10f, 110f, 40f)),
            OcrCharBox('吃', OcrBoxRect(110f, 11f, 130f, 41f)),
        )

        val words = OcrWordSegmenter.segmentLine(charBoxes) { dict[it] }
        assertEquals(3, words.size)

        val first = words[0]
        assertEquals("中国菜", first.hanzi)
        assertEquals("Zhōngguócài", first.pinyin)
        assertEquals(listOf(1, 2, 4), first.tones)
        assertEquals(OcrBoxRect(0f, 10f, 60f, 42f), first.rect)
        assertEquals("中国菜很好吃", first.lineText)
        assertNotNull(first.entry)

        val second = words[1]
        assertEquals("很好", second.hanzi)
        assertEquals(listOf(3, 3), second.tones)
        assertEquals(OcrBoxRect(70f, 10f, 110f, 40f), second.rect)

        val third = words[2]
        assertEquals("吃", third.hanzi)
        assertEquals(listOf(1), third.tones)
    }

    @Test
    fun segmentLine_fallsBackGracefullyForUnknownChars() {
        val charBoxes = OcrWordSegmenter.splitBoundsProportionally(
            chars = "甲乙",
            rect = OcrBoxRect(0f, 0f, 40f, 20f),
        )
        val words = OcrWordSegmenter.segmentLine(charBoxes) { null }
        assertEquals(2, words.size)
        assertEquals("甲", words[0].hanzi)
        assertNull(words[0].entry)
        assertEquals("乙", words[1].hanzi)
        assertNull(words[1].entry)
    }
}
