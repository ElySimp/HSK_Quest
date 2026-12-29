package com.faldo.hsk_quest.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class MandarinToneColorizerTest {

    @Test
    fun detectSyllableTone_handlesDiacriticsUmlautsNumericAndNeutral() {
        assertEquals(1, MandarinToneColorizer.detectSyllableTone("mā"))
        assertEquals(2, MandarinToneColorizer.detectSyllableTone("má"))
        assertEquals(3, MandarinToneColorizer.detectSyllableTone("mǎ"))
        assertEquals(4, MandarinToneColorizer.detectSyllableTone("mà"))
        assertEquals(5, MandarinToneColorizer.detectSyllableTone("ma"))

        // Ü tone diacritics
        assertEquals(1, MandarinToneColorizer.detectSyllableTone("jǖ"))
        assertEquals(2, MandarinToneColorizer.detectSyllableTone("lǘ"))
        assertEquals(3, MandarinToneColorizer.detectSyllableTone("nǚ"))
        assertEquals(4, MandarinToneColorizer.detectSyllableTone("lǜ"))

        // Numeric tone notation fallback
        assertEquals(1, MandarinToneColorizer.detectSyllableTone("zhong1"))
        assertEquals(2, MandarinToneColorizer.detectSyllableTone("guo2"))
        assertEquals(3, MandarinToneColorizer.detectSyllableTone("ni3"))
        assertEquals(4, MandarinToneColorizer.detectSyllableTone("hao4"))
        assertEquals(5, MandarinToneColorizer.detectSyllableTone("ma5"))
    }

    @Test
    fun extractTones_parsesSpacesCompoundWordsApostrophesAndBlank() {
        assertEquals(emptyList<Int>(), MandarinToneColorizer.extractTones(""))
        assertEquals(emptyList<Int>(), MandarinToneColorizer.extractTones("   "))
        assertEquals(listOf(3, 3), MandarinToneColorizer.extractTones("nǐ hǎo"))
        assertEquals(listOf(2, 2), MandarinToneColorizer.extractTones("xuéxí"))
        assertEquals(listOf(1, 5), MandarinToneColorizer.extractTones("māma"))
        assertEquals(listOf(1, 1), MandarinToneColorizer.extractTones("Xī'ān"))
        assertEquals(listOf(1, 1, 3, 5), MandarinToneColorizer.extractTones("tīngshuō, zěnme?"))
        assertEquals(listOf(4, 1), MandarinToneColorizer.extractTones("dàngāo"))
        assertEquals(
            listOf("Zhōng", "guó", "cài"),
            MandarinToneColorizer.splitPinyinTokens("Zhōngguócài").filter { it.isSyllable }.map { it.text },
        )
    }

    @Test
    fun splitPinyinTokens_separatesSyllablesAndDelimitersCleanly() {
        val tokens = MandarinToneColorizer.splitPinyinTokens("Xī'ān rén")
        val syllables = tokens.filter { it.isSyllable }.map { it.text }
        val nonSyllables = tokens.filterNot { it.isSyllable }.map { it.text }

        assertEquals(listOf("Xī", "ān", "rén"), syllables)
        assertEquals(listOf("'", " "), nonSyllables)
    }

    @Test
    fun colorForTone_mapsAllFiveTonesUsingPalette() {
        val palette = MandarinToneColorizer.DEFAULT_PALETTE
        assertEquals(palette.tone1, MandarinToneColorizer.colorForTone(1, palette))
        assertEquals(palette.tone2, MandarinToneColorizer.colorForTone(2, palette))
        assertEquals(palette.tone3, MandarinToneColorizer.colorForTone(3, palette))
        assertEquals(palette.tone4, MandarinToneColorizer.colorForTone(4, palette))
        assertEquals(palette.tone5, MandarinToneColorizer.colorForTone(5, palette))
        assertEquals(palette.tone5, MandarinToneColorizer.colorForTone(99, palette))
    }

    @Test
    fun colorizeHelpers_returnPlainTextWhenDisabledOrBlank() {
        val samplePinyin = "nǐ hǎo"
        val sampleHanzi = "你好"

        assertSame(samplePinyin, MandarinToneColorizer.colorizePinyin(samplePinyin, enabled = false))
        assertEquals("", MandarinToneColorizer.colorizePinyin("", enabled = true))

        assertSame(sampleHanzi, MandarinToneColorizer.colorizeHanzi(sampleHanzi, samplePinyin, enabled = false))
        assertSame(sampleHanzi, MandarinToneColorizer.colorizeHanzi(sampleHanzi, "", enabled = true))
        assertEquals("", MandarinToneColorizer.colorizeHanzi("", samplePinyin, enabled = true))
    }
}
