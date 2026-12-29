package com.faldo.hsk_quest.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.faldo.hsk_quest.engine.QuestionEngineMode
import com.faldo.hsk_quest.engine.ResolvedQuestionEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class UiThemeMode(val id: String) {
    LEGACY("legacy"),
    MODERN("modern");

    companion object {
        fun fromId(raw: String?): UiThemeMode {
            return entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: MODERN
        }
    }
}

enum class AppLanguageMode(val id: String, val languageTag: String) {
    SYSTEM("system", ""),
    ENGLISH("en", "en"),
    CHINESE("zh", "zh-CN");

    companion object {
        fun fromId(raw: String?): AppLanguageMode {
            return entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: SYSTEM
        }

        fun fromLocaleTags(tags: String?): AppLanguageMode {
            val clean = tags?.trim().orEmpty()
            return when {
                clean.isEmpty() -> SYSTEM
                clean.startsWith("zh", ignoreCase = true) -> CHINESE
                else -> ENGLISH
            }
        }
    }
}

enum class TtsVoiceGender(val id: String) {
    FEMALE("female"),
    MALE("male");

    companion object {
        fun fromId(raw: String?): TtsVoiceGender {
            return entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: FEMALE
        }
    }
}

enum class DevTtsEngineMode(val id: String) {
    AUTO("auto"),
    FORCE_EDGE("force_edge"),
    FORCE_ANDROID("force_android");

    companion object {
        fun fromId(raw: String?): DevTtsEngineMode {
            return entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: FORCE_ANDROID
        }
    }
}

/**
 * Persists user-facing engine configuration such as the CAT question scheduler mode
 * ([QuestionEngineMode.RULE_BASED] vs [QuestionEngineMode.ML_CAT]) and checks whether
 * optional on-device TFLite assets are bundled.
 */
