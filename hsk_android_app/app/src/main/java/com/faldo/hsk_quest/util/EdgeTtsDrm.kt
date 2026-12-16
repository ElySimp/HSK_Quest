package com.faldo.hsk_quest.util

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.floor
import kotlin.math.roundToInt

enum class EdgeTtsFailureAction {
    TEMPORARY_FALLBACK_ONLY,
    COOLDOWN_30_MIN,
    LOCK_UNTIL_APP_UPDATE,
}

/**
 * Pure JVM implementation of the EdgeTTS v2 DRM token generator (matching edge-tts 7.4.2),
 * SSML builder, speech-rate mapper, and PyPI-aware circuit-breaker policy.
 */
object EdgeTtsDrm {

    const val BUNDLED_EDGE_TTS_VERSION = "7.4.2"
    const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    const val CHROMIUM_FULL_VERSION = "143.0.3650.75"
    const val CHROMIUM_MAJOR_VERSION = "143"
    const val SEC_MS_GEC_VERSION = "2-$CHROMIUM_FULL_VERSION"
    const val EDGE_WSS_BASE_URL =
        "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1?TrustedClientToken=$TRUSTED_CLIENT_TOKEN"
    const val EDGE_ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold"
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/$CHROMIUM_MAJOR_VERSION.0.0.0 Safari/537.36 " +
            "Edg/$CHROMIUM_MAJOR_VERSION.0.0.0"
    const val PYPI_EDGE_TTS_JSON_URL = "https://pypi.org/pypi/edge-tts/json"
    const val OUTPUT_FORMAT = "audio-24khz-48kbitrate-mono-mp3"

    private const val WIN_EPOCH_SECONDS = 11644473600.0
    private const val MASK_32 = 0xFFFFFFFFL

    private val secureRandom = SecureRandom()

    private val SHA256_INITIAL = longArrayOf(
        0x6A09E667L, 0xBB67AE85L, 0x3C6EF372L, 0xA54FF53AL,
        0x510E527FL, 0x9B05688CL, 0x1F83D9ABL, 0x5BE0CD19L,
    )

    private val SHA256_STATE = longArrayOf(
        0xFD9FBEA2L, 0x91243CE7L, 0xBE499094L, 0xCD2E1E0AL,
        0x6C006F49L, 0x04BD35ABL, 0xFEB0A7E4L, 0x03EFFBD2L,
    )

    private val SHA256_SCHEDULE = longArrayOf(
        0xEB24BF9EL, 0x1558691FL, 0xA0C09EE2L, 0x0CFA32BAL,
        0xA622EE8CL, 0xD1DD9491L, 0xC0DD25A0L, 0xF9E70AB6L,
        0xF0C31573L, 0x7058CE4EL, 0x7188E606L, 0x00E5AB33L,
        0xD258B060L, 0x72766564L,
    )

    private val SHA256_ROUND_CONSTANTS = longArrayOf(
        0x428A2F98L, 0x71374491L, 0xB5C0FBCFL, 0xE9B5DBA5L, 0x3956C25BL, 0x59F111F1L, 0x923F82A4L, 0xAB1C5ED5L,
        0xD807AA98L, 0x12835B01L, 0x243185BEL, 0x550C7DC3L, 0x72BE5D74L, 0x80DEB1FEL, 0x9BDC06A7L, 0xC19BF174L,
        0xE49B69C1L, 0xEFBE4786L, 0x0FC19DC6L, 0x240CA1CCL, 0x2DE92C6FL, 0x4A7484AAL, 0x5CB0A9DCL, 0x76F988DAL,
        0x983E5152L, 0xA831C66DL, 0xB00327C8L, 0xBF597FC7L, 0xC6E00BF3L, 0xD5A79147L, 0x06CA6351L, 0x14292967L,
        0x27B70A85L, 0x2E1B2138L, 0x4D2C6DFCL, 0x53380D13L, 0x650A7354L, 0x766A0ABBL, 0x81C2C92EL, 0x92722C85L,
        0xA2BFE8A1L, 0xA81A664BL, 0xC24B8B70L, 0xC76C51A3L, 0xD192E819L, 0xD6990624L, 0xF40E3585L, 0x106AA070L,
        0x19A4C116L, 0x1E376C08L, 0x2748774CL, 0x34B0BCB5L, 0x391C0CB3L, 0x4ED8AA4AL, 0x5B9CCA4FL, 0x682E6FF3L,
        0x748F82EEL, 0x78A5636FL, 0x84C87814L, 0x8CC70208L, 0x90BEFFFAL, 0xA4506CEBL, 0xBEF9A3F7L, 0xC67178F2L,
    )

