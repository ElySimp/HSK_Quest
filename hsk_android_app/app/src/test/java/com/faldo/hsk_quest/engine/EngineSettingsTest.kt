package com.faldo.hsk_quest.engine

import com.faldo.hsk_quest.data.local.EngineSettingsManager
import com.faldo.hsk_quest.data.local.UiThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineSettingsTest {

    @Test
    fun defaultMode_isRuleBased() {
        val manager = EngineSettingsManager(mlModelReadyProvider = { false })
        assertEquals(QuestionEngineMode.RULE_BASED, manager.selectedMode.value)

        val resolved = manager.resolveActiveEngine()
        assertEquals(QuestionEngineMode.RULE_BASED, resolved.configuredMode)
        assertEquals(QuestionEngineMode.RULE_BASED, resolved.effectiveMode)
        assertFalse(resolved.isFallbackToRuleBased)
    }

    @Test
    fun switchingToMlCat_withoutBundledModel_fallsBackSafelyToRuleBased() {
        val manager = EngineSettingsManager(mlModelReadyProvider = { false })
        manager.setSelectedMode(QuestionEngineMode.ML_CAT)

        assertEquals(QuestionEngineMode.ML_CAT, manager.selectedMode.value)
        val resolved = manager.resolveActiveEngine()
        assertEquals(QuestionEngineMode.ML_CAT, resolved.configuredMode)
        assertEquals(QuestionEngineMode.RULE_BASED, resolved.effectiveMode)
        assertTrue(resolved.isFallbackToRuleBased)
    }

    @Test
    fun switchingToMlCat_whenModelAvailable_activatesMlEngine() {
        var modelPresent = false
        val manager = EngineSettingsManager(mlModelReadyProvider = { modelPresent })
        manager.setSelectedMode(QuestionEngineMode.ML_CAT)
        assertEquals(QuestionEngineMode.RULE_BASED, manager.resolveActiveEngine().effectiveMode)

        modelPresent = true
        val resolved = manager.resolveActiveEngine()
        assertEquals(QuestionEngineMode.ML_CAT, resolved.configuredMode)
        assertEquals(QuestionEngineMode.ML_CAT, resolved.effectiveMode)
        assertFalse(resolved.isFallbackToRuleBased)
    }

    @Test
    fun questionEngineModeFromId_defaultsSafelyOnUnknownIds() {
        assertEquals(QuestionEngineMode.RULE_BASED, QuestionEngineMode.fromId(null))
        assertEquals(QuestionEngineMode.RULE_BASED, QuestionEngineMode.fromId("unknown_mode"))
        assertEquals(QuestionEngineMode.ML_CAT, QuestionEngineMode.fromId("ml_cat"))
    }

    @Test
    fun playerPrefs_updateSfxSpeakingAndClampTtsRate() {
        val manager = EngineSettingsManager(mlModelReadyProvider = { false })

        assertTrue(manager.sfxEnabled.value)
        manager.setSfxEnabled(false)
        assertFalse(manager.sfxEnabled.value)

        assertTrue(manager.speakingChallengesEnabled.value)
        manager.setSpeakingChallengesEnabled(false)
        assertFalse(manager.speakingChallengesEnabled.value)

        assertEquals(EngineSettingsManager.DEFAULT_TTS_RATE, manager.ttsSpeechRate.value, 0.001f)
        manager.setTtsSpeechRate(0.2f)
        assertEquals(0.6f, manager.ttsSpeechRate.value, 0.001f)
        manager.setTtsSpeechRate(2.5f)
        assertEquals(1.3f, manager.ttsSpeechRate.value, 0.001f)
        manager.setTtsSpeechRate(1.05f)
        assertEquals(1.05f, manager.ttsSpeechRate.value, 0.001f)
    }

    @Test
    fun devMode_isIsolatedPerUser() {
        val manager = EngineSettingsManager(mlModelReadyProvider = { false })

        assertFalse(manager.devModeUnlocked.value)
        manager.setDevModeUnlocked("Alice", true)
        assertTrue(manager.devModeUnlocked.value)
        assertTrue(manager.isDevModeUnlockedFor("alice"))

        manager.refreshDevModeForUser("Bob")
        assertFalse(manager.devModeUnlocked.value)
        assertFalse(manager.isDevModeUnlockedFor("bob"))

        manager.refreshDevModeForUser("alice")
        assertTrue(manager.devModeUnlocked.value)
    }

    @Test
    fun playerPrefs_volumesComfortAndResetWorkCorrectly() {
        val manager = EngineSettingsManager(mlModelReadyProvider = { false })

        assertEquals(EngineSettingsManager.DEFAULT_SFX_VOLUME, manager.sfxVolume.value, 0.001f)
        assertEquals(EngineSettingsManager.DEFAULT_TTS_VOLUME, manager.ttsVolume.value, 0.001f)
        assertTrue(manager.autoPlayListening.value)
        assertTrue(manager.hapticsEnabled.value)
        assertFalse(manager.reducedMotionEnabled.value)
        assertTrue(manager.snowfallEnabled.value)
        assertTrue(manager.keepScreenAwake.value)

        manager.setSfxVolume(-0.4f)
        assertEquals(0.0f, manager.sfxVolume.value, 0.001f)
        manager.setSfxVolume(1.8f)
        assertEquals(1.0f, manager.sfxVolume.value, 0.001f)
        manager.setSfxVolume(0.35f)
        assertEquals(0.35f, manager.sfxVolume.value, 0.001f)

        manager.setTtsVolume(-0.1f)
        assertEquals(0.0f, manager.ttsVolume.value, 0.001f)
        manager.setTtsVolume(0.65f)
        assertEquals(0.65f, manager.ttsVolume.value, 0.001f)

        manager.setSfxEnabled(false)
        manager.setSpeakingChallengesEnabled(false)
        manager.setAutoPlayListening(false)
        manager.setHapticsEnabled(false)
        manager.setReducedMotionEnabled(true)
        manager.setSnowfallEnabled(false)
        manager.setKeepScreenAwake(false)
        manager.setTtsSpeechRate(1.2f)

        manager.resetPlayerPreferences()

        assertTrue(manager.sfxEnabled.value)
        assertEquals(EngineSettingsManager.DEFAULT_SFX_VOLUME, manager.sfxVolume.value, 0.001f)
        assertEquals(EngineSettingsManager.DEFAULT_TTS_VOLUME, manager.ttsVolume.value, 0.001f)
        assertEquals(EngineSettingsManager.DEFAULT_TTS_RATE, manager.ttsSpeechRate.value, 0.001f)
        assertTrue(manager.speakingChallengesEnabled.value)
        assertTrue(manager.autoPlayListening.value)
        assertTrue(manager.hapticsEnabled.value)
        assertFalse(manager.reducedMotionEnabled.value)
        assertTrue(manager.snowfallEnabled.value)
        assertTrue(manager.keepScreenAwake.value)
        assertTrue(manager.toneColorsEnabled.value)
    }

    @Test
    fun uiThemeAndToneColors_defaultValuesSwitchAndResetBehavior() {
        val manager = EngineSettingsManager(mlModelReadyProvider = { false })

        // Default theme must be MODERN; tone colors default to ON
        assertEquals(UiThemeMode.MODERN, manager.uiThemeMode.value)
        assertTrue(manager.toneColorsEnabled.value)

        // Parsing theme IDs falls back safely to MODERN and still recognizes LEGACY
        assertEquals(UiThemeMode.MODERN, UiThemeMode.fromId(null))
        assertEquals(UiThemeMode.MODERN, UiThemeMode.fromId("unknown_theme"))
        assertEquals(UiThemeMode.LEGACY, UiThemeMode.fromId("LEGACY"))
        assertEquals(UiThemeMode.MODERN, UiThemeMode.fromId("MODERN"))

        manager.setUiThemeMode(UiThemeMode.LEGACY)
        manager.setToneColorsEnabled(false)
        assertEquals(UiThemeMode.LEGACY, manager.uiThemeMode.value)
        assertFalse(manager.toneColorsEnabled.value)

        // Reset restores toneColorsEnabled to true while preserving chosen UI theme
        manager.resetPlayerPreferences()
        assertTrue(manager.toneColorsEnabled.value)
        assertEquals(UiThemeMode.LEGACY, manager.uiThemeMode.value)
    }

    @Test
    fun resolvedQuestionEngine_shortBattleBadgeFitsCompactly() {
        val ruleBased = ResolvedQuestionEngine.resolve(QuestionEngineMode.RULE_BASED, isMlModelReady = false)
        assertEquals("Engine A · Rules", ruleBased.formatShortBattleBadge())

        val mlReady = ResolvedQuestionEngine.resolve(QuestionEngineMode.ML_CAT, isMlModelReady = true)
        assertEquals("Engine B · ML", mlReady.formatShortBattleBadge())

        val mlFallback = ResolvedQuestionEngine.resolve(QuestionEngineMode.ML_CAT, isMlModelReady = false)
        assertEquals("Eng B → A", mlFallback.formatShortBattleBadge())

        assertTrue(ruleBased.formatShortBattleBadge().length <= 16)
        assertTrue(mlReady.formatShortBattleBadge().length <= 16)
        assertTrue(mlFallback.formatShortBattleBadge().length <= 16)
    }

    @Test
    fun modernHomeGuide_defaultsFalseAndPersistsDismissalInMemory() {
        val manager = EngineSettingsManager(mlModelReadyProvider = { false })
        assertFalse(manager.modernHomeGuideDismissed.value)

        manager.setModernHomeGuideDismissed(true)
        assertTrue(manager.modernHomeGuideDismissed.value)

        manager.resetPlayerPreferences()
        assertTrue(manager.modernHomeGuideDismissed.value)

        manager.setModernHomeGuideDismissed(false)
        assertFalse(manager.modernHomeGuideDismissed.value)
    }
}
