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
                if (hasLetter) {
                    result.addAll(segmentPinyinRun(pinyin, start, i))
                } else {
                    result.add(PinyinToken(slice, start, i, isSyllable = false))
                }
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

    /**
     * Splits a contiguous Pinyin character run into individual syllables with exact offsets
     * into [fullText]. Handles numeric tone boundaries (e.g. "zhong1guo2") and spaceless
     * compound words (e.g. "Zhōngguócài", "xuéxí", "dàngāo").
     */
    private fun segmentPinyinRun(fullText: String, runStart: Int, runEnd: Int): List<PinyinToken> {
        val tokens = ArrayList<PinyinToken>()
        var chunkStart = runStart
        var idx = runStart
        while (idx < runEnd) {
            if (fullText[idx] in '1'..'5') {
                val digitEnd = idx + 1
                val chunkText = fullText.substring(chunkStart, digitEnd)
                if (chunkText.any { it.isLetter() }) {
                    tokens.addAll(segmentLetterChunk(fullText, chunkStart, idx, trailingToneDigit = fullText[idx]))
                } else {
                    tokens.add(PinyinToken(chunkText, chunkStart, digitEnd, isSyllable = false))
                }
                chunkStart = digitEnd
            }
            idx++
        }
        if (chunkStart < runEnd) {
            tokens.addAll(segmentLetterChunk(fullText, chunkStart, runEnd, trailingToneDigit = null))
        }
        return tokens
    }

    private fun segmentLetterChunk(
        fullText: String,
        chunkStart: Int,
        chunkEnd: Int,
        trailingToneDigit: Char?,
    ): List<PinyinToken> {
        val len = chunkEnd - chunkStart
        if (len <= 0) {
            return if (trailingToneDigit != null) {
                listOf(PinyinToken(trailingToneDigit.toString(), chunkStart, chunkEnd + 1, isSyllable = false))
            } else {
                emptyList()
            }
        }

        val baseChars = CharArray(len)
        val hasToneMark = BooleanArray(len)
        for (k in 0 until len) {
            val (base, marked) = normalizePinyinChar(fullText[chunkStart + k])
            baseChars[k] = base
            hasToneMark[k] = marked
        }
        val base = String(baseChars)

        // Prefix count of tone diacritics so each syllable span check runs in O(1).
        val tonePrefix = IntArray(len + 1)
        for (k in 0 until len) {
            tonePrefix[k + 1] = tonePrefix[k] + if (hasToneMark[k]) 1 else 0
        }

        // DP minimizing (syllableCount, zeroInitialCount) for valid full Mandarin splits.
        val inf = Int.MAX_VALUE / 4
        val bestSyllables = IntArray(len + 1) { inf }
        val bestZeroInitials = IntArray(len + 1) { inf }
        val prevIndex = IntArray(len + 1) { -1 }
        bestSyllables[0] = 0
        bestZeroInitials[0] = 0

        for (end in 1..len) {
            val minStart = maxOf(0, end - MAX_SYLLABLE_LENGTH)
            for (pos in minStart until end) {
                if (bestSyllables[pos] >= inf) continue
                val toneCount = tonePrefix[end] - tonePrefix[pos]
                if (toneCount > 1) continue

                val sub = base.substring(pos, end)
                val isValid = sub in VALID_PINYIN_SYLLABLES || (sub == "r" && pos > 0 && end == len)
                if (!isValid) continue

                val nextSyllables = bestSyllables[pos] + 1
                val isZeroInitial = sub[0] in VOWEL_INITIALS
                val nextZeroInitials = bestZeroInitials[pos] + if (isZeroInitial) 1 else 0

                if (nextSyllables < bestSyllables[end] ||
                    (nextSyllables == bestSyllables[end] && nextZeroInitials < bestZeroInitials[end])
                ) {
                    bestSyllables[end] = nextSyllables
                    bestZeroInitials[end] = nextZeroInitials
                    prevIndex[end] = pos
                }
            }
        }

        if (bestSyllables[len] >= inf) {
            val fullEnd = if (trailingToneDigit != null) chunkEnd + 1 else chunkEnd
            return listOf(PinyinToken(fullText.substring(chunkStart, fullEnd), chunkStart, fullEnd, isSyllable = true))
        }

        val ranges = ArrayList<Pair<Int, Int>>()
        var cursor = len
        while (cursor > 0) {
            val p = prevIndex[cursor]
            ranges.add(p to cursor)
            cursor = p
        }
        ranges.reverse()

        val result = ArrayList<PinyinToken>(ranges.size)
        for (i in ranges.indices) {
            val (s, e) = ranges[i]
            val absStart = chunkStart + s
            val absEnd = if (trailingToneDigit != null && i == ranges.lastIndex) {
                chunkStart + e + 1
            } else {
                chunkStart + e
            }
            result.add(PinyinToken(fullText.substring(absStart, absEnd), absStart, absEnd, isSyllable = true))
        }
        return result
    }

    private fun normalizePinyinChar(c: Char): Pair<Char, Boolean> {
        return when (c.lowercaseChar()) {
            'ā', 'á', 'ǎ', 'à' -> 'a' to true
            'ē', 'é', 'ě', 'è' -> 'e' to true
            'ī', 'í', 'ǐ', 'ì' -> 'i' to true
            'ō', 'ó', 'ǒ', 'ò' -> 'o' to true
            'ū', 'ú', 'ǔ', 'ù' -> 'u' to true
            'ǖ', 'ǘ', 'ǚ', 'ǜ' -> 'v' to true
            'ü' -> 'v' to false
            else -> c.lowercaseChar() to false
        }
    }

    private fun isPinyinTokenChar(c: Char): Boolean {
        return c.isLetter() || c in '1'..'5' ||
            c in TONE_1_CHARS || c in TONE_2_CHARS || c in TONE_3_CHARS || c in TONE_4_CHARS ||
            c == 'ü' || c == 'Ü'
    }

    private fun isCjkChar(c: Char): Boolean = c.code in 0x4E00..0x9FFF

    private const val MAX_SYLLABLE_LENGTH = 6
    private val VOWEL_INITIALS = setOf('a', 'e', 'i', 'o', 'u', 'v')

    private val VALID_PINYIN_SYLLABLES: Set<String> = setOf(
        // Zero-initial syllables
        "a", "o", "e", "ai", "ei", "ao", "ou", "an", "en", "ang", "eng", "er",
        // Rare interjections
        "m", "n", "ng", "hm", "hng",
        // b
        "ba", "bo", "bai", "bei", "bao", "ban", "ben", "bang", "beng", "bi", "bie", "biao", "bian", "bin", "bing", "bu",
        // p
        "pa", "po", "pai", "pei", "pao", "pou", "pan", "pen", "pang", "peng", "pi", "pie", "piao", "pian", "pin", "ping", "pu",
        // m
        "ma", "mo", "me", "mai", "mei", "mao", "mou", "man", "men", "mang", "meng", "mi", "mie", "miao", "miu", "mian", "min", "ming", "mu",
        // f
        "fa", "fo", "fei", "fou", "fan", "fen", "fang", "feng", "fu",
        // d
        "da", "de", "dai", "dei", "dao", "dou", "dan", "den", "dang", "deng", "dong", "di", "dia", "die", "diao", "diu", "dian", "ding", "du", "duo", "dui", "duan", "dun",
        // t
        "ta", "te", "tai", "tei", "tao", "tou", "tan", "tang", "teng", "tong", "ti", "tie", "tiao", "tian", "ting", "tu", "tuo", "tui", "tuan", "tun",
        // n
        "na", "ne", "nai", "nei", "nao", "nou", "nan", "nen", "nang", "neng", "nong", "ni", "nie", "niao", "niu", "nian", "nin", "niang", "ning", "nu", "nuo", "nuan", "nun", "nv", "nve",
        // l
        "la", "lo", "le", "lai", "lei", "lao", "lou", "lan", "lang", "leng", "long", "li", "lia", "lie", "liao", "liu", "lian", "lin", "liang", "ling", "lu", "luo", "luan", "lun", "lv", "lve",
        // g
        "ga", "ge", "gai", "gei", "gao", "gou", "gan", "gen", "gang", "geng", "gong", "gu", "gua", "guo", "guai", "gui", "guan", "gun", "guang",
        // k
        "ka", "ke", "kai", "kei", "kao", "kou", "kan", "ken", "kang", "keng", "kong", "ku", "kua", "kuo", "kuai", "kui", "kuan", "kun", "kuang",
        // h
        "ha", "he", "hai", "hei", "hao", "hou", "han", "hen", "hang", "heng", "hong", "hu", "hua", "huo", "huai", "hui", "huan", "hun", "huang",
        // j
        "ji", "jia", "jie", "jiao", "jiu", "jian", "jin", "jiang", "jing", "jiong", "ju", "jue", "juan", "jun",
        // q
        "qi", "qia", "qie", "qiao", "qiu", "qian", "qin", "qiang", "qing", "qiong", "qu", "que", "quan", "qun",
        // x
        "xi", "xia", "xie", "xiao", "xiu", "xian", "xin", "xiang", "xing", "xiong", "xu", "xue", "xuan", "xun",
        // zh
        "zha", "zhe", "zhi", "zhai", "zhei", "zhao", "zhou", "zhan", "zhen", "zhang", "zheng", "zhong", "zhu", "zhua", "zhuo", "zhuai", "zhui", "zhuan", "zhun", "zhuang",
        // ch
        "cha", "che", "chi", "chai", "chao", "chou", "chan", "chen", "chang", "cheng", "chong", "chu", "chua", "chuo", "chuai", "chui", "chuan", "chun", "chuang",
        // sh
        "sha", "she", "shi", "shai", "shei", "shao", "shou", "shan", "shen", "shang", "sheng", "shu", "shua", "shuo", "shuai", "shui", "shuan", "shun", "shuang",
        // r
        "re", "ri", "rao", "rou", "ran", "ren", "rang", "reng", "rong", "ru", "rua", "ruo", "rui", "ruan", "run",
        // z
        "za", "ze", "zi", "zai", "zei", "zao", "zou", "zan", "zen", "zang", "zeng", "zong", "zu", "zuo", "zui", "zuan", "zun",
        // c
        "ca", "ce", "ci", "cai", "cao", "cou", "can", "cen", "cang", "ceng", "cong", "cu", "cuo", "cui", "cuan", "cun",
        // s
        "sa", "se", "si", "sai", "sao", "sou", "san", "sen", "sang", "seng", "song", "su", "suo", "sui", "suan", "sun",
        // y
        "ya", "yo", "ye", "yai", "yao", "you", "yan", "yin", "yang", "ying", "yong", "yi", "yu", "yue", "yuan", "yun",
        // w
        "wa", "wo", "wai", "wei", "wan", "wen", "wang", "weng", "wu",
    )

    data class PinyinToken(
        val text: String,
        val start: Int,
        val end: Int,
        val isSyllable: Boolean,
    )
}
