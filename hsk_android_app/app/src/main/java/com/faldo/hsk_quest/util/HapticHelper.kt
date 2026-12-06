package com.faldo.hsk_quest.util

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import com.faldo.hsk_quest.data.local.EngineSettingsManager

/**
 * Permission-free tactile feedback helper governed by user Haptic Feedback settings.
 */
object HapticHelper {

    fun light(view: View?, settings: EngineSettingsManager) {
        if (view == null || !settings.hapticsEnabled.value) return
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun success(view: View?, settings: EngineSettingsManager) {
        if (view == null || !settings.hapticsEnabled.value) return
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(code)
    }

    fun error(view: View?, settings: EngineSettingsManager) {
        if (view == null || !settings.hapticsEnabled.value) return
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(code)
    }
}
