package com.faldo.hsk_quest.util

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.faldo.hsk_quest.BuildConfig
import com.faldo.hsk_quest.data.local.BossListeningLine
import com.faldo.hsk_quest.data.local.DevTtsEngineMode
import com.faldo.hsk_quest.data.local.EngineSettingsManager
import com.faldo.hsk_quest.data.local.TtsVoiceGender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * Shared Hybrid TTS coordinator combining:
 * 1. EdgeTTS v2 (24 kHz neural voices with 25 MB LRU disk cache & PyPI version-check circuit breaker)
 * 2. Upgraded Native Android TTS (selects highest-quality local zh-CN male/female Voice profiles)
 */
object TtsHelper {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ttsScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val activeSequenceCounter = AtomicInteger(0)

    private var watchdogRunnable: Runnable? = null
    private var stepDelayRunnable: Runnable? = null
    private var activeJob: Job? = null
    private var activeMediaPlayer: MediaPlayer? = null

    @Volatile
    private var edgeClient: EdgeTtsClient? = null

    private val _lastPlaybackStatus = MutableStateFlow("Ready · Upgraded Android TTS (Offline-Ready)")
    val lastPlaybackStatus: StateFlow<String> = _lastPlaybackStatus.asStateFlow()

    fun configure(context: Context, settings: EngineSettingsManager) {
        if (edgeClient == null) {
            edgeClient = EdgeTtsClient(context.applicationContext)
        }
        refreshStatusSnapshot(settings)
    }

    fun canAttemptEdgeTts(settings: EngineSettingsManager): Boolean {
        if (edgeClient == null) return false
        return when (settings.effectiveTtsEngineMode()) {
            DevTtsEngineMode.FORCE_ANDROID -> false
            DevTtsEngineMode.FORCE_EDGE -> true
            DevTtsEngineMode.AUTO ->
                !settings.isEdgeTtsLockedForVersion(BuildConfig.VERSION_CODE) &&
                    !settings.isEdgeTtsInCooldown()
        }
    }

    fun refreshStatusSnapshot(settings: EngineSettingsManager) {
        val mode = settings.effectiveTtsEngineMode()
        _lastPlaybackStatus.value = when {
            mode == DevTtsEngineMode.FORCE_ANDROID ->
                "Default · Upgraded Android TTS (Offline-Ready)"
            mode == DevTtsEngineMode.FORCE_EDGE ->
                "Dev Override · EdgeTTS Only (v${EdgeTtsDrm.BUNDLED_EDGE_TTS_VERSION})"
            settings.isEdgeTtsLockedForVersion(BuildConfig.VERSION_CODE) ->
                settings.edgeTtsLockedReason.value.ifBlank {
                    "EdgeTTS locked on v${BuildConfig.VERSION_NAME} (using Upgraded Android TTS)"
                }
            settings.isEdgeTtsInCooldown() ->
                settings.edgeTtsLockedReason.value.ifBlank {
                    "EdgeTTS paused 30m (using Upgraded Android TTS)"
                }
            else ->
                "Dev Override · Hybrid EdgeTTS (v${EdgeTtsDrm.BUNDLED_EDGE_TTS_VERSION}) + Native"
        }
    }

    fun resetEdgeTtsAndCache(settings: EngineSettingsManager) {
        settings.clearEdgeTtsRestrictions()
        edgeClient?.clearCache()
        refreshStatusSnapshot(settings)
    }

    fun speakMandarin(
        tts: TextToSpeech?,
        text: String,
        settings: EngineSettingsManager,
        utteranceId: String = "hsk_tts_${System.currentTimeMillis()}",
        onErrorToast: ((String) -> Unit)? = null,
    ) {
        speakLanguage(
            tts = tts,
            text = text,
            localeTag = "zh-CN",
            settings = settings,
            utteranceId = utteranceId,
            onErrorToast = onErrorToast,
        )
    }

