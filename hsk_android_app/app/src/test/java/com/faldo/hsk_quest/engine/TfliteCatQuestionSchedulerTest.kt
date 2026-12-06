package com.faldo.hsk_quest.engine

import com.faldo.hsk_quest.data.local.entity.VocabMasteryEntity
import com.faldo.hsk_quest.data.model.HskTerm
import com.faldo.hsk_quest.data.model.MonsterType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln
import kotlin.random.Random

class TfliteCatQuestionSchedulerTest {

    private fun term(
        hanzi: String,
        pinyin: String = "ma1",
        english: String = "meaning_$hanzi",
        freq: Long = 100L,
        handwritten: Boolean = true,
    ): HskTerm = HskTerm(
        number = 1,
        simplified = hanzi,
        traditional = hanzi,
        pinyin = pinyin,
        english = english,
        partOfSpeech = "名",
        frequency = freq,
        handwritten = handwritten,
    )

    @Test
    fun computeItemDifficulties_matchesNotebookFormula() {
        val hsk1Terms = listOf(
            term("一", freq = 10_000L),
            term("计算机", freq = 10L),
        )
        val diffs1 = TfliteCatQuestionScheduler.computeItemDifficulties(1, hsk1Terms)
        // levelBase=0, freqPct=0 for top freq, charLen=1 -> 0.10
        assertEquals(0.10f, diffs1.getValue("一"), 1e-4f)
        // levelBase=0, freqPct=1.0, charLen=3 -> 0.10 + 0.26 + 0.08*(2/3) = 0.41333
        assertEquals(0.4133f, diffs1.getValue("计算机"), 1e-3f)

        val hsk7Terms = listOf(
            term("好", freq = 5_000L),
            term("不可思议", freq = 1L),
        )
        val diffs7 = TfliteCatQuestionScheduler.computeItemDifficulties(7, hsk7Terms)
        // levelBase=1, freqPct=1.0, charLen=4 -> min(0.96, 0.10 + 0.56 + 0.26 + 0.08) = 0.96
        assertEquals(0.96f, diffs7.getValue("不可思议"), 1e-4f)
    }

    @Test
    fun buildFeatureRow_appliesScalingAndUnseenDefaults() {
        val meta = CatModelMeta()
        val unseen = TfliteCatQuestionScheduler.buildFeatureRow(
            wrongCount = 0,
            correctCount = 0,
            streak = 0,
            masteryScore = 50f,
            hoursSinceSeen = 10.0,
            itemDifficulty = 0.42f,
            charLen = 2,
            lastLatencyMs = 12_500f,
            modalitySkillEst = 0.70f,
            modalityId = TfliteCatQuestionScheduler.MODALITY_SPEAKING,
            turnsSinceSeen = 0,
            userRollingAcc = 0.70f,
            meta = meta,
        )
        assertEquals(12, unseen.size)
        assertEquals(0.0f, unseen[0], 1e-5f)
        assertEquals(0.0f, unseen[1], 1e-5f)
        assertEquals(0.0f, unseen[2], 1e-5f)
        assertEquals(0.50f, unseen[3], 1e-5f)
        assertEquals(0.0f, unseen[4], 1e-5f)
        assertEquals(0.42f, unseen[5], 1e-5f)
        assertEquals(0.50f, unseen[6], 1e-5f)
        assertEquals(0.50f, unseen[7], 1e-5f)
        assertEquals(0.70f, unseen[8], 1e-5f)
        assertEquals(1.0f, unseen[9], 1e-5f)
        assertEquals(1.0f, unseen[10], 1e-5f)
        assertEquals(0.70f, unseen[11], 1e-5f)

        val seen = TfliteCatQuestionScheduler.buildFeatureRow(
            wrongCount = 3,
            correctCount = 5,
            streak = 4,
            masteryScore = 80f,
            hoursSinceSeen = 24.0,
            itemDifficulty = 0.60f,
            charLen = 3,
            lastLatencyMs = 5_000f,
            modalitySkillEst = 0.85f,
            modalityId = TfliteCatQuestionScheduler.MODALITY_READING,
            turnsSinceSeen = 6,
            userRollingAcc = 0.82f,
            meta = meta,
        )
        assertEquals((ln(4.0) / meta.featureScaling.wrongCountLog1pDenom).toFloat(), seen[0], 1e-4f)
        assertEquals((ln(6.0) / meta.featureScaling.correctCountLog1pDenom).toFloat(), seen[1], 1e-4f)
        assertEquals(0.40f, seen[2], 1e-5f)
        assertEquals(0.80f, seen[3], 1e-5f)
        assertEquals((ln(25.0) / meta.featureScaling.hoursLog1pDenom).toFloat(), seen[4], 1e-4f)
        assertEquals(0.60f, seen[5], 1e-5f)
        assertEquals(0.75f, seen[6], 1e-5f)
        assertEquals(0.20f, seen[7], 1e-5f)
        assertEquals(0.85f, seen[8], 1e-5f)
        assertEquals(0.0f, seen[9], 1e-5f)
        assertEquals(0.20f, seen[10], 1e-5f)
        assertEquals(0.82f, seen[11], 1e-5f)
    }

