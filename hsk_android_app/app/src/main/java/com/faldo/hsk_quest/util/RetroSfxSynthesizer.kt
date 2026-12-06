package com.faldo.hsk_quest.util

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Synthesizes lightweight retro 16-bit mono WAV SFX clips into cacheDir on demand
 * for mini-games (Blackjack card actions/outcomes and Dragon's Treasure Dive).
 */
object RetroSfxSynthesizer {

    private const val SAMPLE_RATE = 22_050

    fun ensureWavFile(context: Context, key: String): File? {
        return runCatching {
            val dir = File(context.cacheDir, "retro_sfx").apply { mkdirs() }
            val outFile = File(dir, "sfx_$key.wav")
            if (outFile.exists() && outFile.length() > 44L) {
                return outFile
            }
            val pcm = when (key) {
                "card_hit" -> synthCardHit()
                "card_stand" -> synthCardStand()
                "bust" -> synthBust()
                "win" -> synthWin()
                "chest_open" -> synthChestOpen()
                "trap_boom" -> synthTrapBoom()
                else -> return null
            }
            outFile.writeBytes(wrapWavHeader(pcm))
            outFile
        }.getOrNull()
    }

    private fun synthCardHit(): ShortArray {
        val count = (SAMPLE_RATE * 0.065).toInt()
        val rng = Random(42)
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 58.0)
            val snap = sin(2.0 * PI * 740.0 * t) * 0.55
            val flick = (rng.nextDouble() * 2.0 - 1.0) * 0.45 * exp(-t * 90.0)
            ((snap + flick) * env * 22_000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    private fun synthCardStand(): ShortArray {
        val count = (SAMPLE_RATE * 0.14).toInt()
        val half = count / 2
        return ShortArray(count) { i ->
            val localT = (if (i < half) i else i - half).toDouble() / SAMPLE_RATE
            val freq = if (i < half) 392.0 else 523.25
            val env = exp(-localT * 24.0)
            val wave = sin(2.0 * PI * freq * localT) * 0.75 + sin(2.0 * PI * freq * 2.0 * localT) * 0.25
            (wave * env * 18_000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    private fun synthBust(): ShortArray {
        val notes = doubleArrayOf(311.13, 246.94, 155.56)
        val noteSamples = (SAMPLE_RATE * 0.11).toInt()
        val out = ShortArray(notes.size * noteSamples)
        for (n in notes.indices) {
            val freq = notes[n]
            for (i in 0 until noteSamples) {
                val t = i.toDouble() / SAMPLE_RATE
                val env = exp(-t * (if (n == 2) 10.0 else 18.0))
                val sawLike = sin(2.0 * PI * freq * t) + 0.4 * sin(2.0 * PI * freq * 3.0 * t)
                out[n * noteSamples + i] =
                    (sawLike * env * 15_000.0).toInt().coerceIn(-32767, 32767).toShort()
            }
        }
        return out
    }

    private fun synthWin(): ShortArray {
        val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
        val noteSamples = (SAMPLE_RATE * 0.085).toInt()
        val tailSamples = (SAMPLE_RATE * 0.14).toInt()
        val total = (notes.size - 1) * noteSamples + tailSamples
        val out = ShortArray(total)
        for (n in notes.indices) {
            val start = n * noteSamples
            val len = if (n == notes.lastIndex) tailSamples else noteSamples
            val freq = notes[n]
            for (i in 0 until len) {
                val t = i.toDouble() / SAMPLE_RATE
                val env = exp(-t * (if (n == notes.lastIndex) 11.0 else 18.0))
                val wave = sin(2.0 * PI * freq * t) * 0.8 + sin(2.0 * PI * freq * 2.0 * t) * 0.2
                out[start + i] =
                    (wave * env * 20_000.0).toInt().coerceIn(-32767, 32767).toShort()
            }
        }
        return out
    }

    private fun synthChestOpen(): ShortArray {
        val notes = doubleArrayOf(659.25, 830.61, 987.77, 1318.51)
        val noteSamples = (SAMPLE_RATE * 0.065).toInt()
        val tailSamples = (SAMPLE_RATE * 0.12).toInt()
        val total = (notes.size - 1) * noteSamples + tailSamples
        val out = ShortArray(total)
        for (n in notes.indices) {
            val start = n * noteSamples
            val len = if (n == notes.lastIndex) tailSamples else noteSamples
            val freq = notes[n]
            for (i in 0 until len) {
                val t = i.toDouble() / SAMPLE_RATE
                val env = exp(-t * 14.0)
                val chime = sin(2.0 * PI * freq * t) + 0.3 * sin(2.0 * PI * freq * 2.5 * t)
                out[start + i] =
                    (chime * env * 17_000.0).toInt().coerceIn(-32767, 32767).toShort()
            }
        }
        return out
    }

    private fun synthTrapBoom(): ShortArray {
        val count = (SAMPLE_RATE * 0.36).toInt()
        val rng = Random(99)
        var phase = 0.0
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val progress = i.toDouble() / count
            val freq = 165.0 * (1.0 - progress * 0.72)
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val env = exp(-t * 8.5)
            val boom = sin(phase) * 0.65
            val grit = (rng.nextDouble() * 2.0 - 1.0) * 0.45 * exp(-t * 14.0)
            ((boom + grit) * env * 24_000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    private fun wrapWavHeader(samples: ShortArray): ByteArray {
        val dataBytes = samples.size * 2
        val totalChunk = 36 + dataBytes
        val out = ByteArrayOutputStream(44 + dataBytes)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalChunk)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1.toShort()) // PCM format
            putShort(1.toShort()) // Mono
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * 2) // Byte rate
            putShort(2.toShort()) // Block align
            putShort(16.toShort()) // Bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }
        out.write(header.array())
        val pcmBuf = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            pcmBuf.putShort(s)
        }
        out.write(pcmBuf.array())
        return out.toByteArray()
    }
}
