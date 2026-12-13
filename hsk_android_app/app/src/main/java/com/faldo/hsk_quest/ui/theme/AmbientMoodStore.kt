package com.faldo.hsk_quest.ui.theme

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AmbientPalette(
    val accentColor: Int = 0xFFD4AF6A.toInt(),
    val secondaryGlowColor: Int = 0xFF5EEAD4.toInt(),
    val topGlowAlpha: Int = 48,
    val bottomGlowAlpha: Int = 34,
)

/**
 * Application-wide mood store driving Modern mode's Mochy-style ambient background glow
 * and soft chrome tints based on the active Pet, Gacha Spirit, World Map Realm, or Battle state.
 */
class AmbientMoodStore {

    private val _palette = MutableStateFlow(AmbientPalette())
    val palette: StateFlow<AmbientPalette> = _palette.asStateFlow()

    fun updateFromPet(petType: String?, spriteBitmap: Bitmap? = null) {
        val accent = AmbientColorExtractor.extractAccentFromBitmap(spriteBitmap)
            ?: AmbientColorExtractor.colorForPetType(petType)
        _palette.value = AmbientPalette(
            accentColor = accent,
            secondaryGlowColor = AmbientColorExtractor.deriveSecondaryGlow(accent),
            topGlowAlpha = 48,
            bottomGlowAlpha = 32,
        )
    }

    fun updateFromRarity(rarity: String?, spriteBitmap: Bitmap? = null) {
        val rarityTint = AmbientColorExtractor.colorForRarity(rarity)
        val spriteTint = AmbientColorExtractor.extractAccentFromBitmap(spriteBitmap)
        val accent = spriteTint ?: rarityTint
        _palette.value = AmbientPalette(
            accentColor = accent,
            secondaryGlowColor = rarityTint,
            topGlowAlpha = 54,
            bottomGlowAlpha = 38,
        )
    }

    fun updateFromRealm(areaId: Int) {
        val accent = AmbientColorExtractor.colorForRealm(areaId)
        _palette.value = AmbientPalette(
            accentColor = accent,
            secondaryGlowColor = AmbientColorExtractor.deriveSecondaryGlow(accent),
            topGlowAlpha = 46,
            bottomGlowAlpha = 30,
        )
    }

    fun updateForBattle(areaId: Int, isBossEnraged: Boolean) {
        if (isBossEnraged) {
            _palette.value = AmbientPalette(
                accentColor = 0xFFFF6B7A.toInt(),
                secondaryGlowColor = 0xFFFB923C.toInt(),
                topGlowAlpha = 56,
                bottomGlowAlpha = 40,
            )
        } else {
            val base = AmbientColorExtractor.colorForRealm(areaId)
            _palette.value = AmbientPalette(
                accentColor = base,
                secondaryGlowColor = AmbientColorExtractor.deriveSecondaryGlow(base),
                topGlowAlpha = 40,
                bottomGlowAlpha = 26,
            )
        }
    }

    fun resetToDefault() {
        _palette.value = AmbientPalette()
    }
}