    fun speakLanguage(
        tts: TextToSpeech?,
        text: String,
        localeTag: String,
        settings: EngineSettingsManager,
        utteranceId: String = "hsk_tts_${System.currentTimeMillis()}",
        onErrorToast: ((String) -> Unit)? = null,
    ) {
        if (text.isBlank()) return
        val seqId = stopAllInternal(tts = tts, stopAudio = true)
        val volume = settings.ttsVolume.value.coerceIn(0f, 1f)
        if (volume <= 0.001f) return

        val gender = settings.ttsVoiceGender.value
        val mode = settings.effectiveTtsEngineMode()
        val client = edgeClient
        val shortVoice = resolveEdgeVoice(localeTag, gender)

        if (client != null && shortVoice != null && canAttemptEdgeTts(settings)) {
            activeJob = ttsScope.launch {
                val res = client.synthesizeToCacheFile(
                    text = text,
                    shortVoice = shortVoice,
                    speechRate = settings.ttsSpeechRate.value,
                )
                if (activeSequenceCounter.get() != seqId) return@launch

                when (res) {
                    is EdgeTtsSynthResult.Success -> {
                        _lastPlaybackStatus.value = if (res.fromCache) {
                            "Active: EdgeTTS 24kHz ($shortVoice · Cached)"
                        } else {
                            "Active: EdgeTTS 24kHz ($shortVoice)"
                        }
                        val played = playFileSuspending(seqId, res.file, volume)
                        if (!played && activeSequenceCounter.get() == seqId) {
                            if (mode == DevTtsEngineMode.FORCE_EDGE) {
                                onErrorToast?.invoke("Failed to play EdgeTTS audio file.")
                            } else {
                                speakWithUpgradedAndroidTts(tts, text, localeTag, settings, utteranceId, onErrorToast)
                            }
                        }
                    }
                    is EdgeTtsSynthResult.Http403 -> {
                        if (mode == DevTtsEngineMode.FORCE_EDGE) {
                            _lastPlaybackStatus.value = "EdgeTTS Only Error: ${res.detail}"
                            onErrorToast?.invoke("EdgeTTS HTTP 403 (Dev Forced Edge)")
                        } else {
                            ttsScope.launch(Dispatchers.IO) {
                                client.handleHttp403AndEvaluateLock(settings, BuildConfig.VERSION_CODE)
                                refreshStatusSnapshot(settings)
                            }
                            speakWithUpgradedAndroidTts(tts, text, localeTag, settings, utteranceId, onErrorToast)
                        }
                    }
                    is EdgeTtsSynthResult.Failure -> {
                        if (mode == DevTtsEngineMode.FORCE_EDGE) {
                            _lastPlaybackStatus.value = "EdgeTTS Only Error: ${res.detail}"
                            onErrorToast?.invoke("EdgeTTS failed: ${res.detail}")
                        } else {
                            speakWithUpgradedAndroidTts(tts, text, localeTag, settings, utteranceId, onErrorToast)
                        }
                    }
                }
            }
            return
        }

        speakWithUpgradedAndroidTts(tts, text, localeTag, settings, utteranceId, onErrorToast)
    }