    @Test
    fun selectNextTarget_prefersFlowZoneTarget725() {
        val terms = listOf(
            term("难词", freq = 10L),
            term("适中", freq = 500L),
            term("太易", freq = 10_000L),
        )
        // Difficulty ordering: 难词 (highest diff) vs 适中 (middle) vs 太易 (lowest diff)
        val diffs = TfliteCatQuestionScheduler.computeItemDifficulties(1, terms)
        val scorer = CatBatchScorer { batchSize, features ->
            FloatArray(batchSize * 2).also { out ->
                for (i in 0 until batchSize) {
                    val diff = features[i * 12 + 5]
                    val p = when {
                        kotlin.math.abs(diff - diffs.getValue("适中")) < 1e-3f -> 0.725f
                        kotlin.math.abs(diff - diffs.getValue("难词")) < 1e-3f -> 0.30f
                        else -> 0.96f
                    }
                    out[i * 2] = p
                    out[i * 2 + 1] = 0.50f
                }
            }
        }
        val scheduler = TfliteCatQuestionScheduler(scorer = scorer, random = Random(42))
        val decision = scheduler.selectNextTarget(
            username = "tester",
            areaId = 1,
            terms = terms,
            questionType = QuestionType.HANZI_TO_ENGLISH,
        )
        assertNotNull(decision)
        assertEquals("适中", decision!!.term.simplified)
    }

