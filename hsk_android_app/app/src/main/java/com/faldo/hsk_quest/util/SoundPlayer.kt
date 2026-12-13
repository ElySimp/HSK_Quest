package com.faldo.hsk_quest.util

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.annotation.RawRes
import com.faldo.hsk_quest.R
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Short retro sound effects bundled in res/raw or synthesized cleanly into cache. */
enum class Sfx(@param:RawRes val resId: Int? = null, val synthesizedKey: String? = null) {
    CORRECT(resId = R.raw.sfx_correct),
    WRONG(resId = R.raw.sfx_wrong),
    HIT(resId = R.raw.sfx_hit),
    CRIT(resId = R.raw.sfx_crit),
    MONSTER_DEFEAT(resId = R.raw.sfx_monster_defeat),
    COIN(resId = R.raw.sfx_coin),
    POTION(resId = R.raw.sfx_potion),
    GACHA_SUMMON(resId = R.raw.sfx_gacha_summon),
    LEVEL_UP(resId = R.raw.sfx_level_up),
    CARD_HIT(synthesizedKey = "card_hit"),
    CARD_STAND(synthesizedKey = "card_stand"),
    BUST(synthesizedKey = "bust"),
    WIN(synthesizedKey = "win"),
    CHEST_OPEN(synthesizedKey = "chest_open"),
    TRAP_BOOM(synthesizedKey = "trap_boom"),
}

/**
 * Thin SoundPool wrapper that preloads every [Sfx] once and plays them at user-configured volume.
 */
class SoundPlayer(
    context: Context,
    private val isSfxEnabled: () -> Boolean = { true },
    private val sfxVolumeProvider: () -> Float = { DEFAULT_VOLUME },
) {

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(MAX_STREAMS)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    private val soundIds = ConcurrentHashMap<Sfx, Int>()
    private val loadedIds = ConcurrentHashMap.newKeySet<Int>()
    private val synthExecutor = Executors.newSingleThreadExecutor()

    init {
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) loadedIds.add(sampleId)
        }
        val appContext = context.applicationContext
        Sfx.values().forEach { sfx ->
            val rawId = sfx.resId
            if (rawId != null) {
                soundIds[sfx] = soundPool.load(appContext, rawId, 1)
            } else {
                val key = sfx.synthesizedKey
                if (!key.isNullOrBlank()) {
                    synthExecutor.execute {
                        RetroSfxSynthesizer.ensureWavFile(appContext, key)?.let { wavFile ->
                            soundIds[sfx] = soundPool.load(wavFile.absolutePath, 1)
                        }
                    }
                }
            }
        }
    }

    fun play(
        sfx: Sfx,
        volumeMultiplier: Float = 1f,
        rate: Float = 1f,
    ) {
        if (!isSfxEnabled()) return
        val effectiveVolume = (sfxVolumeProvider().coerceIn(0f, 1f) * volumeMultiplier).coerceIn(0f, 1f)
        if (effectiveVolume <= 0.001f) return
        val soundId = soundIds[sfx] ?: return
        if (soundId !in loadedIds) return
        soundPool.play(soundId, effectiveVolume, effectiveVolume, 1, 0, rate.coerceIn(0.5f, 2.0f))
    }

    fun release() {
        synthExecutor.shutdownNow()
        soundPool.release()
        soundIds.clear()
        loadedIds.clear()
    }

    private companion object {
        const val MAX_STREAMS = 4
        const val DEFAULT_VOLUME = 0.8f
    }
}
