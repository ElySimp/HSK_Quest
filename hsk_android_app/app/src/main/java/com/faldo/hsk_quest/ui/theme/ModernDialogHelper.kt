package com.faldo.hsk_quest.ui.theme

import android.content.Context
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.faldo.hsk_quest.HskQuestApp
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Builds confirmation dialogs that match the active theme:
 * standard MaterialAlertDialogBuilder in Legacy mode, frosted obsidian pill modal in Modern mode.
 */
object ModernDialogHelper {

    fun createConfirmDialog(
        context: Context,
        title: CharSequence,
        message: CharSequence,
        positiveText: CharSequence,
        negativeText: CharSequence? = "Cancel",
        @DrawableRes iconRes: Int? = null,
        @androidx.annotation.ColorRes iconTintRes: Int? = null,
        isDestructive: Boolean = false,
        cancelable: Boolean = true,
        onPositive: ((DialogInterface) -> Unit)? = null,
        onNegative: ((DialogInterface) -> Unit)? = null,
    ): AlertDialog {
        if (!context.isModernTheme()) {
            val builder = MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setMessage(message)
                .setCancelable(cancelable)
                .setPositiveButton(positiveText) { d, _ -> onPositive?.invoke(d) }
            if (negativeText != null) {
                builder.setNegativeButton(negativeText) { d, _ -> onNegative?.invoke(d) }
            }
            return builder.create()
        }

        val root = LayoutInflater.from(context).inflate(R.layout.dialog_modern_confirm, null, false)
        val iconFrame = root.findViewById<FrameLayout>(R.id.frame_dialog_icon)
        val iconView = root.findViewById<ImageView>(R.id.iv_dialog_icon)
        val tvTitle = root.findViewById<TextView>(R.id.tv_dialog_title)
        val tvMessage = root.findViewById<TextView>(R.id.tv_dialog_message)
        val btnNegative = root.findViewById<MaterialButton>(R.id.btn_dialog_negative)
        val btnPositive = root.findViewById<MaterialButton>(R.id.btn_dialog_positive)

        tvTitle.text = title
        tvMessage.text = message

        if (iconRes != null) {
            iconFrame.visibility = View.VISIBLE
            iconView.setImageResource(iconRes)
            if (iconTintRes != null) {
                iconView.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, iconTintRes))
            } else if (isDestructive) {
                iconView.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.modern_crimson))
            }
        } else {
            iconFrame.visibility = View.GONE
        }

        val settings = (context.applicationContext as? HskQuestApp)?.container?.engineSettingsManager
        if (settings != null) {
            btnNegative.attachSpringPress(settings)
            btnPositive.attachSpringPress(settings)
        }

        if (isDestructive) {
            btnPositive.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.modern_crimson)
            )
            btnPositive.setTextColor(ContextCompat.getColor(context, R.color.modern_bg_obsidian))
        } else {
            btnPositive.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.modern_accent_ivory)
            )
            btnPositive.setTextColor(ContextCompat.getColor(context, R.color.modern_accent_on))
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(root)
            .setCancelable(cancelable)
            .create()

        dialog.setCanceledOnTouchOutside(cancelable)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.68f)
        }

        if (negativeText != null) {
            btnNegative.visibility = View.VISIBLE
            btnNegative.text = negativeText
            btnNegative.setOnClickListener {
                onNegative?.invoke(dialog)
                dialog.dismiss()
            }
        } else {
            btnNegative.visibility = View.GONE
        }

        btnPositive.text = positiveText
        btnPositive.setOnClickListener {
            dialog.dismiss()
            onPositive?.invoke(dialog)
        }

        return dialog
    }
}
