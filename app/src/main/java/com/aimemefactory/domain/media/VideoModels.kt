package com.aimemefactory.domain.media

import com.aimemefactory.domain.model.TextStyleSpec

enum class SubtitlePosition(val label: String, val normalizedY: Float) {
    TOP("Top", 0.14f),
    CENTER("Center", 0.50f),
    BOTTOM("Bottom", 0.85f),
}

data class SubtitleSegment(
    val id: String,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val position: SubtitlePosition = SubtitlePosition.BOTTOM,
    val fontId: String = TextStyleSpec.DEFAULT_FONT_ID,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val strokeColorArgb: Long = 0xFF000000L,
    val hasBackgroundPill: Boolean = true,
)

data class GifExportConfig(
    val fps: Int = 10,
    val maxWidthPx: Int = 480,
)

object SubtitleTimeline {
    fun activeSegmentAt(segments: List<SubtitleSegment>, timeMs: Long): SubtitleSegment? =
        segments.lastOrNull { seg ->
            seg.text.isNotBlank() && timeMs >= seg.startMs && timeMs <= seg.endMs
        }
}
