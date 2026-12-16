package com.faldo.hsk_quest.util

import android.content.Context
import com.faldo.hsk_quest.BuildConfig
import com.faldo.hsk_quest.data.local.EngineSettingsManager
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

sealed class EdgeTtsSynthResult {
    data class Success(val file: File, val fromCache: Boolean) : EdgeTtsSynthResult()
    data class Http403(val detail: String) : EdgeTtsSynthResult()
    data class Failure(val detail: String, val isNetworkError: Boolean) : EdgeTtsSynthResult()
}

/**
 * Streams 24 kHz neural MP3 audio from EdgeTTS over OkHttp WebSockets with a 25 MB LRU disk cache
 * and PyPI version-aware HTTP 403 circuit-breaker evaluation.
 */
class EdgeTtsClient(context: Context) {

    private val cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME)

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var clockSkewSeconds: Double = 0.0

    private sealed class AttemptOutcome {
        data class Audio(val bytes: ByteArray) : AttemptOutcome()
        data class Rejected403(val dateHeader: String?, val detail: String) : AttemptOutcome()
        data class Error(val detail: String, val isNetworkError: Boolean) : AttemptOutcome()
    }

    suspend fun synthesizeToCacheFile(
        text: String,
        shortVoice: String,
        speechRate: Float,
    ): EdgeTtsSynthResult = withContext(Dispatchers.IO) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            return@withContext EdgeTtsSynthResult.Failure("Empty text", isNetworkError = false)
        }
        val ratePercent = EdgeTtsDrm.formatRatePercent(speechRate)
        val cacheFile = resolveCacheFile(cleanText, shortVoice, ratePercent)
        if (cacheFile.exists() && cacheFile.length() > MIN_VALID_MP3_BYTES) {
            runCatching { cacheFile.setLastModified(System.currentTimeMillis()) }
            return@withContext EdgeTtsSynthResult.Success(cacheFile, fromCache = true)
        }

        val firstAttempt = runAttemptWithTimeout(cleanText, shortVoice, ratePercent)
        val finalOutcome = when (firstAttempt) {
            is AttemptOutcome.Rejected403 -> {
                val serverUnixSec = EdgeTtsDrm.parseRfc2616DateSeconds(firstAttempt.dateHeader)
                if (serverUnixSec != null) {
                    val localUnixSec = System.currentTimeMillis() / 1000.0
                    clockSkewSeconds = serverUnixSec - localUnixSec
                    runAttemptWithTimeout(cleanText, shortVoice, ratePercent)
                } else {
                    firstAttempt
                }
            }
            else -> firstAttempt
        }

        when (finalOutcome) {
            is AttemptOutcome.Audio -> {
                if (finalOutcome.bytes.size <= MIN_VALID_MP3_BYTES) {
                    return@withContext EdgeTtsSynthResult.Failure(
                        "Empty audio stream received from EdgeTTS",
                        isNetworkError = false,
                    )
                }
                writeCacheAtomic(cacheFile, finalOutcome.bytes)
                pruneCacheIfNeeded()
                EdgeTtsSynthResult.Success(cacheFile, fromCache = false)
            }
            is AttemptOutcome.Rejected403 -> {
                EdgeTtsSynthResult.Http403(finalOutcome.detail)
            }
            is AttemptOutcome.Error -> {
                EdgeTtsSynthResult.Failure(finalOutcome.detail, finalOutcome.isNetworkError)
            }
        }
    }

    /**
     * Queries PyPI to check if a newer edge-tts release was published after a confirmed HTTP 403.
     * Locks EdgeTTS until app update only when PyPI confirms a newer version; otherwise applies
     * a 30-minute cooldown so offline/captive-portal users never suffer permanent lockouts.
     */
    suspend fun handleHttp403AndEvaluateLock(
        settings: EngineSettingsManager,
        currentVersionCode: Int,
    ) = withContext(Dispatchers.IO) {
        val latestVersion = fetchLatestPypiEdgeTtsVersion()
        when (EdgeTtsDrm.evaluateCircuitBreakerAction(403, latestVersion)) {
            EdgeTtsFailureAction.LOCK_UNTIL_APP_UPDATE -> {
                settings.lockEdgeTtsForVersion(
                    versionCode = currentVersionCode,
                    reason = "EdgeTTS updated to v$latestVersion (app has v${EdgeTtsDrm.BUNDLED_EDGE_TTS_VERSION}). Update app to restore.",
                )
            }
            EdgeTtsFailureAction.COOLDOWN_30_MIN -> {
                val versionNote = latestVersion?.let { "PyPI v$it" } ?: "PyPI unreachable"
                settings.setEdgeTtsCooldown(
                    untilMs = System.currentTimeMillis() + COOLDOWN_MS,
                    reason = "EdgeTTS temporarily paused (HTTP 403, $versionNote). Retrying in 30m.",
                )
            }
            EdgeTtsFailureAction.TEMPORARY_FALLBACK_ONLY -> Unit
        }
    }

    fun clearCache() {
        if (!cacheDir.exists()) return
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                runCatching { file.delete() }
            }
        }
    }

    private fun fetchLatestPypiEdgeTtsVersion(): String? {
        return runCatching {
            val req = Request.Builder()
                .url(EdgeTtsDrm.PYPI_EDGE_TTS_JSON_URL)
                .header("Accept", "application/json")
                .header("User-Agent", "MaoCAT-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@runCatching null
                val root = JsonParser.parseString(body).asJsonObject
                val info = root.getAsJsonObject("info") ?: return@runCatching null
                info.get("version")?.takeIf { !it.isJsonNull }?.asString?.trim()?.ifEmpty { null }
            }
        }.getOrNull()
    }

    private suspend fun runAttemptWithTimeout(
        text: String,
        shortVoice: String,
        ratePercent: String,
    ): AttemptOutcome {
        return try {
            withTimeout(WS_ATTEMPT_TIMEOUT_MS) {
                attemptWebSocket(text, shortVoice, ratePercent)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AttemptOutcome.Error(e.localizedMessage ?: "EdgeTTS request timed out", isNetworkError = true)
        }
    }

    private suspend fun attemptWebSocket(
        text: String,
        shortVoice: String,
        ratePercent: String,
    ): AttemptOutcome = suspendCancellableCoroutine { cont ->
        val correctedUnixSec = (System.currentTimeMillis() / 1000.0) + clockSkewSeconds
        val connectionId = EdgeTtsDrm.generateRandomHex(16)
        val muid = EdgeTtsDrm.generateRandomHex(16)
        val secMsGec = EdgeTtsDrm.generateSecMsGecV2(correctedUnixSec)
        val wssUrl = EdgeTtsDrm.buildWebSocketUrl(connectionId, secMsGec)
        val jsTimestamp = EdgeTtsDrm.formatJsUtcDate(correctedUnixSec)
        val ssmlBody = EdgeTtsDrm.buildSsml(text, shortVoice, ratePercent)

        val request = Request.Builder()
            .url(wssUrl)
            .header("Pragma", "no-cache")
            .header("Cache-Control", "no-cache")
            .header("Origin", EdgeTtsDrm.EDGE_ORIGIN)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("User-Agent", EdgeTtsDrm.USER_AGENT)
            .header("Cookie", "muid=$muid;")
            .build()

        val audioStream = ByteArrayOutputStream(24 * 1024)
        var settled = false

        val ws = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val speechConfigMsg = "X-Timestamp:$jsTimestamp\r\n" +
                        "Content-Type:application/json; charset=utf-8\r\n" +
                        "Path:speech.config\r\n\r\n" +
                        "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{" +
                        "\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"}," +
                        "\"outputFormat\":\"${EdgeTtsDrm.OUTPUT_FORMAT}\"}}}}\r\n"
                    val ssmlMsg = "X-RequestId:${EdgeTtsDrm.generateRandomHex(16)}\r\n" +
                        "Content-Type:application/ssml+xml\r\n" +
                        "X-Timestamp:${jsTimestamp}Z\r\n" +
                        "Path:ssml\r\n\r\n" +
                        ssmlBody

                    webSocket.send(speechConfigMsg)
                    webSocket.send(ssmlMsg)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val raw = bytes.toByteArray()
                    if (raw.size < 2) return
                    val headerLen = ((raw[0].toInt() and 0xFF) shl 8) or (raw[1].toInt() and 0xFF)
                    val payloadOffset = 2 + headerLen
                    if (payloadOffset > raw.size) return
                    val headerStr = String(raw, 2, headerLen, Charsets.US_ASCII)
                    if (headerStr.contains("Path:audio") && payloadOffset < raw.size) {
                        audioStream.write(raw, payloadOffset, raw.size - payloadOffset)
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.contains("Path:turn.end")) {
                        if (!settled && cont.isActive) {
                            settled = true
                            cont.resume(AttemptOutcome.Audio(audioStream.toByteArray()))
                        }
                        runCatching { webSocket.close(1000, "done") }
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    runCatching { webSocket.close(1000, null) }
                    if (!settled && cont.isActive) {
                        settled = true
                        val data = audioStream.toByteArray()
                        if (data.size > MIN_VALID_MP3_BYTES) {
                            cont.resume(AttemptOutcome.Audio(data))
                        } else {
                            cont.resume(AttemptOutcome.Error("WebSocket closed before audio ($code)", isNetworkError = false))
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!settled && cont.isActive) {
                        settled = true
                        if (response?.code == 403) {
                            cont.resume(
                                AttemptOutcome.Rejected403(
                                    dateHeader = response.header("Date"),
                                    detail = "EdgeTTS handshake rejected (HTTP 403)",
                                )
                            )
                        } else {
                            val msg = response?.let { "HTTP ${it.code}" }
                                ?: (t.localizedMessage ?: "Network unavailable")
                            cont.resume(AttemptOutcome.Error(msg, isNetworkError = t is IOException && response == null))
                        }
                    }
                    runCatching { response?.close() }
                }
            },
        )

        cont.invokeOnCancellation {
            runCatching { ws.cancel() }
        }
    }

    private fun resolveCacheFile(text: String, shortVoice: String, ratePercent: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("v2|$shortVoice|$ratePercent|$text".toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$name.mp3")
    }

    private fun writeCacheAtomic(target: File, bytes: ByteArray) {
        runCatching {
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        }
    }

    private fun pruneCacheIfNeeded() {
        runCatching {
            val files = cacheDir.listFiles()?.filter { it.isFile && it.name.endsWith(".mp3") } ?: return
            var totalBytes = files.sumOf { it.length() }
            if (totalBytes <= MAX_CACHE_BYTES) return
            val oldestFirst = files.sortedBy { it.lastModified() }
            for (f in oldestFirst) {
                if (totalBytes <= TARGET_PRUNE_BYTES) break
                val size = f.length()
                if (f.delete()) {
                    totalBytes -= size
                }
            }
        }
    }

    companion object {
        private const val CACHE_DIR_NAME = "edge_tts_cache"
        private const val MAX_CACHE_BYTES = 25L * 1024L * 1024L
        private const val TARGET_PRUNE_BYTES = 20L * 1024L * 1024L
        private const val MIN_VALID_MP3_BYTES = 128
        private const val WS_ATTEMPT_TIMEOUT_MS = 6_500L
        private const val COOLDOWN_MS = 30L * 60L * 1000L
    }
}