    /**
     * Plays a multi-line Boss Listening dialogue sequentially with Speaker A (male) and Speaker B (female),
     * 450 ms inter-turn pause, EdgeTTS pre-synthesis with seamless native fallback, and a safety watchdog.
     */
    fun speakDialogueSequence(
        tts: TextToSpeech?,
        lines: List<BossListeningLine>,
        settings: EngineSettingsManager,
        onStarted: () -> Unit = {},
        onComplete: () -> Unit = {},
        onErrorToast: ((String) -> Unit)? = null,
    ) {
        if (lines.isEmpty()) {
            onComplete()
            return
        }
        val volume = settings.ttsVolume.value.coerceIn(0f, 1f)
        if (volume <= 0.001f) {
            onComplete()
            return
        }

        val seqId = stopAllInternal(tts = tts, stopAudio = true)
        onStarted()

        var completed = false
        val finishDialogue: () -> Unit = {
            if (!completed) {
                completed = true
                if (activeSequenceCounter.get() == seqId) {
                    activeSequenceCounter.incrementAndGet()
                }
                clearPendingCallbacks()
                tts?.setOnUtteranceProgressListener(null)
                tts?.setPitch(1.0f)
                mainHandler.post { onComplete() }
            }
        }

        val totalChars = lines.sumOf { it.hanzi.length }.coerceAtLeast(10)
        val rate = settings.ttsSpeechRate.value.coerceIn(0.5f, 1.5f)
        val watchdogMs = ((totalChars * 420L) / rate).toLong().coerceIn(15_000L, 60_000L)
        val watchdog = Runnable {
            if (activeSequenceCounter.get() == seqId) {
                releaseMediaPlayer()
                runCatching { tts?.stop() }
                finishDialogue()
            }
        }
        watchdogRunnable = watchdog
        mainHandler.postDelayed(watchdog, watchdogMs)

        val mode = settings.effectiveTtsEngineMode()
        val client = edgeClient
        if (client != null && canAttemptEdgeTts(settings)) {
            activeJob = ttsScope.launch {
                try {
                    coroutineScope {
                        val prefetched = lines.map { line ->
                            val isSpeakerA = line.speaker.trim().uppercase() == "A"
                            val voice = if (isSpeakerA) VOICE_ZH_MALE else VOICE_ZH_FEMALE
                            async(Dispatchers.IO) {
                                client.synthesizeToCacheFile(line.hanzi, voice, rate)
                            }
                        }

                        for (index in lines.indices) {
                            if (activeSequenceCounter.get() != seqId) return@coroutineScope
                            val res = prefetched[index].await()
                            if (activeSequenceCounter.get() != seqId) return@coroutineScope

                            when (res) {
                                is EdgeTtsSynthResult.Success -> {
                                    _lastPlaybackStatus.value = if (res.fromCache) {
                                        "Active: EdgeTTS Dialogue (Cached)"
                                    } else {
                                        "Active: EdgeTTS 24kHz Dialogue"
                                    }
                                    val played = playFileSuspending(seqId, res.file, volume)
                                    if (!played && activeSequenceCounter.get() == seqId) {
                                        prefetched.drop(index + 1).forEach { it.cancel() }
                                        if (mode == DevTtsEngineMode.FORCE_EDGE) {
                                            onErrorToast?.invoke("Failed to play EdgeTTS dialogue audio.")
                                            finishDialogue()
                                        } else {
                                            speakDialogueWithUpgradedAndroidTts(
                                                seqId = seqId,
                                                tts = tts,
                                                lines = lines.subList(index, lines.size),
                                                settings = settings,
                                                finishDialogue = finishDialogue,
                                                onErrorToast = onErrorToast,
                                            )
                                        }
                                        return@coroutineScope
                                    }
                                    if (index + 1 < lines.size && activeSequenceCounter.get() == seqId) {
                                        delay(450L)
                                    }
                                }
                                is EdgeTtsSynthResult.Http403 -> {
                                    prefetched.drop(index + 1).forEach { it.cancel() }
                                    if (mode == DevTtsEngineMode.FORCE_EDGE) {
                                        _lastPlaybackStatus.value = "EdgeTTS Only Error: ${res.detail}"
                                        onErrorToast?.invoke("EdgeTTS HTTP 403 (Dev Forced Edge)")
                                        finishDialogue()
                                    } else {
                                        ttsScope.launch(Dispatchers.IO) {
                                            client.handleHttp403AndEvaluateLock(settings, BuildConfig.VERSION_CODE)
                                            refreshStatusSnapshot(settings)
                                        }
                                        speakDialogueWithUpgradedAndroidTts(
                                            seqId = seqId,
                                            tts = tts,
                                            lines = lines.subList(index, lines.size),
                                            settings = settings,
                                            finishDialogue = finishDialogue,
                                            onErrorToast = onErrorToast,
                                        )
                                    }
                                    return@coroutineScope
                                }
                                is EdgeTtsSynthResult.Failure -> {
                                    prefetched.drop(index + 1).forEach { it.cancel() }
                                    if (mode == DevTtsEngineMode.FORCE_EDGE) {
                                        _lastPlaybackStatus.value = "EdgeTTS Only Error: ${res.detail}"
                                        onErrorToast?.invoke("EdgeTTS failed: ${res.detail}")
                                        finishDialogue()
                                    } else {
                                        speakDialogueWithUpgradedAndroidTts(
                                            seqId = seqId,
                                            tts = tts,
                                            lines = lines.subList(index, lines.size),
                                            settings = settings,
                                            finishDialogue = finishDialogue,
                                            onErrorToast = onErrorToast,
                                        )
                                    }
                                    return@coroutineScope
                                }
                            }
                        }

                        if (activeSequenceCounter.get() == seqId) {
                            finishDialogue()
                        }
                    }
                } catch (_: kotlinx.coroutines.CancellationException) {
                    // Cancelled by stopAll / navigation
                }
            }
            return
        }

        speakDialogueWithUpgradedAndroidTts(
            seqId = seqId,
            tts = tts,
            lines = lines,
            settings = settings,
            finishDialogue = finishDialogue,
            onErrorToast = onErrorToast,
        )
    }