    private const val SHA256_ADJUSTMENT = 0xC9DC06A7L
    private const val SHA256_SIGMA0_ADJUSTMENT = 0x059C0B80L
    private const val SHA256_SIGMA1_ADJUSTMENT = 0x000B92C0L

    private val SHA256_BLOCK_CONSTANTS = LongArray(64) { idx ->
        if (idx == 14) SHA256_ADJUSTMENT else SHA256_ROUND_CONSTANTS[idx]
    }

    private val CS64_COEFFS = longArrayOf(
        0xE82E91B1L, 0x44DE24C6L, 0x3BEB65BCL, 0xC89C5933L,
        0x8D1EC211L, 0x314EF5D5L, 0xE92491B1L, 0xF0A5B9D5L,
        0x06064CF3L, 0xDA79FA60L, 0xBED20560L, 0x89F9C9F8L,
        0x35FA38C6L, 0xCB49E3C6L,
    )
    private val CS64_OFFSETS = longArrayOf(
        0xB32700D0L, 0x88DFF51DL, 0x29514038L, 0xB328CBDFL,
        0xD405B4D5L, 0x26E55F3CL, 0x607801C6L, 0x82B2C1FBL,
        0xFA51A3DAL, 0x207CC464L, 0x3C3C74F3L, 0xD2D14B61L,
        0xBB04A2C1L, 0xC5626167L,
    )
    private const val CS64_FACTOR = 0x82893933L
    private const val CS64_ADJUSTMENT0 = 0xF2F90B1AL
    private const val CS64_ADJUSTMENT1 = 0x0B1A0000L

    private val RFC1123_DATE_PATTERNS = listOf(
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEEE, dd-MMM-yy HH:mm:ss zzz",
        "EEE MMM d HH:mm:ss yyyy",
    )

    private fun rotr32(v: Long, n: Int): Long {
        val x = v and MASK_32
        return ((x ushr n) or ((x shl (32 - n)) and MASK_32)) and MASK_32
    }

    private fun rol16(v: Long): Long {
        val x = v and MASK_32
        return (((x shl 16) or (x ushr 16)) and MASK_32)
    }

    private fun sigma0(v: Long): Long {
        val x = v and MASK_32
        return (rotr32(x, 7) xor rotr32(x, 18) xor (x ushr 3)) and MASK_32
    }

    private fun sigma1(v: Long): Long {
        val x = v and MASK_32
        return (rotr32(x, 17) xor rotr32(x, 19) xor (x ushr 10)) and MASK_32
    }