    @Test
    fun selectNextTarget_enforcesWrongAndCorrectCooldownsAndHourlyUnlock() {
        var nowMs = 1_000_000_000L
        val words = (0 until 16).map { idx -> term("词$idx", freq = (1000 - idx * 50).toLong()) }
        val diffs = TfliteCatQuestionScheduler.computeItemDifficulties(1, words)
        val targetDiff = diffs.getValue("词0")

        val scorer = CatBatchScorer { batchSize, features ->
            FloatArray(batchSize * 2).also { out ->
                for (i in 0 until batchSize) {
                    val diff = features[i * 12 + 5]
                    val isWord0 = kotlin.math.abs(diff - targetDiff) < 1e-3f
                    out[i * 2] = if (isWord0) 0.725f else 0.15f
                    out[i * 2 + 1] = 0.50f
                }
            }
        }
        val scheduler = TfliteCatQuestionScheduler(
            scorer = scorer,
            random = Random(7),
            clockMs = { nowMs },
        )

        // 1. Wrong answer on "词0" at turn 0 -> blocked while tGap < 3
        scheduler.recordOutcome("u1", 1, "词0", QuestionType.HANZI_TO_ENGLISH, isCorrect = false, latencyMs = 4000L)
        scheduler.recordOutcome("u1", 1, "词1", QuestionType.HANZI_TO_ENGLISH, isCorrect = true, latencyMs = 2500L)

        val earlyPick = scheduler.selectNextTarget("u1", 1, words, QuestionType.HANZI_TO_ENGLISH)
        assertNotNull(earlyPick)
        assertTrue("词0 should still be on wrong cooldown (<3 turns)", earlyPick!!.term.simplified != "词0")

        // Advance turns past wrongCooldownTurns (=3) and flush recentWords cap (=4)
        scheduler.recordOutcome("u1", 1, "词2", QuestionType.HANZI_TO_ENGLISH, isCorrect = true, latencyMs = 2500L)
        val dueMissedPick = scheduler.selectNextTarget("u1", 1, words, QuestionType.HANZI_TO_ENGLISH)
        assertEquals("词0", dueMissedPick!!.term.simplified)

        // 2. Now answer "词0" correctly -> blocked for 15 turns within the same hour
        scheduler.recordOutcome("u1", 1, "词0", QuestionType.HANZI_TO_ENGLISH, isCorrect = true, latencyMs = 2000L)
        for (k in 3..7) {
            scheduler.recordOutcome("u1", 1, "词$k", QuestionType.HANZI_TO_ENGLISH, isCorrect = true, latencyMs = 2000L)
            scheduler.selectNextTarget("u1", 1, words, QuestionType.HANZI_TO_ENGLISH)
        }
        val sameHourPick = scheduler.selectNextTarget("u1", 1, words, QuestionType.HANZI_TO_ENGLISH)
        assertTrue("词0 should stay cooled down within <15 turns in same session", sameHourPick!!.term.simplified != "词0")

        // 3. Advance clock by 2 hours (>= 1h spaced gap) -> "词0" unlocks immediately
        nowMs += 2 * 3_600_000L
        val spacedUnlockPick = scheduler.selectNextTarget("u1", 1, words, QuestionType.HANZI_TO_ENGLISH)
        assertEquals("词0", spacedUnlockPick!!.term.simplified)
    }

    @Test
    fun selectNextTarget_boostsOverdueReviewWhenDtOverHlExceedsThreshold() {
        var nowMs = 1_000_000_000L
        val terms = (0 until 8).map { idx -> term("字$idx", freq = 500L) }
        // Equal predicted recall (0.725) and very short half-life (hHatNorm=0 -> 1h) for all candidates.
        val scorer = CatBatchScorer { batchSize, _ ->
            FloatArray(batchSize * 2).also { out ->
                for (i in 0 until batchSize) {
                    out[i * 2] = 0.725f
                    out[i * 2 + 1] = 0.0f
                }
            }
        }
        val scheduler = TfliteCatQuestionScheduler(
            scorer = scorer,
            random = Random(99),
            clockMs = { nowMs },
        )

        val overdueMastery = mapOf(
            "字0" to VocabMasteryEntity(
                username = "u2",
                hskLevel = 1,
                hanzi = "字0",
                pinyin = "zi4",
                english = "character",
                wrongCount = 0,
                correctCount = 2,
                correctStreak = 2,
                masteryScore = 80,
                updatedAt = nowMs - (4 * 3_600_000L), // 4h ago vs 1h half-life -> dt/HL = 4.0 >= 0.35
            )
        )

        val pick = scheduler.selectNextTarget(
            username = "u2",
            areaId = 1,
            terms = terms,
            questionType = QuestionType.ENGLISH_TO_HANZI,
            masteryByHanzi = overdueMastery,
        )
        assertNotNull(pick)
        assertEquals("字0", pick!!.term.simplified)
    }

