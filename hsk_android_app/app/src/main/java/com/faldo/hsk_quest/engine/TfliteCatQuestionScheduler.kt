package com.faldo.hsk_quest.engine

import android.content.Context
import android.content.SharedPreferences
import com.faldo.hsk_quest.data.local.entity.VocabMasteryEntity
import com.faldo.hsk_quest.data.model.HskTerm
import com.faldo.hsk_quest.data.model.MonsterType
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.exp
import kotlin.math.expm1
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

data class CatUnseenDefaults(
    @SerializedName("mastery_norm") val masteryNorm: Float = 0.50f,
    @SerializedName("hours_since_seen_norm") val hoursSinceSeenNorm: Float = 0.0f,
    @SerializedName("last_latency_norm") val lastLatencyNorm: Float = 0.50f,
    @SerializedName("modality_skill_est") val modalitySkillEst: Float = 0.70f,
    @SerializedName("turns_since_seen_norm") val turnsSinceSeenNorm: Float = 1.0f,
    @SerializedName("user_rolling_acc") val userRollingAcc: Float = 0.70f,
)

data class CatFeatureScaling(
    @SerializedName("wrong_count_log1p_denom") val wrongCountLog1pDenom: Float = 3.044522f,
    @SerializedName("correct_count_log1p_denom") val correctCountLog1pDenom: Float = 3.433987f,
    @SerializedName("streak_max") val streakMax: Float = 10.0f,
    @SerializedName("mastery_max") val masteryMax: Float = 100.0f,
    @SerializedName("hours_log1p_denom") val hoursLog1pDenom: Float = 6.580639f,
    @SerializedName("latency_max_ms") val latencyMaxMs: Float = 25000.0f,
    @SerializedName("turns_max") val turnsMax: Float = 30.0f,
    @SerializedName("unseen_defaults") val unseenDefaults: CatUnseenDefaults = CatUnseenDefaults(),
)

data class CatSchedulingPolicy(
    @SerializedName("candidate_pool_size") val candidatePoolSize: Int = 64,
    @SerializedName("flow_target_p") val flowTargetP: Float = 0.725f,
    @SerializedName("flow_sigma") val flowSigma: Float = 0.14f,
    @SerializedName("wrong_cooldown_turns") val wrongCooldownTurns: Int = 3,
    @SerializedName("correct_cooldown_turns") val correctCooldownTurns: Int = 15,
    @SerializedName("min_review_ratio_dt_over_hl") val minReviewRatioDtOverHl: Float = 0.35f,
)

data class CatModelMeta(
    @SerializedName("model_name") val modelName: String = "HSK_CAT_HalfLife_Scheduler",
    @SerializedName("version") val version: String = "1.0.0",
    @SerializedName("num_features") val numFeatures: Int = DEFAULT_NUM_FEATURES,
    @SerializedName("feature_scaling") val featureScaling: CatFeatureScaling = CatFeatureScaling(),
    @SerializedName("modality_open_ended") val modalityOpenEnded: List<Int> = listOf(0, 1, 0, 1, 1),
    @SerializedName("scheduling_policy") val schedulingPolicy: CatSchedulingPolicy = CatSchedulingPolicy(),
) {
    companion object {
        const val DEFAULT_NUM_FEATURES = 12
    }
}

data class CatScheduleDecision(
    val term: HskTerm,
    val predictedRecall: Float,
    val predictedHalfLifeHours: Float,
    val utility: Double,
    val inferenceLatencyMs: Long = 0L,
)

fun interface CatBatchScorer {
    /**
     * Scores [batchSize] rows of [NUM_FEATURES] floats and returns flattened
     * `[p_recall_0, half_life_norm_0, p_recall_1, half_life_norm_1, ...]`, or null on failure.
     */
    fun scoreBatch(batchSize: Int, features: FloatArray): FloatArray?
}

