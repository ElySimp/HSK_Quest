package com.faldo.hsk_quest.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

    @Test
    fun `isNewerVersion handles v prefix, patch numbers, and multi-digit segments`() {
        assertTrue(AppUpdateVersionHelper.isNewerVersion("v1.0.1", "1.0"))
        assertTrue(AppUpdateVersionHelper.isNewerVersion("v1.10.0", "1.2.0"))
        assertTrue(AppUpdateVersionHelper.isNewerVersion("v1.1.0-beta", "1.0"))
        assertFalse(AppUpdateVersionHelper.isNewerVersion("v1.0", "1.0.0"))
        assertFalse(AppUpdateVersionHelper.isNewerVersion("1.0.0", "1.0"))
        assertFalse(AppUpdateVersionHelper.isNewerVersion("v0.9.9", "1.0"))
    }

    @Test
    fun `selectBestApkAsset prefers device ABI and falls back to universal`() {
        val assets = listOf(
            ReleaseApkAsset("checksums.txt", "https://example.com/checksums.txt", 128),
            ReleaseApkAsset("app-universal-release.apk", "https://example.com/universal.apk", 50_000_000),
            ReleaseApkAsset("app-arm64-v8a-release.apk", "https://example.com/arm64.apk", 22_000_000),
        )

        val arm64Choice = AppUpdateVersionHelper.selectBestApkAsset(assets, listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals("app-arm64-v8a-release.apk", arm64Choice?.name)

        val x86Choice = AppUpdateVersionHelper.selectBestApkAsset(assets, listOf("x86_64"))
        assertEquals("app-universal-release.apk", x86Choice?.name)

        val noApkChoice = AppUpdateVersionHelper.selectBestApkAsset(
            listOf(ReleaseApkAsset("notes.txt", "https://example.com/notes.txt", 100)),
            listOf("arm64-v8a"),
        )
        assertNull(noApkChoice)
    }
}
