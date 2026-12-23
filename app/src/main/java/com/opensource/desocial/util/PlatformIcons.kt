package com.opensource.desocial.util

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.core.widget.ImageViewCompat
import com.opensource.desocial.R
import com.opensource.desocial.model.Platform

enum class ShortcutIconStyle {
    SHIELD,
    LETTER,
    CATEGORY,
}

object PlatformIcons {

    fun bindShieldIcon(imageView: ImageView, platformId: String) {
        imageView.setImageResource(R.drawable.ic_shield)
        val tintColor = accentColor(imageView.context, platformId)
        ImageViewCompat.setImageTintList(imageView, ColorStateList.valueOf(tintColor))
    }

    fun bindCategoryIcon(imageView: ImageView, platformId: String) {
        imageView.setImageResource(categoryDrawableRes(platformId))
        val tintColor = accentColor(imageView.context, platformId)
        ImageViewCompat.setImageTintList(imageView, ColorStateList.valueOf(tintColor))
    }

    fun buildShieldShortcutBitmap(
        context: Context,
        platformId: String,
        sizePx: Int = 192,
    ): Bitmap {
        return buildVectorShortcutBitmap(
            context = context,
            drawableRes = R.drawable.ic_shield,
            tintColor = accentColor(context, platformId),
            sizePx = sizePx,
        )
    }

    fun buildShortcutBitmap(
        context: Context,
        platform: Platform,
        style: ShortcutIconStyle,
        sizePx: Int = 192,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawShortcutBackground(context, canvas, sizePx)
        drawShortcutForeground(context, canvas, platform, style, sizePx)
        return bitmap
    }

    fun buildForegroundBitmap(
        context: Context,
        platform: Platform,
        style: ShortcutIconStyle,
        sizePx: Int = 192,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawShortcutForeground(context, canvas, platform, style, sizePx)
        return bitmap
    }

    private fun drawShortcutForeground(
        context: Context,
        canvas: Canvas,
        platform: Platform,
        style: ShortcutIconStyle,
        sizePx: Int,
    ) {
        when (style) {
            ShortcutIconStyle.SHIELD -> drawVectorForeground(
                context = context,
                canvas = canvas,
                drawableRes = R.drawable.ic_shield,
                tintColor = accentColor(context, platform.id),
                sizePx = sizePx,
            )
            ShortcutIconStyle.CATEGORY -> drawVectorForeground(
                context = context,
                canvas = canvas,
                drawableRes = categoryDrawableRes(platform.id),
                tintColor = accentColor(context, platform.id),
                sizePx = sizePx,
            )
            ShortcutIconStyle.LETTER -> drawLetterForeground(context, canvas, platform, sizePx)
        }
    }

    private fun buildVectorShortcutBitmap(
        context: Context,
        drawableRes: Int,
        tintColor: Int?,
        sizePx: Int,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawShortcutBackground(context, canvas, sizePx)
        drawVectorForeground(context, canvas, drawableRes, tintColor, sizePx)
        return bitmap
    }

    private fun drawVectorForeground(
        context: Context,
        canvas: Canvas,
        drawableRes: Int,
        tintColor: Int?,
        sizePx: Int,
    ) {
        val drawable = ContextCompat.getDrawable(context, drawableRes)?.mutate() ?: return
        if (tintColor != null) {
            drawable.setTint(tintColor)
        }
        val inset = (sizePx * 0.24f).toInt()
        drawable.setBounds(inset, inset, sizePx - inset, sizePx - inset)
        drawable.draw(canvas)
    }

    private fun drawLetterForeground(
        context: Context,
        canvas: Canvas,
        platform: Platform,
        sizePx: Int,
    ) {
        val letter = platform.name.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizePx * 0.50f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            color = accentColor(context, platform.id)
        }
        val y = sizePx / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(letter, sizePx / 2f, y, textPaint)
    }

    private fun drawShortcutBackground(
        context: Context,
        canvas: Canvas,
        sizePx: Int,
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.bg_screen)
        }
        val radius = sizePx * 0.24f
        canvas.drawRoundRect(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), radius, radius, bgPaint)
    }

    private fun categoryDrawableRes(platformId: String): Int = when (platformId) {
        "youtube" -> R.drawable.ic_video
        "instagram" -> R.drawable.ic_camera
        "twitter" -> R.drawable.ic_chat
        "reddit" -> R.drawable.ic_forum
        else -> R.drawable.ic_shield
    }

    private fun accentColor(context: Context, platformId: String): Int {
        return when (platformId) {
            "youtube" -> "#FF2E3A".toColorInt()
            "instagram" -> "#FF1E6E".toColorInt()
            "reddit" -> "#FF4500".toColorInt()
            "twitter" -> "#1D9BF0".toColorInt()
            else -> ContextCompat.getColor(context, R.color.text_primary)
        }
    }
}