    fun cancelDialogueSequence(tts: TextToSpeech?, stopAudio: Boolean = true) {
        stopAllInternal(tts = tts, stopAudio = stopAudio)
    }

    fun stopAll(tts: TextToSpeech? = null) {
        stopAllInternal(tts = tts, stopAudio = true)
    }

    private fun stopAllInternal(tts: TextToSpeech?, stopAudio: Boolean): Int {
        val nextId = activeSequenceCounter.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        clearPendingCallbacks()
        tts?.setOnUtteranceProgressListener(null)
        tts?.setPitch(1.0f)
        if (stopAudio) {
            releaseMediaPlayer()
            runCatching { tts?.stop() }
        }
        return nextId
    }

    private fun speakWithUpgradedAndroidTts(
        tts: TextToSpeech?,
        text: String,
        localeTag: String,
        settings: EngineSettingsManager,
        utteranceId: String,
        onErrorToast: ((String) -> Unit)?,
    ) {
        if (tts == null) {
            onErrorToast?.invoke("Voice playback unavailable offline.")
            return
        }
        val volume = settings.ttsVolume.value.coerceIn(0f, 1f)
        if (volume <= 0.001f) return

        val locale = Locale.forLanguageTag(localeTag)
        val langResult = tts.setLanguage(locale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA ||
            langResult == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            onErrorToast?.invoke("${locale.displayLanguage.ifBlank { localeTag }} voice pack unavailable on this device.")
            return
        }

        val preferMale = settings.ttsVoiceGender.value == TtsVoiceGender.MALE
        val chosenVoice = selectBestAndroidVoice(tts, locale, preferMale, excludeVoiceName = null)
        if (chosenVoice != null) {
            runCatching { tts.voice = chosenVoice }
        }
        tts.setPitch(1.0f)
        tts.setSpeechRate(settings.ttsSpeechRate.value)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
        }
        val qualityTag = chosenVoice?.name ?: "system-default"
        _lastPlaybackStatus.value = "Active: Upgraded Android TTS ($qualityTag)"
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
    }

    private fun speakDialogueWithUpgradedAndroidTts(
        seqId: Int,
        tts: TextToSpeech?,
        lines: List<BossListeningLine>,
        settings: EngineSettingsManager,
        finishDialogue: () -> Unit,
        onErrorToast: ((String) -> Unit)?,
    ) {
        if (tts == null || lines.isEmpty()) {
            if (tts == null) {
                onErrorToast?.invoke("Mandarin voice unavailable offline.")
            }
            finishDialogue()
            return
        }

        val locale = Locale.SIMPLIFIED_CHINESE
        val langRes = tts.setLanguage(locale)
        if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
            onErrorToast?.invoke("Mandarin voice pack unavailable on this device.")
            finishDialogue()
            return
        }

        val maleVoice = selectBestAndroidVoice(tts, locale, preferMale = true, excludeVoiceName = null)
        val femaleVoice = selectBestAndroidVoice(
            tts = tts,
            locale = locale,
            preferMale = false,
            excludeVoiceName = maleVoice?.name,
        )
        val hasDistinctVoices = maleVoice != null && femaleVoice != null && maleVoice.name != femaleVoice.name
        _lastPlaybackStatus.value = if (hasDistinctVoices) {
            "Active: Upgraded Android Dialogue (2 Neural Voices)"
        } else {
            "Active: Upgraded Android Dialogue (${(femaleVoice ?: maleVoice)?.name ?: "Default"})"
        }

        val volume = settings.ttsVolume.value.coerceIn(0f, 1f)

        fun speakLineAt(index: Int) {
            if (activeSequenceCounter.get() != seqId) return
            if (index >= lines.size) {
                finishDialogue()
                return
            }

            val line = lines[index]
            val uttId = "boss_dlg_${seqId}_$index"
            val isSpeakerA = line.speaker.trim().uppercase() == "A"
            val targetVoice = if (isSpeakerA) maleVoice else (femaleVoice ?: maleVoice)
            if (targetVoice != null) {
                runCatching { tts.voice = targetVoice }
            }
            val pitch = if (hasDistinctVoices) {
                1.0f
            } else {
                when (line.speaker.trim().uppercase()) {
                    "A" -> 0.94f
                    "B" -> 1.06f
                    else -> 1.0f
                }
            }

            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    if (utteranceId != uttId || activeSequenceCounter.get() != seqId) return
                    val pauseMs = if (index + 1 < lines.size) 450L else 0L
                    val nextRun = Runnable { speakLineAt(index + 1) }
                    stepDelayRunnable = nextRun
                    mainHandler.postDelayed(nextRun, pauseMs)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    onError(utteranceId, -1)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId != uttId || activeSequenceCounter.get() != seqId) return
                    mainHandler.post { finishDialogue() }
                }
            })

            tts.setPitch(pitch)
            tts.setSpeechRate(settings.ttsSpeechRate.value)
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
            }
            val res = tts.speak(line.hanzi, TextToSpeech.QUEUE_FLUSH, params, uttId)
            if (res == TextToSpeech.ERROR) {
                finishDialogue()
            }
        }

        mainHandler.post { speakLineAt(0) }
    }

    private suspend fun playFileSuspending(seqId: Int, file: File, volume: Float): Boolean {
        return withContext(Dispatchers.IO) {
            if (activeSequenceCounter.get() != seqId || !file.exists()) {
                return@withContext false
            }
            suspendCancellableCoroutine { cont ->
                val player = MediaPlayer()
                var settled = false
                fun finish(ok: Boolean) {
                    if (!settled && cont.isActive) {
                        settled = true
                        cont.resume(ok)
                    }
                }
                try {
                    setActivePlayer(player)
                    player.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    player.setDataSource(file.absolutePath)
                    player.setVolume(volume, volume)
                    player.setOnCompletionListener { mp ->
                        clearActivePlayerIfSame(mp)
                        runCatching { mp.release() }
                        finish(true)
                    }
                    player.setOnErrorListener { mp, _, _ ->
                        clearActivePlayerIfSame(mp)
                        runCatching { mp.release() }
                        finish(false)
                        true
                    }
                    player.prepare()
                    if (activeSequenceCounter.get() != seqId) {
                        clearActivePlayerIfSame(player)
                        runCatching { player.release() }
                        finish(false)
                        return@suspendCancellableCoroutine
                    }
                    player.start()
                } catch (_: Exception) {
                    clearActivePlayerIfSame(player)
                    runCatching { player.release() }
                    finish(false)
                }

                cont.invokeOnCancellation {
                    clearActivePlayerIfSame(player)
                    runCatching {
                        if (player.isPlaying) player.stop()
                        player.release()
                    }
                }
            }
        }
    }

    @Synchronized
    private fun setActivePlayer(player: MediaPlayer) {
        releaseMediaPlayerLocked()
        activeMediaPlayer = player
    }

    @Synchronized
    private fun clearActivePlayerIfSame(player: MediaPlayer) {
        if (activeMediaPlayer === player) {
            activeMediaPlayer = null
        }
    }

    private fun releaseMediaPlayer() {
        synchronized(this) {
            releaseMediaPlayerLocked()
        }
    }

    private fun releaseMediaPlayerLocked() {
        val current = activeMediaPlayer ?: return
        activeMediaPlayer = null
        runCatching {
            if (current.isPlaying) {
                current.stop()
            }
        }
        runCatching { current.release() }
    }

    private fun clearPendingCallbacks() {
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        watchdogRunnable = null
        stepDelayRunnable?.let { mainHandler.removeCallbacks(it) }
        stepDelayRunnable = null
    }

    internal fun resolveEdgeVoice(localeTag: String, gender: TtsVoiceGender): String? {
        val lower = localeTag.trim().lowercase(Locale.US)
        return when {
            lower.startsWith("zh") || lower.startsWith("cmn") ->
                if (gender == TtsVoiceGender.MALE) VOICE_ZH_MALE else VOICE_ZH_FEMALE
            lower.startsWith("id") ->
                if (gender == TtsVoiceGender.MALE) "id-ID-ArdiNeural" else "id-ID-GadisNeural"
            lower.startsWith("en") ->
                if (gender == TtsVoiceGender.MALE) "en-US-GuyNeural" else "en-US-JennyNeural"
            lower.startsWith("ja") ->
                if (gender == TtsVoiceGender.MALE) "ja-JP-KeitaNeural" else "ja-JP-NanamiNeural"
            lower.startsWith("ko") ->
                if (gender == TtsVoiceGender.MALE) "ko-KR-InJoonNeural" else "ko-KR-SunHiNeural"
            lower.startsWith("ms") ->
                if (gender == TtsVoiceGender.MALE) "ms-MY-OsmanNeural" else "ms-MY-YasminNeural"
            else -> null
        }
    }

    private fun selectBestAndroidVoice(
        tts: TextToSpeech,
        locale: Locale,
        preferMale: Boolean,
        excludeVoiceName: String?,
    ): Voice? {
        val allVoices = runCatching { tts.voices }.getOrNull() ?: return null
        val targetLang = locale.language.lowercase(Locale.US)
        val matchingLang = allVoices.filter { voice ->
            val vLang = voice.locale?.language?.lowercase(Locale.US).orEmpty()
            val langOk = if (targetLang == "zh" || targetLang == "cmn") {
                vLang == "zh" || vLang == "cmn"
            } else {
                vLang == targetLang
            }
            val notMissing = voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
            langOk && notMissing
        }
        if (matchingLang.isEmpty()) return null

        val pool = if (excludeVoiceName != null && matchingLang.size > 1) {
            matchingLang.filter { it.name != excludeVoiceName }.ifEmpty { matchingLang }
        } else {
            matchingLang
        }

        return pool.maxByOrNull { voice ->
            scoreAndroidVoice(voice, locale, preferMale)
        }
    }

    private fun scoreAndroidVoice(voice: Voice, targetLocale: Locale, preferMale: Boolean): Int {
        var score = 0
        val nameLower = voice.name.lowercase(Locale.US)
        val isMaleToken = MALE_VOICE_TOKENS.any { nameLower.contains(it) }
        val isFemaleToken = FEMALE_VOICE_TOKENS.any { nameLower.contains(it) }

        if (preferMale) {
            if (isMaleToken) score += 1000
            else if (isFemaleToken) score -= 500
        } else {
            if (isFemaleToken) score += 1000
            else if (isMaleToken) score -= 500
        }

        val voiceCountry = voice.locale?.country.orEmpty()
        val targetCountry = targetLocale.country
        if (targetCountry.isNotEmpty() && voiceCountry.equals(targetCountry, ignoreCase = true)) {
            score += 200
        }

        score += when (voice.quality) {
            Voice.QUALITY_VERY_HIGH -> 80
            Voice.QUALITY_HIGH -> 60
            Voice.QUALITY_NORMAL -> 40
            Voice.QUALITY_LOW -> 15
            else -> 0
        }

        // Prioritize local offline voices above gender preference (+1000/-500) so devices behind
        // firewalls (e.g., China) never stall on unreachable Google network voices when offline data exists.
        if (!voice.isNetworkConnectionRequired) {
            score += 2500
        }
        return score
    }

    private const val VOICE_ZH_FEMALE = "zh-CN-XiaoxiaoNeural"
    private const val VOICE_ZH_MALE = "zh-CN-YunxiNeural"

    private val MALE_VOICE_TOKENS = listOf(
        "-ccd-", "-cce-", "-zhd-", "-male", "_male", "yun", "yud",
        "ardi", "guy", "keita", "injoon", "osman",
    )
    private val FEMALE_VOICE_TOKENS = listOf(
        "-ccc-", "-ssa-", "-zhc-", "-female", "_female", "xiao",
        "gadis", "jenny", "nanami", "sunhi", "yasmin",
    )
}
