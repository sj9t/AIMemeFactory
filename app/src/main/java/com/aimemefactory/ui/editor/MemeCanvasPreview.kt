package com.aimemefactory.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.aimemefactory.data.local.storage.AssetCatalog
import com.aimemefactory.data.local.storage.PrivateMediaStorage
import com.aimemefactory.data.rendering.FontRegistry
import com.aimemefactory.data.rendering.MemeTextRenderer
import com.aimemefactory.domain.editor.LayerGeometry
import com.aimemefactory.domain.model.MemeDocument
import com.aimemefactory.domain.model.MemeLayer
import com.aimemefactory.domain.model.StickerSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Interactive WYSIWYG meme canvas backed by Android's native [MemeTextRenderer] so Hindi,
 * Devanagari, Hinglish, and English text layers match exported bitmaps pixel-for-pixel.
 */
@Composable
fun MemeCanvasPreview(
    document: MemeDocument,
    selectedLayerId: String?,
    showHorizontalCenterGuide: Boolean,
    showVerticalCenterGuide: Boolean,
    mediaStorage: PrivateMediaStorage,
    assetCatalog: AssetCatalog,
    fontRegistry: FontRegistry,
    onSelectLayer: (String?) -> Unit,
    onBeginGesture: () -> Unit,
    onTransformLayer: (layerId: String, dxNorm: Float, dyNorm: Float, zoom: Float, rotation: Float) -> Unit,
    onEndGesture: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    val baseBitmap by produceState<Bitmap?>(
        initialValue = null,
        document.baseImageRelativePath,
        document.bundledTemplateAssetPath,
    ) {
        value = withContext(Dispatchers.IO) {
            when {
                document.baseImageRelativePath != null -> {
                    val file = runCatching {
                        mediaStorage.resolveRelativeFile(document.baseImageRelativePath)
                    }.getOrNull()
                    if (file != null && file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
                }
                document.bundledTemplateAssetPath != null -> {
                    runCatching {
                        context.assets.open(document.bundledTemplateAssetPath).use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()
                }
                else -> null
            }
        }
    }

    // Cache decoded custom local sticker bitmaps referenced by layers
    val stickerPaths = document.layers
        .filterIsInstance<MemeLayer.StickerLayer>()
        .mapNotNull { (it.source as? StickerSource.LocalFile)?.relativePath }
        .distinct()

    val localStickerBitmaps by produceState<Map<String, Bitmap>>(
        initialValue = emptyMap(),
        stickerPaths,
    ) {
        value = withContext(Dispatchers.IO) {
            buildMap {
                for (path in stickerPaths) {
                    val file = runCatching { mediaStorage.resolveRelativeFile(path) }.getOrNull()
                    if (file != null && file.exists()) {
                        BitmapFactory.decodeFile(file.absolutePath)?.let { put(path, it) }
                    }
                }
            }
        }
    }

    val safeAspect = document.canvasAspectRatio.coerceIn(0.4f, 2.5f)
    val selectionBorderColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .aspectRatio(safeAspect)
                .fillMaxSize()
                .shadow(6.dp, RoundedCornerShape(4.dp))
                .clip(RoundedCornerShape(4.dp))
                .background(Color(document.backgroundColorArgb))
                .pointerInput(document.layers) {
                    detectTapGestures { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val hit = LayerGeometry.findTopmostLayerAt(
                            layers = document.layers,
                            px = offset.x / w,
                            py = offset.y / h,
                            canvasWidthPx = w,
                            canvasHeightPx = h,
                        )
                        onSelectLayer(hit?.id)
                    }
                }
                .pointerInput(selectedLayerId) {
                    detectTransformGestures { _, pan, zoom, rotation ->
                        val targetId = selectedLayerId ?: return@detectTransformGestures
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        onBeginGesture()
                        onTransformLayer(
                            targetId,
                            pan.x / w,
                            pan.y / h,
                            zoom,
                            rotation,
                        )
                    }
                }
                .pointerInput(selectedLayerId) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.all { !it.pressed }) {
                                onEndGesture()
                            }
                        }
                    }
                },
        ) {
            val cw = size.width
            val ch = size.height

            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas

                // Base background / photo
                baseBitmap?.let { bmp ->
                    val srcRatio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                    val dstRatio = cw / ch.coerceAtLeast(1f)
                    val srcRect = if (srcRatio > dstRatio) {
                        val cropW = (bmp.height * dstRatio).toInt().coerceIn(1, bmp.width)
                        val left = (bmp.width - cropW) / 2
                        Rect(left, 0, left + cropW, bmp.height)
                    } else {
                        val cropH = (bmp.width / dstRatio).toInt().coerceIn(1, bmp.height)
                        val top = (bmp.height - cropH) / 2
                        Rect(0, top, bmp.width, top + cropH)
                    }
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    native.drawBitmap(bmp, srcRect, RectF(0f, 0f, cw, ch), paint)
                }

                // Layers in ascending z-order
                for (layer in document.orderedLayers) {
                    if (!layer.isVisible) continue
                    val boxSize: Pair<Float, Float> = when (layer) {
                        is MemeLayer.TextLayer -> {
                            val tf = fontRegistry.getTypeface(layer.style.fontId)
                            MemeTextRenderer.drawTextLayer(native, layer, cw, ch, tf)
                        }

                        is MemeLayer.StickerLayer -> {
                            val targetH = layer.baseSizeFraction * ch
                            val targetW = targetH * layer.aspectRatio
                            val alphaInt = (layer.opacity * 255f).toInt().coerceIn(0, 255)
                            native.save()
                            native.translate(layer.x * cw, layer.y * ch)
                            native.rotate(layer.rotationDegrees)
                            native.scale(
                                if (layer.flipHorizontal) -layer.scale else layer.scale,
                                layer.scale,
                            )
                            when (val src = layer.source) {
                                is StickerSource.Bundled -> {
                                    val resId = assetCatalog.resolveStickerDrawableRes(src.stickerId)
                                    ContextCompat.getDrawable(context, resId)?.let { drawable ->
                                        val hw = (targetW / 2f).toInt()
                                        val hh = (targetH / 2f).toInt()
                                        drawable.setBounds(-hw, -hh, hw, hh)
                                        drawable.alpha = alphaInt
                                        drawable.draw(native)
                                    }
                                }
                                is StickerSource.LocalFile -> {
                                    localStickerBitmaps[src.relativePath]?.let { bmp ->
                                        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                            alpha = alphaInt
                                        }
                                        native.drawBitmap(
                                            bmp,
                                            null,
                                            RectF(-targetW / 2f, -targetH / 2f, targetW / 2f, targetH / 2f),
                                            p,
                                        )
                                    }
                                }
                            }
                            native.restore()
                            targetW to targetH
                        }
                    }

                    // Selection bounding box chrome
                    if (layer.id == selectedLayerId) {
                        val halfW = (boxSize.first / 2f) * layer.scale + 10f
                        val halfH = (boxSize.second / 2f) * layer.scale + 10f
                        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            strokeWidth = 3f
                            color = android.graphics.Color.argb(
                                230,
                                (selectionBorderColor.red * 255).toInt(),
                                (selectionBorderColor.green * 255).toInt(),
                                (selectionBorderColor.blue * 255).toInt(),
                            )
                        }
                        native.save()
                        native.translate(layer.x * cw, layer.y * ch)
                        native.rotate(layer.rotationDegrees)
                        native.drawRoundRect(
                            RectF(-halfW, -halfH, halfW, halfH),
                            10f,
                            10f,
                            borderPaint,
                        )
                        native.restore()
                    }
                }
            }

            // Center alignment snap guides
            if (showHorizontalCenterGuide) {
                drawLine(
                    color = Color(0xCC00E5FF),
                    start = Offset(cw / 2f, 0f),
                    end = Offset(cw / 2f, ch),
                    strokeWidth = 2.dp.toPx(),
                )
            }
            if (showVerticalCenterGuide) {
                drawLine(
                    color = Color(0xCC00E5FF),
                    start = Offset(0f, ch / 2f),
                    end = Offset(cw, ch / 2f),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }
    }
}
