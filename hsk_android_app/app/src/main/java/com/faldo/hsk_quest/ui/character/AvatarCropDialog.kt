package com.faldo.hsk_quest.ui.character

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.ColorDrawable
import android.media.ExifInterface
import android.net.Uri
import android.view.LayoutInflater
import androidx.appcompat.app.AlertDialog
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.util.AvatarLoader
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.max

/**
 * Decodes a photo URI safely with EXIF orientation and displays an interactive circular crop modal.
 */
object AvatarCropDialog {

    private const val MAX_DECODE_DIM = 1440

    fun decodeOrientedBitmap(context: Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_DECODE_DIM) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        } ?: return null

        val rotationDegrees = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)

        if (rotationDegrees == 0f) return decoded
        val matrix = Matrix().apply { postRotate(rotationDegrees) }
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
            if (it !== decoded) decoded.recycle()
        }
    }

    fun show(
        context: Context,
        bitmap: Bitmap,
        onCropped: (bytes: ByteArray, mimeType: String) -> Unit,
    ): AlertDialog {
        val root = LayoutInflater.from(context).inflate(R.layout.dialog_avatar_crop_modern, null, false)
        val cropView = root.findViewById<CropImageView>(R.id.crop_image_view)
        val btnCancel = root.findViewById<MaterialButton>(R.id.btn_crop_cancel)
        val btnSave = root.findViewById<MaterialButton>(R.id.btn_crop_save)

        cropView.setImageBitmap(bitmap)
        val app = context.applicationContext as? com.faldo.hsk_quest.HskQuestApp
        app?.container?.engineSettingsManager?.let { settings ->
            btnCancel.attachSpringPress(settings)
            btnSave.attachSpringPress(settings)
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(root)
            .setCancelable(true)
            .create()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.75f)
        }
        btnCancel.setOnClickListener {
            dialog.dismiss()
        }
        btnSave.setOnClickListener {
            val squared = cropView.cropSquareBitmap(256)
            val prepared = squared?.let { AvatarLoader.compressAvatarBitmap(it) }
            squared?.recycle()
            dialog.dismiss()
            if (prepared != null) {
                onCropped(prepared.first, prepared.second)
            }
        }
        dialog.setOnDismissListener {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
        dialog.show()
        return dialog
    }
}