    @Test
    fun selectNextQuestionType_favorsWeakestModalityOnEliteAndReadingOnNormal() {
        val scorer = CatBatchScorer { b, _ -> FloatArray(b * 2) { 0.5f } }
        val scheduler = TfliteCatQuestionScheduler(scorer = scorer, random = Random(123))

        for (i in 0 until 10) {
            val normalType = scheduler.selectNextQuestionType("u3", 1, MonsterType.NORMAL, allowSpeaking = true)
            assertTrue(
                normalType == QuestionType.ENGLISH_TO_HANZI ||
                    normalType == QuestionType.HANZI_TO_PINYIN ||
                    normalType == QuestionType.HANZI_TO_ENGLISH
            )
        }

        scheduler.setModalitySkillEstimateForTest("u3", 1, TfliteCatQuestionScheduler.MODALITY_CLOZE, 0.84f)
        scheduler.setModalitySkillEstimateForTest("u3", 1, TfliteCatQuestionScheduler.MODALITY_LISTENING, 0.84f)
        scheduler.setModalitySkillEstimateForTest("u3", 1, TfliteCatQuestionScheduler.MODALITY_SPEAKING, 0.84f)
        scheduler.setModalitySkillEstimateForTest("u3", 1, TfliteCatQuestionScheduler.MODALITY_WRITING, 0.15f)

        var writingCount = 0
        for (i in 0 until 30) {
            val t = scheduler.selectNextQuestionType("u3", 1, MonsterType.ELITE, allowSpeaking = true)
            if (t == QuestionType.WRITING_CHALLENGE) writingCount++
        }
        assertTrue("Expected weakest modality (Writing) to dominate Elite draws, got $writingCount/30", writingCount >= 12)

        for (i in 0 until 20) {
            val muted = scheduler.selectNextQuestionType("u3", 1, MonsterType.BOSS, allowSpeaking = false)
            assertTrue(!muted.isSpeaking)
        }
    }

    @Test
    fun generateQuestion_dispatchesToCatSchedulerAndFallsBackOnNaN() {
        val terms = listOf(
            term("一", pinyin = "yi1", english = "one", freq = 10_000L),
            term("二", pinyin = "er4", english = "two", freq = 5_000L),
            term("三", pinyin = "san1", english = "three", freq = 1_000L),
            term("四", pinyin = "si4", english = "four", freq = 100L),
            term("五", pinyin = "wu3", english = "five", freq = 10L),
        )
        val diffs = TfliteCatQuestionScheduler.computeItemDifficulties(1, terms)
        val targetDiff = diffs.getValue("三")
        val catScorer = CatBatchScorer { batchSize, features ->
            FloatArray(batchSize * 2).also { out ->
                for (i in 0 until batchSize) {
                    val diff = features[i * 12 + 5]
                    out[i * 2] = if (kotlin.math.abs(diff - targetDiff) < 1e-3f) 0.725f else 0.10f
                    out[i * 2 + 1] = 0.50f
                }
            }
        }
        val scheduler = TfliteCatQuestionScheduler(scorer = catScorer, random = Random(5))
        val mlQuestion = QuestionGenerator.generateQuestion(
            terms = terms,
            monsterType = MonsterType.NORMAL,
            allowSpeaking = true,
            username = "u4",
            areaId = 1,
            engineMode = QuestionEngineMode.ML_CAT,
            catScheduler = scheduler,
        )
        assertNotNull(mlQuestion)
        assertEquals("三", mlQuestion!!.targetTerm.simplified)

        // Fallback verification when scorer emits NaN
        val nanScheduler = TfliteCatQuestionScheduler(
            scorer = CatBatchScorer { batchSize, _ -> FloatArray(batchSize * 2) { Float.NaN } },
            random = Random(5),
        )
        assertNull(nanScheduler.selectNextTarget("u4", 1, terms, QuestionType.HANZI_TO_ENGLISH))

        val fallbackQuestion = QuestionGenerator.generateQuestion(
            terms = terms,
            monsterType = MonsterType.NORMAL,
            allowSpeaking = true,
            deckManager = QuestionDeckManager(),
            username = "u4",
            areaId = 1,
            engineMode = QuestionEngineMode.ML_CAT,
            catScheduler = nanScheduler,
        )
        assertNotNull(fallbackQuestion)
    }
}