    private fun readBeUint32(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xFFL) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
            (bytes[offset + 3].toLong() and 0xFFL)
    }

    private fun readBeUint24(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            (bytes[offset + 2].toLong() and 0xFFL)
    }

    private fun readLeUint32(bytes: ByteArray, offset: Int): Long {
        return (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
    }

    private fun sha256Rounds(state: LongArray, words: LongArray, firstRound: Int): LongArray {
        var a = state[0]
        var b = state[1]
        var c = state[2]
        var d = state[3]
        var e = state[4]
        var f = state[5]
        var g = state[6]
        var h = state[7]
        val constants = if (firstRound == 14) SHA256_BLOCK_CONSTANTS else SHA256_ROUND_CONSTANTS
        for (index in firstRound until 64) {
            val s1 = rotr32(e, 6) xor rotr32(e, 11) xor rotr32(e, 25)
            val ch = (e and f) xor ((e.inv() and MASK_32) and g)
            val t1 = (h + s1 + ch + constants[index] + words[index]) and MASK_32
            val s0 = rotr32(a, 2) xor rotr32(a, 13) xor rotr32(a, 22)
            val maj = (a and b) xor (a and c) xor (b and c)
            val t2 = (s0 + maj) and MASK_32
            h = g
            g = f
            f = e
            e = (d + t1) and MASK_32
            d = c
            c = b
            b = a
            a = (t1 + t2) and MASK_32
        }
        return longArrayOf(a, b, c, d, e, f, g, h)
    }

    private fun expandSha256Schedule(words: LongArray, firstWord: Int) {
        for (index in firstWord until 64) {
            val x = words[index - 2]
            val y = words[index - 15]
            val s1 = sigma1(x)
            val s0 = sigma0(y)
            words[index] = (s1 + words[index - 7] + s0 + words[index - 16]) and MASK_32
        }
    }

    private fun sha256Init(prefix7: ByteArray): LongArray {
        val words = LongArray(64)
        words[14] = readBeUint24(prefix7, 0)
        words[15] = readBeUint32(prefix7, 3)
        for (index in 16 until 30) {
            var value = SHA256_SCHEDULE[index - 16]
            if (index - 2 >= 14) {
                val s1 = sigma1(words[index - 2])
                value += if (index == 16) (s1 xor SHA256_SIGMA1_ADJUSTMENT) else s1
            }
            if (index - 7 >= 14) {
                value += words[index - 7]
            }
            if (index - 15 >= 14) {
                val s0 = sigma0(words[index - 15])
                value += if (index == 29) (s0 xor SHA256_SIGMA0_ADJUSTMENT) else s0
            }
            words[index] = value and MASK_32
        }
        words[30] = (
            sigma1(words[28]) +
                words[23] +
                sigma0(words[15]) +
                words[14] +
                SHA256_ADJUSTMENT -
                SHA256_ROUND_CONSTANTS[14]
            ) and MASK_32
        expandSha256Schedule(words, 31)
        val working = sha256Rounds(SHA256_STATE, words, 14)
        return LongArray(8) { idx -> (SHA256_INITIAL[idx] + working[idx]) and MASK_32 }
    }

    private fun sha256Digest(data: ByteArray): ByteArray {
        require(data.size >= 7) { "Token salt must contain at least seven bytes" }
        val length = 57 + data.size
        val zeroPadLen = Math.floorMod(55 - length, 64)
        val tail = ByteArray((data.size - 7) + 1 + zeroPadLen + 8)
        System.arraycopy(data, 7, tail, 0, data.size - 7)
        var pos = data.size - 7
        tail[pos++] = 0x80.toByte()
        pos += zeroPadLen
        ByteBuffer.wrap(tail, pos, 8).order(ByteOrder.BIG_ENDIAN).putLong(length.toLong() * 8L)

        val state = sha256Init(data.copyOfRange(0, 7))
        val words = LongArray(64)
        var offset = 0
        while (offset < tail.size) {
            for (i in 0 until 16) {
                words[i] = readBeUint32(tail, offset + i * 4)
            }
            expandSha256Schedule(words, 16)
            val working = sha256Rounds(state, words, 0)
            for (i in 0 until 8) {
                state[i] = (state[i] + working[i]) and MASK_32
            }
            offset += 64
        }

        val out = ByteArray(32)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN)
        for (i in 0 until 8) {
            buf.putInt(state[i].toInt())
        }
        return out
    }

    private fun wordsLe4Even(data: ByteArray): LongArray {
        val padLen = Math.floorMod(-data.size, 4)
        val padded = ByteArray(data.size + padLen)
        System.arraycopy(data, 0, padded, 0, data.size)
        val wordCount = padded.size / 4
        val evenCount = if (wordCount % 2 == 1) wordCount + 1 else wordCount
        val words = LongArray(evenCount)
        for (i in 0 until wordCount) {
            words[i] = readLeUint32(padded, i * 4)
        }
        return words
    }

    private fun cs64Digest(data: ByteArray, digest: ByteArray): Pair<Long, Long> {
        val keyA = readLeUint32(digest, 0) or 1L
        val keyB = readLeUint32(digest, 4) or 1L
        val factor0 = (keyA * CS64_FACTOR) and MASK_32
        val factor1 = (keyB * CS64_FACTOR) and MASK_32

        val prefixed = ByteArray(1 + data.size)
        System.arraycopy(data, 0, prefixed, 1, data.size)
        val extraWords = wordsLe4Even(prefixed)

        val totalLen = CS64_COEFFS.size + extraWords.size
        val terms = LongArray(totalLen)
        val offsets = LongArray(totalLen)
        for (i in CS64_COEFFS.indices) {
            val fac = if (i % 2 == 0) factor0 else factor1
            terms[i] = (CS64_COEFFS[i] * fac) and MASK_32
            offsets[i] = CS64_OFFSETS[i]
        }
        for (i in extraWords.indices) {
            val w = extraWords[i]
            var term = (w * (if (i % 2 == 0) keyA else keyB)) and MASK_32
            var offset = (rol16(w) * (if (i % 2 == 0) 0xEF0569FBL else 0xC31713DBL)) and MASK_32
            if (i == 0) {
                term = (term + ((CS64_ADJUSTMENT0 * factor0) and MASK_32)) and MASK_32
                offset = (offset + CS64_ADJUSTMENT1) and MASK_32
            }
            terms[CS64_COEFFS.size + i] = term
            offsets[CS64_COEFFS.size + i] = offset
        }

        var swapAcc = 0L
        var swapLast = 0L
        var state = 0L
        var acc = 0L
        var index = 0
        while (index < totalLen) {
            val x = terms[index]
            val y = terms[index + 1]

            var t = rol16((offsets[index] + x) and MASK_32)
            var q = (t * 0x76F50F34L) and MASK_32
            swapAcc += ((rol16(q) * 0xC3EFEA97L) + q) and MASK_32

            t = rol16((offsets[index + 1] + y) and MASK_32)
            q = (t * 0x1881CE3CL) and MASK_32
            swapLast = ((rol16(q) * 0x35BD1EC9L) + q) and MASK_32
            swapAcc = (swapAcc + swapLast) and MASK_32

            state = (state * keyA + x) and MASK_32
            state = (rol16(state) * 0xCF98B111L) and MASK_32
            state = (rol16(state) * 0x87085B9FL) and MASK_32
            state = (rol16(state) * 0x12CEB96DL) and MASK_32
            state = (rol16(state) * 0x257E1D83L) and MASK_32
            acc += state

            t = (state * keyB + y) and MASK_32
            t = (rol16(t) * 0xA27416F5L) and MASK_32
            t = (rol16(t) * 0xD38396FFL) and MASK_32
            state = (rol16((rol16(t) * 0x7C932B89L) and MASK_32) * 0xBFA49F69L) and MASK_32
            acc = (acc + state) and MASK_32

            index += 2
        }
        return ((swapLast xor state) and MASK_32) to ((swapAcc xor acc) and MASK_32)
    }

    private fun bytesToUpperHex(bytes: ByteArray): String {
        val hexChars = "0123456789ABCDEF"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(hexChars[v ushr 4])
            sb.append(hexChars[v and 0x0F])
        }
        return sb.toString()
    }

    /**
     * Generates the v2 Sec-MS-GEC token (`<16-hex CS64>-<64-hex SHA256>`),
     * matching Python `edge_tts.drm.generate_sec_ms_gec_v2`.
     */
    fun generateSecMsGecV2(unixTimestampSeconds: Double): String {
        val ticksSeconds = unixTimestampSeconds + WIN_EPOCH_SECONDS
        val roundedSteps = floor(ticksSeconds / 300.0).toLong()
        val winTicks = roundedSteps * 300L * 10_000_000L
        val payload = "$winTicks$TRUSTED_CLIENT_TOKEN".toByteArray(Charsets.US_ASCII)

        val digest = sha256Digest(payload)
        val (csLow, csHigh) = cs64Digest(payload, digest)
        val csBytes = ByteArray(8)
        ByteBuffer.wrap(csBytes)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(csLow.toInt())
            .putInt(csHigh.toInt())

        return "${bytesToUpperHex(csBytes)}-${bytesToUpperHex(digest)}"
    }

    fun generateRandomHex(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        secureRandom.nextBytes(bytes)
        return bytesToUpperHex(bytes)
    }

    fun buildWebSocketUrl(connectionId: String, secMsGec: String): String {
        return "$EDGE_WSS_BASE_URL&ConnectionId=$connectionId" +
            "&Sec-MS-GEC=$secMsGec&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION"
    }

    fun formatJsUtcDate(unixTimestampSeconds: Double): String {
        val millis = (unixTimestampSeconds * 1000.0).toLong()
        val fmt = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(millis))
    }

    fun parseRfc2616DateSeconds(dateHeader: String?): Double? {
        val raw = dateHeader?.trim().orEmpty()
        if (raw.isEmpty()) return null
        for (pattern in RFC1123_DATE_PATTERNS) {
            val fmt = SimpleDateFormat(pattern, Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("UTC")
            val parsed = runCatching { fmt.parse(raw) }.getOrNull()
            if (parsed != null) {
                return parsed.time / 1000.0
            }
        }
        return null
    }

    fun formatRatePercent(speechRate: Float): String {
        val clamped = speechRate.coerceIn(0.5f, 1.5f)
        val deltaPct = ((clamped - 1.0f) * 100.0f).roundToInt().coerceIn(-50, 100)
        return if (deltaPct >= 0) "+$deltaPct%" else "$deltaPct%"
    }

    fun toFullVoiceName(shortVoice: String): String {
        val trimmed = shortVoice.trim()
        if (trimmed.startsWith("Microsoft Server Speech Text to Speech Voice")) {
            return trimmed
        }
        val match = Regex("^([a-z]{2,})-([A-Z]{2,})-(.+Neural)$").matchEntire(trimmed)
            ?: return trimmed
        var region = match.groupValues[2]
        var name = match.groupValues[3]
        val dashIdx = name.indexOf('-')
        if (dashIdx != -1) {
            region = "$region-${name.substring(0, dashIdx)}"
            name = name.substring(dashIdx + 1)
        }
        val lang = match.groupValues[1]
        return "Microsoft Server Speech Text to Speech Voice ($lang-$region, $name)"
    }

    fun sanitizeAndEscapeXml(text: String): String {
        val cleaned = buildString(text.length) {
            for (ch in text) {
                val code = ch.code
                val invalid = (code in 0..8) || (code in 11..12) || (code in 14..31)
                append(if (invalid) ' ' else ch)
            }
        }.trim()
        val escaped = StringBuilder(cleaned.length)
        for (ch in cleaned) {
            when (ch) {
                '&' -> escaped.append("&amp;")
                '<' -> escaped.append("&lt;")
                '>' -> escaped.append("&gt;")
                '"' -> escaped.append("&quot;")
                '\'' -> escaped.append("&apos;")
                else -> escaped.append(ch)
            }
        }
        return escaped.toString()
    }

    fun buildSsml(text: String, shortVoice: String, ratePercent: String): String {
        val fullVoice = toFullVoiceName(shortVoice)
        val escapedText = sanitizeAndEscapeXml(text)
        return "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
            "<voice name='$fullVoice'>" +
            "<prosody pitch='+0Hz' rate='$ratePercent' volume='+0%'>" +
            escapedText +
            "</prosody>" +
            "</voice>" +
            "</speak>"
    }

    /**
     * Decides whether an EdgeTTS failure should permanently lock EdgeTTS until the app is updated,
     * pause temporarily for 30 minutes, or only fall back for the current utterance.
     */
    fun evaluateCircuitBreakerAction(
        httpStatusCode: Int?,
        latestPypiVersion: String?,
        bundledVersion: String = BUNDLED_EDGE_TTS_VERSION,
    ): EdgeTtsFailureAction {
        if (httpStatusCode != 403) {
            return EdgeTtsFailureAction.TEMPORARY_FALLBACK_ONLY
        }
        val remote = latestPypiVersion?.trim().orEmpty()
        if (remote.isNotEmpty() && AppUpdateVersionHelper.isNewerVersion(remote, bundledVersion)) {
            return EdgeTtsFailureAction.LOCK_UNTIL_APP_UPDATE
        }
        return EdgeTtsFailureAction.COOLDOWN_30_MIN
    }
}