class EngineSettingsManager private constructor(
    private val prefs: SharedPreferences?,
    private val mlModelReadyProvider: () -> Boolean,
) {

    constructor(context: Context) : this(
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        mlModelReadyProvider = cachedAssetProbe(context.applicationContext, ML_CAT_ASSET_PATH),
    )

    constructor(
        context: Context,
        mlModelReadyProvider: () -> Boolean,
    ) : this(
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        mlModelReadyProvider = mlModelReadyProvider,
    )

    constructor(
        initialMode: QuestionEngineMode = QuestionEngineMode.RULE_BASED,
        mlModelReadyProvider: () -> Boolean = { false },
    ) : this(
        prefs = null,
        mlModelReadyProvider = mlModelReadyProvider,
    ) {
        inMemoryMode = initialMode
        _selectedMode.value = initialMode
    }

    private var inMemoryMode: QuestionEngineMode = QuestionEngineMode.fromId(
        prefs?.getString(KEY_QUESTION_ENGINE_MODE, QuestionEngineMode.RULE_BASED.id)
    )

    private val _selectedMode = MutableStateFlow(inMemoryMode)
    val selectedMode: StateFlow<QuestionEngineMode> = _selectedMode.asStateFlow()

    private val _customBaseUrl = MutableStateFlow(
        prefs?.getString(KEY_CUSTOM_BASE_URL, "")?.trim().orEmpty()
    )
    val customBaseUrl: StateFlow<String> = _customBaseUrl.asStateFlow()

    private val _sfxEnabled = MutableStateFlow(
        prefs?.getBoolean(KEY_SFX_ENABLED, true) ?: true
    )
    val sfxEnabled: StateFlow<Boolean> = _sfxEnabled.asStateFlow()

    private val _sfxVolume = MutableStateFlow(
        (prefs?.getFloat(KEY_SFX_VOLUME, DEFAULT_SFX_VOLUME) ?: DEFAULT_SFX_VOLUME).coerceIn(0f, 1f)
    )
    val sfxVolume: StateFlow<Float> = _sfxVolume.asStateFlow()

    private val _ttsVolume = MutableStateFlow(
        (prefs?.getFloat(KEY_TTS_VOLUME, DEFAULT_TTS_VOLUME) ?: DEFAULT_TTS_VOLUME).coerceIn(0f, 1f)
    )
    val ttsVolume: StateFlow<Float> = _ttsVolume.asStateFlow()

    private val _ttsSpeechRate = MutableStateFlow(
        prefs?.getFloat(KEY_TTS_SPEECH_RATE, DEFAULT_TTS_RATE) ?: DEFAULT_TTS_RATE
    )
    val ttsSpeechRate: StateFlow<Float> = _ttsSpeechRate.asStateFlow()

    private val _ttsVoiceGender = MutableStateFlow(
        TtsVoiceGender.fromId(prefs?.getString(KEY_TTS_VOICE_GENDER, TtsVoiceGender.FEMALE.id))
    )
    val ttsVoiceGender: StateFlow<TtsVoiceGender> = _ttsVoiceGender.asStateFlow()

    private val _devTtsEngineMode = MutableStateFlow(
        DevTtsEngineMode.fromId(prefs?.getString(KEY_DEV_TTS_ENGINE_MODE, DevTtsEngineMode.FORCE_ANDROID.id))
    )
    val devTtsEngineMode: StateFlow<DevTtsEngineMode> = _devTtsEngineMode.asStateFlow()

    private val _edgeTtsLockedVersionCode = MutableStateFlow(
        prefs?.getInt(KEY_EDGE_TTS_LOCKED_VERSION, -1) ?: -1
    )
    val edgeTtsLockedVersionCode: StateFlow<Int> = _edgeTtsLockedVersionCode.asStateFlow()

    private val _edgeTtsLockedReason = MutableStateFlow(
        prefs?.getString(KEY_EDGE_TTS_LOCKED_REASON, "")?.trim().orEmpty()
    )
    val edgeTtsLockedReason: StateFlow<String> = _edgeTtsLockedReason.asStateFlow()

    private val _edgeTtsCooldownUntilMs = MutableStateFlow(
        prefs?.getLong(KEY_EDGE_TTS_COOLDOWN_UNTIL, 0L) ?: 0L
    )
    val edgeTtsCooldownUntilMs: StateFlow<Long> = _edgeTtsCooldownUntilMs.asStateFlow()

    private val _speakingChallengesEnabled = MutableStateFlow(
        prefs?.getBoolean(KEY_SPEAKING_ENABLED, true) ?: true
    )
    val speakingChallengesEnabled: StateFlow<Boolean> = _speakingChallengesEnabled.asStateFlow()

    private val _autoPlayListening = MutableStateFlow(
        prefs?.getBoolean(KEY_AUTO_PLAY_LISTENING, true) ?: true
    )
    val autoPlayListening: StateFlow<Boolean> = _autoPlayListening.asStateFlow()

    private val _hapticsEnabled = MutableStateFlow(
        prefs?.getBoolean(KEY_HAPTICS_ENABLED, true) ?: true
    )
    val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

    private val _reducedMotionEnabled = MutableStateFlow(
        prefs?.getBoolean(KEY_REDUCED_MOTION, false) ?: false
    )
    val reducedMotionEnabled: StateFlow<Boolean> = _reducedMotionEnabled.asStateFlow()

    private val _snowfallEnabled = MutableStateFlow(
        prefs?.getBoolean(KEY_SNOWFALL_ENABLED, true) ?: true
    )
    val snowfallEnabled: StateFlow<Boolean> = _snowfallEnabled.asStateFlow()

    private val _keepScreenAwake = MutableStateFlow(
        prefs?.getBoolean(KEY_KEEP_SCREEN_AWAKE, true) ?: true
    )
    val keepScreenAwake: StateFlow<Boolean> = _keepScreenAwake.asStateFlow()

    private val _uiThemeMode = MutableStateFlow(
        UiThemeMode.fromId(prefs?.getString(KEY_UI_THEME_MODE, UiThemeMode.MODERN.id))
    )
    val uiThemeMode: StateFlow<UiThemeMode> = _uiThemeMode.asStateFlow()

    private val _appLanguageMode = MutableStateFlow(
        AppLanguageMode.fromId(prefs?.getString(KEY_APP_LANGUAGE_MODE, AppLanguageMode.SYSTEM.id))
    )
    val appLanguageMode: StateFlow<AppLanguageMode> = _appLanguageMode.asStateFlow()

    private val _toneColorsEnabled = MutableStateFlow(
        prefs?.getBoolean(KEY_TONE_COLORS_ENABLED, true) ?: true
    )
    val toneColorsEnabled: StateFlow<Boolean> = _toneColorsEnabled.asStateFlow()

    private val _modernHomeGuideDismissed = MutableStateFlow(
        prefs?.getBoolean(KEY_MODERN_HOME_GUIDE_DISMISSED, false) ?: false
    )
    val modernHomeGuideDismissed: StateFlow<Boolean> = _modernHomeGuideDismissed.asStateFlow()

    private var activeDevUsername: String = "guest"
    private val _devModeUnlocked = MutableStateFlow(false)
    val devModeUnlocked: StateFlow<Boolean> = _devModeUnlocked.asStateFlow()

    fun setSfxEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_SFX_ENABLED, enabled)?.apply()
        _sfxEnabled.value = enabled
    }

    fun setSfxVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        prefs?.edit()?.putFloat(KEY_SFX_VOLUME, clamped)?.apply()
        _sfxVolume.value = clamped
    }

    fun setTtsVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        prefs?.edit()?.putFloat(KEY_TTS_VOLUME, clamped)?.apply()
        _ttsVolume.value = clamped
    }

    fun setTtsSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.6f, 1.3f)
        prefs?.edit()?.putFloat(KEY_TTS_SPEECH_RATE, clamped)?.apply()
        _ttsSpeechRate.value = clamped
    }

    fun setTtsVoiceGender(gender: TtsVoiceGender) {
        prefs?.edit()?.putString(KEY_TTS_VOICE_GENDER, gender.id)?.apply()
        _ttsVoiceGender.value = gender
    }

    fun setDevTtsEngineMode(mode: DevTtsEngineMode) {
        prefs?.edit()?.putString(KEY_DEV_TTS_ENGINE_MODE, mode.id)?.apply()
        _devTtsEngineMode.value = mode
    }

    fun effectiveTtsEngineMode(): DevTtsEngineMode {
        return if (_devModeUnlocked.value) _devTtsEngineMode.value else DevTtsEngineMode.FORCE_ANDROID
    }

    fun isEdgeTtsLockedForVersion(currentVersionCode: Int): Boolean {
        val locked = _edgeTtsLockedVersionCode.value
        return locked > 0 && locked == currentVersionCode
    }

    fun isEdgeTtsInCooldown(nowMs: Long = System.currentTimeMillis()): Boolean {
        return _edgeTtsCooldownUntilMs.value > nowMs
    }

    fun lockEdgeTtsForVersion(versionCode: Int, reason: String) {
        prefs?.edit()
            ?.putInt(KEY_EDGE_TTS_LOCKED_VERSION, versionCode)
            ?.putString(KEY_EDGE_TTS_LOCKED_REASON, reason)
            ?.putLong(KEY_EDGE_TTS_COOLDOWN_UNTIL, 0L)
            ?.apply()
        _edgeTtsLockedVersionCode.value = versionCode
        _edgeTtsLockedReason.value = reason
        _edgeTtsCooldownUntilMs.value = 0L
    }

    fun setEdgeTtsCooldown(untilMs: Long, reason: String) {
        prefs?.edit()
            ?.putLong(KEY_EDGE_TTS_COOLDOWN_UNTIL, untilMs)
            ?.putString(KEY_EDGE_TTS_LOCKED_REASON, reason)
            ?.apply()
        _edgeTtsCooldownUntilMs.value = untilMs
        _edgeTtsLockedReason.value = reason
    }

    fun clearEdgeTtsRestrictions() {
        prefs?.edit()
            ?.remove(KEY_EDGE_TTS_LOCKED_VERSION)
            ?.remove(KEY_EDGE_TTS_LOCKED_REASON)
            ?.remove(KEY_EDGE_TTS_COOLDOWN_UNTIL)
            ?.apply()
        _edgeTtsLockedVersionCode.value = -1
        _edgeTtsLockedReason.value = ""
        _edgeTtsCooldownUntilMs.value = 0L
    }

    fun setSpeakingChallengesEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_SPEAKING_ENABLED, enabled)?.apply()
        _speakingChallengesEnabled.value = enabled
    }

    fun setAutoPlayListening(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_AUTO_PLAY_LISTENING, enabled)?.apply()
        _autoPlayListening.value = enabled
    }

    fun setHapticsEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_HAPTICS_ENABLED, enabled)?.apply()
        _hapticsEnabled.value = enabled
    }

    fun setReducedMotionEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_REDUCED_MOTION, enabled)?.apply()
        _reducedMotionEnabled.value = enabled
    }

    fun setSnowfallEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_SNOWFALL_ENABLED, enabled)?.apply()
        _snowfallEnabled.value = enabled
    }

    fun setKeepScreenAwake(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_KEEP_SCREEN_AWAKE, enabled)?.apply()
        _keepScreenAwake.value = enabled
    }

    fun setUiThemeMode(mode: UiThemeMode) {
        prefs?.edit()?.putString(KEY_UI_THEME_MODE, mode.id)?.apply()
        _uiThemeMode.value = mode
    }

    fun setAppLanguageMode(mode: AppLanguageMode) {
        prefs?.edit()?.putString(KEY_APP_LANGUAGE_MODE, mode.id)?.apply()
        _appLanguageMode.value = mode
    }

    fun applyAppLanguage(mode: AppLanguageMode) {
        setAppLanguageMode(mode)
        val localeList = if (mode == AppLanguageMode.SYSTEM) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(mode.languageTag)
        }
        AppCompatDelegate.setApplicationLocales(localeList)
    }

    fun syncAppLanguageFromDelegate() {
        val currentTags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        val resolved = AppLanguageMode.fromLocaleTags(currentTags)
        if (_appLanguageMode.value != resolved) {
            setAppLanguageMode(resolved)
        }
    }

    fun setToneColorsEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_TONE_COLORS_ENABLED, enabled)?.apply()
        _toneColorsEnabled.value = enabled
    }

    fun setModernHomeGuideDismissed(dismissed: Boolean) {
        prefs?.edit()?.putBoolean(KEY_MODERN_HOME_GUIDE_DISMISSED, dismissed)?.apply()
        _modernHomeGuideDismissed.value = dismissed
    }

    /**
     * Resets all player-facing audio, tone color, and comfort preferences to defaults
     * without disturbing Developer Mode state, active UI theme, or custom server URL configuration.
     */
    fun resetPlayerPreferences() {
        setSfxEnabled(true)
        setSfxVolume(DEFAULT_SFX_VOLUME)
        setTtsVolume(DEFAULT_TTS_VOLUME)
        setTtsSpeechRate(DEFAULT_TTS_RATE)
        setTtsVoiceGender(TtsVoiceGender.FEMALE)
        setSpeakingChallengesEnabled(true)
        setAutoPlayListening(true)
        setHapticsEnabled(true)
        setReducedMotionEnabled(false)
        setSnowfallEnabled(true)
        setKeepScreenAwake(true)
        setToneColorsEnabled(true)
    }

    private val inMemoryDevUsers = mutableMapOf<String, Boolean>()
    private val inMemoryDevRevoked = mutableMapOf<String, Boolean>()

    fun refreshDevModeForUser(username: String) {
        val normalized = normalizeDevUser(username)
        activeDevUsername = normalized
        val unlocked = prefs?.getBoolean("$KEY_DEV_MODE_PREFIX$normalized", false)
            ?: (inMemoryDevUsers[normalized] == true)
        _devModeUnlocked.value = unlocked
    }

    fun setDevModeUnlocked(username: String, unlocked: Boolean) {
        val normalized = normalizeDevUser(username)
        activeDevUsername = normalized
        inMemoryDevUsers[normalized] = unlocked
        prefs?.edit()?.putBoolean("$KEY_DEV_MODE_PREFIX$normalized", unlocked)?.apply()
        _devModeUnlocked.value = unlocked
    }

    fun onDevPasscodeVerified(username: String) {
        clearDevModeRevoked(username)
        setDevModeUnlocked(username, true)
    }

    fun exitDevMode(username: String) {
        val normalized = normalizeDevUser(username)
        inMemoryDevRevoked[normalized] = true
        prefs?.edit()?.putBoolean("$KEY_DEV_MODE_REVOKED_PREFIX$normalized", true)?.apply()
        setDevModeUnlocked(normalized, false)
        setDevTtsEngineMode(DevTtsEngineMode.FORCE_ANDROID)
        setCustomBaseUrl("")
    }

    fun clearDevModeRevoked(username: String) {
        val normalized = normalizeDevUser(username)
        inMemoryDevRevoked.remove(normalized)
        prefs?.edit()?.remove("$KEY_DEV_MODE_REVOKED_PREFIX$normalized")?.apply()
    }

    fun isDevModeRevokedFor(username: String): Boolean {
        val normalized = normalizeDevUser(username)
        return prefs?.getBoolean("$KEY_DEV_MODE_REVOKED_PREFIX$normalized", false)
            ?: (inMemoryDevRevoked[normalized] == true)
    }

    fun isDevModeUnlockedFor(username: String): Boolean {
        val normalized = normalizeDevUser(username)
        return prefs?.getBoolean("$KEY_DEV_MODE_PREFIX$normalized", false)
            ?: (inMemoryDevUsers[normalized] == true)
    }

    fun renameDevModeUser(oldUsername: String, newUsername: String) {
        val oldNorm = normalizeDevUser(oldUsername)
        val newNorm = normalizeDevUser(newUsername)
        val oldKey = "$KEY_DEV_MODE_PREFIX$oldNorm"
        val newKey = "$KEY_DEV_MODE_PREFIX$newNorm"
        val oldRevokedKey = "$KEY_DEV_MODE_REVOKED_PREFIX$oldNorm"
        val newRevokedKey = "$KEY_DEV_MODE_REVOKED_PREFIX$newNorm"

        val wasUnlocked = prefs?.getBoolean(oldKey, false)
            ?: (inMemoryDevUsers.remove(oldNorm) == true)
        val wasRevoked = prefs?.getBoolean(oldRevokedKey, false)
            ?: (inMemoryDevRevoked.remove(oldNorm) == true)

        inMemoryDevUsers[newNorm] = wasUnlocked
        if (wasRevoked) {
            inMemoryDevRevoked[newNorm] = true
        } else {
            inMemoryDevRevoked.remove(newNorm)
        }
        prefs?.edit()
            ?.remove(oldKey)
            ?.putBoolean(newKey, wasUnlocked)
            ?.remove(oldRevokedKey)
            ?.apply {
                if (wasRevoked) putBoolean(newRevokedKey, true) else remove(newRevokedKey)
            }
            ?.apply()
        if (activeDevUsername == oldNorm) {
            activeDevUsername = newNorm
            _devModeUnlocked.value = wasUnlocked
        }
    }

    private fun normalizeDevUser(username: String): String =
        username.trim().lowercase().ifEmpty { "guest" }

    val isMlCatModelAvailable: Boolean
        get() = mlModelReadyProvider()

    fun setSelectedMode(mode: QuestionEngineMode) {
        inMemoryMode = mode
        prefs?.edit()?.putString(KEY_QUESTION_ENGINE_MODE, mode.id)?.apply()
        _selectedMode.value = mode
    }

    fun getCustomBaseUrl(): String = _customBaseUrl.value

    /**
     * Validates and persists a custom server URL (or clears it when blank).
     * Returns the normalized URL string on success, or null when the input is malformed.
     */
    fun setCustomBaseUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            prefs?.edit()?.remove(KEY_CUSTOM_BASE_URL)?.apply()
            _customBaseUrl.value = ""
            return ""
        }
        val withScheme = if (
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val parsed = withScheme.toHttpUrlOrNull() ?: return null
        val defaultPort = HttpUrl.defaultPort(parsed.scheme)
        val normalized = buildString {
            append(parsed.scheme)
            append("://")
            append(parsed.host)
            if (parsed.port != defaultPort) {
                append(":")
                append(parsed.port)
            }
        }
        prefs?.edit()?.putString(KEY_CUSTOM_BASE_URL, normalized)?.apply()
        _customBaseUrl.value = normalized
        return normalized
    }

    fun resolveActiveEngine(): ResolvedQuestionEngine {
        return ResolvedQuestionEngine.resolve(
            configuredMode = _selectedMode.value,
            isMlModelReady = isMlCatModelAvailable,
        )
    }

    companion object {
        private const val PREFS_NAME = "hsk_engine_settings_prefs"
        private const val KEY_QUESTION_ENGINE_MODE = "question_engine_mode"
        private const val KEY_CUSTOM_BASE_URL = "custom_base_url"
        private const val KEY_SFX_ENABLED = "sfx_enabled"
        private const val KEY_SFX_VOLUME = "sfx_volume"
        private const val KEY_TTS_VOLUME = "tts_volume"
        private const val KEY_TTS_SPEECH_RATE = "tts_speech_rate"
        private const val KEY_TTS_VOICE_GENDER = "tts_voice_gender"
        private const val KEY_DEV_TTS_ENGINE_MODE = "dev_tts_engine_mode"
        private const val KEY_EDGE_TTS_LOCKED_VERSION = "edge_tts_locked_version_code"
        private const val KEY_EDGE_TTS_LOCKED_REASON = "edge_tts_locked_reason"
        private const val KEY_EDGE_TTS_COOLDOWN_UNTIL = "edge_tts_cooldown_until_ms"
        private const val KEY_SPEAKING_ENABLED = "speaking_challenges_enabled"
        private const val KEY_AUTO_PLAY_LISTENING = "auto_play_listening"
        private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
        private const val KEY_REDUCED_MOTION = "reduced_motion_enabled"
        private const val KEY_SNOWFALL_ENABLED = "snowfall_enabled"
        private const val KEY_KEEP_SCREEN_AWAKE = "keep_screen_awake"
        private const val KEY_UI_THEME_MODE = "ui_theme_mode"
        private const val KEY_APP_LANGUAGE_MODE = "app_language_mode"
        private const val KEY_TONE_COLORS_ENABLED = "tone_colors_enabled"
        private const val KEY_MODERN_HOME_GUIDE_DISMISSED = "modern_home_guide_dismissed"
        private const val KEY_DEV_MODE_PREFIX = "dev_mode_unlocked_"
        private const val KEY_DEV_MODE_REVOKED_PREFIX = "dev_mode_revoked_"
        const val DEFAULT_SFX_VOLUME = 0.8f
        const val DEFAULT_TTS_VOLUME = 0.95f
        const val DEFAULT_TTS_RATE = 0.85f
        const val ML_CAT_ASSET_PATH = "ml/cat_scheduler.tflite"

        private fun cachedAssetProbe(context: Context, assetPath: String): () -> Boolean {
            val appCtx = context.applicationContext
            val cached = lazy { hasBundledAsset(appCtx, assetPath) }
            return { cached.value }
        }

        private fun hasBundledAsset(context: Context, assetPath: String): Boolean {
            return runCatching {
                context.assets.openFd(assetPath).close()
                true
            }.recoverCatching {
                context.assets.open(assetPath).close()
                true
            }.getOrDefault(false)
        }
    }
}
