package com.faldo.hsk_quest.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.faldo.hsk_quest.BuildConfig
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class ReleaseApkAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
)

data class AppUpdateInfo(
    val tagName: String,
    val normalizedVersion: String,
    val releaseName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkAsset: ReleaseApkAsset?,
    val isUpdateAvailable: Boolean,
)

sealed class UpdateCheckState {
    data object Idle : UpdateCheckState()
    data object Checking : UpdateCheckState()
    data class UpToDate(val currentVersion: String, val message: String) : UpdateCheckState()
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckState()
    data class Error(val message: String) : UpdateCheckState()
}

sealed class DownloadState {
    data object Idle : DownloadState()
    data class Downloading(
        val percent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : DownloadState()
    data class ReadyToInstall(val apkFile: File) : DownloadState()
    data class Failed(val message: String) : DownloadState()
}

/**
 * Pure JVM helpers for semantic version comparison and ABI-aware APK selection.
 */
object AppUpdateVersionHelper {

    fun normalizeVersion(raw: String): String {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V")
        return trimmed.substringBefore('-').substringBefore('+').trim()
    }

    fun parseVersionParts(raw: String): List<Int> {
        val normalized = normalizeVersion(raw)
        if (normalized.isEmpty()) return listOf(0)
        return normalized.split('.').map { segment ->
            val digits = segment.takeWhile { it.isDigit() }
            digits.toIntOrNull() ?: 0
        }
    }

    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = parseVersionParts(remoteTag)
        val currentParts = parseVersionParts(currentVersion)
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val remoteVal = remoteParts.getOrElse(i) { 0 }
            val currentVal = currentParts.getOrElse(i) { 0 }
            if (remoteVal != currentVal) {
                return remoteVal > currentVal
            }
        }
        return false
    }

    fun selectBestApkAsset(
        assets: List<ReleaseApkAsset>,
        supportedAbis: List<String>,
    ): ReleaseApkAsset? {
        val apkAssets = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank()
        }
        if (apkAssets.isEmpty()) return null

        for (abi in supportedAbis) {
            val matched = apkAssets.firstOrNull { asset ->
                asset.name.contains(abi, ignoreCase = true)
            }
            if (matched != null) return matched
        }

        return apkAssets.firstOrNull { it.name.contains("universal", ignoreCase = true) }
            ?: apkAssets.first()
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "Unknown size"
        val kb = 1024.0
        val mb = kb * 1024.0
        return when {
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            else -> String.format(Locale.US, "%.0f KB", bytes / kb)
        }
    }
}

/**
 * Checks GitHub Releases for newer MaoCAT versions, downloads ABI-matched APKs to app cache,
 * and launches the Android package installer via FileProvider or opens GitHub Releases in browser.
 */
class AppUpdateManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val apiClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _updateState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val updateState: StateFlow<UpdateCheckState> = _updateState.asStateFlow()

    private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

    fun isTagDismissed(tag: String): Boolean {
        val dismissed = prefs.getString(KEY_DISMISSED_TAG, null)
        return !dismissed.isNullOrBlank() && dismissed == tag.trim()
    }

    fun markTagDismissed(tag: String) {
        prefs.edit().putString(KEY_DISMISSED_TAG, tag.trim()).apply()
    }

    suspend fun checkForUpdate(force: Boolean = false): UpdateCheckState {
        val now = System.currentTimeMillis()
        val lastCheckMs = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        val cached = _updateState.value
        if (!force && (now - lastCheckMs) < CHECK_COOLDOWN_MS &&
            (cached is UpdateCheckState.UpdateAvailable || cached is UpdateCheckState.UpToDate)
        ) {
            return cached
        }

        if (_updateState.value is UpdateCheckState.Checking) {
            return _updateState.value
        }

        _updateState.value = UpdateCheckState.Checking
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url(BuildConfig.GITHUB_RELEASES_API_URL)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "MaoCAT-Android/${BuildConfig.VERSION_NAME}")
                    .get()
                    .build()

                apiClient.newCall(req).execute().use { resp ->
                    when (resp.code) {
                        404 -> UpdateCheckState.UpToDate(
                            currentVersion = BuildConfig.VERSION_NAME,
                            message = "No public releases published yet.",
                        )
                        403 -> UpdateCheckState.Error(
                            "GitHub rate limit reached. Try again later or open GitHub."
                        )
                        !in 200..299 -> UpdateCheckState.Error(
                            "Failed to check updates (HTTP ${resp.code})."
                        )
                        else -> {
                            val body = resp.body?.string().orEmpty()
                            parseReleaseResponse(body)
                        }
                    }
                }
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                UpdateCheckState.Error(err.localizedMessage ?: "Unable to reach GitHub Releases.")
            }
        }

        if (result is UpdateCheckState.UpdateAvailable || result is UpdateCheckState.UpToDate) {
            prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()
        }
        when (result) {
            is UpdateCheckState.UpToDate -> {
                if (_downloadState.value !is DownloadState.Downloading) {
                    _downloadState.value = DownloadState.Idle
                }
            }
            is UpdateCheckState.UpdateAvailable -> {
                val dl = _downloadState.value
                val expectedSafeName = result.info.apkAsset?.name
                    ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    ?.ifBlank { "maocat-update.apk" }
                if (dl is DownloadState.ReadyToInstall &&
                    (!dl.apkFile.exists() || (expectedSafeName != null && dl.apkFile.name != expectedSafeName))
                ) {
                    _downloadState.value = DownloadState.Idle
                }
            }
            else -> Unit
        }
        _updateState.value = result
        return result
    }

    private fun parseReleaseResponse(body: String): UpdateCheckState {
        if (body.isBlank()) {
            return UpdateCheckState.Error("Empty response from GitHub Releases.")
        }
        val root = JsonParser.parseString(body).asJsonObject
        val tagName = root.get("tag_name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (tagName.isEmpty()) {
            return UpdateCheckState.UpToDate(
                currentVersion = BuildConfig.VERSION_NAME,
                message = "No release tag found.",
            )
        }
        val releaseName = root.get("name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            .ifEmpty { tagName }
        val releaseNotes = root.get("body")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val htmlUrl = root.get("html_url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            .ifEmpty { BuildConfig.GITHUB_RELEASES_WEB_URL }

        val assets = buildList {
            val rawAssets = root.getAsJsonArray("assets")
            if (rawAssets != null) {
                for (el in rawAssets) {
                    if (!el.isJsonObject) continue
                    val obj = el.asJsonObject
                    val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                    val url = obj.get("browser_download_url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                    val size = obj.get("size")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                    if (name.isNotEmpty() && url.isNotEmpty()) {
                        add(ReleaseApkAsset(name = name, downloadUrl = url, sizeBytes = size))
                    }
                }
            }
        }

        val isNewer = AppUpdateVersionHelper.isNewerVersion(tagName, BuildConfig.VERSION_NAME)
        val bestAsset = AppUpdateVersionHelper.selectBestApkAsset(assets, Build.SUPPORTED_ABIS.toList())
        val info = AppUpdateInfo(
            tagName = tagName,
            normalizedVersion = AppUpdateVersionHelper.normalizeVersion(tagName),
            releaseName = releaseName,
            releaseNotes = releaseNotes,
            htmlUrl = htmlUrl,
            apkAsset = bestAsset,
            isUpdateAvailable = isNewer,
        )

        return if (isNewer) {
            UpdateCheckState.UpdateAvailable(info)
        } else {
            UpdateCheckState.UpToDate(
                currentVersion = BuildConfig.VERSION_NAME,
                message = "You are on the latest version (v${BuildConfig.VERSION_NAME}).",
            )
        }
    }

    suspend fun downloadApk(asset: ReleaseApkAsset): DownloadState {
        if (_downloadState.value is DownloadState.Downloading) {
            return _downloadState.value
        }
        _downloadState.value = DownloadState.Downloading(0, 0L, asset.sizeBytes)

        val updatesDir = File(appContext.cacheDir, UPDATES_DIR_NAME)
        val safeName = asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "maocat-update.apk" }
        val targetFile = File(updatesDir, safeName)

        val result = withContext(Dispatchers.IO) {
            try {
                if (!updatesDir.exists()) {
                    updatesDir.mkdirs()
                }
                updatesDir.listFiles()?.forEach { oldFile ->
                    if (oldFile.isFile && oldFile.name.endsWith(".apk", ignoreCase = true)) {
                        oldFile.delete()
                    }
                }

                val req = Request.Builder()
                    .url(asset.downloadUrl)
                    .header("User-Agent", "MaoCAT-Android/${BuildConfig.VERSION_NAME}")
                    .get()
                    .build()

                downloadClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext DownloadState.Failed("Download failed (HTTP ${resp.code}).")
                    }
                    val body = resp.body ?: return@withContext DownloadState.Failed("Empty APK payload.")
                    val totalBytes = body.contentLength().takeIf { it > 0L } ?: asset.sizeBytes

                    body.byteStream().use { input ->
                        FileOutputStream(targetFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var downloaded = 0L
                            var lastEmittedPercent = -1
                            var lastEmittedBytes = 0L

                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read

                                val percent = if (totalBytes > 0L) {
                                    ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                } else {
                                    0
                                }
                                if (percent != lastEmittedPercent || (downloaded - lastEmittedBytes) >= 256 * 1024L) {
                                    lastEmittedPercent = percent
                                    lastEmittedBytes = downloaded
                                    _downloadState.value = DownloadState.Downloading(percent, downloaded, totalBytes)
                                }
                            }
                            output.flush()
                        }
                    }

                    if (!targetFile.exists() || targetFile.length() <= 0L) {
                        targetFile.delete()
                        return@withContext DownloadState.Failed("Downloaded APK is empty.")
                    }

                    DownloadState.ReadyToInstall(targetFile)
                }
            } catch (e: CancellationException) {
                targetFile.delete()
                _downloadState.value = DownloadState.Idle
                throw e
            } catch (e: Exception) {
                targetFile.delete()
                DownloadState.Failed(e.localizedMessage ?: "Failed to download APK.")
            }
        }

        _downloadState.value = result
        return result
    }

    fun launchInstaller(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        if (!context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settingsIntent) }
            return false
        }

        return runCatching {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(installIntent)
        }.isSuccess
    }

    fun openGitHubReleases(
        context: Context,
        url: String = BuildConfig.GITHUB_RELEASES_WEB_URL,
    ) {
        val targetUrl = url.trim().ifEmpty { BuildConfig.GITHUB_RELEASES_WEB_URL }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    companion object {
        private const val PREFS_NAME = "app_update_prefs"
        private const val KEY_LAST_CHECK_MS = "last_check_ms"
        private const val KEY_DISMISSED_TAG = "dismissed_tag"
        private const val UPDATES_DIR_NAME = "updates"
        private const val CHECK_COOLDOWN_MS = 6L * 60L * 60L * 1000L
    }
}