internal class TfliteCatBatchScorer(
    private val interpreter: Interpreter,
    private val numFeatures: Int = TfliteCatQuestionScheduler.NUM_FEATURES,
) : CatBatchScorer {

    private val interpreterLock = Any()
    private var allocatedBatchSize: Int = -1
    private var inputBuffer: ByteBuffer? = null
    private var outputArray: Array<FloatArray>? = null

    @Volatile
    private var closed: Boolean = false

    val isActive: Boolean
        get() = !closed

    override fun scoreBatch(batchSize: Int, features: FloatArray): FloatArray? {
        if (closed || batchSize <= 0 || features.size != batchSize * numFeatures) return null
        return synchronized(interpreterLock) {
            if (closed) return@synchronized null
            try {
                if (allocatedBatchSize != batchSize) {
                    interpreter.resizeInput(0, intArrayOf(batchSize, numFeatures))
                    interpreter.allocateTensors()
                    inputBuffer = ByteBuffer
                        .allocateDirect(batchSize * numFeatures * 4)
                        .order(ByteOrder.nativeOrder())
                    outputArray = Array(batchSize) { FloatArray(NUM_OUTPUTS) }
                    allocatedBatchSize = batchSize
                }
                val buf = inputBuffer ?: return@synchronized null
                val out = outputArray ?: return@synchronized null
                buf.rewind()
                for (v in features) {
                    buf.putFloat(v)
                }
                buf.rewind()
                interpreter.run(buf, out)

                val flat = FloatArray(batchSize * NUM_OUTPUTS)
                for (i in 0 until batchSize) {
                    val p = out[i][0]
                    val h = out[i][1]
                    if (!p.isFinite() || !h.isFinite()) return@synchronized null
                    flat[i * NUM_OUTPUTS] = p
                    flat[i * NUM_OUTPUTS + 1] = h
                }
                flat
            } catch (_: Throwable) {
                null
            }
        }
    }

    fun close() {
        synchronized(interpreterLock) {
            if (!closed) {
                closed = true
                runCatching { interpreter.close() }
                inputBuffer = null
                outputArray = null
            }
        }
    }

    companion object {
        private const val NUM_OUTPUTS = 2
    }
}

/**
 * On-device Adaptive CAT & Half-Life Recall Scheduler (Engine B) backed by
 * `assets/ml/cat_scheduler.tflite` and `assets/ml/cat_model_meta.json`.
 */
