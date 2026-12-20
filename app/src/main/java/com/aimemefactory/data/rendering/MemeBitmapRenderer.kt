package com.aimemefactory.data.rendering

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.content.ContextCompat
import com.aimemefactory.data.local.storage.AssetCatalog
import com.aimemefactory.data.local.storage.PrivateMediaStorage
import com.aimemefactory.domain.model.ExportRequest
import com.aimemefactory.domain.model.FramingMode
import com.aimemefactory.domain.model.MemeDocument
import com.aimemefactory.domain.model.MemeLayer
import com.aimemefactory.domain.model.StickerSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * Deterministic offscreen renderer producing WYSIWYG high-resolution bitmaps for export
 * and lightweight thumbnails for the project gallery.
 */
class MemeBitmapRenderer(
    private val context: Context,
    private val mediaStorage: PrivateMediaStorage,
    private val assetCatalog: AssetCatalog,
    private val fontRegistry: FontRegistry,
) {
    suspend fun renderThumbnail(document: MemeDocument, maxEdgePx: Int = 420): Bitmap =
        withContext(Dispatchers.Default) {
            val safeRatio = document.canvasAspectRatio.coerceIn(0.25f, 4f)
            val (w, h) = if (safeRatio >= 1f) {
                maxEdgePx to (maxEdgePx / safeRatio).toInt().coerceAtLeast(120)
            } else {
                (maxEdgePx * safeRatio).toInt().coerceAtLeast(120) to maxEdgePx
            }
            renderDocumentToSize(
                document = document,
                targetWidth = w,
                targetHeight = h,
                framingMode = FramingMode.FIT_SOLID,
                transparentBackground = false,
                frameBackgroundArgb = document.backgroundColorArgb,
            )
        }

    suspend fun renderForExport(document: MemeDocument, request: ExportRequest): Bitmap =
        withContext(Dispatchers.Default) {
            val (w, h) = request.preset.resolveDimensions(document.canvasAspectRatio)
            val useTransparency = request.preset.supportsTransparency && request.transparentBackground
            renderDocumentToSize(
                document = document,
                targetWidth = w,
                targetHeight = h,
                framingMode = request.framingMode,
                transparentBackground = useTransparency,
                frameBackgroundArgb = request.backgroundColorArgb,
            )
        }

    private fun renderDocumentToSize(
        document: MemeDocument,
        targetWidth: Int,
        targetHeight: Int,
        framingMode: FramingMode,
        transparentBackground: Boolean,
        frameBackgroundArgb: Long,
    ): Bitmap {
        val output = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        if (!transparentBackground) {
            canvas.drawColor(frameBackgroundArgb.toInt())
        }

        // Compute the inner meme canvas rectangle inside the target export frame
        val docRatio = document.canvasAspectRatio.coerceIn(0.25f, 4f)
        val targetRatio = targetWidth.toFloat() / targetHeight.toFloat()

        val canvasRect = when (framingMode) {
            FramingMode.FILL_CROP -> {
                val scale = max(targetWidth / docRatio, targetHeight.toFloat())
                val drawnW = docRatio * scale
                val drawnH = scale
                val left = (targetWidth - drawnW) / 2f
                val top = (targetHeight - drawnH) / 2f
                RectF(left, top, left + drawnW, top + drawnH)
            }

            FramingMode.FIT_SOLID, FramingMode.FIT_BLUR -> {
                if (docRatio > targetRatio) {
                    val drawnW = targetWidth.toFloat()
                    val drawnH = drawnW / docRatio
                    val top = (targetHeight - drawnH) / 2f
                    RectF(0f, top, drawnW, top + drawnH)
                } else {
                    val drawnH = targetHeight.toFloat()
                    val drawnW = drawnH * docRatio
                    val left = (targetWidth - drawnW) / 2f
                    RectF(left, 0f, left + drawnW, drawnH)
                }
            }
        }

        val baseBitmap = decodeBaseBitmap(document, max(targetWidth, targetHeight))

        // Draw blurred backdrop if requested and non-transparent
        if (!transparentBackground && framingMode == FramingMode.FIT_BLUR && baseBitmap != null) {
            val blurred = createFastBlurredBackdrop(baseBitmap)
            val fillScale = max(
                targetWidth.toFloat() / blurred.width,
                targetHeight.toFloat() / blurred.height,
            )
            val bw = blurred.width * fillScale
            val bh = blurred.height * fillScale
            val bRect = RectF(
                (targetWidth - bw) / 2f,
                (targetHeight - bh) / 2f,
                (targetWidth + bw) / 2f,
                (targetHeight + bh) / 2f,
            )
            val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(blurred, null, bRect, dimPaint)
            canvas.drawColor(0x55000000)
            blurred.recycle()
        }

        // Draw canvas background inside canvasRect
        if (!transparentBackground) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = document.backgroundColorArgb.toInt()
            }
            canvas.drawRect(canvasRect, bgPaint)
        }

        // Draw base image / template inside canvasRect
        if (baseBitmap != null) {
            val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            drawBitmapCenterCrop(canvas, baseBitmap, canvasRect, imgPaint)
            baseBitmap.recycle()
        }

        // Clip layers to canvasRect when exporting Fill mode or letterboxed Fit mode
        canvas.save()
        canvas.clipRect(canvasRect)
        canvas.translate(canvasRect.left, canvasRect.top)
        val cw = canvasRect.width()
        val ch = canvasRect.height()

        for (layer in document.orderedLayers) {
            if (!layer.isVisible) continue
            when (layer) {
                is MemeLayer.TextLayer -> {
                    val tf = fontRegistry.getTypeface(layer.style.fontId)
                    MemeTextRenderer.drawTextLayer(canvas, layer, cw, ch, tf)
                }

                is MemeLayer.StickerLayer -> {
                    drawStickerLayer(canvas, layer, cw, ch)
                }
            }
        }

        canvas.restore()
        return output
    }

    private fun drawStickerLayer(
        canvas: Canvas,
        layer: MemeLayer.StickerLayer,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
    ) {
        val targetH = layer.baseSizeFraction * canvasHeightPx
        val targetW = targetH * layer.aspectRatio
        val centerX = layer.x * canvasWidthPx
        val centerY = layer.y * canvasHeightPx
        val alphaInt = (layer.opacity * 255f).toInt().coerceIn(0, 255)

        canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(layer.rotationDegrees)
        canvas.scale(
            if (layer.flipHorizontal) -layer.scale else layer.scale,
            layer.scale,
        )

        when (val src = layer.source) {
            is StickerSource.Bundled -> {
                val resId = assetCatalog.resolveStickerDrawableRes(src.stickerId)
                val drawable = ContextCompat.getDrawable(context, resId)
                if (drawable != null) {
                    val halfW = (targetW / 2f).toInt()
                    val halfH = (targetH / 2f).toInt()
                    drawable.setBounds(-halfW, -halfH, halfW, halfH)
                    drawable.alpha = alphaInt
                    drawable.draw(canvas)
                }
            }

            is StickerSource.LocalFile -> {
                val file = runCatching { mediaStorage.resolveRelativeFile(src.relativePath) }.getOrNull()
                if (file != null && file.exists()) {
                    val bmp = BitmapFactory.decodeFile(file.absolutePath)
                    if (bmp != null) {
                        val dst = RectF(-targetW / 2f, -targetH / 2f, targetW / 2f, targetH / 2f)
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            alpha = alphaInt
                        }
                        canvas.drawBitmap(bmp, null, dst, paint)
                        bmp.recycle()
                    }
                }
            }
        }
        canvas.restore()
    }

    private fun drawBitmapCenterCrop(canvas: Canvas, bitmap: Bitmap, dst: RectF, paint: Paint) {
        val srcRatio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()
        val dstRatio = dst.width() / dst.height().coerceAtLeast(1f)
        val srcRect = if (srcRatio > dstRatio) {
            val cropW = (bitmap.height * dstRatio).toInt().coerceIn(1, bitmap.width)
            val left = (bitmap.width - cropW) / 2
            Rect(left, 0, left + cropW, bitmap.height)
        } else {
            val cropH = (bitmap.width / dstRatio).toInt().coerceIn(1, bitmap.height)
            val top = (bitmap.height - cropH) / 2
            Rect(0, top, bitmap.width, top + cropH)
        }
        canvas.drawBitmap(bitmap, srcRect, dst, paint)
    }

    private fun decodeBaseBitmap(document: MemeDocument, maxEdge: Int): Bitmap? {
        val relPath = document.baseImageRelativePath
        if (relPath != null) {
            val file = runCatching { mediaStorage.resolveRelativeFile(relPath) }.getOrNull()
            if (file != null && file.exists()) {
                return decodeSampledFile(file.absolutePath, maxEdge)
            }
        }
        val assetPath = document.bundledTemplateAssetPath
        if (assetPath != null) {
            return runCatching {
                context.assets.open(assetPath).use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()
        }
        return null
    }

    private fun decodeSampledFile(path: String, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        val maxDim = max(bounds.outWidth, bounds.outHeight)
        while (maxDim / sample > maxEdge * 2) {
            sample *= 2
        }
        return BitmapFactory.decodeFile(
            path,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )
    }

    /**
     * API-26+ compatible fast blur by downscaling to 36px and multi-pass box-averaging before upscaling.
     */
    private fun createFastBlurredBackdrop(source: Bitmap): Bitmap {
        val smallW = min(48, source.width.coerceAtLeast(8))
        val smallH = (smallW * source.height.toFloat() / source.width.coerceAtLeast(1)).toInt().coerceIn(8, 64)
        val tiny = Bitmap.createScaledBitmap(source, smallW, smallH, true)
        val pixels = IntArray(smallW * smallH)
        val out = IntArray(smallW * smallH)
        tiny.getPixels(pixels, 0, smallW, 0, 0, smallW, smallH)

        repeat(2) {
            for (y in 0 until smallH) {
                for (x in 0 until smallW) {
                    var r = 0
                    var g = 0
                    var b = 0
                    var count = 0
                    for (dy in -1..1) {
                        val ny = (y + dy).coerceIn(0, smallH - 1)
                        for (dx in -1..1) {
                            val nx = (x + dx).coerceIn(0, smallW - 1)
                            val px = pixels[ny * smallW + nx]
                            r += (px shr 16) and 0xFF
                            g += (px shr 8) and 0xFF
                            b += px and 0xFF
                            count++
                        }
                    }
                    out[y * smallW + x] = (0xFF shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                }
            }
            System.arraycopy(out, 0, pixels, 0, pixels.size)
        }
        tiny.setPixels(pixels, 0, smallW, 0, 0, smallW, smallH)
        return tiny
    }
}
