package com.faldo.hsk_quest.util

import com.faldo.hsk_quest.data.local.DevTtsEngineMode
import com.faldo.hsk_quest.data.local.EngineSettingsManager
import com.faldo.hsk_quest.data.local.TtsVoiceGender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeTtsDrmTest {

    @Test
    fun `generateSecMsGecV2 matches Python edge-tts 7_4_2 golden vectors`() {
        assertEquals(
            "2CD23A2CA0B2595A-F3C846C370E05F9CC83ACC5F995C5F5D87A4D0F14CE8936A0F902E64099E38A2",
            EdgeTtsDrm.generateSecMsGecV2(1700000000.0),
        )
        assertEquals(
            "61532C327388B816-4EAB6EA8FCC41E02CA31590AD55132BC848669DD5356B6AA4EE101D780FD3075",
            EdgeTtsDrm.generateSecMsGecV2(1797400000.0),
        )
    }

    @Test
    fun `formatRatePercent maps settings speed presets accurately`() {
        assertEquals("-40%", EdgeTtsDrm.formatRatePercent(0.60f))
        assertEquals("-30%", EdgeTtsDrm.formatRatePercent(0.70f))
        assertEquals("-15%", EdgeTtsDrm.formatRatePercent(0.85f))
        assertEquals("+0%", EdgeTtsDrm.formatRatePercent(1.00f))
        assertEquals("+30%", EdgeTtsDrm.formatRatePercent(1.30f))
    }

    @Test
    fun `toFullVoiceName and buildSsml format and escape cleanly`() {
        assertEquals(
            "Microsoft Server Speech Text to Speech Voice (zh-CN, XiaoxiaoNeural)",
            EdgeTtsDrm.toFullVoiceName("zh-CN-XiaoxiaoNeural"),
        )
        assertEquals(
            "Microsoft Server Speech Text to Speech Voice (zh-CN, YunxiNeural)",
            EdgeTtsDrm.toFullVoiceName("zh-CN-YunxiNeural"),
        )

        val ssml = EdgeTtsDrm.buildSsml("A & B <test>", "zh-CN-XiaoxiaoNeural", "-15%")
        assertTrue(ssml.contains("A &amp; B &lt;test&gt;"))
        assertTrue(ssml.contains("rate='-15%'"))
        assertTrue(ssml.contains("Microsoft Server Speech Text to Speech Voice (zh-CN, XiaoxiaoNeural)"))
    }

    @Test
    fun `evaluateCircuitBreakerAction locks only on 403 when PyPI has newer version`() {
        assertEquals(
            EdgeTtsFailureAction.TEMPORARY_FALLBACK_ONLY,
            EdgeTtsDrm.evaluateCircuitBreakerAction(httpStatusCode = null, latestPypiVersion = "7.5.0"),
        )
        assertEquals(
            EdgeTtsFailureAction.LOCK_UNTIL_APP_UPDATE,
            EdgeTtsDrm.evaluateCircuitBreakerAction(httpStatusCode = 403, latestPypiVersion = "7.5.0"),
        )
        assertEquals(
            EdgeTtsFailureAction.COOLDOWN_30_MIN,
            EdgeTtsDrm.evaluateCircuitBreakerAction(httpStatusCode = 403, latestPypiVersion = "7.4.2"),
        )
        assertEquals(
            EdgeTtsFailureAction.COOLDOWN_30_MIN,
            EdgeTtsDrm.evaluateCircuitBreakerAction(httpStatusCode = 403, latestPypiVersion = null),
        )
    }

    @Test
    fun `engine settings locks per versionCode and exits dev mode cleanly`() {
        val settings = EngineSettingsManager()

        assertFalse(settings.isEdgeTtsLockedForVersion(3))
        settings.lockEdgeTtsForVersion(3, "EdgeTTS updated on PyPI")
        assertTrue(settings.isEdgeTtsLockedForVersion(3))
        assertFalse(settings.isEdgeTtsLockedForVersion(4))

        settings.setTtsVoiceGender(TtsVoiceGender.MALE)
        assertEquals(TtsVoiceGender.MALE, settings.ttsVoiceGender.value)

        assertEquals(DevTtsEngineMode.FORCE_ANDROID, settings.devTtsEngineMode.value)
        assertEquals(DevTtsEngineMode.FORCE_ANDROID, settings.effectiveTtsEngineMode())

        settings.onDevPasscodeVerified("hero")
        assertTrue(settings.devModeUnlocked.value)
        assertFalse(settings.isDevModeRevokedFor("hero"))

        settings.setDevTtsEngineMode(DevTtsEngineMode.FORCE_EDGE)
        assertEquals(DevTtsEngineMode.FORCE_EDGE, settings.effectiveTtsEngineMode())

        settings.exitDevMode("hero")
        assertFalse(settings.devModeUnlocked.value)
        assertTrue(settings.isDevModeRevokedFor("hero"))
        assertEquals(DevTtsEngineMode.FORCE_ANDROID, settings.devTtsEngineMode.value)
        assertEquals(DevTtsEngineMode.FORCE_ANDROID, settings.effectiveTtsEngineMode())

        settings.onDevPasscodeVerified("hero")
        assertTrue(settings.devModeUnlocked.value)
        assertFalse(settings.isDevModeRevokedFor("hero"))
    }
}
