package com.aimemefactory.domain.editor

import com.aimemefactory.domain.model.MemeLayer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure geometry helpers for normalized `[0f..1f]` meme layer hit-testing,
 * center-guide snapping, and z-index management.
 */
object LayerGeometry {

    const val CENTER_SNAP_THRESHOLD = 0.018f

    data class SnapResult(
        val x: Float,
        val y: Float,
        val snappedHorizontalCenter: Boolean,
        val snappedVerticalCenter: Boolean,
    )

    /**
     * Snaps `(x, y)` to `0.5f` when within [CENTER_SNAP_THRESHOLD] along either axis.
     */
    fun snapToCenter(x: Float, y: Float, threshold: Float = CENTER_SNAP_THRESHOLD): SnapResult {
        val snapX = abs(x - 0.5f) <= threshold
        val snapY = abs(y - 0.5f) <= threshold
        return SnapResult(
            x = if (snapX) 0.5f else x,
            y = if (snapY) 0.5f else y,
            snappedHorizontalCenter = snapX,
            snappedVerticalCenter = snapY,
        )
    }

    /**
     * Estimates normalized half-extents `(halfW, halfH)` for hit testing a layer on a canvas
     * of size `(canvasWidthPx, canvasHeightPx)`.
     */
    fun estimateNormalizedHalfExtents(
        layer: MemeLayer,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
    ): Pair<Float, Float> {
        val safeW = canvasWidthPx.coerceAtLeast(1f)
        val safeH = canvasHeightPx.coerceAtLeast(1f)
        val aspect = safeW / safeH

        return when (layer) {
            is MemeLayer.TextLayer -> {
                val lines = layer.text.split('\n').size.coerceAtLeast(1)
                val halfW = ((layer.maxWidthFraction * layer.scale) / 2f).coerceIn(0.10f, 0.75f)
                val lineHeightNorm = layer.style.fontSizeFraction * layer.style.lineSpacingMultiplier * layer.scale
                val halfH = ((lines * lineHeightNorm) / 2f + 0.04f).coerceIn(0.055f, 0.65f)
                halfW to halfH
            }

            is MemeLayer.StickerLayer -> {
                val baseH = (layer.baseSizeFraction * layer.scale) / 2f
                val baseW = (baseH * layer.aspectRatio) / aspect
                baseW.coerceIn(0.05f, 0.75f) to baseH.coerceIn(0.05f, 0.75f)
            }
        }
    }

    /**
     * Returns the topmost visible unlocked (or optionally locked) layer at normalized point `(px, py)`.
     */
    fun findTopmostLayerAt(
        layers: List<MemeLayer>,
        px: Float,
        py: Float,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        includeLocked: Boolean = true,
    ): MemeLayer? {
        val sortedDesc = layers.filter { it.isVisible && (includeLocked || !it.isLocked) }
            .sortedByDescending { it.zIndex }
        return sortedDesc.firstOrNull { layer ->
            isPointInsideLayer(layer, px, py, canvasWidthPx, canvasHeightPx)
        }
    }

    fun isPointInsideLayer(
        layer: MemeLayer,
        px: Float,
        py: Float,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
    ): Boolean {
        val safeW = canvasWidthPx.coerceAtLeast(1f)
        val safeH = canvasHeightPx.coerceAtLeast(1f)
        val dxPx = (px - layer.x) * safeW
        val dyPx = (py - layer.y) * safeH

        val rad = Math.toRadians(-layer.rotationDegrees.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        val localXNorm = (dxPx * cosA - dyPx * sinA) / safeW
        val localYNorm = (dxPx * sinA + dyPx * cosA) / safeH

        val (halfW, halfH) = estimateNormalizedHalfExtents(layer, safeW, safeH)
        return abs(localXNorm) <= halfW && abs(localYNorm) <= halfH
    }

    /**
     * Normalizes all z-indices to dense sequential values `0..n-1` preserving relative order.
     */
    fun reindexZOrder(layers: List<MemeLayer>): List<MemeLayer> =
        layers.sortedBy { it.zIndex }.mapIndexed { index, layer -> layer.withZIndex(index) }

    fun moveLayerUp(layers: List<MemeLayer>, layerId: String): List<MemeLayer> {
        val ordered = reindexZOrder(layers).toMutableList()
        val idx = ordered.indexOfFirst { it.id == layerId }
        if (idx < 0 || idx >= ordered.lastIndex) return ordered
        val current = ordered[idx]
        val above = ordered[idx + 1]
        ordered[idx] = above.withZIndex(idx)
        ordered[idx + 1] = current.withZIndex(idx + 1)
        return ordered
    }

    fun moveLayerDown(layers: List<MemeLayer>, layerId: String): List<MemeLayer> {
        val ordered = reindexZOrder(layers).toMutableList()
        val idx = ordered.indexOfFirst { it.id == layerId }
        if (idx <= 0) return ordered
        val current = ordered[idx]
        val below = ordered[idx - 1]
        ordered[idx] = below.withZIndex(idx)
        ordered[idx - 1] = current.withZIndex(idx - 1)
        return ordered
    }
}
