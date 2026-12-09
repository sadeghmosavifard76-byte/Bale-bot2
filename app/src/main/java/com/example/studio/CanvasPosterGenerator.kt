package com.example.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R

/**
 * On-device Canvas Poster Generator for CharmYar Content Studio.
 *
 * Produces crisp 1080x1080 (Square) and 1080x1350 (Portrait) bitmaps in 4 curated
 * Leather Atelier themes with proper Persian RTL shaping via [StaticLayout] +
 * [TextDirectionHeuristics.RTL] and bundled Vazirmatn typeface.
 */
object CanvasPosterGenerator {

    fun generatePosterBitmap(
        context: Context,
        spec: PosterSpec,
        backgroundPhoto: Bitmap? = null
    ): Bitmap {
        val width = spec.size.widthPx
        val height = spec.size.heightPx
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val theme = spec.theme

        val vazirRegular = runCatching {
            ResourcesCompat.getFont(context, R.font.vazirmatn)
        }.getOrNull() ?: Typeface.DEFAULT
        val vazirBold = Typeface.create(vazirRegular, Typeface.BOLD)

        // 1. Background gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                theme.bgTopColor, theme.bgBottomColor,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // 2. Subtle radial sheen at top-right corner
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentGoldColor
            alpha = 26
        }
        canvas.drawCircle(width * 0.86f, height * 0.14f, width * 0.36f, sheenPaint)

