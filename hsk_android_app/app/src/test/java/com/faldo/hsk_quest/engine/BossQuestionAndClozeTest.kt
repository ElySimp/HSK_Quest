package com.faldo.hsk_quest.engine

import com.faldo.hsk_quest.data.local.BossListeningLine
import com.faldo.hsk_quest.data.local.BossListeningStory
import com.faldo.hsk_quest.data.local.BossSpeakingPrompt
import com.faldo.hsk_quest.data.local.ClozeJsonEntry
import com.faldo.hsk_quest.data.model.HskTerm
import com.faldo.hsk_quest.data.model.MonsterType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BossQuestionAndClozeTest {

    private fun sampleTerms(): List<HskTerm> = listOf(
        HskTerm(1, "苹果", "蘋果", "píngguǒ", "apple", "名", frequency = 5000, handwritten = true),
        HskTerm(2, "红", "紅", "hóng", "red", "形", frequency = 4000, handwritten = true),
        HskTerm(3, "甜", "甜", "tián", "sweet", "形", frequency = 3500, handwritten = true),
        HskTerm(4, "茶", "茶", "chá", "tea", "名", frequency = 4500, handwritten = true),
        HskTerm(5, "书", "書", "shū", "book", "名", frequency = 6000, handwritten = true),
        HskTerm(6, "火车", "火車", "huǒchē", "train", "名", frequency = 3200, handwritten = true),
        HskTerm(7, "猫", "貓", "māo", "cat", "名", frequency = 3000, handwritten = true),
        HskTerm(8, "买", "買", "mǎi", "to buy", "动", frequency = 5500, handwritten = true),
        HskTerm(9, "大", "大", "dà", "big", "形", frequency = 7000, handwritten = true),
        HskTerm(10, "水", "水", "shuǐ", "water", "名", frequency = 6500, handwritten = true),
    )

    private fun applePrompt(): BossSpeakingPrompt = BossSpeakingPrompt(
        id = "bs_apple_sweet",
        level = 1,
        sceneKey = "ic_scene_apple",
        topicTitle = "Sweet Apple",
        promptInstruction = "Speak 1 Mandarin sentence using '甜'.",
        requiredWord = "甜",
        requiredPinyin = "tián",
        requiredMeaning = "sweet",
        topicKeywords = listOf("苹果", "水果", "吃", "喜欢", "买"),
        minChars = 4,
        sampleSentence = "这个红苹果很甜。",
        samplePinyin = "Zhège hóng píngguǒ hěn tián.",
        sampleEnglish = "This red apple is very sweet.",
    )

    @Test
    fun deckManager_separatesEliteAndBossModalities() {
        val deck = QuestionDeckManager()
        val eliteTypes = (0 until 20).map { deck.nextQuestionType(MonsterType.ELITE, allowSpeaking = true) }.toSet()
        val bossTypes = (0 until 20).map { deck.nextQuestionType(MonsterType.BOSS, allowSpeaking = true) }.toSet()

        assertTrue(QuestionType.SPEAKING_CHALLENGE in eliteTypes)
        assertFalse(QuestionType.BOSS_SPEAKING_SENTENCE in eliteTypes)
        assertTrue(
            QuestionType.LISTENING_TO_HANZI in eliteTypes || QuestionType.LISTENING_TO_ENGLISH in eliteTypes
        )

        assertTrue(QuestionType.BOSS_SPEAKING_SENTENCE in bossTypes)
        assertTrue(QuestionType.BOSS_LISTENING_COMPREHENSION in bossTypes)
        assertFalse(QuestionType.SPEAKING_CHALLENGE in bossTypes)
        assertFalse(QuestionType.LISTENING_TO_HANZI in bossTypes)

        val mutedBossTypes = (0 until 20).map { deck.nextQuestionType(MonsterType.BOSS, allowSpeaking = false) }
        assertTrue(mutedBossTypes.none { it.isSpeaking })
        assertTrue(mutedBossTypes.any { it == QuestionType.BOSS_LISTENING_COMPREHENSION })
    }

    @Test
    fun catScheduler_routesBossToBossModalitiesAndPreservesSlotIds() {
        val scorer = CatBatchScorer { b, _ -> FloatArray(b * 2) { 0.5f } }
        val scheduler = TfliteCatQuestionScheduler(scorer = scorer, random = Random(9))

        assertEquals(
            TfliteCatQuestionScheduler.MODALITY_LISTENING,
            TfliteCatQuestionScheduler.modalityIdFor(QuestionType.BOSS_LISTENING_COMPREHENSION),
        )
        assertEquals(
            TfliteCatQuestionScheduler.MODALITY_SPEAKING,
            TfliteCatQuestionScheduler.modalityIdFor(QuestionType.BOSS_SPEAKING_SENTENCE),
        )

        scheduler.setModalitySkillEstimateForTest("u", 1, TfliteCatQuestionScheduler.MODALITY_SPEAKING, 0.10f)
        scheduler.setModalitySkillEstimateForTest("u", 1, TfliteCatQuestionScheduler.MODALITY_LISTENING, 0.85f)
        scheduler.setModalitySkillEstimateForTest("u", 1, TfliteCatQuestionScheduler.MODALITY_CLOZE, 0.85f)
        scheduler.setModalitySkillEstimateForTest("u", 1, TfliteCatQuestionScheduler.MODALITY_WRITING, 0.85f)

        val bossDraws = (0 until 25).map {
            scheduler.selectNextQuestionType("u", 1, MonsterType.BOSS, allowSpeaking = true)
        }
        assertTrue(bossDraws.any { it == QuestionType.BOSS_SPEAKING_SENTENCE })
        assertTrue(bossDraws.none { it == QuestionType.SPEAKING_CHALLENGE })
    }

    @Test
    fun clozeCuratedDistractors_samplesThreeUniqueFromLargerPool() {
        val terms = listOf(
            HskTerm(1, "苹果", "蘋果", "píngguǒ", "apple", "名", frequency = 5000, handwritten = true),
            HskTerm(2, "红", "紅", "hóng", "red", "形", frequency = 4000, handwritten = true),
            HskTerm(3, "甜", "甜", "tián", "sweet", "形", frequency = 3500, handwritten = true),
            HskTerm(4, "茶", "茶", "chá", "tea", "名", frequency = 4500, handwritten = true),
            HskTerm(5, "书", "書", "shū", "book", "名", frequency = 6000, handwritten = true),
            HskTerm(6, "火车", "火車", "huǒchē", "train", "名", frequency = 3200, handwritten = true),
            HskTerm(7, "猫", "貓", "māo", "cat", "名", frequency = 3000, handwritten = true),
            HskTerm(8, "买", "買", "mǎi", "to buy", "动", frequency = 5500, handwritten = true),
            HskTerm(9, "大", "大", "dà", "big", "形", frequency = 7000, handwritten = true),
            HskTerm(10, "水", "水", "shuǐ", "water", "名", frequency = 6500, handwritten = true),
        )
        val curatedPool = listOf("茶", "书", "火车", "猫", "买", "大")
        val clozeByTarget = mapOf(
            "苹果" to curatedPool,
            "红" to curatedPool,
            "甜" to curatedPool,
            "水" to curatedPool,
        )
        val clozeMap = clozeByTarget.mapValues { (target, pool) ->
            listOf(
                ClozeJsonEntry(
                    target = target,
                    sentence = "请看这个 [ ___ ]。",
                    pinyin = "Qǐng kàn zhège [ ___ ].",
                    slot = "OTHER",
                    distractors = pool,
                    englishHint = "Look at this.",
                ),
            )
        }

        val sampledDistractorSets = mutableSetOf<Set<String>>()
        for (i in 0 until 20) {
            val deck = QuestionDeckManager()
            val q = generateClozeQuestionForTest(terms, clozeMap, deck)
            if (q != null && q.type == QuestionType.CLOZE_SENTENCE) {
                assertEquals(4, q.options.size)
                assertEquals(4, q.options.distinct().size)
                assertTrue(q.options[q.correctIndex] in clozeByTarget.keys)
                val wrong = q.options.filterIndexed { idx, _ -> idx != q.correctIndex }.toSet()
                assertTrue(wrong.all { it in curatedPool })
                sampledDistractorSets += wrong
            }
        }
        assertTrue("Expected randomized 3-of-6 curated distractor sets across draws", sampledDistractorSets.size >= 2)
    }

    private fun generateClozeQuestionForTest(
        terms: List<HskTerm>,
        clozeMap: Map<String, List<ClozeJsonEntry>>,
        deck: QuestionDeckManager,
    ): BattleQuestion? {
        for (attempt in 0 until 25) {
            val q = QuestionGenerator.generateQuestion(
                terms = terms,
                monsterType = MonsterType.ELITE,
                allowSpeaking = false,
                deckManager = deck,
                areaId = 1,
                levelClozeMap = clozeMap,
            )
            if (q?.type == QuestionType.CLOZE_SENTENCE) return q
        }
        return null
    }

    @Test
    fun bossSpeakingOfflineEvaluator_validatesRequiredWordLengthTopicAndRepeat() {
        val prompt = applePrompt()

        val exact = QuestionGenerator.evaluateBossSentenceOffline(
            candidates = listOf("这个苹果很甜。"),
            prompt = prompt,
        )
        assertEquals(SpeechGrade.EXACT_MATCH, exact.grade)

        val lenient = QuestionGenerator.evaluateBossSentenceOffline(
            candidates = listOf("很甜很好看吗"),
            prompt = prompt,
        )
        assertEquals(SpeechGrade.TONE_LENIENT_MATCH, lenient.grade)

        val missingWord = QuestionGenerator.evaluateBossSentenceOffline(
            candidates = listOf("我喜欢吃大苹果。"),
            prompt = prompt,
        )
        assertEquals(SpeechGrade.NO_MATCH, missingWord.grade)

        val repetitiveSpam = QuestionGenerator.evaluateBossSentenceOffline(
            candidates = listOf("甜甜甜甜"),
            prompt = prompt,
        )
        assertEquals(SpeechGrade.NO_MATCH, repetitiveSpam.grade)

        val duplicate = QuestionGenerator.evaluateBossSentenceOffline(
            candidates = listOf("这个苹果很甜。"),
            prompt = prompt,
            previouslySpokenNormalized = setOf(QuestionGenerator.normalizeSentenceKey("这个苹果很甜。")),
        )
        assertEquals(SpeechGrade.NO_MATCH, duplicate.grade)
    }

    @Test
    fun bossListeningQuestion_shufflesThreeUniqueDistractorsWithCorrectOption() {
        val story = BossListeningStory(
            id = "bl_test_1",
            level = 1,
            targetHanzi = "苹果",
            format = "dialogue",
            lines = listOf(
                BossListeningLine("A", "你想买什么水果？", "Nǐ xiǎng mǎi shénme shuǐguǒ?"),
                BossListeningLine("B", "我想买五个苹果。", "Wǒ xiǎng mǎi wǔ gè píngguǒ."),
            ),
            questionEnglish = "What does Speaker B want to buy?",
            correctOption = "Five apples",
            distractorPool = listOf("Three cups of tea", "Two books", "One cat", "A train ticket"),
            englishSummary = "B wants five apples.",
        )

        val q = QuestionGenerator.generateQuestion(
            terms = sampleTerms(),
            monsterType = MonsterType.BOSS,
            allowSpeaking = false,
            bossListeningStories = listOf(story),
        )
        // Generate until Boss Listening is drawn (or assert directly when drawn)
        var drawn: BattleQuestion? = q?.takeIf { it.type == QuestionType.BOSS_LISTENING_COMPREHENSION }
        var guard = 0
        while (drawn == null && guard < 30) {
            val candidate = QuestionGenerator.generateQuestion(
                terms = sampleTerms(),
                monsterType = MonsterType.BOSS,
                allowSpeaking = false,
                bossListeningStories = listOf(story),
            )
            if (candidate?.type == QuestionType.BOSS_LISTENING_COMPREHENSION) {
                drawn = candidate
            }
            guard++
        }
        assertNotNull(drawn)
        assertEquals(4, drawn!!.options.size)
        assertEquals(4, drawn.options.distinct().size)
        assertEquals("Five apples", drawn.options[drawn.correctIndex])
        assertEquals("What does Speaker B want to buy?", drawn.prompt)
    }
}
