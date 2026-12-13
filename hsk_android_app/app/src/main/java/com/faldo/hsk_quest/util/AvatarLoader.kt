package com.faldo.hsk_quest.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.View
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.load.model.LazyHeaders
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.faldo.hsk_quest.HskQuestApp
import com.faldo.hsk_quest.data.remote.RetrofitClient
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.min

/**
 * Utility for client-side square avatar compression and Glide loading across production HTTPS
 * and local dev tunnels with graceful offline fallback to the per-user cached avatar file.
 */
object AvatarLoader {

    private const val AVATAR_TARGET_PX = 256
    private const val MAX_AVATAR_BYTES = 240 * 1024

    fun localAvatarCacheFile(context: Context, userId: Int): File {
        val dir = File(context.applicationContext.filesDir, "avatars").apply { mkdirs() }
        return File(dir, "user_${userId}.jpg")
    }

    fun resolveAvatarFullUrl(context: Context, avatarUrl: String?): String? {
        val trimmed = avatarUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val customBase = (context.applicationContext as? HskQuestApp)
            ?.container
            ?.engineSettingsManager
            ?.getCustomBaseUrl()
            ?.trim()
            .orEmpty()
        val baseUrl = (customBase.ifEmpty { RetrofitClient.resolveDefaultBaseUrl() }).trimEnd('/')
        val path = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
        return "$baseUrl$path"
    }

    /**
     * Decodes a picked image URI safely, center-crops into a 256x256 square, and compresses to
     * JPEG bytes under the 256 KB server cap.
     */
    fun prepareAvatarBytes(context: Context, uri: Uri): Pair<ByteArray, String>? {
        val resolver = context.contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        while (boundsOpts.outWidth / sampleSize > AVATAR_TARGET_PX * 2 &&
            boundsOpts.outHeight / sampleSize > AVATAR_TARGET_PX * 2
        ) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val cropSize = min(decoded.width, decoded.height)
        val xOffset = ((decoded.width - cropSize) / 2).coerceAtLeast(0)
        val yOffset = ((decoded.height - cropSize) / 2).coerceAtLeast(0)
        val squared = Bitmap.createBitmap(decoded, xOffset, yOffset, cropSize, cropSize)
        if (squared !== decoded) {
            decoded.recycle()
        }

        val scaled = if (squared.width != AVATAR_TARGET_PX || squared.height != AVATAR_TARGET_PX) {
            Bitmap.createScaledBitmap(squared, AVATAR_TARGET_PX, AVATAR_TARGET_PX, true).also {
                if (it !== squared) squared.recycle()
            }
        } else {
            squared
        }

        val out = ByteArrayOutputStream()
        var quality = 88
        do {
            out.reset()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            quality -= 10
        } while (out.size() > MAX_AVATAR_BYTES && quality >= 40)

        scaled.recycle()
        val bytes = out.toByteArray()
        return if (bytes.isNotEmpty() && bytes.size <= MAX_AVATAR_BYTES) {
            bytes to "image/jpeg"
        } else {
            null
        }
    }

    /**
     * Scales an already-cropped square [bitmap] to 256x256 and compresses to JPEG bytes
     * below the 256 KB backend cap without recycling caller's bitmap prematurely if already target size.
     */
    fun compressAvatarBitmap(bitmap: Bitmap): Pair<ByteArray, String>? {
        val scaled = if (bitmap.width != AVATAR_TARGET_PX || bitmap.height != AVATAR_TARGET_PX) {
            Bitmap.createScaledBitmap(bitmap, AVATAR_TARGET_PX, AVATAR_TARGET_PX, true)
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        var quality = 88
        do {
            out.reset()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            quality -= 10
        } while (out.size() > MAX_AVATAR_BYTES && quality >= 40)
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        val bytes = out.toByteArray()
        return if (bytes.isNotEmpty() && bytes.size <= MAX_AVATAR_BYTES) {
            bytes to "image/jpeg"
        } else {
            null
        }
    }

    private fun applyFallbackOrPetSprite(
        imageView: ImageView,
        fallbackView: View?,
        fallbackPetType: String?,
        fallbackPetSpriteKey: String?,
    ) {
        val ctx = imageView.context
        if (!fallbackPetType.isNullOrBlank() || !fallbackPetSpriteKey.isNullOrBlank()) {
            val drawableRes = SpriteAnimator.resolvePetDrawable(ctx, fallbackPetType, fallbackPetSpriteKey)
            val petFrame = SpriteAnimator.extractFrame(ctx, drawableRes, rows = 3, cols = 4, targetRow = 0, targetCol = 0)
            if (petFrame != null) {
                imageView.visibility = View.VISIBLE
                Glide.with(imageView)
                    .load(petFrame)
                    .circleCrop()
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .into(imageView)
                fallbackView?.visibility = View.GONE
                return
            }
        }
        Glide.with(imageView).clear(imageView)
        imageView.setImageDrawable(null)
        imageView.visibility = View.GONE
        fallbackView?.visibility = View.VISIBLE
    }

    /**
     * Loads a player avatar cleanly into [imageView] as a circle.
     * Falls back in priority order: Custom PFP -> Active Pet sprite -> [fallbackView] monogram/icon.
     */
    fun loadAvatar(
        imageView: ImageView,
        fallbackView: View?,
        avatarUrl: String?,
        userId: Int? = null,
        fallbackPetType: String? = null,
        fallbackPetSpriteKey: String? = null,
    ) {
        val ctx = imageView.context
        val localFile = userId?.let { localAvatarCacheFile(ctx, it) }?.takeIf { it.exists() && it.length() > 0L }
        val fullUrl = resolveAvatarFullUrl(ctx, avatarUrl)

        val model: Any? = when {
            fullUrl != null && fullUrl.contains("ngrok", ignoreCase = true) -> GlideUrl(
                fullUrl,
                LazyHeaders.Builder()
                    .addHeader("ngrok-skip-browser-warning", "true")
                    .build(),
            )
            fullUrl != null -> fullUrl
            localFile != null -> localFile
            else -> null
        }

        if (model == null) {
            applyFallbackOrPetSprite(imageView, fallbackView, fallbackPetType, fallbackPetSpriteKey)
            return
        }

        imageView.visibility = View.VISIBLE
        Glide.with(imageView)
            .load(model)
            .circleCrop()
            .diskCacheStrategy(if (model is File) DiskCacheStrategy.NONE else DiskCacheStrategy.AUTOMATIC)
            .skipMemoryCache(model is File)
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    modelArg: Any?,
                    target: Target<Drawable>,
                    isFirstResource: Boolean,
                ): Boolean {
                    if (modelArg !is File && localFile != null) {
                        imageView.post {
                            if (!imageView.isAttachedToWindow) return@post
                            runCatching {
                                Glide.with(imageView)
                                    .load(localFile)
                                    .circleCrop()
                                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                                    .skipMemoryCache(true)
                                    .into(imageView)
                                fallbackView?.visibility = View.GONE
                            }
                        }
                        return true
                    }
                    imageView.post {
                        if (!imageView.isAttachedToWindow) return@post
                        applyFallbackOrPetSprite(imageView, fallbackView, fallbackPetType, fallbackPetSpriteKey)
                    }
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable,
                    modelArg: Any,
                    target: Target<Drawable>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean,
                ): Boolean {
                    fallbackView?.visibility = View.GONE
                    return false
                }
            })
            .into(imageView)
    }
}
