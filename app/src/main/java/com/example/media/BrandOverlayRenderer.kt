package com.example.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

object BrandOverlayRenderer {

    fun resizeToExactPreset(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        if (source.width == targetWidth && source.height == targetHeight) return source
        val output = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val scale = maxOf(
            targetWidth.toFloat() / source.width.toFloat(),
            targetHeight.toFloat() / source.height.toFloat()
        )
        val drawW = source.width * scale
        val drawH = source.height * scale
        val left = (targetWidth - drawW) / 2f
        val top = (targetHeight - drawH) / 2f
        val destRect = RectF(left, top, left + drawW, top + drawH)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, null, destRect, paint)
        return output
    }

    fun applyCrispBrandStamp(
        source: Bitmap,
        businessName: String,
        headline: String,
        offer: String,
        phone: String
    ): Bitmap {
        val result = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)
        val w = result.width.toFloat()
        val h = result.height.toFloat()

        // Bottom dark gradient scrim for guaranteed typography legibility
        val scrimTop = h * 0.62f
        val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, scrimTop, 0f, h,
                intArrayOf(Color.TRANSPARENT, Color.argb(190, 10, 10, 16), Color.argb(240, 10, 10, 16)),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, scrimTop, w, h, scrimPaint)

        // Subtle gold accent border frame
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.argb(155, 229, 185, 76)
            strokeWidth = (w * 0.004f).coerceAtLeast(3f)
        }
        val pad = w * 0.03f
        canvas.drawRoundRect(
            RectF(pad, pad, w - pad, h - pad),
            w * 0.025f,
            w * 0.025f,
            borderPaint
        )

        // Top-right / top-start offer badge if present
        if (offer.isNotBlank()) {
            val badgeTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(14, 14, 20)
                textSize = (w * 0.036f).coerceIn(22f, 64f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val textWidth = badgeTextPaint.measureText(offer.trim())
            val badgePadH = w * 0.03f
            val badgePadV = h * 0.014f
            val badgeW = (textWidth + badgePadH * 2).coerceAtMost(w * 0.72f)
            val badgeH = badgeTextPaint.textSize + badgePadV * 2
            val badgeLeft = w - pad * 1.6f - badgeW
            val badgeTop = pad * 1.6f
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(229, 185, 76)
            }
            canvas.drawRoundRect(
                RectF(badgeLeft, badgeTop, badgeLeft + badgeW, badgeTop + badgeH),
                badgeH / 2f,
                badgeH / 2f,
                badgePaint
            )
            val textY = badgeTop + badgeH / 2f - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
            canvas.drawText(offer.trim(), badgeLeft + badgePadH, textY, badgeTextPaint)
        }

        // Bottom Brand Name + Headline + Phone
        val marginX = w * 0.065f
        val contentWidth = (w - marginX * 2).toInt().coerceAtLeast(100)
        var cursorY = h - pad * 1.7f

        if (phone.isNotBlank()) {
            val phonePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(245, 215, 127)
                textSize = (w * 0.034f).coerceIn(22f, 56f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val phoneLayout = StaticLayout.Builder.obtain(
                phone.trim(), 0, phone.trim().length, phonePaint, contentWidth
            ).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
            cursorY -= phoneLayout.height
            canvas.save()
            canvas.translate(marginX, cursorY)
            phoneLayout.draw(canvas)
            canvas.restore()
            cursorY -= h * 0.015f
        }

        val displayHeadline = headline.trim().ifBlank { businessName.trim() }
        if (displayHeadline.isNotBlank()) {
            val headPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(245, 241, 232)
                textSize = (w * 0.048f).coerceIn(28f, 84f)
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
            val headLayout = StaticLayout.Builder.obtain(
                displayHeadline, 0, displayHeadline.length, headPaint, contentWidth
            ).setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(2).build()
            cursorY -= headLayout.height
            canvas.save()
            canvas.translate(marginX, cursorY)
            headLayout.draw(canvas)
            canvas.restore()
            cursorY -= h * 0.012f
        }

        if (businessName.isNotBlank() && headline.isNotBlank() && !headline.equals(businessName, ignoreCase = true)) {
            val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(229, 185, 76)
                textSize = (w * 0.030f).coerceIn(20f, 50f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                letterSpacing = 0.08f
            }
            val brandLayout = StaticLayout.Builder.obtain(
                businessName.trim().uppercase(), 0, businessName.trim().length, brandPaint, contentWidth
            ).setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(1).build()
            cursorY -= brandLayout.height
            canvas.save()
            canvas.translate(marginX, cursorY)
            brandLayout.draw(canvas)
            canvas.restore()
        }

        return result
    }
}