        // 3. Outer leather stitch frame
        val outerInset = 34f
        val stitchRect = RectF(outerInset, outerInset, width - outerInset, height - outerInset)
        val stitchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = theme.accentGoldColor
            alpha = 185
            strokeWidth = 4f
            pathEffect = DashPathEffect(floatArrayOf(18f, 12f), 0f)
        }
        canvas.drawRoundRect(stitchRect, 42f, 42f, stitchPaint)

        // Inner fine solid accent border
        val innerInset = 50f
        val innerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = theme.accentGoldColor
            alpha = 70
            strokeWidth = 2f
        }
        canvas.drawRoundRect(
            RectF(innerInset, innerInset, width - innerInset, height - innerInset),
            34f, 34f,
            innerBorderPaint
        )

        val contentLeft = 86f
        val contentRight = width - 86f
        val contentWidth = (contentRight - contentLeft).toInt()

        // 4. Top header: Brand badge (right) + optional AI disclosure pill (left)
        val topY = 82f
        val brandText = spec.brandName.trim().ifBlank { "آتلیه چرم دست‌دوز" }
        drawPill(
            canvas = canvas,
            text = brandText,
            typeface = vazirBold,
            textSizePx = 30f,
            bgColor = theme.badgeBgColor,
            textColor = theme.badgeTextColor,
            borderColor = theme.accentGoldColor,
            anchorRightX = contentRight,
            topY = topY
        )

        if (spec.isAiGeneratedVisualOrCopy) {
            drawLeftPill(
                canvas = canvas,
                text = "تولیدشده با هوش مصنوعی",
                typeface = vazirRegular,
                textSizePx = 22f,
                bgColor = theme.cardSurfaceColor,
                textColor = theme.bodyColor,
                borderColor = theme.accentGoldColor,
                anchorLeftX = contentLeft,
                topY = topY + 6f
            )
        }

        // 5. Optional photo / AI artwork showcase area
        val isPortrait = spec.size == PosterSize.PORTRAIT_1080_1350
        val imageTop = 178f
        val imageBottom = if (backgroundPhoto != null) {
            if (isPortrait) 750f else 560f
        } else {
            if (isPortrait) 320f else 245f
        }

        if (backgroundPhoto != null) {
            val photoRect = RectF(contentLeft, imageTop, contentRight, imageBottom)
            val saveCount = canvas.save()
            val clipPath = android.graphics.Path().apply {
                addRoundRect(photoRect, 34f, 34f, android.graphics.Path.Direction.CW)
            }
            canvas.clipPath(clipPath)
            drawCenterCropBitmap(canvas, backgroundPhoto, photoRect)

            // Dark vignette at bottom of image for smooth transition
            val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, photoRect.bottom - 140f, 0f, photoRect.bottom,
                    0x00000000, 0x99000000.toInt(),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(photoRect, vignettePaint)
            canvas.restoreToCount(saveCount)

            val photoBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = theme.accentGoldColor
                alpha = 180
                strokeWidth = 3f
            }
            canvas.drawRoundRect(photoRect, 34f, 34f, photoBorderPaint)
        } else {
            // Decorative golden medallion divider when no photo is provided
            val midY = (imageTop + imageBottom) / 2f
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = theme.accentGoldColor
                alpha = 120
                strokeWidth = 2.5f
            }
            canvas.drawLine(contentLeft + 80f, midY, width / 2f - 46f, midY, linePaint)
            canvas.drawLine(width / 2f + 46f, midY, contentRight - 80f, midY, linePaint)

            val diamondPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = theme.accentGoldColor
                style = Paint.Style.STROKE
                strokeWidth = 4f
            }
            canvas.save()
            canvas.rotate(45f, width / 2f, midY)
            canvas.drawRect(width / 2f - 18f, midY - 18f, width / 2f + 18f, midY + 18f, diamondPaint)
            canvas.restore()
        }

        // 6. Main editorial text card
        val cardTop = imageBottom + 28f
        val footerHeight = 96f
        val cardBottom = height - 80f - footerHeight - 22f
        val cardRect = RectF(contentLeft, cardTop, contentRight, cardBottom)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.cardSurfaceColor
        }
        canvas.drawRoundRect(cardRect, 36f, 36f, cardPaint)

        val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = theme.accentGoldColor
            alpha = 110
            strokeWidth = 2f
        }
        canvas.drawRoundRect(cardRect, 36f, 36f, cardBorderPaint)

        val innerTextPadding = 40f
        val textBoxWidth = (cardRect.width() - innerTextPadding * 2).toInt().coerceAtLeast(200)
        var cursorY = cardRect.top + 38f

        // Title (RTL StaticLayout)
        val titleText = spec.title.trim().ifBlank { "کلکسیون چرم طبیعی دست‌دوز" }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.titleColor
            textSize = if (backgroundPhoto != null) 46f else 56f
            typeface = vazirBold
        }
        val titleLayout = buildRtlLayout(titleText, titlePaint, textBoxWidth, maxLines = 2)
        canvas.save()
        canvas.translate(cardRect.left + innerTextPadding, cursorY)
        titleLayout.draw(canvas)
        canvas.restore()
        cursorY += titleLayout.height + 22f

        // Accent divider inside card (aligned right for RTL)
        val accentBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentGoldColor
        }
        canvas.drawRoundRect(
            RectF(cardRect.right - innerTextPadding - 110f, cursorY, cardRect.right - innerTextPadding, cursorY + 6f),
            3f, 3f,
            accentBarPaint
        )
        cursorY += 24f

        // Subtitle / Body (RTL StaticLayout)
        val bodyText = spec.subtitle.trim().ifBlank {
            "چرم گاوی طبیعی انتخاب‌شده با دوخت دقیق و ضمانت اصالت"
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.bodyColor
            textSize = if (backgroundPhoto != null) 31f else 36f
            typeface = vazirRegular
        }
        val maxBodyLines = if (backgroundPhoto != null) {
            if (isPortrait) 5 else 3
        } else {
            if (isPortrait) 8 else 6
        }
        val bodyLayout = buildRtlLayout(bodyText, bodyPaint, textBoxWidth, maxLines = maxBodyLines)
        canvas.save()
        canvas.translate(cardRect.left + innerTextPadding, cursorY)
        bodyLayout.draw(canvas)
        canvas.restore()

        // 7. Bottom bar: Price pill (right) + CTA text (left)
        val footerTop = cardBottom + 22f
        val footerRect = RectF(contentLeft, footerTop, contentRight, footerTop + footerHeight)
        val footerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.badgeBgColor
        }
        canvas.drawRoundRect(footerRect, 30f, 30f, footerBgPaint)
        canvas.drawRoundRect(footerRect, 30f, 30f, cardBorderPaint)

        val priceText = spec.priceBadge.trim().ifBlank { "استعلام قیمت در پیام‌رسان بله" }
        val pricePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.badgeTextColor
            textSize = 33f
            typeface = vazirBold
        }
        val priceWidth = (footerRect.width() * 0.56f).toInt()
        val priceLayout = buildRtlLayout(priceText, pricePaint, priceWidth, maxLines = 1)
        canvas.save()
        canvas.translate(
            footerRect.right - 34f - priceWidth,
            footerRect.centerY() - priceLayout.height / 2f
        )
        priceLayout.draw(canvas)
        canvas.restore()

        val ctaText = spec.footerCta.trim().ifBlank { "سفارش در بله" }
        val ctaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.titleColor
            textSize = 27f
            typeface = vazirRegular
        }
        val ctaWidth = (footerRect.width() * 0.36f).toInt()
        val ctaLayout = StaticLayout.Builder
            .obtain(ctaText, 0, ctaText.length, ctaPaint, ctaWidth)
            .setAlignment(Layout.Alignment.ALIGN_OPPOSITE)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setMaxLines(1)
            .build()
        canvas.save()
        canvas.translate(
            footerRect.left + 30f,
            footerRect.centerY() - ctaLayout.height / 2f
        )
        ctaLayout.draw(canvas)
        canvas.restore()

        return bitmap
    }

    private fun buildRtlLayout(
        text: String,
        paint: TextPaint,
        widthPx: Int,
        maxLines: Int
    ): StaticLayout {
        return StaticLayout.Builder
            .obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(100))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setLineSpacing(8f, 1.12f)
            .setMaxLines(maxLines)
            .build()
    }

    private fun drawCenterCropBitmap(canvas: Canvas, src: Bitmap, dst: RectF) {
        if (src.width <= 0 || src.height <= 0) return
        val srcRatio = src.width.toFloat() / src.height.toFloat()
        val dstRatio = dst.width() / dst.height()
        val srcRect = if (srcRatio > dstRatio) {
            val scaledWidth = (src.height * dstRatio).toInt()
            val left = ((src.width - scaledWidth) / 2).coerceAtLeast(0)
            Rect(left, 0, (left + scaledWidth).coerceAtMost(src.width), src.height)
        } else {
            val scaledHeight = (src.width / dstRatio).toInt()
            val top = ((src.height - scaledHeight) / 2).coerceAtLeast(0)
            Rect(0, top, src.width, (top + scaledHeight).coerceAtMost(src.height))
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, srcRect, dst, paint)
    }

    private fun drawPill(
        canvas: Canvas,
        text: String,
        typeface: Typeface,
        textSizePx: Float,
        bgColor: Int,
        textColor: Int,
        borderColor: Int,
        anchorRightX: Float,
        topY: Float
    ) {
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = textColor
            this.textSize = textSizePx
            this.typeface = typeface
        }
        val measured = textPaint.measureText(text).toInt().coerceAtLeast(80)
        val padH = 30f
        val padV = 16f
        val layout = buildRtlLayout(text, textPaint, measured + 12, maxLines = 1)
        val rect = RectF(
            (anchorRightX - measured - padH * 2).coerceAtLeast(70f),
            topY,
            anchorRightX,
            topY + layout.height + padV * 2
        )
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = borderColor
            alpha = 150
            strokeWidth = 2f
        }
        canvas.drawRoundRect(rect, 999f, 999f, bgPaint)
        canvas.drawRoundRect(rect, 999f, 999f, strokePaint)
        canvas.save()
        canvas.translate(rect.left + padH - 6f, rect.top + padV)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawLeftPill(
        canvas: Canvas,
        text: String,
        typeface: Typeface,
        textSizePx: Float,
        bgColor: Int,
        textColor: Int,
        borderColor: Int,
        anchorLeftX: Float,
        topY: Float
    ) {
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = textColor
            this.textSize = textSizePx
            this.typeface = typeface
        }
        val measured = textPaint.measureText(text).toInt().coerceAtLeast(80)
        val padH = 22f
        val padV = 12f
        val layout = buildRtlLayout(text, textPaint, measured + 12, maxLines = 1)
        val rect = RectF(
            anchorLeftX,
            topY,
            anchorLeftX + measured + padH * 2,
            topY + layout.height + padV * 2
        )
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = borderColor
            alpha = 110
            strokeWidth = 1.5f
        }
        canvas.drawRoundRect(rect, 999f, 999f, bgPaint)
        canvas.drawRoundRect(rect, 999f, 999f, strokePaint)
        canvas.save()
        canvas.translate(rect.left + padH - 6f, rect.top + padV)
        layout.draw(canvas)
        canvas.restore()
    }
}
