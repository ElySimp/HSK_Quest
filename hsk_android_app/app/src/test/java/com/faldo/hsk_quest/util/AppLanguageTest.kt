package com.faldo.hsk_quest.util

import com.faldo.hsk_quest.data.local.AppLanguageMode
import com.faldo.hsk_quest.data.local.EngineSettingsManager
import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {

    @Test
    fun `fromId parses known ids and falls back to SYSTEM`() {
        assertEquals(AppLanguageMode.SYSTEM, AppLanguageMode.fromId("system"))
        assertEquals(AppLanguageMode.ENGLISH, AppLanguageMode.fromId("en"))
        assertEquals(AppLanguageMode.CHINESE, AppLanguageMode.fromId("zh"))
        assertEquals(AppLanguageMode.SYSTEM, AppLanguageMode.fromId(null))
        assertEquals(AppLanguageMode.SYSTEM, AppLanguageMode.fromId("ja"))
    }

    @Test
    fun `fromLocaleTags resolves empty, English, and Chinese variants`() {
        assertEquals(AppLanguageMode.SYSTEM, AppLanguageMode.fromLocaleTags(""))
        assertEquals(AppLanguageMode.SYSTEM, AppLanguageMode.fromLocaleTags(null))
        assertEquals(AppLanguageMode.ENGLISH, AppLanguageMode.fromLocaleTags("en"))
        assertEquals(AppLanguageMode.ENGLISH, AppLanguageMode.fromLocaleTags("en-US"))
        assertEquals(AppLanguageMode.CHINESE, AppLanguageMode.fromLocaleTags("zh"))
        assertEquals(AppLanguageMode.CHINESE, AppLanguageMode.fromLocaleTags("zh-CN"))
        assertEquals(AppLanguageMode.CHINESE, AppLanguageMode.fromLocaleTags("zh-Hans-CN"))
        assertEquals(AppLanguageMode.CHINESE, AppLanguageMode.fromLocaleTags("zh-TW"))
    }

    @Test
    fun `resetPlayerPreferences preserves selected app language mode`() {
        val settings = EngineSettingsManager()
        settings.setAppLanguageMode(AppLanguageMode.CHINESE)

        settings.resetPlayerPreferences()

        assertEquals(AppLanguageMode.CHINESE, settings.appLanguageMode.value)
    }
}
