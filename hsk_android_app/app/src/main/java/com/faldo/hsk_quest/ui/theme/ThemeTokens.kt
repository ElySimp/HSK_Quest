package com.faldo.hsk_quest.ui.theme

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.AttrRes
import com.faldo.hsk_quest.R
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Runtime semantic token resolvers allowing programmatic Kotlin views and bottom sheets
 * to honor Legacy vs Modern themes automatically.
 */
object ThemeTokens {

    fun Context.isModernTheme(): Boolean {
        val tv = TypedValue()
        return if (theme.resolveAttribute(R.attr.hqIsModernTheme, tv, true)) {
            tv.data != 0
        } else {
            false
        }
    }

    fun Context.resolveAttrRes(@AttrRes attr: Int, fallbackRes: Int = 0): Int {
        val tv = TypedValue()
        return if (theme.resolveAttribute(attr, tv, true) && tv.resourceId != 0) {
            tv.resourceId
        } else {
            fallbackRes
        }
    }

    fun Context.resolveAttrColor(@AttrRes attr: Int, fallbackColor: Int = Color.WHITE): Int {
        val tv = TypedValue()
        return if (theme.resolveAttribute(attr, tv, true)) {
            if (tv.resourceId != 0) {
                androidx.core.content.ContextCompat.getColor(this, tv.resourceId)
            } else {
                tv.data
            }
        } else {
            fallbackColor
        }
    }

    fun Context.rarityCardRes(rarity: String?): Int {
        val attr = when (rarity?.trim()?.lowercase()) {
            "secret" -> R.attr.hqRaritySecretBg
            "legendary" -> R.attr.hqRarityLegendaryBg
            "epic" -> R.attr.hqRarityEpicBg
            "rare" -> R.attr.hqRarityRareBg
            else -> R.attr.hqRarityCommonBg
        }
        return resolveAttrRes(attr, R.drawable.bg_card_common_border)
    }

    /**
     * Ensures scrollable containers in Modern mode have exact, inset-aware bottom clearance
     * above the Floating Frosted Pill Dock without stacking onto existing XML padding.
     */
    fun View.applyModernFloatingDockPadding(extraDp: Int = 86) {
        if (!context.isModernTheme()) return
        val baseBottom = (getTag(R.id.tag_modern_dock_padded) as? Int) ?: paddingBottom.also {
            setTag(R.id.tag_modern_dock_padded, it)
        }
        if (this is ViewGroup) {
            clipToPadding = false
        }
        val extraPx = (extraDp * resources.displayMetrics.density).toInt()

        fun updateBottom(sysBottom: Int) {
            val targetBottom = maxOf(baseBottom, extraPx + sysBottom)
            if (paddingBottom != targetBottom) {
                setPadding(paddingLeft, paddingTop, paddingRight, targetBottom)
            }
        }

        val currentRootBottom = androidx.core.view.ViewCompat.getRootWindowInsets(this)
            ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())?.bottom ?: 0
        updateBottom(currentRootBottom)

        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val rootBottom = androidx.core.view.ViewCompat.getRootWindowInsets(this)
                ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())?.bottom
                ?: insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).bottom
            updateBottom(rootBottom)
            insets
        }
        if (isAttachedToWindow) {
            androidx.core.view.ViewCompat.requestApplyInsets(this)
        } else {
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    androidx.core.view.ViewCompat.requestApplyInsets(v)
                }

                override fun onViewDetachedFromWindow(v: View) = Unit
            })
        }
    }

    /**
     * Applies Modern frosted sheet backdrop & rounded top chrome to any BottomSheetDialog
     * without duplicating per-dialog XML styles.
     */
    fun BottomSheetDialog.applyModernSheetChrome() {
        val ctx = context
        if (!ctx.isModernTheme()) return
        window?.setDimAmount(0.62f)
        setOnShowListener {
            val sheet = findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
                ?: return@setOnShowListener
            sheet.setBackgroundResource(R.drawable.bg_modern_sheet)
            sheet.clipToOutline = true
        }
    }
}
