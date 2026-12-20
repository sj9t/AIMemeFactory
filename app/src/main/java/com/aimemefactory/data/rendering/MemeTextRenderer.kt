package com.aimemefactory.data.rendering

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.aimemefactory.domain.model.MemeLayer
import com.aimemefactory.domain.model.MemeTextAlignment
import java.util.Locale
import kotlin.math.ceil

/**
 * Renders [MemeLayer.TextLayer] using Android's [StaticLayout] + HarfBuzz text shaping so
 * Hindi (Devanagari conjuncts & matras), Hinglish, and English all shape cleanly across both
 * live Compose preview and offscreen high-res bitmap export.
 */
object MemeTextRenderer {

    data class MeasuredTextBox(
        val layout: StaticLayout,
        val contentWidth: Float,
        val contentHeight: Float,
    )

    fun measureTextLayer(
        layer: MemeLayer.TextLayer,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        typeface: Typeface,
    ): MeasuredTextBox {
        val displayText = if (layer.style.isAllCaps) {
            layer.text.uppercase(Locale.getDefault())
        } else {
            layer.text
        }
        val safeText = displayText.ifEmpty { " " }

        val textSizePx = (layer.style.fontSizeFraction * canvasHeightPx).coerceAtLeast(10f)
        val maxLayoutWidth = (layer.maxWidthFraction * canvasWidthPx).toInt().coerceAtLeast(48)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textSize = textSizePx
            isSubpixelText = true
        }

        val alignment = when (layer.style.alignment) {
            MemeTextAlignment.START -> Layout.Alignment.ALIGN_NORMAL
            MemeTextAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
            MemeTextAlignment.END -> Layout.Alignment.ALIGN_OPPOSITE
        }

        val layout = StaticLayout.Builder
            .obtain(safeText, 0, safeText.length, paint, maxLayoutWidth)
            .setAlignment(alignment)
            .setLineSpacing(0f, layer.style.lineSpacingMultiplier.coerceIn(0.8f, 2f))
            .setIncludePad(true)
            .build()

        var maxLineW = 0f
        for (i in 0 until layout.lineCount) {
            maxLineW = maxOf(maxLineW, layout.getLineWidth(i))
        }
        val contentW = ceil(maxLineW).coerceAtLeast(24f)
        val contentH = layout.height.toFloat().coerceAtLeast(textSizePx)

        return MeasuredTextBox(
            layout = layout,
            contentWidth = contentW,
            contentHeight = contentH,
        )
    }

    /**
     * Draws a [MemeLayer.TextLayer] centered at `(layer.x * canvasWidthPx, layer.y * canvasHeightPx)`.
     * Returns the unrotated content box `(width, height)` in canvas pixels at `scale = 1`
     * for optional selection chrome rendering.
     */
    fun drawTextLayer(
        canvas: Canvas,
        layer: MemeLayer.TextLayer,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        typeface: Typeface,
    ): Pair<Float, Float> {
        val measured = measureTextLayer(layer, canvasWidthPx, canvasHeightPx, typeface)
        val layout = measured.layout
        val alphaInt = (layer.opacity * 255f).toInt().coerceIn(0, 255)
        val textSizePx = layout.paint.textSize

        val centerX = layer.x * canvasWidthPx
        val centerY = layer.y * canvasHeightPx

        canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(layer.rotationDegrees)
        canvas.scale(layer.scale, layer.scale)

        // Translate so the StaticLayout's box is centered at local origin (0, 0)
        val halfLayoutW = layout.width / 2f
        val halfLayoutH = layout.height / 2f

        // Optional background pill behind text content
        val bgColor = layer.style.backgroundColorArgb
        if (bgColor != null && layer.text.isNotEmpty()) {
            val padX = textSizePx * 0.35f
            val padY = textSizePx * 0.18f
            val pillHalfW = (measured.contentWidth / 2f) + padX
            val pillHalfH = (halfLayoutH) + padY
            val radius = layer.style.backgroundCornerRadiusDp * (canvasHeightPx / 420f).coerceAtLeast(0.5f)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = multiplyAlpha(bgColor.toInt(), alphaInt)
            }
            canvas.drawRoundRect(
                RectF(-pillHalfW, -pillHalfH, pillHalfW, pillHalfH),
                radius,
                radius,
                bgPaint,
            )
        }

        canvas.translate(-halfLayoutW, -halfLayoutH)

        // Pass 1: Stroke + Drop Shadow (keeps Devanagari matras intact when drawn as whole layout)
        val strokeWidthPx = (layer.style.strokeWidthFraction * textSizePx).coerceAtLeast(0f)
        val shadowScale = (canvasHeightPx / 500f).coerceAtLeast(0.6f)
        val shadowRadiusPx = (layer.style.shadowRadius * shadowScale).coerceAtLeast(0f)

        if (strokeWidthPx > 0.25f) {
            val strokePaint = layout.paint
            strokePaint.style = Paint.Style.STROKE
            strokePaint.strokeWidth = strokeWidthPx * 2f
            strokePaint.strokeJoin = Paint.Join.ROUND
            strokePaint.strokeCap = Paint.Cap.ROUND
            strokePaint.color = multiplyAlpha(layer.style.strokeColorArgb.toInt(), alphaInt)
            if (shadowRadiusPx > 0.1f) {
                strokePaint.setShadowLayer(
                    shadowRadiusPx,
                    layer.style.shadowOffsetX * shadowScale,
                    layer.style.shadowOffsetY * shadowScale,
                    multiplyAlpha(layer.style.shadowColorArgb.toInt(), alphaInt),
                )
            } else {
                strokePaint.clearShadowLayer()
            }
            layout.draw(canvas)
        }

        // Pass 2: Crisp Fill
        val fillPaint = layout.paint
        fillPaint.style = Paint.Style.FILL
        fillPaint.strokeWidth = 0f
        fillPaint.color = multiplyAlpha(layer.style.textColorArgb.toInt(), alphaInt)
        if (strokeWidthPx <= 0.25f && shadowRadiusPx > 0.1f) {
            fillPaint.setShadowLayer(
                shadowRadiusPx,
                layer.style.shadowOffsetX * shadowScale,
                layer.style.shadowOffsetY * shadowScale,
                multiplyAlpha(layer.style.shadowColorArgb.toInt(), alphaInt),
            )
        } else {
            fillPaint.clearShadowLayer()
        }
        layout.draw(canvas)

        canvas.restore()
        return measured.contentWidth to measured.contentHeight
    }

    private fun multiplyAlpha(argb: Int, layerAlpha: Int): Int {
        val baseA = (argb ushr 24) and 0xFF
        val combinedA = ((baseA * layerAlpha) / 255).coerceIn(0, 255)
        return (combinedA shl 24) or (argb and 0x00FFFFFF)
    }
}