class TfliteCatQuestionScheduler internal constructor(
    private val scorer: CatBatchScorer,
    val meta: CatModelMeta = CatModelMeta(),
    private val prefs: SharedPreferences? = null,
    private val random: Random = Random.Default,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {

    private data class CatWordTelemetry(
        var wrongCount: Int = 0,
        var correctCount: Int = 0,
        var streak: Int = 0,
        var masteryScore: Float = 50.0f,
        var lastSeenAtMs: Long = -1L,
        var lastLatencyMs: Float = 12500.0f,
        var lastSeenTurn: Int = -999,
        var lastOutcomeCorrect: Boolean? = null,
    )

    private data class CatAreaState(
        val words: MutableMap<String, CatWordTelemetry> = mutableMapOf(),
        var modSkillEma: FloatArray = floatArrayOf(0.70f, 0.70f, 0.70f, 0.70f, 0.70f),
        var userAccEma: Float = 0.70f,
        var currentTurn: Int = 0,
        var lastWord: String? = null,
        val recentWords: MutableList<String> = mutableListOf(),
        val recentMods: MutableList<Int> = mutableListOf(),
        var lastReadingTypeName: String? = null,
        var lastListeningTypeName: String? = null,
    )

    private val lock = Any()
    private val gson = Gson()
    private val areaCache = ConcurrentHashMap<String, CatAreaState>()

    val isReady: Boolean
        get() = (scorer as? TfliteCatBatchScorer)?.isActive ?: true

    fun selectNextQuestionType(
        username: String,
        areaId: Int,
        monsterType: MonsterType,
        allowSpeaking: Boolean,
    ): QuestionType = synchronized(lock) {
        val stateKey = areaKey(username, areaId)
        val state = loadAreaState(stateKey)

        if (monsterType == MonsterType.NORMAL) {
            val candidates = READING_TYPES.filter { it.name != state.lastReadingTypeName }
                .ifEmpty { READING_TYPES }
            val chosen = candidates[random.nextInt(candidates.size)]
            state.lastReadingTypeName = chosen.name
            saveAreaState(stateKey, state)
            return chosen
        }

        val eliteModalities = if (allowSpeaking) intArrayOf(1, 2, 3, 4) else intArrayOf(1, 2, 4)
        val weights = DoubleArray(eliteModalities.size)
        var weightSum = 0.0
        val lastMod = state.recentMods.lastOrNull()
        for (i in eliteModalities.indices) {
            val m = eliteModalities[i]
            val ema = state.modSkillEma.getOrElse(m) { meta.featureScaling.unseenDefaults.modalitySkillEst }
            var deficit = max(0.05, 0.85 - ema.toDouble())
            if (lastMod == m) {
                deficit *= 0.25
            }
            weights[i] = deficit
            weightSum += deficit
        }

        var chosenMod = eliteModalities.first()
        if (weightSum > 0.0) {
            var roll = random.nextDouble(weightSum)
            for (i in eliteModalities.indices) {
                roll -= weights[i]
                if (roll <= 0.0) {
                    chosenMod = eliteModalities[i]
                    break
                }
            }
        }

        state.recentMods.add(chosenMod)
        while (state.recentMods.size > 2) {
            state.recentMods.removeAt(0)
        }

        val chosenType = when (chosenMod) {
            MODALITY_CLOZE -> QuestionType.CLOZE_SENTENCE
            MODALITY_LISTENING -> if (monsterType == MonsterType.BOSS) {
                QuestionType.BOSS_LISTENING_COMPREHENSION
            } else {
                val nextListening = if (state.lastListeningTypeName == QuestionType.LISTENING_TO_HANZI.name) {
                    QuestionType.LISTENING_TO_ENGLISH
                } else {
                    QuestionType.LISTENING_TO_HANZI
                }
                state.lastListeningTypeName = nextListening.name
                nextListening
            }
            MODALITY_SPEAKING -> if (monsterType == MonsterType.BOSS) {
                QuestionType.BOSS_SPEAKING_SENTENCE
            } else {
                QuestionType.SPEAKING_CHALLENGE
            }
            MODALITY_WRITING -> QuestionType.WRITING_CHALLENGE
            else -> QuestionType.ENGLISH_TO_HANZI
        }

        saveAreaState(stateKey, state)
        return chosenType
    }

    fun selectNextTarget(
        username: String,
        areaId: Int,
        terms: List<HskTerm>,
        questionType: QuestionType,
        masteryByHanzi: Map<String, VocabMasteryEntity> = emptyMap(),
        eligiblePredicate: (HskTerm) -> Boolean = { true },
    ): CatScheduleDecision? {
        if (!isReady || terms.isEmpty()) return null

        val termByHanzi = LinkedHashMap<String, HskTerm>(terms.size)
        for (term in terms) {
            val key = term.simplified.trim()
            if (key.isNotEmpty()) {
                termByHanzi.putIfAbsent(key, term)
            }
        }
        if (termByHanzi.isEmpty()) return null

        val uniqueTerms = termByHanzi.values.toList()
        val difficultyByHanzi = computeItemDifficulties(areaId, uniqueTerms)
        val eligibleTerms = uniqueTerms.filter(eligiblePredicate).ifEmpty { uniqueTerms }
        val modalityId = modalityIdFor(questionType)
        val policy = meta.schedulingPolicy
        val scaling = meta.featureScaling

        val nowMs = clockMs()
        val stateKey = areaKey(username, areaId)

        val candidates: List<HskTerm>
        val featMatrix: FloatArray
        val wasMissedFlags: BooleanArray
        val isSeenFlags: BooleanArray
        val hoursSinceSeenVec: DoubleArray

        synchronized(lock) {
            val state = loadAreaState(stateKey)
            hydrateFromRoomMastery(state, masteryByHanzi)

            val recentSet = HashSet<String>(state.recentWords.size + 1)
            recentSet.addAll(state.recentWords)
            state.lastWord?.let { recentSet.add(it) }

            val seenEligible = ArrayList<Pair<HskTerm, Double>>()
            val unseenAvailable = ArrayList<HskTerm>()

            for (term in eligibleTerms) {
                val h = term.simplified.trim()
                if (h in recentSet) continue
                val tel = state.words[h]
                if (tel == null || (tel.wrongCount + tel.correctCount) == 0) {
                    unseenAvailable.add(term)
                } else if (isWordEligibleLocked(tel, state.currentTurn, nowMs, policy)) {
                    val dtHrs = elapsedHours(tel.lastSeenAtMs, nowMs)
                    val prio = (tel.wrongCount - tel.streak) * 2.0 + ln(1.0 + dtHrs)
                    seenEligible.add(term to prio)
                }
            }

            val poolSize = min(policy.candidatePoolSize.coerceAtLeast(1), eligibleTerms.size)
            val chosenPool = ArrayList<HskTerm>(poolSize)
            val chosenKeys = HashSet<String>(poolSize * 2)

            if (seenEligible.isNotEmpty()) {
                seenEligible.sortByDescending { it.second }
                val takeSeen = min(seenEligible.size, poolSize / 2)
                for (i in 0 until takeSeen) {
                    val t = seenEligible[i].first
                    if (chosenKeys.add(t.simplified.trim())) {
                        chosenPool.add(t)
                    }
                }
            }

            if (unseenAvailable.isNotEmpty() && chosenPool.size < poolSize) {
                val shuffledUnseen = unseenAvailable.toMutableList().apply { shuffle(random) }
                for (t in shuffledUnseen) {
                    if (chosenPool.size >= poolSize) break
                    if (chosenKeys.add(t.simplified.trim())) {
                        chosenPool.add(t)
                    }
                }
            }

            if (chosenPool.size < poolSize && seenEligible.isNotEmpty()) {
                for (i in seenEligible.indices) {
                    if (chosenPool.size >= poolSize) break
                    val t = seenEligible[i].first
                    if (chosenKeys.add(t.simplified.trim())) {
                        chosenPool.add(t)
                    }
                }
            }

            // Only relax cooldown / recent-word guards when zero eligible non-cooldown words exist.
            if (chosenPool.isEmpty()) {
                val fallback = eligibleTerms
                    .filter { it.simplified.trim() != state.lastWord }
                    .ifEmpty { eligibleTerms }
                    .toMutableList()
                    .apply { shuffle(random) }
                chosenPool.addAll(fallback.take(poolSize))
            }

            candidates = chosenPool
            featMatrix = FloatArray(candidates.size * NUM_FEATURES)
            wasMissedFlags = BooleanArray(candidates.size)
            isSeenFlags = BooleanArray(candidates.size)
            hoursSinceSeenVec = DoubleArray(candidates.size)

            val modSkill = state.modSkillEma.getOrElse(modalityId) { scaling.unseenDefaults.modalitySkillEst }
            for (i in candidates.indices) {
                val term = candidates[i]
                val h = term.simplified.trim()
                val tel = state.words[h]
                val seen = tel != null && (tel.wrongCount + tel.correctCount) > 0
                val dtHrs = if (seen) elapsedHours(tel!!.lastSeenAtMs, nowMs) else 0.0
                val tGap = if (seen && tel!!.lastSeenTurn >= 0) {
                    max(0, state.currentTurn - tel.lastSeenTurn)
                } else {
                    30
                }
                isSeenFlags[i] = seen
                hoursSinceSeenVec[i] = dtHrs
                wasMissedFlags[i] = seen && (tel?.lastOutcomeCorrect == false)

                val row = buildFeatureRow(
                    wrongCount = tel?.wrongCount ?: 0,
                    correctCount = tel?.correctCount ?: 0,
                    streak = tel?.streak ?: 0,
                    masteryScore = tel?.masteryScore ?: (scaling.unseenDefaults.masteryNorm * scaling.masteryMax),
                    hoursSinceSeen = dtHrs,
                    itemDifficulty = difficultyByHanzi[h] ?: 0.50f,
                    charLen = h.length.coerceIn(1, 4),
                    lastLatencyMs = tel?.lastLatencyMs ?: (scaling.unseenDefaults.lastLatencyNorm * scaling.latencyMaxMs),
                    modalitySkillEst = modSkill,
                    modalityId = modalityId,
                    turnsSinceSeen = tGap,
                    userRollingAcc = state.userAccEma,
                    meta = meta,
                )
                System.arraycopy(row, 0, featMatrix, i * NUM_FEATURES, NUM_FEATURES)
            }
        }

        val startNs = System.nanoTime()
        val rawScores = scorer.scoreBatch(candidates.size, featMatrix) ?: return null
        if (rawScores.size != candidates.size * 2) return null
        val latencyMs = max(0L, (System.nanoTime() - startNs) / 1_000_000L)

        var bestIdx = 0
        var bestUtility = Double.NEGATIVE_INFINITY
        var bestP = 0.5f
        var bestHlHours = 12.0f

        val flowSigmaSq = (policy.flowSigma.toDouble().coerceAtLeast(1e-3)).let { it * it }
        for (i in candidates.indices) {
            val pHat = rawScores[i * 2]
            val hHatNorm = rawScores[i * 2 + 1]
            if (!pHat.isFinite() || !hHatNorm.isFinite()) return null

            val diffFromTarget = pHat.toDouble() - policy.flowTargetP.toDouble()
            val flowUtility = exp(-(diffFromTarget * diffFromTarget) / flowSigmaSq)
            val predHalfLifeHours = max(
                1.0,
                expm1(hHatNorm.coerceIn(0.0f, 1.0f).toDouble() * scaling.hoursLog1pDenom.toDouble()),
            )
            val dtRatio = hoursSinceSeenVec[i] / predHalfLifeHours
            val reviewUrgency = if (isSeenFlags[i]) {
                val missBoost = if (wasMissedFlags[i]) 0.24 else 0.0
                val decayBoost = if (dtRatio >= policy.minReviewRatioDtOverHl.toDouble()) {
                    0.22 * dtRatio.coerceIn(0.0, 1.5)
                } else {
                    0.0
                }
                missBoost + decayBoost
            } else {
                0.05
            }

            val jitter = random.nextDouble(0.0, 0.015)
            val utility = flowUtility + reviewUrgency + jitter
            if (utility > bestUtility) {
                bestUtility = utility
                bestIdx = i
                bestP = pHat
                bestHlHours = predHalfLifeHours.toFloat()
            }
        }

        val chosen = candidates[bestIdx]
        synchronized(lock) {
            val state = loadAreaState(stateKey)
            val h = chosen.simplified.trim()
            state.lastWord = h
            state.recentWords.remove(h)
            state.recentWords.add(h)
            while (state.recentWords.size > RECENT_WORDS_LIMIT) {
                state.recentWords.removeAt(0)
            }
            saveAreaState(stateKey, state)
        }

        return CatScheduleDecision(
            term = chosen,
            predictedRecall = bestP,
            predictedHalfLifeHours = bestHlHours,
            utility = bestUtility,
            inferenceLatencyMs = latencyMs,
        )
    }

    fun recordOutcome(
        username: String,
        areaId: Int,
        hanzi: String,
        questionType: QuestionType,
        isCorrect: Boolean,
        latencyMs: Long,
    ) = synchronized(lock) {
        val cleanHanzi = hanzi.trim()
        if (cleanHanzi.isEmpty()) return

        val nowMs = clockMs()
        val stateKey = areaKey(username, areaId)
        val state = loadAreaState(stateKey)
        val modalityId = modalityIdFor(questionType)
        val clampedLatency = latencyMs.toFloat().coerceIn(700f, meta.featureScaling.latencyMaxMs)

        val tel = state.words.getOrPut(cleanHanzi) { CatWordTelemetry() }
        val seenBefore = (tel.wrongCount + tel.correctCount) > 0
        if (isCorrect) {
            if (seenBefore) {
                tel.correctCount += 1
                tel.streak += 1
                tel.masteryScore = min(100.0f, tel.masteryScore + 15.0f)
            } else {
                tel.correctCount = 1
                tel.streak = 1
                tel.masteryScore = 65.0f
            }
        } else {
            if (!seenBefore) {
                tel.wrongCount = 1
                tel.streak = 0
                tel.masteryScore = 30.0f
            } else {
                tel.wrongCount += 1
                tel.streak = 0
                tel.masteryScore = max(0.0f, tel.masteryScore - 20.0f)
            }
        }
        tel.lastSeenAtMs = nowMs
        tel.lastLatencyMs = clampedLatency
        tel.lastSeenTurn = state.currentTurn
        tel.lastOutcomeCorrect = isCorrect

        val y = if (isCorrect) 1.0f else 0.0f
        if (state.modSkillEma.size <= modalityId) {
            state.modSkillEma = FloatArray(5) { idx ->
                state.modSkillEma.getOrElse(idx) { meta.featureScaling.unseenDefaults.modalitySkillEst }
            }
        }
        state.modSkillEma[modalityId] = (0.85f * state.modSkillEma[modalityId] + 0.15f * y).coerceIn(0.0f, 1.0f)
        state.userAccEma = (0.90f * state.userAccEma + 0.10f * y).coerceIn(0.0f, 1.0f)
        state.currentTurn += 1

        saveAreaState(stateKey, state)
    }

    internal fun getModalitySkillEstimate(username: String, areaId: Int, modalityId: Int): Float = synchronized(lock) {
        val state = loadAreaState(areaKey(username, areaId))
        state.modSkillEma.getOrElse(modalityId) { meta.featureScaling.unseenDefaults.modalitySkillEst }
    }

    internal fun setModalitySkillEstimateForTest(
        username: String,
        areaId: Int,
        modalityId: Int,
        value: Float,
    ) = synchronized(lock) {
        val key = areaKey(username, areaId)
        val state = loadAreaState(key)
        state.modSkillEma[modalityId] = value.coerceIn(0f, 1f)
        saveAreaState(key, state)
    }

    fun close() {
        (scorer as? TfliteCatBatchScorer)?.close()
    }

    private fun hydrateFromRoomMastery(
        state: CatAreaState,
        masteryByHanzi: Map<String, VocabMasteryEntity>,
    ) {
        if (masteryByHanzi.isEmpty()) return
        for ((hanzi, entity) in masteryByHanzi) {
            val clean = hanzi.trim()
            if (clean.isEmpty()) continue
            val roomTotal = entity.wrongCount + entity.correctCount
            if (roomTotal <= 0) continue

            val existing = state.words[clean]
            val localTotal = (existing?.wrongCount ?: 0) + (existing?.correctCount ?: 0)
            if (existing == null || roomTotal > localTotal) {
                state.words[clean] = CatWordTelemetry(
                    wrongCount = entity.wrongCount,
                    correctCount = entity.correctCount,
                    streak = entity.correctStreak,
                    masteryScore = entity.masteryScore.toFloat().coerceIn(0f, 100f),
                    lastSeenAtMs = max(existing?.lastSeenAtMs ?: -1L, entity.updatedAt),
                    lastLatencyMs = existing?.lastLatencyMs
                        ?: (meta.featureScaling.unseenDefaults.lastLatencyNorm * meta.featureScaling.latencyMaxMs),
                    lastSeenTurn = existing?.lastSeenTurn ?: -999,
                    lastOutcomeCorrect = existing?.lastOutcomeCorrect ?: (entity.correctStreak > 0),
                )
            }
        }
    }

    private fun isWordEligibleLocked(
        tel: CatWordTelemetry,
        currentTurn: Int,
        nowMs: Long,
        policy: CatSchedulingPolicy,
    ): Boolean {
        val tGap = if (tel.lastSeenTurn >= 0) currentTurn - tel.lastSeenTurn else Int.MAX_VALUE
        val dtHrs = elapsedHours(tel.lastSeenAtMs, nowMs)
        val wasCorrect = tel.lastOutcomeCorrect ?: (tel.wrongCount == 0)
        return if (!wasCorrect) {
            tGap >= policy.wrongCooldownTurns
        } else {
            (tGap >= policy.correctCooldownTurns) || (dtHrs >= 1.0)
        }
    }

    private fun elapsedHours(lastSeenAtMs: Long, nowMs: Long): Double {
        if (lastSeenAtMs <= 0L || nowMs <= lastSeenAtMs) return 0.0
        return (nowMs - lastSeenAtMs).toDouble() / 3_600_000.0
    }

    private fun areaKey(username: String, areaId: Int): String {
        val cleanUser = username.trim().lowercase().ifEmpty { "guest" }
        val normalizedArea = if (areaId in 7..9) 7 else areaId.coerceIn(1, 9)
        return "cat_${cleanUser}_area_$normalizedArea"
    }

    private fun loadAreaState(key: String): CatAreaState {
        areaCache[key]?.let { return it }
        val raw = prefs?.getString(key, null)
        val parsed = if (!raw.isNullOrBlank()) {
            runCatching { gson.fromJson(raw, CatAreaState::class.java) }.getOrNull()
        } else {
            null
        }
        val state = parsed ?: CatAreaState()
        if (state.modSkillEma.size < 5) {
            state.modSkillEma = FloatArray(5) { meta.featureScaling.unseenDefaults.modalitySkillEst }
        }
        areaCache[key] = state
        return state
    }

    private fun saveAreaState(key: String, state: CatAreaState) {
        areaCache[key] = state
        prefs?.edit()?.putString(key, gson.toJson(state))?.apply()
    }

    companion object {
        const val PREFS_NAME = "hsk_ml_cat_prefs"
        const val MODEL_ASSET_PATH = "ml/cat_scheduler.tflite"
        const val META_ASSET_PATH = "ml/cat_model_meta.json"
        const val NUM_FEATURES = 12
        private const val RECENT_WORDS_LIMIT = 4

        const val MODALITY_READING = 0
        const val MODALITY_CLOZE = 1
        const val MODALITY_LISTENING = 2
        const val MODALITY_SPEAKING = 3
        const val MODALITY_WRITING = 4

        private val READING_TYPES = listOf(
            QuestionType.ENGLISH_TO_HANZI,
            QuestionType.HANZI_TO_PINYIN,
            QuestionType.HANZI_TO_ENGLISH,
        )

        fun modalityIdFor(questionType: QuestionType): Int = when (questionType) {
            QuestionType.ENGLISH_TO_HANZI,
            QuestionType.HANZI_TO_PINYIN,
            QuestionType.HANZI_TO_ENGLISH -> MODALITY_READING
            QuestionType.CLOZE_SENTENCE -> MODALITY_CLOZE
            QuestionType.LISTENING_TO_ENGLISH,
            QuestionType.LISTENING_TO_HANZI,
            QuestionType.BOSS_LISTENING_COMPREHENSION -> MODALITY_LISTENING
            QuestionType.SPEAKING_CHALLENGE,
            QuestionType.BOSS_SPEAKING_SENTENCE -> MODALITY_SPEAKING
            QuestionType.WRITING_CHALLENGE -> MODALITY_WRITING
        }

        /**
         * Matches Cell 2 of `kaggle_cat_scheduler.ipynb` using level base,
         * in-level Zipf frequency rank, and character length.
         */
        fun computeItemDifficulties(areaId: Int, terms: List<HskTerm>): Map<String, Float> {
            val n = terms.size
            if (n == 0) return emptyMap()
            val normalizedArea = if (areaId in 7..9) 7 else areaId.coerceIn(1, 7)
            val levelBase = (normalizedArea - 1) / 6.0f

            val sortedIndices = (0 until n).sortedWith { a, b ->
                val fa = max(1.0, (terms[a].frequency ?: 1L).toDouble())
                val fb = max(1.0, (terms[b].frequency ?: 1L).toDouble())
                val cmp = fb.compareTo(fa)
                if (cmp != 0) cmp else a.compareTo(b)
            }

            val ranks = FloatArray(n)
            for (rankPos in 0 until n) {
                val origIdx = sortedIndices[rankPos]
                ranks[origIdx] = if (n <= 1) 0.0f else rankPos.toFloat() / (n - 1).toFloat()
            }

            val out = HashMap<String, Float>(n * 2)
            for (i in 0 until n) {
                val hanzi = terms[i].simplified.trim()
                if (hanzi.isEmpty()) continue
                val charLen = hanzi.length.coerceIn(1, 4)
                val freqPct = ranks[i]
                val diff = (0.10f + 0.56f * levelBase + 0.26f * freqPct + 0.08f * ((charLen - 1) / 3.0f))
                    .coerceIn(0.08f, 0.96f)
                out.putIfAbsent(hanzi, diff)
            }
            return out
        }

        /**
         * Builds the exact 12-float input vector shared with Cell 3 of `kaggle_cat_scheduler.ipynb`
         * and `cat_model_meta.json`.
         */
        fun buildFeatureRow(
            wrongCount: Int,
            correctCount: Int,
            streak: Int,
            masteryScore: Float,
            hoursSinceSeen: Double,
            itemDifficulty: Float,
            charLen: Int,
            lastLatencyMs: Float,
            modalitySkillEst: Float,
            modalityId: Int,
            turnsSinceSeen: Int,
            userRollingAcc: Float,
            meta: CatModelMeta = CatModelMeta(),
        ): FloatArray {
            val scaling = meta.featureScaling
            val defaults = scaling.unseenDefaults
            val seenBefore = (wrongCount + correctCount) > 0

            val wrongNorm = (ln(1.0 + max(0, wrongCount)) / scaling.wrongCountLog1pDenom).toFloat().coerceIn(0f, 1f)
            val correctNorm = (ln(1.0 + max(0, correctCount)) / scaling.correctCountLog1pDenom).toFloat().coerceIn(0f, 1f)
            val streakNorm = (max(0, streak).toFloat() / scaling.streakMax).coerceIn(0f, 1f)
            val masteryNorm = if (seenBefore) {
                (masteryScore / scaling.masteryMax).coerceIn(0f, 1f)
            } else {
                defaults.masteryNorm
            }
            val hoursNorm = if (seenBefore) {
                (ln(1.0 + hoursSinceSeen.coerceIn(0.0, 720.0)) / scaling.hoursLog1pDenom).toFloat().coerceIn(0f, 1f)
            } else {
                defaults.hoursSinceSeenNorm
            }
            val charLenNorm = (charLen.coerceIn(1, 4).toFloat() / 4.0f)
            val latencyNorm = if (seenBefore) {
                (lastLatencyMs / scaling.latencyMaxMs).coerceIn(0.02f, 1.0f)
            } else {
                defaults.lastLatencyNorm
            }
            val openEnded = if (meta.modalityOpenEnded.getOrElse(modalityId) { 0 } != 0) 1.0f else 0.0f
            val turnsNorm = if (seenBefore) {
                (turnsSinceSeen.coerceAtLeast(0).toFloat() / scaling.turnsMax).coerceIn(0f, 1f)
            } else {
                defaults.turnsSinceSeenNorm
            }

            return floatArrayOf(
                wrongNorm,
                correctNorm,
                streakNorm,
                masteryNorm,
                hoursNorm,
                itemDifficulty.coerceIn(0.08f, 0.96f),
                charLenNorm,
                latencyNorm,
                modalitySkillEst.coerceIn(0f, 1f),
                openEnded,
                turnsNorm,
                userRollingAcc.coerceIn(0f, 1f),
            )
        }

        fun createOrNull(context: Context): TfliteCatQuestionScheduler? {
            val appCtx = context.applicationContext
            var interpreter: Interpreter? = null
            return try {
                val meta = runCatching {
                    appCtx.assets.open(META_ASSET_PATH).bufferedReader(Charsets.UTF_8).use { reader ->
                        Gson().fromJson(reader, CatModelMeta::class.java)
                    }
                }.getOrNull() ?: CatModelMeta()

                val modelBuffer = loadAssetModelBuffer(appCtx, MODEL_ASSET_PATH)
                val options = Interpreter.Options().apply {
                    setNumThreads(2)
                }
                interpreter = Interpreter(modelBuffer, options)
                val scorer = TfliteCatBatchScorer(interpreter, meta.numFeatures)

                val probeFeatures = FloatArray(meta.numFeatures) { 0.5f }
                val probeOut = scorer.scoreBatch(1, probeFeatures)
                if (probeOut == null || probeOut.size != 2 || !probeOut[0].isFinite() || !probeOut[1].isFinite()) {
                    scorer.close()
                    return null
                }

                val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                TfliteCatQuestionScheduler(
                    scorer = scorer,
                    meta = meta,
                    prefs = prefs,
                )
            } catch (_: Throwable) {
                runCatching { interpreter?.close() }
                null
            }
        }

        private fun loadAssetModelBuffer(context: Context, assetPath: String): ByteBuffer {
            return try {
                context.assets.openFd(assetPath).use { afd ->
                    FileInputStream(afd.fileDescriptor).use { fis ->
                        fis.channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
                    }
                }
            } catch (_: Throwable) {
                context.assets.open(assetPath).use { stream ->
                    val bytes = stream.readBytes()
                    ByteBuffer.allocateDirect(bytes.size)
                        .order(ByteOrder.nativeOrder())
                        .put(bytes)
                        .apply { flip() }
                }
            }
        }
    }
}
